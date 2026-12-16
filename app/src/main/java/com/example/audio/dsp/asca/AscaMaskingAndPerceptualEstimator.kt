package com.example.audio.dsp.asca

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Output of the perceptual analysis frame before controller attack/release smoothing.
 */
internal class AscaPerceptualEstimate {
    var isSignalActive: Boolean = false
    var activeBandCount: Int = 0
    var spectralCentroidHz: Double = 0.0
    var spectralFlatness: Double = 0.0
    var simultaneousMaskingExcessDb: Double = 0.0
    var transientFluxScore: Double = 0.0
    var postMaskingEnvelope: Double = 0.0
    var transientProtectionGain: Double = 1.0

    // Target bands (preallocated array of 5 bands)
    var bassFreqHz: Double = 135.0
    var bassQ: Double = 0.90
    var bassTargetGainDb: Double = 0.0
    var bassConfidence: Double = 0.0

    var midFreqHz: Double = 560.0
    var midQ: Double = 1.05
    var midTargetGainDb: Double = 0.0
    var midConfidence: Double = 0.0

    var harshFreqHz: Double = 3200.0
    var harshQ: Double = 2.40
    var harshTargetGainDb: Double = 0.0
    var harshScore: Double = 0.0
    var harshConfidence: Double = 0.0

    var sibFreqHz: Double = 6800.0
    var sibQ: Double = 2.60
    var sibTargetGainDb: Double = 0.0
    var sibScore: Double = 0.0
    var sibConfidence: Double = 0.0

    var refineFreqHz: Double = 8500.0
    var refineQ: Double = 0.71
    var refineTargetGainDb: Double = 0.0
    var refineConfidence: Double = 0.0

    var overallConfidence: Double = 0.0
}

/**
 * Implements ASCA's core auditory perception estimators on preallocated arrays:
 * - Simultaneous Masking Estimator (Schroeder/Zwicker critical-band spreading + tonality weighting)
 * - Temporal Masking Analyzer (onset flux + pre/post-masking transient preservation)
 * - Sibilance Detector (narrowband 5–9.8 kHz vocal consonant discrimination vs cymbals)
 * - Harshness Estimator (persistent 2–5.4 kHz tonal resonance vs smooth natural brightness)
 * - Spectral Separation & Bass/Midrange Refinement
 */
internal class AscaMaskingAndPerceptualEstimator {

    private val maskingThresholdDb = DoubleArray(ASCA_NUM_ERB_BANDS)
    private val excessOverMaskDb = DoubleArray(ASCA_NUM_ERB_BANDS)
    private val upwardMaskImpact = DoubleArray(ASCA_NUM_ERB_BANDS)

    // Temporal persistence & post-masking state across worker frames
    private var postMaskingEnv = 0.0
    private var harshPersistence = 0.0
    private var sibPersistence = 0.0
    private var lastFrameStepMs = 10.67

    val estimate = AscaPerceptualEstimate()

    fun reset() {
        maskingThresholdDb.fill(-120.0)
        excessOverMaskDb.fill(0.0)
        upwardMaskImpact.fill(0.0)
        postMaskingEnv = 0.0
        harshPersistence = 0.0
        sibPersistence = 0.0
    }

