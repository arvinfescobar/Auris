package com.example

import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.test.core.app.ApplicationProvider
import com.example.audio.analysis.WaveformEnvelopeExtractor
import com.example.audio.dsp.AdaptiveNoiseShaper
import com.example.audio.dsp.evaluateNoiseShapingDecision
import com.example.audio.engine.AdaptiveNoiseShapingMode
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.OutputEngineType
import com.example.data.model.Track
import com.example.ui.components.FrostedWaveformSeekBar
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CinencciTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveNoiseShapingAndWaveformTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        WaveformEnvelopeExtractor.clearCache()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        WaveformEnvelopeExtractor.clearCache()
    }

    @Test
    fun `adaptive noise shaping never shapes untouched native PCM or native DSD and bounds ultrasonic taps`() {
        // 1. Native DSD / DoP passthrough -> NEVER shaped even under Psychoacoustic
        val dsdPassthrough = evaluateNoiseShapingDecision(
            mode = AdaptiveNoiseShapingMode.PSYCHOACOUSTIC,
            isDsdPassthrough = true,
            isDsdToPcmConversion = false,
            isExactNativePcmBypass = false,
            isBitDepthReduction = false,
            isDspQuantizationRequired = false,
            sampleRateHz = 176400
        )
        assertFalse(dsdPassthrough.isShapingApplied)
        assertFalse(dsdPassthrough.isDitherApplied)
        assertTrue(dsdPassthrough.statusLabel.contains("Native DSD", ignoreCase = true))

        // 2. Native PCM at exact bit depth with no DSP/SRC -> NEVER shaped or re-dithered
        val nativePcm = evaluateNoiseShapingDecision(
            mode = AdaptiveNoiseShapingMode.MODERATE,
            isDsdPassthrough = false,
            isDsdToPcmConversion = false,
            isExactNativePcmBypass = true,
            isBitDepthReduction = false,
            isDspQuantizationRequired = false,
            sampleRateHz = 96000
        )
        assertFalse(nativePcm.isShapingApplied)
        assertFalse(nativePcm.isDitherApplied)
        assertTrue(nativePcm.statusLabel.contains("Native PCM", ignoreCase = true))

        // 3. Bit-depth reduction -> TPDF + Moderate 2nd-order
        val bitDepthReduction = evaluateNoiseShapingDecision(
            mode = AdaptiveNoiseShapingMode.MODERATE,
            isDsdPassthrough = false,
            isDsdToPcmConversion = false,
            isExactNativePcmBypass = false,
            isBitDepthReduction = true,
            isDspQuantizationRequired = false,
            sampleRateHz = 48000
        )
        assertTrue(bitDepthReduction.isShapingApplied)
        assertTrue(bitDepthReduction.isDitherApplied)
        assertFalse(bitDepthReduction.isUltrasonicBounded)

        // 4. Psychoacoustic >= 88.2 kHz activates ultrasonic protection coefficients
        val psycho96k = evaluateNoiseShapingDecision(
            mode = AdaptiveNoiseShapingMode.PSYCHOACOUSTIC,
            isDsdPassthrough = false,
            isDsdToPcmConversion = true,
            isExactNativePcmBypass = false,
            isBitDepthReduction = false,
            isDspQuantizationRequired = false,
            sampleRateHz = 96000
        )
        assertTrue(psycho96k.isShapingApplied)
        assertTrue(psycho96k.isUltrasonicBounded)

        val taps48k = AdaptiveNoiseShaper.coefficientsFor(AdaptiveNoiseShapingMode.PSYCHOACOUSTIC, 48000)
        val taps96k = AdaptiveNoiseShaper.coefficientsFor(AdaptiveNoiseShapingMode.PSYCHOACOUSTIC, 96000)
        val taps192k = AdaptiveNoiseShaper.coefficientsFor(AdaptiveNoiseShapingMode.PSYCHOACOUSTIC, 192000)
        // Ultrasonic rates reduce high-frequency boost slope and third-order tap
        assertTrue(kotlin.math.abs(taps96k[0]) < kotlin.math.abs(taps48k[0]))
        assertTrue(kotlin.math.abs(taps192k[0]) < kotlin.math.abs(taps96k[0]))
        assertEquals(0.0, taps96k[2], 1e-9)

        // Quantize 16-bit & 24-bit buffers cleanly and verify reset determinism
        val shaperA = AdaptiveNoiseShaper(2)
        val shaperB = AdaptiveNoiseShaper(2)
        val input = FloatArray(128) { i -> (0.5 * sin(2.0 * PI * 1000.0 * (i / 2) / 48000.0)).toFloat() }
        val outShorts = ShortArray(128)
        val rng1 = Random(42)
        shaperA.quantizeToPcm16Shorts(
            floatSamples = input,
            frameCount = input.size / 2,
            channels = 2,
            sampleRateHz = 48000,
            mode = AdaptiveNoiseShapingMode.MODERATE,
            applyQuantizationDither = true,
            ditherNextUnit = { rng1.nextDouble() - 0.5 },
            outShorts = outShorts
        )
        assertTrue(outShorts.any { it != 0.toShort() })

        val outBytes24A = ByteArray(128 * 3)
        val outBytes24B = ByteArray(128 * 3)
        shaperA.reset()
        val rngA = Random(99)
        val rngB = Random(99)
        shaperA.quantizeToPcm24PackedLe(
            floatSamples = input,
            frameCount = input.size / 2,
            channels = 2,
            sampleRateHz = 96000,
            mode = AdaptiveNoiseShapingMode.PSYCHOACOUSTIC,
            applyQuantizationDither = true,
            ditherNextUnit = { rngA.nextDouble() - 0.5 },
            outBytes = outBytes24A
        )
        shaperB.quantizeToPcm24PackedLe(
            floatSamples = input,
            frameCount = input.size / 2,
            channels = 2,
            sampleRateHz = 96000,
            mode = AdaptiveNoiseShapingMode.PSYCHOACOUSTIC,
            applyQuantizationDither = true,
            ditherNextUnit = { rngB.nextDouble() - 0.5 },
            outBytes = outBytes24B
        )
        assertArrayEquals(outBytes24A, outBytes24B)
    }

    @Test
    fun `adaptive noise shaping preference persists across restarts and resets to Moderate`() {
        val store = EnginePreferencesStore(context)
        assertEquals(AdaptiveNoiseShapingMode.MODERATE, store.loadSettings().adaptiveNoiseShapingMode)

        store.saveSettings(AudiophileSettings(adaptiveNoiseShapingMode = AdaptiveNoiseShapingMode.PSYCHOACOUSTIC))
        assertEquals(
            AdaptiveNoiseShapingMode.PSYCHOACOUSTIC,
            EnginePreferencesStore(context).loadSettings().adaptiveNoiseShapingMode
        )

        store.saveSettings(AudiophileSettings(adaptiveNoiseShapingMode = AdaptiveNoiseShapingMode.OFF))
        assertEquals(
            AdaptiveNoiseShapingMode.OFF,
            EnginePreferencesStore(context).loadSettings().adaptiveNoiseShapingMode
        )

        val reset = store.resetAllToDefaults()
        assertEquals(AdaptiveNoiseShapingMode.MODERATE, reset.adaptiveNoiseShapingMode)
    }

    @Test
    fun `settings screen shows adaptive noise shaping modes and warning card and updates selection`() {
        var currentSettings by mutableStateOf(AudiophileSettings())
        composeTestRule.setContent {
            CinencciTheme {
                SettingsScreen(
                    settings = currentSettings,
                    onOutputEngineChange = { currentSettings = currentSettings.copy(outputEngine = it) },
                    onToggleBitPerfect = {},
                    onToggleMmapExclusive = {},
                    onToggleBypassDsp = {},
                    onToggleGapless = {},
                    onLatencyProfileChange = {},
                    onToggleBypassVolume = {},
                    onAdaptiveNoiseShapingModeChange = {
                        currentSettings = currentSettings.copy(adaptiveNoiseShapingMode = it)
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("noise_shaping_option_psychoacoustic").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("noise_shaping_warning_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("noise_shaping_option_psychoacoustic").performClick()
        composeTestRule.waitForIdle()
        assertEquals(AdaptiveNoiseShapingMode.PSYCHOACOUSTIC, currentSettings.adaptiveNoiseShapingMode)

        composeTestRule.onNodeWithTag("noise_shaping_option_off").performClick()
        composeTestRule.waitForIdle()
        assertEquals(AdaptiveNoiseShapingMode.OFF, currentSettings.adaptiveNoiseShapingMode)
    }

    @Test
    fun `waveform envelope extractor accurately extracts shaped wav and dsf bars and caches demo tracks`() = runBlocking {
        val tmpDir = File(context.cacheDir, "waveform_test").apply {
            deleteRecursively()
            mkdirs()
        }
        try {
            // 1. WAV file: first third quiet (0.15), middle third loud (0.9), final third silent (0.0)
            val totalFrames = 48000
            val samples = ShortArray(totalFrames)
            for (i in 0 until totalFrames) {
                val amp = when {
                    i < totalFrames / 3 -> 0.15
                    i < (totalFrames * 2) / 3 -> 0.90
                    else -> 0.0
                }
                samples[i] = (amp * 32000.0 * sin(2.0 * PI * 440.0 * i / 48000.0)).toInt().toShort()
            }
            val wavFile = File(tmpDir, "dynamic_shape.wav").apply {
                writeBytes(buildMono16BitWav(48000, samples))
            }
            val wavBars = WaveformEnvelopeExtractor.extractFromLocalFile(wavFile, 96)
            assertNotNull(wavBars)
            assertEquals(96, wavBars!!.size)
            assertTrue(wavBars.all { it in 0.08f..1.0f })
            val introAvg = wavBars.slice(4..24).average()
            val midAvg = wavBars.slice(36..56).average()
            val outroAvg = wavBars.slice(72..92).average()
            assertTrue("Loud middle ($midAvg) must exceed quiet intro ($introAvg)", midAvg > introAvg + 0.15)
            assertTrue("Silent outro ($outroAvg) must stay near floor 0.08", outroAvg <= 0.10)

            // 2. Synthetic DSF file (`DSD ` -> `fmt ` -> `data`): first half 0xFF/0x00 alternating burst (modulated), second half 0x55 idle
            val dsfFile = File(tmpDir, "test_dsd.dsf").apply {
                writeBytes(buildSyntheticStereoDsf(audioBytesPerSection = 4096))
            }
            val dsfBars = WaveformEnvelopeExtractor.extractFromLocalFile(dsfFile, 96)
            assertNotNull(dsfBars)
            assertEquals(96, dsfBars!!.size)
            assertTrue(dsfBars.all { it in 0.08f..1.0f })

            // 3. Async extractEnvelope caches result for demo:// tracks
            val demoTrack = Track(
                id = 55L,
                uri = "demo://wave55",
                filePath = "demo://wave55",
                title = "Reference Tone",
                artist = "Cinencci",
                album = "Suite",
                durationMs = 180_000L,
                sampleRate = 96000,
                bitDepth = 24,
                bitrateKbps = 4608,
                format = "FLAC",
                fileSizeBytes = 10_000L,
                signatureHash = "wave55"
            )
            val env1 = WaveformEnvelopeExtractor.extractEnvelope(context, demoTrack, 96)
            assertEquals(96, env1.size)
            assertNotNull(WaveformEnvelopeExtractor.getCachedOrNull(demoTrack, 96))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun `frosted waveform seekbar exposes playback scrubber semantics ab pins and seek callbacks`() {
        val bars = FloatArray(96) { idx -> 0.15f + 0.7f * ((idx % 12) / 11f) }
        var lastTapMs: Long? = null
        var lastDragEndMs: Long? = null
        var lastJumpMs: Long? = null

        composeTestRule.setContent {
            CinencciTheme {
                Column {
                    FrostedWaveformSeekBar(
                        waveformBars = bars,
                        animatedProgress = 0.35f,
                        safeDuration = 200_000L,
                        positionMs = 70_000L,
                        isDraggingSeekSlider = false,
                        isLoopActive = true,
                        loopStartMs = 40_000L,
                        loopEndMs = 140_000L,
                        isCompact = false,
                        scrubPrecisionLabel = "1:1 SCRUB",
                        onDragStart = { _, _, _ -> },
                        onDragMove = { _, _, _ -> },
                        onDragEnd = { lastDragEndMs = it },
                        onTapSeek = { lastTapMs = it },
                        onJumpToLoopPoint = { lastJumpMs = it }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("playback_scrubber")
            .assertIsDisplayed()
            .assert(
                SemanticsMatcher.expectValue(
                    SemanticsProperties.ProgressBarRangeInfo,
                    ProgressBarRangeInfo(0.35f, 0f..1f)
                )
            )
        composeTestRule.onNodeWithTag("seek_marker_pin_a").assertIsDisplayed().performClick()
        assertEquals(40_000L, lastJumpMs)

        composeTestRule.onNodeWithTag("seek_marker_pin_b").assertIsDisplayed().performClick()
        assertEquals(40_000L, lastJumpMs)

        composeTestRule.onNodeWithTag("playback_scrubber").performTouchInput { click() }
        composeTestRule.waitForIdle()
        assertNotNull(lastTapMs)

        composeTestRule.onNodeWithTag("playback_scrubber").performTouchInput { swipeRight() }
        composeTestRule.waitForIdle()
        assertNotNull(lastDragEndMs)
    }

    @Test
    fun `hardware volume rocker binding activates only in bit-perfect generic usb hardware volume mode`() {
        val engine = AudioEngine(context)
        try {
            // Default AAudio mode -> hardware volume rocker binding is OFF
            assertFalse(engine.isBitPerfectHardwareVolumeRockerActive())

            // Enable Generic USB driver + hardware volume + simulate active USB generic stream
            engine.updateSettings(
                AudiophileSettings(
                    outputEngine = OutputEngineType.USB_GENERIC_LIBUSB,
                    isGenericUsbHardwareVolumeEnabled = true
                )
            )
            // Without an attached USB DAC in JVM Robolectric, remains inactive safely
            assertFalse(engine.isBitPerfectHardwareVolumeRockerActive())

            // Adjusting bit-perfect volume steps clamps cleanly 0..100
            engine.setBitPerfectVolumeStep100(50)
            assertEquals(0.50f, engine.analogVolumeFraction.value, 0.005f)
            engine.adjustBitPerfectVolumeStep(1)
            assertEquals(0.54f, engine.analogVolumeFraction.value, 0.005f)
            engine.adjustBitPerfectVolumeStep(-1)
            assertEquals(0.50f, engine.analogVolumeFraction.value, 0.005f)
            engine.setBitPerfectVolumeStep100(140)
            assertEquals(1.00f, engine.analogVolumeFraction.value, 0.005f)
            engine.setBitPerfectVolumeStep100(-10)
            assertEquals(0.00f, engine.analogVolumeFraction.value, 0.005f)
        } finally {
            engine.release()
        }
    }

    private fun buildMono16BitWav(sampleRate: Int, samples: ShortArray): ByteArray {
        val dataSize = samples.size * 2
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        val out = ByteArrayOutputStream(44 + dataSize)
        out.write(header.array())
        val pcmBuf = ByteBuffer.allocate(dataSize).order(ByteOrder.LITTLE_ENDIAN)
        samples.forEach { pcmBuf.putShort(it) }
        out.write(pcmBuf.array())
        return out.toByteArray()
    }

    private fun buildSyntheticStereoDsf(audioBytesPerSection: Int): ByteArray {
        val dataChunkSize = 12L + audioBytesPerSection.toLong()
        val totalFileSize = 28L + 52L + dataChunkSize
        val buf = ByteBuffer.allocate(totalFileSize.toInt()).order(ByteOrder.LITTLE_ENDIAN)
        // DSD chunk (28 bytes)
        buf.put("DSD ".toByteArray(Charsets.US_ASCII))
        buf.putLong(28L)
        buf.putLong(totalFileSize)
        buf.putLong(0L)
        // fmt chunk (52 bytes)
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putLong(52L)
        buf.putInt(1) // version
        buf.putInt(0) // format id
        buf.putInt(2) // channel type stereo
        buf.putInt(2) // channel num
        buf.putInt(2_822_400) // sample rate
        buf.putInt(1) // bits per sample
        buf.putLong((audioBytesPerSection * 8L) / 2L) // sample count
        buf.putInt(4096) // block size per channel
        buf.putInt(0) // reserved
        // data chunk
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putLong(dataChunkSize)
        for (i in 0 until audioBytesPerSection) {
            if (i < audioBytesPerSection / 2) {
                buf.put(if ((i / 32) % 2 == 0) 0xFF.toByte() else 0x00.toByte())
            } else {
                buf.put(0x55.toByte()) // PDM idle silence
            }
        }
        return buf.array()
    }
}
