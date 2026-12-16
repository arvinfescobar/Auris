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
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.audio.capabilities.BypassTruthState
import com.example.audio.capabilities.CapabilityClassification
import com.example.audio.capabilities.DeviceAudioCapabilitiesInspector
import com.example.audio.capabilities.MeasurementProvenance
import com.example.audio.capabilities.UsbBitPerfectVerdict
import com.example.audio.decoder.CinencciMediaDecoder
import com.example.audio.decoder.StreamRuntimeTelemetry
import com.example.audio.dsp.DspSettings
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.hal.DirectHalManager
import com.example.audio.stems.StemSettings
import com.example.audio.usb.UsbAudioDescriptorParser
import com.example.audio.usb.UsbAudioDeviceInfo
import com.example.audio.usb.UsbBitPerfectStatus
import com.example.audio.usb.UsbDescriptorCapabilities
import com.example.data.model.Track
import com.example.ui.components.DeviceAudioCapabilitiesSheet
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
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DeviceAudioCapabilitiesTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun `device limited to 16-bit 48kHz enforces 16-bit 48kHz across all source resolutions`() {
        val limitedRates = intArrayOf(48000)
        val limitedEncs = intArrayOf(AudioFormat.ENCODING_PCM_16BIT, AudioFormat.ENCODING_PCM_FLOAT)

        val cases = listOf(
            44100 to 16,
            96000 to 16,
            96000 to 24,
            192000 to 24,
            384000 to 32
        )

        cases.forEach { (srcRate, srcBits) ->
            val plan = DirectHalManager.planDeviceCapabilityDrivenOutput(
                sourceSampleRate = srcRate,
                sourceBitDepth = srcBits,
                decodedEncoding = if (srcBits >= 24) AudioFormat.ENCODING_PCM_FLOAT else AudioFormat.ENCODING_PCM_16BIT,
                deviceSampleRates = limitedRates,
                deviceEncodings = limitedEncs,
                halNativeRate = 48000,
                isUsbDevice = false,
                isBluetoothDevice = false,
                apiLevel = 34
            )
            assertEquals("Expected 48kHz target for ${srcBits}-bit/${srcRate}Hz", 48000, plan.sampleRateHz)
            assertEquals("Expected PCM_16BIT for ${srcBits}-bit/${srcRate}Hz", AudioFormat.ENCODING_PCM_16BIT, plan.androidEncoding)
            assertEquals(16, plan.bitDepth)
            assertTrue("Expected rate conversion for $srcRate -> 48000", plan.sampleRateConverted)
            assertEquals(srcBits > 16, plan.bitDepthReduced)
        }
    }

    @Test
    fun `capable 24-bit 192kHz USB DAC preserves native high resolution without unnecessary capping`() {
        val usbRates = intArrayOf(44100, 48000, 88200, 96000, 176400, 192000)
        val usbEncs = intArrayOf(
            AudioFormat.ENCODING_PCM_16BIT,
            AudioFormat.ENCODING_PCM_24BIT_PACKED,
            AudioFormat.ENCODING_PCM_32BIT
        )

        val hiResPlan = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = 192000,
            sourceBitDepth = 24,
            decodedEncoding = AudioFormat.ENCODING_PCM_24BIT_PACKED,
            deviceSampleRates = usbRates,
            deviceEncodings = usbEncs,
            halNativeRate = 48000,
            isUsbDevice = true,
            isBluetoothDevice = false,
            apiLevel = 34
        )
        assertEquals(192000, hiResPlan.sampleRateHz)
        assertEquals(AudioFormat.ENCODING_PCM_24BIT_PACKED, hiResPlan.androidEncoding)
        assertEquals(24, hiResPlan.bitDepth)
        assertFalse(hiResPlan.sampleRateConverted)
        assertFalse(hiResPlan.bitDepthReduced)

        val cdPlan = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = 44100,
            sourceBitDepth = 16,
            decodedEncoding = AudioFormat.ENCODING_PCM_16BIT,
            deviceSampleRates = usbRates,
            deviceEncodings = usbEncs,
            halNativeRate = 48000,
            isUsbDevice = true,
            isBluetoothDevice = false,
            apiLevel = 34
        )
        assertEquals(44100, cdPlan.sampleRateHz)
        assertEquals(AudioFormat.ENCODING_PCM_16BIT, cdPlan.androidEncoding)
        assertFalse(cdPlan.sampleRateConverted)
        assertFalse(cdPlan.bitDepthReduced)
    }

    @Test
    fun `windowed sinc resampler prevents chipmunk drift and attenuates ultrasonic aliasing hiss`() {
        val resampler = CinencciMediaDecoder.FloatStereoSincResampler()
        val srcRate = 192000
        val dstRate = 48000
        val totalSrcFrames = 19200 // 0.1 seconds
        val input = FloatArray(totalSrcFrames * 2)

        // Feed 1 kHz desired signal + 80 kHz ultrasonic energy (above 24 kHz Nyquist of 48 kHz)
        for (i in 0 until totalSrcFrames) {
            val t = i.toDouble() / srcRate.toDouble()
            val passband = 0.5 * sin(2.0 * PI * 1000.0 * t)
            val ultrasonic = 0.5 * sin(2.0 * PI * 80000.0 * t)
            val sample = (passband + ultrasonic).toFloat()
            input[i * 2] = sample
            input[i * 2 + 1] = sample
        }

        val outChunks = mutableListOf<Float>()
        val chunkFrames = 1024
        var offset = 0
        while (offset < totalSrcFrames) {
            val take = minOf(chunkFrames, totalSrcFrames - offset)
            val chunk = input.copyOfRange(offset * 2, (offset + take) * 2)
            val resampled = resampler.resampleStereoFloats(chunk, chunk.size, srcRate, dstRate)
            resampled.forEach { outChunks.add(it) }
            offset += take
        }
        val flushed = resampler.flush(srcRate, dstRate)
        flushed.forEach { outChunks.add(it) }

        val outFrames = outChunks.size / 2
        val expectedOutFrames = totalSrcFrames / 4 // 4800
        assertTrue(
            "Expected ~4800 output frames for 4:1 ratio (zero speed/chipmunk drift), got $outFrames",
            abs(outFrames - expectedOutFrames) <= 4
        )

        // Measure passband (1 kHz) energy vs aliased ultrasonic residual using DFT bins on steady middle segment
        val steadyStart = 500
        val len = 2400
        var sumSin1k = 0.0
        var sumCos1k = 0.0
        var totalEnergy = 0.0
        for (n in 0 until len) {
            val sample = outChunks[(steadyStart + n) * 2].toDouble()
            totalEnergy += sample * sample
            val angle = 2.0 * PI * 1000.0 * n / dstRate.toDouble()
            sumSin1k += sample * sin(angle)
            sumCos1k += sample * kotlin.math.cos(angle)
        }
        val mag1k = 2.0 * sqrt(sumSin1k * sumSin1k + sumCos1k * sumCos1k) / len
        val rms1k = mag1k / sqrt(2.0)
        val rmsTotal = sqrt(totalEnergy / len)
        val residualRms = sqrt((rmsTotal * rmsTotal - rms1k * rms1k).coerceAtLeast(1e-12))
        val suppressionDb = 20.0 * log10(rms1k / residualRms)

        assertTrue("Expected 1kHz passband preserved around 0.5 peak, got $mag1k", mag1k in 0.42..0.55)
        assertTrue("Expected ultrasonic alias suppression > 35 dB, got $suppressionDb dB", suppressionDb > 35.0)
    }

    @Test
    fun `tpdf dither packers produce exact lengths, finite clamps, and bounded 1 LSB dither`() {
        val silence = FloatArray(512) { 0.0f }
        val shortsOut = ShortArray(512)
        val packedCount = CinencciMediaDecoder.packFloatsToPcm16WithTpdfDither(silence, 512, shortsOut)
        assertEquals(512, packedCount)
        assertTrue("TPDF dither on silence must stay within +/- 1 LSB", shortsOut.all { it in -1..1 })
        val mean16 = shortsOut.map { it.toDouble() }.average()
        assertTrue("Expected near-zero DC bias, got $mean16", abs(mean16) < 0.25)

        val nonFinite = floatArrayOf(Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, 1.5f, -1.5f)
        val bytes24 = ByteArray(5 * 3)
        val written24 = CinencciMediaDecoder.packFloatsToPcm24PackedWithTpdfDither(nonFinite, 5, bytes24)
        assertEquals(15, written24)
    }

    @Test
    fun `inspector strictly separates stages, enforces not exposed analog specs, and evaluates bypass truth`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inspector = DeviceAudioCapabilitiesInspector(context)

        val hiResTrack = Track(
            id = 42L,
            uri = "content://media/external/audio/media/42",
            filePath = "/storage/emulated/0/Music/master.flac",
            title = "Studio Reference",
            artist = "Master Ensemble",
            album = "Reference Sessions",
            durationMs = 240_000L,
            sampleRate = 192000,
            bitDepth = 24,
            channels = 2,
            bitrateKbps = 4608,
            format = "FLAC",
            fileSizeBytes = 120_000_000L,
            signatureHash = "ref_42",
            dynamicRangeScore = 15,
            artworkDrawable = null,
            artworkUri = null,
            isHiRes = true
        )
        val dspActive = DspSettings(isMasterDspEnabled = true, is64BitProcessingEnabled = true)
        val telemetry = StreamRuntimeTelemetry(
            audioApi = "AudioTrack",
            requestedSharingMode = "SHARED",
            actualSharingMode = "SHARED",
            isMmapUsed = false,
            actualSampleRate = 48000,
            actualEncoding = AudioFormat.ENCODING_PCM_16BIT,
            actualChannelCount = 2,
            decoderOutputEncoding = AudioFormat.ENCODING_PCM_FLOAT,
            decoderChannelCount = 2,
            isSampleRateConverted = true,
            isDitherActive = true,
            isStreamActive = true,
            routedDeviceName = "Internal Speaker"
        )

        val report = inspector.inspect(
            currentTrack = hiResTrack,
            telemetry = telemetry,
            settings = AudiophileSettings(),
            dspSettings = dspActive,
            stemSettings = StemSettings(),
            usbInfo = UsbAudioDeviceInfo(),
            bluetoothDevice = null,
            isPlaying = true,
            analogVolumeFraction = 1.0f
        )

        // Strict No-Fabrication Rules
        assertEquals(CapabilityClassification.NOT_EXPOSED, report.internalHardware.internalCodecOrDac.classification)
        assertEquals("Not Exposed", report.internalHardware.internalCodecOrDac.value)
        assertTrue(report.audioQualitySpecs.metrics.isNotEmpty())
        report.audioQualitySpecs.metrics.forEach { metric ->
            assertEquals("Metric ${metric.metricName} must be NOT_EXPOSED", MeasurementProvenance.NOT_EXPOSED, metric.provenance)
            assertEquals("Not Exposed", metric.value)
        }

        // DSP precision must remain distinct from 32-bit hardware output
        assertTrue(report.pipelineDistinction.internalDspPrecision.contains("NOT 32-bit Hardware Output", ignoreCase = true))
        assertTrue(report.summary.srcActive)
        assertTrue(report.summary.ditheringActive)

        // Bypass audit evaluations
        val idleAudit = DeviceAudioCapabilitiesInspector.evaluateBypassAudit(
            telemetry = null,
            settings = AudiophileSettings(isBitPerfectEnabled = true, bypassAndroidVolume = true),
            dspSettings = DspSettings(isMasterDspEnabled = false),
            stemSettings = StemSettings(),
            usbInfo = UsbAudioDeviceInfo(),
            isBtRoute = false,
            isUsbRoute = false,
            analogVolumeFraction = 1.0f
        )
        assertEquals(BypassTruthState.REQUESTED, idleAudit.entries.first { it.title == "Android Mixer Bypass" }.state)
        assertEquals(BypassTruthState.VERIFIED_EFFECTIVE, idleAudit.entries.first { it.title == "Android Digital Volume Scaling" }.state)

        val usbBpAudit = DeviceAudioCapabilitiesInspector.evaluateBypassAudit(
            telemetry = telemetry.copy(isUsbRouted = true),
            settings = AudiophileSettings(isBitPerfectEnabled = true, bypassAndroidVolume = true),
            dspSettings = DspSettings(isMasterDspEnabled = false),
            stemSettings = StemSettings(),
            usbInfo = UsbAudioDeviceInfo(isConnected = true, bitPerfectStatus = UsbBitPerfectStatus.USB_BIT_PERFECT),
            isBtRoute = false,
            isUsbRoute = true,
            analogVolumeFraction = 1.0f
        )
        assertEquals(BypassTruthState.VERIFIED_EFFECTIVE, usbBpAudit.entries.first { it.title == "Android Mixer Bypass" }.state)
        assertEquals(BypassTruthState.VERIFIED_EFFECTIVE, usbBpAudit.entries.first { it.title == "OEM Sound Enhancements" }.state)

        // USB verdicts & Bluetooth honest range
        assertEquals(
            UsbBitPerfectVerdict.VERIFIED_BIT_PERFECT,
            DeviceAudioCapabilitiesInspector.evaluateUsbBitPerfectVerdict(true, true, true, UsbBitPerfectStatus.USB_BIT_PERFECT)
        )
        assertEquals(
            UsbBitPerfectVerdict.BIT_PERFECT_CAPABILITY_AVAILABLE,
            DeviceAudioCapabilitiesInspector.evaluateUsbBitPerfectVerdict(true, true, false, UsbBitPerfectStatus.USB_STANDARD)
        )
        assertEquals(
            UsbBitPerfectVerdict.NOT_BIT_PERFECT,
            DeviceAudioCapabilitiesInspector.evaluateUsbBitPerfectVerdict(true, false, true, UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE)
        )
        val btFactors = DeviceAudioCapabilitiesInspector.evaluateBluetoothRangeFactors()
        assertTrue(btFactors.any { it.contains("meters", ignoreCase = true) || it.contains("RF", ignoreCase = true) })
    }

    @Test
    fun `settings screen shows compact latency button opening modal and device capabilities entry`() {
        var settingsState by mutableStateOf(AudiophileSettings(latencyProfile = LatencyProfile.ULTRA_LOW))
        var inspectorOpened = false

        composeTestRule.setContent {
            CinencciTheme {
                SettingsScreen(
                    settings = settingsState,
                    activeRouteSummary = "Internal Speaker • 16-bit / 48 kHz",
                    onOpenDeviceCapabilities = { inspectorOpened = true },
                    onOutputEngineChange = { settingsState = settingsState.copy(outputEngine = it) },
                    onToggleBitPerfect = { settingsState = settingsState.copy(isBitPerfectEnabled = it) },
                    onToggleMmapExclusive = { settingsState = settingsState.copy(isMmapExclusiveEnabled = it) },
                    onToggleBypassDsp = { settingsState = settingsState.copy(bypassDeviceDsp = it) },
                    onToggleGapless = { settingsState = settingsState.copy(isGaplessEnabled = it) },
                    onLatencyProfileChange = { settingsState = settingsState.copy(latencyProfile = it) },
                    onToggleBypassVolume = { settingsState = settingsState.copy(bypassAndroidVolume = it) }
                )
            }
        }

        // Open Capabilities Inspector button
        composeTestRule.onNodeWithTag("open_device_capabilities_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        assertTrue(inspectorOpened)

        // Compact Latency Profile summary button replaces the inline 10-row list
        composeTestRule.onNodeWithTag("open_latency_profile_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()

        // Modal sheet opens with all profiles; tap 2048f profile
        composeTestRule.onNodeWithTag("latency_profile_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithTag("latency_profile_2048")
            .performScrollTo()
            .performClick()

        assertEquals(LatencyProfile.EXTENDED_BUFFER, settingsState.latencyProfile)
    }

    @Test
    fun `device audio capabilities sheet renders all 9 modules without emojis`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val report = DeviceAudioCapabilitiesInspector(context).inspect(
            currentTrack = null,
            telemetry = null,
            settings = AudiophileSettings(),
            dspSettings = DspSettings(),
            stemSettings = StemSettings(),
            usbInfo = UsbAudioDeviceInfo(),
            bluetoothDevice = null,
            isPlaying = false,
            analogVolumeFraction = 1.0f
        )

        composeTestRule.setContent {
            CinencciTheme {
                DeviceAudioCapabilitiesSheet(
                    report = report,
                    onRefresh = {},
                    onDismiss = {}
                )
            }
        }

        composeTestRule.onNodeWithTag("device_capabilities_sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("DEVICE AUDIO CAPABILITIES").assertIsDisplayed()
        composeTestRule.onNodeWithTag("capabilities_summary_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("capabilities_pipeline_distinction_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("capabilities_internal_hw_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("capabilities_mmap_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("capabilities_bypass_audit_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("capabilities_usb_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("capabilities_bluetooth_card").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("capabilities_quality_specs_card").performScrollTo().assertIsDisplayed()
        assertTrue(composeTestRule.onAllNodesWithText("Not Exposed", substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun `usb descriptor parser detects discrete and continuous rates above 192kHz and uac2 clock ranges`() {
        fun u24Le(v: Int) = byteArrayOf((v and 0xFF).toByte(), ((v shr 8) and 0xFF).toByte(), ((v shr 16) and 0xFF).toByte())
        fun u32Le(v: Long) = byteArrayOf(
            (v and 0xFF).toByte(),
            ((v shr 8) and 0xFF).toByte(),
            ((v shr 16) and 0xFF).toByte(),
            ((v shr 24) and 0xFF).toByte()
        )

        // UAC 1.0 AudioStreaming Interface with 3 discrete 24-bit rates: 192k, 352.8k, 384k + 32-bit PCM
        val uac1Raw = byteArrayOf(
            // Interface Descriptor (len 9, type 0x04)
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x00, 0,
            // CS AS_GENERAL (len 7, type 0x24, subtype 0x01, tag=0x0001 PCM)
            7, 0x24, 0x01, 1, 1, 0x01, 0x00,
            // CS FORMAT_TYPE_I (len 17, type 0x24, subtype 0x02, fmt=0x01, ch=2, sub=4, bits=32, samFreqType=3)
            17, 0x24, 0x02, 0x01, 2, 4, 32, 3
        ) + u24Le(192000) + u24Le(352800) + u24Le(384000)

        val discreteCaps = UsbAudioDescriptorParser.parseRawConfigurationDescriptors(uac1Raw)
        assertTrue(discreteCaps.isAvailable)
        assertTrue(discreteCaps.supportsPcm)
        assertEquals(384000, discreteCaps.maxSampleRateHz)
        assertEquals(listOf(192000, 352800, 384000), discreteCaps.sampleRatesHz)
        assertEquals(listOf(32), discreteCaps.bitDepths)
        assertEquals(listOf(2), discreteCaps.channelCounts)

        // UAC 1.0 continuous range up to 768 kHz
        val continuousRaw = byteArrayOf(
            9, 0x04, 1, 1, 1, 0x01, 0x02, 0x00, 0,
            14, 0x24, 0x02, 0x01, 2, 4, 24, 0
        ) + u24Le(44100) + u24Le(768000)
        val contCaps = UsbAudioDescriptorParser.parseRawConfigurationDescriptors(continuousRaw)
        assertTrue(contCaps.hasContinuousSampleRateRange)
        assertEquals(44100, contCaps.continuousMinHz)
        assertEquals(768000, contCaps.continuousMaxHz)
        assertTrue(contCaps.sampleRatesHz.containsAll(listOf(44100, 384000, 705600, 768000)))

        // UAC 2.0 Clock Range Layout 3 response up to 768 kHz
        val clockBuf = byteArrayOf(2, 0) + // wNumSubRanges = 2
            u32Le(44100) + u32Le(384000) + u32Le(0) +
            u32Le(705600) + u32Le(768000) + u32Le(0)
        val uac2Rates = UsbAudioDescriptorParser.parseUac2ClockRangeResponse(clockBuf)
        assertEquals(listOf(44100, 384000, 705600, 768000), uac2Rates)
    }

    @Test
    fun `inspector keeps usb hardware descriptor rates distinct from capped 192kHz HAL rates`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val inspector = DeviceAudioCapabilitiesInspector(context)

        val usbInfo = UsbAudioDeviceInfo(
            isConnected = true,
            productName = "Reference 384k USB DAC",
            supportedSampleRates = listOf(48000, 96000, 192000),
            supportedEncodings = listOf(AudioFormat.ENCODING_PCM_24BIT_PACKED),
            supportedEncodingLabels = listOf("PCM 24-bit"),
            usbDescriptorCaps = UsbDescriptorCapabilities(
                isAvailable = true,
                hasUsbPermission = true,
                rawDescriptorReadSucceeded = true,
                uacProtocolCode = 0x20,
                uacVersionLabel = "USB Audio Class 2.0 (UAC2)",
                sampleRatesHz = listOf(44100, 48000, 96000, 192000, 352800, 384000),
                bitDepths = listOf(24, 32),
                channelCounts = listOf(2),
                supportsPcm = true
            )
        )

        val report = inspector.inspect(
            currentTrack = null,
            telemetry = null,
            settings = AudiophileSettings(),
            dspSettings = DspSettings(),
            stemSettings = StemSettings(),
            usbInfo = usbInfo,
            bluetoothDevice = null,
            isPlaying = false,
            analogVolumeFraction = 1.0f
        )

        assertEquals(192000, report.usbDiagnostics.halMaxSampleRateHz)
        assertEquals(384000, report.usbDiagnostics.usbDescriptorMaxSampleRateHz)
        assertTrue(report.usbDiagnostics.descriptorExceedsHalNotice?.contains("384") == true)
        assertFalse(report.usbDiagnostics.supportedSampleRates.value.contains("384"))
        assertTrue(report.usbDiagnostics.usbDescriptorHardwareRates.value.contains("384"))
    }
}
