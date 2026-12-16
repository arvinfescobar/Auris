package com.example.audio.analysis

import com.example.audio.nativeengine.NativeAAudioEngine
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * High-performance Radix-2 STFT analyzer kernel.
 * Uses native C++ (-O3) when libcinencci_aaudio.so is available, with an exact pure-Kotlin
 * fallback for JVM / Robolectric verification.
 */
class NativeSpectralKernel {

    private var nativeHandle: Long = 0L
    private val handleLock = Any()

    // Pure-Kotlin cached fallback tables (used only when native .so is absent, e.g. JVM tests)
    private var fbFftSize = 0
    private var fbWindowType = -1
    private var fbCoherentGain = 1.0
    private var fbWindow = FloatArray(0)
    private var fbBitRev = IntArray(0)
    private var fbCos = FloatArray(0)
    private var fbSin = FloatArray(0)
    private var fbRe = FloatArray(0)
    private var fbIm = FloatArray(0)
    private var fbReR = FloatArray(0)
    private var fbImR = FloatArray(0)

    init {
        if (NativeAAudioEngine.isNativeLoaded()) {
            nativeHandle = try {
                nativeCreateKernel()
            } catch (_: Throwable) {
                0L
            }
        }
    }

    val isUsingNative: Boolean
        get() = NativeAAudioEngine.isNativeLoaded() && nativeHandle != 0L

    fun computeLogSpectrum(
        leftSamples: FloatArray,
        rightSamples: FloatArray,
        fftSize: Int,
        sampleRateHz: Int,
        windowType: SpectralWindowType,
        channelMode: SpectralChannelMode,
        computeStereoRight: Boolean,
        minFreqHz: Float,
        maxFreqHz: Float,
        numBins: Int,
        outMainDb: FloatArray,
        outRightDb: FloatArray,
        outStats: FloatArray
    ): Boolean {
        synchronized(handleLock) {
            if (isUsingNative) {
                return try {
                    nativeComputeLogSpectrum(
                        handle = nativeHandle,
                        leftSamples = leftSamples,
                        rightSamples = rightSamples,
                        fftSize = fftSize,
                        sampleRateHz = sampleRateHz,
                        windowType = windowType.code,
                        channelMode = channelMode.code,
                        computeStereoRight = computeStereoRight,
                        minFreqHz = minFreqHz,
                        maxFreqHz = maxFreqHz,
                        numBins = numBins,
                        outMainDb = outMainDb,
                        outRightDb = outRightDb,
                        outStats = outStats
                    )
                } catch (_: Throwable) {
                    computeFallbackKotlin(
                        leftSamples, rightSamples, fftSize, sampleRateHz,
                        windowType, channelMode, computeStereoRight,
                        minFreqHz, maxFreqHz, numBins, outMainDb, outRightDb, outStats
                    )
                }
            }
            return computeFallbackKotlin(
                leftSamples, rightSamples, fftSize, sampleRateHz,
                windowType, channelMode, computeStereoRight,
                minFreqHz, maxFreqHz, numBins, outMainDb, outRightDb, outStats
            )
        }
    }

    fun release() {
        synchronized(handleLock) {
            if (nativeHandle != 0L && NativeAAudioEngine.isNativeLoaded()) {
                try {
                    nativeDestroyKernel(nativeHandle)
                } catch (_: Throwable) {}
                nativeHandle = 0L
            }
        }
    }

    private fun ensureFallbackPrepared(fftSize: Int, windowType: SpectralWindowType) {
        if (fbFftSize != fftSize) {
            fbFftSize = fftSize
            fbWindowType = -1
            fbWindow = FloatArray(fftSize)
            fbBitRev = IntArray(fftSize)
            fbRe = FloatArray(fftSize)
            fbIm = FloatArray(fftSize)
            fbReR = FloatArray(fftSize)
            fbImR = FloatArray(fftSize)

            var bits = 0
            while ((1 shl bits) < fftSize) bits++
            for (i in 0 until fftSize) {
                var rev = 0
                for (b in 0 until bits) {
                    if (((i shr b) and 1) != 0) rev = rev or (1 shl (bits - 1 - b))
                }
                fbBitRev[i] = rev
            }

            val half = fftSize / 2
            fbCos = FloatArray(half)
            fbSin = FloatArray(half)
            for (k in 0 until half) {
                val angle = -2.0 * PI * k / fftSize
                fbCos[k] = cos(angle).toFloat()
                fbSin[k] = sin(angle).toFloat()
            }
        }

        if (fbWindowType != windowType.code) {
            fbWindowType = windowType.code
            var sum = 0.0
            val denom = (fftSize - 1).toDouble()
            for (i in 0 until fftSize) {
                val t = i / denom
                val w = when (windowType) {
                    SpectralWindowType.HANN -> 0.5 * (1.0 - cos(2.0 * PI * t))
                    SpectralWindowType.HAMMING -> 0.54 - 0.46 * cos(2.0 * PI * t)
                    SpectralWindowType.BLACKMAN_HARRIS ->
                        0.35875 - 0.48829 * cos(2.0 * PI * t) + 0.14128 * cos(4.0 * PI * t) - 0.01168 * cos(6.0 * PI * t)
                    SpectralWindowType.RECTANGULAR -> 1.0
                }
                fbWindow[i] = w.toFloat()
                sum += w
            }
            fbCoherentGain = (sum * 0.5).coerceAtLeast(1.0)
        }
    }

