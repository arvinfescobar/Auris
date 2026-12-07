package com.example.audio.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Auris Sound — Chronosonic XVX Virtual Loudspeaker Acoustic Engine.
 *
 * Models a pair of reference floorstanding stereo loudspeakers inspired by Wilson Audio Chronosonic XVX
 * positioned in a controlled ~3.0m equilateral V-Speaker listening triangle (±30 deg azimuth).
 *
 * Pipeline characteristics:
 * - Independent dual-channel (2x2 stereo crosstalk matrix) FIR convolution engine running at 64-bit precision
 * - Does not collide with or duplicate user Studio FIR Convolution or SAF Spatial modes
 * - Extended 20 Hz - 30 kHz bandwidth on high-sample-rate hardware (>= 96 kHz), with anti-aliasing
 *   band-limiting at 44.1 / 48 kHz so standard rates never fold ultrasonic energy into the audible band
 * - Click-free linear crossfade ramp (~18 ms) when toggling on/off during active playback
 * - Zero signal coloration when disabled and ramped down
 */
class AurisSoundProcessor {

    private var sampleRateHz: Int = 48000
    private var enabled: Boolean = false
    private var wetGain: Double = 0.0
    private var rampStepPerSample: Double = 1.0 / (0.018 * 48000.0)

    private var kernelLen: Int = 0
    private var fftSize: Int = 1024
    private var blockSize: Int = 512

    // Direct (L->L / R->R) and Contralateral (R->L / L->R) Frequency-Domain FIR spectra
    private var directSpecRe = DoubleArray(0)
    private var directSpecIm = DoubleArray(0)
    private var crossSpecRe = DoubleArray(0)
    private var crossSpecIm = DoubleArray(0)

    // Overlap-add streaming buffers
    private var inRingL = DoubleArray(0)
    private var inRingR = DoubleArray(0)
    private var overlapL = DoubleArray(0)
    private var overlapR = DoubleArray(0)
    private var fifoFill: Int = 0

    // Scratch FFT arrays
    private var fftReL = DoubleArray(0)
    private var fftImL = DoubleArray(0)
    private var fftReR = DoubleArray(0)
    private var fftImR = DoubleArray(0)
    private var workReL = DoubleArray(0)
    private var workImL = DoubleArray(0)
    private var workReR = DoubleArray(0)
    private var workImR = DoubleArray(0)
    private var dryRingL = DoubleArray(0)
    private var dryRingR = DoubleArray(0)

    private var predictedBoostDb: Float = 2.4f

    init {
        rebuildKernel(48000)
    }

    @Synchronized
    fun setEnabled(enable: Boolean) {
        enabled = enable
    }

    @Synchronized
    fun isEnabled(): Boolean = enabled

    @Synchronized
    fun isActiveOrRamping(): Boolean = enabled || wetGain > 1e-6

    @Synchronized
    fun getPredictedBoostDb(): Float = if (enabled) predictedBoostDb else 0f

    @Synchronized
    fun configureSampleRate(sampleRate: Int) {
        val safeRate = sampleRate.coerceIn(8000, 768000)
        if (safeRate != sampleRateHz || kernelLen == 0) {
            rebuildKernel(safeRate)
        }
    }

    @Synchronized
    fun resetState() {
        inRingL.fill(0.0)
        inRingR.fill(0.0)
        overlapL.fill(0.0)
        overlapR.fill(0.0)
        dryRingL.fill(0.0)
        dryRingR.fill(0.0)
        fifoFill = 0
        wetGain = if (enabled) 1.0 else 0.0
    }

