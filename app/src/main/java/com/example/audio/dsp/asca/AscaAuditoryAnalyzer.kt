package com.example.audio.dsp.asca

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Preallocated worker-thread multiresolution STFT + Glasberg-Moore ERB critical-band analyzer.
 *
 * Strictly executes on the dedicated ASCA worker thread (never on the real-time audio callback).
 * Reuses internal arrays per sample-rate configuration so steady-state analysis allocates zero objects.
 */
internal class AscaAuditoryAnalyzer(initialSampleRateHz: Int = 48000) {

    var sampleRateHz: Int = initialSampleRateHz.coerceIn(8000, 768000)
        private set

    var longFftSize: Int = 2048
        private set
    var longHopSize: Int = 512
        private set
    var shortFftSize: Int = 256
        private set
    var shortHopSize: Int = 64
        private set

    private var nyquistAnalysisLimitHz: Double = 20000.0

    lateinit var erbBands: Array<AscaErbBandDef>
        private set

    private var erbStartBin = IntArray(ASCA_NUM_ERB_BANDS)
    private var erbEndBin = IntArray(ASCA_NUM_ERB_BANDS)

    // Precomputed windows & radix-2 twiddle/bit-reversal tables
    private var longWindow = DoubleArray(0)
    private var shortWindow = DoubleArray(0)
    private var longRe = DoubleArray(0)
    private var longIm = DoubleArray(0)
    private var longPower = DoubleArray(0)
    private var shortRe = DoubleArray(0)
    private var shortIm = DoubleArray(0)
    private var shortMag = DoubleArray(0)
    private var prevShortMag = DoubleArray(0)
    private var shortInitialized = false

    private var longRing = DoubleArray(0)
    private var longRingPos = 0
    private var longSamplesFilled = 0
    private var hopCounter = 0

    // Per-frame ERB metric scratch buffers
    val erbEnergyDb = DoubleArray(ASCA_NUM_ERB_BANDS)
    val erbFlatness = DoubleArray(ASCA_NUM_ERB_BANDS)
    val erbTonality = DoubleArray(ASCA_NUM_ERB_BANDS)
    val erbPeakProminenceDb = DoubleArray(ASCA_NUM_ERB_BANDS)
    val erbPeakFreqHz = DoubleArray(ASCA_NUM_ERB_BANDS)

    var rmsLinear: Double = 0.0
        private set
    var peakLinear: Double = 0.0
        private set
    var crestLinear: Double = 1.0
        private set
    var activeErbBands: Int = 0
        private set
    var spectralCentroidHz: Double = 0.0
        private set
    var globalFlatness: Double = 0.0
        private set
    var transientFluxSmoothed: Double = 0.0
        private set
    var shortHfEnergyRatio: Double = 0.0
        private set
    var ultrasonicEnergyRatio: Double = 0.0
        private set

    // Sub-band sibilance & harshness direct spectral descriptors
    var sibBandEnergyDb: Double = -120.0
        private set
    var sibNeighborFloorDb: Double = -120.0
        private set
    var sibPeakFreqHz: Double = 6800.0
        private set
    var sibPeakProminenceDb: Double = 0.0
        private set
    var sibLocalFlatness: Double = 1.0
        private set

    var harshBandEnergyDb: Double = -120.0
        private set
    var harshNeighborFloorDb: Double = -120.0
        private set
    var harshPeakFreqHz: Double = 3200.0
        private set
    var harshPeakProminenceDb: Double = 0.0
        private set
    var harshLocalFlatness: Double = 1.0
        private set

    init {
        configureSampleRate(sampleRateHz)
    }

