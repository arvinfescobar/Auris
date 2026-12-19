package com.example

import android.app.Application
import android.content.Context
import android.media.AudioFormat
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.audio.dsp.WsolaTimeStretcher
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.TransferEngineMode
import com.example.audio.hal.DirectHalManager
import com.example.audio.usb.GenericDriverDiagnostics
import com.example.data.scanner.ColdBootAutoScanPlanner
import com.example.ui.MainViewModel
import com.example.ui.ScanProgressState
import com.example.ui.components.AudioEngineeringGlossaryCatalog
import com.example.ui.components.MediaScanDialog
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CinencciTheme
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CinencciThreeUpdatesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("cinencci_preferences", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences("cinencci_preferences", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun coldBootAutoScanDefaultsOffExcludesInternalDownloadsAndNeverRunsOnResumeOrEmptyTargets() {
        assertEquals(
            "Auto-Scan Selected Folders on Startup excluding the 'Downloads' folder of the Internal Storage",
            ColdBootAutoScanPlanner.AUTO_SCAN_SETTING_LABEL
        )

        // Internal storage Downloads variants (paths + subpaths + SAF URIs) are strictly excluded
        assertTrue(ColdBootAutoScanPlanner.isInternalStorageDownloadsPath("/storage/emulated/0/Download"))
        assertTrue(ColdBootAutoScanPlanner.isInternalStorageDownloadsPath("/storage/emulated/0/Downloads/FLAC"))
        assertTrue(ColdBootAutoScanPlanner.isInternalStorageDownloadsPath("/sdcard/Download/"))
        assertFalse(ColdBootAutoScanPlanner.isInternalStorageDownloadsPath("/storage/emulated/0/Music"))
        // External SD card Downloads folder is NOT Internal Storage Downloads
        assertFalse(ColdBootAutoScanPlanner.isInternalStorageDownloadsPath("/storage/1234-5678/Download"))

        assertTrue(
            ColdBootAutoScanPlanner.isInternalStorageDownloadsSafUri(
                "content://com.android.externalstorage.documents/tree/primary%3ADownload"
            )
        )
        assertTrue(
            ColdBootAutoScanPlanner.isInternalStorageDownloadsSafUri(
                "content://com.android.externalstorage.documents/tree/primary%3ADownloads%2FHiRes"
            )
        )
        assertTrue(
            ColdBootAutoScanPlanner.isInternalStorageDownloadsSafUri(
                "content://com.android.providers.downloads.documents/tree/downloads"
            )
        )
        assertFalse(
            ColdBootAutoScanPlanner.isInternalStorageDownloadsSafUri(
                "content://com.android.externalstorage.documents/tree/primary%3AMusic"
            )
        )

        val filtered = ColdBootAutoScanPlanner.filterSelectedTargetsExcludingInternalDownloads(
            selectedLocalFolders = listOf(
                "/storage/emulated/0/Download",
                "/storage/emulated/0/Download/Albums",
                "/storage/emulated/0/Music",
                "/storage/1234-5678/Music"
            ),
            selectedSafTreeUris = listOf(
                "content://com.android.externalstorage.documents/tree/primary%3ADownload",
                "content://com.android.externalstorage.documents/tree/1234-5678%3AMusic"
            )
        )
        assertEquals(listOf("/storage/emulated/0/Music", "/storage/1234-5678/Music"), filtered.localFolders)
        assertEquals(listOf("content://com.android.externalstorage.documents/tree/1234-5678%3AMusic"), filtered.safTreeUris)

        // Strict gating rules: Off -> false, Resume (hasEvaluatedColdBoot=true) -> false, Empty targets -> false
        assertFalse(
            ColdBootAutoScanPlanner.shouldTriggerColdBootScan(
                toggleEnabled = false,
                hasEvaluatedColdBoot = false,
                targets = filtered
            )
        )
        assertFalse(
            ColdBootAutoScanPlanner.shouldTriggerColdBootScan(
                toggleEnabled = true,
                hasEvaluatedColdBoot = true,
                targets = filtered
            )
        )
        assertFalse(
            ColdBootAutoScanPlanner.shouldTriggerColdBootScan(
                toggleEnabled = true,
                hasEvaluatedColdBoot = false,
                targets = ColdBootAutoScanPlanner.FilteredScanTargets(emptyList(), emptyList())
            )
        )
        assertTrue(
            ColdBootAutoScanPlanner.shouldTriggerColdBootScan(
                toggleEnabled = true,
                hasEvaluatedColdBoot = false,
                targets = filtered
            )
        )

        // Fresh MainViewModel defaults auto-scan strictly to Off (false) and persists user changes
        val vm = MainViewModel(context as Application)
        assertFalse(vm.autoScanSelectedFoldersOnStartup.value)
        vm.setAutoScanSelectedFoldersOnStartup(true)
        assertTrue(vm.autoScanSelectedFoldersOnStartup.value)
        assertTrue(
            context.getSharedPreferences("cinencci_preferences", Context.MODE_PRIVATE)
                .getBoolean("auto_scan_selected_folders_on_startup", false)
        )
    }

    @Test
    fun cinencciSoundPreservesTrueA440PitchSurpassesAfeThdPlusNAndOmitsA432OrChronosonicFromGlossary() {
        val sr = 48000
        val inputFrames = 24000 // 0.50s stereo 440 Hz reference tone
        val input = FloatArray(inputFrames * 2) { i ->
            val f = i / 2
            (0.45 * sin(2.0 * PI * 440.0 * f / sr)).toFloat()
        }

        // Standard playback with WsolaTimeStretcher at 1.0x pitchScale preserves A440
        val stretcher = WsolaTimeStretcher()
        val out = stretcher.processStereoFloats(
            input = input,
            sampleCount = input.size,
            sampleRateHz = sr,
            speed = 1.0f,
            pitchLock = true,
            pitchScale = 1.0f
        ) + stretcher.flush(sr, speed = 1.0f, pitchLock = true, pitchScale = 1.0f)

        val mid = extractMonoMidFrames(out, startFrame = 4000, count = 12000)
        val p440 = goertzelPower(mid, sr, 440.0)
        val p432 = goertzelPower(mid, sr, 432.0)
        assertTrue("Expected true A440 Hz peak instead of A432 ($p440 vs $p432)", p440 > p432 * 4.0)

        // Redesigned 64-bit CinencciSoundProcessor surpasses original AFE 0.00025% THD+N target
        val thdMeasurement = com.example.audio.dsp.CinencciSoundProcessor.measureThdPlusN(sampleRateHz = sr)
        assertTrue(
            "Expected CinencciSound 64-bit DSP THD+N <= 0.00010% (surpassing 0.00025% AFE), got ${thdMeasurement.thdPlusNPercent}%",
            thdMeasurement.thdPlusNPercent <= 0.00010
        )

        // Glossary UI constraint: NO mention of A432Hz or Chronosonic in Glossary
        for (entry in AudioEngineeringGlossaryCatalog.entries) {
            val combined = "${entry.term} ${entry.conciseDefinition} ${entry.technicalExplanation} ${entry.relationToCinencci}"
            assertFalse(
                "Glossary entry '${entry.id}' must not mention 432Hz tuning",
                combined.contains("432")
            )
            assertFalse(
                "Glossary entry '${entry.id}' must not mention Chronosonic",
                combined.contains("Chronosonic", ignoreCase = true)
            )
        }
    }

    @Test
    fun genericUsbSupports768kHz32BitBackendAndUsesCleanUiDescriptionWithoutSpecs() {
        val plan768 = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = 768000,
            sourceBitDepth = 32,
            decodedEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            deviceSampleRates = intArrayOf(44100, 48000, 96000, 192000, 384000, 768000),
            deviceEncodings = intArrayOf(
                AudioFormat.ENCODING_PCM_16BIT,
                AudioFormat.ENCODING_PCM_24BIT_PACKED,
                AudioFormat.ENCODING_PCM_32BIT
            ),
            halNativeRate = 48000,
            isUsbDevice = true,
            preferRawPcm = true
        )
        assertEquals(768000, plan768.sampleRateHz)
        assertEquals(32, plan768.bitDepth)
        assertEquals(AudioFormat.ENCODING_PCM_32BIT, plan768.androidEncoding)
        assertFalse(plan768.sampleRateConverted)
        assertFalse(plan768.bitDepthReduced)

        val dma768 = DirectHalManager.computeAdaptiveDmaPlan(
            baseProfile = LatencyProfile.AUDIOPHILE_SAFE,
            isAdaptiveEnabled = true,
            outputEngine = OutputEngineType.USB_GENERIC_LIBUSB,
            transferEngineMode = TransferEngineMode.DIRECT_HAL,
            isMmapExclusiveEnabled = false,
            isUsbDevice = true,
            isBluetoothDevice = false,
            isWiredAnalog = false,
            sampleRateHz = 768000,
            bitDepth = 32,
            isHeavyDspActive = false,
            nativeBurstFrames = 192
        )
        assertTrue(dma768.effectiveTargetFrames >= 16384)

        val expectedDescription =
            "Generic USB Driver via libusb if your device doesn't support Native USB Bit-Perfect."
        assertEquals(expectedDescription, OutputEngineType.USB_GENERIC_LIBUSB.subtitle)
        assertEquals(expectedDescription, context.getString(R.string.transport_generic_libusb_subtitle))
        assertEquals(expectedDescription, GenericDriverDiagnostics().statusMessage)
        assertFalse(expectedDescription.contains("768"))
        assertFalse(expectedDescription.contains("384"))
        assertFalse(expectedDescription.contains("32-bit", ignoreCase = true))

        // Render SettingsScreen and MediaScanDialog to verify UI controls & exact copy
        var autoScanToggled = false
        var selectedEngine = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                SettingsScreen(
                    settings = AudiophileSettings(outputEngine = selectedEngine),
                    autoScanSelectedFoldersOnStartup = autoScanToggled,
                    onToggleAutoScanSelectedFoldersOnStartup = { autoScanToggled = it },
                    onOutputEngineChange = { selectedEngine = it },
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
        composeTestRule.onNodeWithTag("auto_scan_startup_switch").performScrollTo().assertIsOff().performClick()
        assertTrue(autoScanToggled)

        composeTestRule.onNodeWithTag("engine_usb_generic_libusb").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithText("Generic Driver (libusb Bit-Perfect)").assertIsDisplayed()
        val transportEntry = com.example.ui.components.AudioEngineeringGlossaryCatalog.entries
            .first { it.id == "audio_transport_transfer_engine" }
        assertTrue(transportEntry.technicalExplanation.contains("libusb", ignoreCase = true))
    }

    @Test
    fun mediaScanDialogSelectFoldersHasAutoScanSwitchDefaultingOff() {
        var dialogAutoScan = false
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                MediaScanDialog(
                    scanProgress = ScanProgressState(),
                    scanBannerText = null,
                    autoScanOnStartupEnabled = dialogAutoScan,
                    onToggleAutoScanOnStartup = { dialogAutoScan = it },
                    onStartScan = { _, _ -> },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Select Folders").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("media_scan_auto_scan_startup_switch").performScrollTo().assertIsOff().performClick()
        assertTrue(dialogAutoScan)
    }

    private fun extractMonoMidFrames(interleavedStereo: FloatArray, startFrame: Int, count: Int): FloatArray {
        val totalFrames = interleavedStereo.size / 2
        val safeStart = startFrame.coerceIn(0, (totalFrames - 1).coerceAtLeast(0))
        val safeCount = count.coerceAtMost((totalFrames - safeStart).coerceAtLeast(0))
        return FloatArray(safeCount) { idx ->
            val pos = (safeStart + idx) * 2
            0.5f * (interleavedStereo[pos] + interleavedStereo[pos + 1])
        }
    }

    private fun goertzelPower(samples: FloatArray, sampleRate: Int, targetFreqHz: Double): Double {
        if (samples.isEmpty()) return 0.0
        val omega = 2.0 * PI * targetFreqHz / sampleRate.toDouble()
        val coeff = 2.0 * cos(omega)
        var sPrev = 0.0
        var sPrev2 = 0.0
        for (x in samples) {
            val s = x.toDouble() + coeff * sPrev - sPrev2
            sPrev2 = sPrev
            sPrev = s
        }
        return sPrev2 * sPrev2 + sPrev * sPrev - coeff * sPrev * sPrev2
    }
}
