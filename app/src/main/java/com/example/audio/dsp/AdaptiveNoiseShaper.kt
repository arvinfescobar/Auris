package com.example.audio.dsp

import com.example.audio.engine.AdaptiveNoiseShapingMode
import kotlin.math.roundToInt

/**
 * Pure policy evaluation for Cinencci Adaptive Noise Shaping.
 *
 * Enforces the Suggested Cinencci configuration:
 * - Native DSD / DoP passthrough -> OFF (never touch raw 1-bit or DoP containers)
 * - Native PCM at matched bit depth with no DSP/SRC/volume modification -> OFF (untouched)
 * - DSD-to-PCM conversion -> applies selected shaping (Off / Moderate / Psychoacoustic)
 * - PCM bit-depth reduction (src > dst) -> TPDF dither + selected shaping
 * - DSP / SRC / Speed / Preamp final quantization -> TPDF dither (and shaping if enabled) ONLY when required
 */
data class NoiseShapingDecision(
    val isShapingApplied: Boolean,
    val isDitherApplied: Boolean,
    val isUltrasonicBounded: Boolean,
    val statusLabel: String
)

fun evaluateNoiseShapingDecision(
    mode: AdaptiveNoiseShapingMode,
    isDsdPassthrough: Boolean,
    isDsdToPcmConversion: Boolean,
    isExactNativePcmBypass: Boolean,
    isBitDepthReduction: Boolean,
    isDspQuantizationRequired: Boolean,
    sampleRateHz: Int
): NoiseShapingDecision {
    if (isDsdPassthrough) {
        return NoiseShapingDecision(
            isShapingApplied = false,
            isDitherApplied = false,
            isUltrasonicBounded = false,
            statusLabel = "Bypassed (Native DSD / DoP)"
        )
    }

    if (isExactNativePcmBypass) {
        return NoiseShapingDecision(
            isShapingApplied = false,
            isDitherApplied = false,
            isUltrasonicBounded = false,
            statusLabel = "Bypassed (Bit-Exact Native PCM)"
        )
    }

    val requiresQuantization = isDsdToPcmConversion || isBitDepthReduction || isDspQuantizationRequired
    if (!requiresQuantization) {
        return NoiseShapingDecision(
            isShapingApplied = false,
            isDitherApplied = false,
            isUltrasonicBounded = false,
            statusLabel = "Idle (Float / Unquantized Stage)"
        )
    }

    val ultrasonicBounded = sampleRateHz >= 88200
    return when (mode) {
        AdaptiveNoiseShapingMode.OFF -> NoiseShapingDecision(
            isShapingApplied = false,
            isDitherApplied = !isDsdToPcmConversion, // Pure float-to-int rounding dither only when quantizing PCM/DSP
            isUltrasonicBounded = false,
            statusLabel = if (isDsdToPcmConversion) {
                "Off (Untouched 32-bit DSD-to-PCM)"
            } else {
                "Off (TPDF Dither Only at Quantization)"
            }
        )
        AdaptiveNoiseShapingMode.MODERATE -> NoiseShapingDecision(
            isShapingApplied = true,
            isDitherApplied = true,
            isUltrasonicBounded = ultrasonicBounded,
            statusLabel = when {
                isDsdToPcmConversion -> "Moderate (TPDF + 2nd-Order DSD-to-PCM)"
                isBitDepthReduction -> "Moderate (TPDF + 2nd-Order Reduction)"
                else -> "Moderate (TPDF + 2nd-Order Final Quantization)"
            }
        )
        AdaptiveNoiseShapingMode.PSYCHOACOUSTIC -> NoiseShapingDecision(
            isShapingApplied = true,
            isDitherApplied = true,
            isUltrasonicBounded = ultrasonicBounded,
            statusLabel = if (ultrasonicBounded) {
                "Psychoacoustic (Ultrasonic-Bounded ${sampleRateHz / 1000} kHz)"
            } else {
                "Psychoacoustic (3rd-Order F-Weighted Quantization)"
            }
        )
    }
}