    private fun fftInPlace(re: FloatArray, im: FloatArray, n: Int) {
        for (i in 0 until n) {
            val j = fbBitRev[i]
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val halfLen = len shr 1
            val tableStep = n / len
            var start = 0
            while (start < n) {
                var tableIdx = 0
                for (k in 0 until halfLen) {
                    val wr = fbCos[tableIdx]
                    val wi = fbSin[tableIdx]
                    tableIdx += tableStep
                    val evenIdx = start + k
                    val oddIdx = evenIdx + halfLen
                    val orVal = re[oddIdx]
                    val oiVal = im[oddIdx]
                    val tr = wr * orVal - wi * oiVal
                    val ti = wr * oiVal + wi * orVal
                    val er = re[evenIdx]
                    val ei = im[evenIdx]
                    re[oddIdx] = er - tr
                    im[oddIdx] = ei - ti
                    re[evenIdx] = er + tr
                    im[evenIdx] = ei + ti
                }
                start += len
            }
            len = len shl 1
        }
    }

    private fun mapBins(
        re: FloatArray,
        im: FloatArray,
        fftSize: Int,
        sampleRateHz: Int,
        coherentGain: Double,
        minFreqHz: Float,
        maxFreqHz: Float,
        numBins: Int,
        outDb: FloatArray
    ): Pair<Float, Float> {
        val nyquistBin = (fftSize / 2) - 1
        val sr = sampleRateHz.coerceAtLeast(8000).toDouble()
        val safeMinF = minFreqHz.toDouble().coerceIn(10.0, sr * 0.45)
        val safeMaxF = maxFreqHz.toDouble().coerceIn(safeMinF + 50.0, sr * 0.5)
        val logMin = log10(safeMinF)
        val logSpan = log10(safeMaxF) - logMin
        val invCoherent = 1.0 / coherentGain
        val binHz = sr / fftSize.toDouble()

        val startK = floor((safeMinF / sr) * fftSize).toInt().coerceIn(1, nyquistBin)
        val endK = ceil((safeMaxF / sr) * fftSize).toInt().coerceIn(startK, nyquistBin)
        var maxK = startK
        var peakMagSq = 0.0
        for (k in startK..endK) {
            val r = re[k].toDouble()
            val imv = im[k].toDouble()
            val sq = r * r + imv * imv
            if (sq > peakMagSq) {
                peakMagSq = sq
                maxK = k
            }
        }
        val peakAmp = sqrt(peakMagSq) * invCoherent
        val peakFreq = ((maxK.toDouble() * sr) / fftSize).toFloat()
        val peakDb = if (peakAmp > 1e-7) (20.0 * log10(peakAmp)).toFloat().coerceIn(-140f, 6f) else -140f

        for (i in 0 until numBins) {
            val f0 = 10.0.pow(logMin + (i.toDouble() / numBins) * logSpan)
            val f1 = 10.0.pow(logMin + ((i + 1).toDouble() / numBins) * logSpan)
            val fCenter = sqrt(f0 * f1)
            val k0 = floor(f0 / binHz).toInt().coerceIn(1, nyquistBin)
            val k1 = ceil(f1 / binHz).toInt().coerceIn(k0, nyquistBin)

            val bandAmp = if (k1 - k0 <= 1) {
                val exactK = (fCenter / binHz).coerceIn(1.0, nyquistBin.toDouble())
                val idxLo = floor(exactK).toInt().coerceIn(1, nyquistBin)
                val idxHi = (idxLo + 1).coerceAtMost(nyquistBin)
                val frac = exactK - idxLo
                val mLo = hypot(re[idxLo].toDouble(), im[idxLo].toDouble())
                val mHi = hypot(re[idxHi].toDouble(), im[idxHi].toDouble())
                (mLo * (1.0 - frac) + mHi * frac) * invCoherent
            } else {
                var maxSq = 0.0
                for (k in k0..k1) {
                    val r = re[k].toDouble()
                    val imv = im[k].toDouble()
                    val sq = r * r + imv * imv
                    if (sq > maxSq) maxSq = sq
                }
                sqrt(maxSq) * invCoherent
            }
            outDb[i] = if (bandAmp > 1e-7) (20.0 * log10(bandAmp)).toFloat().coerceIn(-140f, 6f) else -140f
        }
        return peakFreq to peakDb
    }

