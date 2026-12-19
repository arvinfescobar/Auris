package com.example.ui.components

import java.util.Locale
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Exact specification for a single displayed frequency band on the Now Playing spectrum analyzer.
 * Matches the logarithmically spaced 64-band FFT analysis in DspProcessor (20 Hz to 20 kHz,
 * 3 decades, -72 dBFS to 0 dBFS).
 */
data class SpectrumBandSpec(
    val index: Int,
    val sourceStartIndex: Int,
    val sourceEndIndex: Int,
    val lowHz: Double,
    val highHz: Double,
    val centerHz: Double,
    val bandwidthHz: Double,
    val octaveFractionLabel: String,
    val compactFreqLabel: String,
    val centerFreqLabel: String,
    val rangeLabel: String
)

/**
 * Pure frequency-band calculation and formatting helpers aligned 1:1 with the real PCM FFT
 * analysis pipeline (DspProcessor.computeAnalysisSnapshot / AudioEngine fallback).
 */
object SpectrumBandCalculator {
    const val SOURCE_BAND_COUNT = 64
    const val DISPLAY_BAR_COUNT = 32
    const val MIN_FREQ_HZ = 20.0
    const val MAX_FREQ_HZ = 20_000.0
    const val FREQ_DECADES = 3.0
    const val DB_FLOOR = -72.0f
    const val DB_RANGE = 72.0f

    val DISPLAY_BAND_SPECS: List<SpectrumBandSpec> = List(DISPLAY_BAR_COUNT) { idx ->
        val srcStart = (idx * SOURCE_BAND_COUNT) / DISPLAY_BAR_COUNT
        val srcEnd = (((idx + 1) * SOURCE_BAND_COUNT) / DISPLAY_BAR_COUNT)
            .coerceAtLeast(srcStart + 1)
            .coerceAtMost(SOURCE_BAND_COUNT)
        val lowHz = MIN_FREQ_HZ * 10.0.pow((srcStart.toDouble() / SOURCE_BAND_COUNT) * FREQ_DECADES)
        val highHz = MIN_FREQ_HZ * 10.0.pow((srcEnd.toDouble() / SOURCE_BAND_COUNT) * FREQ_DECADES)
        val centerHz = sqrt(lowHz * highHz)
        val bw = highHz - lowHz
        val octaves = ln(highHz / lowHz) / ln(2.0)
        val invOct = if (octaves > 0.001) (1.0 / octaves).roundToInt().coerceAtLeast(1) else 1
        SpectrumBandSpec(
            index = idx,
            sourceStartIndex = srcStart,
            sourceEndIndex = srcEnd,
            lowHz = lowHz,
            highHz = highHz,
            centerHz = centerHz,
            bandwidthHz = bw,
            octaveFractionLabel = "1/$invOct oct",
            compactFreqLabel = formatFrequencyHz(centerHz, compact = true),
            centerFreqLabel = formatFrequencyHz(centerHz, compact = false),
            rangeLabel = formatBandRange(lowHz, highHz)
        )
    }

    fun specForBar(index: Int): SpectrumBandSpec {
        return DISPLAY_BAND_SPECS[index.coerceIn(0, DISPLAY_BAR_COUNT - 1)]
    }

    /**
     * Converts normalized [0, 1] spectrum band energy from DspProcessor back to dBFS
     * using the exact inverse of `((db + 72.0) / 72.0).coerceIn(0, 1)`.
     */
    fun normalizedToDbfs(normalized: Float): Float {
        if (!normalized.isFinite() || normalized <= 0.0001f) return DB_FLOOR
        return (normalized.coerceIn(0f, 1f) * DB_RANGE - DB_RANGE).coerceIn(DB_FLOOR, 0f)
    }

    /**
     * Aggregates the 64-band FFT spectrum into the 32 displayed bands using the same
     * finite-safe mean pooling as the existing spectrum renderer.
     */
    fun aggregateDisplayBands(spectrumBands: FloatArray, isPlaying: Boolean, out: FloatArray) {
        for (idx in 0 until DISPLAY_BAR_COUNT) {
            if (!isPlaying || spectrumBands.isEmpty()) {
                out[idx] = 0f
            } else {
                val spec = DISPLAY_BAND_SPECS[idx]
                val srcEnd = spec.sourceEndIndex.coerceAtMost(spectrumBands.size)
                val srcStart = spec.sourceStartIndex.coerceAtMost(spectrumBands.size - 1)
                var sum = 0f
                var count = 0
                for (s in srcStart until srcEnd.coerceAtLeast(srcStart + 1).coerceAtMost(spectrumBands.size)) {
                    val v = spectrumBands[s]
                    if (v.isFinite()) {
                        sum += v.coerceIn(0f, 1f)
                        count++
                    }
                }
                out[idx] = if (count > 0) (sum / count).coerceIn(0f, 1f) else 0f
            }
        }
    }

    fun formatFrequencyHz(hz: Double, compact: Boolean = false): String {
        if (!hz.isFinite() || hz <= 0.0) return if (compact) "—" else "0 Hz"
        return if (hz < 1000.0) {
            val rounded = hz.roundToInt()
            if (compact) "$rounded" else "$rounded Hz"
        } else {
            val khz = hz / 1000.0
            if (compact) {
                if (khz >= 10.0) "${khz.roundToInt()}k"
                else String.format(Locale.US, "%.1fk", khz)
            } else {
                if (khz >= 10.0) String.format(Locale.US, "%.1f kHz", khz)
                else String.format(Locale.US, "%.2f kHz", khz)
            }
        }
    }

    fun formatBandRange(lowHz: Double, highHz: Double): String {
        return if (highHz < 1000.0) {
            "${lowHz.roundToInt()}–${highHz.roundToInt()} Hz"
        } else if (lowHz < 1000.0) {
            "${lowHz.roundToInt()} Hz–${formatFrequencyHz(highHz, compact = false)}"
        } else {
            val lowK = lowHz / 1000.0
            val highK = highHz / 1000.0
            if (lowK >= 10.0) {
                String.format(Locale.US, "%.1f–%.1f kHz", lowK, highK)
            } else {
                String.format(Locale.US, "%.2f–%.2f kHz", lowK, highK)
            }
        }
    }

    fun formatDbfs(db: Float, compact: Boolean = false): String {
        if (!db.isFinite() || db <= DB_FLOOR + 0.5f) {
            return if (compact) "-72" else "≤-72 dBFS"
        }
        return if (compact) {
            String.format(Locale.US, "%.0f", db)
        } else {
            String.format(Locale.US, "%.1f dBFS", db)
        }
    }

    /**
     * Maps an x touch coordinate inside a Canvas of width [canvasWidthPx] to the corresponding bar index.
     */
    fun barIndexForX(xPx: Float, canvasWidthPx: Float): Int {
        if (canvasWidthPx <= 0f) return 0
        val normalized = (xPx / canvasWidthPx).coerceIn(0f, 0.9999f)
        return (normalized * DISPLAY_BAR_COUNT).toInt().coerceIn(0, DISPLAY_BAR_COUNT - 1)
    }
}