/**
 * Per-channel 64-bit floating-point error-feedback noise shaper used at the final PCM quantization stage.
 *
 * Uses triangular probability density function (TPDF) dither combined with either:
 * - [AdaptiveNoiseShapingMode.OFF]: pure TPDF dither (only when quantization is required)
 * - [AdaptiveNoiseShapingMode.MODERATE]: conservative 2nd-order FIR error feedback
 *   H(z) = 1 - 1.5z^-1 + 0.5625z^-2, damped smoothly at >= 176.4 kHz to prevent excessive ultrasonic noise.
 * - [AdaptiveNoiseShapingMode.PSYCHOACOUSTIC]: optimized 3rd-order psychoacoustic curve at <= 48 kHz
 *   [-1.85, 1.15, -0.26], automatically transitioning to ultrasonic-bounded coefficients at 88.2/96 kHz
 *   and >= 176.4 kHz to safeguard downstream analog stages and tweeters.
 */
class AdaptiveNoiseShaper(maxChannels: Int = 8) {
    private val capacity = maxChannels.coerceAtLeast(2)
    private val err1 = DoubleArray(capacity)
    private val err2 = DoubleArray(capacity)
    private val err3 = DoubleArray(capacity)

    fun reset() {
        err1.fill(0.0)
        err2.fill(0.0)
        err3.fill(0.0)
    }

    /**
     * Shapes and quantizes [frames * channels] normalized doubles/floats into 16-bit signed PCM.
     */
    fun quantizeToPcm16(
        floatSamples: FloatArray,
        frameCount: Int,
        channels: Int,
        sampleRateHz: Int,
        mode: AdaptiveNoiseShapingMode,
        applyQuantizationDither: Boolean,
        ditherNextUnit: () -> Double,
        outBytes: ByteArray
    ) {
        val chCount = channels.coerceIn(1, capacity)
        val totalSamples = frameCount * chCount
        if (!applyQuantizationDither) {
            var outIdx = 0
            for (i in 0 until totalSamples) {
                val clamped = floatSamples[i].toDouble().coerceIn(-1.0, 1.0)
                val q = (clamped * 32767.0).roundToInt().coerceIn(-32768, 32767)
                outBytes[outIdx++] = (q and 0xFF).toByte()
                outBytes[outIdx++] = ((q ushr 8) and 0xFF).toByte()
            }
            return
        }

        val coeffs = coefficientsFor(mode, sampleRateHz)
        val c1 = coeffs[0]
        val c2 = coeffs[1]
        val c3 = coeffs[2]
        val shapingActive = mode != AdaptiveNoiseShapingMode.OFF

        var outIdx = 0
        var ch = 0
        for (i in 0 until totalSamples) {
            val scaled = floatSamples[i].toDouble().coerceIn(-1.0, 1.0) * 32767.0
            val shaped = if (shapingActive) {
                scaled - (c1 * err1[ch] + c2 * err2[ch] + c3 * err3[ch])
            } else {
                scaled
            }
            // TPDF = sum of two independent [-0.5, 0.5] uniform samples -> [-1.0, +1.0] LSB
            val tpdf = ditherNextUnit() + ditherNextUnit()
            val qDouble = (shaped + tpdf).roundToInt().coerceIn(-32768, 32767).toDouble()

            if (shapingActive) {
                val err = (qDouble - shaped).coerceIn(-3.0, 3.0)
                err3[ch] = err2[ch]
                err2[ch] = err1[ch]
                err1[ch] = err
            }

            val q = qDouble.toInt()
            outBytes[outIdx++] = (q and 0xFF).toByte()
            outBytes[outIdx++] = ((q ushr 8) and 0xFF).toByte()

            ch++
            if (ch >= chCount) ch = 0
        }
    }

