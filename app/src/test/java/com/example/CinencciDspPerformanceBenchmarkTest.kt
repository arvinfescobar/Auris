package com.example

import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.DynamicsConfig
import com.example.audio.dsp.FirConvolutionConfig
import com.example.audio.dsp.HarmonicConfig
import com.example.audio.dsp.ReplayGainConfig
import com.example.audio.dsp.defaultPeqBands
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class CinencciDspPerformanceBenchmarkTest {

    private fun generateStereoTestBlock(frames: Int): FloatArray {
        val buf = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = (sin(2.0 * PI * 997.0 * i / 48000.0) * 0.45).toFloat()
            buf[i * 2] = s
            buf[i * 2 + 1] = s * 0.92f
        }
        return buf
    }

    private fun packFloatsTo24LeRef(floats: FloatArray, count: Int, outBytes: ByteArray) {
        for (i in 0 until count) {
            val x = floats[i]
            val clamped = if (x > 1f) 1f else if (x < -1f) -1f else x
            val v = (clamped * 8388607.0f).toInt().coerceIn(-8388608, 8388607)
            val base = i * 3
            outBytes[base] = (v and 0xFF).toByte()
            outBytes[base + 1] = ((v ushr 8) and 0xFF).toByte()
            outBytes[base + 2] = ((v ushr 16) and 0xFF).toByte()
        }
    }

    @Test
    fun measureDspHotPathLatencyAndThroughput() {
        val frames = 1024
        val iterations = 1500
        val warmupIters = 250
        val sampleRate = 96000
        val totalSamples = frames * 2
        val template = generateStereoTestBlock(frames)
        val work = FloatArray(totalSamples)

        val dsp = DspProcessor()
        val peqBands = defaultPeqBands().mapIndexed { idx, band ->
            band.copy(gainDb = if (idx % 2 == 0) 2.5f else -1.5f, isEnabled = true)
        }

        val bypassSettings = DspSettings(isMasterDspEnabled = false)
        val peq64Settings = DspSettings(
            isMasterDspEnabled = true,
            is64BitProcessingEnabled = true,
            isPeqEnabled = true,
            peqBands = peqBands
        )
        val soundSettings = DspSettings(isMasterDspEnabled = false)
        val multiDspSettings = DspSettings(
            isMasterDspEnabled = true,
            is64BitProcessingEnabled = true,
            isPeqEnabled = true,
            peqBands = peqBands,
            crossfeed = com.example.audio.dsp.CrossfeedConfig(isEnabled = true, crossfeedLevelDb = -5f, cutoffFreqHz = 700),
            harmonic = HarmonicConfig(isEnabled = true, drive = 0.25f, evenHarmonicBias = 0.65f, wetDryMix = 0.45f),
            dynamics = DynamicsConfig(isEnabled = true, thresholdDb = -18f, ratio = 2.2f, limiterEnabled = true),
            replayGain = ReplayGainConfig(isEnabled = true, preampGainDb = -2.0f, preventClipping = true)
        )
        val firSettings = DspSettings(
            isMasterDspEnabled = true,
            isPeqEnabled = false,
            convolution = FirConvolutionConfig(isEnabled = true, profileName = "Harman In-Ear 2019v2 Target", wetDryMix = 1.0f)
        )

        fun runCase(name: String, setup: () -> Unit, block: () -> Unit): Pair<Double, Double> {
            setup()
            repeat(warmupIters) {
                System.arraycopy(template, 0, work, 0, totalSamples)
                block()
            }
            System.gc()
            val runtime = Runtime.getRuntime()
            val memBefore = runtime.totalMemory() - runtime.freeMemory()
            val t0 = System.nanoTime()
            repeat(iterations) {
                System.arraycopy(template, 0, work, 0, totalSamples)
                block()
            }
            val elapsedNs = System.nanoTime() - t0
            val memAfter = runtime.totalMemory() - runtime.freeMemory()
            val avgUs = (elapsedNs / 1000.0) / iterations
            val deadlineUs = (frames * 1_000_000.0) / sampleRate
            val cpuPct = (avgUs / deadlineUs) * 100.0
            println("BENCH [$name]: avg=${"%.2f".format(avgUs)} us/block, cpu=${"%.2f".format(cpuPct)}% @ ${sampleRate}Hz, deltaMem=${(memAfter - memBefore) / 1024} KB")
            return avgUs to cpuPct
        }

        val bypassRes = runCase("BYPASS", {
            dsp.setCinencciSoundEnabled(false)
            dsp.updateFiltersWithoutFir(bypassSettings, sampleRate)
        }) {
            dsp.processStereoFloats(work, totalSamples, bypassSettings)
        }

        val peqRes = runCase("PEQ_64BIT", {
            dsp.setCinencciSoundEnabled(false)
            dsp.updateFiltersWithoutFir(peq64Settings, sampleRate)
        }) {
            dsp.processStereoFloats(work, totalSamples, peq64Settings)
        }

        val soundRes = runCase("SOUND_64BIT", {
            dsp.setCinencciSoundEnabled(true)
            dsp.updateFiltersWithoutFir(soundSettings, sampleRate)
        }) {
            dsp.processStereoFloats(work, totalSamples, soundSettings)
        }

        val multiRes = runCase("MULTI_DSP_HARM_DYN_CLIP", {
            dsp.setCinencciSoundEnabled(false)
            dsp.updateFiltersWithoutFir(multiDspSettings, sampleRate)
        }) {
            dsp.processStereoFloats(work, totalSamples, multiDspSettings)
        }

        val firRes = runCase("FIR_PARTITIONED", {
            dsp.setCinencciSoundEnabled(false)
            dsp.updateFilters(firSettings, sampleRate)
        }) {
            dsp.processStereoFloats(work, totalSamples, firSettings)
        }

        val byteOut = ByteArray(totalSamples * 3)
        val packRes = runCase("PACK_F32_TO_24LE", {}) {
            packFloatsTo24LeRef(work, totalSamples, byteOut)
        }

        assertTrue(bypassRes.first > 0.0)
        assertTrue(peqRes.first > 0.0)
        assertTrue(soundRes.first > 0.0)
        assertTrue(multiRes.first > 0.0)
        assertTrue(firRes.first > 0.0)
        assertTrue(packRes.first > 0.0)
    }
}
