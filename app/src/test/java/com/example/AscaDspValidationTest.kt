package com.example

import com.example.audio.dsp.CinencciSoundProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.FirConvolutionConfig
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqFilterType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

class AscaDspValidationTest {

    private fun processBlockwise(
        processor: CinencciSoundProcessor,
        left: DoubleArray,
        right: DoubleArray,
        blockSize: Int = 512
    ) {
        val tmpL = DoubleArray(blockSize)
        val tmpR = DoubleArray(blockSize)
        var offset = 0
        while (offset < left.size) {
            val len = minOf(blockSize, left.size - offset)
            System.arraycopy(left, offset, tmpL, 0, len)
            System.arraycopy(right, offset, tmpR, 0, len)
            processor.processStereoInPlace(tmpL, tmpR, len)
            System.arraycopy(tmpL, 0, left, offset, len)
            System.arraycopy(tmpR, 0, right, offset, len)
            offset += len
        }
    }

    @Test
    fun `coherent 1kHz 64-bit thd plus n meets target across 44k through 192k and passes nyquist sweep cleanly`() {
        val standardRates = listOf(44100, 48000, 88200, 96000, 176400, 192000)
        for (sr in standardRates) {
            val m = CinencciSoundProcessor.measureThdPlusN(sampleRateHz = sr)
            assertTrue(
                "Expected THD+N <= 0.00010% (-120 dB) at $sr Hz, got ${m.thdPlusNPercent}% (${m.thdPlusNDb} dB)",
                m.thdPlusNPercent <= 0.00010
            )
            assertTrue("Expected THD+N dB <= -120 dB at $sr Hz, got ${m.thdPlusNDb}", m.thdPlusNDb <= -120.0)
            assertTrue("Must beat 0.00025% AFE baseline at $sr Hz", m.exceedsReferenceBaseline)
            assertTrue("Must meet -120 dB engineering target at $sr Hz", m.meetsTarget120Db)
        }

        // Nyquist safety sweep across low through ultra-high sample rates
        val nyquistRates = listOf(8000, 16000, 22050, 24000, 44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000)
        for (sr in nyquistRates) {
            val proc = CinencciSoundProcessor().apply {
                setSynchronousAnalysisForTest(true)
                configureSampleRate(sr)
                setEnabled(true)
                resetState()
            }
            try {
                val frames = minOf(sr, 32768)
                val l = DoubleArray(frames) { i ->
                    0.22 * sin(2.0 * PI * 180.0 * i / sr) +
                        0.16 * sin(2.0 * PI * 900.0 * i / sr) +
                        0.12 * sin(2.0 * PI * (minOf(3100.0, sr * 0.35)) * i / sr) +
                        0.12 * sin(2.0 * PI * (minOf(6500.0, sr * 0.41)) * i / sr)
                }
                val r = l.copyOf()
                processBlockwise(proc, l, r, blockSize = 512)
                assertTrue("Expected all finite samples at $sr Hz", l.all { it.isFinite() } && r.all { it.isFinite() })
                assertTrue("Expected bounded output amplitude <= 1.0 at $sr Hz", l.all { abs(it) <= 1.0 } && r.all { abs(it) <= 1.0 })
                if (sr < 24000) {
                    val tel = proc.getLastTelemetry()
                    assertEquals("Sibilance stage must stay bypassed below 24 kHz at $sr Hz", 0.0, tel.sibilanceGainDb, 1e-6)
                }
            } finally {
                proc.release()
            }
        }
    }

