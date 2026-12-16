package com.example.audio.analysis

import kotlin.math.roundToInt

enum class SpectralSourcePoint(
    val shortLabel: String,
    val fullLabel: String,
    val disclaimer: String
) {
    PRE_DSP(
        shortLabel = "PRE-DSP",
        fullLabel = "Pre-DSP (Decoded PCM)",
        disclaimer = "Decoded audio PCM prior to Cinencci PEQ, FIR, Spatial, Dynamics & Stem processing."
    ),
    POST_DSP(
        shortLabel = "POST-DSP",
        fullLabel = "Post-DSP (Processed PCM)",
        disclaimer = "Audio PCM after active Cinencci DSP stages (identical to Pre-DSP during bypass)."
    ),
    OUTPUT_STREAM(
        shortLabel = "OUTPUT STREAM",
        fullLabel = "Output Stream (Sink Buffer)",
        disclaimer = "Final PCM buffer submitted to AAudio / AudioTrack. Physical DAC/speaker output requires external measurement equipment."
    )
}

enum class SpectralWindowType(
    val code: Int,
    val label: String,
    val summary: String
) {
    HANN(0, "Hann", "Balanced main-lobe width & sidelobe suppression (-31 dB). General mastering reference."),
    HAMMING(1, "Hamming", "Slightly narrower main lobe with higher distant sidelobes (-43 dB first)."),
    BLACKMAN_HARRIS(2, "Blackman-Harris", "Deepest sidelobe rejection (-92 dB) for resolving weak harmonics near strong fundamentals."),
    RECTANGULAR(3, "Rectangular", "Maximum frequency sharpness with high spectral leakage (-13 dB). Transient-test use.")
}

enum class SpectralChannelMode(
    val code: Int,
    val label: String
) {
    LR_SUM(0, "L+R"),
    LEFT(1, "Left"),
    RIGHT(2, "Right"),
    MID(3, "Mid"),
    SIDE(4, "Side")
}

enum class SpectralStatus(val label: String) {
    LIVE("LIVE"),
    FROZEN("FROZEN"),
    IDLE("IDLE"),
    UNAVAILABLE("UNAVAILABLE")
}

enum class SpectralFreqRange(
    val label: String,
    val minHz: Float,
    val maxHz: Float
) {
    FULL_20_20K("20 Hz – 20 kHz", 20f, 20000f),
    SUB_BASS("20 Hz – 1 kHz", 20f, 1000f),
    MIDS("100 Hz – 10 kHz", 100f, 10000f),
    AIR_HIGHS("5 kHz – 20 kHz", 5000f, 20000f),
    NYQUIST("20 Hz – Nyquist", 20f, 0f); // 0f resolves dynamically to minOf(sampleRate / 2f, 96000f)

    fun resolveMaxHz(sampleRateHz: Int): Float {
        val nyquist = (sampleRateHz.coerceAtLeast(8000) * 0.5f).coerceAtLeast(1000f)
        return if (maxHz <= 0f) nyquist else maxHz.coerceAtMost(nyquist)
    }

    fun resolveMinHz(resolvedMaxHz: Float): Float {
        return minHz.coerceAtMost((resolvedMaxHz - 100f).coerceAtLeast(20f))
    }
}

data class SpectralConfig(
    val fftSize: Int = 8192,
    val windowType: SpectralWindowType = SpectralWindowType.HANN,
    val overlapPercent: Float = 75f,
    val sourcePoint: SpectralSourcePoint = SpectralSourcePoint.POST_DSP,
    val channelMode: SpectralChannelMode = SpectralChannelMode.LR_SUM,
    val stereoSplitEnabled: Boolean = false,
    val peakHoldEnabled: Boolean = true,
    val averagingEnabled: Boolean = true,
    val averagingFactor: Float = 0.38f,
    val dynamicRangeDb: Float = 100f,
    val colorIntensity: Float = 1.0f,
    val scrollSpeed: Float = 1.0f,
    val historySeconds: Float = 12f,
    val freqRange: SpectralFreqRange = SpectralFreqRange.FULL_20_20K,
    val showWaterfall: Boolean = true,
    val showSpectrum: Boolean = true,
    val cursorEnabled: Boolean = false
) {
    val sanitizedFftSize: Int
        get() = when (fftSize) {
            2048, 4096, 8192, 16384 -> fftSize
            else -> 8192
        }

    val sanitizedOverlapPercent: Float
        get() = when {
            overlapPercent >= 85f -> 87.5f
            overlapPercent >= 65f -> 75f
            else -> 50f
        }

    val hopFrames: Int
        get() = (sanitizedFftSize * (1f - sanitizedOverlapPercent / 100f)).roundToInt().coerceAtLeast(256)

    companion object {
        val SUPPORTED_FFT_SIZES = listOf(2048, 4096, 8192, 16384)
        val SUPPORTED_OVERLAPS = listOf(50f, 75f, 87.5f)
        val SUPPORTED_DYNAMIC_RANGES = listOf(60f, 80f, 100f, 120f)
        val SUPPORTED_HISTORY_SECONDS = listOf(5f, 10f, 15f, 30f)

        fun describeResolutionTradeoff(fftSize: Int, sampleRateHz: Int): String {
            val sr = sampleRateHz.coerceAtLeast(8000)
            val df = sr.toFloat() / fftSize.toFloat()
            val windowMs = (fftSize.toFloat() * 1000f) / sr.toFloat()
            return "Δf = %.1f Hz/bin • Window = %.1f ms (Larger FFT sharpens sub-bass Hz precision; smaller FFT sharpens transient timing)"
                .format(df, windowMs)
        }
    }
}