    fun configureSampleRate(newSampleRateHz: Int) {
        val sr = newSampleRateHz.coerceIn(8000, 768000)
        sampleRateHz = sr
        // Keep frequency bin resolution ~21-24 Hz across 8..768 kHz without forced upsampling
        longFftSize = when {
            sr <= 28000 -> 1024
            sr <= 54000 -> 2048
            sr <= 108000 -> 4096
            sr <= 216000 -> 8192
            sr <= 432000 -> 16384
            else -> 32768
        }
        // 75% overlap for responsive masking tracking & smooth resolution
        longHopSize = (longFftSize / 4).coerceAtLeast(64)

        // Short window (~5.3 ms) for transients & sibilance timing
        shortFftSize = (longFftSize / 8).coerceAtLeast(128)
        shortHopSize = (shortFftSize / 4).coerceAtLeast(32)

        // Upper analysis limit respects Nyquist cleanly (<= 0.45 * sr, capped at 100 kHz design span)
        val nyquistSafe = min(100000.0, 0.45 * sr)
        nyquistAnalysisLimitHz = min(20000.0, nyquistSafe).coerceAtLeast(3200.0)

        longWindow = DoubleArray(longFftSize)
        var longWinSum = 0.0
        for (n in 0 until longFftSize) {
            val phase = 2.0 * PI * n / (longFftSize - 1)
            // 4-term Blackman-Harris window (-92 dB sidelobe suppression)
            val w = 0.35875 - 0.48829 * cos(phase) + 0.14128 * cos(2.0 * phase) - 0.01168 * cos(3.0 * phase)
            longWindow[n] = w
            longWinSum += w
        }
        val longInvSum = if (longWinSum > 1e-9) 2.0 / longWinSum else 1.0
        for (n in 0 until longFftSize) {
            longWindow[n] *= longInvSum
        }

        shortWindow = DoubleArray(shortFftSize)
        var shortWinSum = 0.0
        for (n in 0 until shortFftSize) {
            val w = 0.5 * (1.0 - cos(2.0 * PI * n / (shortFftSize - 1)))
            shortWindow[n] = w
            shortWinSum += w
        }
        val shortInvSum = if (shortWinSum > 1e-9) 2.0 / shortWinSum else 1.0
        for (n in 0 until shortFftSize) {
            shortWindow[n] *= shortInvSum
        }

        longRe = DoubleArray(longFftSize)
        longIm = DoubleArray(longFftSize)
        longPower = DoubleArray(longFftSize / 2)
        shortRe = DoubleArray(shortFftSize)
        shortIm = DoubleArray(shortFftSize)
        shortMag = DoubleArray(shortFftSize / 2)
        prevShortMag = DoubleArray(shortFftSize / 2)
        shortInitialized = false

        longRing = DoubleArray(longFftSize)
        longRingPos = 0
        longSamplesFilled = 0
        hopCounter = 0
        transientFluxSmoothed = 0.0

        buildErbFilterbank(sr)
    }

    fun reset() {
        longRing.fill(0.0)
        longRingPos = 0
        longSamplesFilled = 0
        hopCounter = 0
        prevShortMag.fill(0.0)
        shortInitialized = false
        transientFluxSmoothed = 0.0
        erbEnergyDb.fill(-120.0)
        erbFlatness.fill(0.0)
        erbTonality.fill(0.0)
        erbPeakProminenceDb.fill(0.0)
        rmsLinear = 0.0
        peakLinear = 0.0
        crestLinear = 1.0
        activeErbBands = 0
        spectralCentroidHz = 0.0
        globalFlatness = 0.0
    }

    private fun buildErbFilterbank(sr: Int) {
        val fMin = 24.0
        val fMax = nyquistAnalysisLimitHz
        val erbMin = hzToErbRate(fMin)
        val erbMax = hzToErbRate(fMax)
        val erbStep = (erbMax - erbMin) / ASCA_NUM_ERB_BANDS.toDouble()
        val binHz = sr.toDouble() / longFftSize.toDouble()
        val maxBin = (longFftSize / 2) - 1

        erbBands = Array(ASCA_NUM_ERB_BANDS) { idx ->
            val lowErb = erbMin + idx * erbStep
            val highErb = erbMin + (idx + 1) * erbStep
            val centerErb = 0.5 * (lowErb + highErb)
            val lowHz = erbRateToHz(lowErb)
            val centerHz = erbRateToHz(centerErb)
            val highHz = erbRateToHz(highErb)

            val b0 = (lowHz / binHz).toInt().coerceIn(1, maxBin)
            val b1 = (highHz / binHz).toInt().coerceIn(b0, maxBin)
            erbStartBin[idx] = b0
            erbEndBin[idx] = b1

            AscaErbBandDef(
                index = idx,
                lowHz = lowHz,
                centerHz = centerHz,
                highHz = highHz,
                equalLoudnessWeight = iso226ApproxWeight(centerHz),
                downSpreadSlopeDbPerErb = 27.0,
                upSpreadSlopeDbPerErb = if (centerHz < 500.0) 15.0 else 21.0
            )
        }
    }