    @Test
    fun `simultaneous masking reduces bass congestion strictly subtractively while balanced neutral stays near unity`() {
        val sr = 48000
        val frames = sr * 2 // 2.0 seconds

        // 1. Bass-heavy mix: dominant 75/115/165 Hz energy + quiet mid/upper harmonics across multiple ERB bands
        val bassProc = CinencciSoundProcessor().apply {
            setSynchronousAnalysisForTest(true)
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        try {
            val l = DoubleArray(frames) { i ->
                0.28 * sin(2.0 * PI * 75.0 * i / sr) +
                    0.26 * sin(2.0 * PI * 115.0 * i / sr) +
                    0.22 * sin(2.0 * PI * 165.0 * i / sr) +
                    0.025 * sin(2.0 * PI * 420.0 * i / sr) +
                    0.020 * sin(2.0 * PI * 980.0 * i / sr) +
                    0.015 * sin(2.0 * PI * 2100.0 * i / sr) +
                    0.010 * sin(2.0 * PI * 4800.0 * i / sr)
            }
            val r = l.copyOf()
            processBlockwise(bassProc, l, r)
            val tel = bassProc.getLastTelemetry()
            assertTrue("Expected negative bass masking cut, got ${tel.bassGainDb} dB", tel.bassGainDb in -2.0..-0.05)
            assertTrue("Bass management must never artificially boost bass", tel.bassGainDb <= 0.0)
        } finally {
            bassProc.release()
        }

        // 2. Balanced neutral mix: realistic broadband musical continuum across ERB bands (no artificial peaks)
        val neutralProc = CinencciSoundProcessor().apply {
            setSynchronousAnalysisForTest(true)
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        try {
            // Simple 1-pole filtered pink-ish broadband noise + balanced fundamental chords so every FFT bin & ERB band reflects continuous music
            val rng = java.util.Random(42L)
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
            val l = DoubleArray(frames) { i ->
                val white = rng.nextDouble() * 2.0 - 1.0
                b0 = 0.997 * b0 + white * 0.029
                b1 = 0.985 * b1 + white * 0.032
                b2 = 0.950 * b2 + white * 0.048
                val pink = (b0 + b1 + b2 + white * 0.03) * 0.32
                val chords = 0.03 * sin(2.0 * PI * 220.0 * i / sr) +
                    0.025 * sin(2.0 * PI * 440.0 * i / sr) +
                    0.02 * sin(2.0 * PI * 880.0 * i / sr)
                pink + chords
            }
            val r = l.copyOf()
            processBlockwise(neutralProc, l, r)
            val tel = neutralProc.getLastTelemetry()
            assertTrue("Balanced neutral should hold bass near unity (${tel.bassGainDb} dB)", abs(tel.bassGainDb) < 0.25)
            assertTrue("Balanced neutral should hold harshness near unity (${tel.harshnessGainDb} dB)", abs(tel.harshnessGainDb) < 0.25)
            assertTrue("Balanced neutral should hold sibilance near unity (${tel.sibilanceGainDb} dB)", abs(tel.sibilanceGainDb) < 0.25)
        } finally {
            neutralProc.release()
        }
    }

    @Test
    fun `temporal masking detects transients and preserves percussive attack envelope`() {
        val sr = 48000
        val frames = sr // 1.0 second
        val proc = CinencciSoundProcessor().apply {
            setSynchronousAnalysisForTest(true)
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        try {
            val l = DoubleArray(frames)
            val attackIndices = mutableListOf<Int>()
            for (i in 0 until frames) {
                // Continuous warm harmonic bed + sharp percussive impulses every 6000 samples (125 ms)
                val bed = 0.08 * sin(2.0 * PI * 140.0 * i / sr) +
                    0.06 * sin(2.0 * PI * 520.0 * i / sr) +
                    0.04 * sin(2.0 * PI * 1800.0 * i / sr) +
                    0.03 * sin(2.0 * PI * 4200.0 * i / sr)
                val posInPeriod = i % 6000
                val impulse = if (posInPeriod < 180) {
                    val decay = kotlin.math.exp(-posInPeriod / 35.0)
                    if (posInPeriod == 2) attackIndices.add(i)
                    0.55 * decay * (sin(2.0 * PI * 2800.0 * posInPeriod / sr) +
                        0.6 * sin(2.0 * PI * 6200.0 * posInPeriod / sr))
                } else 0.0
                l[i] = bed + impulse
            }
            val dryPeak = attackIndices.maxOf { idx -> abs(l[idx]) }
            val r = l.copyOf()
            processBlockwise(proc, l, r, blockSize = 256)
            val wetPeak = attackIndices.maxOf { idx -> abs(l[idx]) }

            val tel = proc.getLastTelemetry()
            assertTrue("Expected transient flux score > 0, got ${tel.transientFluxScore}", tel.transientFluxScore > 0.0)
            assertTrue("Expected temporal post-masking envelope > 0, got ${tel.postMaskingEnvelope}", tel.postMaskingEnvelope > 0.0)
            // Attack transient height must remain faithful without compressor pumping
            assertTrue(
                "Expected preserved percussive attack amplitude (wet=$wetPeak vs dry=$dryPeak)",
                wetPeak >= dryPeak * 0.78
            )
        } finally {
            proc.release()
        }
    }

    @Test
    fun `sibilance detector suppresses narrow 6_8khz vocal sibilance while sparing broadband noise`() {
        val sr = 48000
        val frames = sr * 2

        // 1. Narrow vocal sibilance spike at 6800 Hz over a natural midrange bed
        val sibProc = CinencciSoundProcessor().apply {
            setSynchronousAnalysisForTest(true)
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        val narrowSibGain: Double
        try {
            val l = DoubleArray(frames) { i ->
                0.08 * sin(2.0 * PI * 220.0 * i / sr) +
                    0.09 * sin(2.0 * PI * 520.0 * i / sr) +
                    0.07 * sin(2.0 * PI * 1400.0 * i / sr) +
                    0.05 * sin(2.0 * PI * 3200.0 * i / sr) +
                    0.34 * sin(2.0 * PI * 6800.0 * i / sr) +
                    0.04 * sin(2.0 * PI * 13200.0 * i / sr)
            }
            val r = l.copyOf()
            processBlockwise(sibProc, l, r)
            val tel = sibProc.getLastTelemetry()
            narrowSibGain = tel.sibilanceGainDb
            assertTrue("Expected sibilance attenuation < -0.25 dB, got $narrowSibGain dB", narrowSibGain < -0.25)
            assertTrue("Sibilance cut must remain bounded >= -3.0 dB, got $narrowSibGain dB", narrowSibGain >= -3.0)
        } finally {
            sibProc.release()
        }

        // 2. Deterministic broadband noise burst (flat HF sheen/cymbal-like density) must receive lighter/minimal narrow cut
        val broadbandProc = CinencciSoundProcessor().apply {
            setSynchronousAnalysisForTest(true)
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        try {
            var seed = 0x123456789ABCDEF0L
            val l = DoubleArray(frames) {
                seed = seed * 6364136223846793005L + 1442695040888963407L
                val u = ((seed ushr 11).toDouble() / (1L shl 53).toDouble()) * 2.0 - 1.0
                0.14 * u
            }
            val r = l.copyOf()
            processBlockwise(broadbandProc, l, r)
            val broadbandSibGain = broadbandProc.getLastTelemetry().sibilanceGainDb
            assertTrue(
                "Broadband noise ($broadbandSibGain dB) must trigger substantially less narrow sibilance cut than tonal 6.8kHz ($narrowSibGain dB)",
                broadbandSibGain > narrowSibGain + 0.20
            )
        } finally {
            broadbandProc.release()
        }
    }

    @Test
    fun `harshness estimator targets narrow 3_2khz resonance without over-damping smooth bright acoustic tilt`() {
        val sr = 48000
        val frames = sr * 2

        // 1. Narrow 3200 Hz ear-canal harshness resonance spike
        val harshProc = CinencciSoundProcessor().apply {
            setSynchronousAnalysisForTest(true)
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        val narrowHarshGain: Double
        try {
            val l = DoubleArray(frames) { i ->
                0.08 * sin(2.0 * PI * 180.0 * i / sr) +
                    0.07 * sin(2.0 * PI * 620.0 * i / sr) +
                    0.06 * sin(2.0 * PI * 1250.0 * i / sr) +
                    0.38 * sin(2.0 * PI * 3200.0 * i / sr) +
                    0.05 * sin(2.0 * PI * 7200.0 * i / sr) +
                    0.04 * sin(2.0 * PI * 11500.0 * i / sr)
            }
            val r = l.copyOf()
            processBlockwise(harshProc, l, r)
            val tel = harshProc.getLastTelemetry()
            narrowHarshGain = tel.harshnessGainDb
            assertTrue("Expected narrow harshness cut < -0.25 dB, got $narrowHarshGain dB", narrowHarshGain < -0.25)
            assertTrue("Harshness cut must remain bounded >= -3.0 dB, got $narrowHarshGain dB", narrowHarshGain >= -3.0)
        } finally {
            harshProc.release()
        }

        // 2. Smooth bright acoustic harmonic density across 2..14 kHz with no isolated resonance spike
        val brightProc = CinencciSoundProcessor().apply {
            setSynchronousAnalysisForTest(true)
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        try {
            val brightFreqs = doubleArrayOf(
                140.0, 320.0, 680.0, 1200.0, 2150.0, 2750.0, 3400.0, 4200.0, 5100.0, 6400.0, 8200.0, 10800.0, 13800.0
            )
            val l = DoubleArray(frames) { i ->
                var acc = 0.0
                for (b in brightFreqs.indices) {
                    val w = if (brightFreqs[b] >= 2000.0) 0.065 else 0.042
                    acc += w * sin(2.0 * PI * brightFreqs[b] * i / sr)
                }
                acc
            }
            val r = l.copyOf()
            processBlockwise(brightProc, l, r)
            val smoothBrightGain = brightProc.getLastTelemetry().harshnessGainDb
            assertTrue(
                "Smooth bright acoustic ($smoothBrightGain dB) must stay milder than narrow 3.2kHz harshness ($narrowHarshGain dB)",
                smoothBrightGain > narrowHarshGain + 0.20
            )
        } finally {
            brightProc.release()
        }
    }

    @Test
    fun `stereo correlation, boost cap, crossfade, nan guard, coexistence scaling, and async worker drain work reliably`() {
        val sr = 48000
        val proc = CinencciSoundProcessor().apply {
            setSynchronousAnalysisForTest(true)
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        try {
            // Stereo correlation & aggregate positive boost cap on dull hollowed program material
            val dullFreqs = doubleArrayOf(90.0, 190.0, 360.0, 520.0, 680.0, 1500.0, 2400.0, 3600.0)
            val frames = sr
            val l = DoubleArray(frames) { i ->
                var s = 0.0
                for ((idx, f) in dullFreqs.withIndex()) {
                    val a = if (idx <= 4) 0.14 else 0.03
                    s += a * sin(2.0 * PI * f * i / sr)
                }
                s
            }
            val r = l.copyOf()
            processBlockwise(proc, l, r)

            var maxLrDiff = 0.0
            var lSq = 0.0
            var rSq = 0.0
            var dot = 0.0
            for (i in 0 until frames) {
                maxLrDiff = max(maxLrDiff, abs(l[i] - r[i]))
                lSq += l[i] * l[i]
                rSq += r[i] * r[i]
                dot += l[i] * r[i]
            }
            val corr = dot / sqrt((lSq * rSq).coerceAtLeast(1e-30))
            assertTrue("Expected zero L/R divergence on dual-mono signal, maxDiff=$maxLrDiff", maxLrDiff < 1e-12)
            assertTrue("Expected L/R correlation >= 0.999, got $corr", corr >= 0.999)
            assertTrue("Predicted positive boost must be <= 1.5 dB", proc.getPredictedBoostDb() <= 1.5001f)
            val tel = proc.getLastTelemetry()
            val posSum = max(0.0, tel.midrangeGainDb) + max(0.0, tel.refinementGainDb)
            assertTrue("Aggregate positive band boost must be <= 1.5 dB, got $posSum", posSum <= 1.5001)

            // Smooth ~18 ms toggle crossfade & return to exact bypass
            proc.setEnabled(false)
            val fadeL = DoubleArray(4096) { 0.4 * sin(2.0 * PI * 440.0 * it / sr) }
            val fadeR = fadeL.copyOf()
            val dryFadeL = fadeL.copyOf()
            proc.processStereoInPlace(fadeL, fadeR, fadeL.size)
            var maxStep = 0.0
            for (i in 1 until fadeL.size) {
                maxStep = max(maxStep, abs(fadeL[i] - fadeL[i - 1]))
            }
            assertTrue("Toggle off crossfade must remain click-free (maxStep=$maxStep)", maxStep < 0.08)
            assertFalse("Processor should finish ramping off within 4096 frames at 48kHz", proc.isActiveOrRamping())
            for (i in 2048 until fadeL.size) {
                assertEquals("Post-fade samples must be exact bypass", dryFadeL[i], fadeL[i], 1e-12)
            }

            // NaN / Inf / denormal poison protection
            proc.setEnabled(true)
            val dirtyL = DoubleArray(512) { idx ->
                when (idx) {
                    10 -> Double.NaN
                    20 -> Double.POSITIVE_INFINITY
                    30 -> Double.NEGATIVE_INFINITY
                    40 -> 1e-315
                    else -> 0.1 * sin(2.0 * PI * 1000.0 * idx / sr)
                }
            }
            val dirtyR = dirtyL.copyOf()
            proc.processStereoInPlace(dirtyL, dirtyR, dirtyL.size)
            assertTrue("NaN/Inf/denormal input must yield finite bounded output", dirtyL.all { it.isFinite() && abs(it) <= 2.0 })
            assertTrue(dirtyR.all { it.isFinite() && abs(it) <= 2.0 })
        } finally {
            proc.release()
        }

        // PEQ / FIR coexistence scaling attenuates ASCA when external EQ already cuts sibilance
        fun runSibilantWithContext(settings: DspSettings): Double {
            val p = CinencciSoundProcessor().apply {
                setSynchronousAnalysisForTest(true)
                configureSampleRate(sr)
                setEnabled(true)
                updateProcessingContext(settings)
                resetState()
            }
            return try {
                val n = sr * 2
                val l = DoubleArray(n) { i ->
                    0.08 * sin(2.0 * PI * 220.0 * i / sr) +
                        0.08 * sin(2.0 * PI * 600.0 * i / sr) +
                        0.06 * sin(2.0 * PI * 1800.0 * i / sr) +
                        0.34 * sin(2.0 * PI * 6800.0 * i / sr) +
                        0.04 * sin(2.0 * PI * 13000.0 * i / sr)
                }
                val r = l.copyOf()
                processBlockwise(p, l, r)
                p.getLastTelemetry().sibilanceGainDb
            } finally {
                p.release()
            }
        }

        val standaloneSib = runSibilantWithContext(DspSettings(isMasterDspEnabled = false))
        val coexistenceSib = runSibilantWithContext(
            DspSettings(
                isMasterDspEnabled = true,
                isPeqEnabled = true,
                peqBands = listOf(PeqBand(0, 6800f, -6.0f, 2.5f, PeqFilterType.PEAKING, true)),
                convolution = FirConvolutionConfig(isEnabled = true)
            )
        )
        assertTrue(
            "External -6 dB PEQ + FIR should scale back ASCA sibilance cut ($coexistenceSib dB vs $standaloneSib dB)",
            abs(coexistenceSib) < abs(standaloneSib) - 0.15
        )

        // Asynchronous worker thread drains lock-free ring and updates telemetry cleanly
        val asyncProc = CinencciSoundProcessor().apply {
            configureSampleRate(sr)
            setEnabled(true)
            resetState()
        }
        try {
            val l = DoubleArray(8192) { i ->
                0.2 * sin(2.0 * PI * 120.0 * i / sr) +
                    0.15 * sin(2.0 * PI * 600.0 * i / sr) +
                    0.15 * sin(2.0 * PI * 2200.0 * i / sr) +
                    0.2 * sin(2.0 * PI * 6800.0 * i / sr)
            }
            val r = l.copyOf()
            processBlockwise(asyncProc, l, r, blockSize = 512)
            assertTrue("Async ASCA worker must drain ring within timeout", asyncProc.awaitWorkerDrainForTest(500L))
            val deadline = System.currentTimeMillis() + 300L
            while (asyncProc.getLastTelemetry().framesAnalyzed == 0L && System.currentTimeMillis() < deadline) {
                Thread.sleep(5)
            }
            assertTrue("Async ASCA worker must analyze frames > 0", asyncProc.getLastTelemetry().framesAnalyzed > 0L)
        } finally {
            asyncProc.release()
        }
    }

    @Test
    fun `measure real asca dsp cpu time callback overhead and heap behavior across 6 mixes`() {
        val sr = 48000
        val durationSec = 2
        val totalFrames = sr * durationSec
        val blockFrames = 512
        val streamDurationMs = durationSec * 1000.0

        data class MixCase(val name: String, val generator: (Int) -> Double)

        val mixes = listOf(
            MixCase("bass-heavy") { i ->
                0.30 * sin(2.0 * PI * 75.0 * i / sr) +
                    0.26 * sin(2.0 * PI * 120.0 * i / sr) +
                    0.04 * sin(2.0 * PI * 500.0 * i / sr) +
                    0.025 * sin(2.0 * PI * 1800.0 * i / sr) +
                    0.02 * sin(2.0 * PI * 5200.0 * i / sr)
            },
            MixCase("vocal-sibilant") { i ->
                0.08 * sin(2.0 * PI * 240.0 * i / sr) +
                    0.09 * sin(2.0 * PI * 600.0 * i / sr) +
                    0.06 * sin(2.0 * PI * 1800.0 * i / sr) +
                    0.32 * sin(2.0 * PI * 6800.0 * i / sr) +
                    0.04 * sin(2.0 * PI * 12500.0 * i / sr)
            },
            MixCase("harsh-upper-mid") { i ->
                0.08 * sin(2.0 * PI * 180.0 * i / sr) +
                    0.07 * sin(2.0 * PI * 620.0 * i / sr) +
                    0.35 * sin(2.0 * PI * 3200.0 * i / sr) +
                    0.05 * sin(2.0 * PI * 7500.0 * i / sr) +
                    0.04 * sin(2.0 * PI * 12000.0 * i / sr)
            },
            MixCase("orchestral-dynamic") { i ->
                val env = if ((i % 8000) < 300) 1.0 else 0.35
                env * (0.14 * sin(2.0 * PI * 110.0 * i / sr) +
                    0.12 * sin(2.0 * PI * 440.0 * i / sr) +
                    0.09 * sin(2.0 * PI * 1320.0 * i / sr) +
                    0.06 * sin(2.0 * PI * 4100.0 * i / sr))
            },
            MixCase("acoustic-bright") { i ->
                // Dense smooth bright acoustic bed (gentle broadband treble + strings, no single narrow resonance)
                val x = sin(2.0 * PI * 180.0 * i / sr) + sin(2.0 * PI * 700.0 * i / sr)
                val bright = 0.045 * sin(2.0 * PI * 2400.0 * i / sr) +
                    0.045 * sin(2.0 * PI * 3600.0 * i / sr) +
                    0.045 * sin(2.0 * PI * 5200.0 * i / sr) +
                    0.045 * sin(2.0 * PI * 7600.0 * i / sr) +
                    0.045 * sin(2.0 * PI * 10800.0 * i / sr) +
                    0.040 * sin(2.0 * PI * 14200.0 * i / sr)
                0.045 * x + bright
            },
            MixCase("balanced-neutral") { i ->
                // Deterministic pseudo-pink broadband energy + balanced chords
                val h = ((i * 1103515245 + 12345) ushr 16) and 0x7FFF
                val w = (h / 16384.0 - 1.0) * 0.035
                w + 0.06 * sin(2.0 * PI * 180.0 * i / sr) +
                    0.055 * sin(2.0 * PI * 440.0 * i / sr) +
                    0.045 * sin(2.0 * PI * 1200.0 * i / sr)
            }
        )

        val blkL = DoubleArray(blockFrames)
        val blkR = DoubleArray(blockFrames)

        for (mix in mixes) {
            val fullL = DoubleArray(totalFrames) { mix.generator(it) }
            val fullR = fullL.copyOf()

            val proc = CinencciSoundProcessor().apply {
                configureSampleRate(sr)
                setEnabled(true)
                resetState()
            }

            try {
                // Warmup block
                System.arraycopy(fullL, 0, blkL, 0, blockFrames)
                System.arraycopy(fullR, 0, blkR, 0, blockFrames)
                proc.processStereoInPlace(blkL, blkR, blockFrames)

                val runtime = Runtime.getRuntime()
                val heapBefore = runtime.totalMemory() - runtime.freeMemory()
                val callbackStartNs = System.nanoTime()

                var offset = 0
                var blocks = 0
                while (offset < totalFrames) {
                    val len = minOf(blockFrames, totalFrames - offset)
                    System.arraycopy(fullL, offset, blkL, 0, len)
                    System.arraycopy(fullR, offset, blkR, 0, len)
                    proc.processStereoInPlace(blkL, blkR, len)
                    offset += len
                    blocks++
                }

                val callbackWallNs = System.nanoTime() - callbackStartNs
                proc.awaitWorkerDrainForTest(400L)
                val heapAfter = runtime.totalMemory() - runtime.freeMemory()
                val callbackMs = callbackWallNs / 1_000_000.0
                val avgBlockUs = (callbackWallNs / blocks.coerceAtLeast(1)) / 1000.0
                val callbackCpuPct = (callbackMs / streamDurationMs) * 100.0
                val tel = proc.getLastTelemetry()

                println(
                    "ASCA_BENCH mix=${mix.name} callbackMs=${"%.3f".format(callbackMs)} " +
                        "avgBlockUs=${"%.2f".format(avgBlockUs)} callbackCpuPct=${"%.3f".format(callbackCpuPct)}% " +
                        "heapDeltaBytes=${heapAfter - heapBefore} " +
                        "gains(B=${"%.2f".format(tel.bassGainDb)},M=${"%.2f".format(tel.midrangeGainDb)}," +
                        "H=${"%.2f".format(tel.harshnessGainDb)},S=${"%.2f".format(tel.sibilanceGainDb)}," +
                        "R=${"%.2f".format(tel.refinementGainDb)})"
                )

                // Callback budget for 512 frames @ 48 kHz is 10,667 us; keep measured wall time tiny
                assertTrue("Callback time exceeded realtime audio budget on ${mix.name}: ${callbackMs}ms", callbackMs < streamDurationMs * 0.5)
                assertTrue("All processed samples finite on ${mix.name}", blkL.all { it.isFinite() } && blkR.all { it.isFinite() })
            } finally {
                proc.release()
            }
        }
    }
}