    private fun computeFallbackKotlin(
        leftSamples: FloatArray,
        rightSamples: FloatArray,
        fftSize: Int,
        sampleRateHz: Int,
        windowType: SpectralWindowType,
        channelMode: SpectralChannelMode,
        computeStereoRight: Boolean,
        minFreqHz: Float,
        maxFreqHz: Float,
        numBins: Int,
        outMainDb: FloatArray,
        outRightDb: FloatArray,
        outStats: FloatArray
    ): Boolean {
        if (fftSize !in SpectralConfig.SUPPORTED_FFT_SIZES && fftSize != 1024) return false
        if (leftSamples.size < fftSize || rightSamples.size < fftSize || outMainDb.size < numBins) return false

        ensureFallbackPrepared(fftSize, windowType)
        var sumSqL = 0.0
        var sumSqR = 0.0
        for (i in 0 until fftSize) {
            val l = leftSamples[i]
            val r = rightSamples[i]
            sumSqL += l * l.toDouble()
            sumSqR += r * r.toDouble()
            val sig = when (channelMode) {
                SpectralChannelMode.LEFT -> l
                SpectralChannelMode.RIGHT -> r
                SpectralChannelMode.MID -> 0.5f * (l + r)
                SpectralChannelMode.SIDE -> 0.5f * (l - r)
                SpectralChannelMode.LR_SUM -> 0.5f * (l + r)
            }
            val w = fbWindow[i]
            if (computeStereoRight) {
                fbRe[i] = l * w
                fbIm[i] = 0f
                fbReR[i] = r * w
                fbImR[i] = 0f
            } else {
                fbRe[i] = sig * w
                fbIm[i] = 0f
            }
        }

        fftInPlace(fbRe, fbIm, fftSize)
        var (peakFreq, peakDb) = mapBins(
            fbRe, fbIm, fftSize, sampleRateHz, fbCoherentGain, minFreqHz, maxFreqHz, numBins, outMainDb
        )
        if (computeStereoRight && outRightDb.size >= numBins) {
            fftInPlace(fbReR, fbImR, fftSize)
            val (peakFreqR, peakDbR) = mapBins(
                fbReR, fbImR, fftSize, sampleRateHz, fbCoherentGain, minFreqHz, maxFreqHz, numBins, outRightDb
            )
            if (peakDbR > peakDb) {
                peakDb = peakDbR
                peakFreq = peakFreqR
            }
        }
        if (outStats.size >= 4) {
            val rmsL = sqrt(sumSqL / fftSize)
            val rmsR = sqrt(sumSqR / fftSize)
            outStats[0] = peakFreq
            outStats[1] = peakDb
            outStats[2] = if (rmsL > 1e-7) (20.0 * log10(rmsL)).toFloat().coerceIn(-140f, 6f) else -140f
            outStats[3] = if (rmsR > 1e-7) (20.0 * log10(rmsR)).toFloat().coerceIn(-140f, 6f) else -140f
        }
        return true
    }

    private external fun nativeCreateKernel(): Long
    private external fun nativeDestroyKernel(handle: Long)
    private external fun nativeComputeLogSpectrum(
        handle: Long,
        leftSamples: FloatArray,
        rightSamples: FloatArray,
        fftSize: Int,
        sampleRateHz: Int,
        windowType: Int,
        channelMode: Int,
        computeStereoRight: Boolean,
        minFreqHz: Float,
        maxFreqHz: Float,
        numBins: Int,
        outMainDb: FloatArray,
        outRightDb: FloatArray,
        outStats: FloatArray
    ): Boolean
}