    private fun rebuildKernel(rate: Int) {
        sampleRateHz = rate
        rampStepPerSample = 1.0 / (0.018 * rate).coerceAtLeast(16.0)

        // ~18 ms FIR window captures full direct response, pinna-neutral presence, ITD, and early room reflections
        val targetTaps = when {
            rate >= 176400 -> 2048
            rate >= 88200 -> 1024
            else -> 512
        }
        val nFft = targetTaps * 2
        val bSize = targetTaps

        val (hDirect, hCross, peakBoostDb) = synthesizeChronosonicXvxKernels(rate, targetTaps)

        val dRe = DoubleArray(nFft)
        val dIm = DoubleArray(nFft)
        val cRe = DoubleArray(nFft)
        val cIm = DoubleArray(nFft)
        for (i in 0 until targetTaps) {
            dRe[i] = hDirect[i]
            cRe[i] = hCross[i]
        }
        FirImpulseEngine.fft(dRe, dIm, inverse = false)
        FirImpulseEngine.fft(cRe, cIm, inverse = false)

        kernelLen = targetTaps
        fftSize = nFft
        blockSize = bSize
        directSpecRe = dRe
        directSpecIm = dIm
        crossSpecRe = cRe
        crossSpecIm = cIm
        predictedBoostDb = peakBoostDb

        inRingL = DoubleArray(bSize)
        inRingR = DoubleArray(bSize)
        overlapL = DoubleArray(bSize)
        overlapR = DoubleArray(bSize)
        dryRingL = DoubleArray(bSize)
        dryRingR = DoubleArray(bSize)
        fftReL = DoubleArray(nFft)
        fftImL = DoubleArray(nFft)
        fftReR = DoubleArray(nFft)
        fftImR = DoubleArray(nFft)
        workReL = DoubleArray(nFft)
        workImL = DoubleArray(nFft)
        workReR = DoubleArray(nFft)
        workImR = DoubleArray(nFft)
        fifoFill = 0
    }

    /**
     * Processes stereo samples in-place in 64-bit precision.
     * Supports click-free ramp-in and ramp-out when toggled live.
     */
    @Synchronized
    fun processStereoInPlace(left: DoubleArray, right: DoubleArray, numFrames: Int) {
        if (numFrames <= 0) return
        if (!enabled && wetGain <= 1e-6) {
            wetGain = 0.0
            return
        }

        val targetGain = if (enabled) 1.0 else 0.0
        for (i in 0 until numFrames) {
            val dryL = if (left[i].isFinite()) left[i] else 0.0
            val dryR = if (right[i].isFinite()) right[i] else 0.0

            // Smooth crossfade ramp prevents click/pop when toggling mid-track
            if (wetGain < targetGain) {
                wetGain = (wetGain + rampStepPerSample).coerceAtMost(targetGain)
            } else if (wetGain > targetGain) {
                wetGain = (wetGain - rampStepPerSample).coerceAtLeast(targetGain)
            }

            // Emit already-convolved sample for current index using previously flushed block,
            // or accumulate into overlap-add block:
            inRingL[fifoFill] = dryL
            inRingR[fifoFill] = dryR
            val convolvedL = dryRingL[fifoFill]
            val convolvedR = dryRingR[fifoFill]
            fifoFill++

            if (fifoFill >= blockSize) {
                convolveBlock()
                fifoFill = 0
            }

            val mix = wetGain
            left[i] = dryL * (1.0 - mix) + convolvedL * mix
            right[i] = dryR * (1.0 - mix) + convolvedR * mix
        }
    }

