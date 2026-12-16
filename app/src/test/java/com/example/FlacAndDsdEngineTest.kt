package com.example

import android.content.Context
import android.media.AudioFormat
import android.os.Build
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.audio.engine.AppThemeMode
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.DsdPlaybackMode
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.SignalPathInfo
import com.example.audio.hal.DirectHalManager
import com.example.audio.nativeengine.NativeDecodeEngine
import com.example.audio.nativeengine.NativeUsbDacEngine
import com.example.audio.usb.UsbAudioDescriptorParser
import com.example.data.model.AudioFormatType
import com.example.data.model.LyricLine
import com.example.data.model.Track
import com.example.ui.components.SyncedLyricsOverlay
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.CinencciTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FlacAndDsdEngineTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `track and format models recognize DSF and DFF rates up to DSD512`() {
        assertEquals(AudioFormatType.DSF, AudioFormatType.fromFileName("/Music/01.dsf"))
        assertEquals(AudioFormatType.DFF, AudioFormatType.fromFileName("/Music/02.DFF"))
        assertEquals(AudioFormatType.FLAC, AudioFormatType.fromFileName("/Music/03.flac"))

        val dsd64 = sampleTrack(format = "DSF", sampleRate = 2_822_400, bitDepth = 1, path = "/Music/a.dsf")
        assertTrue(dsd64.isDsdFormat)
        assertEquals(64, dsd64.dsdMultiplier)
        assertEquals("DSD64", dsd64.audioBadgeLabel)
        assertEquals("1-bit", dsd64.bitDepthFormatted)
        assertEquals("2.82 MHz", dsd64.sampleRateFormatted)

        val dsd512 = sampleTrack(format = "DFF", sampleRate = 22_579_200, bitDepth = 1, path = "/Music/b.dff")
        assertTrue(dsd512.isDsdFormat)
        assertEquals(512, dsd512.dsdMultiplier)
        assertEquals("DSD512", dsd512.audioBadgeLabel)
    }

    @Test
    fun `hal planner selects Native DSD raw, DoP v1_1, and +6dB calibrated decimation accurately`() {
        val rawUsbPlan = DirectHalManager.planDsdOutput(
            dsdSampleRateHz = 2_822_400,
            dsdMultiplier = 64,
            preferredMode = DsdPlaybackMode.AUTO,
            outputEngine = OutputEngineType.USB_GENERIC_LIBUSB,
            isProcessingActive = false,
            isSoftwareVolumeUnity = true,
            usbSupportsRawDsd = true,
            usbRawDsdRatesHz = intArrayOf(88200, 176400),
            usbPcmRatesHz = intArrayOf(44100, 88200, 176400, 352800),
            usbMaxPcmBitDepth = 32,
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_32BIT),
            deviceSampleRatesHz = intArrayOf(176400),
            isBluetoothRoute = false,
            isUsbRoute = true,
            apiLevel = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(NativeDecodeEngine.DSD_MODE_NATIVE_U32, rawUsbPlan.andeDsdMode)
        assertEquals(NativeUsbDacEngine.USB_STREAM_NATIVE_DSD, rawUsbPlan.usbStreamMode)
        assertTrue(rawUsbPlan.isNativeDsd)
        assertTrue(rawUsbPlan.isPassthrough)

        val dopUsbPlan = DirectHalManager.planDsdOutput(
            dsdSampleRateHz = 2_822_400,
            dsdMultiplier = 64,
            preferredMode = DsdPlaybackMode.AUTO,
            outputEngine = OutputEngineType.USB_GENERIC_LIBUSB,
            isProcessingActive = false,
            isSoftwareVolumeUnity = true,
            usbSupportsRawDsd = false,
            usbRawDsdRatesHz = intArrayOf(),
            usbPcmRatesHz = intArrayOf(44100, 88200, 176400, 352800),
            usbMaxPcmBitDepth = 32,
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_32BIT),
            deviceSampleRatesHz = intArrayOf(176400),
            isBluetoothRoute = false,
            isUsbRoute = true,
            apiLevel = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(NativeDecodeEngine.DSD_MODE_DOP_32, dopUsbPlan.andeDsdMode)
        assertEquals(NativeUsbDacEngine.USB_STREAM_DOP, dopUsbPlan.usbStreamMode)
        assertEquals(176400, dopUsbPlan.targetSampleRateHz)
        assertTrue(dopUsbPlan.isDop)
        assertTrue(dopUsbPlan.isPassthrough)

        val dspFallbackPlan = DirectHalManager.planDsdOutput(
            dsdSampleRateHz = 2_822_400,
            dsdMultiplier = 64,
            preferredMode = DsdPlaybackMode.AUTO,
            outputEngine = OutputEngineType.USB_GENERIC_LIBUSB,
            isProcessingActive = true,
            isSoftwareVolumeUnity = true,
            usbSupportsRawDsd = true,
            usbRawDsdRatesHz = intArrayOf(88200),
            usbPcmRatesHz = intArrayOf(88200, 176400),
            usbMaxPcmBitDepth = 32,
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_32BIT),
            deviceSampleRatesHz = intArrayOf(176400),
            isBluetoothRoute = false,
            isUsbRoute = true,
            apiLevel = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(NativeDecodeEngine.DSD_MODE_PCM_DECIMATION, dspFallbackPlan.andeDsdMode)
        assertEquals(NativeUsbDacEngine.USB_STREAM_PCM, dspFallbackPlan.usbStreamMode)
        assertFalse(dspFallbackPlan.isPassthrough)
        assertTrue(dspFallbackPlan.signalLabel.contains("+6dB"))

        val btFallbackPlan = DirectHalManager.planDsdOutput(
            dsdSampleRateHz = 2_822_400,
            dsdMultiplier = 64,
            preferredMode = DsdPlaybackMode.NATIVE_DSD,
            outputEngine = OutputEngineType.BLUETOOTH_A2DP,
            isProcessingActive = false,
            isSoftwareVolumeUnity = true,
            usbSupportsRawDsd = false,
            usbRawDsdRatesHz = intArrayOf(),
            usbPcmRatesHz = intArrayOf(),
            usbMaxPcmBitDepth = 16,
            deviceEncodings = intArrayOf(AudioFormat.ENCODING_PCM_16BIT),
            deviceSampleRatesHz = intArrayOf(48000),
            isBluetoothRoute = true,
            isUsbRoute = false,
            apiLevel = Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        )
        assertEquals(NativeDecodeEngine.DSD_MODE_PCM_DECIMATION, btFallbackPlan.andeDsdMode)
        assertFalse(btFallbackPlan.isPassthrough)
    }

    @Test
    fun `uac2 descriptor parser detects 768kHz range and TYPE_I_RAW_DATA DSD endpoint`() {
        // 1 sub-range: 44100 .. 768000 (step 0 -> endpoints + standard rates)
        val rangeResp = byteArrayOf(
            0x01, 0x00, // wNumSubRanges = 1
            0x44, 0xAC.toByte(), 0x00, 0x00, // dMIN = 44100
            0x00, 0xB8.toByte(), 0x0B, 0x00, // dMAX = 768000
            0x00, 0x00, 0x00, 0x00 // dRES = 0
        )
        val parsedRates = UsbAudioDescriptorParser.parseUac2ClockRangeResponse(rangeResp)
        assertTrue(parsedRates.contains(44100))
        assertTrue(parsedRates.contains(768000))

        // Minimal UAC2 AudioStreaming interface (alt 1) with bmFormats containing BIT(2) = PCM8 and BIT(31) = TYPE_I_RAW_DATA
        val rawCfg = byteArrayOf(
            // Interface descriptor: bLength=9, bDescType=4, bIntfNum=1, bAlt=1, bNumEp=1, class=1 (Audio), subclass=2 (AS), protocol=0x20 (UAC2), iIntf=0
            0x09, 0x04, 0x01, 0x01, 0x01, 0x01, 0x02, 0x20, 0x00,
            // UAC2 AS_GENERAL: bLength=16, bDescType=0x24, subtype=0x01, terminalLink=1, bmControls=0, bFormatType=1, bmFormats=0x80000000 (RAW_DATA)
            0x10, 0x24, 0x01, 0x01, 0x00, 0x01, 0x00, 0x00, 0x00, 0x80.toByte(), 0x02, 0x00, 0x00, 0x00, 0x00, 0x00,
            // Endpoint descriptor: bLength=7, bDescType=5, bEndpointAddress=0x01, bmAttributes=0x05, wMaxPacketSize=1024, bInterval=1
            0x07, 0x05, 0x01, 0x05, 0x00, 0x04, 0x01
        )
        val caps = UsbAudioDescriptorParser.parseRawConfigurationDescriptors(rawCfg)
        assertTrue(caps.supportsDsdOrRawData)
        assertEquals("USB Audio Class 2.0 (UAC2)", caps.uacVersionLabel)
        assertEquals(1024, caps.maxIsoPacketBytes)
    }

    @Test
    fun `engine preferences store persists and restores DsdPlaybackMode cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val store = EnginePreferencesStore(context)
        DsdPlaybackMode.entries.forEach { mode ->
            val saved = AudiophileSettings(dsdPlaybackMode = mode)
            store.saveSettings(saved)
            assertEquals(mode, store.loadSettings().dsdPlaybackMode)
        }
    }

    @Test
    fun `lyrics overlay uses Auto Sync across non-MMAP routes without inline timestamps`() {
        val lyrics = listOf(
            LyricLine(0L, "First radiant line"),
            LyricLine(42_000L, "Second editorial line")
        )
        var seekMs = -1L

        composeTestRule.setContent {
            CinencciTheme(darkTheme = true, isMaterialYou = false) {
                val listState = rememberLazyListState()
                SyncedLyricsOverlay(
                    visible = true,
                    currentTrack = sampleTrack(format = "DSF", sampleRate = 2_822_400, bitDepth = 1, path = "/Music/a.dsf"),
                    lyricsList = lyrics,
                    activeLyricIndex = 0,
                    lyricsListState = listState,
                    signalPath = SignalPathInfo(
                        sourceFormat = "DSF (DSD64)",
                        sourceSpec = "2.82 MHz / 1-bit / 5644 kbps",
                        engineMode = "AudioTrack",
                        isBitPerfect = false,
                        dspBypassed = true,
                        audioFlingerBypassed = false,
                        isMmapExclusiveVerified = false,
                        outputTarget = "USB DAC",
                        outputSpec = "DoP v1.1 DSD64",
                        bufferLatencyMs = 24.0f,
                        effectiveOutputLatencyMs = 24
                    ),
                    autoMmapLatencyCompMs = 24L,
                    lyricsAutoMmapSyncEnabled = true,
                    lyricsManualOffsetMs = 0L,
                    lyricsFontSizeSp = 17f,
                    onToggleLyricsAutoMmapSync = {},
                    onAdjustLyricsOffsetMs = {},
                    onResetLyricsOffset = {},
                    onAdjustLyricsFontSizeSp = {},
                    onResetLyricsFontSize = {},
                    onSeek = { seekMs = it },
                    onDismiss = {}
                )
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lyrics_sync_toggle_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Auto Sync (-24ms)").assertIsDisplayed()
        composeTestRule.onNodeWithText("Auto MMAP", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("lyrics_timestamp_0", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithTag("lyrics_timestamp_1", useUnmergedTree = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("0:42").assertDoesNotExist()

        composeTestRule.onNodeWithTag("lyrics_line_1").performClick()
        composeTestRule.waitForIdle()
        assertEquals(42_000L, seekMs)
    }

    @Test
    fun `settings screen renders DSD playback options and forbids chip or third-party decoder names`() {
        var selectedMode: DsdPlaybackMode? = null
        composeTestRule.setContent {
            CinencciTheme(darkTheme = true) {
                Box(modifier = Modifier.size(width = 412.dp, height = 892.dp)) {
                    SettingsScreen(
                        settings = AudiophileSettings(themeMode = AppThemeMode.DARK, dsdPlaybackMode = DsdPlaybackMode.AUTO),
                        onOutputEngineChange = {},
                        onToggleBitPerfect = {},
                        onToggleMmapExclusive = {},
                        onToggleBypassDsp = {},
                        onToggleGapless = {},
                        onDsdPlaybackModeChange = { selectedMode = it },
                        onLatencyProfileChange = {},
                        onToggleBypassVolume = {}
                    )
                }
            }
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("DSD PLAYBACK ENGINE (DSF / DFF)").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("dsd_mode_option_dop").performScrollTo().assertIsDisplayed().performClick()
        composeTestRule.waitForIdle()
        assertEquals(DsdPlaybackMode.DOP, selectedMode)

        composeTestRule.onNodeWithText("KT02H20", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("Symphonia", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("libFLAC", substring = true).assertDoesNotExist()
        composeTestRule.onNodeWithText("FFmpeg", substring = true).assertDoesNotExist()
    }

    private fun sampleTrack(format: String, sampleRate: Int, bitDepth: Int, path: String) = Track(
        id = 101L,
        uri = "content://cinencci/track/101",
        filePath = path,
        title = "Reference Master",
        artist = "Session Trio",
        album = "Studio Direct",
        durationMs = 240_000L,
        sampleRate = sampleRate,
        bitDepth = bitDepth,
        bitrateKbps = 5644,
        format = format,
        fileSizeBytes = 128_000_000L,
        signatureHash = "dsd_test_hash_$format"
    )
}
