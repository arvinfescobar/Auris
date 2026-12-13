package com.example.audio.usb

import android.content.Context
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

/**
 * Truthful USB DAC bit-perfect runtime states.
 * Never conflates Android's AudioMixerAttributes MIXER_BEHAVIOR_BIT_PERFECT with "USB EXCLUSIVE".
 */
enum class UsbBitPerfectStatus(val label: String) {
    USB_BIT_PERFECT("USB BIT-PERFECT"),
    USB_STANDARD("USB STANDARD"),
    USB_BIT_PERFECT_UNAVAILABLE("USB BIT-PERFECT UNAVAILABLE"),
    USB_BIT_PERFECT_FALLBACK("USB BIT-PERFECT FALLBACK"),
    USB_GENERIC_BIT_PERFECT("USB GENERIC BIT-PERFECT"),
    USB_GENERIC_DSP("USB GENERIC + DSP"),
    USB_GENERIC_PERMISSION_NEEDED("USB PERMISSION REQUIRED"),
    USB_DISCONNECTED("USB DISCONNECTED")
}

data class UsbMixerConfigurationInfo(
    val mixerBehaviorCode: Int,
    val mixerBehaviorLabel: String,
    val sampleRate: Int,
    val encoding: Int,
    val encodingLabel: String,
    val channelMask: Int,
    val channelCount: Int,
    val channelLabel: String
)

data class UsbAudioDeviceInfo(
    val isConnected: Boolean = false,
    val audioDeviceId: Int = 0,
    val deviceTypeCode: Int = 0,
    val deviceTypeLabel: String = "Disconnected",
    val productName: String = "No USB DAC Connected",
    val manufacturerName: String? = null,
    val usbVendorId: Int? = null,
    val usbProductId: Int? = null,
    val usbDevicePath: String? = null,
    val supportedSampleRates: List<Int> = emptyList(),
    val supportedEncodings: List<Int> = emptyList(),
    val supportedEncodingLabels: List<String> = emptyList(),
    val supportedMixerConfigs: List<UsbMixerConfigurationInfo> = emptyList(),
    val hasBitPerfectMixerSupport: Boolean = false,
    val androidApiLevel: Int = Build.VERSION.SDK_INT,
    val androidReleaseVersion: String = Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString(),
    val requestedMixerBehavior: String = "NONE",
    val actualMixerBehavior: String = "NONE",
    val bitPerfectStatus: UsbBitPerfectStatus = UsbBitPerfectStatus.USB_DISCONNECTED,
    val statusReason: String = "No external USB DAC detected on USB-C / OTG bus.",
    val activeOutputSampleRate: Int = 0,
    val activeOutputEncoding: Int = 0,
    val activeOutputEncodingLabel: String = "—",
    val activeOutputBitDepth: Int = 0,
    val activeOutputChannels: Int = 0,
    val isDspBypassed: Boolean = true,
    val isSoftwareVolumeBypassed: Boolean = true,
    val isRoutingToUsb: Boolean = false,
    val isHardwareVolumeCapable: Boolean = false,
    val errorOrFallbackReason: String? = null,
    val usbDescriptorCaps: UsbDescriptorCapabilities? = null
) {
    val usbIdsFormatted: String
        get() = if (usbVendorId != null && usbProductId != null) {
            String.format(Locale.US, "VID %04X : PID %04X", usbVendorId, usbProductId)
        } else if (audioDeviceId > 0) {
            "AudioDevice #$audioDeviceId"
        } else {
            "—"
        }
}