    fun evaluate(analyzer: AscaAuditoryAnalyzer) {
        val sr = analyzer.sampleRateHz.toDouble()
        lastFrameStepMs = (analyzer.longHopSize * 1000.0) / sr
        val postDecayCoeff = exp(-lastFrameStepMs / 88.0) // ~88 ms auditory post-masking time constant

        val rms = analyzer.rmsLinear
        val activeBands = analyzer.activeErbBands
        val isActive = rms > 1e-4 && activeBands >= 2
        estimate.isSignalActive = isActive
        estimate.activeBandCount = activeBands
        estimate.spectralCentroidHz = analyzer.spectralCentroidHz
        estimate.spectralFlatness = analyzer.globalFlatness

        if (!isActive || activeBands < 4) {
            // Silence or sparse single-tone calibration signal (e.g. 1 kHz THD+N test): strictly neutral bypass
            postMaskingEnv *= postDecayCoeff
            harshPersistence *= 0.80
            sibPersistence *= 0.80
            clearTargetsToNeutral()
            return
        }

        val bands = analyzer.erbBands
        val eDb = analyzer.erbEnergyDb
        val tonality = analyzer.erbTonality

        // 1. Temporal Masking & Transient Preservation
        val flux = analyzer.transientFluxSmoothed
        val signalEnergyNorm = (rms * 4.0).coerceIn(0.0, 1.0)
        val combinedExcitation = max(signalEnergyNorm, flux.coerceIn(0.0, 1.5))
        postMaskingEnv = if (combinedExcitation > postMaskingEnv) {
            0.55 * combinedExcitation + 0.45 * postMaskingEnv
        } else {
            postDecayCoeff * postMaskingEnv + (1.0 - postDecayCoeff) * combinedExcitation
        }
        // High transient flux triggers transient preservation (reduces gain modulation during musical attacks)
        val transientSeverity = ((flux - 0.38) / 0.65).coerceIn(0.0, 1.0)
        val transientProtection = 1.0 - 0.72 * transientSeverity
        estimate.transientFluxScore = flux.coerceIn(0.0, 1.5)
        estimate.postMaskingEnvelope = postMaskingEnv
        estimate.transientProtectionGain = transientProtection

        // 2. Simultaneous Masking Estimator (Critical-band Zwicker spreading)
        for (j in 0 until ASCA_NUM_ERB_BANDS) {
            var maxSpillLin = 1e-12
            val centerJ = bands[j].centerHz
            val erbJ = AscaAuditoryAnalyzer.hzToErbRate(centerJ)
            for (i in 0 until ASCA_NUM_ERB_BANDS) {
                if (i == j) continue
                val levelI = eDb[i]
                if (levelI <= -85.0) continue
                val erbI = AscaAuditoryAnalyzer.hzToErbRate(bands[i].centerHz)
                val deltaErb = erbJ - erbI
                // Spreading: upward masking (masking higher frequencies) is shallower than downward masking
                val slope = if (deltaErb > 0.0) {
                    // Upward masking flattens further at higher masker levels
                    (bands[i].upSpreadSlopeDbPerErb - max(0.0, (levelI + 30.0) * 0.16)).coerceIn(8.0, 24.0)
                } else {
                    bands[i].downSpreadSlopeDbPerErb
                }
                val toneOffset = tonality[i] * (14.5 + bands[i].index * 0.15) + (1.0 - tonality[i]) * 5.5
                val maskedDb = levelI - abs(deltaErb) * slope - toneOffset
                val lin = 10.0.pow(maskedDb / 10.0)
                if (lin > maxSpillLin) maxSpillLin = lin
            }
            val maskDb = 10.0 * kotlin.math.log10(maxSpillLin)
            maskingThresholdDb[j] = maskDb
            excessOverMaskDb[j] = (maskDb - eDb[j]).coerceAtLeast(0.0)
        }

        // Quantify how strongly each lower/mid band spills masking onto higher detail bands (j > i)
        upwardMaskImpact.fill(0.0)
        var bassMaskingAccumulator = 0.0
        var bassBandCount = 0
        var bassPeakWeightHz = 135.0
        var maxBassMaskImpact = 0.0

        var midMaskingAccumulator = 0.0
        var midBandCount = 0
        var midPeakWeightHz = 560.0
        var maxMidMaskImpact = 0.0

        var maxActiveBandDb = -120.0
        for (i in 0 until ASCA_NUM_ERB_BANDS) {
            if (eDb[i] > maxActiveBandDb) maxActiveBandDb = eDb[i]
        }
        val activeSignalFloorDb = (maxActiveBandDb - 28.0).coerceAtLeast(-72.0)

        var totalMaskingExcess = 0.0
        for (i in 0 until ASCA_NUM_ERB_BANDS - 1) {
            val fI = bands[i].centerHz
            if (eDb[i] <= activeSignalFloorDb) continue
            // Measure excess only against active higher critical bands (prevents empty FFT gaps from faking masking)
            var localImpact = 0.0
            for (j in (i + 1) until min(ASCA_NUM_ERB_BANDS, i + 4)) {
                if (eDb[j] > activeSignalFloorDb) {
                    val delta = (eDb[i] - eDb[j]).coerceAtLeast(0.0)
                    val threshold = if (fI < 260.0) 8.5 else 7.5
                    if (delta > threshold) {
                        localImpact += (delta - threshold).coerceAtMost(16.0)
                    }
                }
            }
            upwardMaskImpact[i] = localImpact
            totalMaskingExcess += localImpact

            if (fI in 65.0..250.0) {
                bassMaskingAccumulator += localImpact
                bassBandCount++
                if (localImpact > maxBassMaskImpact) {
                    maxBassMaskImpact = localImpact
                    bassPeakWeightHz = fI
                }
            } else if (fI in 260.0..1250.0) {
                midMaskingAccumulator += localImpact
                midBandCount++
                if (localImpact > maxMidMaskImpact) {
                    maxMidMaskImpact = localImpact
                    midPeakWeightHz = fI
                }
            }
        }
        estimate.simultaneousMaskingExcessDb = (totalMaskingExcess / 6.0).coerceIn(0.0, 24.0)

        // Compute weighted octave averages across ERB bands for broad spectral shape awareness
        val bassAvgDb = averageErbBandDb(bands, eDb, 55.0, 220.0)
        val lowMidAvgDb = averageErbBandDb(bands, eDb, 240.0, 700.0)
        val upperMidAvgDb = averageErbBandDb(bands, eDb, 800.0, 2800.0)
        val highAvgDb = averageErbBandDb(bands, eDb, 3000.0, min(14000.0, sr * 0.44))

        // Bass Management: strictly subtractive (<= -2.0 dB) only when excessive bass masks mid clarity
        val bassOverLowMid = (bassAvgDb - lowMidAvgDb)
        val bassDominanceGate = ((bassOverLowMid - 3.0) / 3.5).coerceIn(0.0, 1.0)
        val rawBassMaskStrength = (((maxBassMaskImpact - 3.5) / 14.0).coerceIn(0.0, 1.0)) * bassDominanceGate
        val rawBassTiltExcess = ((bassOverLowMid - 7.0) / 10.0).coerceIn(0.0, 1.0)
        val bassConf = (max(rawBassMaskStrength, rawBassTiltExcess) * transientProtection).coerceIn(0.0, 1.0)
        val bassGain = if (bassConf > 0.12) {
            (-2.0 * bassConf).coerceIn(-2.0, 0.0)
        } else 0.0
        estimate.bassFreqHz = bassPeakWeightHz.coerceIn(75.0, 230.0)
        estimate.bassQ = 0.92
        estimate.bassTargetGainDb = bassGain
        estimate.bassConfidence = bassConf

        // Midrange Masking / Separation Balance: bounded [-1.5 .. +1.5 dB]
        // Reduces muddy low-mid congestion (300-700 Hz) when masking upper mids; gentle lift only if deeply hollowed
        val mudExcess = (lowMidAvgDb - upperMidAvgDb)
        val rawMudMaskStrength = ((maxMidMaskImpact - 3.0) / 13.0).coerceIn(0.0, 1.0)
        val midDownConf = max(rawMudMaskStrength, ((mudExcess - 5.5) / 9.0).coerceIn(0.0, 1.0))
        val midHollowConf = ((-mudExcess - 7.5) / 10.0).coerceIn(0.0, 1.0)
        val midGain = when {
            midDownConf > 0.15 -> (-1.5 * midDownConf * transientProtection).coerceIn(-1.5, 0.0)
            midHollowConf > 0.25 && activeBands >= 8 -> (1.1 * midHollowConf * transientProtection).coerceIn(0.0, 1.5)
            else -> 0.0
        }
        estimate.midFreqHz = if (midGain <= 0.0) midPeakWeightHz.coerceIn(280.0, 950.0) else 1050.0
        estimate.midQ = 1.05
        estimate.midTargetGainDb = midGain
        estimate.midConfidence = max(midDownConf, midHollowConf).coerceIn(0.0, 1.0)

        // 3. Harshness Estimation (2.0 – 5.4 kHz persistent narrowband tonal resonance)
        val harshExcessOverNeighbors = (analyzer.harshBandEnergyDb - analyzer.harshNeighborFloorDb)
        val harshSpike = analyzer.harshPeakProminenceDb
        val harshToneFactor = (1.0 - analyzer.harshLocalFlatness).coerceIn(0.0, 1.0)
        val eqLoudnessWeight = AscaAuditoryAnalyzer.iso226ApproxWeight(analyzer.harshPeakFreqHz)

        // Broadband flat continuum naturally exhibits ~5-6 dB max-over-mean bin jitter; genuine harsh resonances exceed both ~6.5 dB peak prominence AND neighbor spectral balance
        val harshNeighborGate = ((harshExcessOverNeighbors + 0.5) / 3.0).coerceIn(0.20, 1.0)
        val rawHarshInstant = (
            ((harshSpike - 6.4) / 8.5).coerceIn(0.0, 1.0) * 0.52 +
                ((harshExcessOverNeighbors - 2.8) / 8.5).coerceIn(0.0, 1.0) * 0.48
            ) * (0.15 + 0.85 * harshToneFactor) * harshNeighborGate * eqLoudnessWeight.coerceIn(0.7, 1.35)

        // Temporal persistence prevents short percussive transients from triggering harshness cuts
        harshPersistence = if (rawHarshInstant > harshPersistence) {
            0.35 * rawHarshInstant + 0.65 * harshPersistence
        } else {
            0.18 * rawHarshInstant + 0.82 * harshPersistence
        }
        val harshScore = (harshPersistence * transientProtection).coerceIn(0.0, 1.0)
        estimate.harshScore = harshScore
        estimate.harshFreqHz = analyzer.harshPeakFreqHz.coerceIn(2050.0, min(5350.0, sr * 0.42))
        estimate.harshQ = (1.8 + 1.5 * ((harshSpike - 5.5) / 10.0).coerceIn(0.0, 1.0)).coerceIn(1.8, 3.3)
        estimate.harshTargetGainDb = if (harshScore > 0.16) (-3.0 * harshScore).coerceIn(-3.0, 0.0) else 0.0
        estimate.harshConfidence = harshScore

        // 4. Sibilance Detection (5.0 – 9.8 kHz concentrated vocal friction vs cymbals/noise)
        val sibEnabledNyquist = sr >= 24000.0
        if (sibEnabledNyquist && analyzer.sibBandEnergyDb > -88.0) {
            val sibExcessOverNeighbors = (analyzer.sibBandEnergyDb - analyzer.sibNeighborFloorDb)
            val sibSpike = analyzer.sibPeakProminenceDb
            val sibToneFocus = (1.0 - analyzer.sibLocalFlatness).coerceIn(0.0, 1.0)
            // Cymbals have wide broadband dispersion & sharp initial onset flux -> suppress false cymbal triggers
            val cymbalSpreadPenalty = if (analyzer.sibLocalFlatness > 0.62 && flux > 0.52) 0.35 else 1.0
            val sibNeighborGate = ((sibExcessOverNeighbors + 0.5) / 3.0).coerceIn(0.20, 1.0)
            val rawSibInstant = (
                ((sibSpike - 6.2) / 8.5).coerceIn(0.0, 1.0) * 0.50 +
                    ((sibExcessOverNeighbors - 2.8) / 8.5).coerceIn(0.0, 1.0) * 0.50
                ) * (0.15 + 0.85 * sibToneFocus) * sibNeighborGate * cymbalSpreadPenalty

            // Sustained consonant envelope (faster attack than harshness, ~25 ms build)
            sibPersistence = if (rawSibInstant > sibPersistence) {
                0.55 * rawSibInstant + 0.45 * sibPersistence
            } else {
                0.28 * rawSibInstant + 0.72 * sibPersistence
            }
            val sibTransientSafety = 1.0 - 0.55 * transientSeverity
            val sibScore = (sibPersistence * sibTransientSafety).coerceIn(0.0, 1.0)
            estimate.sibScore = sibScore
            estimate.sibFreqHz = analyzer.sibPeakFreqHz.coerceIn(5100.0, min(9700.0, sr * 0.43))
            estimate.sibQ = (2.0 + 1.6 * ((sibSpike - 5.5) / 10.0).coerceIn(0.0, 1.0)).coerceIn(2.0, 3.6)
            estimate.sibTargetGainDb = if (sibScore > 0.14) (-3.0 * sibScore).coerceIn(-3.0, 0.0) else 0.0
            estimate.sibConfidence = sibScore
        } else {
            sibPersistence *= 0.75
            estimate.sibScore = 0.0
            estimate.sibTargetGainDb = 0.0
            estimate.sibConfidence = 0.0
        }

        // 5. Spectral Separation & Broad Tonal Refinement (+/- 1.5 dB limit, broadband music only)
        val spectralTiltDb = highAvgDb - upperMidAvgDb
        val dullConf = if (activeBands >= 7) ((-spectralTiltDb - 6.5) / 10.0).coerceIn(0.0, 1.0) else 0.0
        val excessiveAirConf = if (activeBands >= 7) ((spectralTiltDb - 6.0) / 10.0).coerceIn(0.0, 1.0) else 0.0
        val refineGain = when {
            dullConf > 0.25 && estimate.sibConfidence < 0.25 -> (1.35 * dullConf * transientProtection).coerceIn(0.0, 1.5)
            excessiveAirConf > 0.25 -> (-1.5 * excessiveAirConf * transientProtection).coerceIn(-1.5, 0.0)
            else -> 0.0
        }
        estimate.refineFreqHz = min(9000.0, sr * 0.40)
        estimate.refineQ = 0.71
        estimate.refineTargetGainDb = refineGain
        estimate.refineConfidence = max(dullConf, excessiveAirConf).coerceIn(0.0, 1.0)

        estimate.overallConfidence = max(
            max(bassConf, estimate.midConfidence),
            max(max(estimate.harshConfidence, estimate.sibConfidence), estimate.refineConfidence)
        ).coerceIn(0.0, 1.0)
    }