data class SpectralTelemetryState(
    val status: SpectralStatus = SpectralStatus.IDLE,
    val sourcePoint: SpectralSourcePoint = SpectralSourcePoint.POST_DSP,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0, // 0 = unexposed / unavailable
    val channelCount: Int = 0,
    val isPlaybackActive: Boolean = false,
    val spectrumDb: FloatArray = FloatArray(SPECTRAL_LOG_BINS) { -120f },
    val spectrumRightDb: FloatArray = FloatArray(0),
    val peakHoldDb: FloatArray = FloatArray(SPECTRAL_LOG_BINS) { -120f },
    val peakFreqHz: Float = 0f,
    val peakLevelDb: Float = -120f,
    val rmsLeftDb: Float = -120f,
    val rmsRightDb: Float = -120f,
    val waterfallVersion: Long = 0L,
    val waterfallWidthCols: Int = WATERFALL_MAX_COLS,
    val waterfallHeightBins: Int = SPECTRAL_LOG_BINS,
    val activeHistorySeconds: Float = 12f,
    val usingNativeFft: Boolean = false
) {
    val channelLabel: String
        get() = when (channelCount) {
            1 -> "MONO"
            2 -> "STEREO"
            in 3..8 -> "${channelCount}CH"
            else -> "---"
        }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is SpectralTelemetryState) return false
        return status == other.status &&
            sourcePoint == other.sourcePoint &&
            sampleRateHz == other.sampleRateHz &&
            bitDepth == other.bitDepth &&
            channelCount == other.channelCount &&
            isPlaybackActive == other.isPlaybackActive &&
            waterfallVersion == other.waterfallVersion &&
            peakFreqHz == other.peakFreqHz &&
            peakLevelDb == other.peakLevelDb &&
            rmsLeftDb == other.rmsLeftDb &&
            rmsRightDb == other.rmsRightDb &&
            waterfallWidthCols == other.waterfallWidthCols &&
            activeHistorySeconds == other.activeHistorySeconds
    }

    override fun hashCode(): Int {
        var result = status.hashCode()
        result = 31 * result + sourcePoint.hashCode()
        result = 31 * result + sampleRateHz
        result = 31 * result + bitDepth
        result = 31 * result + waterfallVersion.hashCode()
        return result
    }

    companion object {
        const val SPECTRAL_LOG_BINS = 240
        const val WATERFALL_MAX_COLS = 360
    }
}

/**
 * Minimal Noir perceptual spectrogram LUT (256 levels):
 * Near-black -> Deep navy -> Cyan -> Teal -> Amber -> Soft white.
 */
object SpectrogramColorLut {
    private data class Stop(val t: Float, val r: Int, val g: Int, val b: Int)

    private val stops = arrayOf(
        Stop(0.00f, 0x06, 0x08, 0x0C), // Near-black (negligible energy)
        Stop(0.18f, 0x0B, 0x1B, 0x3B), // Deep navy (very low energy)
        Stop(0.44f, 0x00, 0xB8, 0xD4), // Cyan (moderate energy)
        Stop(0.68f, 0x14, 0xE0, 0xB5), // Teal (elevated energy)
        Stop(0.86f, 0xFF, 0xB3, 0x00), // Amber (high energy)
        Stop(1.00f, 0xF4, 0xF7, 0xFA)  // Soft white (highest intensity)
    )

    val argbTable: IntArray = IntArray(256) { idx ->
        val t = idx / 255f
        colorForNormalized(t)
    }

    fun colorForNormalized(norm: Float): Int {
        val t = norm.coerceIn(0f, 1f)
        for (i in 0 until stops.lastIndex) {
            val s0 = stops[i]
            val s1 = stops[i + 1]
            if (t <= s1.t) {
                val local = ((t - s0.t) / (s1.t - s0.t).coerceAtLeast(1e-5f)).coerceIn(0f, 1f)
                val r = (s0.r + ((s1.r - s0.r) * local)).roundToInt().coerceIn(0, 255)
                val g = (s0.g + ((s1.g - s0.g) * local)).roundToInt().coerceIn(0, 255)
                val b = (s0.b + ((s1.b - s0.b) * local)).roundToInt().coerceIn(0, 255)
                return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val last = stops.last()
        return (0xFF shl 24) or (last.r shl 16) or (last.g shl 8) or last.b
    }

    fun argbWithAgeFade(baseArgb: Int, ageFraction: Float): Int {
        // ageFraction: 0.0 = newest column (full luminance), 1.0 = oldest column (gradual fade into near-black)
        val keep = (1.0f - ageFraction * 0.42f).coerceIn(0.45f, 1.0f)
        val bgR = 0x06
        val bgG = 0x08
        val bgB = 0x0C
        val r = (bgR + (((baseArgb shr 16) and 0xFF) - bgR) * keep).roundToInt().coerceIn(0, 255)
        val g = (bgG + (((baseArgb shr 8) and 0xFF) - bgG) * keep).roundToInt().coerceIn(0, 255)
        val b = (bgB + ((baseArgb and 0xFF) - bgB) * keep).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }
}