data class UsbStreamRuntimeSnapshot(
    val isStreamActive: Boolean = false,
    val isPlaybackRequestedBitPerfect: Boolean = true,
    val isUsbRouted: Boolean = false,
    val routedDeviceId: Int = 0,
    val requestedMixerBehavior: String = "NONE",
    val actualMixerBehavior: String = "NONE",
    val listenerConfirmedBitPerfect: Boolean = false,
    val frameworkPreferredConfirmedBitPerfect: Boolean = false,
    val activeSampleRate: Int = 0,
    val activeEncoding: Int = 0,
    val activeChannels: Int = 0,
    val isDspBypassed: Boolean = true,
    val isSoftwareVolumeBypassed: Boolean = true,
    val fallbackOrErrorReason: String? = null,
    val isGenericDriverSelected: Boolean = false,
    val genericDriverDiagnostics: GenericDriverDiagnostics? = null
)

class UsbAudioManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val usbManager: UsbManager? = try {
        context.getSystemService(Context.USB_SERVICE) as? UsbManager
    } catch (_: Throwable) {
        null
    }

    private val _usbDeviceState = MutableStateFlow(UsbAudioDeviceInfo())
    val usbDeviceState: StateFlow<UsbAudioDeviceInfo> = _usbDeviceState.asStateFlow()

    @Volatile
    private var latestStreamSnapshot = UsbStreamRuntimeSnapshot()

    init {
        refreshUsbState()
    }

    fun isUsbAudioConnected(): Boolean {
        return findConnectedUsbAudioOutputDevice() != null
    }

    fun findConnectedUsbAudioOutputDevice(): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        return try {
            val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_DEVICE }
                ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_HEADSET }
                ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_USB_ACCESSORY }
        } catch (t: Throwable) {
            Log.w("UsbAudioManager", "Unable to query USB output devices: ${t.message}")
            null
        }
    }

    fun hasNativeBitPerfectMixerSupportForConnectedDac(): Boolean {
        val dev = findConnectedUsbAudioOutputDevice() ?: return false
        return querySupportedMixerConfigs(dev).any { it.mixerBehaviorLabel == "BIT_PERFECT" }
    }

    fun updateRuntimeSnapshot(snapshot: UsbStreamRuntimeSnapshot) {
        latestStreamSnapshot = snapshot
        refreshUsbState()
    }

    fun refreshUsbState(snapshotOverride: UsbStreamRuntimeSnapshot? = null): UsbAudioDeviceInfo {
        if (snapshotOverride != null) {
            latestStreamSnapshot = snapshotOverride
        }
        val runtime = latestStreamSnapshot
        val genDiag = runtime.genericDriverDiagnostics
        val usbDev = findConnectedUsbAudioOutputDevice()

        // When Generic Driver (libusb) is active, snd-usb-audio kernel driver is intentionally detached,
        // so Android's AudioManager may temporarily stop reporting AudioDeviceInfo even though the DAC
        // is attached on the USB host bus.
        if (runtime.isGenericDriverSelected && genDiag != null && genDiag.isUsbDacAttached) {
            val status = when {
                genDiag.status == GenericDriverConnectionStatus.STREAMING_BIT_PERFECT ->
                    UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT
                genDiag.status == GenericDriverConnectionStatus.STREAMING_WITH_DSP ->
                    UsbBitPerfectStatus.USB_GENERIC_DSP
                genDiag.status == GenericDriverConnectionStatus.PERMISSION_REQUIRED ||
                    genDiag.status == GenericDriverConnectionStatus.PERMISSION_DENIED ->
                    UsbBitPerfectStatus.USB_GENERIC_PERMISSION_NEEDED
                genDiag.status == GenericDriverConnectionStatus.OPEN_ERROR ->
                    UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK
                genDiag.isStreaming && runtime.isDspBypassed ->
                    UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT
                genDiag.isStreaming ->
                    UsbBitPerfectStatus.USB_GENERIC_DSP
                else -> UsbBitPerfectStatus.USB_STANDARD
            }
            val matchedUsb = findAudioUsbHostDevice()
            val descCaps = try {
                if (matchedUsb != null && !genDiag.isStreaming) {
                    UsbAudioDescriptorParser.inspectUsbDevice(usbManager, matchedUsb)
                } else null
            } catch (_: Throwable) {
                null
            }
            val rates = descCaps?.sampleRatesHz?.takeIf { it.isNotEmpty() }
                ?: usbDev?.sampleRates?.filter { it > 0 }?.distinct()?.sorted()
                ?: listOf(44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000, 705600, 768000)
            val encs = usbDev?.encodings?.distinct()
                ?: listOf(AudioFormat.ENCODING_PCM_16BIT, 21, 22)
            val encLabels = encs.map { formatEncodingName(it) }.distinct()
            val activeEnc = when {
                genDiag.isRawDsdActive -> com.example.audio.nativeengine.NativeDecodeEngine.ENCODING_DSD
                genDiag.activeSubslotBytes == 4 -> 22
                genDiag.activeSubslotBytes == 3 -> 21
                genDiag.activeSubslotBytes == 2 -> AudioFormat.ENCODING_PCM_16BIT
                else -> runtime.activeEncoding
            }
            val activeEncLabel = when {
                genDiag.isRawDsdActive -> "Native DSD Raw (libusb)"
                genDiag.isDopActive -> "DoP v1.1 (libusb)"
                genDiag.activeSubslotBytes == 4 -> "PCM 32-bit (libusb)"
                genDiag.activeSubslotBytes == 3 -> "PCM 24-bit Packed (libusb)"
                genDiag.activeSubslotBytes == 2 -> "PCM 16-bit (libusb)"
                else -> if (activeEnc != 0) formatEncodingName(activeEnc) else "—"
            }
            val info = UsbAudioDeviceInfo(
                isConnected = true,
                audioDeviceId = usbDev?.id ?: 0,
                deviceTypeCode = usbDev?.type ?: AudioDeviceInfo.TYPE_USB_DEVICE,
                deviceTypeLabel = "USB DAC (${genDiag.uacVersionLabel} Generic Driver)",
                productName = genDiag.deviceName.ifBlank { usbDev?.productName?.toString() ?: "USB Audio DAC" },
                manufacturerName = genDiag.manufacturerName ?: matchedUsb?.manufacturerName,
                usbVendorId = genDiag.vendorId.takeIf { it != 0 } ?: matchedUsb?.vendorId,
                usbProductId = genDiag.productId.takeIf { it != 0 } ?: matchedUsb?.productId,
                usbDevicePath = matchedUsb?.deviceName ?: usbDev?.address,
                supportedSampleRates = rates,
                supportedEncodings = encs,
                supportedEncodingLabels = encLabels,
                supportedMixerConfigs = usbDev?.let { querySupportedMixerConfigs(it) } ?: emptyList(),
                hasBitPerfectMixerSupport = true,
                androidApiLevel = Build.VERSION.SDK_INT,
                androidReleaseVersion = Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString(),
                requestedMixerBehavior = "LIBUSB_UAC_DIRECT",
                actualMixerBehavior = if (genDiag.isStreaming) "LIBUSB_KERNEL_BYPASS" else "LIBUSB_READY",
                bitPerfectStatus = status,
                statusReason = genDiag.statusMessage,
                activeOutputSampleRate = genDiag.activeSampleRateHz,
                activeOutputEncoding = activeEnc,
                activeOutputEncodingLabel = activeEncLabel,
                activeOutputBitDepth = if (genDiag.isRawDsdActive) 1 else genDiag.activeBitResolution,
                activeOutputChannels = genDiag.activeChannels,
                isDspBypassed = runtime.isDspBypassed,
                isSoftwareVolumeBypassed = runtime.isSoftwareVolumeBypassed,
                isRoutingToUsb = genDiag.isStreaming,
                isHardwareVolumeCapable = genDiag.hasHardwareVolumeControl,
                errorOrFallbackReason = if (status == UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK ||
                    status == UsbBitPerfectStatus.USB_GENERIC_PERMISSION_NEEDED
                ) genDiag.statusMessage else null,
                usbDescriptorCaps = descCaps
            )
            _usbDeviceState.value = info
            return info
        }

        if (usbDev == null) {
            val hostUsb = findAudioUsbHostDevice()
            val disconnected = if (hostUsb != null) {
                UsbAudioDeviceInfo(
                    isConnected = true,
                    deviceTypeLabel = "USB Audio Host Device",
                    productName = hostUsb.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC",
                    manufacturerName = hostUsb.manufacturerName?.takeIf { it.isNotBlank() },
                    usbVendorId = hostUsb.vendorId,
                    usbProductId = hostUsb.productId,
                    usbDevicePath = hostUsb.deviceName,
                    bitPerfectStatus = if (runtime.isGenericDriverSelected) {
                        UsbBitPerfectStatus.USB_GENERIC_PERMISSION_NEEDED
                    } else {
                        UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE
                    },
                    statusReason = "USB Audio DAC present on USB Host bus; ready for Generic Driver or re-attach.",
                    isDspBypassed = runtime.isDspBypassed,
                    isSoftwareVolumeBypassed = runtime.isSoftwareVolumeBypassed
                )
            } else {
                UsbAudioDeviceInfo(
                    isConnected = false,
                    bitPerfectStatus = UsbBitPerfectStatus.USB_DISCONNECTED,
                    statusReason = "No external USB DAC detected on USB-C / OTG bus.",
                    isDspBypassed = runtime.isDspBypassed,
                    isSoftwareVolumeBypassed = runtime.isSoftwareVolumeBypassed
                )
            }
            _usbDeviceState.value = disconnected
            return disconnected
        }

        val devId = usbDev.id
        val devType = usbDev.type
        val devTypeLabel = when (devType) {
            AudioDeviceInfo.TYPE_USB_DEVICE -> "USB Audio DAC / Interface"
            AudioDeviceInfo.TYPE_USB_HEADSET -> "USB-C Audio Headset / Dongle"
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB Audio Accessory"
            else -> "USB Audio Output"
        }
        val prodName = usbDev.productName?.toString()?.takeIf { it.isNotBlank() } ?: devTypeLabel
        val rates = usbDev.sampleRates.filter { it > 0 }.distinct().sorted()
        val encs = usbDev.encodings.distinct()
        val encLabels = encs.map { formatEncodingName(it) }.distinct()

        // Read-only USB host sys-info enrichment (never requests claimInterface / never replaces Android routing)
        var manufacturer: String? = null
        var vid: Int? = null
        var pid: Int? = null
        var devPath: String? = null
        var usbDescCaps: UsbDescriptorCapabilities? = null
        try {
            val usbDevices = usbManager?.deviceList?.values ?: emptyList()
            val matchedUsb = usbDevices.firstOrNull { u ->
                var hasAudioIf = false
                for (i in 0 until u.interfaceCount) {
                    if (u.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                        hasAudioIf = true
                        break
                    }
                }
                hasAudioIf
            } ?: usbDevices.singleOrNull()
            if (matchedUsb != null) {
                manufacturer = matchedUsb.manufacturerName?.takeIf { it.isNotBlank() }
                vid = matchedUsb.vendorId
                pid = matchedUsb.productId
                devPath = matchedUsb.deviceName
                usbDescCaps = UsbAudioDescriptorParser.inspectUsbDevice(usbManager, matchedUsb)
            }
        } catch (_: Throwable) {
        }

        val mixerConfigs = querySupportedMixerConfigs(usbDev)
        val hasBitPerfect = mixerConfigs.any { it.mixerBehaviorLabel == "BIT_PERFECT" }

        // Double-check live preferred mixer attributes from AudioManager when API 34+
        var preferredMixerBehaviorFromSys: String? = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            try {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val pref = audioManager.getPreferredMixerAttributes(attrs, usbDev)
                if (pref != null) {
                    preferredMixerBehaviorFromSys = if (pref.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) {
                        "BIT_PERFECT"
                    } else {
                        "DEFAULT"
                    }
                }
            } catch (_: Throwable) {
            }
        }

        val eval = evaluateUsbBitPerfectState(
            isUsbConnected = true,
            apiLevel = Build.VERSION.SDK_INT,
            hasBitPerfectMixerConfig = hasBitPerfect,
            isStreamActive = runtime.isStreamActive,
            isPlaybackRequestedBitPerfect = runtime.isPlaybackRequestedBitPerfect,
            isUsbRouted = runtime.isUsbRouted,
            listenerConfirmedBitPerfect = runtime.listenerConfirmedBitPerfect,
            frameworkPreferredConfirmedBitPerfect = runtime.frameworkPreferredConfirmedBitPerfect ||
                preferredMixerBehaviorFromSys == "BIT_PERFECT",
            isDspBypassed = runtime.isDspBypassed,
            isSoftwareVolumeBypassed = runtime.isSoftwareVolumeBypassed,
            requestedMixerBehavior = runtime.requestedMixerBehavior,
            actualMixerBehavior = runtime.actualMixerBehavior.takeIf { it != "NONE" }
                ?: preferredMixerBehaviorFromSys
                ?: "DEFAULT",
            fallbackOrErrorReason = runtime.fallbackOrErrorReason
        )

        val activeEncodingLabel = if (runtime.activeEncoding != 0) {
            formatEncodingName(runtime.activeEncoding)
        } else {
            "—"
        }
        val activeBits = if (runtime.activeEncoding != 0) {
            encodingBitDepth(runtime.activeEncoding)
        } else 0

        val info = UsbAudioDeviceInfo(
            isConnected = true,
            audioDeviceId = devId,
            deviceTypeCode = devType,
            deviceTypeLabel = devTypeLabel,
            productName = prodName,
            manufacturerName = manufacturer,
            usbVendorId = vid,
            usbProductId = pid,
            usbDevicePath = devPath,
            supportedSampleRates = rates,
            supportedEncodings = encs,
            supportedEncodingLabels = encLabels,
            supportedMixerConfigs = mixerConfigs,
            hasBitPerfectMixerSupport = hasBitPerfect,
            androidApiLevel = Build.VERSION.SDK_INT,
            androidReleaseVersion = Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString(),
            requestedMixerBehavior = eval.requestedBehavior,
            actualMixerBehavior = eval.actualBehavior,
            bitPerfectStatus = eval.status,
            statusReason = eval.reason,
            activeOutputSampleRate = runtime.activeSampleRate,
            activeOutputEncoding = runtime.activeEncoding,
            activeOutputEncodingLabel = activeEncodingLabel,
            activeOutputBitDepth = activeBits,
            activeOutputChannels = runtime.activeChannels,
            isDspBypassed = runtime.isDspBypassed,
            isSoftwareVolumeBypassed = runtime.isSoftwareVolumeBypassed,
            isRoutingToUsb = runtime.isUsbRouted,
            isHardwareVolumeCapable = devType == AudioDeviceInfo.TYPE_USB_DEVICE || devType == AudioDeviceInfo.TYPE_USB_HEADSET,
            errorOrFallbackReason = if (eval.status == UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK ||
                eval.status == UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE
            ) {
                eval.reason
            } else {
                runtime.fallbackOrErrorReason
            },
            usbDescriptorCaps = usbDescCaps
        )
        _usbDeviceState.value = info
        return info
    }

    private fun findAudioUsbHostDevice(): android.hardware.usb.UsbDevice? {
        return try {
            val usbDevices = usbManager?.deviceList?.values ?: return null
            usbDevices.firstOrNull { u ->
                var hasAudioIf = false
                for (i in 0 until u.interfaceCount) {
                    if (u.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                        hasAudioIf = true
                        break
                    }
                }
                hasAudioIf
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun querySupportedMixerConfigs(usbDev: AudioDeviceInfo): List<UsbMixerConfigurationInfo> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return emptyList()
        return try {
            val raw = audioManager.getSupportedMixerAttributes(usbDev)
            raw.map { attr ->
                val fmt = attr.format
                val behaviorLabel = if (attr.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT) {
                    "BIT_PERFECT"
                } else {
                    "DEFAULT"
                }
                val chCount = fmt.channelCount.coerceAtLeast(
                    when (fmt.channelMask) {
                        AudioFormat.CHANNEL_OUT_MONO -> 1
                        AudioFormat.CHANNEL_OUT_STEREO -> 2
                        else -> 2
                    }
                )
                val chLabel = when (chCount) {
                    1 -> "Mono"
                    2 -> "Stereo"
                    else -> "${chCount}ch"
                }
                UsbMixerConfigurationInfo(
                    mixerBehaviorCode = attr.mixerBehavior,
                    mixerBehaviorLabel = behaviorLabel,
                    sampleRate = fmt.sampleRate,
                    encoding = fmt.encoding,
                    encodingLabel = formatEncodingName(fmt.encoding),
                    channelMask = fmt.channelMask,
                    channelCount = chCount,
                    channelLabel = chLabel
                )
            }.sortedWith(
                compareByDescending<UsbMixerConfigurationInfo> { it.mixerBehaviorLabel == "BIT_PERFECT" }
                    .thenByDescending { it.sampleRate }
                    .thenByDescending { encodingBitDepth(it.encoding) }
            )
        } catch (t: Throwable) {
            Log.d("UsbAudioManager", "getSupportedMixerAttributes failed: ${t.message}")
            emptyList()
        }
    }

    data class UsbEvaluationResult(
        val status: UsbBitPerfectStatus,
        val requestedBehavior: String,
        val actualBehavior: String,
        val reason: String
    )

    companion object {
        fun formatEncodingName(encoding: Int): String {
            return when {
                encoding == com.example.audio.nativeengine.NativeDecodeEngine.ENCODING_DSD -> "Native DSD 1-bit"
                encoding == AudioFormat.ENCODING_PCM_16BIT -> "PCM 16-bit"
                encoding == AudioFormat.ENCODING_PCM_FLOAT -> "PCM 32-bit Float"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit Packed"
                encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM 24-bit Packed"
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    encoding == AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
                encoding == AudioFormat.ENCODING_PCM_32BIT -> "PCM 32-bit"
                encoding == AudioFormat.ENCODING_PCM_8BIT -> "PCM 8-bit"
                else -> "Format #$encoding"
            }
        }

        fun encodingBitDepth(encoding: Int): Int {
            return when {
                encoding == com.example.audio.nativeengine.NativeDecodeEngine.ENCODING_DSD -> 1
                encoding == AudioFormat.ENCODING_PCM_FLOAT -> 32
                encoding == AudioFormat.ENCODING_PCM_32BIT -> 32
                encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                else -> 16
            }
        }

        /**
         * Pure verification gate for USB DAC Bit-Perfect status.
         * Guarantees USB BIT-PERFECT is NEVER claimed merely because it was requested.
         */
        @JvmStatic
        fun evaluateUsbBitPerfectState(
            isUsbConnected: Boolean,
            apiLevel: Int,
            hasBitPerfectMixerConfig: Boolean,
            isStreamActive: Boolean,
            isPlaybackRequestedBitPerfect: Boolean,
            isUsbRouted: Boolean,
            listenerConfirmedBitPerfect: Boolean,
            frameworkPreferredConfirmedBitPerfect: Boolean,
            isDspBypassed: Boolean,
            isSoftwareVolumeBypassed: Boolean,
            requestedMixerBehavior: String = "NONE",
            actualMixerBehavior: String = "NONE",
            fallbackOrErrorReason: String? = null
        ): UsbEvaluationResult {
            if (!isUsbConnected) {
                return UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_DISCONNECTED,
                    requestedBehavior = "NONE",
                    actualBehavior = "NONE",
                    reason = "USB DAC disconnected."
                )
            }

            if (apiLevel < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                return UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE,
                    requestedBehavior = "DEFAULT (API < 34)",
                    actualBehavior = "DEFAULT",
                    reason = "Device runs Android API $apiLevel (< Android 14 / API 34); AudioMixerAttributes BIT_PERFECT requires Android 14+."
                )
            }

            if (!hasBitPerfectMixerConfig) {
                return UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE,
                    requestedBehavior = "DEFAULT (HAL Unsupported)",
                    actualBehavior = "DEFAULT",
                    reason = fallbackOrErrorReason ?: "Vendor Audio HAL / USB DAC did not advertise MIXER_BEHAVIOR_BIT_PERFECT in getSupportedMixerAttributes()."
                )
            }

            if (!isPlaybackRequestedBitPerfect) {
                val why = fallbackOrErrorReason
                    ?: "Standard USB mixer mode active (Direct PCM / Bit-Perfect USB option disabled in Settings)."
                return UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_STANDARD,
                    requestedBehavior = "DEFAULT",
                    actualBehavior = "DEFAULT",
                    reason = why
                )
            }

            if (!isDspBypassed) {
                return UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK,
                    requestedBehavior = "BIT_PERFECT (Bypassed by DSP)",
                    actualBehavior = "DEFAULT",
                    reason = fallbackOrErrorReason
                        ?: "In-app DSP / Parametric EQ / 4-Stem processing active; BIT_PERFECT mixer cleared to DEFAULT USB playback."
                )
            }

            if (!isSoftwareVolumeBypassed) {
                return UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK,
                    requestedBehavior = "BIT_PERFECT (Volume Attenuated)",
                    actualBehavior = "DEFAULT",
                    reason = fallbackOrErrorReason
                        ?: "Software/stream volume attenuation active; BIT_PERFECT requires unity 0.0 dBFS or Unity Bypass enabled."
                )
            }

            if (!isStreamActive) {
                return UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_STANDARD,
                    requestedBehavior = "BIT_PERFECT (Ready when playing)",
                    actualBehavior = "IDLE",
                    reason = "USB DAC supports MIXER_BEHAVIOR_BIT_PERFECT. Start playback to request and verify active bit-perfect stream."
                )
            }

            if (!isUsbRouted) {
                return UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK,
                    requestedBehavior = requestedMixerBehavior,
                    actualBehavior = "DEFAULT",
                    reason = fallbackOrErrorReason
                        ?: "Audio stream is not currently routed to the USB DAC endpoint."
                )
            }

            val isVerifiedBitPerfect = actualMixerBehavior == "BIT_PERFECT" &&
                (listenerConfirmedBitPerfect || frameworkPreferredConfirmedBitPerfect)

            return if (isVerifiedBitPerfect) {
                UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_BIT_PERFECT,
                    requestedBehavior = "BIT_PERFECT",
                    actualBehavior = "BIT_PERFECT",
                    reason = "Verified: Android framework & USB HAL confirmed MIXER_BEHAVIOR_BIT_PERFECT with AudioTrack routed to USB DAC (DSP & software scaling bypassed)."
                )
            } else {
                UsbEvaluationResult(
                    status = UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK,
                    requestedBehavior = if (requestedMixerBehavior == "NONE") "BIT_PERFECT" else requestedMixerBehavior,
                    actualBehavior = if (actualMixerBehavior == "NONE") "DEFAULT" else actualMixerBehavior,
                    reason = fallbackOrErrorReason
                        ?: "Android AudioPolicyManager / USB HAL did not confirm MIXER_BEHAVIOR_BIT_PERFECT for this track format; running standard USB AudioTrack."
                )
            }
        }
    }
}