    /**
     * Pushes one monaural/stereo-combined analysis sample into the preallocated analyzer ring.
     * Returns true whenever a new multiresolution frame (long hop) has been evaluated.
     */
    fun pushSample(sample: Double): Boolean {
        longRing[longRingPos] = sample
        longRingPos = (longRingPos + 1) and (longFftSize - 1)
        if (longSamplesFilled < longFftSize) longSamplesFilled++
        hopCounter++

        var analyzedFrame = false
        if (longSamplesFilled >= shortFftSize && (hopCounter % shortHopSize) == 0) {
            evaluateShortFrame()
        }
        if (longSamplesFilled >= longFftSize && hopCounter >= longHopSize) {
            hopCounter = 0
            evaluateLongFrame()
            analyzedFrame = true
        }
        return analyzedFrame
    }

    private fun evaluateShortFrame() {
        val n = shortFftSize
        val mask = longFftSize - 1
        val start = (longRingPos - n + longFftSize) and mask
        for (i in 0 until n) {
            val s = longRing[(start + i) and mask]
            shortRe[i] = s * shortWindow[i]
            shortIm[i] = 0.0
        }
        radix2Fft(shortRe, shortIm, n)

        val half = n / 2
        val binHz = sampleRateHz.toDouble() / n.toDouble()
        var positiveFlux = 0.0
        var totalMag = 0.0
        var hfEnergy = 0.0
        var totalEnergy = 0.0

        for (k in 1 until half) {
            val re = shortRe[k]
            val im = shortIm[k]
            val magSq = re * re + im * im
            val mag = sqrt(magSq)
            shortMag[k] = mag
            val freq = k * binHz
            val hfWeight = if (freq >= 1500.0) 1.0 + min(2.0, (freq - 1500.0) / 4000.0) else 0.35
            totalMag += mag
            totalEnergy += magSq
            if (freq in 4500.0..min(11000.0, nyquistAnalysisLimitHz)) {
                hfEnergy += magSq
            }
            if (shortInitialized) {
                val diff = mag - prevShortMag[k]
                if (diff > 0.0) {
                    positiveFlux += diff * hfWeight
                }
            }
            prevShortMag[k] = mag
        }
        shortInitialized = true
        val normFlux = if (totalMag > 1e-9) (positiveFlux / totalMag).coerceIn(0.0, 2.5) else 0.0
        // Fast attack for transients, smooth release
        transientFluxSmoothed = if (normFlux > transientFluxSmoothed) {
            0.65 * normFlux + 0.35 * transientFluxSmoothed
        } else {
            0.20 * normFlux + 0.80 * transientFluxSmoothed
        }
        shortHfEnergyRatio = if (totalEnergy > 1e-14) (hfEnergy / totalEnergy).coerceIn(0.0, 1.0) else 0.0
    }

