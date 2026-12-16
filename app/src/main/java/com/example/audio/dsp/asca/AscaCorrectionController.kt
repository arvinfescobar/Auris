package com.example.audio.dsp.asca

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Adaptive Correction Controller translating perceptual estimates into hysteresis-gated,
 * attack/release-smoothed, PEQ/FIR-aware 64-bit dynamic biquad coefficients.
 *
 * Strictly enforces conservative ASCA bounds:
 * - Bass management: -2.0 dB .. 0.0 dB
 * - Midrange:        -1.5 dB .. +1.5 dB
 * - Harshness:       -3.0 dB .. 0.0 dB
 * - Sibilance:       -3.0 dB .. 0.0 dB
 * - Broad spectral:  -1.5 dB .. +1.5 dB
 */
internal class AscaCorrectionController {

    private val currentFreqHz = doubleArrayOf(135.0, 560.0, 3200.0, 6800.0, 8500.0)
    private val currentQ = doubleArrayOf(0.92, 1.05, 2.20, 2.50, 0.71)
    private val currentGainDb = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val bandLatchedActive = BooleanArray(ASCA_NUM_FILTER_BANDS)

    private var sequenceCounter = 0L

    fun reset() {
        currentFreqHz[0] = 135.0
        currentFreqHz[1] = 560.0
        currentFreqHz[2] = 3200.0
        currentFreqHz[3] = 6800.0
        currentFreqHz[4] = 8500.0
        currentQ[0] = 0.92
        currentQ[1] = 1.05
        currentQ[2] = 2.20
        currentQ[3] = 2.50
        currentQ[4] = 0.71
        currentGainDb.fill(0.0)
        bandLatchedActive.fill(false)
    }

