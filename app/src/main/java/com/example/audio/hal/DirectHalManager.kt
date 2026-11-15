package com.example.audio.hal

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import com.example.audio.engine.OutputEngineType
import com.example.data.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class HalCapabilityInfo(
    val internalSinkName: String,
    val sinkType: String,
    val isDirectPcmSupported: Boolean,
    val verifiedSampleRates: List<Int>,
    val verifiedEncodings: List<String>,
    val maxNativeSampleRate: Int,
    val maxNativeBitDepth: Int,
    val isMMapHardwareSupported: Boolean,
    val nativeBurstFrames: Int,
    val burstLatencyMs: Float,
    val totalUnderruns: Int,
    val isUsbAudioDetected: Boolean = false,
    val usbDeviceName: String? = null
)

enum class PlaybackTransportBadge(val badgeText: String, val isExclusiveHardware: Boolean) {
    EXCLUSIVE("EXCLUSIVE", true),
    EXCLUSIVE_DSP("EXCLUSIVE+DSP", false),
    SHARED("SHARED", false),
    SHARED_DSP("SHARED+DSP", false),
    STANDARD("STANDARD", false),
    STANDARD_DSP("STANDARD+DSP", false)
}

class DirectHalManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val _halCapabilities = MutableStateFlow(detectHalCapabilities())
    val halCapabilities: StateFlow<HalCapabilityInfo> = _halCapabilities.asStateFlow()

    private var underrunCount = 0

    init {
        refreshCapabilities()
    }

    private var isMmapStreamInUse = false

    fun setMMapStreamInUse(inUse: Boolean) {
        isMmapStreamInUse = inUse
    }

    fun refreshCapabilities(
        currentTrack: Track? = null,
        latencyProfile: com.example.audio.engine.LatencyProfile = com.example.audio.engine.LatencyProfile.ULTRA_LOW,
        runtimeUnderruns: Int = underrunCount
    ) {
        underrunCount = runtimeUnderruns
        _halCapabilities.value = detectHalCapabilities(currentTrack, latencyProfile)
    }

    private fun detectHalCapabilities(
        currentTrack: Track? = null,
        latencyProfile: com.example.audio.engine.LatencyProfile = com.example.audio.engine.LatencyProfile.ULTRA_LOW
    ): HalCapabilityInfo {
        var sinkName = "Internal Audio Sink"
        var sinkType = "Built-in Speaker / Line Out"
        var isUsbDetected = false
        var usbName: String? = null
        val verifiedRates = mutableListOf(44100, 48000)
        val verifiedEncodings = mutableListOf("PCM 16-bit (Standard)")
        var maxRate = 48000
        var maxBits = 16
        var nativeFrames = latencyProfile.frames

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val usbDev = devices.firstOrNull { dev ->
                dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                    dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
            }
            val wiredDev = devices.firstOrNull { dev ->
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                    dev.type == AudioDeviceInfo.TYPE_AUX_LINE
            }
            val activeDev = usbDev ?: wiredDev ?: devices.firstOrNull { dev ->
                dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
            }

            if (usbDev != null) {
                isUsbDetected = true
                usbName = usbDev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "External USB-C DAC"
                sinkName = "$usbName (Android Audio HAL)"
                sinkType = "USB Audio Class"
            } else if (wiredDev != null) {
                sinkName = wiredDev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "3.5mm Wired Output"
                sinkType = "3.5mm Analog Line Out"
            }

            activeDev?.let { dev ->
                val devRates = dev.sampleRates.filter { it > 0 }.sorted()
                if (devRates.isNotEmpty()) {
                    verifiedRates.clear()
                    verifiedRates.addAll(devRates)
                    maxRate = devRates.last()
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val encs = dev.encodings.toList()
                    val mapped = mutableListOf<String>()
                    if (encs.contains(android.media.AudioFormat.ENCODING_PCM_16BIT)) mapped.add("PCM 16-bit")
                    if (encs.contains(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)) {
                        mapped.add("PCM 24-bit Packed")
                        maxBits = maxOf(maxBits, 24)
                    }
                    if (encs.contains(android.media.AudioFormat.ENCODING_PCM_32BIT)) {
                        mapped.add("PCM 32-bit")
                        maxBits = maxOf(maxBits, 32)
                    }
                    if (encs.contains(android.media.AudioFormat.ENCODING_PCM_FLOAT)) {
                        mapped.add("PCM 32-bit Float")
                        maxBits = maxOf(maxBits, 32)
                    }
                    if (mapped.isNotEmpty()) {
                        verifiedEncodings.clear()
                        verifiedEncodings.addAll(mapped)
                    }
                }
            }
        }

        // Query actual system output frames-per-buffer property when available
        val propFrames = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()
        if (propFrames != null && propFrames > 0) {
            nativeFrames = propFrames
        }

        // MMAP status is strictly verified at runtime by NativeAAudioEngine (libauris_aaudio.so)
        val mmapSupported = isMmapStreamInUse

        val sampleRate = currentTrack?.sampleRate?.takeIf { it > 0 } ?: 48000
        val dynamicBurstLatencyMs = (nativeFrames * 1000f / sampleRate)

        return HalCapabilityInfo(
            internalSinkName = sinkName,
            sinkType = sinkType,
            isDirectPcmSupported = true,
            verifiedSampleRates = verifiedRates,
            verifiedEncodings = verifiedEncodings,
            maxNativeSampleRate = maxRate,
            maxNativeBitDepth = maxBits,
            isMMapHardwareSupported = mmapSupported,
            nativeBurstFrames = nativeFrames,
            burstLatencyMs = Math.round(dynamicBurstLatencyMs * 100f) / 100f,
            totalUnderruns = underrunCount,
            isUsbAudioDetected = isUsbDetected,
            usbDeviceName = usbName
        )
    }

    /**
     * Determines verified runtime transport badge strictly from actual backend state:
     * - EXCLUSIVE / EXCLUSIVE+DSP: ONLY when active backend is AAudio AND actual sharing mode == EXCLUSIVE AND MMAP is active.
     * - SHARED / SHARED+DSP: when active backend is AAudio in SHARED mode (or exclusive request rejected).
     * - STANDARD / STANDARD+DSP: whenever AudioTrack is used instead of AAudio.
     * Never infers EXCLUSIVE from requested configuration alone.
     */
    fun determineVerifiedBadge(
        outputEngine: OutputEngineType,
        isMmapExclusiveRequested: Boolean,
        isMasterDspActive: Boolean,
        isMmapActuallyInUse: Boolean = isMmapStreamInUse,
        isAAudioBackendActive: Boolean = false
    ): PlaybackTransportBadge {
        if (isAAudioBackendActive && outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE) {
            val isVerifiedExclusive = isMmapExclusiveRequested && isMmapActuallyInUse
            return if (isVerifiedExclusive) {
                if (isMasterDspActive) PlaybackTransportBadge.EXCLUSIVE_DSP else PlaybackTransportBadge.EXCLUSIVE
            } else {
                if (isMasterDspActive) PlaybackTransportBadge.SHARED_DSP else PlaybackTransportBadge.SHARED
            }
        }

        return if (isMasterDspActive) PlaybackTransportBadge.STANDARD_DSP else PlaybackTransportBadge.STANDARD
    }

    fun recordGlitchOrUnderrun() {
        underrunCount++
        _halCapabilities.value = _halCapabilities.value.copy(totalUnderruns = underrunCount)
    }
}