    private fun evaluateLongFrame() {
        val n = longFftSize
        val mask = n - 1
        var sumSq = 0.0
        var maxAbs = 0.0
        for (i in 0 until n) {
            val s = longRing[(longRingPos + i) and mask]
            sumSq += s * s
            val a = abs(s)
            if (a > maxAbs) maxAbs = a
            longRe[i] = s * longWindow[i]
            longIm[i] = 0.0
        }
        rmsLinear = sqrt(sumSq / n)
        peakLinear = maxAbs
        crestLinear = if (rmsLinear > 1e-12) (maxAbs / rmsLinear).coerceIn(1.0, 64.0) else 1.0

        radix2Fft(longRe, longIm, n)

        val half = n / 2
        val binHz = sampleRateHz.toDouble() / n.toDouble()
        var weightedFreqSum = 0.0
        var totalAuditPower = 0.0
        var ultrasonicPower = 0.0
        var logPowerSum = 0.0
        var logBinCount = 0
        val maxAuditBin = ((nyquistAnalysisLimitHz / binHz).toInt()).coerceIn(2, half - 1)
        val maxUltraBin = ((min(100000.0, 0.45 * sampleRateHz) / binHz).toInt()).coerceIn(maxAuditBin, half - 1)

        for (k in 1 until half) {
            val re = longRe[k]
            val im = longIm[k]
            val p = re * re + im * im
            longPower[k] = p
            if (k <= maxAuditBin) {
                totalAuditPower += p
                weightedFreqSum += (k * binHz) * p
                if (p > 1e-24) {
                    logPowerSum += ln(p)
                    logBinCount++
                }
            } else if (k <= maxUltraBin) {
                ultrasonicPower += p
            }
        }

        spectralCentroidHz = if (totalAuditPower > 1e-20) weightedFreqSum / totalAuditPower else 0.0
        ultrasonicEnergyRatio = if (totalAuditPower + ultrasonicPower > 1e-20) {
            (ultrasonicPower / (totalAuditPower + ultrasonicPower)).coerceIn(0.0, 1.0)
        } else 0.0

        globalFlatness = if (logBinCount > 4 && totalAuditPower > 1e-20) {
            val arithMean = totalAuditPower / logBinCount.toDouble()
            val geomMean = exp(logPowerSum / logBinCount.toDouble())
            (geomMean / arithMean.coerceAtLeast(1e-24)).coerceIn(0.0, 1.0)
        } else 0.0

        // Populate ERB critical-band descriptors
        var activeBands = 0
        for (b in 0 until ASCA_NUM_ERB_BANDS) {
            val k0 = erbStartBin[b]
            val k1 = erbEndBin[b]
            val count = (k1 - k0 + 1).coerceAtLeast(1)
            var sumP = 0.0
            var logSumP = 0.0
            var maxP = 0.0
            var maxK = k0
            for (k in k0..k1) {
                val p = longPower[k]
                sumP += p
                logSumP += ln(p.coerceAtLeast(1e-24))
                if (p > maxP) {
                    maxP = p
                    maxK = k
                }
            }
            val meanP = sumP / count.toDouble()
            val geomMean = exp(logSumP / count.toDouble())
            val sfm = if (meanP > 1e-22) (geomMean / meanP).coerceIn(0.0, 1.0) else 1.0
            val sfmDb = 10.0 * log10(sfm.coerceAtLeast(1e-6))
            val tonality = min(1.0, (sfmDb / -45.0).coerceAtLeast(0.0))
            val energyDb = if (sumP > 1e-22) 10.0 * log10(sumP) else -120.0
            val peakPromDb = if (meanP > 1e-22 && maxP > meanP) {
                10.0 * log10(maxP / meanP)
            } else 0.0

            val interpOffset = parabolicBinOffset(longPower, maxK, half - 1)
            val peakHz = ((maxK + interpOffset) * binHz).coerceIn(erbBands[b].lowHz, erbBands[b].highHz)

            erbEnergyDb[b] = energyDb
            erbFlatness[b] = sfm
            erbTonality[b] = tonality
            erbPeakProminenceDb[b] = peakPromDb
            erbPeakFreqHz[b] = peakHz

            if (energyDb > -78.0) activeBands++
        }
        activeErbBands = activeBands

        evaluateHarshnessRegion(binHz, maxAuditBin)
        evaluateSibilanceRegion(binHz, maxAuditBin)
    }

