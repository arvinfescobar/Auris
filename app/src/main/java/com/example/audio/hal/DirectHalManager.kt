package com.example.audio.hal

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import com.example.audio.engine.DsdPlaybackMode
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.TransferEngineMode
import com.example.audio.nativeengine.NativeAAudioEngine
import com.example.audio.nativeengine.NativeDecodeEngine
import com.example.audio.nativeengine.NativeUsbDacEngine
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

data class AdaptiveDmaBufferPlan(
    val effectiveTargetFrames: Int,
    val aaudioBurstMultiplier: Int,
    val audioTrackMultiplier: Int,
    val requestedPerformanceModeLabel: String,
    val aaudioPerformanceModeInt: Int,
    val audioTrackPerformanceModeInt: Int,
    val isAdaptiveApplied: Boolean,
    val summary: String
)

enum class PlaybackTransportBadge(val badgeText: String, val isExclusiveHardware: Boolean) {
    EXCLUSIVE("EXCLUSIVE", true),
    EXCLUSIVE_DSP("EXCLUSIVE+DSP", false),
    SHARED("SHARED", false),
    SHARED_DSP("SHARED+DSP", false),
    STANDARD("STANDARD", false),
    STANDARD_DSP("STANDARD+DSP", false),
    USB_BIT_PERFECT("USB BIT-PERFECT", false),
    USB_STANDARD("USB STANDARD", false),
    USB_BIT_PERFECT_UNAVAILABLE("USB BIT-PERFECT UNAVAILABLE", false),
    USB_BIT_PERFECT_FALLBACK("USB BIT-PERFECT FALLBACK", false),
    USB_GENERIC_BIT_PERFECT("LIBUSB BIT-PERFECT", false),
    USB_GENERIC_DSP("USB GENERIC+DSP", false)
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
                val encs = dev.encodings.toList()
                val mapped = mutableListOf<String>()
                if (encs.contains(android.media.AudioFormat.ENCODING_PCM_16BIT)) mapped.add("PCM 16-bit")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    if (encs.contains(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)) {
                        mapped.add("PCM 24-bit Packed")
                        maxBits = maxOf(maxBits, 24)
                    }
                    if (encs.contains(android.media.AudioFormat.ENCODING_PCM_32BIT)) {
                        mapped.add("PCM 32-bit")
                        maxBits = maxOf(maxBits, 32)
                    }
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

        // Query actual system output frames-per-buffer property when available
        val propFrames = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull()
        if (propFrames != null && propFrames > 0) {
            nativeFrames = propFrames
        }

        // Direct PCM passthrough is supported only when MMAP/AAudio or verified high-res/native HAL match is present
        val mmapSupported = isMmapStreamInUse
        val directPcmSupported = mmapSupported || maxBits >= 24 || maxRate > 48000 || isUsbDetected

        val sampleRate = currentTrack?.sampleRate?.takeIf { it > 0 } ?: 48000
        val dynamicBurstLatencyMs = (nativeFrames * 1000f / sampleRate)

