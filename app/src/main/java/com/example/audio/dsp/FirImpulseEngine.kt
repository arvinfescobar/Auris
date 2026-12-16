package com.example.audio.dsp

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Build
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class LoadedImpulseResponse(
    val profileName: String,
    val isCustomFile: Boolean,
    val sampleRateHz: Int,
    val channels: Int,
    val leftTaps: DoubleArray,
    val rightTaps: DoubleArray,
    val originalSampleRateHz: Int = sampleRateHz,
    val originalSampleCount: Int = leftTaps.size,
    val sourceUri: String? = null,
    val isResampledProcessingCopy: Boolean = false
) {
    val tapCount: Int get() = leftTaps.size
    val durationMs: Float get() = if (sampleRateHz > 0) (tapCount * 1000f) / sampleRateHz else 0f
}

/**
 * Adaptive, device-aware FIR Convolution Engine with strict preservation of custom .WAV IRs.
 *
 * - Evaluates actual device convolution capability (CPU arch/cores, free RAM/memory pressure,
 *   output sample rate, audio buffer size & deadline, active route, and timed benchmark runs).
 * - Built-in IR profiles automatically scale across progressively verified tap counts
 *   (4,096 -> 16,384 -> 65,536 -> 262,144 -> 524,288 -> 1,048,576 -> 2,097,152 -> 4,194,304+).
 * - User-imported custom .WAV IRs are NEVER truncated, normalized, trimmed, EQ'd, or auto-modified.
 *   Pre-activation validation checks full memory & CPU headroom before activation, retaining the
 *   previous valid FIR state if a custom IR exceeds safe real-time device capability.
 * - Uses native C++ lock-free NUPOLS Partitioned FFT + Direct FIR (via KissFFT) when loaded,
 *   with an allocation-free Kotlin Partitioned Overlap-Save FFT engine fallback for JVM/testing.
 */
class FirImpulseEngine(private val context: Context? = null) {