    private fun clearTargetsToNeutral() {
        estimate.simultaneousMaskingExcessDb = 0.0
        estimate.transientFluxScore = 0.0
        estimate.postMaskingEnvelope = postMaskingEnv
        estimate.transientProtectionGain = 1.0
        estimate.bassTargetGainDb = 0.0
        estimate.bassConfidence = 0.0
        estimate.midTargetGainDb = 0.0
        estimate.midConfidence = 0.0
        estimate.harshTargetGainDb = 0.0
        estimate.harshScore = 0.0
        estimate.harshConfidence = 0.0
        estimate.sibTargetGainDb = 0.0
        estimate.sibScore = 0.0
        estimate.sibConfidence = 0.0
        estimate.refineTargetGainDb = 0.0
        estimate.refineConfidence = 0.0
        estimate.overallConfidence = 0.0
    }

    private fun averageErbBandDb(
        bands: Array<AscaErbBandDef>,
        energyDb: DoubleArray,
        minHz: Double,
        maxHz: Double
    ): Double {
        var sum = 0.0
        var count = 0
        for (i in 0 until ASCA_NUM_ERB_BANDS) {
            val c = bands[i].centerHz
            if (c in minHz..maxHz && energyDb[i] > -100.0) {
                sum += energyDb[i]
                count++
            }
        }
        return if (count > 0) sum / count else -90.0
    }
}