    fun stepAndSynthesize(
        estimate: AscaPerceptualEstimate,
        externalCtx: AscaExternalDspContext,
        sampleRateHz: Int,
        frameStepMs: Double,
        producedAtAudioSample: Long,
        totalFramesAnalyzed: Long,
        underrunDecayCount: Long
    ): AscaPublishedCorrection {
        val sr = sampleRateHz.coerceIn(8000, 768000)
        val dtMs = frameStepMs.coerceIn(1.0, 80.0)

        // Coexistence awareness scaling: avoid fighting user PEQ or FIR curves in the same band
        val bassCoexScale = computeCoexistenceScale(externalCtx.bassRegionEqDb, estimate.bassTargetGainDb, externalCtx.firEnabled)
        val midCoexScale = computeCoexistenceScale(externalCtx.midRegionEqDb, estimate.midTargetGainDb, externalCtx.firEnabled)
        val harshCoexScale = computeCoexistenceScale(externalCtx.upperMidRegionEqDb, estimate.harshTargetGainDb, externalCtx.firEnabled)
        val sibCoexScale = computeCoexistenceScale(externalCtx.sibilanceRegionEqDb, estimate.sibTargetGainDb, externalCtx.firEnabled)
        val refineCoexScale = computeCoexistenceScale(externalCtx.airRegionEqDb, estimate.refineTargetGainDb, externalCtx.firEnabled)

        updateBand(
            idx = 0,
            rawFreqHz = estimate.bassFreqHz,
            rawQ = estimate.bassQ,
            rawGainDb = (estimate.bassTargetGainDb * bassCoexScale).coerceIn(-2.0, 0.0),
            confidence = estimate.bassConfidence,
            attackMs = 55.0,
            releaseMs = 260.0,
            freqSlewMs = 140.0,
            dtMs = dtMs,
            sr = sr,
            minGainDb = -2.0,
            maxGainDb = 0.0
        )

        updateBand(
            idx = 1,
            rawFreqHz = estimate.midFreqHz,
            rawQ = estimate.midQ,
            rawGainDb = (estimate.midTargetGainDb * midCoexScale).coerceIn(-1.5, 1.5),
            confidence = estimate.midConfidence,
            attackMs = 70.0,
            releaseMs = 280.0,
            freqSlewMs = 160.0,
            dtMs = dtMs,
            sr = sr,
            minGainDb = -1.5,
            maxGainDb = 1.5
        )

        updateBand(
            idx = 2,
            rawFreqHz = estimate.harshFreqHz,
            rawQ = estimate.harshQ,
            rawGainDb = (estimate.harshTargetGainDb * harshCoexScale).coerceIn(-3.0, 0.0),
            confidence = estimate.harshConfidence,
            attackMs = 36.0,
            releaseMs = 210.0,
            freqSlewMs = 95.0,
            dtMs = dtMs,
            sr = sr,
            minGainDb = -3.0,
            maxGainDb = 0.0
        )

        updateBand(
            idx = 3,
            rawFreqHz = estimate.sibFreqHz,
            rawQ = estimate.sibQ,
            rawGainDb = (estimate.sibTargetGainDb * sibCoexScale).coerceIn(-3.0, 0.0),
            confidence = estimate.sibConfidence,
            attackMs = 14.0,
            releaseMs = 85.0,
            freqSlewMs = 60.0,
            dtMs = dtMs,
            sr = sr,
            minGainDb = -3.0,
            maxGainDb = 0.0
        )

        updateBand(
            idx = 4,
            rawFreqHz = estimate.refineFreqHz,
            rawQ = estimate.refineQ,
            rawGainDb = (estimate.refineTargetGainDb * refineCoexScale).coerceIn(-1.5, 1.5),
            confidence = estimate.refineConfidence,
            attackMs = 180.0,
            releaseMs = 420.0,
            freqSlewMs = 250.0,
            dtMs = dtMs,
            sr = sr,
            minGainDb = -1.5,
            maxGainDb = 1.5
        )

        // Cap aggregate positive boost strictly <= +1.5 dB across all bands
        val totalPositiveDb = currentGainDb.filter { it > 0.0 }.sum()
        if (totalPositiveDb > 1.5) {
            val scale = 1.5 / totalPositiveDb
            for (i in 0 until ASCA_NUM_FILTER_BANDS) {
                if (currentGainDb[i] > 0.0) {
                    currentGainDb[i] *= scale
                }
            }
        }

        val maxPositiveBoost = currentGainDb.filter { it > 0.0 }.sum().coerceIn(0.0, 1.5)

        val coeffs = Array(ASCA_NUM_FILTER_BANDS) { idx ->
            val g = currentGainDb[idx]
            val f = currentFreqHz[idx]
            val q = currentQ[idx]
            if (abs(g) < 0.015) {
                AscaBiquadCoeffs(b0 = 1.0, b1 = 0.0, b2 = 0.0, a1 = 0.0, a2 = 0.0, gainDb = 0.0, freqHz = f, q = q)
            } else if (idx == 4) {
                computeHighShelf64(f, g, q, sr)
            } else {
                computePeaking64(f, g, q, sr)
            }
        }

        sequenceCounter++
        return AscaPublishedCorrection(
            sampleRateHz = sr,
            sequenceId = sequenceCounter,
            producedAtAudioSample = producedAtAudioSample,
            bands = coeffs,
            maxPositiveBoostDb = maxPositiveBoost,
            telemetry = AscaAnalysisTelemetry(
                sampleRateHz = sr,
                isSignalActive = estimate.isSignalActive,
                activeErbBandCount = estimate.activeBandCount,
                spectralCentroidHz = estimate.spectralCentroidHz,
                spectralFlatness = estimate.spectralFlatness,
                simultaneousMaskingExcessDb = estimate.simultaneousMaskingExcessDb,
                transientFluxScore = estimate.transientFluxScore,
                postMaskingEnvelope = estimate.postMaskingEnvelope,
                sibilanceScore = estimate.sibScore,
                sibilanceFreqHz = currentFreqHz[3],
                harshnessScore = estimate.harshScore,
                harshnessFreqHz = currentFreqHz[2],
                overallConfidence = estimate.overallConfidence,
                bassGainDb = currentGainDb[0],
                midrangeGainDb = currentGainDb[1],
                harshnessGainDb = currentGainDb[2],
                sibilanceGainDb = currentGainDb[3],
                refinementGainDb = currentGainDb[4],
                framesAnalyzed = totalFramesAnalyzed,
                workerUnderrunDecayCount = underrunDecayCount
            )
        )
    }

    private fun updateBand(
        idx: Int,
        rawFreqHz: Double,
        rawQ: Double,
        rawGainDb: Double,
        confidence: Double,
        attackMs: Double,
        releaseMs: Double,
        freqSlewMs: Double,
        dtMs: Double,
        sr: Int,
        minGainDb: Double,
        maxGainDb: Double
    ) {
        // Hysteresis gate prevents threshold chattering
        val wasActive = bandLatchedActive[idx]
        val latched = when {
            !wasActive && confidence >= 0.24 -> true
            wasActive && confidence < 0.11 -> false
            else -> wasActive
        }
        bandLatchedActive[idx] = latched

        val targetDb = if (latched) rawGainDb.coerceIn(minGainDb, maxGainDb) else 0.0
        val currentDb = currentGainDb[idx]
        val isAttacking = abs(targetDb) > abs(currentDb)
        val tauMs = if (isAttacking) attackMs else releaseMs
        val alpha = 1.0 - exp(-dtMs / tauMs.coerceAtLeast(1.0))
        val nextDb = (currentDb + alpha * (targetDb - currentDb)).coerceIn(minGainDb, maxGainDb)
        currentGainDb[idx] = if (abs(nextDb) < 0.008 && !latched) 0.0 else nextDb

        val nyquistSafe = (sr * 0.44).coerceAtLeast(1000.0)
        val safeTargetFreq = rawFreqHz.coerceIn(24.0, nyquistSafe)
        val freqAlpha = 1.0 - exp(-dtMs / freqSlewMs.coerceAtLeast(5.0))
        currentFreqHz[idx] = (currentFreqHz[idx] + freqAlpha * (safeTargetFreq - currentFreqHz[idx]))
            .coerceIn(24.0, nyquistSafe)

        val safeTargetQ = rawQ.coerceIn(0.5, 4.5)
        currentQ[idx] = (currentQ[idx] + freqAlpha * (safeTargetQ - currentQ[idx])).coerceIn(0.5, 4.5)
    }