    private fun evaluateHarshnessRegion(binHz: Double, maxAuditBin: Int) {
        val kLow = (2000.0 / binHz).toInt().coerceIn(2, maxAuditBin)
        val kHigh = (min(5400.0, nyquistAnalysisLimitHz * 0.92) / binHz).toInt().coerceIn(kLow, maxAuditBin)
        if (kHigh <= kLow + 2) {
            harshBandEnergyDb = -120.0
            harshNeighborFloorDb = -120.0
            harshPeakProminenceDb = 0.0
            harshLocalFlatness = 1.0
            return
        }

        val bandMetrics = inspectNarrowRegion(kLow, kHigh, binHz, maxAuditBin)
        harshBandEnergyDb = bandMetrics.bandDb
        harshPeakFreqHz = bandMetrics.peakHz
        harshPeakProminenceDb = bandMetrics.peakProminenceDb
        harshLocalFlatness = bandMetrics.flatness

        // Compare against adjacent midrange (800-1800 Hz) & mid-treble (6000-9500 Hz) neighbor shelves
        val lowerStart = (800.0 / binHz).toInt().coerceIn(1, maxAuditBin)
        val lowerEnd = (1800.0 / binHz).toInt().coerceIn(lowerStart, maxAuditBin)
        val upperStart = (6000.0 / binHz).toInt().coerceIn(1, maxAuditBin)
        val upperEnd = (min(9500.0, nyquistAnalysisLimitHz) / binHz).toInt().coerceIn(upperStart, maxAuditBin)
        val lowerAvg = averageBinPowerDb(lowerStart, lowerEnd)
        val upperAvg = if (upperEnd > upperStart) averageBinPowerDb(upperStart, upperEnd) else lowerAvg
        harshNeighborFloorDb = 0.55 * lowerAvg + 0.45 * upperAvg
    }

    private fun evaluateSibilanceRegion(binHz: Double, maxAuditBin: Int) {
        val kLow = (5000.0 / binHz).toInt().coerceIn(2, maxAuditBin)
        val kHigh = (min(9800.0, nyquistAnalysisLimitHz * 0.95) / binHz).toInt().coerceIn(kLow, maxAuditBin)
        if (kHigh <= kLow + 2) {
            sibBandEnergyDb = -120.0
            sibNeighborFloorDb = -120.0
            sibPeakProminenceDb = 0.0
            sibLocalFlatness = 1.0
            return
        }

        val bandMetrics = inspectNarrowRegion(kLow, kHigh, binHz, maxAuditBin)
        sibBandEnergyDb = bandMetrics.bandDb
        sibPeakFreqHz = bandMetrics.peakHz
        sibPeakProminenceDb = bandMetrics.peakProminenceDb
        sibLocalFlatness = bandMetrics.flatness

        val midStart = (2200.0 / binHz).toInt().coerceIn(1, maxAuditBin)
        val midEnd = (4200.0 / binHz).toInt().coerceIn(midStart, maxAuditBin)
        val airStart = (11200.0 / binHz).toInt().coerceIn(1, maxAuditBin)
        val airEnd = (min(17500.0, nyquistAnalysisLimitHz) / binHz).toInt().coerceIn(airStart, maxAuditBin)
        val midAvg = averageBinPowerDb(midStart, midEnd)
        val airAvg = if (airEnd > airStart + 1) averageBinPowerDb(airStart, airEnd) else midAvg - 4.0
        sibNeighborFloorDb = 0.45 * midAvg + 0.55 * airAvg
    }

    private data class RegionInspectResult(
        val bandDb: Double,
        val peakHz: Double,
        val peakProminenceDb: Double,
        val flatness: Double
    )