    private fun convolveBlock() {
        val n = fftSize
        val b = blockSize
        fftReL.fill(0.0)
        fftImL.fill(0.0)
        fftReR.fill(0.0)
        fftImR.fill(0.0)
        for (i in 0 until b) {
            fftReL[i] = inRingL[i]
            fftReR[i] = inRingR[i]
        }
        FirImpulseEngine.fft(fftReL, fftImL, inverse = false)
        FirImpulseEngine.fft(fftReR, fftImR, inverse = false)

        // Stereo 2x2 Matrix in frequency domain:
        // OutL = H_direct * InL + H_cross * InR
        // OutR = H_direct * InR + H_cross * InL
        for (k in 0 until n) {
            val dRe = directSpecRe[k]
            val dIm = directSpecIm[k]
            val cRe = crossSpecRe[k]
            val cIm = crossSpecIm[k]

            val inLRe = fftReL[k]
            val inLIm = fftImL[k]
            val inRRe = fftReR[k]
            val inRIm = fftImR[k]

            workReL[k] = (inLRe * dRe - inLIm * dIm) + (inRRe * cRe - inRIm * cIm)
            workImL[k] = (inLRe * dIm + inLIm * dRe) + (inRRe * cIm + inRIm * cRe)

            workReR[k] = (inRRe * dRe - inRIm * dIm) + (inLRe * cRe - inLIm * cIm)
            workImR[k] = (inRRe * dIm + inRIm * dRe) + (inLRe * cIm + inLIm * cRe)
        }

        FirImpulseEngine.fft(workReL, workImL, inverse = true)
        FirImpulseEngine.fft(workReR, workImR, inverse = true)

        for (i in 0 until b) {
            dryRingL[i] = workReL[i] + overlapL[i]
            dryRingR[i] = workReR[i] + overlapR[i]
            overlapL[i] = workReL[b + i]
            overlapR[i] = workReR[b + i]
        }
    }

