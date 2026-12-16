package com.example

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.test.core.app.ApplicationProvider
import com.example.audio.decoder.CinencciMediaDecoder
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.PlaybackLifecycleState
import com.example.audio.engine.TransferEngineMode
import com.example.audio.hal.DirectHalManager
import com.example.audio.service.CinencciPlaybackService
import com.example.audio.usb.UsbAudioManager
import com.example.audio.usb.UsbBitPerfectStatus
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UsbGenericDriverTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @After
    fun tearDown() {
        context.getSharedPreferences(EnginePreferencesStore.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    @Test
    fun allFiveTransportsAndGenericHwVolumePersistAcrossRestarts() {
        val store = EnginePreferencesStore(context)
        val defaults = store.loadSettings()
        assertEquals(OutputEngineType.AAUDIO_MMAP_EXCLUSIVE, defaults.outputEngine)
        assertEquals(5, OutputEngineType.entries.size)

        for (engine in OutputEngineType.entries) {
            val saved = defaults.copy(
                outputEngine = engine,
                isGenericUsbHardwareVolumeEnabled = (engine == OutputEngineType.USB_GENERIC_LIBUSB)
            )
            store.saveSettings(saved)
            val reloaded = EnginePreferencesStore(context).loadSettings()
            assertEquals(engine, reloaded.outputEngine)
            assertEquals(
                engine == OutputEngineType.USB_GENERIC_LIBUSB,
                reloaded.isGenericUsbHardwareVolumeEnabled
            )
        }
    }

    @Test
    fun usbStatusLabelsAndBadgesNeverConflateWithExclusive() {
        val halManager = DirectHalManager(context)
        for (status in UsbBitPerfectStatus.entries) {
            assertFalse(
                "Status label ${status.label} must not contain EXCLUSIVE",
                status.label.contains("EXCLUSIVE", ignoreCase = true)
            )
            val badge = halManager.badgeForUsbStatus(status)
            assertFalse(
                "Badge text ${badge.badgeText} must not contain EXCLUSIVE",
                badge.badgeText.contains("EXCLUSIVE", ignoreCase = true)
            )
        }
        assertEquals("LIBUSB BIT-PERFECT", UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT.label)
        assertEquals("USB GENERIC + DSP", UsbBitPerfectStatus.USB_GENERIC_DSP.label)
        assertEquals("USB PERMISSION REQUIRED", UsbBitPerfectStatus.USB_GENERIC_PERMISSION_NEEDED.label)
    }

    @Test
    fun adaptiveDmaPlanScalesSafelyAcrossBluetoothNativeUsbAndLibusb384k() {
        val btPlan = DirectHalManager.computeAdaptiveDmaPlan(
            baseProfile = LatencyProfile.LOW,
            isAdaptiveEnabled = true,
            outputEngine = OutputEngineType.BLUETOOTH_A2DP,
            transferEngineMode = TransferEngineMode.DIRECT_HAL,
            isMmapExclusiveEnabled = false,
            isUsbDevice = false,
            isBluetoothDevice = true,
            isWiredAnalog = false,
            sampleRateHz = 48000,
            bitDepth = 16,
            isHeavyDspActive = false,
            nativeBurstFrames = 192
        )
        assertTrue(btPlan.effectiveTargetFrames >= 2048)

        val nativeUsbPlan = DirectHalManager.computeAdaptiveDmaPlan(
            baseProfile = LatencyProfile.AUDIOPHILE_SAFE,
            isAdaptiveEnabled = true,
            outputEngine = OutputEngineType.USB_DAC_NATIVE,
            transferEngineMode = TransferEngineMode.DIRECT_HAL,
            isMmapExclusiveEnabled = false,
            isUsbDevice = true,
            isBluetoothDevice = false,
            isWiredAnalog = false,
            sampleRateHz = 192000,
            bitDepth = 24,
            isHeavyDspActive = false,
            nativeBurstFrames = 192
        )
        assertTrue(nativeUsbPlan.effectiveTargetFrames >= 4096)

        val libusb384Plan = DirectHalManager.computeAdaptiveDmaPlan(
            baseProfile = LatencyProfile.AUDIOPHILE_SAFE,
            isAdaptiveEnabled = true,
            outputEngine = OutputEngineType.USB_GENERIC_LIBUSB,
            transferEngineMode = TransferEngineMode.DIRECT_HAL,
            isMmapExclusiveEnabled = false,
            isUsbDevice = true,
            isBluetoothDevice = false,
            isWiredAnalog = false,
            sampleRateHz = 384000,
            bitDepth = 32,
            isHeavyDspActive = false,
            nativeBurstFrames = 192
        )
        assertTrue(libusb384Plan.effectiveTargetFrames >= 8192)
    }

    @Test
    fun usbBitPerfectEvaluationAndPcm32PackingBehaveTruthfully() {
        val disconnected = UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = false,
            apiLevel = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            hasBitPerfectMixerConfig = false,
            isStreamActive = false,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = false,
            listenerConfirmedBitPerfect = false,
            frameworkPreferredConfirmedBitPerfect = false,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = true
        )
        assertEquals(UsbBitPerfectStatus.USB_DISCONNECTED, disconnected.status)

        val verifiedNative = UsbAudioManager.evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = Build.VERSION_CODES.UPSIDE_DOWN_CAKE,
            hasBitPerfectMixerConfig = true,
            isStreamActive = true,
            isPlaybackRequestedBitPerfect = true,
            isUsbRouted = true,
            listenerConfirmedBitPerfect = true,
            frameworkPreferredConfirmedBitPerfect = true,
            isDspBypassed = true,
            isSoftwareVolumeBypassed = true,
            requestedMixerBehavior = "BIT_PERFECT",
            actualMixerBehavior = "BIT_PERFECT"
        )
        assertEquals(UsbBitPerfectStatus.USB_BIT_PERFECT, verifiedNative.status)

        val floats = floatArrayOf(0.0f, 1.0f, -1.0f)
        val out32 = ByteArray(12)
        val written = CinencciMediaDecoder.packFloatsToPcm32Le(floats, 3, out32)
        assertEquals(12, written)
        // Sample 0 = 0x00000000
        assertEquals(0, out32[0].toInt() or out32[1].toInt() or out32[2].toInt() or out32[3].toInt())
        // Sample 1 = +2147483647 (LE: FF FF FF 7F)
        assertEquals(0xFF.toByte(), out32[4])
        assertEquals(0x7F.toByte(), out32[7])

        // Lossless 16-bit -> 24-bit widening places LSB at byte 0 = 0 and preserves upper 16 bits
        val pcm16 = byteArrayOf(0x34, 0x12)
        val widened24 = CinencciMediaDecoder.widenLinearIntegerPcmLe(pcm16, 2, 16, 24)
        assertArrayEquals(byteArrayOf(0x00, 0x34, 0x12), widened24)
    }

    @Test
    fun playbackServiceEnsuresChannelAndLifecycleWakeLockPolicy() {
        CinencciPlaybackService.updateNotification(
            context = context,
            track = null,
            isPlaying = true,
            positionMs = 1500L,
            durationMs = 180_000L,
            transportBadge = "LIBUSB BIT-PERFECT",
            lifecycleState = PlaybackLifecycleState.PLAYING
        )
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(nm.getNotificationChannel(CinencciPlaybackService.CHANNEL_ID))

        assertTrue(PlaybackLifecycleState.PLAYING.isWakeLockRequired)
        assertTrue(PlaybackLifecycleState.STARTING.isWakeLockRequired)
        assertTrue(PlaybackLifecycleState.RECOVERING.isWakeLockRequired)
        assertFalse(PlaybackLifecycleState.PAUSED.isWakeLockRequired)
        assertFalse(PlaybackLifecycleState.STOPPED.isWakeLockRequired)
        assertFalse(PlaybackLifecycleState.IDLE.isWakeLockRequired)
        assertFalse(PlaybackLifecycleState.ERROR.isWakeLockRequired)

        val engine = AudioEngine(context)
        assertFalse(engine.shouldIgnoreBecomingNoisyBroadcast())
        engine.release()
    }
}