        return HalCapabilityInfo(
            internalSinkName = sinkName,
            sinkType = sinkType,
            isDirectPcmSupported = directPcmSupported,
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

    fun badgeForUsbStatus(status: com.example.audio.usb.UsbBitPerfectStatus): PlaybackTransportBadge {
        return when (status) {
            com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT -> PlaybackTransportBadge.USB_BIT_PERFECT
            com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE -> PlaybackTransportBadge.USB_BIT_PERFECT_UNAVAILABLE
            com.example.audio.usb.UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK -> PlaybackTransportBadge.USB_BIT_PERFECT_FALLBACK
            com.example.audio.usb.UsbBitPerfectStatus.USB_STANDARD -> PlaybackTransportBadge.USB_STANDARD
            com.example.audio.usb.UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT -> PlaybackTransportBadge.USB_GENERIC_BIT_PERFECT
            com.example.audio.usb.UsbBitPerfectStatus.USB_GENERIC_DSP -> PlaybackTransportBadge.USB_GENERIC_DSP
            com.example.audio.usb.UsbBitPerfectStatus.USB_GENERIC_PERMISSION_NEEDED -> PlaybackTransportBadge.USB_STANDARD
            com.example.audio.usb.UsbBitPerfectStatus.USB_DISCONNECTED -> PlaybackTransportBadge.STANDARD
        }
    }

    fun recordGlitchOrUnderrun() {
        underrunCount++
        _halCapabilities.value = _halCapabilities.value.copy(totalUnderruns = underrunCount)
    }

    data class DsdOutputPlan(
        val andeDsdMode: Int,
        val usbStreamMode: Int,
        val targetSampleRateHz: Int,
        val targetAndroidEncoding: Int,
        val isPassthrough: Boolean,
        val isDop: Boolean,
        val isNativeDsd: Boolean,
        val aaudioSilenceMode: Int,
        val signalLabel: String,
        val reason: String
    )

    companion object {
        fun isLinearIntegerEncoding(
            encoding: Int,
            apiLevel: Int = Build.VERSION.SDK_INT
        ): Boolean {
            return encoding == android.media.AudioFormat.ENCODING_PCM_16BIT ||
                encoding == android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                (apiLevel >= Build.VERSION_CODES.S &&
                    encoding == android.media.AudioFormat.ENCODING_PCM_32BIT)
        }

        /**
         * Determines whether requesting PERFORMANCE_MODE_LOW_LATENCY (Android AudioFlinger FAST / RAW
         * output thread) is safe and beneficial for clean linear PCM playback without forcing sample rate
         * conversion on hi-res (> 48 kHz) or non-native-rate USB DAC hardware paths.
         */
        @JvmStatic
        fun shouldRequestRawLowLatencyTrack(
            isRawPcmEnabled: Boolean,
            isBluetoothDevice: Boolean,
            isUsbDevice: Boolean,
            targetSampleRateHz: Int,
            halNativeRateHz: Int = 48000
        ): Boolean {
            if (!isRawPcmEnabled || isBluetoothDevice) return false
            if (targetSampleRateHz <= 0 || targetSampleRateHz > 48000) return false
            val effectiveNativeRate = if (halNativeRateHz > 0) halNativeRateHz else 48000
            return targetSampleRateHz == effectiveNativeRate
        }

        /**
         * Matches the audio track's bit depth against the active sink's actual supported
         * PCM encodings (e.g., 24-bit/32-bit USB DAC vs 16-bit internal phone hardware).
         */
        fun selectBestOutputEncodingForDevice(
            sourceBitDepth: Int,
            decodedEncoding: Int,
            deviceEncodings: IntArray,
            isUsbDevice: Boolean = false,
            apiLevel: Int = Build.VERSION.SDK_INT,
            preferRawPcm: Boolean = true
        ): Int {
            val decodedBits = when {
                decodedEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                apiLevel >= Build.VERSION_CODES.S &&
                    decodedEncoding == android.media.AudioFormat.ENCODING_PCM_32BIT -> 32
                apiLevel >= Build.VERSION_CODES.S &&
                    decodedEncoding == android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                decodedEncoding == android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                else -> 16
            }
            val effectiveBits = if (sourceBitDepth > 0) sourceBitDepth else decodedBits

            // Empty encodings list means Android lets apps attempt arbitrary/default PCM formats
            if (deviceEncodings.isEmpty()) {
                return when {
                    effectiveBits >= 32 && apiLevel >= Build.VERSION_CODES.S &&
                        (isUsbDevice || preferRawPcm || decodedEncoding == android.media.AudioFormat.ENCODING_PCM_32BIT) ->
                        android.media.AudioFormat.ENCODING_PCM_32BIT
                    effectiveBits == 24 && isUsbDevice && apiLevel >= Build.VERSION_CODES.S ->
                        android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED
                    effectiveBits >= 24 && apiLevel >= Build.VERSION_CODES.O ->
                        android.media.AudioFormat.ENCODING_PCM_FLOAT
                    else -> android.media.AudioFormat.ENCODING_PCM_16BIT
                }
            }

            val supported = deviceEncodings.toSet()

            if (effectiveBits <= 16) {
                if (supported.contains(android.media.AudioFormat.ENCODING_PCM_16BIT)) {
                    return android.media.AudioFormat.ENCODING_PCM_16BIT
                }
                if (preferRawPcm) {
                    if (apiLevel >= Build.VERSION_CODES.S && supported.contains(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)) {
                        return android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED
                    }
                    if (apiLevel >= Build.VERSION_CODES.S && supported.contains(android.media.AudioFormat.ENCODING_PCM_32BIT)) {
                        return android.media.AudioFormat.ENCODING_PCM_32BIT
                    }
                }
            }

            val priority = when {
                effectiveBits >= 32 && !preferRawPcm && !isUsbDevice && decodedEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT -> buildList {
                    add(android.media.AudioFormat.ENCODING_PCM_FLOAT)
                    if (apiLevel >= Build.VERSION_CODES.S) {
                        add(android.media.AudioFormat.ENCODING_PCM_32BIT)
                        add(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    }
                    add(android.media.AudioFormat.ENCODING_PCM_16BIT)
                }
                effectiveBits >= 32 -> buildList {
                    if (apiLevel >= Build.VERSION_CODES.S) {
                        add(android.media.AudioFormat.ENCODING_PCM_32BIT)
                    }
                    if (preferRawPcm && apiLevel >= Build.VERSION_CODES.S) {
                        add(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    }
                    add(android.media.AudioFormat.ENCODING_PCM_FLOAT)
                    if (!preferRawPcm && apiLevel >= Build.VERSION_CODES.S) {
                        add(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    }
                    add(android.media.AudioFormat.ENCODING_PCM_16BIT)
                }
                else -> buildList {
                    // 24-bit source: match exact 24-bit first, then 32-bit integer container, then float, else 16-bit
                    if (apiLevel >= Build.VERSION_CODES.S) {
                        add(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED)
                        add(android.media.AudioFormat.ENCODING_PCM_32BIT)
                    }
                    add(android.media.AudioFormat.ENCODING_PCM_FLOAT)
                    add(android.media.AudioFormat.ENCODING_PCM_16BIT)
                }
            }

            return priority.firstOrNull { supported.contains(it) }
                ?: android.media.AudioFormat.ENCODING_PCM_16BIT
        }

        fun selectBestSampleRateForDevice(
            requestedRate: Int,
            deviceRates: IntArray
        ): Int {
            val valid = deviceRates.filter { it > 0 }.sorted()
            if (valid.isEmpty()) return requestedRate.coerceIn(8000, 768000)
            if (valid.contains(requestedRate)) return requestedRate
            return valid.firstOrNull { it >= requestedRate } ?: valid.last()
        }

        /**
         * Source-Match Playback encoding: preserves source bit depth directly
         * (e.g., 24-bit/32-bit stays high-res via PCM_24BIT_PACKED, PCM_32BIT, or PCM_FLOAT)
         * rather than clamping down to the device's default 16-bit HAL format.
         */
        fun selectSourceMatchedEncoding(
            sourceBitDepth: Int,
            decodedEncoding: Int,
            apiLevel: Int = Build.VERSION.SDK_INT
        ): Int {
            val effectiveBits = maxOf(
                sourceBitDepth,
                when {
                    decodedEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                    apiLevel >= Build.VERSION_CODES.S &&
                        decodedEncoding == android.media.AudioFormat.ENCODING_PCM_32BIT -> 32
                    apiLevel >= Build.VERSION_CODES.S &&
                        decodedEncoding == android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                    else -> 16
                }
            )
            return when {
                effectiveBits <= 16 -> android.media.AudioFormat.ENCODING_PCM_16BIT
                apiLevel >= Build.VERSION_CODES.S &&
                    decodedEncoding == android.media.AudioFormat.ENCODING_PCM_32BIT ->
                    android.media.AudioFormat.ENCODING_PCM_32BIT
                apiLevel >= Build.VERSION_CODES.S &&
                    decodedEncoding == android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED ->
                    android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED
                apiLevel >= Build.VERSION_CODES.O ->
                    // PCM_FLOAT carries exact 24-bit mantissa precision and works across
                    // AAudio EXCLUSIVE/SHARED and AudioTrack even on 16-bit/48kHz HALs.
                    android.media.AudioFormat.ENCODING_PCM_FLOAT
                else -> android.media.AudioFormat.ENCODING_PCM_16BIT
            }
        }

        /**
         * Source-Match Playback sample rate: requests the source file's exact sample rate
         * as-is instead of clamping down to the HAL's default 48kHz mixer rate.
         */
        fun selectSourceMatchedSampleRate(sourceRate: Int): Int {
            return if (sourceRate > 0) sourceRate.coerceIn(8000, 768000) else 48000
        }

        data class DeviceOutputTargetPlan(
            val sampleRateHz: Int,
            val androidEncoding: Int,
            val bitDepth: Int,
            val sampleRateConverted: Boolean,
            val bitDepthReduced: Boolean,
            val reason: String
        )

        /**
         * Plans the final hardware-safe PCM output configuration driven strictly by the
         * active output device's verified capabilities—NOT blindly forcing unsupported
         * source resolutions onto limited hardware, and NOT capping capable DACs.
         */
        @JvmStatic
        fun planDeviceCapabilityDrivenOutput(
            sourceSampleRate: Int,
            sourceBitDepth: Int,
            decodedEncoding: Int,
            deviceSampleRates: IntArray,
            deviceEncodings: IntArray,
            halNativeRate: Int = 48000,
            isUsbDevice: Boolean = false,
            isBluetoothDevice: Boolean = false,
            apiLevel: Int = Build.VERSION.SDK_INT,
            preferRawPcm: Boolean = true
        ): DeviceOutputTargetPlan {
            val safeSrcRate = if (sourceSampleRate > 0) sourceSampleRate.coerceIn(8000, 768000) else 48000
            val decodedBits = when {
                decodedEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                apiLevel >= Build.VERSION_CODES.S &&
                    decodedEncoding == android.media.AudioFormat.ENCODING_PCM_32BIT -> 32
                apiLevel >= Build.VERSION_CODES.S &&
                    decodedEncoding == android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                decodedEncoding == android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                else -> 16
            }
            val safeSrcBits = if (sourceBitDepth > 0) sourceBitDepth.coerceIn(16, 32) else decodedBits

            val validRates = deviceSampleRates.filter { it > 0 }.distinct().sorted().toIntArray()
            val targetRate = when {
                validRates.isNotEmpty() -> selectBestSampleRateForDevice(safeSrcRate, validRates)
                isUsbDevice -> safeSrcRate.coerceIn(8000, 768000)
                else -> halNativeRate.coerceIn(44100, 48000)
            }

            val validEncs = deviceEncodings.filter { it != 0 }.distinct().toIntArray()
            val targetEncoding = when {
                isBluetoothDevice -> android.media.AudioFormat.ENCODING_PCM_16BIT
                isUsbDevice -> selectBestOutputEncodingForDevice(
                    sourceBitDepth = safeSrcBits,
                    decodedEncoding = decodedEncoding,
                    deviceEncodings = validEncs,
                    isUsbDevice = true,
                    apiLevel = apiLevel,
                    preferRawPcm = preferRawPcm
                )
                validEncs.isEmpty() -> android.media.AudioFormat.ENCODING_PCM_16BIT
                else -> {
                    // Internal / wired route: use true hardware integer depth when supported (24/32-bit);
                    // never treat AudioFlinger's software PCM_FLOAT mixer input as a 32-bit hardware DAC output.
                    val hasIntHiRes = (apiLevel >= Build.VERSION_CODES.S &&
                        (validEncs.contains(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED) ||
                            validEncs.contains(android.media.AudioFormat.ENCODING_PCM_32BIT)))
                    if (safeSrcBits > 16 && hasIntHiRes) {
                        selectBestOutputEncodingForDevice(
                            sourceBitDepth = safeSrcBits,
                            decodedEncoding = decodedEncoding,
                            deviceEncodings = validEncs.filter { it != android.media.AudioFormat.ENCODING_PCM_FLOAT }.toIntArray(),
                            isUsbDevice = false,
                            apiLevel = apiLevel,
                            preferRawPcm = preferRawPcm
                        )
                    } else if (validEncs.contains(android.media.AudioFormat.ENCODING_PCM_16BIT)) {
                        android.media.AudioFormat.ENCODING_PCM_16BIT
                    } else if (preferRawPcm && validEncs.any { isLinearIntegerEncoding(it, apiLevel) }) {
                        selectBestOutputEncodingForDevice(
                            sourceBitDepth = safeSrcBits,
                            decodedEncoding = decodedEncoding,
                            deviceEncodings = validEncs.filter { isLinearIntegerEncoding(it, apiLevel) }.toIntArray(),
                            isUsbDevice = false,
                            apiLevel = apiLevel,
                            preferRawPcm = true
                        )
                    } else {
                        selectBestOutputEncodingForDevice(
                            sourceBitDepth = safeSrcBits,
                            decodedEncoding = decodedEncoding,
                            deviceEncodings = validEncs,
                            isUsbDevice = false,
                            apiLevel = apiLevel,
                            preferRawPcm = preferRawPcm
                        )
                    }
                }
            }

            val targetBits = when {
                targetEncoding == android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                apiLevel >= Build.VERSION_CODES.S &&
                    targetEncoding == android.media.AudioFormat.ENCODING_PCM_32BIT -> 32
                targetEncoding == android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                else -> 16
            }

            val rateConverted = targetRate != safeSrcRate
            val depthReduced = safeSrcBits > targetBits
            val reason = buildString {
                if (rateConverted) {
                    append("SRC ${safeSrcRate}Hz -> ${targetRate}Hz (device capability)")
                } else {
                    append("Native ${targetRate}Hz match")
                }
                if (depthReduced) {
                    append(" • TPDF dither ${safeSrcBits}bit -> ${targetBits}bit")
                } else if (preferRawPcm && !isBluetoothDevice && isLinearIntegerEncoding(targetEncoding, apiLevel)) {
                    append(" • ${targetBits}-bit RAW linear PCM")
                } else {
                    append(" • ${targetBits}-bit matched")
                }
            }

            return DeviceOutputTargetPlan(
                sampleRateHz = targetRate,
                androidEncoding = targetEncoding,
                bitDepth = targetBits,
                sampleRateConverted = rateConverted,
                bitDepthReduced = depthReduced,
                reason = reason
            )
        }

        /**
         * Computes the optimal DMA ring buffer size and performance mode from:
         * - User baseline LatencyProfile & Adaptive DMA toggle
         * - Active playback connection (USB DAC, Bluetooth A2DP, Wired Analog, Internal Speaker)
         * - Audio path (AAudio MMAP Exclusive vs Shared / AudioTrack Direct / Standard PCM)
         * - Playback instances & load (sample rate, bit depth, heavy FIR/Spatial/Stem DSP, recent underruns)
         */
        @JvmStatic
        fun computeAdaptiveDmaPlan(
            baseProfile: LatencyProfile,
            isAdaptiveEnabled: Boolean,
            outputEngine: OutputEngineType,
            transferEngineMode: TransferEngineMode,
            isMmapExclusiveEnabled: Boolean,
            isUsbDevice: Boolean,
            isBluetoothDevice: Boolean,
            isWiredAnalog: Boolean,
            sampleRateHz: Int,
            bitDepth: Int,
            isHeavyDspActive: Boolean,
            nativeBurstFrames: Int,
            recentUnderruns: Int = 0
        ): AdaptiveDmaBufferPlan {
            val burst = nativeBurstFrames.coerceIn(48, 4096)
            val safeSr = sampleRateHz.coerceIn(8000, 768000)
            val safeBits = bitDepth.coerceIn(16, 32)

            if (!isAdaptiveEnabled) {
                val fixedFrames = baseProfile.frames.coerceIn(64, 32768)
                val aaMult = when (baseProfile) {
                    LatencyProfile.ULTRA_LOW, LatencyProfile.LOW -> 2
                    LatencyProfile.AUDIOPHILE_SAFE -> 4
                    LatencyProfile.STABLE -> 6
                    LatencyProfile.EXCLUSIVE_HIGH -> 8
                    LatencyProfile.EXTENDED_BUFFER -> 12
                    LatencyProfile.STUDIO_4K -> 16
                    LatencyProfile.DEEP_8K -> 20
                    LatencyProfile.ULTRA_16K -> 24
                    LatencyProfile.MAX_32K -> 32
                }
                val atMult = when (baseProfile) {
                    LatencyProfile.ULTRA_LOW -> 1
                    LatencyProfile.LOW, LatencyProfile.AUDIOPHILE_SAFE -> 2
                    LatencyProfile.STABLE -> 3
                    LatencyProfile.EXCLUSIVE_HIGH, LatencyProfile.EXTENDED_BUFFER -> 4
                    LatencyProfile.STUDIO_4K -> 6
                    LatencyProfile.DEEP_8K -> 8
                    LatencyProfile.ULTRA_16K -> 12
                    LatencyProfile.MAX_32K -> 16
                }
                val perfLabel = when (baseProfile) {
                    LatencyProfile.ULTRA_LOW, LatencyProfile.LOW -> "LOW_LATENCY"
                    LatencyProfile.STABLE -> "POWER_SAVING"
                    else -> "NONE"
                }
                val aaPerf = when (baseProfile) {
                    LatencyProfile.ULTRA_LOW,
                    LatencyProfile.LOW,
                    LatencyProfile.EXCLUSIVE_HIGH,
                    LatencyProfile.EXTENDED_BUFFER -> NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY
                    LatencyProfile.STABLE -> NativeAAudioEngine.PERFORMANCE_MODE_POWER_SAVING
                    else -> NativeAAudioEngine.PERFORMANCE_MODE_NONE
                }
                val atPerf = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    when (baseProfile) {
                        LatencyProfile.ULTRA_LOW, LatencyProfile.LOW -> AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
                        LatencyProfile.STABLE -> AudioTrack.PERFORMANCE_MODE_POWER_SAVING
                        else -> AudioTrack.PERFORMANCE_MODE_NONE
                    }
                } else 0
                val latMs = ((fixedFrames * 1000f) / safeSr)
                return AdaptiveDmaBufferPlan(
                    effectiveTargetFrames = fixedFrames,
                    aaudioBurstMultiplier = aaMult,
                    audioTrackMultiplier = atMult,
                    requestedPerformanceModeLabel = perfLabel,
                    aaudioPerformanceModeInt = aaPerf,
                    audioTrackPerformanceModeInt = atPerf,
                    isAdaptiveApplied = false,
                    summary = "Manual fixed ${fixedFrames}f (~${String.format(java.util.Locale.US, "%.1f", latMs)} ms)"
                )
            }

            val srMult = when {
                safeSr >= 352800 -> 8
                safeSr >= 176400 -> 4
                safeSr >= 88200 -> 2
                else -> 1
            }
            val isMmapPath = outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE &&
                isMmapExclusiveEnabled &&
                !isBluetoothDevice &&
                transferEngineMode == TransferEngineMode.DIRECT_HAL
            val xrunFactor = when {
                recentUnderruns >= 3 -> 4
                recentUnderruns >= 1 -> 2
                else -> 1
            }
            val dspFactor = if (isHeavyDspActive) 2 else 1

            val routeLabel: String
            val rawTargetFrames: Int
            val perfLabel: String
            val aaPerf: Int
            val atPerf: Int

            when {
                isBluetoothDevice || outputEngine == OutputEngineType.BLUETOOTH_A2DP -> {
                    routeLabel = "Bluetooth A2DP"
                    val btMin = if (isHeavyDspActive || safeSr > 48000) 4096 else 2048
                    val btScaled = maxOf(btMin, burst * 8 * dspFactor) * xrunFactor
                    rawTargetFrames = maxOf(baseProfile.frames, btScaled).coerceIn(2048, 16384)
                    perfLabel = "NONE"
                    aaPerf = NativeAAudioEngine.PERFORMANCE_MODE_NONE
                    atPerf = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) AudioTrack.PERFORMANCE_MODE_NONE else 0
                }
                outputEngine == OutputEngineType.USB_GENERIC_LIBUSB -> {
                    routeLabel = "libusb Generic USB DAC"
                    val usbFloor = when {
                        safeSr >= 705600 -> 16384
                        safeSr >= 352800 -> 8192
                        safeSr >= 176400 -> 4096
                        safeSr >= 88200 -> 2048
                        else -> 1024
                    }
                    rawTargetFrames = maxOf(baseProfile.frames, usbFloor).coerceIn(1024, 32768)
                    perfLabel = "NONE"
                    aaPerf = NativeAAudioEngine.PERFORMANCE_MODE_NONE
                    atPerf = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) AudioTrack.PERFORMANCE_MODE_NONE else 0
                }
                isUsbDevice -> {
                    routeLabel = "USB DAC"
                    val usbFloor = when {
                        safeSr >= 352800 || (safeBits >= 24 && safeSr >= 176400 && isHeavyDspActive) -> 8192
                        safeSr >= 176400 || (safeBits >= 24 && isHeavyDspActive) -> 4096
                        safeSr >= 88200 -> 2048
                        else -> 1024
                    }
                    val usbScaled = maxOf(usbFloor, burst * 4 * srMult * dspFactor) * xrunFactor
                    rawTargetFrames = maxOf(baseProfile.frames, usbScaled).coerceIn(1024, 32768)
                    perfLabel = "NONE"
                    aaPerf = NativeAAudioEngine.PERFORMANCE_MODE_NONE
                    atPerf = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) AudioTrack.PERFORMANCE_MODE_NONE else 0
                }
                isMmapPath -> {
                    routeLabel = if (isWiredAnalog) "Wired MMAP Exclusive" else "Internal MMAP Exclusive"
                    val lowFloor = maxOf(64, burst * 2)
                    val mmapFrames = (burst * (2 * srMult + if (isHeavyDspActive) 2 else 0)) * xrunFactor
                    val maxMmap = if (safeSr > 96000 || isHeavyDspActive || recentUnderruns > 0) 4096 else 2048
                    rawTargetFrames = maxOf(baseProfile.frames, mmapFrames)
                        .coerceIn(lowFloor, maxMmap)
                    val useLowLat = rawTargetFrames <= 2048 && safeSr <= 48000 && !isHeavyDspActive
                    perfLabel = if (useLowLat) "LOW_LATENCY" else "NONE"
                    aaPerf = if (useLowLat) NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY else NativeAAudioEngine.PERFORMANCE_MODE_NONE
                    atPerf = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        if (useLowLat) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY else AudioTrack.PERFORMANCE_MODE_NONE
                    } else 0
                }
                else -> {
                    routeLabel = when {
                        transferEngineMode == TransferEngineMode.RING_BUFFER -> "Ring Buffer"
                        isWiredAnalog -> "Wired Analog Shared"
                        else -> "Shared AudioTrack"
                    }
                    val sharedMin = maxOf(512, burst * 4)
                    val sharedScaled = sharedMin * srMult * dspFactor * xrunFactor
                    rawTargetFrames = maxOf(baseProfile.frames, sharedScaled).coerceIn(512, 16384)
                    val useLowLat = !isHeavyDspActive && safeSr <= 48000 && rawTargetFrames <= 1024
                    perfLabel = if (useLowLat) "LOW_LATENCY" else "NONE"
                    aaPerf = if (useLowLat) NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY else NativeAAudioEngine.PERFORMANCE_MODE_NONE
                    atPerf = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        if (useLowLat) AudioTrack.PERFORMANCE_MODE_LOW_LATENCY else AudioTrack.PERFORMANCE_MODE_NONE
                    } else 0
                }
            }

