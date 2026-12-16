package com.example

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.audio.dsp.CustomIrCompatibilityState
import com.example.audio.dsp.DspPreferencesStore
import com.example.audio.dsp.DspPresetRepository
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.FirBenchmarkStatus
import com.example.audio.dsp.FirConvolutionConfig
import com.example.audio.dsp.FirEngineDiagnostics
import com.example.audio.dsp.FirImpulseEngine
import com.example.audio.dsp.FirImpulseSummary
import com.example.audio.dsp.LoadedImpulseResponse
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqFilterType
import com.example.audio.engine.AudioEngineDiagnostics
import com.example.audio.engine.AudiophileSettings
import com.example.audio.stems.StemSettings
import com.example.ui.components.dsp.DspToolsInfographicDialog
import com.example.ui.screens.AcousticsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CinencciTheme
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
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AdaptiveFirAndDspFeaturesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .clear()
            .commit()
    }

    @Test
    fun `peq stage toggle bypasses processing and clip headroom prediction while preserving bands`() {
        val processor = DspProcessor(context)
        val boostedBands = listOf(
            PeqBand(0, 1000f, 9.0f, 1.41f, PeqFilterType.PEAKING, isEnabled = true)
        )
        val bypassedSettings = DspSettings(
            isMasterDspEnabled = true,
            isPeqEnabled = false,
            peqBands = boostedBands
        )
        val activeSettings = bypassedSettings.copy(isPeqEnabled = true)

        val (bypassBoostDb, bypassRecPreamp) = DspProcessor.computePresetClipHeadroom(bypassedSettings, 48000)
        assertEquals(0f, bypassBoostDb, 0.05f)
        assertEquals(0f, bypassRecPreamp, 0.05f)

        val (activeBoostDb, activeRecPreamp) = DspProcessor.computePresetClipHeadroom(activeSettings, 48000)
        assertTrue("Expected +9dB PEQ boost in headroom prediction", activeBoostDb > 8.0f)
        assertTrue("Expected negative recommended preamp", activeRecPreamp < -8.0f)

        // Process 1kHz test tone with PEQ bypassed -> RMS must match input closely
        val frames = 1024
        val bufBypass = FloatArray(frames * 2) { i ->
            (0.25 * sin(2.0 * PI * 1000.0 * (i / 2) / 48000.0)).toFloat()
        }
        val inRms = rms(bufBypass)
        processor.updateFilters(bypassedSettings, 48000)
        processor.processStereoFloats(bufBypass, bufBypass.size, bypassedSettings)
        val outBypassRms = rms(bufBypass)
        assertEquals(inRms, outBypassRms, 0.01f)

        // Enable PEQ stage -> +9 dB boost should substantially raise output RMS
        val bufActive = FloatArray(frames * 2) { i ->
            (0.25 * sin(2.0 * PI * 1000.0 * (i / 2) / 48000.0)).toFloat()
        }
        processor.updateFilters(activeSettings, 48000)
        processor.processStereoFloats(bufActive, bufActive.size, activeSettings)
        val outActiveRms = rms(bufActive)
        assertTrue("Expected boosted RMS when PEQ enabled", outActiveRms > inRms * 2.0f)

        // Persist across DspPreferencesStore reload with bands preserved
        val store = DspPreferencesStore(context)
        store.saveSettings(bypassedSettings)
        val reloaded = store.loadSettings()
        assertFalse(reloaded.isPeqEnabled)
        assertEquals(9.0f, reloaded.peqBands.first().gainDb, 0.01f)
    }

    @Test
    fun `partitioned overlap-save fir convolution preserves exact impulses across multi-block seams`() {
        val engine = FirImpulseEngine(context)
        val taps = DoubleArray(16384)
        taps[0] = 0.5
        taps[5000] = 0.25
        val ir = LoadedImpulseResponse(
            profileName = "Delayed Delta 16K",
            isCustomFile = true,
            sampleRateHz = 48000,
            channels = 2,
            leftTaps = taps,
            rightTaps = taps.copyOf()
        )
        val warn = engine.tryActivateCustomImpulse(ir)
        assertFalse("16K test IR should activate cleanly", warn.hasPendingWarning)

        val totalFrames = 8192
        val blockFrames = 192
        val fullOutL = DoubleArray(totalFrames)
        val fullOutR = DoubleArray(totalFrames)

        var cursor = 0
        while (cursor < totalFrames) {
            val len = minOf(blockFrames, totalFrames - cursor)
            val blkL = DoubleArray(len)
            val blkR = DoubleArray(len)
            if (cursor == 0) {
                blkL[0] = 1.0
                blkR[0] = 1.0
            }
            engine.processStereoBlock(blkL, blkR, len, mix = 1.0f, preGainDb = 0f, sampleRateHz = 48000)
            System.arraycopy(blkL, 0, fullOutL, cursor, len)
            System.arraycopy(blkR, 0, fullOutR, cursor, len)
            cursor += len
        }

        assertEquals(0.5, fullOutL[0], 1e-4)
        assertEquals(0.5, fullOutR[0], 1e-4)
        assertEquals(0.25, fullOutL[5000], 1e-3)
        assertEquals(0.25, fullOutR[5000], 1e-3)
        assertEquals(0.0, fullOutL[4999], 1e-4)
        assertEquals(0.0, fullOutL[5001], 1e-4)
    }

    @Test
    fun `strict custom wav ir preservation keeps sample count, rate, leading zeros, and unnormalized peak intact`() {
        val sampleCount = 8192
        val sampleRate = 96000
        val left = FloatArray(sampleCount)
        val right = FloatArray(sampleCount)
        // Leading zero samples must remain untouched; peak 2.5f must NOT be normalized down; tail sample must NOT be trimmed
        left[100] = 2.5f
        right[100] = -1.75f
        left[sampleCount - 1] = -0.4f
        right[sampleCount - 1] = 0.25f

        val wavBytes = buildStereoFloat32Wav(sampleRate, left, right)
        val parsed = FirImpulseEngine.parseWavBytes(wavBytes, "ReferenceRoom96k.wav", sourceUri = "content://test/room96k.wav")
        assertNotNull(parsed)
        val ir = parsed!!
        assertEquals(sampleCount, ir.originalSampleCount)
        assertEquals(sampleCount, ir.tapCount)
        assertEquals(sampleRate, ir.originalSampleRateHz)
        assertEquals(sampleRate, ir.sampleRateHz)
        assertEquals(2, ir.channels)
        assertEquals(0.0, ir.leftTaps[0], 1e-6)
        assertEquals(2.5, ir.leftTaps[100], 1e-5)
        assertEquals(-1.75, ir.rightTaps[100], 1e-5)
        assertEquals(-0.4, ir.leftTaps[sampleCount - 1], 1e-5)

        val engine = FirImpulseEngine(context)
        val warn = engine.tryActivateCustomImpulse(ir)
        assertFalse(warn.hasPendingWarning)
        val diag = engine.getDiagnostics(isFirEnabled = true)
        assertEquals(sampleCount, diag.importedIrOriginalSampleCount)
        assertEquals(sampleRate, diag.importedIrSampleRateHz)
        assertEquals(sampleCount, diag.activeFirTaps)
    }

    @Test
    fun `oversized custom ir triggers warning, preserves previous valid config, and resampled copy never alters source`() {
        val engine = FirImpulseEngine(context)
        val baselineIr = LoadedImpulseResponse(
            profileName = "Baseline 4K",
            isCustomFile = true,
            sampleRateHz = 48000,
            channels = 2,
            leftTaps = DoubleArray(4096) { if (it == 0) 1.0 else 0.0 },
            rightTaps = DoubleArray(4096) { if (it == 0) 1.0 else 0.0 },
            sourceUri = "content://test/baseline.wav"
        )
        assertFalse(engine.tryActivateCustomImpulse(baselineIr).hasPendingWarning)

        // Create an IR whose sample count exceeds real-time device budget without OOMing JVM test heap
        val hugeCount = 1_500_000
        val hugeIr = LoadedImpulseResponse(
            profileName = "Huge Concert Hall 96k.wav",
            isCustomFile = true,
            sampleRateHz = 96000,
            channels = 2,
            leftTaps = DoubleArray(hugeCount),
            rightTaps = DoubleArray(hugeCount),
            originalSampleRateHz = 96000,
            originalSampleCount = hugeCount,
            sourceUri = "content://test/huge.wav"
        )
        val warning = engine.tryActivateCustomImpulse(hugeIr)
        assertTrue(warning.hasPendingWarning)
        assertEquals(hugeCount, warning.originalSampleCount)
        assertEquals(96000, warning.originalSampleRateHz)
        assertTrue(warning.canOfferResampledCopy)
        // Previous working IR must remain completely untouched
        assertEquals("Baseline 4K", engine.getCurrentImpulse().profileName)
        assertEquals(4096, engine.getCurrentImpulse().tapCount)

        // Explicit resampled copy keeps original metadata intact & never mutates source
        val small96k = LoadedImpulseResponse(
            profileName = "Hall96k.wav",
            isCustomFile = true,
            sampleRateHz = 96000,
            channels = 2,
            leftTaps = DoubleArray(2000) { if (it == 0) 1.0 else 0.0 },
            rightTaps = DoubleArray(2000) { if (it == 0) 1.0 else 0.0 },
            originalSampleRateHz = 96000,
            originalSampleCount = 2000,
            sourceUri = "content://test/hall96k.wav"
        )
        val copy = FirImpulseEngine.createResampledProcessingCopy(small96k, 48000)
        assertTrue(copy.isResampledProcessingCopy)
        assertEquals(48000, copy.sampleRateHz)
        assertEquals(1000, copy.tapCount)
        assertEquals(96000, copy.originalSampleRateHz)
        assertEquals(2000, copy.originalSampleCount)
        assertEquals(96000, small96k.sampleRateHz)
        assertEquals(2000, small96k.tapCount)
    }

    @Test
    fun `adaptive fir benchmark verifies tiers and steps down gracefully only for built-in profiles`() {
        val engine = FirImpulseEngine(context)
        engine.configure(FirConvolutionConfig(isEnabled = true, profileName = "Studio Room IR"), 48000)
        val cap = engine.runAdaptiveCapabilityBenchmark(sampleRateHz = 48000, bufferFrames = 512, outputRoute = "Internal Speaker")
        assertTrue("Expected verified tier >= 4096", cap.maxVerifiedBuiltInTaps >= 4096)
        assertTrue(cap.verifiedTiers.isNotEmpty())
        assertEquals(FirBenchmarkStatus.VERIFIED, cap.benchmarkStatus)

        val initialCap = cap.maxVerifiedBuiltInTaps
        if (cap.verifiedTiers.size >= 2) {
            engine.recordUnderrunTelemetry(0)
            val steppedDown = engine.recordUnderrunTelemetry(3)
            assertTrue("Built-in FIR should step down on underruns", steppedDown)
            val diagAfter = engine.getDiagnostics(isFirEnabled = true)
            assertTrue(diagAfter.activeFirTaps < initialCap)
        }

        // Now verify custom IR is NEVER modified on underruns
        val customIr = LoadedImpulseResponse(
            profileName = "Strict Custom 8K",
            isCustomFile = true,
            sampleRateHz = 48000,
            channels = 2,
            leftTaps = DoubleArray(8192) { if (it == 0) 1.0 else 0.0 },
            rightTaps = DoubleArray(8192) { if (it == 0) 1.0 else 0.0 }
        )
        engine.tryActivateCustomImpulse(customIr)
        val steppedCustom = engine.recordUnderrunTelemetry(12)
        assertFalse("Underrun protection must never alter or truncate custom WAV IRs", steppedCustom)
        assertEquals(8192, engine.getCurrentImpulse().tapCount)
    }

    @Test
    fun `dsp infographic dialog scrolls to Band Pass filter and 64-Bit Double Processing module`() {
        composeTestRule.setContent {
            CinencciTheme {
                DspToolsInfographicDialog(onDismiss = {})
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("infographic_list").assertIsDisplayed()
        composeTestRule.onNodeWithText("Band Pass").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("infographic_tab_1").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("64-Bit Double Processing").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun `acoustics peq toggle and fir inspector adaptive telemetry & warning banner work`() {
        var dspState by mutableStateOf(DspSettings(isMasterDspEnabled = true, isPeqEnabled = true))
        var warningState by mutableStateOf(
            CustomIrCompatibilityState(
                hasPendingWarning = true,
                rejectedIrName = "LongHall96k.wav",
                originalSampleCount = 1_500_000,
                originalSampleRateHz = 96000,
                originalChannelCount = 2,
                warningMessage = "Exceeded budget at 96 kHz",
                canOfferResampledCopy = true,
                activeOutputSampleRateHz = 48000
            )
        )
        var retried = false
        var resampledCopyRequested = false
        var benchmarkRerun = false

        val firDiag = FirEngineDiagnostics(
            convolutionEngine = "Partitioned FFT",
            benchmarkStatus = "Verified",
            maxVerifiedBuiltInTaps = 524288,
            activeFirTaps = 524288,
            activeOutputSampleRateHz = 48000,
            partitionConfiguration = "Head 128 + Tiers (512x4, 2048x8)",
            processingLoadPercent = 14.5f,
            memoryUsageMb = 6.4f,
            audioUnderrunCount = 0,
            processingStability = "Stable",
            customIrWarning = warningState
        )

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = dspState,
                    presets = DspPresetRepository.builtInPresets(),
                    stemSettings = StemSettings(),
                    firSummary = FirImpulseSummary(
                        profileName = "Studio Room IR",
                        tapCount = 524288,
                        sampleRateHz = 48000,
                        channelCount = 2,
                        isActive = true
                    ),
                    firDiagnostics = firDiag.copy(customIrWarning = warningState),
                    onUpdateDspSettings = { dspState = it },
                    onSaveCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    onApplyDspPreset = {},
                    onUpdateStemSettings = {},
                    onResetStemNeutral = {},
                    onRetryCustomFir = { retried = true },
                    onConfirmResampledCustomFir = { resampledCopyRequested = true },
                    onDismissCustomFirWarning = { warningState = CustomIrCompatibilityState() },
                    onRerunFirBenchmark = { benchmarkRerun = true }
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("peq_enable_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(dspState.isPeqEnabled)
        composeTestRule.onNodeWithTag("peq_bypassed_badge").performScrollTo().assertIsDisplayed()

        // Switch to FIR Convolution stage
        composeTestRule.onNodeWithTag("dsp_stage_fir_convolution").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("fir_adaptive_telemetry_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fir_rebenchmark_button").performScrollTo().performClick()
        assertTrue(benchmarkRerun)

        composeTestRule.onNodeWithTag("fir_custom_warning_banner").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("fir_custom_retry_button").performScrollTo().performClick()
        assertTrue(retried)
        composeTestRule.onNodeWithTag("fir_custom_resample_copy_button").performScrollTo().performClick()
        assertTrue(resampledCopyRequested)
        composeTestRule.onNodeWithTag("fir_custom_dismiss_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertFalse(warningState.hasPendingWarning)
    }

    @Test
    fun `settings screen shows fir convolution engine status section without oboe`() {
        val diag = AudioEngineDiagnostics(
            firDiagnostics = FirEngineDiagnostics(
                convolutionEngine = "Partitioned FFT",
                benchmarkStatus = "Verified",
                maxVerifiedBuiltInTaps = 1048576,
                activeFirTaps = 1048576,
                importedIrOriginalSampleCount = 131072,
                importedIrSampleRateHz = 96000,
                importedIrChannelCount = 2,
                activeOutputSampleRateHz = 96000,
                partitionConfiguration = "Head 128 + NUPOLS Tiers",
                processingLoadPercent = 18.2f,
                memoryUsageMb = 12.8f,
                audioUnderrunCount = 0,
                processingStability = "Stable",
                cpuArchitecture = "arm64-v8a",
                cpuCores = 8,
                availableMemoryMb = 4096
            )
        )

        composeTestRule.setContent {
            CinencciTheme {
                SettingsScreen(
                    settings = AudiophileSettings(),
                    diagnostics = diag,
                    onOutputEngineChange = {},
                    onToggleBitPerfect = {},
                    onToggleMmapExclusive = {},
                    onToggleBypassDsp = {},
                    onToggleGapless = {},
                    onLatencyProfileChange = {},
                    onToggleBypassVolume = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("FIR CONVOLUTION ENGINE STATUS").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_fir_engine_section").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Partitioned FFT").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Max Verified Built-in FIR Taps").performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("1048576 taps", substring = true).onFirst().performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Oboe", substring = true, ignoreCase = true)
            .fetchSemanticsNodes().also { assertTrue("Must not reference Oboe", it.isEmpty()) }
    }

    @Test
    fun `studio room ir activation and audio processing succeed cleanly without oom or crash`() {
        val engine = FirImpulseEngine(context)
        val cap = engine.runAdaptiveCapabilityBenchmark(
            sampleRateHz = 48000,
            bufferFrames = 512,
            outputRoute = "Internal Speaker"
        )
        assertTrue("Expected verified tap tier >= 4096", cap.maxVerifiedBuiltInTaps >= 4096)

        val config = FirConvolutionConfig(
            isEnabled = true,
            profileName = "Studio Room IR",
            wetDryMix = 0.65f,
            preGainDb = -1.5f
        )
        engine.configure(config, 48000)

        val currentIr = engine.getCurrentImpulse()
        assertEquals("Studio Room IR", currentIr.profileName)
        assertEquals(2, currentIr.channels)
        assertTrue("Expected built-in Studio Room IR taps >= 4096", currentIr.tapCount >= 4096)

        val summary = engine.getSummary(config, 48000)
        assertTrue(summary.isActive)
        assertEquals("Studio Room IR", summary.profileName)
        assertTrue(summary.waveformPreview.all { it.isFinite() })

        // Verify continuous multi-block stereo processing stays finite and stable
        val blockFrames = 256
        val left = DoubleArray(blockFrames) { if (it == 0) 0.5 else 0.05 * sin(2.0 * PI * 440.0 * it / 48000.0) }
        val right = DoubleArray(blockFrames) { if (it == 0) 0.5 else 0.05 * sin(2.0 * PI * 440.0 * it / 48000.0) }
        repeat(4) {
            engine.processStereoBlock(left, right, blockFrames, mix = 0.65f, preGainDb = -1.5f, sampleRateHz = 48000)
        }
        assertTrue(left.all { it.isFinite() })
        assertTrue(right.all { it.isFinite() })

        engine.release()
    }

    @Test
    fun `acoustics screen selecting studio room ir updates dsp state cleanly without error`() {
        val engine = FirImpulseEngine(context)
        var dspState by mutableStateOf(
            DspSettings(
                isMasterDspEnabled = true,
                convolution = FirConvolutionConfig(
                    isEnabled = true,
                    profileName = "Dirac Identity (Unity Impulse)"
                )
            )
        )
        var summaryState by mutableStateOf(engine.getSummary(dspState.convolution, 48000))
        var diagnosticsState by mutableStateOf(engine.getDiagnostics(isFirEnabled = true))

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = dspState,
                    presets = DspPresetRepository.builtInPresets(),
                    stemSettings = StemSettings(),
                    firSummary = summaryState,
                    firDiagnostics = diagnosticsState,
                    onUpdateDspSettings = { next ->
                        dspState = next
                        engine.configure(next.convolution, 48000)
                        summaryState = engine.getSummary(next.convolution, 48000)
                        diagnosticsState = engine.getDiagnostics(next.convolution.isEnabled)
                    },
                    onSaveCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    onApplyDspPreset = {},
                    onUpdateStemSettings = {},
                    onResetStemNeutral = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dsp_stage_fir_convolution").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("load_custom_wav_ir_button").performScrollTo()
        composeTestRule.onNodeWithText("Studio Room IR").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertEquals("Studio Room IR", dspState.convolution.profileName)
        assertTrue(dspState.convolution.isEnabled)
        assertEquals("Studio Room IR", summaryState.profileName)
        assertTrue(summaryState.tapCount >= 4096)

        engine.release()
    }

    private fun rms(samples: FloatArray): Float {
        var sum = 0.0
        for (s in samples) sum += s * s
        return sqrt(sum / samples.size.coerceAtLeast(1)).toFloat()
    }

    private fun buildStereoFloat32Wav(sampleRate: Int, left: FloatArray, right: FloatArray): ByteArray {
        val numFrames = left.size
        val dataSize = numFrames * 2 * 4
        val totalSize = 36 + dataSize
        val out = ByteArrayOutputStream(44 + dataSize)
        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(totalSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(3) // IEEE_FLOAT
        buf.putShort(2) // Stereo
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * 8)
        buf.putShort(8)
        buf.putShort(32)
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        for (i in 0 until numFrames) {
            buf.putFloat(left[i])
            buf.putFloat(right[i])
        }
        out.write(buf.array())
        return out.toByteArray()
    }
}
