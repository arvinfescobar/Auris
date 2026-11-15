package com.example.audio.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

class BiquadFilter {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0

    private var x1L = 0.0
    private var x2L = 0.0
    private var y1L = 0.0
    private var y2L = 0.0

    private var x1R = 0.0
    private var x2R = 0.0
    private var y1R = 0.0
    private var y2R = 0.0

    fun configure(type: PeqFilterType, freq: Float, gainDb: Float, q: Float, sampleRate: Int) {
        val f0 = freq.coerceIn(20f, (sampleRate / 2 - 100).toFloat()).toDouble()
        val qVal = q.coerceIn(0.1f, 10f).toDouble()
        val a = 10.0.pow(gainDb.toDouble() / 40.0) // A = 10^(dB/40)
        val w0 = 2.0 * PI * f0 / sampleRate
        val alpha = sin(w0) / (2.0 * qVal)
        val cosW0 = cos(w0)

        var a0 = 1.0

        when (type) {
            PeqFilterType.PEAKING -> {
                b0 = 1.0 + alpha * a
                b1 = -2.0 * cosW0
                b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha / a
            }
            PeqFilterType.LOW_SHELF -> {
                val sqrtA = sqrt(a)
                b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha)
                a0 = (a + 1.0) + (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                a2 = (a + 1.0) + (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha
            }
            PeqFilterType.HIGH_SHELF -> {
                val sqrtA = sqrt(a)
                b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha)
                a0 = (a + 1.0) - (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                a2 = (a + 1.0) - (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha
            }
            PeqFilterType.HIGH_PASS -> {
                b0 = (1.0 + cosW0) / 2.0
                b1 = -(1.0 + cosW0)
                b2 = (1.0 + cosW0) / 2.0
                a0 = 1.0 + alpha
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha
            }
            PeqFilterType.LOW_PASS -> {
                b0 = (1.0 - cosW0) / 2.0
                b1 = 1.0 - cosW0
                b2 = (1.0 - cosW0) / 2.0
                a0 = 1.0 + alpha
                a1 = -2.0 * cosW0
                a2 = 1.0 - alpha
            }
        }

        // Normalize by a0
        b0 /= a0
        b1 /= a0
        b2 /= a0
        a1 /= a0
        a2 /= a0
    }

    fun processLeft(x: Double): Double {
        val y = b0 * x + b1 * x1L + b2 * x2L - a1 * y1L - a2 * y2L
        x2L = x1L
        x1L = x
        y2L = y1L
        y1L = y
        return y
    }

    fun processRight(x: Double): Double {
        val y = b0 * x + b1 * x1R + b2 * x2R - a1 * y1R - a2 * y2R
        x2R = x1R
        x1R = x
        y2R = y1R
        y1R = y
        return y
    }

    fun reset() {
        x1L = 0.0; x2L = 0.0; y1L = 0.0; y2L = 0.0
        x1R = 0.0; x2R = 0.0; y1R = 0.0; y2R = 0.0
    }
}

class DspProcessor {

    private val filters = Array(7) { BiquadFilter() }
    private var currentSampleRate = 48000

    // Crossfeed delay line
    private var cfHistL = 0.0
    private var cfHistR = 0.0

    fun updateFilters(settings: DspSettings, sampleRate: Int = 48000) {
        currentSampleRate = sampleRate
        settings.peqBands.forEachIndexed { index, band ->
            if (index in filters.indices) {
                if (band.isEnabled && abs(band.gainDb) > 0.01f) {
                    filters[index].configure(
                        type = band.filterType,
                        freq = band.freqHz,
                        gainDb = band.gainDb,
                        q = band.qFactor,
                        sampleRate = sampleRate
                    )
                } else {
                    filters[index].configure(
                        type = PeqFilterType.PEAKING,
                        freq = 1000f,
                        gainDb = 0f,
                        q = 1f,
                        sampleRate = sampleRate
                    )
                }
            }
        }
    }

    /**
     * Process 16-bit interleaved stereo PCM samples using 64-bit floating-point filtering.
     */
    fun processPcm16(
        buffer: ShortArray,
        length: Int,
        settings: DspSettings
    ) {
        if (!settings.isMasterDspEnabled) {
            return
        }

        // ReplayGain linear scale
        val rgGain = if (settings.replayGain.isEnabled) {
            10.0.pow(settings.replayGain.preampGainDb.toDouble() / 20.0)
        } else 1.0

        // Channel Balance gains (-6dB to +6dB)
        val trimDb = settings.balance.balanceTrimDb.toDouble()
        val leftTrim = if (trimDb < 0) 1.0 else 10.0.pow(-trimDb / 20.0)
        val rightTrim = if (trimDb > 0) 1.0 else 10.0.pow(trimDb / 20.0)

        // Crossfeed parameters
        val cfEnabled = settings.crossfeed.isEnabled
        val cfGain = 10.0.pow(settings.crossfeed.crossfeedLevelDb.toDouble() / 20.0)

        val pairs = length / 2
        for (i in 0 until pairs) {
            val idxL = i * 2
            val idxR = i * 2 + 1

            // 64-bit high precision conversion [-1.0, 1.0]
            var sL = (buffer[idxL] / 32768.0) * rgGain * leftTrim
            var sR = (buffer[idxR] / 32768.0) * rgGain * rightTrim

            // Apply 7-band Parametric EQ
            for (f in filters) {
                sL = f.processLeft(sL)
                sR = f.processRight(sR)
            }

            // Apply Jan Meier / Bauer Crossfeed
            if (cfEnabled) {
                val newHistL = cfHistL * 0.75 + sL * 0.25
                val newHistR = cfHistR * 0.75 + sR * 0.25
                sL = sL * 0.8 + newHistR * cfGain
                sR = sR * 0.8 + newHistL * cfGain
                cfHistL = newHistL
                cfHistR = newHistR
            }

            // Anti-clipping soft-knee saturation
            if (settings.replayGain.preventClipping) {
                sL = softLimit(sL)
                sR = softLimit(sR)
            }

            buffer[idxL] = (sL * 32767.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
            buffer[idxR] = (sR * 32767.0).coerceIn(-32768.0, 32767.0).toInt().toShort()
        }
    }

    private fun softLimit(x: Double): Double {
        return when {
            x > 1.0 -> 1.0 - 0.2 / (1.0 + (x - 1.0))
            x < -1.0 -> -1.0 + 0.2 / (1.0 + (-x - 1.0))
            else -> x
        }
    }

    fun reset() {
        filters.forEach { it.reset() }
        cfHistL = 0.0
        cfHistR = 0.0
    }
}
