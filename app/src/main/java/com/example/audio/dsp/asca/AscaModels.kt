package com.example.audio.dsp.asca

import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.PeqFilterType
import kotlin.math.abs

internal const val ASCA_NUM_ERB_BANDS = 24
internal const val ASCA_NUM_FILTER_BANDS = 5

/**
 * Definition of one Glasberg-Moore ERB critical band mapped onto the active Nyquist span.
 */
data class AscaErbBandDef(
    val index: Int,
    val lowHz: Double,
    val centerHz: Double,
    val highHz: Double,
    val equalLoudnessWeight: Double,
    val downSpreadSlopeDbPerErb: Double,
    val upSpreadSlopeDbPerErb: Double
)

/**
 * Coarse summary of active non-ASCA DSP stages so ASCA never fights or double-corrects
 * user Parametric EQ, FIR Convolution, or Spatial processing.
 */
data class AscaExternalDspContext(
    val masterDspEnabled: Boolean = false,
    val peqEnabled: Boolean = false,
    val firEnabled: Boolean = false,
    val spatialEnabled: Boolean = false,
    val harmonicEnabled: Boolean = false,
    val dynamicsEnabled: Boolean = false,
    val bassRegionEqDb: Double = 0.0,
    val midRegionEqDb: Double = 0.0,
    val upperMidRegionEqDb: Double = 0.0,
    val sibilanceRegionEqDb: Double = 0.0,
    val airRegionEqDb: Double = 0.0
) {
    companion object {
        fun fromDspSettings(settings: DspSettings): AscaExternalDspContext {
            if (!settings.isMasterDspEnabled) return AscaExternalDspContext()
            var bassDb = 0.0
            var midDb = 0.0
            var upperMidDb = 0.0
            var sibDb = 0.0
            var airDb = 0.0
            if (settings.isPeqEnabled) {
                for (band in settings.peqBands) {
                    if (!band.isEnabled || abs(band.gainDb) <= 0.05f) continue
                    val g = band.gainDb.toDouble()
                    val f = band.freqHz.toDouble()
                    when (band.filterType) {
                        PeqFilterType.LOW_SHELF -> {
                            if (f >= 40.0) bassDb += g
                            if (f >= 250.0) midDb += g * 0.5
                        }
                        PeqFilterType.HIGH_SHELF -> {
                            if (f <= 6000.0) sibDb += g * 0.7
                            airDb += g
                        }
                        PeqFilterType.PEAKING -> {
                            when {
                                f < 250.0 -> bassDb += g
                                f < 1600.0 -> midDb += g
                                f < 4800.0 -> upperMidDb += g
                                f < 10500.0 -> sibDb += g
                                else -> airDb += g
                            }
                        }
                        else -> Unit
                    }
                }
            }
            return AscaExternalDspContext(
                masterDspEnabled = true,
                peqEnabled = settings.isPeqEnabled,
                firEnabled = settings.convolution.isEnabled,
                spatialEnabled = settings.spatial.safEnabled || abs(settings.spatial.stereoWidth - 1.0f) > 0.05f,
                harmonicEnabled = settings.harmonic.isEnabled,
                dynamicsEnabled = settings.dynamics.isEnabled || settings.dynamics.limiterEnabled,
                bassRegionEqDb = bassDb.coerceIn(-24.0, 24.0),
                midRegionEqDb = midDb.coerceIn(-24.0, 24.0),
                upperMidRegionEqDb = upperMidDb.coerceIn(-24.0, 24.0),
                sibilanceRegionEqDb = sibDb.coerceIn(-24.0, 24.0),
                airRegionEqDb = airDb.coerceIn(-24.0, 24.0)
            )
        }
    }
}

/**
 * Filter topology assigned to each of the 5 real-time 64-bit dynamic ASCA biquad bands.
 */
enum class AscaBandRole {
    BASS_MASKING_CONTROL,       // <= -2.0 dB
    MIDRANGE_MASKING_BALANCE,   // -1.5 .. +1.5 dB
    HARSHNESS_RESONANCE,        // <= -3.0 dB
    SIBILANCE_CONTROL,          // <= -3.0 dB
    SPECTRAL_REFINEMENT         // -1.5 .. +1.5 dB
}

/**
 * Target parametric parameters for a single ASCA band.
 */
data class AscaBandParams(
    val role: AscaBandRole,
    val freqHz: Double,
    val q: Double,
    val gainDb: Double,
    val confidence: Double,
    val isHighShelf: Boolean = false
)

/**
 * Precomputed normalized 64-bit TDF-II coefficients for one dynamic ASCA biquad stage.
 */
data class AscaBiquadCoeffs(
    val b0: Double = 1.0,
    val b1: Double = 0.0,
    val b2: Double = 0.0,
    val a1: Double = 0.0,
    val a2: Double = 0.0,
    val gainDb: Double = 0.0,
    val freqHz: Double = 1000.0,
    val q: Double = 1.0
) {
    val isUnity: Boolean
        get() = abs(gainDb) < 0.015
}

/**
 * Immutable telemetry snapshot describing ASCA's live spectral/perceptual analysis.
 */
data class AscaAnalysisTelemetry(
    val sampleRateHz: Int = 48000,
    val isSignalActive: Boolean = false,
    val activeErbBandCount: Int = 0,
    val spectralCentroidHz: Double = 0.0,
    val spectralFlatness: Double = 0.0,
    val simultaneousMaskingExcessDb: Double = 0.0,
    val transientFluxScore: Double = 0.0,
    val postMaskingEnvelope: Double = 0.0,
    val sibilanceScore: Double = 0.0,
    val sibilanceFreqHz: Double = 6800.0,
    val harshnessScore: Double = 0.0,
    val harshnessFreqHz: Double = 3200.0,
    val overallConfidence: Double = 0.0,
    val bassGainDb: Double = 0.0,
    val midrangeGainDb: Double = 0.0,
    val harshnessGainDb: Double = 0.0,
    val sibilanceGainDb: Double = 0.0,
    val refinementGainDb: Double = 0.0,
    val framesAnalyzed: Long = 0L,
    val workerUnderrunDecayCount: Long = 0L
)

/**
 * Immutable correction packet published atomically from the background ASCA worker
 * to the lock-free audio callback via [java.util.concurrent.atomic.AtomicReference].
 */
data class AscaPublishedCorrection(
    val sampleRateHz: Int,
    val sequenceId: Long,
    val producedAtAudioSample: Long,
    val bands: Array<AscaBiquadCoeffs>,
    val maxPositiveBoostDb: Double,
    val telemetry: AscaAnalysisTelemetry
) {
    companion object {
        fun unity(sampleRateHz: Int, sequenceId: Long = 0L, producedAtSample: Long = 0L): AscaPublishedCorrection {
            val identity = Array(ASCA_NUM_FILTER_BANDS) { idx ->
                val defaultFreq = when (idx) {
                    0 -> 135.0
                    1 -> 550.0
                    2 -> 3200.0
                    3 -> 6800.0
                    else -> 8500.0
                }
                AscaBiquadCoeffs(freqHz = defaultFreq)
            }
            return AscaPublishedCorrection(
                sampleRateHz = sampleRateHz,
                sequenceId = sequenceId,
                producedAtAudioSample = producedAtSample,
                bands = identity,
                maxPositiveBoostDb = 0.0,
                telemetry = AscaAnalysisTelemetry(sampleRateHz = sampleRateHz)
            )
        }
    }
}