    /**
     * Shapes and quantizes [frameCount * channels] normalized samples directly into [outShorts].
     */
    fun quantizeToPcm16Shorts(
        floatSamples: FloatArray,
        frameCount: Int,
        channels: Int,
        sampleRateHz: Int,
        mode: AdaptiveNoiseShapingMode,
        applyQuantizationDither: Boolean,
        ditherNextUnit: () -> Double,
        outShorts: ShortArray
    ) {
        val chCount = channels.coerceIn(1, capacity)
        val totalSamples = frameCount * chCount
        if (!applyQuantizationDither) {
            for (i in 0 until totalSamples) {
                val clamped = floatSamples[i].toDouble().coerceIn(-1.0, 1.0)
                outShorts[i] = (clamped * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort()
            }
            return
        }

        val coeffs = coefficientsFor(mode, sampleRateHz)
        val c1 = coeffs[0]
        val c2 = coeffs[1]
        val c3 = coeffs[2]
        val shapingActive = mode != AdaptiveNoiseShapingMode.OFF

        var ch = 0
        for (i in 0 until totalSamples) {
            val scaled = floatSamples[i].toDouble().coerceIn(-1.0, 1.0) * 32767.0
            val shaped = if (shapingActive) {
                scaled - (c1 * err1[ch] + c2 * err2[ch] + c3 * err3[ch])
            } else {
                scaled
            }
            val tpdf = ditherNextUnit() + ditherNextUnit()
            val qDouble = (shaped + tpdf).roundToInt().coerceIn(-32768, 32767).toDouble()

            if (shapingActive) {
                val err = (qDouble - shaped).coerceIn(-3.0, 3.0)
                err3[ch] = err2[ch]
                err2[ch] = err1[ch]
                err1[ch] = err
            }

            outShorts[i] = qDouble.toInt().toShort()

            ch++
            if (ch >= chCount) ch = 0
        }
    }

    /**
     * Shapes and quantizes [frames * channels] normalized samples into packed 24-bit little-endian PCM.
     */
    fun quantizeToPcm24PackedLe(
        floatSamples: FloatArray,
        frameCount: Int,
        channels: Int,
        sampleRateHz: Int,
        mode: AdaptiveNoiseShapingMode,
        applyQuantizationDither: Boolean,
        ditherNextUnit: () -> Double,
        outBytes: ByteArray
    ) {
        val chCount = channels.coerceIn(1, capacity)
        val totalSamples = frameCount * chCount
        if (!applyQuantizationDither) {
            var outIdx = 0
            for (i in 0 until totalSamples) {
                val clamped = floatSamples[i].toDouble().coerceIn(-1.0, 1.0)
                val q = (clamped * 8388607.0).roundToInt().coerceIn(-8388608, 8388607)
                outBytes[outIdx++] = (q and 0xFF).toByte()
                outBytes[outIdx++] = ((q ushr 8) and 0xFF).toByte()
                outBytes[outIdx++] = ((q ushr 16) and 0xFF).toByte()
            }
            return
        }

        val coeffs = coefficientsFor(mode, sampleRateHz)
        val c1 = coeffs[0]
        val c2 = coeffs[1]
        val c3 = coeffs[2]
        val shapingActive = mode != AdaptiveNoiseShapingMode.OFF

        var outIdx = 0
        var ch = 0
        for (i in 0 until totalSamples) {
            val scaled = floatSamples[i].toDouble().coerceIn(-1.0, 1.0) * 8388607.0
            val shaped = if (shapingActive) {
                scaled - (c1 * err1[ch] + c2 * err2[ch] + c3 * err3[ch])
            } else {
                scaled
            }
            val tpdf = ditherNextUnit() + ditherNextUnit()
            val qDouble = (shaped + tpdf).roundToInt().coerceIn(-8388608, 8388607).toDouble()

            if (shapingActive) {
                val err = (qDouble - shaped).coerceIn(-3.0, 3.0)
                err3[ch] = err2[ch]
                err2[ch] = err1[ch]
                err1[ch] = err
            }

            val q = qDouble.toInt()
            outBytes[outIdx++] = (q and 0xFF).toByte()
            outBytes[outIdx++] = ((q ushr 8) and 0xFF).toByte()
            outBytes[outIdx++] = ((q ushr 16) and 0xFF).toByte()

            ch++
            if (ch >= chCount) ch = 0
        }
    }

    /**
     * Shapes and quantizes [frames * channels] normalized samples to 24-bit effective precision packed into
     * 32-bit signed little-endian containers (lower 8 bits zeroed unless untouched).
     * Used only when noise shaping is actively required (e.g. bit-depth reduction or DSP final quantization).
     */
    fun quantizeToPcm32From24BitShapedLe(
        floatSamples: FloatArray,
        frameCount: Int,
        channels: Int,
        sampleRateHz: Int,
        mode: AdaptiveNoiseShapingMode,
        applyQuantizationDither: Boolean,
        ditherNextUnit: () -> Double,
        outBytes: ByteArray
    ) {
        val chCount = channels.coerceIn(1, capacity)
        val totalSamples = frameCount * chCount
        if (!applyQuantizationDither || mode == AdaptiveNoiseShapingMode.OFF) {
            var outIdx = 0
            for (i in 0 until totalSamples) {
                val clamped = floatSamples[i].toDouble().coerceIn(-1.0, 1.0)
                val q = (clamped * 2147483647.0).roundToInt().coerceIn(Int.MIN_VALUE, Int.MAX_VALUE)
                outBytes[outIdx++] = (q and 0xFF).toByte()
                outBytes[outIdx++] = ((q ushr 8) and 0xFF).toByte()
                outBytes[outIdx++] = ((q ushr 16) and 0xFF).toByte()
                outBytes[outIdx++] = ((q ushr 24) and 0xFF).toByte()
            }
            return
        }

        val coeffs = coefficientsFor(mode, sampleRateHz)
        val c1 = coeffs[0]
        val c2 = coeffs[1]
        val c3 = coeffs[2]

        var outIdx = 0
        var ch = 0
        for (i in 0 until totalSamples) {
            val scaled24 = floatSamples[i].toDouble().coerceIn(-1.0, 1.0) * 8388607.0
            val shaped = scaled24 - (c1 * err1[ch] + c2 * err2[ch] + c3 * err3[ch])
            val tpdf = ditherNextUnit() + ditherNextUnit()
            val q24 = (shaped + tpdf).roundToInt().coerceIn(-8388608, 8388607)
            val err = (q24.toDouble() - shaped).coerceIn(-3.0, 3.0)
            err3[ch] = err2[ch]
            err2[ch] = err1[ch]
            err1[ch] = err

            val q32 = q24 shl 8
            outBytes[outIdx++] = (q32 and 0xFF).toByte()
            outBytes[outIdx++] = ((q32 ushr 8) and 0xFF).toByte()
            outBytes[outIdx++] = ((q32 ushr 16) and 0xFF).toByte()
            outBytes[outIdx++] = ((q32 ushr 24) and 0xFF).toByte()

            ch++
            if (ch >= chCount) ch = 0
        }
    }

    companion object {
        // Error feedback taps [c1, c2, c3] where shaped = x - (c1*e1 + c2*e2 + c3*e3)
        // Subtracting error e = Q(shaped) - shaped means feedback transfer is NTF(z) = 1 + c1*z^-1 + c2*z^-2 + c3*z^-3
        private val COEFF_OFF = doubleArrayOf(0.0, 0.0, 0.0)
        // Conservative 2nd-order: 1 - 1.5z^-1 + 0.5625z^-2 (double real zero at z = 0.75, gentle +5.5 dB HF rise)
        private val COEFF_MOD_BASE = doubleArrayOf(-1.5, 0.5625, 0.0)
        private val COEFF_MOD_ULTRASONIC = doubleArrayOf(-1.0, 0.25, 0.0)
        // Psychoacoustic 3rd-order at <= 48 kHz; bounded at 88.2/96 kHz and >= 176.4 kHz to avoid ultrasonic spikes
        private val COEFF_PSY_48K = doubleArrayOf(-1.85, 1.15, -0.26)
        private val COEFF_PSY_96K = doubleArrayOf(-1.30, 0.42, 0.0)
        private val COEFF_PSY_192K = doubleArrayOf(-0.90, 0.20, 0.0)

        fun coefficientsFor(mode: AdaptiveNoiseShapingMode, sampleRateHz: Int): DoubleArray {
            return when (mode) {
                AdaptiveNoiseShapingMode.OFF -> COEFF_OFF
                AdaptiveNoiseShapingMode.MODERATE -> if (sampleRateHz >= 176400) COEFF_MOD_ULTRASONIC else COEFF_MOD_BASE
                AdaptiveNoiseShapingMode.PSYCHOACOUSTIC -> when {
                    sampleRateHz >= 176400 -> COEFF_PSY_192K
                    sampleRateHz >= 88200 -> COEFF_PSY_96K
                    else -> COEFF_PSY_48K
                }
            }
        }
    }
}