            // Round up to burst multiple and clamp cleanly within [64, 32768]
            val alignedFrames = (((rawTargetFrames + burst - 1) / burst) * burst).coerceIn(64, 32768)
            val aaMult = ((alignedFrames + burst - 1) / burst).coerceIn(2, 64)
            val atMult = ((alignedFrames + burst - 1) / burst).coerceIn(1, 32)
            val latMs = (alignedFrames * 1000f) / safeSr
            val srKhzLabel = if (safeSr % 1000 == 0) "${safeSr / 1000}kHz" else String.format(java.util.Locale.US, "%.1fkHz", safeSr / 1000.0)
            val dspNote = if (isHeavyDspActive) " • FIR/DSP" else ""
            val xrunNote = if (recentUnderruns > 0) " • ${recentUnderruns}x xrun-guard" else ""

            return AdaptiveDmaBufferPlan(
                effectiveTargetFrames = alignedFrames,
                aaudioBurstMultiplier = aaMult,
                audioTrackMultiplier = atMult,
                requestedPerformanceModeLabel = perfLabel,
                aaudioPerformanceModeInt = aaPerf,
                audioTrackPerformanceModeInt = atPerf,
                isAdaptiveApplied = true,
                summary = "Auto ${alignedFrames}f (~${String.format(java.util.Locale.US, "%.1f", latMs)} ms) • $routeLabel • $srKhzLabel$dspNote$xrunNote"
            )
        }

        /**
         * Plans the cleanest, click-free DSD output path for any DSD64–DSD512 track across:
         *  - USB Generic Driver (libusb UAC1/2/3: Native Raw DSD -> DoP v1.1 -> +6dB Calibrated PCM)
         *  - Android 14+ Native USB DAC / AAudio / AudioTrack (Native ENCODING_DSD if supported -> DoP -> PCM Decimation)
         * Automatically falls back to calibrated +6dB 64-tap FIR decimation whenever DSP, EQ, Stems,
         * speed scaling, software volume attenuation, or hardware capability limits require PCM.
         */
        @JvmStatic
        fun planDsdOutput(
            dsdSampleRateHz: Int,
            dsdMultiplier: Int,
            preferredMode: DsdPlaybackMode,
            outputEngine: OutputEngineType,
            isProcessingActive: Boolean,
            isSoftwareVolumeUnity: Boolean,
            usbSupportsRawDsd: Boolean,
            usbRawDsdRatesHz: IntArray,
            usbPcmRatesHz: IntArray,
            usbMaxPcmBitDepth: Int,
            deviceEncodings: IntArray,
            deviceSampleRatesHz: IntArray,
            isBluetoothRoute: Boolean,
            isUsbRoute: Boolean,
            halNativeRateHz: Int = 48000,
            apiLevel: Int = Build.VERSION.SDK_INT
        ): DsdOutputPlan {
            val safeDsdRate = if (dsdSampleRateHz > 0) dsdSampleRateHz else 2_822_400
            val mult = if (dsdMultiplier > 0) dsdMultiplier else (safeDsdRate / 44_100).coerceAtLeast(64)
            val dsdBadge = "DSD$mult"
            val nativeU32Rate = (safeDsdRate / 32).coerceAtLeast(88_200)
            val dopCarrierRate = (safeDsdRate / 16).coerceAtLeast(176_400)

            val allPcmRates = (deviceSampleRatesHz.toList() + usbPcmRatesHz.toList())
                .filter { it > 0 }.distinct().sorted()
            val canGenericUsb = outputEngine == OutputEngineType.USB_GENERIC_LIBUSB
            val canNativeDsdAndroid = !isBluetoothRoute &&
                deviceEncodings.contains(NativeDecodeEngine.ENCODING_DSD) &&
                (deviceSampleRatesHz.isEmpty() || deviceSampleRatesHz.contains(nativeU32Rate) || deviceSampleRatesHz.contains(safeDsdRate))

            val canGenericRawDsd = canGenericUsb && usbSupportsRawDsd &&
                (usbRawDsdRatesHz.isEmpty() || usbRawDsdRatesHz.contains(nativeU32Rate) || usbRawDsdRatesHz.contains(safeDsdRate))

            val canDopOnGenericUsb = canGenericUsb &&
                usbMaxPcmBitDepth >= 24 &&
                (allPcmRates.isEmpty() || allPcmRates.contains(dopCarrierRate))

            val canDopOnAndroidSink = !isBluetoothRoute && isUsbRoute &&
                (apiLevel >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) &&
                (allPcmRates.contains(dopCarrierRate)) &&
                (deviceEncodings.contains(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED) ||
                    deviceEncodings.contains(android.media.AudioFormat.ENCODING_PCM_32BIT) ||
                    deviceEncodings.isEmpty())

            val canPassthrough = !isProcessingActive && isSoftwareVolumeUnity && !isBluetoothRoute

            fun buildDecimationPlan(why: String): DsdOutputPlan {
                val targetRates = if (allPcmRates.isNotEmpty()) allPcmRates.toIntArray() else intArrayOf(halNativeRateHz)
                val resolutionCandidates = when {
                    mult >= 512 -> listOf(705600, 352800, 768000, 384000, 176400, 192000, 88200, 96000, 48000, 44100)
                    mult >= 256 -> listOf(705600, 352800, 384000, 176400, 192000, 88200, 96000, 48000, 44100)
                    mult >= 128 -> listOf(352800, 176400, 384000, 192000, 88200, 96000, 48000, 44100)
                    else -> listOf(176400, 88200, 96000, 192000, 48000, 44100)
                }
                val idealPcmRate = if (isBluetoothRoute) {
                    selectBestSampleRateForDevice(
                        requestedRate = 88200,
                        deviceRates = targetRates
                    ).let { if (it > 96000) 48000 else it }
                } else {
                    resolutionCandidates.firstOrNull { candidate ->
                        (isUsbRoute || candidate <= 192000) && targetRates.contains(candidate)
                    } ?: selectBestSampleRateForDevice(
                        requestedRate = if (mult >= 128 && isUsbRoute) 352800 else 176400,
                        deviceRates = targetRates
                    ).let { if (it > 192000 && !isUsbRoute) 48000 else it }
                }
                val enc = when {
                    isBluetoothRoute -> android.media.AudioFormat.ENCODING_PCM_16BIT
                    isUsbRoute || usbMaxPcmBitDepth >= 24 ||
                        deviceEncodings.contains(android.media.AudioFormat.ENCODING_PCM_32BIT) ||
                        deviceEncodings.contains(android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED) ->
                        selectBestOutputEncodingForDevice(
                            sourceBitDepth = 32,
                            decodedEncoding = android.media.AudioFormat.ENCODING_PCM_32BIT,
                            deviceEncodings = deviceEncodings,
                            isUsbDevice = true,
                            apiLevel = apiLevel,
                            preferRawPcm = true
                        )
                    else -> selectSourceMatchedEncoding(
                        sourceBitDepth = 24,
                        decodedEncoding = android.media.AudioFormat.ENCODING_PCM_32BIT,
                        apiLevel = apiLevel
                    )
                }
                val khz = if (idealPcmRate % 1000 == 0) "${idealPcmRate / 1000} kHz" else "${idealPcmRate / 1000.0} kHz"
                return DsdOutputPlan(
                    andeDsdMode = NativeDecodeEngine.DSD_MODE_PCM_DECIMATION,
                    usbStreamMode = NativeUsbDacEngine.USB_STREAM_PCM,
                    targetSampleRateHz = idealPcmRate,
                    targetAndroidEncoding = enc,
                    isPassthrough = false,
                    isDop = false,
                    isNativeDsd = false,
                    aaudioSilenceMode = NativeAAudioEngine.DSD_SILENCE_PCM,
                    signalLabel = "$dsdBadge -> PCM ($khz +6dB)",
                    reason = why
                )
            }

            if (preferredMode == DsdPlaybackMode.PCM_DECIMATION) {
                return buildDecimationPlan("User selected DSD-to-PCM (+6 dB Calibrated 64-tap FIR)")
            }

            if (!canPassthrough) {
                val why = when {
                    isBluetoothRoute -> "Bluetooth A2DP requires PCM transport ($dsdBadge -> PCM)"
                    isProcessingActive -> "DSP / EQ / Stems / Speed active — routed to calibrated +6 dB DSD-to-PCM"
                    else -> "Software volume attenuation active — routed to calibrated +6 dB DSD-to-PCM"
                }
                return buildDecimationPlan(why)
            }

            if (preferredMode == DsdPlaybackMode.NATIVE_DSD || preferredMode == DsdPlaybackMode.AUTO) {
                if (canGenericRawDsd) {
                    return DsdOutputPlan(
                        andeDsdMode = NativeDecodeEngine.DSD_MODE_NATIVE_U32,
                        usbStreamMode = NativeUsbDacEngine.USB_STREAM_NATIVE_DSD,
                        targetSampleRateHz = nativeU32Rate,
                        targetAndroidEncoding = android.media.AudioFormat.ENCODING_PCM_32BIT,
                        isPassthrough = true,
                        isDop = false,
                        isNativeDsd = true,
                        aaudioSilenceMode = NativeAAudioEngine.DSD_SILENCE_NATIVE,
                        signalLabel = "Native $dsdBadge (USB Raw)",
                        reason = "Bit-exact Native DSD ($dsdBadge) via USB TYPE_I_RAW_DATA"
                    )
                }
                if (canNativeDsdAndroid && (preferredMode == DsdPlaybackMode.NATIVE_DSD || !canDopOnAndroidSink)) {
                    return DsdOutputPlan(
                        andeDsdMode = NativeDecodeEngine.DSD_MODE_NATIVE_U32,
                        usbStreamMode = NativeUsbDacEngine.USB_STREAM_NATIVE_DSD,
                        targetSampleRateHz = nativeU32Rate,
                        targetAndroidEncoding = NativeDecodeEngine.ENCODING_DSD,
                        isPassthrough = true,
                        isDop = false,
                        isNativeDsd = true,
                        aaudioSilenceMode = NativeAAudioEngine.DSD_SILENCE_NATIVE,
                        signalLabel = "Native $dsdBadge (HAL DSD)",
                        reason = "Hardware ENCODING_DSD ($dsdBadge) endpoint"
                    )
                }
            }

            if (preferredMode == DsdPlaybackMode.DOP || preferredMode == DsdPlaybackMode.AUTO) {
                if (canDopOnGenericUsb) {
                    val use24Packed = usbMaxPcmBitDepth == 24 && !deviceEncodings.contains(android.media.AudioFormat.ENCODING_PCM_32BIT)
                    val andeDop = if (use24Packed) NativeDecodeEngine.DSD_MODE_DOP_24 else NativeDecodeEngine.DSD_MODE_DOP_32
                    val enc = if (use24Packed && apiLevel >= Build.VERSION_CODES.S) {
                        android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED
                    } else {
                        android.media.AudioFormat.ENCODING_PCM_32BIT
                    }
                    return DsdOutputPlan(
                        andeDsdMode = andeDop,
                        usbStreamMode = NativeUsbDacEngine.USB_STREAM_DOP,
                        targetSampleRateHz = dopCarrierRate,
                        targetAndroidEncoding = enc,
                        isPassthrough = true,
                        isDop = true,
                        isNativeDsd = false,
                        aaudioSilenceMode = NativeAAudioEngine.DSD_SILENCE_DOP,
                        signalLabel = "DoP $dsdBadge (${dopCarrierRate / 1000.0}kHz)",
                        reason = "DoP v1.1 ($dsdBadge) over bit-perfect libusb PCM carrier"
                    )
                }
                if (canDopOnAndroidSink) {
                    val use32 = apiLevel >= Build.VERSION_CODES.S &&
                        (deviceEncodings.contains(android.media.AudioFormat.ENCODING_PCM_32BIT) || deviceEncodings.isEmpty())
                    val andeDop = if (use32) NativeDecodeEngine.DSD_MODE_DOP_32 else NativeDecodeEngine.DSD_MODE_DOP_24
                    val enc = if (use32) android.media.AudioFormat.ENCODING_PCM_32BIT else android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED
                    return DsdOutputPlan(
                        andeDsdMode = andeDop,
                        usbStreamMode = NativeUsbDacEngine.USB_STREAM_DOP,
                        targetSampleRateHz = dopCarrierRate,
                        targetAndroidEncoding = enc,
                        isPassthrough = true,
                        isDop = true,
                        isNativeDsd = false,
                        aaudioSilenceMode = NativeAAudioEngine.DSD_SILENCE_DOP,
                        signalLabel = "DoP $dsdBadge (USB HAL)",
                        reason = "DoP v1.1 ($dsdBadge) over Android 14+ Bit-Perfect USB sink"
                    )
                }
            }

            return buildDecimationPlan(
                if (preferredMode == DsdPlaybackMode.NATIVE_DSD) {
                    "Connected output does not expose raw DSD endpoint — safe fallback to calibrated +6 dB PCM"
                } else if (preferredMode == DsdPlaybackMode.DOP) {
                    "Connected output lacks ${dopCarrierRate / 1000} kHz 24/32-bit bit-perfect carrier — safe fallback to calibrated +6 dB PCM"
                } else {
                    "Calibrated +6 dB 64-tap DSD-to-PCM decimation for active sink"
                }
            )
        }
    }
}