    companion object {
        /**
         * Synthesizes a 3.0m V-Speaker Chronosonic XVX stereo FIR impulse pair:
         * - Direct kernel (L->L, R->R): near-linear phase floorstanding voicing (effortless 36 Hz sub extension,
         *   organic 110 Hz mid-bass warmth, crystalline 2.2 kHz open-baffle clarity, extended tweeter air up to
         *   30 kHz when fs >= 96 kHz, gracefully anti-aliased below 0.45*fs when fs < 96 kHz) + 3m early reflections.
         * - Cross kernel (R->L, L->R): 0.27 ms ITD + 680 Hz head-shadow lowpass + controlled out-of-phase crosstalk
         *   imaging widening so headphones sound like physical loudspeakers placed 3m ahead.
         */
        fun synthesizeChronosonicXvxKernels(
            sampleRate: Int,
            taps: Int
        ): Triple<DoubleArray, DoubleArray, Float> {
            val hDirect = DoubleArray(taps)
            val hCross = DoubleArray(taps)

            val nFft = 2048
            val specMagDirect = DoubleArray(nFft / 2 + 1)
            val maxSupportedHz = minOf(30000.0, sampleRate * 0.45)

            for (k in 0..nFft / 2) {
                val freq = (k.toDouble() / (nFft / 2)) * (sampleRate * 0.5)
                var db = 0.0
                if (freq < 20.0) {
                    // Sub-sonic controlled excursion roll-off below 20 Hz
                    val subRatio = (freq / 20.0).coerceAtLeast(0.05)
                    db += 20.0 * log10(subRatio) * 0.25
                }
                // 36 Hz deep dual-woofer foundation shelf (+1.5 dB)
                db += 1.5 / (1.0 + (freq / 58.0).pow(2.0))
                // 115 Hz natural cabinet acoustic weight (+0.7 dB bell)
                db += 0.7 * exp(-0.5 * ((log10(freq.coerceAtLeast(15.0)) - log10(115.0)) / 0.24).pow(2.0))
                // Subtle BBC-dip style upper-mid smoothness around 2.8 kHz (-0.5 dB) paired with +0.9 dB 6 kHz articulation
                db -= 0.45 * exp(-0.5 * ((log10(freq.coerceAtLeast(20.0)) - log10(2800.0)) / 0.16).pow(2.0))
                db += 0.85 * exp(-0.5 * ((log10(freq.coerceAtLeast(20.0)) - log10(6200.0)) / 0.20).pow(2.0))
                // Open air / diamond-beryllium tweeter extension (+1.35 dB @ 14.5 kHz, sustained to maxSupportedHz)
                if (sampleRate >= 88200) {
                    db += 1.35 * exp(-0.5 * ((log10(freq.coerceAtLeast(20.0)) - log10(15500.0)) / 0.28).pow(2.0))
                } else {
                    db += 1.05 * exp(-0.5 * ((log10(freq.coerceAtLeast(20.0)) - log10(13200.0)) / 0.22).pow(2.0))
                }
                // Ultrasonic roll-off above maxSupportedHz (30 kHz on >= 96 kHz, 0.45*fs otherwise)
                if (freq > maxSupportedHz) {
                    val over = (freq - maxSupportedHz) / (sampleRate * 0.5 - maxSupportedHz).coerceAtLeast(200.0)
                    db -= 24.0 * over.coerceIn(0.0, 1.0).pow(2.0)
                }
                specMagDirect[k] = 10.0.pow(db / 20.0)
            }

            // Convert magnitude curve into short-latency causal linear-phase impulse via IFFT
            val irRe = DoubleArray(nFft)
            val irIm = DoubleArray(nFft)
            for (k in 0..nFft / 2) {
                irRe[k] = specMagDirect[k]
                if (k in 1 until nFft / 2) {
                    irRe[nFft - k] = specMagDirect[k]
                }
            }
            FirImpulseEngine.fft(irRe, irIm, inverse = true)

            // Center direct impulse cleanly at a tight pre-ringing-safe offset (~24 samples or proportional)
            val centerIdx = (taps / 12).coerceIn(16, 96)
            for (i in 0 until taps) {
                val offset = i - centerIdx
                val wrapped = ((offset % nFft) + nFft) % nFft
                val halfSpan = centerIdx.toDouble()
                val win = if (abs(offset) <= centerIdx) {
                    0.54 + 0.46 * cos(PI * offset / halfSpan)
                } else {
                    // Exponential decay beyond direct core
                    exp(-abs(offset - centerIdx) / (0.0018 * sampleRate))
                }
                hDirect[i] = irRe[wrapped] * win
            }

            // Inject discrete 3.0m V-Speaker early floor/sidewall reflections (zero diffuse mud)
            val refl1 = (0.0046 * sampleRate).toInt().coerceIn(centerIdx + 8, taps - 8)
            val refl2 = (0.0091 * sampleRate).toInt().coerceIn(centerIdx + 12, taps - 4)
            if (refl1 < taps - 2) {
                hDirect[refl1] += 0.042
                hDirect[refl1 + 1] += 0.022
            }
            if (refl2 < taps - 2) {
                hDirect[refl2] -= 0.026
                hDirect[refl2 + 1] -= 0.014
            }

            // Synthesize contralateral head-shadowed acoustic cross-path (0.27 ms ITD, low-passed ~680 Hz + slight crosstalk cancel tail)
            val itdDelaySamples = (0.00027 * sampleRate).toInt().coerceAtLeast(1)
            val crossStart = (centerIdx + itdDelaySamples).coerceIn(2, taps - 16)
            val lpfAlpha = exp(-2.0 * PI * 680.0 / sampleRate)
            var prev = 0.0
            for (i in crossStart until taps) {
                val impulse = if (i == crossStart) 1.0 else 0.0
                val filtered = (1.0 - lpfAlpha) * impulse + lpfAlpha * prev
                prev = filtered
                hCross[i] = filtered * 0.145
            }
            // Subtle high-band acoustic crosstalk compensation notch for crisp Chronosonic XVX stage width
            if (crossStart + 1 < taps) {
                hCross[crossStart] -= 0.055
            }

            // Normalize energy while computing exact conservative peak headroom
            var sumDirect = 0.0
            var sumCross = 0.0
            for (i in 0 until taps) {
                sumDirect += hDirect[i]
                sumCross += abs(hCross[i])
            }
            val scale = if (abs(sumDirect) > 1e-6) 0.94 / sumDirect else 1.0
            var absSumTotal = 0.0
            for (i in 0 until taps) {
                hDirect[i] *= scale
                hCross[i] *= scale
                absSumTotal += abs(hDirect[i]) + abs(hCross[i])
            }
            val peakBoostDb = (20.0 * log10(absSumTotal.coerceAtLeast(1.0))).toFloat().coerceIn(0.8f, 6.0f)
            return Triple(hDirect, hCross, peakBoostDb)
        }
    }
}
