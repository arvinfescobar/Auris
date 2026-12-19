package com.example

import android.content.Context
import android.media.AudioFormat
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.audio.capabilities.DeviceAudioCapabilitiesInspector
import com.example.audio.decoder.CinencciMediaDecoder
import com.example.audio.hal.DirectHalManager
import com.example.audio.dsp.AudioAnalysisSnapshot
import com.example.audio.dsp.ChannelBalanceConfig
import com.example.audio.dsp.CrossfeedConfig
import com.example.audio.dsp.DitherConfig
import com.example.audio.dsp.DspPreferencesStore
import com.example.audio.dsp.DspPresetRepository
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspProcessorStage
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.DynamicsConfig
import com.example.audio.dsp.DynamicsTelemetry
import com.example.audio.dsp.FirConvolutionConfig
import com.example.audio.dsp.FirImpulseEngine
import com.example.audio.dsp.HarmonicConfig
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqFilterType
import com.example.audio.dsp.ReplayGainConfig
import com.example.audio.dsp.SpatialConfig
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.AudioRoutingPreference
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.SignalPathInfo
import com.example.audio.engine.TransferEngineMode
import com.example.audio.spatial.SafAmbiChannelOrder
import com.example.audio.spatial.SafAmbiNorm
import com.example.audio.spatial.SafSpatialConfig
import com.example.audio.spatial.SafSpatialMode
import com.example.audio.spatial.SafSurroundLayout
import com.example.audio.spatial.SafVirtualLayout
import com.example.audio.stems.StemSettings
import com.example.data.db.AppDatabase
import com.example.data.model.Track
import com.example.ui.ScreenTab
import com.example.ui.components.BottomNavBar
import com.example.ui.components.GlassmorphicPill
import com.example.ui.components.GlassmorphicStyle
import com.example.ui.components.GlassmorphicSurface
import com.example.ui.components.MiniPlayerBar
import com.example.ui.screens.AcousticsScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CinencciTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EngineAndDspPersistenceTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        context.getSharedPreferences(DspPreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun `engine configuration persists across restarts and selective or global resets restore defaults`() {
        val store1 = EnginePreferencesStore(context)
        val custom = AudiophileSettings(
            outputEngine = OutputEngineType.AUDIOTRACK_DIRECT,
            isTransferEngineEnabled = false,
            transferEngineMode = TransferEngineMode.RING_BUFFER,
            routingPreference = AudioRoutingPreference.PREFER_USB_DAC,
            isBitPerfectEnabled = false,
            isMmapExclusiveEnabled = false,
            bypassDeviceDsp = false,
            isGaplessEnabled = false,
            latencyProfile = LatencyProfile.STUDIO_4K,
            preBufferDurationSec = 4.5f,
            sampleRateLock = true,
            bypassAndroidVolume = true
        )
        store1.saveSettings(custom)

        // Fresh store instance simulates process/app restart
        val store2 = EnginePreferencesStore(context)
        val restored = store2.loadSettings()
        assertEquals(custom, restored)

        // AudioEngine also restores persisted config immediately upon construction
        val engine = AudioEngine(context)
        assertEquals(custom, engine.settings.value)
        engine.release()

        // Selective reset of Routing leaves Buffer & Transfer intact
        val afterRoutingReset = store2.resetAudioRoutingPreferences(restored)
        assertEquals(AudioRoutingPreference.AUTO, afterRoutingReset.routingPreference)
        assertEquals(LatencyProfile.STUDIO_4K, afterRoutingReset.latencyProfile)
        assertEquals(TransferEngineMode.RING_BUFFER, afterRoutingReset.transferEngineMode)

        // Selective reset of Transfer leaves Buffer intact
        val afterTransferReset = store2.resetTransferEngineConfiguration(afterRoutingReset)
        assertEquals(OutputEngineType.AAUDIO_MMAP_EXCLUSIVE, afterTransferReset.outputEngine)
        assertTrue(afterTransferReset.isTransferEngineEnabled)
        assertEquals(TransferEngineMode.DIRECT_HAL, afterTransferReset.transferEngineMode)
        assertEquals(LatencyProfile.STUDIO_4K, afterTransferReset.latencyProfile)

        // Global reset restores full defaults
        val globalReset = store2.resetAllToDefaults()
        assertEquals(AudiophileSettings(), globalReset)
    }

    @Test
    fun `no oboe references appear in architecture diagnostics or capability reports`() {
        val inspector = DeviceAudioCapabilitiesInspector(context)
        val report = inspector.inspect(
            currentTrack = null,
            telemetry = null,
            settings = AudiophileSettings(),
            dspSettings = DspSettings(),
            stemSettings = StemSettings(),
            usbInfo = com.example.audio.usb.UsbAudioDeviceInfo(),
            bluetoothDevice = null,
            isPlaying = false,
            analogVolumeFraction = 1.0f
        )
        assertFalse(report.summary.activeRouteLabel.contains("Oboe", ignoreCase = true))
        assertFalse(report.summary.frameworkReportedCapability.contains("Oboe", ignoreCase = true))
        assertFalse(report.pipelineDistinction.internalDspPrecision.contains("Oboe", ignoreCase = true))
        assertFalse(report.mmapArchitecture.activeHalRoute.contains("Oboe", ignoreCase = true))
        assertFalse((report.mmapArchitecture.fallbackReason ?: "").contains("Oboe", ignoreCase = true))
    }

    @Test
    fun `dsp settings persist across restarts, 64-bit defaults OFF, and disabling master DSP preserves config`() {
        val freshStore = DspPreferencesStore(context)
        val freshDefaults = freshStore.loadSettings()
        assertFalse("64-bit Processing MUST be disabled by default", freshDefaults.is64BitProcessingEnabled)
        assertFalse("Harmonic stage MUST be disabled by default", freshDefaults.harmonic.isEnabled)
        assertFalse("Master DSP MUST be disabled by default", freshDefaults.isMasterDspEnabled)

        val edited = DspSettings(
            isMasterDspEnabled = true,
            is64BitProcessingEnabled = true,
            peqBands = listOf(
                PeqBand(0, 60f, 3.5f, 0.71f, PeqFilterType.LOW_SHELF, true, 12),
                PeqBand(1, 250f, -2.0f, 1.8f, PeqFilterType.PEAKING, true, 12),
                PeqBand(2, 1000f, 0f, 1.41f, PeqFilterType.NOTCH, true, 12),
                PeqBand(3, 4000f, 2.5f, 1.2f, PeqFilterType.PEAKING, true, 12),
                PeqBand(4, 12000f, 1.5f, 0.71f, PeqFilterType.HIGH_SHELF, true, 12),
                PeqBand(5, 80f, 0f, 0.71f, PeqFilterType.HIGH_PASS, true, 24),
                PeqBand(6, 16000f, 0f, 0.71f, PeqFilterType.LOW_PASS, true, 12)
            ),
            convolution = FirConvolutionConfig(isEnabled = true, profileName = "Diffuse Field Flat (KEMAR)", wetDryMix = 0.75f),
            crossfeed = CrossfeedConfig(isEnabled = true, cutoffFreqHz = 650, crossfeedLevelDb = -5.0f),
            balance = ChannelBalanceConfig(balanceTrimDb = 1.2f),
            replayGain = ReplayGainConfig(isEnabled = true, preampGainDb = -3.5f, preventClipping = true),
            dynamics = DynamicsConfig(isEnabled = true, thresholdDb = -20f, ratio = 3.0f, limiterEnabled = true),
            spatial = SpatialConfig(stereoWidth = 1.35f, midSideBalanceDb = 1.5f),
            harmonic = HarmonicConfig(isEnabled = true, drive = 0.4f, evenHarmonicBias = 0.7f, wetDryMix = 0.5f),
            dither = DitherConfig(mode = "TPDF"),
            activePresetId = 99L,
            activePresetName = "Studio Custom Master"
        )

        val engine1 = AudioEngine(context)
        engine1.updateDspSettings(edited)
        engine1.updatePresetNote("Studio Custom Master", "Paired with planar IEMs")

        // Disable Master DSP — must NOT erase any bands, FIR, dynamics, spatial, or 64-bit choice
        engine1.updateDspSettings(engine1.dspSettings.value.copy(isMasterDspEnabled = false))
        engine1.release()

        // Restart AudioEngine and verify full preservation
        val engine2 = AudioEngine(context)
        val restored = engine2.dspSettings.value
        assertFalse(restored.isMasterDspEnabled)
        assertTrue(restored.is64BitProcessingEnabled)
        assertEquals(3.5f, restored.peqBands[0].gainDb, 0.01f)
        assertEquals(PeqFilterType.NOTCH, restored.peqBands[2].filterType)
        assertEquals(24, restored.peqBands[5].slopeDbPerOct)
        assertTrue(restored.convolution.isEnabled)
        assertEquals("Diffuse Field Flat (KEMAR)", restored.convolution.profileName)
        assertTrue(restored.dynamics.isEnabled)
        assertEquals(1.35f, restored.spatial.stereoWidth, 0.01f)
        assertTrue(restored.harmonic.isEnabled)
        assertEquals("Paired with planar IEMs", engine2.presetNotes.value["Studio Custom Master"])

        // Selective resets affect only target module
        engine2.resetDspDynamics()
        assertEquals(DynamicsConfig(), engine2.dspSettings.value.dynamics)
        assertEquals(3.5f, engine2.dspSettings.value.peqBands[0].gainDb, 0.01f)

        // Reset All restores neutral defaults with 64-bit strictly OFF
        engine2.resetAllDspSettings()
        val finalReset = engine2.dspSettings.value
        assertFalse(finalReset.isMasterDspEnabled)
        assertFalse(finalReset.is64BitProcessingEnabled)
        assertFalse(finalReset.harmonic.isEnabled)
        assertEquals(0f, finalReset.peqBands[0].gainDb, 0.001f)
        engine2.release()
    }

    @Test
    fun `applying factory presets never enables 64-bit processing and factory presets are protected`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = DspPresetRepository(db.dspPresetDao())
            repo.seedBuiltInPresetsIfEmpty()
            val seeded = repo.allPresets.first()
            assertEquals(6, seeded.size)

            var settings = DspSettings()
            assertFalse(settings.is64BitProcessingEnabled)

            seeded.forEach { preset ->
                val docs = DspPresetRepository.getDocumentationForPreset(preset)
                assertTrue(docs.purpose.isNotBlank())
                assertTrue(docs.processingAlgorithm.isNotBlank())
                assertTrue(docs.expectedBehavior.isNotBlank())
                assertTrue(docs.knownLimitations.isNotBlank())

                settings = repo.applyPresetToSettings(preset, settings)
                assertFalse(
                    "Preset '${preset.name}' must NOT force 64-bit ON",
                    settings.is64BitProcessingEnabled
                )
            }

            // Protection: cannot delete or rename built-in presets
            val harman = seeded.first { it.name == "Harman IE 2019v2 Target" }
            repo.deleteCustomPreset(harman.id)
            repo.renameCustomPreset(harman.id, "Hijacked Name")
            val afterProtectionCheck = repo.allPresets.first()
            assertTrue(afterProtectionCheck.any { it.id == harman.id && it.name == "Harman IE 2019v2 Target" })

            // Save custom + duplicate + rename + delete + restore factory presets
            val customId = repo.saveCustomPreset("Night Reference", "Custom", settings, "Low SPL note")
            assertTrue(customId > 0L)
            repo.renameCustomPreset(customId, "Night Reference v2")
            repo.duplicatePreset(harman, "Harman Tweaked")
            val withCustom = repo.allPresets.first()
            assertTrue(withCustom.any { it.id == customId && it.name == "Night Reference v2" && !it.isBuiltIn })
            assertTrue(withCustom.any { it.name == "Harman Tweaked" && !it.isBuiltIn })

            repo.deleteCustomPreset(customId)
            val afterDelete = repo.allPresets.first()
            assertFalse(afterDelete.any { it.id == customId })

            // Restore factory preserves remaining custom preset
            repo.restoreFactoryPresets()
            val afterRestore = repo.allPresets.first()
            assertEquals(6, afterRestore.count { it.isBuiltIn })
            assertTrue(afterRestore.any { it.name == "Harman Tweaked" && !it.isBuiltIn })
        } finally {
            db.close()
        }
    }

    @Test
    fun `peq curve evaluation matches actual RBJ biquad sine wave processing for 32-bit and 64-bit`() {
        val sampleRate = 48000
        val testBand = PeqBand(
            bandIndex = 0,
            freqHz = 1000f,
            gainDb = 6.0f,
            qFactor = 1.41f,
            filterType = PeqFilterType.PEAKING,
            isEnabled = true
        )
        val hpf24 = PeqBand(
            bandIndex = 1,
            freqHz = 500f,
            gainDb = 0f,
            qFactor = 0.707f,
            filterType = PeqFilterType.HIGH_PASS,
            isEnabled = true,
            slopeDbPerOct = 24
        )
        val notchBand = PeqBand(
            bandIndex = 2,
            freqHz = 2000f,
            gainDb = 0f,
            qFactor = 4.0f,
            filterType = PeqFilterType.NOTCH,
            isEnabled = true
        )

        // Theoretical curve prediction vs actual sine wave measurement at 1000 Hz
        val expectedDbAt1k = DspProcessor.evaluateBandResponseDb(testBand, 1000.0, sampleRate)
        assertEquals(6.0f, expectedDbAt1k, 0.08f)

        // HPF 24 dB/oct should attenuate well more than 12 dB/oct at 250 Hz (one octave below 500 Hz)
        val hpf12Db = DspProcessor.evaluateBandResponseDb(hpf24.copy(slopeDbPerOct = 12), 250.0, sampleRate)
        val hpf24Db = DspProcessor.evaluateBandResponseDb(hpf24, 250.0, sampleRate)
        assertTrue("24dB/oct ($hpf24Db dB) should attenuate steeper than 12dB/oct ($hpf12Db dB)", hpf24Db < hpf12Db - 8f)

        // Notch at 2000 Hz should deeply attenuate at center frequency
        val notchDbAt2k = DspProcessor.evaluateBandResponseDb(notchBand, 2000.0, sampleRate)
        assertTrue("Notch center attenuation should be < -30 dB, was $notchDbAt2k", notchDbAt2k < -30f)

        // Run actual DSP processor in both 32-bit Float and 64-bit Double paths on 1000 Hz sine
        listOf(false, true).forEach { use64Bit ->
            val processor = DspProcessor()
            val settings = DspSettings(
                isMasterDspEnabled = true,
                is64BitProcessingEnabled = use64Bit,
                peqBands = listOf(testBand)
            )
            processor.updateFilters(settings, sampleRate)

            val totalSamples = 8192
            val buf = FloatArray(totalSamples * 2)
            val amp = 0.2f
            for (i in 0 until totalSamples) {
                val s = (amp * sin(2.0 * PI * 1000.0 * i / sampleRate)).toFloat()
                buf[i * 2] = s
                buf[i * 2 + 1] = s
            }
            processor.processStereoFloats(buf, buf.size, settings)

            // Measure steady-state RMS in second half of buffer
            var outSq = 0.0
            val count = totalSamples / 2
            for (i in (totalSamples / 2) until totalSamples) {
                val v = buf[i * 2].toDouble()
                outSq += v * v
            }
            val rmsOut = sqrt(outSq / count)
            val rmsIn = amp / sqrt(2.0)
            val measuredGainDb = (20.0 * log10(rmsOut / rmsIn)).toFloat()
            assertEquals("Measured PEQ gain (64-bit=$use64Bit) should match theoretical curve", expectedDbAt1k, measuredGainDb, 0.15f)
        }
    }

    @Test
    fun `fir impulse parses genuine RIFF WAV files, generates FFT magnitude, and convolves audio`() {
        // Construct a valid 16-bit mono RIFF WAV impulse (delayed gain 0.5 at tap 4)
        val tapCount = 16
        val pcmSamples = ShortArray(tapCount)
        pcmSamples[4] = 16384 // 0.5f impulse
        val wavBytes = buildMono16BitWav(sampleRate = 48000, samples = pcmSamples)

        val parsed = FirImpulseEngine.parseWavBytes(wavBytes, "test_ir.wav")
        assertNotNull(parsed)
        assertTrue(parsed!!.isCustomFile)
        assertEquals(48000, parsed.sampleRateHz)
        assertEquals(1, parsed.channels)
        assertEquals(tapCount, parsed.tapCount)
        assertEquals(0.5, parsed.leftTaps[4], 0.002)

        val summary = FirImpulseEngine.computeSummary(parsed, isActive = true)
        assertTrue(summary.isActive)
        assertEquals(tapCount, summary.tapCount)
        assertTrue(summary.fftMagnitudeDb.isNotEmpty())
        assertTrue(summary.waveformPreview.isNotEmpty())
        // Gain of 0.5 => ~ -6.02 dB across all frequencies
        assertEquals(-6.02f, summary.fftMagnitudeDb[summary.fftMagnitudeDb.size / 2], 0.5f)

        // Convolution with delta at sample 0 produces delayed 0.5 at sample 4
        val engine = FirImpulseEngine()
        engine.setCustomImpulse(parsed)
        val outputs = (0 until 8).map { idx ->
            val x = if (idx == 0) 1.0 else 0.0
            engine.processSamplePair(x, x, mix = 1.0f, preGainDb = 0f).first
        }
        assertEquals(0.0, outputs[0], 1e-4)
        assertEquals(0.5, outputs[4], 0.002)
    }

    @Test
    fun `dynamics, harmonic transfer, and real 1024-pt FFT analysis snapshot are mathematically accurate`() {
        val dynConfig = DynamicsConfig(
            isEnabled = true,
            thresholdDb = -20f,
            ratio = 4.0f,
            makeupGainDb = 0f,
            limiterEnabled = true,
            limiterCeilingDb = -1.0f
        )
        // Below threshold: 1:1
        assertEquals(-30f, DspProcessor.evaluateDynamicsTransferDb(-30f, dynConfig), 0.01f)
        // Above threshold (-4 dBFS is +16 dB over -20 -> 16/4 = +4 -> -16 dBFS)
        assertEquals(-16f, DspProcessor.evaluateDynamicsTransferDb(-4f, dynConfig), 0.01f)
        // Harmonic disabled -> strictly identity
        assertEquals(0.42f, DspProcessor.evaluateHarmonicTransfer(0.42f, HarmonicConfig(isEnabled = false)), 1e-6f)
        // Harmonic enabled -> soft saturates
        val shaped = DspProcessor.evaluateHarmonicTransfer(0.95f, HarmonicConfig(isEnabled = true, drive = 0.8f, wetDryMix = 1.0f))
        assertTrue(shaped in 0.5f..1.0f)

        // Real FFT analysis snapshot captures a 1500 Hz tone rather than random numbers
        val processor = DspProcessor()
        var latestSnap: AudioAnalysisSnapshot? = null
        var latestDyn: DynamicsTelemetry? = null
        processor.onAnalysisSnapshot = { latestSnap = it }
        processor.onDynamicsTelemetry = { latestDyn = it }

        val settings = DspSettings(
            isMasterDspEnabled = true,
            dynamics = dynConfig.copy(attackMs = 1f, releaseMs = 50f)
        )
        processor.updateFilters(settings, 48000)

        val frames = 2048
        val buf = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val s = (0.7f * sin(2.0 * PI * 1500.0 * i / 48000.0)).toFloat()
            buf[i * 2] = s
            buf[i * 2 + 1] = s
        }
        processor.processStereoFloats(buf, buf.size, settings)

        assertNotNull("Expected live AudioAnalysisSnapshot from FFT", latestSnap)
        assertTrue(latestSnap!!.hasActiveSignal)
        assertEquals(1.0f, latestSnap!!.phaseCorrelation, 0.05f)
        assertTrue("Expected positive gain reduction from Dynamics", (latestDyn?.gainReductionDb ?: 0f) > 1.0f)
        assertTrue("Expected non-zero spectrum energy near 1500 Hz", latestSnap!!.spectrum64.max() > 0.3f)
    }

    @Test
    fun `studio dsp ui header, preset sheet, tech docs, chain, stage switch, and reset dialogs work`() {
        var dspState by mutableStateOf(DspSettings())
        val presets = DspPresetRepository.builtInPresets().mapIndexed { i, p -> p.copy(id = (i + 1).toLong()) }
        var resetAllTriggered = false

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = dspState,
                    presets = presets,
                    stemSettings = StemSettings(),
                    onUpdateDspSettings = { dspState = it },
                    onSaveCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    onApplyDspPreset = { preset ->
                        dspState = DspPresetRepository.resolvePresetSettings(preset, dspState)
                    },
                    onResetAllDspSettings = {
                        resetAllTriggered = true
                        dspState = DspSettings()
                    },
                    onUpdateStemSettings = {},
                    onResetStemNeutral = {}
                )
            }
        }

        // Verify exact title "Studio DSP" & initial OFF status including 64-Bit: OFF
        composeTestRule.onAllNodesWithText("Studio DSP")[0].assertIsDisplayed()
        composeTestRule.onNodeWithTag("studio_dsp_status_line").assertIsDisplayed()
        composeTestRule.onNodeWithText("DSP: OFF", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("64-Bit: OFF", substring = true).assertIsDisplayed()

        // Toggle Master DSP ON -> verify status updates while 64-bit stays OFF
        composeTestRule.onNodeWithTag("master_dsp_switch").performClick()
        assertTrue(dspState.isMasterDspEnabled)
        assertFalse(dspState.is64BitProcessingEnabled)

        // Open Preset Selector Sheet & apply Harman IE 2019v2 Target
        composeTestRule.onNodeWithTag("preset_selector_button").performClick()
        composeTestRule.onNodeWithTag("preset_selector_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("preset_item_Harman IE 2019v2 Target").performScrollTo().performClick()
        assertEquals("Harman IE 2019v2 Target", dspState.activePresetName)
        assertFalse(dspState.is64BitProcessingEnabled)

        // Open Technical Docs Dialog
        composeTestRule.onNodeWithTag("preset_tech_docs_button").performClick()
        composeTestRule.onNodeWithTag("preset_tech_docs_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Harman International In-Ear Target Curve", substring = true).assertIsDisplayed()
        composeTestRule.onNodeWithText("Close").performClick()

        // Toggle collapsible processing chain bar
        composeTestRule.onNodeWithTag("processing_chain_toggle").performClick()
        composeTestRule.onNodeWithTag("processing_chain_bar").assertIsDisplayed()

        // Switch stage tabs cleanly
        composeTestRule.onNodeWithTag("dsp_stage_fir_convolution").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("fir_enable_switch").performScrollTo().assertIsDisplayed()

        composeTestRule.onNodeWithTag("dsp_stage_dynamics").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("dynamics_enable_switch").performScrollTo().assertIsDisplayed()

        // Open DSP Settings & Reset All confirmation flow
        composeTestRule.onNodeWithTag("dsp_settings_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("dsp_settings_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("reset_all_dsp_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("confirm_reset_all_dsp_button").performClick()
        assertTrue(resetAllTriggered)
        assertFalse(dspState.isMasterDspEnabled)
    }

    @Test
    fun `engine settings screen displays truth audit card and executes confirmed global reset without oboe`() {
        var engineState by mutableStateOf(
            AudiophileSettings(
                outputEngine = OutputEngineType.AUDIOTRACK_DIRECT,
                routingPreference = AudioRoutingPreference.PREFER_USB_DAC,
                latencyProfile = LatencyProfile.STUDIO_4K
            )
        )
        var resetTriggered = false

        composeTestRule.setContent {
            CinencciTheme {
                SettingsScreen(
                    settings = engineState,
                    onOutputEngineChange = { engineState = engineState.copy(outputEngine = it) },
                    onToggleBitPerfect = { engineState = engineState.copy(isBitPerfectEnabled = it) },
                    onToggleMmapExclusive = { engineState = engineState.copy(isMmapExclusiveEnabled = it) },
                    onToggleBypassDsp = { engineState = engineState.copy(bypassDeviceDsp = it) },
                    onToggleGapless = { engineState = engineState.copy(isGaplessEnabled = it) },
                    onLatencyProfileChange = { engineState = engineState.copy(latencyProfile = it) },
                    onToggleBypassVolume = { engineState = engineState.copy(bypassAndroidVolume = it) },
                    onResetAllEngineSettings = {
                        resetTriggered = true
                        engineState = AudiophileSettings()
                    }
                )
            }
        }

        composeTestRule.onNodeWithTag("engine_truth_audit_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Oboe", substring = true, ignoreCase = true)
            .fetchSemanticsNodes().also { assertTrue("SettingsScreen must contain zero Oboe references", it.isEmpty()) }

        composeTestRule.onNodeWithTag("reset_engine_all_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("confirm_reset_engine_all_button").performClick()

        assertTrue(resetTriggered)
        assertEquals(AudiophileSettings(), engineState)
    }

    @Test
    fun `saf spatial config persists via DspPreferencesStore and resetSpatialSettings clears only spatial`() {
        val store = DspPreferencesStore(context)
        val safCfg = SafSpatialConfig(
            modeCode = SafSpatialMode.AMBISONICS.code,
            hrtfInterpolationEnabled = false,
            virtualLayoutCode = SafVirtualLayout.QUAD_4_0.code,
            speakerAngleDeg = 42f,
            speakerSeparation = 1.4f,
            surroundLayoutCode = SafSurroundLayout.SURROUND_7_1.code,
            ambisonicsOrder = 3,
            ambisonicsChannelOrderCode = SafAmbiChannelOrder.FUMA.code,
            ambisonicsNormCode = SafAmbiNorm.N3D.code,
            azimuthOffsetDeg = -35f,
            elevationOffsetDeg = 18f,
            sourceDistanceMeters = 2.6f,
            roomEnabled = true,
            roomSize = 0.7f,
            roomAbsorption = 0.35f,
            roomReverbTimeSec = 1.25f,
            roomWetDryMix = 0.4f,
            headTrackingEnabled = true,
            customSofaDisplayName = "KEMAR_Custom.sofa"
        )
        val initial = DspSettings(
            isMasterDspEnabled = true,
            peqBands = listOf(PeqBand(0, 120f, 3.0f, 1.0f, PeqFilterType.LOW_SHELF, true, 12)),
            spatial = SpatialConfig(
                stereoWidth = 1.45f,
                midSideBalanceDb = 2.0f,
                safEnabled = true,
                safConfig = safCfg
            )
        )
        store.saveSettings(initial)

        val restored = DspPreferencesStore(context).loadSettings()
        assertFalse("64-bit must remain OFF by default", restored.is64BitProcessingEnabled)
        assertTrue(restored.spatial.safEnabled)
        assertEquals(safCfg, restored.spatial.safConfig)

        val afterReset = store.resetSpatialSettings(restored)
        assertFalse(afterReset.spatial.safEnabled)
        assertEquals(SafSpatialConfig(), afterReset.spatial.safConfig)
        assertEquals(1.0f, afterReset.spatial.stereoWidth, 0.001f)
        assertEquals(3.0f, afterReset.peqBands[0].gainDb, 0.001f)
    }

    @Test
    fun `custom dsp preset repository persists saf spatial config without enabling 64-bit`() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = DspPresetRepository(db.dspPresetDao())
            val customSettings = DspSettings(
                isMasterDspEnabled = true,
                is64BitProcessingEnabled = false,
                spatial = SpatialConfig(
                    stereoWidth = 1.2f,
                    safEnabled = true,
                    safConfig = SafSpatialConfig(
                        modeCode = SafSpatialMode.VIRTUAL_SPEAKER.code,
                        virtualLayoutCode = SafVirtualLayout.QUAD_4_0.code,
                        speakerAngleDeg = 45f,
                        roomEnabled = true,
                        roomReverbTimeSec = 0.9f,
                        customSofaDisplayName = "Studio_HRIR.sofa"
                    )
                )
            )
            val savedId = repo.saveCustomPreset("Spatial Quad Hall", "Spatial", customSettings)
            val loadedEntity = repo.allPresets.first().first { it.id == savedId }
            val resolved = DspPresetRepository.resolvePresetSettings(loadedEntity, DspSettings())

            assertFalse(resolved.is64BitProcessingEnabled)
            assertTrue(resolved.spatial.safEnabled)
            assertEquals(SafSpatialMode.VIRTUAL_SPEAKER.code, resolved.spatial.safConfig.modeCode)
            assertEquals(SafVirtualLayout.QUAD_4_0.code, resolved.spatial.safConfig.virtualLayoutCode)
            assertEquals(45f, resolved.spatial.safConfig.speakerAngleDeg, 0.01f)
            assertTrue(resolved.spatial.safConfig.roomEnabled)
            assertEquals("Studio_HRIR.sofa", resolved.spatial.safConfig.customSofaDisplayName)
        } finally {
            db.close()
        }
    }

    @Test
    fun `spatial stage renders soundfield canvas saf switch and sofa loader and toggles safEnabled`() {
        var dspState by mutableStateOf(DspSettings(isMasterDspEnabled = true))
        val presets = DspPresetRepository.builtInPresets().mapIndexed { i, p -> p.copy(id = (i + 1).toLong()) }

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = dspState,
                    presets = presets,
                    stemSettings = StemSettings(),
                    onUpdateDspSettings = { dspState = it },
                    onSaveCustomPreset = { _, _ -> },
                    onDeleteCustomPreset = {},
                    onApplyDspPreset = {},
                    onUpdateStemSettings = {},
                    onResetStemNeutral = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("dsp_stage_spatial").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("spatial_soundfield_canvas").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("saf_spatial_enable_switch").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertTrue(dspState.spatial.safEnabled)

        composeTestRule.onNodeWithTag("spatial_sofa_load_button").assertDoesNotExist()
        composeTestRule.onNodeWithTag("saf_azimuth_slider").performScrollTo()
        composeTestRule.onNodeWithTag("saf_mode_sofa").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("spatial_sofa_load_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("saf_head_tracking_switch").assertDoesNotExist()
    }

    @Test
    fun `glassmorphic surface pill mini player and bottom nav render cleanly with blurred backdrop`() {
        var playPauseClicks = 0
        var selectedTab by mutableStateOf(ScreenTab.LIBRARY)
        val track = Track(
            id = 77L,
            uri = "demo://77",
            filePath = "demo://77",
            title = "Nocturne in C# Minor",
            artist = "Claudio Arrau",
            album = "Studio Master",
            durationMs = 240_000L,
            sampleRate = 96000,
            bitDepth = 24,
            bitrateKbps = 4608,
            format = "FLAC",
            fileSizeBytes = 10_000_000L,
            signatureHash = "h77"
        )

        composeTestRule.setContent {
            CinencciTheme {
                Column {
                    GlassmorphicSurface(
                        style = GlassmorphicStyle.NoirCard,
                        backdropContent = {
                            Box(modifier = androidx.compose.ui.Modifier.fillMaxSize().background(Color.Cyan.copy(alpha = 0.25f)))
                        },
                        modifier = androidx.compose.ui.Modifier.padding(8.dp)
                    ) {
                        Text(
                            text = "Glass Surface Content",
                            modifier = androidx.compose.ui.Modifier.padding(12.dp)
                        )
                    }
                    GlassmorphicPill {
                        Text("DIRECT • 24-BIT", modifier = androidx.compose.ui.Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                    MiniPlayerBar(
                        track = track,
                        isPlaying = true,
                        positionMs = 60_000L,
                        durationMs = 240_000L,
                        onBarClick = {},
                        onTogglePlayPause = { playPauseClicks++ },
                        onSkipNext = {}
                    )
                    BottomNavBar(
                        currentTab = selectedTab,
                        onTabSelected = { selectedTab = it }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Glass Surface Content").assertIsDisplayed()
        composeTestRule.onNodeWithText("DIRECT • 24-BIT").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mini_player_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("mini_play_pause_button").performClick()
        assertEquals(1, playPauseClicks)

        composeTestRule.onNodeWithTag("bottom_nav_bar").assertIsDisplayed()
        composeTestRule.onNodeWithTag("nav_acoustics").performClick()
        composeTestRule.waitForIdle()
        assertEquals(ScreenTab.ACOUSTICS, selectedTab)
    }

    @Test
    fun acoustics_spatialAmbisonicsOpeningAndModeSwitching_rendersSafely() {
        var dspSettings by mutableStateOf(
            DspSettings(
                isMasterDspEnabled = true,
                spatial = SpatialConfig(safEnabled = true)
            )
        )
        val dspProcessor = DspProcessor(context)

        composeTestRule.setContent {
            CinencciTheme {
                AcousticsScreen(
                    dspSettings = dspSettings,
                    presets = emptyList(),
                    stemSettings = StemSettings(),
                    onUpdateDspSettings = { updated ->
                        dspSettings = updated
                        dspProcessor.updateFilters(updated, 48000)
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
        composeTestRule.onNodeWithTag("dsp_stage_spatial").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        // Scroll outer vertical container past the Spatial mode selector row so nested horizontal chips sit in the viewport
        composeTestRule.onNodeWithTag("saf_azimuth_slider").performScrollTo()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("saf_mode_ambisonics").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(SafSpatialMode.AMBISONICS.code, dspSettings.spatial.safConfig.modeCode)
        composeTestRule.onNodeWithTag("spatial_soundfield_canvas").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("SAF SPATIAL ENGINE • AMBISONICS SCENE").assertIsDisplayed()

        composeTestRule.onNodeWithTag("saf_room_enable_switch").performScrollTo()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("saf_ambi_order_2").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, dspSettings.spatial.safConfig.ambisonicsOrder)

        composeTestRule.onNodeWithTag("saf_ambi_order_3").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(3, dspSettings.spatial.safConfig.ambisonicsOrder)

        composeTestRule.onNodeWithTag("saf_ambi_ch_fuma").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(SafAmbiChannelOrder.FUMA.code, dspSettings.spatial.safConfig.ambisonicsChannelOrderCode)

        composeTestRule.onNodeWithTag("saf_ambi_norm_n3d").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        assertEquals(SafAmbiNorm.N3D.code, dspSettings.spatial.safConfig.ambisonicsNormCode)
    }

    @Test
    fun `raw pcm preference persists and resets cleanly`() {
        val store = EnginePreferencesStore(context)
        val defaults = AudiophileSettings()
        assertTrue("RAW PCM should default to enabled", defaults.isRawPcmEnabled)

        val disabled = defaults.copy(isRawPcmEnabled = false, isBitPerfectEnabled = false)
        store.saveSettings(disabled)
        val reloaded = EnginePreferencesStore(context).loadSettings()
        assertFalse(reloaded.isRawPcmEnabled)
        assertFalse(reloaded.isBitPerfectEnabled)

        val afterBypassReset = store.resetAndroidBypassRequests(reloaded)
        assertTrue("Reset Bypass should restore isRawPcmEnabled to true", afterBypassReset.isRawPcmEnabled)
        assertTrue(afterBypassReset.isBitPerfectEnabled)

        store.saveSettings(disabled)
        val afterFullReset = store.resetAllToDefaults()
        assertTrue(afterFullReset.isRawPcmEnabled)
    }

    @Test
    fun `raw pcm low latency gating respects hal native rate and protects hires and bluetooth`() {
        // Safe to engage FAST/RAW LOW_LATENCY at exact HAL native rate <= 48 kHz on wired/USB
        assertTrue(
            DirectHalManager.shouldRequestRawLowLatencyTrack(
                isRawPcmEnabled = true,
                isBluetoothDevice = false,
                isUsbDevice = false,
                targetSampleRateHz = 48000,
                halNativeRateHz = 48000
            )
        )
        assertTrue(
            DirectHalManager.shouldRequestRawLowLatencyTrack(
                isRawPcmEnabled = true,
                isBluetoothDevice = false,
                isUsbDevice = true,
                targetSampleRateHz = 48000,
                halNativeRateHz = 48000
            )
        )

        // Never engage FAST/RAW LOW_LATENCY when disabled, on Bluetooth, on non-native 44.1kHz USB, or hi-res > 48kHz
        assertFalse(
            DirectHalManager.shouldRequestRawLowLatencyTrack(
                isRawPcmEnabled = false,
                isBluetoothDevice = false,
                isUsbDevice = false,
                targetSampleRateHz = 48000,
                halNativeRateHz = 48000
            )
        )
        assertFalse(
            DirectHalManager.shouldRequestRawLowLatencyTrack(
                isRawPcmEnabled = true,
                isBluetoothDevice = true,
                isUsbDevice = false,
                targetSampleRateHz = 48000,
                halNativeRateHz = 48000
            )
        )
        assertFalse(
            DirectHalManager.shouldRequestRawLowLatencyTrack(
                isRawPcmEnabled = true,
                isBluetoothDevice = false,
                isUsbDevice = true,
                targetSampleRateHz = 44100,
                halNativeRateHz = 48000
            )
        )
        assertFalse(
            DirectHalManager.shouldRequestRawLowLatencyTrack(
                isRawPcmEnabled = true,
                isBluetoothDevice = false,
                isUsbDevice = true,
                targetSampleRateHz = 96000,
                halNativeRateHz = 48000
            )
        )
        assertFalse(
            DirectHalManager.shouldRequestRawLowLatencyTrack(
                isRawPcmEnabled = true,
                isBluetoothDevice = false,
                isUsbDevice = true,
                targetSampleRateHz = 192000,
                halNativeRateHz = 48000
            )
        )
    }

    @Test
    fun `raw pcm capability planner prefers linear integer pcm over float and protects bluetooth`() {
        val usbPlanRaw = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = 96000,
            sourceBitDepth = 32,
            decodedEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            deviceSampleRates = intArrayOf(48000, 96000, 192000),
            deviceEncodings = intArrayOf(
                AudioFormat.ENCODING_PCM_16BIT,
                AudioFormat.ENCODING_PCM_FLOAT,
                AudioFormat.ENCODING_PCM_32BIT
            ),
            isUsbDevice = true,
            isBluetoothDevice = false,
            apiLevel = 34,
            preferRawPcm = true
        )
        assertEquals(96000, usbPlanRaw.sampleRateHz)
        assertEquals(AudioFormat.ENCODING_PCM_32BIT, usbPlanRaw.androidEncoding)
        assertTrue(usbPlanRaw.reason.contains("RAW linear PCM"))

        val usbPlanFloat = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = 96000,
            sourceBitDepth = 32,
            decodedEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            deviceSampleRates = intArrayOf(48000, 96000),
            deviceEncodings = intArrayOf(
                AudioFormat.ENCODING_PCM_16BIT,
                AudioFormat.ENCODING_PCM_FLOAT
            ),
            isUsbDevice = true,
            isBluetoothDevice = false,
            apiLevel = 34,
            preferRawPcm = false
        )
        assertEquals(AudioFormat.ENCODING_PCM_FLOAT, usbPlanFloat.androidEncoding)

        val btPlan = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = 96000,
            sourceBitDepth = 24,
            decodedEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            deviceSampleRates = intArrayOf(44100, 48000),
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_PCM_24BIT_PACKED),
            isUsbDevice = false,
            isBluetoothDevice = true,
            apiLevel = 34,
            preferRawPcm = true
        )
        assertEquals(AudioFormat.ENCODING_PCM_16BIT, btPlan.androidEncoding)
    }

    @Test
    fun `widenLinearIntegerPcmLe performs lossless msb aligned integer zero extension`() {
        // Sample 0x1234 -> little-endian [0x34, 0x12]
        val src16 = byteArrayOf(0x34, 0x12, 0x00, 0x80.toByte())

        val out24 = CinencciMediaDecoder.widenLinearIntegerPcmLe(src16, src16.size, 16, 24)
        assertEquals(6, out24.size)
        assertEquals(0x00.toByte(), out24[0])
        assertEquals(0x34.toByte(), out24[1])
        assertEquals(0x12.toByte(), out24[2])
        assertEquals(0x00.toByte(), out24[3])
        assertEquals(0x00.toByte(), out24[4])
        assertEquals(0x80.toByte(), out24[5])

        val out32From16 = CinencciMediaDecoder.widenLinearIntegerPcmLe(src16, src16.size, 16, 32)
        assertEquals(8, out32From16.size)
        assertEquals(0x00.toByte(), out32From16[0])
        assertEquals(0x00.toByte(), out32From16[1])
        assertEquals(0x34.toByte(), out32From16[2])
        assertEquals(0x12.toByte(), out32From16[3])

        val src24 = byteArrayOf(0x56, 0x34, 0x12)
        val out32From24 = CinencciMediaDecoder.widenLinearIntegerPcmLe(src24, src24.size, 24, 32)
        assertEquals(4, out32From24.size)
        assertEquals(0x00.toByte(), out32From24[0])
        assertEquals(0x56.toByte(), out32From24[1])
        assertEquals(0x34.toByte(), out32From24[2])
        assertEquals(0x12.toByte(), out32From24[3])
    }

    @Test
    fun `settings screen renders raw pcm toggle inside direct audio purity and toggles state without oboe`() {
        var engineState by mutableStateOf(AudiophileSettings(isRawPcmEnabled = true))

        composeTestRule.setContent {
            CinencciTheme {
                SettingsScreen(
                    settings = engineState,
                    onOutputEngineChange = { engineState = engineState.copy(outputEngine = it) },
                    onToggleBitPerfect = { engineState = engineState.copy(isBitPerfectEnabled = it) },
                    onToggleRawPcm = { engineState = engineState.copy(isRawPcmEnabled = it) },
                    onToggleMmapExclusive = { engineState = engineState.copy(isMmapExclusiveEnabled = it) },
                    onToggleBypassDsp = { engineState = engineState.copy(bypassDeviceDsp = it) },
                    onToggleGapless = { engineState = engineState.copy(isGaplessEnabled = it) },
                    onLatencyProfileChange = { engineState = engineState.copy(latencyProfile = it) },
                    onToggleBypassVolume = { engineState = engineState.copy(bypassAndroidVolume = it) }
                )
            }
        }

        composeTestRule.onNodeWithText("DIRECT AUDIO PURITY & DSP BYPASS").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("RAW PCM").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("toggle_raw_pcm").performScrollTo().assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Oboe", substring = true, ignoreCase = true)
            .fetchSemanticsNodes().also { assertTrue("SettingsScreen must contain zero Oboe references", it.isEmpty()) }

        composeTestRule.onNodeWithTag("toggle_raw_pcm").performClick()
        composeTestRule.waitForIdle()
        assertFalse(engineState.isRawPcmEnabled)

        composeTestRule.onNodeWithTag("toggle_raw_pcm").performClick()
        composeTestRule.waitForIdle()
        assertTrue(engineState.isRawPcmEnabled)
    }

    @Test
    fun `now playing screen renders blurred glassmorphic playback controls container with interactive scrub bar`() {
        var isPlaying by mutableStateOf(false)
        var isShuffle by mutableStateOf(false)
        var repeatMode by mutableStateOf(PlaybackRepeatMode.REPEAT_OFF)
        var nextClicks = 0
        var prevClicks = 0
        var positionMs by mutableStateOf(45_000L)
        val seekHistory = mutableListOf<Long>()
        val track = Track(
            id = 88L,
            uri = "demo://88",
            filePath = "demo://88",
            title = "Clair de Lune",
            artist = "Claude Debussy",
            album = "Suite Bergamasque",
            durationMs = 300_000L,
            sampleRate = 96000,
            bitDepth = 24,
            bitrateKbps = 4608,
            format = "FLAC",
            fileSizeBytes = 12_000_000L,
            signatureHash = "h88"
        )

        composeTestRule.setContent {
            CinencciTheme {
                NowPlayingScreen(
                    currentTrack = track,
                    isPlaying = isPlaying,
                    positionMs = positionMs,
                    durationMs = 300_000L,
                    signalPath = SignalPathInfo(
                        sourceFormat = "FLAC",
                        sourceSpec = "96.0 kHz / 24-bit",
                        engineMode = "AudioTrack",
                        isBitPerfect = false,
                        dspBypassed = true,
                        audioFlingerBypassed = false,
                        outputTarget = "Device Speaker",
                        outputSpec = "48.0 kHz / 16-bit",
                        bufferLatencyMs = 10.6f,
                        dynamicRange = 14
                    ),
                    repeatMode = repeatMode,
                    isShuffle = isShuffle,
                    sleepTimerRemainingSec = null,
                    analogVolumeFraction = 1.0f,
                    analogVolumeDb = 0f,
                    onTogglePlayPause = { isPlaying = !isPlaying },
                    onSkipNext = { nextClicks++ },
                    onSkipPrevious = { prevClicks++ },
                    onSeek = { target ->
                        positionMs = target
                        seekHistory.add(target)
                    },
                    onToggleShuffle = { isShuffle = !isShuffle },
                    onCycleRepeatMode = { repeatMode = PlaybackRepeatMode.REPEAT_ALL },
                    onSetSleepTimer = {},
                    onSetSleepTimerEndOfTrack = {},
                    onSetAnalogVolume = {},
                    onOpenQueue = {},
                    onBackClick = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("playback_controls_container").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("playback_scrubber").performScrollTo().assertIsDisplayed()

        // Tap-to-seek near center (~50% of 300_000ms)
        composeTestRule.onNodeWithTag("playback_scrubber").performTouchInput {
            click(center)
        }
        composeTestRule.waitForIdle()
        assertTrue("Expected tap seek near midpoint", seekHistory.isNotEmpty())
        assertTrue("Expected tap seek > 100_000ms", seekHistory.last() in 100_000L..200_000L)

        // Horizontal drag scrub right toward end
        val beforeDrag = seekHistory.last()
        composeTestRule.onNodeWithTag("playback_scrubber").performTouchInput {
            swipeRight(startX = width * 0.25f, endX = width * 0.85f)
        }
        composeTestRule.waitForIdle()
        assertTrue("Expected horizontal drag scrub to update seek target", seekHistory.size >= 2)
        assertTrue("Expected drag seek to move forward", seekHistory.last() != beforeDrag)

        composeTestRule.onNodeWithTag("shuffle_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("previous_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("play_pause_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("next_button").performScrollTo().performClick()
        composeTestRule.onNodeWithTag("repeat_mode_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()

        assertTrue(isShuffle)
        assertTrue(isPlaying)
        assertEquals(1, prevClicks)
        assertEquals(1, nextClicks)
        assertEquals(PlaybackRepeatMode.REPEAT_ALL, repeatMode)
    }

    private fun buildMono16BitWav(sampleRate: Int, samples: ShortArray): ByteArray {
        val dataSize = samples.size * 2
        val totalSize = 36 + dataSize
        val out = ByteArrayOutputStream(44 + dataSize)
        fun writeStr(s: String) = out.write(s.toByteArray(Charsets.US_ASCII))
        fun writeIntLe(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
            out.write((v shr 16) and 0xFF)
            out.write((v shr 24) and 0xFF)
        }
        fun writeShortLe(v: Int) {
            out.write(v and 0xFF)
            out.write((v shr 8) and 0xFF)
        }
        writeStr("RIFF")
        writeIntLe(totalSize)
        writeStr("WAVE")
        writeStr("fmt ")
        writeIntLe(16)
        writeShortLe(1) // PCM
        writeShortLe(1) // Mono
        writeIntLe(sampleRate)
        writeIntLe(sampleRate * 2)
        writeShortLe(2)
        writeShortLe(16)
        writeStr("data")
        writeIntLe(dataSize)
        samples.forEach { writeShortLe(it.toInt()) }
        return out.toByteArray()
    }
}