    private fun inspectNarrowRegion(kLow: Int, kHigh: Int, binHz: Double, maxAuditBin: Int): RegionInspectResult {
        var sumP = 0.0
        var logSum = 0.0
        var maxP = 0.0
        var maxK = kLow
        val count = (kHigh - kLow + 1).coerceAtLeast(1)
        for (k in kLow..kHigh) {
            val p = longPower[k]
            sumP += p
            logSum += ln(p.coerceAtLeast(1e-24))
            if (p > maxP) {
                maxP = p
                maxK = k
            }
        }
        val meanP = sumP / count.toDouble()
        val geom = exp(logSum / count.toDouble())
        val sfm = if (meanP > 1e-22) (geom / meanP).coerceIn(0.0, 1.0) else 1.0
        val peakProm = if (meanP > 1e-22 && maxP > meanP) 10.0 * log10(maxP / meanP) else 0.0
        val offset = parabolicBinOffset(longPower, maxK, maxAuditBin)
        return RegionInspectResult(
            bandDb = if (meanP > 1e-22) 10.0 * log10(meanP) else -120.0,
            peakHz = (maxK + offset) * binHz,
            peakProminenceDb = peakProm,
            flatness = sfm
        )
    }

    private fun averageBinPowerDb(kStart: Int, kEnd: Int): Double {
        if (kEnd < kStart) return -120.0
        var sum = 0.0
        val count = (kEnd - kStart + 1).coerceAtLeast(1)
        for (k in kStart..kEnd) {
            sum += longPower[k]
        }
        val mean = sum / count.toDouble()
        return if (mean > 1e-22) 10.0 * log10(mean) else -120.0
    }

    private fun parabolicBinOffset(power: DoubleArray, k: Int, maxIdx: Int): Double {
        if (k <= 1 || k >= maxIdx) return 0.0
        val pL = ln(power[k - 1].coerceAtLeast(1e-24))
        val pC = ln(power[k].coerceAtLeast(1e-24))
        val pR = ln(power[k + 1].coerceAtLeast(1e-24))
        val denom = pL - 2.0 * pC + pR
        if (abs(denom) < 1e-12) return 0.0
        return (0.5 * (pL - pR) / denom).coerceIn(-0.5, 0.5)
    }

    private fun radix2Fft(real: DoubleArray, imag: DoubleArray, n: Int) {
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val ang = -2.0 * PI / len
            val wLenRe = cos(ang)
            val wLenIm = sin(ang)
            var i = 0
            while (i < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until half) {
                    val uRe = real[i + k]
                    val uIm = imag[i + k]
                    val vRe = real[i + k + half] * wRe - imag[i + k + half] * wIm
                    val vIm = real[i + k + half] * wIm + imag[i + k + half] * wRe
                    real[i + k] = uRe + vRe
                    imag[i + k] = uIm + vIm
                    real[i + k + half] = uRe - vRe
                    imag[i + k + half] = uIm - vIm
                    val nextWRe = wRe * wLenRe - wIm * wLenIm
                    wIm = wRe * wLenIm + wIm * wLenRe
                    wRe = nextWRe
                }
                i += len
            }
            len = len shl 1
        }
    }

    companion object {
        fun hzToErbRate(hz: Double): Double =
            21.4 * log10(0.00437 * hz.coerceAtLeast(1.0) + 1.0)

        fun erbRateToHz(erb: Double): Double =
            (10.0.pow(erb / 21.4) - 1.0) / 0.00437

        /**
         * Simplified smooth perceptual equal-loudness sensitivity curve peaking in the
         * ear-canal resonance region (2.5–4.5 kHz) to weight harshness vs sub-bass fairly.
         */
        fun iso226ApproxWeight(freqHz: Double): Double {
            val logF = log10(freqHz.coerceIn(20.0, 20000.0))
            // Peak sensitivity around ~3.3 kHz (log10 = 3.52), gentle roll-off in deep bass & ultra-HF
            val earCanalLift = 0.55 * exp(-((logF - 3.52) / 0.34).pow(2.0))
            val subBassRolloff = if (freqHz < 90.0) ((freqHz - 20.0) / 70.0).coerceIn(0.25, 1.0) else 1.0
            return (subBassRolloff * (0.85 + earCanalLift)).coerceIn(0.2, 1.5)
        }
    }
}