    companion object {
        const val DIRECT_FIR_THRESHOLD_TAPS = 256
        const val DEFAULT_FALLBACK_BUILTIN_TAPS = 4096

        val ADAPTIVE_TAP_TARGETS = listOf(
            4096,
            16384,
            65536,
            262144,
            524288,
            1048576,
            2097152,
            4194304
        )

        val BUILTIN_TARGETS = listOf(
            "Harman In-Ear 2019v2 Target",
            "Diffuse Field Flat (KEMAR)",
            "Studio Room Early Reflections",
            "Studio Room IR",
            "Analog 300B Triode Voicing",
            "Dirac Identity (Unity Impulse)"
        )

        /**
         * In-place Radix-2 Cooley-Tukey FFT (inverse = true computes IFFT scaled by 1/N).
         */
        fun fft(real: DoubleArray, imag: DoubleArray, inverse: Boolean = false) {
            val n = real.size
            if (n <= 1 || (n and (n - 1)) != 0) return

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
            val sign = if (inverse) 1.0 else -1.0
            while (len <= n) {
                val half = len shr 1
                val ang = sign * 2.0 * PI / len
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

            if (inverse) {
                val invN = 1.0 / n
                for (i in 0 until n) {
                    real[i] *= invN
                    imag[i] *= invN
                }
            }
        }

        private fun smoothLogAnchorGainDb(freqHz: Double, anchors: List<Pair<Double, Double>>): Double {
            if (anchors.isEmpty()) return 0.0
            if (freqHz <= anchors.first().first) return anchors.first().second
            if (freqHz >= anchors.last().first) return anchors.last().second
            val logF = ln(freqHz)
            for (i in 0 until anchors.lastIndex) {
                val (f0, g0) = anchors[i]
                val (f1, g1) = anchors[i + 1]
                if (freqHz <= f1) {
                    val t = ((logF - ln(f0)) / (ln(f1) - ln(f0)).coerceAtLeast(1e-6)).coerceIn(0.0, 1.0)
                    val cosineT = 0.5 * (1.0 - cos(PI * t))
                    return g0 + (g1 - g0) * cosineT
                }
            }
            return anchors.last().second
        }

        fun buildKernelFromTargetDb(
            sampleRate: Int,
            tapCount: Int = 513,
            gainDbAtFreq: (Double) -> Double
        ): DoubleArray {
            val clampedCount = tapCount.coerceAtLeast(33)
            var fftSize = 4096
            while (fftSize < clampedCount * 2 && fftSize < 32768) {
                fftSize = fftSize shl 1
            }
            val real = DoubleArray(fftSize)
            val imag = DoubleArray(fftSize)
            val nyquist = sampleRate / 2.0

            for (k in 0..fftSize / 2) {
                val freq = (k.toDouble() * sampleRate) / fftSize
                val db = gainDbAtFreq(freq.coerceIn(20.0, nyquist))
                val mag = 10.0.pow(db / 20.0)
                real[k] = mag
                imag[k] = 0.0
                if (k in 1 until fftSize / 2) {
                    real[fftSize - k] = mag
                    imag[fftSize - k] = 0.0
                }
            }

            fft(real, imag, inverse = true)
            val half = clampedCount / 2
            val taps = DoubleArray(clampedCount)
            for (n in 0 until clampedCount) {
                val idx = (n - half + fftSize) % fftSize
                val w = 0.5 * (1.0 - cos(2.0 * PI * n / (clampedCount - 1)))
                taps[n] = real[idx] * w
            }
            // Calibrate post-window reference gain at 1 kHz so passband output matches target dB across all sample rates
            val refFreq = 1000.0.coerceIn(20.0, (nyquist * 0.8).coerceAtLeast(25.0))
            val refW = 2.0 * PI * refFreq / sampleRate.coerceIn(8000, 768000)
            var reRef = 0.0
            var imRef = 0.0
            for (n in 0 until clampedCount) {
                reRef += taps[n] * cos(refW * n)
                imRef -= taps[n] * sin(refW * n)
            }
            val actualRefMag = kotlin.math.sqrt(reRef * reRef + imRef * imRef)
            val targetRefMag = 10.0.pow(gainDbAtFreq(refFreq) / 20.0)
            if (actualRefMag > 1e-6 && targetRefMag.isFinite()) {
                val cal = (targetRefMag / actualRefMag).coerceIn(0.5, 2.0)
                for (n in 0 until clampedCount) {
                    taps[n] *= cal
                }
            }
            return taps
        }

        fun createBuiltInImpulse(
            profileName: String,
            sampleRate: Int,
            adaptiveTapBudget: Int = DEFAULT_FALLBACK_BUILTIN_TAPS
        ): LoadedImpulseResponse {
            val sr = sampleRate.coerceIn(8000, 768000)
            val budget = adaptiveTapBudget.coerceAtLeast(65)
            val srFactor = (sr / 48000.0).coerceIn(1.0, 4.0)
            val baseLen = when {
                budget >= 65536 -> 4097
                budget >= 16384 -> 2049
                budget >= 4096 -> 1025
                else -> 257
            }
            val rawTargetLen = ((baseLen * srFactor).toInt() or 1).coerceAtMost(8193)
            val eqKernelLen = rawTargetLen.coerceAtMost(budget)

            var leftTaps: DoubleArray
            var rightTaps: DoubleArray? = null
            var ch = 1

            when {
                profileName.contains("Harman", ignoreCase = true) -> {
                    val anchors = listOf(
                        20.0 to 4.8,
                        40.0 to 4.5,
                        120.0 to 0.0,
                        220.0 to -1.2,
                        1000.0 to 0.0,
                        3000.0 to 3.0,
                        6000.0 to 1.0,
                        10000.0 to -0.5,
                        16000.0 to -1.0,
                        20000.0 to -1.5,
                        22500.0 to -1.7
                    )
                    leftTaps = buildKernelFromTargetDb(sr, eqKernelLen) { f ->
                        smoothLogAnchorGainDb(f.coerceIn(20.0, 22500.0), anchors)
                    }
                }
                profileName.contains("Diffuse Field", ignoreCase = true) -> {
                    val anchors = listOf(
                        20.0 to 0.0,
                        100.0 to 0.0,
                        1000.0 to 0.5,
                        3200.0 to 3.0,
                        10000.0 to -0.5,
                        16000.0 to -1.0,
                        20000.0 to -1.2,
                        22500.0 to -1.4
                    )
                    leftTaps = buildKernelFromTargetDb(sr, eqKernelLen) { f ->
                        smoothLogAnchorGainDb(f.coerceIn(20.0, 22500.0), anchors)
                    }
                }
                profileName.equals("Studio Room IR", ignoreCase = true) -> {
                    // Physically calibrated 20 Hz - 20 kHz Studio Control Room IR:
                    // Stage 1: Direct Sound + Stage 2: Sample-rate-invariant 3D Early Reflections + Stage 3: Dual-band Late Reverberation
                    ch = 2
                    val nTaps = budget
                    val tapsL = DoubleArray(nTaps)
                    val tapsR = DoubleArray(nTaps)
                    tapsL[0] = 0.84
                    tapsR[0] = 0.84

                    val erEnd = ((0.038 * sr).roundToInt() + 1).coerceIn(2, nTaps)
                    val erL = DoubleArray(erEnd)
                    val erR = DoubleArray(erEnd)
                    val earlyRefsL = listOf(
                        0.0021 to 0.135, 0.0043 to -0.105, 0.0069 to 0.088,
                        0.0098 to -0.072, 0.0136 to 0.058, 0.0179 to -0.046,
                        0.0226 to 0.036, 0.0278 to -0.028, 0.0329 to 0.020
                    )
                    val earlyRefsR = listOf(
                        0.0025 to -0.128, 0.0049 to 0.102, 0.0076 to -0.084,
                        0.0108 to 0.069, 0.0147 to -0.055, 0.0191 to 0.044,
                        0.0241 to -0.034, 0.0294 to 0.026, 0.0346 to -0.019
                    )
                    earlyRefsL.forEach { (sec, amp) ->
                        val idx = (sec * sr).roundToInt()
                        if (idx in 1 until erEnd) erL[idx] += amp
                    }
                    earlyRefsR.forEach { (sec, amp) ->
                        val idx = (sec * sr).roundToInt()
                        if (idx in 1 until erEnd) erR[idx] += amp
                    }

                    // Sample-rate-invariant wall absorption low-pass (~7.5 kHz) + 12 Hz DC block on reflections
                    val erWallAlpha = exp(-2.0 * PI * 7500.0 / sr)
                    val erWallRef48k = exp(-2.0 * PI * 7500.0 / 48000.0)
                    val erEnergyNorm = sqrt(
                        ((1.0 + erWallAlpha) / (1.0 - erWallAlpha).coerceAtLeast(1e-6)) *
                            ((1.0 - erWallRef48k) / (1.0 + erWallRef48k))
                    )
                    val dcBlockAlpha = exp(-2.0 * PI * 12.0 / sr)
                    var erLpL = 0.0
                    var erLpR = 0.0
                    var erDcX1L = 0.0
                    var erDcY1L = 0.0
                    var erDcX1R = 0.0
                    var erDcY1R = 0.0
                    for (i in 1 until erEnd) {
                        erLpL = erLpL * erWallAlpha + erL[i] * (1.0 - erWallAlpha)
                        erLpR = erLpR * erWallAlpha + erR[i] * (1.0 - erWallAlpha)
                        val dcL = erLpL - erDcX1L + dcBlockAlpha * erDcY1L
                        erDcX1L = erLpL; erDcY1L = dcL
                        val dcR = erLpR - erDcX1R + dcBlockAlpha * erDcY1R
                        erDcX1R = erLpR; erDcY1R = dcR
                        tapsL[i] += dcL * erEnergyNorm
                        tapsR[i] += dcR * erEnergyNorm
                    }

                    // Late Reverberation: smooth Hann onset (16 ms -> 32 ms), dual-band RT60 (0.56s mid, 0.25s air), decorrelated L/R
                    val tailStart = (0.016 * sr).roundToInt().coerceAtLeast(32)
                    val fadeSamples = (0.016 * sr).roundToInt().coerceAtLeast(16)
                    val decayMid = 6.907755 / (0.56 * sr).coerceAtLeast(512.0)
                    val decayHigh = 6.907755 / (0.25 * sr).coerceAtLeast(256.0)
                    val splitLpAlpha = exp(-2.0 * PI * 2600.0 / sr)
                    val airLpAlpha = exp(-2.0 * PI * 15500.0 / sr)
                    // Filtered noise power per sample already scales ~ 1/sr, so summed tail energy over fixed RT60 is invariant at constant scale
                    val tailBaseScale = 0.022

                    var rngL = 0x13579BDFu
                    var rngR = 0x2468ACE0u
                    var midLpL = 0.0
                    var midLpR = 0.0
                    var airLpL = 0.0
                    var airLpR = 0.0
                    var tailDcX1L = 0.0
                    var tailDcY1L = 0.0
                    var tailDcX1R = 0.0
                    var tailDcY1R = 0.0

                    for (i in tailStart until nTaps) {
                        rngL = rngL * 1664525u + 1013904223u
                        val uL1 = ((rngL.toInt() ushr 8) / 8388608.0) - 1.0
                        rngL = rngL * 1664525u + 1013904223u
                        val uL2 = ((rngL.toInt() ushr 8) / 8388608.0) - 1.0
                        val noiseL = 0.7071 * (uL1 + uL2)

                        rngR = rngR * 1664525u + 1013904223u
                        val uR1 = ((rngR.toInt() ushr 8) / 8388608.0) - 1.0
                        rngR = rngR * 1664525u + 1013904223u
                        val uR2 = ((rngR.toInt() ushr 8) / 8388608.0) - 1.0
                        val noiseR = 0.7071 * (uR1 + uR2)

                        midLpL = midLpL * splitLpAlpha + noiseL * (1.0 - splitLpAlpha)
                        midLpR = midLpR * splitLpAlpha + noiseR * (1.0 - splitLpAlpha)
                        val hiRawL = noiseL - midLpL
                        val hiRawR = noiseR - midLpR
                        airLpL = airLpL * airLpAlpha + hiRawL * (1.0 - airLpAlpha)
                        airLpR = airLpR * airLpAlpha + hiRawR * (1.0 - airLpAlpha)

                        val age = (i - tailStart).toDouble()
                        val fadeIn = 0.5 * (1.0 - cos(PI * (age / fadeSamples).coerceIn(0.0, 1.0)))
                        val envMid = exp(-decayMid * age)
                        val envHigh = exp(-decayHigh * age)

                        val rawTailL = (midLpL * envMid + airLpL * envHigh * 0.72) * fadeIn * tailBaseScale
                        val rawTailR = (midLpR * envMid + airLpR * envHigh * 0.72) * fadeIn * tailBaseScale

                        val dcTailL = rawTailL - tailDcX1L + dcBlockAlpha * tailDcY1L
                        tailDcX1L = rawTailL; tailDcY1L = dcTailL
                        val dcTailR = rawTailR - tailDcX1R + dcBlockAlpha * tailDcY1R
                        tailDcX1R = rawTailR; tailDcY1R = dcTailR

                        tapsL[i] += dcTailL
                        tapsR[i] += dcTailR
                    }

                    var energySumL = 0.0
                    var energySumR = 0.0
                    for (i in 1 until nTaps) {
                        energySumL += tapsL[i] * tapsL[i]
                        energySumR += tapsR[i] * tapsR[i]
                    }
                    val maxReverbEnergy = maxOf(energySumL, energySumR)
                    if (maxReverbEnergy > 0.34) {
                        val reverbScale = sqrt(0.34 / maxReverbEnergy)
                        for (i in 1 until nTaps) {
                            tapsL[i] *= reverbScale
                            tapsR[i] *= reverbScale
                        }
                    }
                    leftTaps = tapsL
                    rightTaps = tapsR
                }
                profileName.contains("Early Reflections", ignoreCase = true) ||
                    profileName.contains("Acoustic", ignoreCase = true) ||
                    profileName.contains("Hall", ignoreCase = true) ||
                    profileName.contains("Room", ignoreCase = true) -> {
                    ch = 2
                    val nTaps = budget.coerceAtMost(maxOf(4096, (sr * 0.16).roundToInt()))
                    val tapsL = DoubleArray(nTaps)
                    val tapsR = DoubleArray(nTaps)
                    tapsL[0] = 0.88
                    tapsR[0] = 0.88
                    val reflectionsL = listOf(
                        0.0018 to 0.14, 0.0031 to -0.10, 0.0052 to 0.075,
                        0.0078 to -0.05, 0.0124 to 0.032, 0.0172 to -0.022, 0.0228 to 0.016
                    )
                    val reflectionsR = listOf(
                        0.0022 to -0.13, 0.0037 to 0.095, 0.0061 to -0.07,
                        0.0089 to 0.045, 0.0138 to -0.03, 0.0189 to 0.020, 0.0246 to -0.015
                    )
                    val erL = DoubleArray(nTaps)
                    val erR = DoubleArray(nTaps)
                    reflectionsL.forEach { (delaySec, amp) ->
                        val idx = (delaySec * sr).roundToInt()
                        if (idx in 1 until nTaps) erL[idx] += amp
                    }
                    reflectionsR.forEach { (delaySec, amp) ->
                        val idx = (delaySec * sr).roundToInt()
                        if (idx in 1 until nTaps) erR[idx] += amp
                    }
                    val erAlpha = exp(-2.0 * PI * 8500.0 / sr)
                    val erAlphaRef48k = exp(-2.0 * PI * 8500.0 / 48000.0)
                    val erEnergyNorm = sqrt(
                        ((1.0 + erAlpha) / (1.0 - erAlpha).coerceAtLeast(1e-6)) *
                            ((1.0 - erAlphaRef48k) / (1.0 + erAlphaRef48k))
                    )
                    val dcAlpha = exp(-2.0 * PI * 12.0 / sr)
                    var lpL = 0.0; var lpR = 0.0
                    var dcX1L = 0.0; var dcY1L = 0.0
                    var dcX1R = 0.0; var dcY1R = 0.0
                    for (i in 1 until nTaps) {
                        lpL = lpL * erAlpha + erL[i] * (1.0 - erAlpha)
                        lpR = lpR * erAlpha + erR[i] * (1.0 - erAlpha)
                        val dL = lpL - dcX1L + dcAlpha * dcY1L
                        dcX1L = lpL; dcY1L = dL
                        val dR = lpR - dcX1R + dcAlpha * dcY1R
                        dcX1R = lpR; dcY1R = dR
                        tapsL[i] = dL * erEnergyNorm
                        tapsR[i] = dR * erEnergyNorm
                    }
                    leftTaps = tapsL
                    rightTaps = tapsR
                }
                profileName.contains("300B", ignoreCase = true) || profileName.contains("Triode", ignoreCase = true) -> {
                    val anchors = listOf(
                        20.0 to 1.5,
                        80.0 to 1.4,
                        400.0 to 0.3,
                        3000.0 to -0.2,
                        10000.0 to -1.0,
                        20000.0 to -1.8,
                        22500.0 to -2.0
                    )
                    leftTaps = buildKernelFromTargetDb(sr, eqKernelLen) { f ->
                        smoothLogAnchorGainDb(f.coerceIn(20.0, 22500.0), anchors)
                    }
                }
                else -> {
                    // Dirac Identity (Unity Impulse): exact causal unity impulse spanning adaptive tap budget
                    leftTaps = DoubleArray(budget).apply { this[0] = 1.0 }
                }
            }

            return LoadedImpulseResponse(
                profileName = profileName,
                isCustomFile = false,
                sampleRateHz = sr,
                channels = ch,
                leftTaps = leftTaps,
                rightTaps = rightTaps ?: leftTaps.copyOf(),
                originalSampleRateHz = sr,
                originalSampleCount = leftTaps.size
            )
        }

        /**
         * Strictly parses RIFF WAV bytes (8/16/24/32-bit PCM int, 32/64-bit IEEE float,
         * and WAVE_FORMAT_EXTENSIBLE) with ZERO truncation, ZERO automatic normalization,
         * ZERO silence trimming, ZERO EQ, and full preservation of original sample count & metadata.
         */
        fun parseWavBytes(
            bytes: ByteArray,
            name: String,
            sourceUri: String? = null
        ): LoadedImpulseResponse? {
            if (bytes.size < 44) return null
            if (String(bytes, 0, 4) != "RIFF" || String(bytes, 8, 4) != "WAVE") return null

            var audioFormat = 1
            var subFormatCode = 0
            var numChannels = 1
            var sampleRate = 48000
            var bitsPerSample = 16
            var dataOffset = -1
            var dataSize = 0

            var pos = 12
            while (pos + 8 <= bytes.size) {
                val chunkId = String(bytes, pos, 4)
                val chunkSizeLong = leUInt(bytes, pos + 4)
                val availableBytes = (bytes.size - (pos + 8)).toLong()
                val clampedChunkSize = minOf(chunkSizeLong, availableBytes).toInt().coerceAtLeast(0)
                when (chunkId) {
                    "fmt " -> if (clampedChunkSize >= 16) {
                        audioFormat = leShort(bytes, pos + 8)
                        numChannels = leShort(bytes, pos + 10).coerceAtLeast(1)
                        sampleRate = leInt(bytes, pos + 12).coerceAtLeast(1)
                        bitsPerSample = leShort(bytes, pos + 22).coerceAtLeast(8)
                        if (audioFormat == 0xFFFE && clampedChunkSize >= 40) {
                            subFormatCode = leShort(bytes, pos + 8 + 24)
                        }
                    }
                    "data" -> {
                        dataOffset = pos + 8
                        dataSize = clampedChunkSize
                        break
                    }
                }
                val step = 8L + chunkSizeLong + (chunkSizeLong and 1L)
                if (step <= 8L || pos + step > bytes.size) break
                pos += step.toInt()
            }

            if (dataOffset < 0 || dataSize <= 0) return null
            val bytesPerSample = (bitsPerSample / 8).coerceAtLeast(1)
            val frameSize = bytesPerSample * numChannels
            if (frameSize <= 0) return null

            val totalFrames = (dataSize / frameSize)
            if (totalFrames <= 0) return null

            val effectiveFormat = if (audioFormat == 0xFFFE && subFormatCode != 0) subFormatCode else audioFormat
            val isFloat = effectiveFormat == 3

            val left = DoubleArray(totalFrames)
            val right = DoubleArray(totalFrames)

            for (f in 0 until totalFrames) {
                val frameStart = dataOffset + f * frameSize
                val channelsToRead = minOf(numChannels, 2)
                for (ch in 0 until channelsToRead) {
                    val sOff = frameStart + ch * bytesPerSample
                    if (sOff + bytesPerSample > bytes.size) break
                    val sampleVal = when {
                        isFloat && bitsPerSample == 64 -> {
                            java.lang.Double.longBitsToDouble(leLong(bytes, sOff))
                        }
                        isFloat && bitsPerSample == 32 -> {
                            java.lang.Float.intBitsToFloat(leInt(bytes, sOff)).toDouble()
                        }
                        bitsPerSample == 8 -> {
                            ((bytes[sOff].toInt() and 0xFF) - 128) / 128.0
                        }
                        bitsPerSample == 16 -> {
                            leSignedShort(bytes, sOff) / 32768.0
                        }
                        bitsPerSample == 24 -> {
                            val b0 = bytes[sOff].toInt() and 0xFF
                            val b1 = bytes[sOff + 1].toInt() and 0xFF
                            val b2 = bytes[sOff + 2].toInt()
                            val signed24 = (b2 shl 16) or (b1 shl 8) or b0
                            signed24 / 8388608.0
                        }
                        bitsPerSample == 32 -> {
                            leInt(bytes, sOff) / 2147483648.0
                        }
                        else -> leSignedShort(bytes, sOff) / 32768.0
                    }
                    val safeSample = if (sampleVal.isFinite()) sampleVal else 0.0
                    if (ch == 0) left[f] = safeSample else right[f] = safeSample
                }
                if (numChannels == 1) {
                    right[f] = left[f]
                }
            }

            // Strictly preserve raw amplitude, sample count, sample rate, and channel count untouched.
            return LoadedImpulseResponse(
                profileName = name,
                isCustomFile = true,
                sampleRateHz = sampleRate,
                channels = numChannels,
                leftTaps = left,
                rightTaps = right,
                originalSampleRateHz = sampleRate,
                originalSampleCount = totalFrames,
                sourceUri = sourceUri,
                isResampledProcessingCopy = false
            )
        }

        /**
         * Creates an explicit user-confirmed resampled processing copy while preserving
         * original sample rate & sample count metadata intact and never mutating the source IR.
         */
        fun createResampledProcessingCopy(
            source: LoadedImpulseResponse,
            targetSampleRateHz: Int
        ): LoadedImpulseResponse {
            val dstSr = targetSampleRateHz.coerceIn(8000, 768000)
            if (source.sampleRateHz == dstSr || source.tapCount <= 1) {
                return source.copy(
                    leftTaps = source.leftTaps.copyOf(),
                    rightTaps = source.rightTaps.copyOf()
                )
            }
            val ratio = dstSr.toDouble() / source.sampleRateHz.toDouble()
            val outLen = maxOf(1, (source.tapCount * ratio).roundToInt())
            val resampledL = DoubleArray(outLen)
            val resampledR = DoubleArray(outLen)
            val invGainComp = if (ratio > 0.0) 1.0 / ratio else 1.0

            for (i in 0 until outLen) {
                val srcPos = i / ratio
                val idx0 = srcPos.toInt().coerceIn(0, source.tapCount - 1)
                val idx1 = (idx0 + 1).coerceAtMost(source.tapCount - 1)
                val frac = srcPos - idx0
                resampledL[i] = (source.leftTaps[idx0] * (1.0 - frac) + source.leftTaps[idx1] * frac) * invGainComp
                resampledR[i] = (source.rightTaps[idx0] * (1.0 - frac) + source.rightTaps[idx1] * frac) * invGainComp
            }

            return LoadedImpulseResponse(
                profileName = "${source.profileName} (${dstSr / 1000}k Copy)",
                isCustomFile = true,
                sampleRateHz = dstSr,
                channels = source.channels,
                leftTaps = resampledL,
                rightTaps = resampledR,
                originalSampleRateHz = source.originalSampleRateHz,
                originalSampleCount = source.originalSampleCount,
                sourceUri = source.sourceUri,
                isResampledProcessingCopy = true
            )
        }

        private fun leShort(b: ByteArray, o: Int): Int =
            (b[o].toInt() and 0xFF) or ((b[o + 1].toInt() and 0xFF) shl 8)

        private fun leSignedShort(b: ByteArray, o: Int): Int =
            (b[o].toInt() and 0xFF) or (b[o + 1].toInt() shl 8)

        private fun leInt(b: ByteArray, o: Int): Int =
            (b[o].toInt() and 0xFF) or
                ((b[o + 1].toInt() and 0xFF) shl 8) or
                ((b[o + 2].toInt() and 0xFF) shl 16) or
                (b[o + 3].toInt() shl 24)

        private fun leUInt(b: ByteArray, o: Int): Long =
            (b[o].toLong() and 0xFFL) or
                ((b[o + 1].toLong() and 0xFFL) shl 8) or
                ((b[o + 2].toLong() and 0xFFL) shl 16) or
                ((b[o + 3].toLong() and 0xFFL) shl 24)

        private fun leLong(b: ByteArray, o: Int): Long {
            var v = 0L
            for (k in 0 until 8) {
                v = v or ((b[o + k].toLong() and 0xFFL) shl (8 * k))
            }
            return v
        }

        fun computeSummary(
            ir: LoadedImpulseResponse,
            isActive: Boolean,
            diagnostics: FirEngineDiagnostics = FirEngineDiagnostics()
        ): FirImpulseSummary {
            val n = ir.tapCount
            if (n == 0) return FirImpulseSummary()

            val fftN = if (ir.sampleRateHz >= 88200) 16384 else 8192
            val re = DoubleArray(fftN)
            val im = DoubleArray(fftN)
            // Center analysis window around peak energy index if early kernel fits, else start
            var peakIdx = 0
            var peakAbs = 0.0
            val scanLimit = minOf(n, 4096)
            for (i in 0 until scanLimit) {
                val a = abs(ir.leftTaps[i])
                if (a > peakAbs) {
                    peakAbs = a
                    peakIdx = i
                }
            }
            val startWin = if (peakIdx > fftN / 2 && n > fftN) (peakIdx - fftN / 4).coerceAtMost(n - fftN) else 0
            val copyLen = minOf(n - startWin, fftN)
            for (i in 0 until copyLen) re[i] = ir.leftTaps[startWin + i]
            fft(re, im, inverse = false)

            val previewCount = 96
            val waveform = List(previewCount) { idx ->
                val srcIdx = ((idx.toDouble() / previewCount) * n).toInt().coerceIn(0, n - 1)
                val s = ir.leftTaps[srcIdx].toFloat()
                if (s.isFinite()) s else 0f
            }

            val freqPoints = 96
            val freqs = mutableListOf<Float>()
            val magsDb = mutableListOf<Float>()
            val nyquist = (ir.sampleRateHz / 2.0).coerceAtLeast(1000.0)
            val logSpan22500 = log10(22500.0 / 20.0)
            for (i in 0..freqPoints) {
                val frac = i / freqPoints.toDouble()
                val f = 20.0 * 10.0.pow(frac * logSpan22500)
                val fEval = f.coerceAtMost(nyquist)
                val binExact = ((fEval / ir.sampleRateHz) * fftN).coerceIn(1.0, (fftN / 2 - 1).toDouble())
                val binLo = kotlin.math.floor(binExact).toInt().coerceIn(1, fftN / 2 - 1)
                val binHi = (binLo + 1).coerceAtMost(fftN / 2)
                val binFrac = binExact - binLo
                val magLo = sqrt(re[binLo] * re[binLo] + im[binLo] * im[binLo])
                val magHi = sqrt(re[binHi] * re[binHi] + im[binHi] * im[binHi])
                val mag = (magLo * (1.0 - binFrac) + magHi * binFrac).coerceAtLeast(1e-5)
                val db = (20.0 * log10(mag)).toFloat().coerceIn(-60f, 60f)
                freqs.add(fEval.toFloat())
                magsDb.add(db)
            }

            val isSymmetric = n in 3..4096 &&
                abs(ir.leftTaps[0] - ir.leftTaps[n - 1]) < 1e-6 &&
                abs(ir.leftTaps[n / 2]) > abs(ir.leftTaps[0])
            val latencyMs = if (isSymmetric) ((n - 1) / 2f) * 1000f / ir.sampleRateHz.coerceAtLeast(8000) else 0f

            val engineStr = if (isActive) {
                if (n <= DIRECT_FIR_THRESHOLD_TAPS) FirConvolutionMode.DIRECT_FIR.label
                else FirConvolutionMode.PARTITIONED_FFT.label
            } else {
                FirConvolutionMode.BYPASS.label
            }

            return FirImpulseSummary(
                profileName = ir.profileName,
                isCustomFile = ir.isCustomFile,
                tapCount = n,
                durationMs = ir.durationMs,
                sampleRateHz = ir.sampleRateHz,
                channelCount = ir.channels,
                fftLatencyMs = latencyMs,
                isActive = isActive,
                waveformPreview = waveform,
                fftFreqsHz = freqs,
                fftMagnitudeDb = magsDb,
                engineMode = diagnostics.convolutionEngine.takeIf { it != "Bypass" || !isActive } ?: engineStr,
                partitionConfig = diagnostics.partitionConfiguration,
                activeOutputSampleRateHz = diagnostics.activeOutputSampleRateHz,
                memoryUsageMb = diagnostics.memoryUsageMb,
                processingLoadPercent = diagnostics.processingLoadPercent,
                maxVerifiedBuiltInTaps = diagnostics.maxVerifiedBuiltInTaps,
                benchmarkStatus = diagnostics.benchmarkStatus,
                stabilityStatus = diagnostics.processingStability
            )
        }
    }

    private val nativeConvolver = NativeFirConvolver()
    private val kotlinPartitionedFallback = KotlinPartitionedConvolver()
    private val configLock = Any()
    private val processLock = Any()

    @Volatile
    private var isEngineReleased = false

    @Volatile
    private var currentIr: LoadedImpulseResponse = createBuiltInImpulse(
        profileName = "Harman In-Ear 2019v2 Target",
        sampleRate = 48000,
        adaptiveTapBudget = DEFAULT_FALLBACK_BUILTIN_TAPS
    )

    @Volatile
    private var lastConfig: FirConvolutionConfig = FirConvolutionConfig()

    @Volatile
    private var activeOutputSampleRateHz: Int = 48000

    @Volatile
    private var activeBufferFrames: Int = 256

    @Volatile
    private var activeOutputRoute: String = "Internal Speaker"

    @Volatile
    private var verifiedMaxBuiltInTaps: Int = 0

    @Volatile
    private var verifiedTiersList: List<Int> = emptyList()

    @Volatile
    private var currentBuiltInTierIndex: Int = -1

    @Volatile
    private var benchmarkStatus: FirBenchmarkStatus = FirBenchmarkStatus.IDLE

    @Volatile
    private var stabilityStatus: FirStabilityStatus = FirStabilityStatus.IDLE

    @Volatile
    private var lastBenchmarkDurationMs: Float = 0f

    @Volatile
    private var capabilitySnapshot: AdaptiveFirCapabilitySnapshot = inspectSystemSnapshot(48000, 256, "Internal Speaker")

    @Volatile
    private var observedUnderrunCount: Int = 0

    @Volatile
    private var prevUnderrunBaseline: Int = 0

    @Volatile
    private var highLoadStreak: Int = 0

    @Volatile
    private var customIrWarningState: CustomIrCompatibilityState = CustomIrCompatibilityState()

    // Direct sample-by-sample fallback state (for processSamplePair compatibility)
    private var directRingL = DoubleArray(DIRECT_FIR_THRESHOLD_TAPS)
    private var directRingR = DoubleArray(DIRECT_FIR_THRESHOLD_TAPS)
    private var directWritePos = 0

    // Pre-allocated scratch buffers for zero-alloc audio processing
    private var blockInL = FloatArray(0)
    private var blockInR = FloatArray(0)
    private var blockOutL = FloatArray(0)
    private var blockOutR = FloatArray(0)
    @Volatile
    private var kotlinLastLoadPercent: Float = 0f

    @Volatile
    private var latestSummary: FirImpulseSummary = FirImpulseSummary()

    init {
        syncConvolverWithCurrentIrLocked()
        refreshCachedSummaryLocked(isActive = false)
    }

    private fun refreshCachedSummaryLocked(isActive: Boolean = lastConfig.isEnabled) {
        latestSummary = computeSummary(currentIr, isActive, getDiagnostics(isActive))
    }

    fun getCachedSummaryFast(): FirImpulseSummary = latestSummary

    private fun computeAvailableArtHeapBytes(): Long {
        val rt = Runtime.getRuntime()
        val used = (rt.totalMemory() - rt.freeMemory()).coerceAtLeast(0L)
        return (rt.maxMemory() - used).coerceAtLeast(16L * 1024L * 1024L)
    }

    private fun inspectSystemSnapshot(
        sampleRateHz: Int,
        bufferFrames: Int,
        outputRoute: String
    ): AdaptiveFirCapabilitySnapshot {
        val abi = Build.SUPPORTED_ABIS?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: System.getProperty("os.arch")
            ?: "arm64"
        val cores = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        var availMb = 256L
        var totalMb = 1024L
        var isLowMem = false
        try {
            val am = context?.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (am != null) {
                val mi = ActivityManager.MemoryInfo()
                am.getMemoryInfo(mi)
                availMb = mi.availMem / (1024L * 1024L)
                totalMb = mi.totalMem / (1024L * 1024L)
                isLowMem = mi.lowMemory
            } else {
                val rt = Runtime.getRuntime()
                val free = rt.maxMemory() - (rt.totalMemory() - rt.freeMemory())
                availMb = (free / (1024L * 1024L)).coerceAtLeast(64L)
                totalMb = (rt.maxMemory() / (1024L * 1024L)).coerceAtLeast(availMb)
            }
        } catch (_: Throwable) {}

        val sr = sampleRateHz.coerceIn(8000, 768000)
        val buf = bufferFrames.coerceIn(32, 32768)
        val deadlineMs = (buf * 1000f) / sr
        return AdaptiveFirCapabilitySnapshot(
            cpuArchitecture = abi,
            cpuCores = cores,
            availableMemoryMb = availMb,
            totalMemoryMb = totalMb,
            lowMemoryFlag = isLowMem,
            outputSampleRateHz = sr,
            bufferFrames = buf,
            processingDeadlineMs = deadlineMs,
            outputRoute = outputRoute,
            benchmarkStatus = benchmarkStatus,
            maxVerifiedBuiltInTaps = verifiedMaxBuiltInTaps,
            verifiedTiers = verifiedTiersList,
            lastBenchmarkDurationMs = lastBenchmarkDurationMs
        )
    }

    /**
     * Evaluates device FIR convolution capabilities by progressively benchmarking
     * the real convolution implementation (native KissFFT NUPOLS or Kotlin FFT fallback)
     * against memory headroom and the active audio buffer deadline.
     */
    fun runAdaptiveCapabilityBenchmark(
        sampleRateHz: Int = activeOutputSampleRateHz,
        bufferFrames: Int = activeBufferFrames,
        outputRoute: String = activeOutputRoute
    ): AdaptiveFirCapabilitySnapshot {
        if (isEngineReleased) return capabilitySnapshot
        val sr = sampleRateHz.coerceIn(8000, 768000)
        val buf = bufferFrames.coerceIn(64, 16384)
        activeOutputSampleRateHz = sr
        activeBufferFrames = buf
        activeOutputRoute = outputRoute
        benchmarkStatus = FirBenchmarkStatus.RUNNING

        val sys = inspectSystemSnapshot(sr, buf, outputRoute)
        val benchStartNs = System.nanoTime()

        // Cap native C++ plan memory at <= 30% of free physical RAM (and obey lowMemory pressure)
        val availBytes = sys.availableMemoryMb * 1024L * 1024L
        val safeRamBudgetBytes = if (sys.lowMemoryFlag) {
            minOf(availBytes / 6L, 24L * 1024L * 1024L)
        } else {
            (availBytes * 3L / 10L).coerceAtLeast(16L * 1024L * 1024L)
        }
        // Also bound by per-process ART Java heap headroom so Kotlin IR/JNI arrays never trigger OutOfMemoryError
        val artFreeBytes = computeAvailableArtHeapBytes()
        val safeArtBudgetBytes = if (sys.lowMemoryFlag) {
            (artFreeBytes * 25L) / 100L
        } else {
            (artFreeBytes * 55L) / 100L
        }
        val maxAllowedCpuPct = if (sys.cpuCores <= 2) 38f else 48f

        val passedTiers = mutableListOf<Int>()
        var highestVerified = 0

        for (targetTaps in ADAPTIVE_TAP_TARGETS) {
            if (isEngineReleased) break
            val estMem = NativeFirConvolver.estimateMemoryBytes(targetTaps, 2)
            if (estMem > safeRamBudgetBytes) {
                break
            }
            val requiredArtBytes = if (nativeConvolver.isAvailable) {
                // Stereo DoubleArray(n)*2 + transient FloatArray(n)*2
                targetTaps.toLong() * 24L
            } else {
                // Pure-Kotlin partitioned DoubleArray FFT tables + IR taps
                targetTaps.toLong() * 144L
            }
            if (requiredArtBytes > safeArtBudgetBytes) {
                break
            }

            val passed: Boolean = if (nativeConvolver.isAvailable) {
                val res = NativeFirConvolver.benchmarkTapCount(
                    tapCount = targetTaps,
                    sampleRateHz = sr,
                    bufferFrames = buf,
                    iterations = if (targetTaps >= 1_048_576) 16 else 24,
                    maxAllowedCpuPercent = maxAllowedCpuPct
                )
                res != null && res.memoryAllocated && res.passed
            } else {
                // Real timed benchmark using Kotlin partitioned FFT engine
                benchmarkKotlinTaps(
                    tapCount = targetTaps,
                    sampleRateHz = sr,
                    bufferFrames = buf,
                    maxAllowedCpuPercent = maxAllowedCpuPct
                )
            }

            if (passed) {
                passedTiers.add(targetTaps)
                highestVerified = targetTaps
            } else {
                break
            }
        }

        // Probe beyond 4,194,304 (8,388,608) only if 4M passed and abundant RAM + ART heap exist
        if (!isEngineReleased && highestVerified == 4_194_304) {
            val extraTarget = 8_388_608
            val estMem = NativeFirConvolver.estimateMemoryBytes(extraTarget, 2)
            val extraArtNeeded = extraTarget.toLong() * 24L
            if (!sys.lowMemoryFlag && estMem <= safeRamBudgetBytes && extraArtNeeded <= safeArtBudgetBytes) {
                val extraPassed = if (nativeConvolver.isAvailable) {
                    val res = NativeFirConvolver.benchmarkTapCount(
                        tapCount = extraTarget,
                        sampleRateHz = sr,
                        bufferFrames = buf,
                        iterations = 12,
                        maxAllowedCpuPercent = 35f
                    )
                    res != null && res.memoryAllocated && res.passed
                } else {
                    false
                }
                if (extraPassed) {
                    passedTiers.add(extraTarget)
                    highestVerified = extraTarget
                }
            }
        }

        val elapsedMs = (System.nanoTime() - benchStartNs) / 1_000_000f

        synchronized(configLock) {
            if (isEngineReleased) return capabilitySnapshot
            verifiedMaxBuiltInTaps = highestVerified
            verifiedTiersList = passedTiers
            currentBuiltInTierIndex = if (passedTiers.isNotEmpty()) passedTiers.lastIndex else -1
            lastBenchmarkDurationMs = elapsedMs
            benchmarkStatus = if (highestVerified > 0) FirBenchmarkStatus.VERIFIED else FirBenchmarkStatus.IDLE
            if (stabilityStatus == FirStabilityStatus.IDLE && highestVerified > 0) {
                stabilityStatus = FirStabilityStatus.STABLE
            }
            val updatedSys = inspectSystemSnapshot(sr, buf, outputRoute)
            capabilitySnapshot = updatedSys

            // Automatically apply highest verified built-in configuration if a built-in profile is active
            if (!currentIr.isCustomFile && highestVerified > 0) {
                val targetProfile = lastConfig.profileName.ifBlank { currentIr.profileName }
                if (currentIr.tapCount != highestVerified || currentIr.sampleRateHz != sr) {
                    activateBuiltInProfileSafelyLocked(targetProfile, sr, highestVerified)
                }
            }
            return capabilitySnapshot
        }
    }

    private fun benchmarkKotlinTaps(
        tapCount: Int,
        sampleRateHz: Int,
        bufferFrames: Int,
        maxAllowedCpuPercent: Float
    ): Boolean {
        return try {
            val artFree = computeAvailableArtHeapBytes()
            if (tapCount.toLong() * 144L > (artFree * 55L) / 100L) {
                return false
            }
            val testTaps = DoubleArray(tapCount)
            testTaps[0] = 0.85
            val benchConv = KotlinPartitionedConvolver()
            if (!benchConv.configure(testTaps, testTaps, sampleRateHz)) return false

            val inL = FloatArray(bufferFrames) { (0.2 * sin(2.0 * PI * 440.0 * it / sampleRateHz)).toFloat() }
            val inR = inL.copyOf()
            val outL = FloatArray(bufferFrames)
            val outR = FloatArray(bufferFrames)

            for (w in 0 until 3) {
                benchConv.processStereo(inL, inR, outL, outR, bufferFrames, 1f, 1.0)
            }

            val deadlineNs = (bufferFrames.toDouble() * 1_000_000_000.0) / sampleRateHz
            val iters = 12
            val samplesNs = LongArray(iters)
            for (i in 0 until iters) {
                val t0 = System.nanoTime()
                benchConv.processStereo(inL, inR, outL, outR, bufferFrames, 1f, 1.0)
                samplesNs[i] = (System.nanoTime() - t0).coerceAtLeast(1L)
            }
            samplesNs.sort()
            // Drop top 2 GC/JIT outliers when computing steady-state CPU budget
            val trimmedCount = (iters - 2).coerceAtLeast(1)
            var trimmedSumNs = 0L
            for (i in 0 until trimmedCount) {
                trimmedSumNs += samplesNs[i]
            }
            val p85Ns = samplesNs[(iters * 85) / 100].toDouble()
            val avgLoadPct = ((trimmedSumNs.toDouble() / trimmedCount) / deadlineNs) * 100.0
            val p85LoadPct = (p85Ns / deadlineNs) * 100.0
            avgLoadPct <= maxAllowedCpuPercent && p85LoadPct <= 95.0
        } catch (_: OutOfMemoryError) {
            false
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Reports live underrun count and checks whether sustained CPU overload or XRuns
     * require gracefully stepping down built-in FIR complexity.
     * NEVER modifies or truncates custom user-imported WAV IRs.
     */
    fun recordUnderrunTelemetry(totalUnderruns: Int): Boolean = synchronized(configLock) {
        if (isEngineReleased) return false
        val delta = (totalUnderruns - prevUnderrunBaseline).coerceAtLeast(0)
        prevUnderrunBaseline = totalUnderruns
        observedUnderrunCount = totalUnderruns

        val activeLoad = getCurrentLoadPercentLocked()
        val isBuiltInActive = lastConfig.isEnabled && !currentIr.isCustomFile
        val overloaded = activeLoad > 75f || (delta > 0 && lastConfig.isEnabled)

        if (overloaded) {
            highLoadStreak++
            stabilityStatus = FirStabilityStatus.ELEVATED_LOAD
        } else {
            highLoadStreak = 0
            stabilityStatus = if (lastConfig.isEnabled) FirStabilityStatus.STABLE else FirStabilityStatus.IDLE
        }

        // Step down one tier gracefully for built-in profiles if sustained overload or underruns occur
        if (isBuiltInActive && ((delta >= 2) || highLoadStreak >= 3) && currentBuiltInTierIndex > 0) {
            currentBuiltInTierIndex -= 1
            val steppedTaps = verifiedTiersList[currentBuiltInTierIndex]
            verifiedMaxBuiltInTaps = steppedTaps
            benchmarkStatus = FirBenchmarkStatus.STEPPED_DOWN
            stabilityStatus = FirStabilityStatus.OVERLOAD_STEPPED_DOWN
            highLoadStreak = 0
            activateBuiltInProfileSafelyLocked(currentIr.profileName, activeOutputSampleRateHz, steppedTaps)
            return true
        }
        return false
    }

    fun configure(config: FirConvolutionConfig, sampleRate: Int) = synchronized(configLock) {
        if (isEngineReleased) return
        val sr = sampleRate.coerceIn(8000, 768000)
        activeOutputSampleRateHz = sr
        lastConfig = config

        if (!config.customIrUri.isNullOrBlank()) {
            // If already loaded from this URI cleanly, keep it active
            if (currentIr.isCustomFile && currentIr.sourceUri == config.customIrUri) {
                return
            }
            if (context != null) {
                val parsed = loadCustomWavFromUri(config.customIrUri, config.customIrName ?: "Custom IR.wav")
                if (parsed != null) {
                    val result = tryActivateCustomImpulseLocked(parsed)
                    if (!result.hasPendingWarning) {
                        return
                    }
                    // Activation refused due to capability limits; previous FIR remains intact.
                    return
                }
            }
        }

        val targetName = config.profileName.ifBlank { "Harman In-Ear 2019v2 Target" }
        val adaptiveBudget = if (verifiedMaxBuiltInTaps > 0) verifiedMaxBuiltInTaps else DEFAULT_FALLBACK_BUILTIN_TAPS
        if (currentIr.isCustomFile ||
            currentIr.profileName != targetName ||
            currentIr.sampleRateHz != sr
        ) {
            customIrWarningState = CustomIrCompatibilityState()
            activateBuiltInProfileSafelyLocked(targetName, sr, adaptiveBudget)
        }
        refreshCachedSummaryLocked(config.isEnabled)
    }

    private fun activateBuiltInProfileSafelyLocked(
        targetName: String,
        sampleRate: Int,
        requestedBudget: Int
    ) {
        val candidateBudgets = buildList {
            add(requestedBudget.coerceAtLeast(65))
            verifiedTiersList.asReversed().forEach { tier ->
                if (tier < requestedBudget) add(tier)
            }
            if (DEFAULT_FALLBACK_BUILTIN_TAPS < requestedBudget) {
                add(DEFAULT_FALLBACK_BUILTIN_TAPS)
            }
            add(1024)
            add(256)
        }.distinct()

        // Release references to previous huge built-in arrays before allocating another huge buffer
        if (!currentIr.isCustomFile && currentIr.tapCount > 65536 && requestedBudget > 65536) {
            currentIr = LoadedImpulseResponse(
                profileName = targetName,
                isCustomFile = false,
                sampleRateHz = sampleRate,
                channels = 1,
                leftTaps = DoubleArray(1) { 1.0 },
                rightTaps = DoubleArray(1) { 1.0 }
            )
            synchronized(processLock) {
                kotlinPartitionedFallback.clear()
            }
        }

        for ((idx, budget) in candidateBudgets.withIndex()) {
            try {
                val candidate = createBuiltInImpulse(targetName, sampleRate, budget)
                currentIr = candidate
                if (syncConvolverWithCurrentIrLocked()) {
                    if (idx > 0) {
                        verifiedMaxBuiltInTaps = budget
                        currentBuiltInTierIndex = verifiedTiersList.indexOf(budget)
                        benchmarkStatus = FirBenchmarkStatus.STEPPED_DOWN
                        stabilityStatus = FirStabilityStatus.OVERLOAD_STEPPED_DOWN
                    }
                    return
                }
            } catch (_: OutOfMemoryError) {
                synchronized(processLock) {
                    kotlinPartitionedFallback.clear()
                }
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Pre-activation inspection & strict preservation policy for user-imported WAV IRs.
     * Inspects sample count, sample rate, channels, memory requirement, and estimated CPU load.
     * Activates ONLY if the complete IR can be processed reliably without modification.
     * If unsuitable, preserves the previously active FIR configuration untouched and returns
     * compatibility warning details.
     */
    fun tryActivateCustomImpulse(candidate: LoadedImpulseResponse): CustomIrCompatibilityState = synchronized(configLock) {
        tryActivateCustomImpulseLocked(candidate)
    }

    private fun tryActivateCustomImpulseLocked(candidate: LoadedImpulseResponse): CustomIrCompatibilityState {
        if (isEngineReleased) return customIrWarningState
        val sys = inspectSystemSnapshot(activeOutputSampleRateHz, activeBufferFrames, activeOutputRoute)
        val availBytes = sys.availableMemoryMb * 1024L * 1024L
        val requiredMemBytes = NativeFirConvolver.estimateMemoryBytes(candidate.tapCount, candidate.channels)
        val requiredMemMb = requiredMemBytes / (1024f * 1024f)

        val safeMemLimitBytes = if (sys.lowMemoryFlag) {
            minOf(availBytes / 5L, 28L * 1024L * 1024L)
        } else {
            (availBytes * 45L / 100L).coerceAtLeast(32L * 1024L * 1024L)
        }

        // Estimate CPU load from verified device capability (never silently truncating)
        val estimatedCpuPct = estimateCustomIrCpuPercent(candidate.tapCount, sys)

        val ramExceeded = requiredMemBytes > safeMemLimitBytes
        val cpuExceeded = if (candidate.tapCount > DIRECT_FIR_THRESHOLD_TAPS) {
            estimatedCpuPct > 78f
        } else {
            false
        }

        if (ramExceeded || cpuExceeded) {
            val reasons = buildList {
                if (ramExceeded) {
                    add("Requires ${"%.1f".format(requiredMemMb)} MB RAM (${sys.availableMemoryMb} MB safe limit)")
                }
                if (cpuExceeded) {
                    add("Estimated ${"%.0f".format(estimatedCpuPct)}% audio callback load exceeds real-time deadline")
                }
            }.joinToString("; ")

            val warning = CustomIrCompatibilityState(
                hasPendingWarning = true,
                rejectedIrName = candidate.profileName,
                rejectedIrUri = candidate.sourceUri,
                originalSampleCount = candidate.originalSampleCount,
                originalSampleRateHz = candidate.originalSampleRateHz,
                originalChannelCount = candidate.channels,
                estimatedMemoryMb = requiredMemMb,
                estimatedCpuLoadPercent = estimatedCpuPct,
                warningMessage = "Cannot activate complete custom IR \"${candidate.profileName}\" (${candidate.originalSampleCount} samples @ ${candidate.originalSampleRateHz} Hz) reliably: $reasons. Previous FIR configuration preserved intact.",
                canOfferResampledCopy = candidate.originalSampleRateHz != activeOutputSampleRateHz,
                activeOutputSampleRateHz = activeOutputSampleRateHz
            )
            customIrWarningState = warning
            return warning
        }

        // Perform actual plan allocation / verification; roll back cleanly if native allocation fails
        val previousIr = currentIr
        currentIr = candidate
        val configured = syncConvolverWithCurrentIrLocked()
        if (!configured) {
            currentIr = previousIr
            syncConvolverWithCurrentIrLocked()
            val failWarning = CustomIrCompatibilityState(
                hasPendingWarning = true,
                rejectedIrName = candidate.profileName,
                rejectedIrUri = candidate.sourceUri,
                originalSampleCount = candidate.originalSampleCount,
                originalSampleRateHz = candidate.originalSampleRateHz,
                originalChannelCount = candidate.channels,
                estimatedMemoryMb = requiredMemMb,
                estimatedCpuLoadPercent = estimatedCpuPct,
                warningMessage = "Native partition allocation failed for \"${candidate.profileName}\" (${candidate.originalSampleCount} samples). Previous FIR configuration preserved intact.",
                canOfferResampledCopy = candidate.originalSampleRateHz != activeOutputSampleRateHz,
                activeOutputSampleRateHz = activeOutputSampleRateHz
            )
            customIrWarningState = failWarning
            return failWarning
        }

        customIrWarningState = CustomIrCompatibilityState()
        refreshCachedSummaryLocked(isActive = true)
        return customIrWarningState
    }

    private fun estimateCustomIrCpuPercent(tapCount: Int, sys: AdaptiveFirCapabilitySnapshot): Float {
        if (tapCount <= DIRECT_FIR_THRESHOLD_TAPS) return 1.5f
        val verifiedRef = verifiedMaxBuiltInTaps
        if (verifiedRef > 0 && tapCount <= verifiedRef) {
            return 22f * (tapCount.toFloat() / verifiedRef.coerceAtLeast(1)).coerceIn(0.15f, 1.0f)
        }
        // If native lib is loaded, run a fast verified probe when tapCount exceeds maxVerifiedBuiltInTaps
        if (nativeConvolver.isAvailable && tapCount <= 8_388_608) {
            val probe = NativeFirConvolver.benchmarkTapCount(
                tapCount = tapCount,
                sampleRateHz = activeOutputSampleRateHz,
                bufferFrames = activeBufferFrames,
                iterations = 10,
                maxAllowedCpuPercent = 75f
            )
            if (probe != null) {
                return if (!probe.memoryAllocated) 120f else probe.cpuLoadPercent
            }
        }
        if (verifiedRef > 0) {
            // Extrapolate sublinearly for NUPOLS above verified reference
            val ratio = tapCount.toFloat() / verifiedRef.toFloat()
            return (45f * ratio.pow(0.65f)).coerceAtMost(200f)
        }
        // Before first benchmark finishes on JVM tests, allow moderate IRs up to 524,288 unless huge
        val srScale = activeOutputSampleRateHz / 48000f
        return ((tapCount / 262_144f) * 28f * srScale).coerceIn(2f, 150f)
    }

    fun dismissCustomIrWarning() {
        customIrWarningState = CustomIrCompatibilityState()
    }

    fun loadCustomWavFromUri(uriStr: String, displayName: String): LoadedImpulseResponse? {
        val ctx = context ?: return null
        return try {
            val stream: InputStream? = ctx.contentResolver.openInputStream(Uri.parse(uriStr))
            stream?.use { s ->
                val bytes = s.readBytes()
                parseWavBytes(bytes, displayName, sourceUri = uriStr)
            }
        } catch (_: Exception) {
            null
        }
    }

    fun setCustomImpulse(ir: LoadedImpulseResponse) {
        tryActivateCustomImpulse(ir)
    }

    fun getCurrentImpulse(): LoadedImpulseResponse = synchronized(configLock) { currentIr }

    fun getCustomIrWarningState(): CustomIrCompatibilityState = synchronized(configLock) { customIrWarningState }

    fun getCapabilitySnapshot(): AdaptiveFirCapabilitySnapshot = synchronized(configLock) { capabilitySnapshot }

    fun getDiagnostics(isFirEnabled: Boolean = lastConfig.isEnabled): FirEngineDiagnostics = synchronized(configLock) {
        val ir = currentIr
        val nativeMetrics = if (nativeConvolver.isAvailable) nativeConvolver.getMetrics() else null
        val activeTaps = if (isFirEnabled) ir.tapCount else 0
        val modeLabel = when {
            !isFirEnabled -> FirConvolutionMode.BYPASS.label
            ir.tapCount <= DIRECT_FIR_THRESHOLD_TAPS -> FirConvolutionMode.DIRECT_FIR.label
            else -> FirConvolutionMode.PARTITIONED_FFT.label
        }
        val partConfig = when {
            !isFirEnabled -> "Bypassed"
            nativeMetrics != null && nativeMetrics.tapCount == ir.tapCount && nativeMetrics.partitionSummary.isNotBlank() ->
                nativeMetrics.partitionSummary
            else -> synchronized(processLock) { kotlinPartitionedFallback.partitionSummary }
        }
        val memMb = when {
            !isFirEnabled -> 0f
            nativeMetrics != null && nativeMetrics.memoryBytes > 0L -> nativeMetrics.memoryBytes / (1024f * 1024f)
            else -> NativeFirConvolver.estimateMemoryBytes(ir.tapCount, ir.channels) / (1024f * 1024f)
        }
        val loadPct = if (isFirEnabled) getCurrentLoadPercentLocked() else 0f

        return FirEngineDiagnostics(
            convolutionEngine = modeLabel,
            benchmarkStatus = benchmarkStatus.label,
            maxVerifiedBuiltInTaps = verifiedMaxBuiltInTaps,
            activeFirTaps = activeTaps,
            importedIrOriginalSampleCount = if (ir.isCustomFile) ir.originalSampleCount else null,
            importedIrSampleRateHz = if (ir.isCustomFile) ir.originalSampleRateHz else null,
            importedIrChannelCount = if (ir.isCustomFile) ir.channels else null,
            activeOutputSampleRateHz = activeOutputSampleRateHz,
            partitionConfiguration = partConfig,
            processingLoadPercent = loadPct,
            memoryUsageMb = memMb,
            audioUnderrunCount = observedUnderrunCount,
            processingStability = if (isFirEnabled) stabilityStatus.label else FirStabilityStatus.IDLE.label,
            outputRoute = activeOutputRoute,
            cpuArchitecture = capabilitySnapshot.cpuArchitecture,
            cpuCores = capabilitySnapshot.cpuCores,
            availableMemoryMb = capabilitySnapshot.availableMemoryMb,
            customIrWarning = customIrWarningState
        )
    }

    private fun getCurrentLoadPercentLocked(): Float {
        return if (nativeConvolver.isAvailable) {
            nativeConvolver.getMetrics().cpuLoadPercent
        } else {
            kotlinLastLoadPercent
        }
    }

    fun getSummary(config: FirConvolutionConfig, sampleRate: Int): FirImpulseSummary = synchronized(configLock) {
        configure(config, sampleRate)
        val diag = getDiagnostics(config.isEnabled)
        computeSummary(currentIr, config.isEnabled, diag).also { latestSummary = it }
    }

    private fun syncConvolverWithCurrentIrLocked(): Boolean {
        if (isEngineReleased) return false
        val ir = currentIr
        val tapsL = ir.leftTaps
        val tapsR = ir.rightTaps
        val n = ir.tapCount

        synchronized(processLock) {
            directRingL.fill(0.0)
            directRingR.fill(0.0)
            directWritePos = 0
        }

        if (nativeConvolver.isAvailable) {
            // Native C++ handles convolution off-ART-heap; clear Kotlin fallback tables so ART heap stays free
            synchronized(processLock) {
                kotlinPartitionedFallback.clear()
            }
            return try {
                val fL = FloatArray(n) { tapsL[it].toFloat() }
                val fR = if (ir.channels > 1 && tapsR !== tapsL) {
                    FloatArray(n) { tapsR[it].toFloat() }
                } else {
                    null
                }
                nativeConvolver.configure(fL, fR, n, ir.channels, activeOutputSampleRateHz, activeBufferFrames)
            } catch (_: OutOfMemoryError) {
                false
            } catch (_: Throwable) {
                false
            }
        }

        return try {
            synchronized(processLock) {
                kotlinPartitionedFallback.configure(tapsL, tapsR, activeOutputSampleRateHz)
            }
        } catch (_: OutOfMemoryError) {
            synchronized(processLock) {
                kotlinPartitionedFallback.clear()
            }
            false
        }
    }

    /**
     * Real-time block stereo FIR convolution using pre-allocated scratch buffers (zero GC).
     * Routes through lock-free native C++ NUPOLS/Direct FIR when available, or Kotlin Partitioned FFT fallback.
     */
    fun processStereoBlock(
        leftBuf: DoubleArray,
        rightBuf: DoubleArray,
        numFrames: Int,
        mix: Float,
        preGainDb: Float,
        sampleRateHz: Int = activeOutputSampleRateHz
    ) {
        if (numFrames <= 0 || isEngineReleased) return
        val sr = sampleRateHz.coerceIn(8000, 768000)
        activeOutputSampleRateHz = sr
        val clampedPreGainDb = preGainDb.coerceIn(-60.0f, 60.0f)
        val gain = if (abs(clampedPreGainDb) > 0.01f) 10.0.pow(clampedPreGainDb / 20.0) else 1.0
        val wet = mix.coerceIn(0f, 1f)

        synchronized(processLock) {
            ensureBlockScratchCapacity(numFrames)
            for (i in 0 until numFrames) {
                blockInL[i] = leftBuf[i].toFloat()
                blockInR[i] = rightBuf[i].toFloat()
            }

            if (nativeConvolver.isAvailable) {
                val ok = nativeConvolver.processStereo(
                    inLeft = blockInL,
                    inRight = blockInR,
                    outLeft = blockOutL,
                    outRight = blockOutR,
                    numFrames = numFrames,
                    wetMix = wet,
                    preGainLinear = gain.toFloat()
                )
                if (ok) {
                    for (i in 0 until numFrames) {
                        leftBuf[i] = blockOutL[i].toDouble()
                        rightBuf[i] = blockOutR[i].toDouble()
                    }
                    return
                }
            }

            val t0 = System.nanoTime()
            kotlinPartitionedFallback.processStereo(blockInL, blockInR, blockOutL, blockOutR, numFrames, wet, gain)
            val elapsedNs = System.nanoTime() - t0
            val deadlineNs = (numFrames.toDouble() * 1_000_000_000.0) / sr
            val pct = if (deadlineNs > 0.0) ((elapsedNs / deadlineNs) * 100.0).toFloat() else 0f
            kotlinLastLoadPercent = if (kotlinLastLoadPercent <= 0f) pct else (kotlinLastLoadPercent * 0.85f + pct * 0.15f)

            for (i in 0 until numFrames) {
                leftBuf[i] = blockOutL[i].toDouble()
                rightBuf[i] = blockOutR[i].toDouble()
            }
        }
    }

    private fun ensureBlockScratchCapacity(numFrames: Int) {
        if (blockInL.size < numFrames) {
            blockInL = FloatArray(numFrames)
            blockInR = FloatArray(numFrames)
            blockOutL = FloatArray(numFrames)
            blockOutR = FloatArray(numFrames)
        }
    }

    /**
     * Sample-by-sample path preserved for direct unit testing & ultra-short kernels.
     */
    fun processSamplePair(inL: Double, inR: Double, mix: Float, preGainDb: Float): Pair<Double, Double> {
        val ir = currentIr
        val tapsL = ir.leftTaps
        val tapsR = ir.rightTaps
        val n = tapsL.size
        if (n <= 0 || isEngineReleased) return inL to inR

        if (n > DIRECT_FIR_THRESHOLD_TAPS) {
            synchronized(processLock) {
                ensureBlockScratchCapacity(1)
                blockInL[0] = inL.toFloat()
                blockInR[0] = inR.toFloat()
                val clampedPreGainDb = preGainDb.coerceIn(-60.0f, 60.0f)
                val gain = if (abs(clampedPreGainDb) > 0.01f) 10.0.pow(clampedPreGainDb / 20.0) else 1.0
                if (nativeConvolver.isAvailable && nativeConvolver.processStereo(
                        blockInL, blockInR, blockOutL, blockOutR, 1, mix.coerceIn(0f, 1f), gain.toFloat()
                    )
                ) {
                    return blockOutL[0].toDouble() to blockOutR[0].toDouble()
                }
                kotlinPartitionedFallback.processStereo(blockInL, blockInR, blockOutL, blockOutR, 1, mix, gain)
                return blockOutL[0].toDouble() to blockOutR[0].toDouble()
            }
        }

        synchronized(processLock) {
            directRingL[directWritePos] = inL
            directRingR[directWritePos] = inR

            var convL = 0.0
            var convR = 0.0
            var idx = directWritePos
            for (k in 0 until n) {
                convL += directRingL[idx] * tapsL[k]
                convR += directRingR[idx] * tapsR[k]
                idx--
                if (idx < 0) idx = DIRECT_FIR_THRESHOLD_TAPS - 1
            }

            directWritePos = (directWritePos + 1) % DIRECT_FIR_THRESHOLD_TAPS

            val clampedPreGainDb = preGainDb.coerceIn(-60.0f, 60.0f)
            val gain = if (abs(clampedPreGainDb) > 0.01f) 10.0.pow(clampedPreGainDb / 20.0) else 1.0
            val wet = mix.toDouble().coerceIn(0.0, 1.0)
            val dry = 1.0 - wet
            return (inL * dry + convL * gain * wet) to (inR * dry + convR * gain * wet)
        }
    }

    fun reset() {
        synchronized(processLock) {
            directRingL.fill(0.0)
            directRingR.fill(0.0)
            directWritePos = 0
            kotlinPartitionedFallback.reset()
        }
        nativeConvolver.resetState()
    }

    fun release() {
        isEngineReleased = true
        synchronized(processLock) {
            kotlinPartitionedFallback.clear()
        }
        nativeConvolver.release()
    }

    /**
     * Pure-Kotlin allocation-free Partitioned Overlap-Save FFT Convolver (NUPOLS + Direct Head).
     * Mirrors CinencciFirConvolver C++ topology for deterministic accuracy on JVM and fallback paths.
     */
    private class KotlinPartitionedConvolver {
        companion object {
            const val HEAD_SIZE = 128
            const val DIRECT_LIMIT = 256
        }

        private var isDirectOnly = true
        private var directLen = 0
        private var directTapsL = DoubleArray(0)
        private var directTapsR = DoubleArray(0)
        private var directRingL = DoubleArray(DIRECT_LIMIT)
        private var directRingR = DoubleArray(DIRECT_LIMIT)
        private var directMask = DIRECT_LIMIT - 1
        private var directWp = 0

        // Uniform partitioned FFT tail starting at offset HEAD_SIZE (blockSize B = 128 -> zero delay!)
        // Wait: using B_tail = 128 for <= 16384 or tiered [128, 1024, 8192] for huge IRs!
        private class Tier(
            val blockSize: Int,
            val fftSize: Int,
            val startTap: Int,
            val numParts: Int,
            val hopsPerBlock: Int,
            val irReL: Array<DoubleArray>,
            val irImL: Array<DoubleArray>,
            val irReR: Array<DoubleArray>,
            val irImR: Array<DoubleArray>
        ) {
            val fdlReL = Array(numParts) { DoubleArray(fftSize) }
            val fdlImL = Array(numParts) { DoubleArray(fftSize) }
            val fdlReR = Array(numParts) { DoubleArray(fftSize) }
            val fdlImR = Array(numParts) { DoubleArray(fftSize) }
            val accReL = DoubleArray(fftSize)
            val accImL = DoubleArray(fftSize)
            val accReR = DoubleArray(fftSize)
            val accImR = DoubleArray(fftSize)
            val tmpRe = DoubleArray(fftSize)
            val tmpIm = DoubleArray(fftSize)
            var fdlHead = 0
            var jobActive = false
            var jobSnapEnd = 0L
            var jobOutBase = 0L
            var jobStep = 0
            var jobNextPart = 0
        }

        private var tiers: List<Tier> = emptyList()
        private var histRingL = DoubleArray(1024)
        private var histRingR = DoubleArray(1024)
        private var histMask = 1023
        private var outRingL = DoubleArray(1024)
        private var outRingR = DoubleArray(1024)
        private var outMask = 1023
        private var totalFrames = 0L
        private var globalHop = 0L
        private var hopPos = 0

        var partitionSummary: String = "Bypass"
            private set

        private fun nextPow2(v: Int): Int {
            var p = 1
            while (p < v && p < (1 shl 28)) p = p shl 1
            return p
        }

        fun clear() {
            isDirectOnly = true
            directLen = 0
            directTapsL = DoubleArray(0)
            directTapsR = DoubleArray(0)
            directRingL = DoubleArray(0)
            directRingR = DoubleArray(0)
            tiers = emptyList()
            histRingL = DoubleArray(0)
            histRingR = DoubleArray(0)
            outRingL = DoubleArray(0)
            outRingR = DoubleArray(0)
            totalFrames = 0L
            globalHop = 0L
            hopPos = 0
            partitionSummary = "Bypass"
        }

        fun configure(tapsL: DoubleArray, tapsR: DoubleArray, sampleRateHz: Int): Boolean {
            val n = tapsL.size
            if (n <= 0) {
                clear()
                return true
            }
            if (n <= DIRECT_LIMIT) {
                isDirectOnly = true
                directLen = n
                directTapsL = tapsL.copyOf()
                directTapsR = tapsR.copyOf()
                val ringSz = nextPow2(maxOf(n, 64))
                directRingL = DoubleArray(ringSz)
                directRingR = DoubleArray(ringSz)
                directMask = ringSz - 1
                directWp = 0
                tiers = emptyList()
                partitionSummary = "Direct FIR ($n taps)"
                return true
            }

            isDirectOnly = false
            directLen = HEAD_SIZE
            directTapsL = tapsL.copyOfRange(0, HEAD_SIZE)
            directTapsR = tapsR.copyOfRange(0, HEAD_SIZE)
            directRingL = DoubleArray(HEAD_SIZE)
            directRingR = DoubleArray(HEAD_SIZE)
            directMask = HEAD_SIZE - 1
            directWp = 0

            val specs = listOf(
                Triple(128, 128, 1024),
                Triple(512, 1024, 4096),
                Triple(2048, 4096, 16384),
                Triple(8192, 16384, 65536),
                Triple(32768, 65536, Int.MAX_VALUE)
            )

            val builtTiers = mutableListOf<Tier>()
            val sb = StringBuilder("Direct($HEAD_SIZE)")
            var maxBlock = HEAD_SIZE

            for ((blockSz, startTap, maxEnd) in specs) {
                if (n <= startTap) break
                val tierEnd = minOf(n, maxEnd)
                val numParts = (tierEnd - startTap + blockSz - 1) / blockSz
                if (numParts <= 0) continue

                val fftSz = blockSz * 2
                val irReL = Array(numParts) { DoubleArray(fftSz) }
                val irImL = Array(numParts) { DoubleArray(fftSz) }
                val irReR = Array(numParts) { DoubleArray(fftSz) }
                val irImR = Array(numParts) { DoubleArray(fftSz) }

                for (p in 0 until numParts) {
                    val base = startTap + p * blockSz
                    for (k in 0 until blockSz) {
                        val idx = base + k
                        if (idx < tierEnd) {
                            irReL[p][k] = tapsL[idx]
                            irReR[p][k] = tapsR[idx]
                        }
                    }
                    fft(irReL[p], irImL[p], inverse = false)
                    fft(irReR[p], irImR[p], inverse = false)
                }

                builtTiers.add(
                    Tier(
                        blockSize = blockSz,
                        fftSize = fftSz,
                        startTap = startTap,
                        numParts = numParts,
                        hopsPerBlock = maxOf(1, blockSz / HEAD_SIZE),
                        irReL = irReL,
                        irImL = irImL,
                        irReR = irReR,
                        irImR = irImR
                    )
                )
                sb.append(" + ${blockSz}x$numParts")
                maxBlock = maxOf(maxBlock, blockSz)
            }

            tiers = builtTiers
            val ringSz = nextPow2(maxOf(4 * maxBlock, 1024))
            histRingL = DoubleArray(ringSz)
            histRingR = DoubleArray(ringSz)
            histMask = ringSz - 1
            outRingL = DoubleArray(ringSz)
            outRingR = DoubleArray(ringSz)
            outMask = ringSz - 1
            totalFrames = 0L
            globalHop = 0L
            hopPos = 0
            partitionSummary = sb.toString()
            return true
        }

        fun reset() {
            directRingL.fill(0.0)
            directRingR.fill(0.0)
            directWp = 0
            histRingL.fill(0.0)
            histRingR.fill(0.0)
            outRingL.fill(0.0)
            outRingR.fill(0.0)
            totalFrames = 0L
            globalHop = 0L
            hopPos = 0
            for (t in tiers) {
                t.fdlHead = 0
                t.jobActive = false
                t.jobStep = 0
                t.jobNextPart = 0
                for (p in 0 until t.numParts) {
                    t.fdlReL[p].fill(0.0); t.fdlImL[p].fill(0.0)
                    t.fdlReR[p].fill(0.0); t.fdlImR[p].fill(0.0)
                }
            }
        }

        fun processStereo(
            inL: FloatArray,
            inR: FloatArray,
            outL: FloatArray,
            outR: FloatArray,
            numFrames: Int,
            wetMix: Float,
            gain: Double
        ) {
            val wet = wetMix.toDouble().coerceIn(0.0, 1.0)
            val dry = 1.0 - wet

            if (directLen <= 0) {
                for (n in 0 until numFrames) {
                    outL[n] = inL[n]
                    outR[n] = inR[n]
                }
                return
            }

            if (isDirectOnly) {
                var wp = directWp
                val dLen = directLen
                val mask = directMask
                for (n in 0 until numFrames) {
                    val xL = inL[n].toDouble()
                    val xR = inR[n].toDouble()
                    directRingL[wp] = xL
                    directRingR[wp] = xR
                    var sumL = 0.0
                    var sumR = 0.0
                    var rIdx = wp
                    for (k in 0 until dLen) {
                        sumL += directRingL[rIdx] * directTapsL[k]
                        sumR += directRingR[rIdx] * directTapsR[k]
                        rIdx = (rIdx - 1) and mask
                    }
                    wp = (wp + 1) and mask
                    outL[n] = (xL * dry + sumL * gain * wet).toFloat()
                    outR[n] = (xR * dry + sumR * gain * wet).toFloat()
                }
                directWp = wp
                return
            }

            var wp = directWp
            for (n in 0 until numFrames) {
                val xL = inL[n].toDouble()
                val xR = inR[n].toDouble()
                val cur = totalFrames
                val hIdx = (cur and histMask.toLong()).toInt()
                histRingL[hIdx] = xL
                histRingR[hIdx] = xR

                directRingL[wp] = xL
                directRingR[wp] = xR
                var headL = 0.0
                var headR = 0.0
                var rIdx = wp
                for (k in 0 until directLen) {
                    headL += directRingL[rIdx] * directTapsL[k]
                    headR += directRingR[rIdx] * directTapsR[k]
                    rIdx = (rIdx - 1) and directMask
                }
                wp = (wp + 1) and directMask

                val oIdx = (cur and outMask.toLong()).toInt()
                val tailL = outRingL[oIdx]
                val tailR = outRingR[oIdx]
                outRingL[oIdx] = 0.0
                outRingR[oIdx] = 0.0

                outL[n] = (xL * dry + (headL + tailL) * gain * wet).toFloat()
                outR[n] = (xR * dry + (headR + tailR) * gain * wet).toFloat()

                totalFrames = cur + 1
                hopPos++
                if (hopPos == HEAD_SIZE) {
                    hopPos = 0
                    val completed = totalFrames
                    for (tIdx in 1 until tiers.size) {
                        stepAmortizedTier(tiers[tIdx])
                    }
                    if (tiers.isNotEmpty()) {
                        stepImmediateTier0(tiers[0], completed)
                    }
                    val nextHop = globalHop + 1L
                    for (tIdx in 1 until tiers.size) {
                        val t = tiers[tIdx]
                        if (nextHop % t.hopsPerBlock.toLong() == 0L) {
                            t.jobActive = true
                            t.jobSnapEnd = completed
                            t.jobOutBase = completed + t.blockSize.toLong()
                            t.jobStep = 0
                            t.jobNextPart = 0
                        }
                    }
                    globalHop = nextHop
                }
            }
            directWp = wp
        }

        private fun computeHistoryFft(t: Tier, snapEnd: Long, slot: Int) {
            val start = snapEnd - t.fftSize.toLong()
            val reL = t.fdlReL[slot]
            val imL = t.fdlImL[slot]
            val reR = t.fdlReR[slot]
            val imR = t.fdlImR[slot]
            for (i in 0 until t.fftSize) {
                val g = start + i
                if (g < 0L) {
                    reL[i] = 0.0; reR[i] = 0.0
                } else {
                    val idx = (g and histMask.toLong()).toInt()
                    reL[i] = histRingL[idx]
                    reR[i] = histRingR[idx]
                }
                imL[i] = 0.0
                imR[i] = 0.0
            }
            fft(reL, imL, inverse = false)
            fft(reR, imR, inverse = false)
        }

        private fun accumulateRange(t: Tier, startPart: Int, endPart: Int) {
            val depth = t.numParts
            val fftSz = t.fftSize
            for (p in startPart until endPart) {
                var slot = t.fdlHead - p
                while (slot < 0) slot += depth
                val xReL = t.fdlReL[slot]; val xImL = t.fdlImL[slot]
                val hReL = t.irReL[p]; val hImL = t.irImL[p]
                val xReR = t.fdlReR[slot]; val xImR = t.fdlImR[slot]
                val hReR = t.irReR[p]; val hImR = t.irImR[p]
                for (b in 0 until fftSz) {
                    t.accReL[b] += xReL[b] * hReL[b] - xImL[b] * hImL[b]
                    t.accImL[b] += xReL[b] * hImL[b] + xImL[b] * hReL[b]
                    t.accReR[b] += xReR[b] * hReR[b] - xImR[b] * hImR[b]
                    t.accImR[b] += xReR[b] * hImR[b] + xImR[b] * hReR[b]
                }
            }
        }

        private fun stepImmediateTier0(t: Tier, snapEnd: Long) {
            val slot = t.fdlHead
            computeHistoryFft(t, snapEnd, slot)
            t.accReL.fill(0.0); t.accImL.fill(0.0)
            t.accReR.fill(0.0); t.accImR.fill(0.0)
            accumulateRange(t, 0, t.numParts)

            fft(t.accReL, t.accImL, inverse = true)
            fft(t.accReR, t.accImR, inverse = true)
            for (i in 0 until t.blockSize) {
                val dst = ((snapEnd + i.toLong()) and outMask.toLong()).toInt()
                outRingL[dst] += t.accReL[t.blockSize + i]
                outRingR[dst] += t.accReR[t.blockSize + i]
            }
            t.fdlHead = (t.fdlHead + 1) % t.numParts
        }

        private fun stepAmortizedTier(t: Tier) {
            if (!t.jobActive) return
            if (t.jobStep == 0) {
                computeHistoryFft(t, t.jobSnapEnd, t.fdlHead)
                t.accReL.fill(0.0); t.accImL.fill(0.0)
                t.accReR.fill(0.0); t.accImR.fill(0.0)
                t.jobNextPart = 0
            }
            val remHops = maxOf(1, t.hopsPerBlock - t.jobStep)
            val remParts = t.numParts - t.jobNextPart
            val partsNow = if (t.jobStep == t.hopsPerBlock - 1) remParts else (remParts + remHops - 1) / remHops
            if (partsNow > 0) {
                val endP = minOf(t.numParts, t.jobNextPart + partsNow)
                accumulateRange(t, t.jobNextPart, endP)
                t.jobNextPart = endP
            }
            if (t.jobStep == t.hopsPerBlock - 1) {
                fft(t.accReL, t.accImL, inverse = true)
                fft(t.accReR, t.accImR, inverse = true)
                for (i in 0 until t.blockSize) {
                    val dst = ((t.jobOutBase + i.toLong()) and outMask.toLong()).toInt()
                    outRingL[dst] += t.accReL[t.blockSize + i]
                    outRingR[dst] += t.accReR[t.blockSize + i]
                }
                t.fdlHead = (t.fdlHead + 1) % t.numParts
                t.jobActive = false
            } else {
                t.jobStep++
            }
        }
    }
}