    private fun computeCoexistenceScale(
        externalRegionDb: Double,
        ascaTargetDb: Double,
        firEnabled: Boolean
    ): Double {
        var scale = if (firEnabled) 0.72 else 1.0
        // If user PEQ already cut or boosted > 1.5 dB in the same polarity, scale back ASCA to avoid double-processing
        if (abs(externalRegionDb) > 1.5 && externalRegionDb * ascaTargetDb > 0.0) {
            val reduction = (abs(externalRegionDb) / 8.0).coerceIn(0.0, 0.70)
            scale *= (1.0 - reduction)
        }
        return scale.coerceIn(0.25, 1.0)
    }

    companion object {
        fun computePeaking64(freqHz: Double, gainDb: Double, q: Double, sampleRate: Int): AscaBiquadCoeffs {
            val sr = sampleRate.coerceIn(8000, 768000).toDouble()
            val nyquistSafe = (sr * 0.45).coerceAtLeast(500.0)
            val f0 = freqHz.coerceIn(20.0, nyquistSafe)
            val qVal = q.coerceIn(0.4, 5.0)
            val clampedGain = gainDb.coerceIn(-3.0, 1.5)
            val a = 10.0.pow(clampedGain / 40.0)
            val w0 = 2.0 * PI * f0 / sr
            val alpha = sin(w0) / (2.0 * qVal)
            val cosW0 = cos(w0)

            val b0 = 1.0 + alpha * a
            val b1 = -2.0 * cosW0
            val b2 = 1.0 - alpha * a
            val a0 = 1.0 + alpha / a
            val a1 = -2.0 * cosW0
            val a2 = 1.0 - alpha / a
            return normalizeCoeffs(b0, b1, b2, a0, a1, a2, clampedGain, f0, qVal)
        }

        fun computeHighShelf64(freqHz: Double, gainDb: Double, q: Double, sampleRate: Int): AscaBiquadCoeffs {
            val sr = sampleRate.coerceIn(8000, 768000).toDouble()
            val nyquistSafe = (sr * 0.44).coerceAtLeast(500.0)
            val f0 = freqHz.coerceIn(400.0, nyquistSafe)
            val qVal = q.coerceIn(0.5, 1.5)
            val clampedGain = gainDb.coerceIn(-1.5, 1.5)
            val a = 10.0.pow(clampedGain / 40.0)
            val sqrtA = sqrt(a)
            val w0 = 2.0 * PI * f0 / sr
            val cosW0 = cos(w0)
            val alpha = sin(w0) / (2.0 * qVal)

            val b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha)
            val b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
            val b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha)
            val a0 = (a + 1.0) - (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha
            val a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
            val a2 = (a + 1.0) - (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha
            return normalizeCoeffs(b0, b1, b2, a0, a1, a2, clampedGain, f0, qVal)
        }

        private fun normalizeCoeffs(
            b0: Double,
            b1: Double,
            b2: Double,
            a0: Double,
            a1: Double,
            a2: Double,
            gainDb: Double,
            freqHz: Double,
            q: Double
        ): AscaBiquadCoeffs {
            if (!a0.isFinite() || abs(a0) < 1e-12) {
                return AscaBiquadCoeffs(freqHz = freqHz, q = q)
            }
            val nb0 = b0 / a0
            val nb1 = b1 / a0
            val nb2 = b2 / a0
            val na1 = a1 / a0
            val na2 = a2 / a0
            return if (nb0.isFinite() && nb1.isFinite() && nb2.isFinite() && na1.isFinite() && na2.isFinite()) {
                AscaBiquadCoeffs(nb0, nb1, nb2, na1, na2, gainDb, freqHz, q)
            } else {
                AscaBiquadCoeffs(freqHz = freqHz, q = q)
            }
        }
    }
}
