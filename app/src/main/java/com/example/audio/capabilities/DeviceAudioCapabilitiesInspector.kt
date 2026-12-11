package com.example.audio.capabilities

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.os.Build
import com.example.audio.bluetooth.BluetoothAudioDevice
import com.example.audio.bluetooth.BluetoothBitrateProvenance
import com.example.audio.decoder.StreamRuntimeTelemetry
import com.example.audio.dsp.DspSettings
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.OutputEngineType
import com.example.audio.nativeengine.NativeAAudioEngine
import com.example.audio.stems.StemSettings
import com.example.audio.usb.UsbAudioDescriptorParser
import com.example.audio.usb.UsbAudioDeviceInfo
import com.example.audio.usb.UsbAudioManager
import com.example.audio.usb.UsbBitPerfectStatus
import com.example.audio.usb.UsbDescriptorCapabilities
import com.example.data.model.Track
import java.util.Locale

class DeviceAudioCapabilitiesInspector(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val usbManager: UsbManager? = try {
        context.getSystemService(Context.USB_SERVICE) as? UsbManager
    } catch (_: Throwable) {
        null
    }

    fun inspect(
        currentTrack: Track?,
        telemetry: StreamRuntimeTelemetry?,
        settings: AudiophileSettings,
        dspSettings: DspSettings,
        stemSettings: StemSettings,
        usbInfo: UsbAudioDeviceInfo,
        bluetoothDevice: BluetoothAudioDevice?,
        isPlaying: Boolean,
        analogVolumeFraction: Float
    ): DeviceAudioCapabilityReport {
        val outputs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            } catch (_: Throwable) {
                emptyArray()
            }
        } else {
            emptyArray()
        }

        val halNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val halBurstFrames = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)?.toIntOrNull() ?: 0

        val internalHw = inspectInternalHardware(outputs, halNativeRate, halBurstFrames)
        val activeRouteDev = selectActiveOutputDevice(outputs, telemetry)
        val isUsbRoute = usbInfo.isConnected && (activeRouteDev == null || isUsbDevice(activeRouteDev))
        val isBtRoute = bluetoothDevice?.isConnected == true && bluetoothDevice.isA2dpActive && !isUsbRoute

        val mmapDiag = inspectMmapAndArchitecture(telemetry, settings, isPlaying, halNativeRate, halBurstFrames, activeRouteDev)
        val usbDiag = inspectUsbCapabilities(
            usbInfo = usbInfo,
            currentTrack = currentTrack,
            telemetry = telemetry,
            settings = settings,
            dspSettings = dspSettings,
            stemSettings = stemSettings,
            isPlaying = isPlaying,
            analogVolumeFraction = analogVolumeFraction
        )
        val btDiag = inspectBluetoothCapabilities(outputs, bluetoothDevice, isBtRoute)
        val bypassAudit = evaluateBypassAudit(
            telemetry = telemetry,
            settings = settings,
            dspSettings = dspSettings,
            stemSettings = stemSettings,
            usbInfo = usbInfo,
            isBtRoute = isBtRoute,
            isUsbRoute = isUsbRoute,
            analogVolumeFraction = analogVolumeFraction
        )
        val pipeline = buildPipelineDistinction(
            currentTrack = currentTrack,
            telemetry = telemetry,
            activeRouteDev = activeRouteDev,
            usbInfo = usbInfo,
            usbDiag = usbDiag,
            btDiag = btDiag,
            dspSettings = dspSettings,
            stemSettings = stemSettings,
            halNativeRate = halNativeRate
        )
        val summary = buildCapabilitySummary(
            currentTrack = currentTrack,
            telemetry = telemetry,
            activeRouteDev = activeRouteDev,
            usbInfo = usbInfo,
            usbDiag = usbDiag,
            btDiag = btDiag,
            dspSettings = dspSettings,
            stemSettings = stemSettings,
            pipeline = pipeline,
            halNativeRate = halNativeRate
        )
        val qualitySpecs = buildAudioQualitySpecs(
            currentTrack = currentTrack,
            telemetry = telemetry,
            isUsbConnected = usbInfo.isConnected
        )

        return DeviceAudioCapabilityReport(
            inspectedAtMs = System.currentTimeMillis(),
            summary = summary,
            pipelineDistinction = pipeline,
            internalHardware = internalHw,
            mmapArchitecture = mmapDiag,
            mixerEffectsBypass = bypassAudit,
            usbDiagnostics = usbDiag,
            bluetoothDiagnostics = btDiag,
            audioQualitySpecs = qualitySpecs
        )
    }

    private fun inspectInternalHardware(
        outputs: Array<AudioDeviceInfo>,
        halNativeRate: Int,
        halBurstFrames: Int
    ): InternalAudioHardwareInfo {
        val socLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val soc = Build.SOC_MODEL?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            val socManuf = Build.SOC_MANUFACTURER?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            if (soc != null) {
                val combined = listOfNotNull(socManuf, soc).joinToString(" ")
                ProvenancedValue(
                    value = combined,
                    classification = CapabilityClassification.FRAMEWORK_REPORTED,
                    detail = "Reported by android.os.Build.SOC_MODEL (API 31+)."
                )
            } else {
                ProvenancedValue(
                    value = Build.HARDWARE ?: "Not Exposed",
                    classification = if (Build.HARDWARE.isNullOrBlank()) CapabilityClassification.NOT_EXPOSED else CapabilityClassification.FRAMEWORK_REPORTED,
                    detail = "SOC_MODEL unavailable; Build.HARDWARE reported."
                )
            }
        } else {
            val hw = Build.HARDWARE?.takeIf { it.isNotBlank() && !it.equals("unknown", ignoreCase = true) }
            if (hw != null) {
                ProvenancedValue(hw, CapabilityClassification.FRAMEWORK_REPORTED, "SOC_MODEL requires Android 12+ (API 31); Build.HARDWARE shown.")
            } else {
                ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED)
            }
        }

        // Read-only safe check for HAL audio implementation identifiers (never fabricates chip silicon)
        val boardPlatform = readSystemPropertySafe("ro.board.platform")
        val primaryHal = readSystemPropertySafe("ro.hardware.audio.primary")
        val halInfo = when {
            !primaryHal.isNullOrBlank() -> ProvenancedValue(
                value = "Audio HAL: $primaryHal (Native ${halNativeRate} Hz / ${halBurstFrames}f burst)",
                classification = CapabilityClassification.HAL_ADVERTISED,
                detail = "Derived from read-only ro.hardware.audio.primary & AudioManager HAL properties."
            )
            !boardPlatform.isNullOrBlank() -> ProvenancedValue(
                value = "Platform $boardPlatform HAL (Native ${halNativeRate} Hz / ${halBurstFrames}f burst)",
                classification = CapabilityClassification.FRAMEWORK_REPORTED,
                detail = "Derived from AudioManager HAL properties & board platform."
            )
            else -> ProvenancedValue(
                value = "Android Audio HAL (Native ${halNativeRate} Hz / ${halBurstFrames}f burst)",
                classification = CapabilityClassification.FRAMEWORK_REPORTED,
                detail = "Vendor HAL implementation details are not exposed by unprivileged Android APIs."
            )
        }

        val internalProfiles = mutableListOf<AudioProfileSummary>()
        var speakerSummary = "Not Exposed"
        var wiredSummary = "Not Connected"
        var maxInternalBits = 16
        var maxInternalRate = halNativeRate.coerceAtLeast(44100)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            outputs.filter { !isUsbDevice(it) && !isBtAudioDevice(it) }.forEach { dev ->
                val kind = when (dev.type) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Internal Speaker"
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE -> "Internal Earpiece"
                    AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "3.5mm Wired Headphones"
                    AudioDeviceInfo.TYPE_WIRED_HEADSET -> "3.5mm Wired Headset"
                    AudioDeviceInfo.TYPE_LINE_ANALOG -> "Analog Line Out"
                    AudioDeviceInfo.TYPE_AUX_LINE -> "AUX Analog Line Out"
                    AudioDeviceInfo.TYPE_HDMI, AudioDeviceInfo.TYPE_HDMI_ARC -> "HDMI Audio Output"
                    else -> "Internal Route (Type ${dev.type})"
                }
                val rates = dev.sampleRates.filter { it > 0 }.distinct().sorted()
                val encNames = dev.encodings.map { UsbAudioManager.formatEncodingName(it) }.distinct()
                val channels = dev.channelCounts.filter { it > 0 }.distinct().sorted()
                val devMaxBits = dev.encodings.maxOfOrNull { UsbAudioManager.encodingBitDepth(it) } ?: 16
                val devMaxRate = rates.maxOrNull() ?: halNativeRate
                if (dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG
                ) {
                    maxInternalBits = maxOf(maxInternalBits, devMaxBits)
                    maxInternalRate = maxOf(maxInternalRate, devMaxRate)
                }

                val summaryStr = buildString {
                    append(if (encNames.isNotEmpty()) encNames.joinToString(", ") else "Device default PCM")
                    append(" • ")
                    append(if (rates.isNotEmpty()) rates.joinToString(", ") { formatKhz(it) } else "${formatKhz(halNativeRate)} (HAL native)")
                }

                if (dev.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    speakerSummary = summaryStr
                } else if (dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                    dev.type == AudioDeviceInfo.TYPE_AUX_LINE
                ) {
                    wiredSummary = summaryStr
                }

                internalProfiles.add(
                    AudioProfileSummary(
                        deviceId = dev.id,
                        deviceName = dev.productName?.toString()?.takeIf { it.isNotBlank() } ?: kind,
                        routeKind = kind,
                        supportedSampleRates = rates,
                        supportedEncodings = encNames,
                        channelCounts = channels,
                        maxBitDepth = devMaxBits,
                        maxSampleRateHz = devMaxRate,
                        classification = CapabilityClassification.FRAMEWORK_REPORTED
                    )
                )
            }
        }

        return InternalAudioHardwareInfo(
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            model = Build.MODEL ?: "Unknown",
            hardwareBoard = Build.HARDWARE ?: "Unknown",
            androidVersion = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()}",
            apiLevel = Build.VERSION.SDK_INT,
            socChipset = socLabel,
            internalCodecOrDac = ProvenancedValue(
                value = "Not Exposed",
                classification = CapabilityClassification.NOT_EXPOSED,
                detail = "Android user-space apps cannot read internal WCD/Aqstic/CS/AKM codec chip silicon reliably without root or vendor kernel sysfs permissions."
            ),
            audioHalProfileInfo = halInfo,
            internalProfiles = internalProfiles,
            speakerCapabilitiesSummary = speakerSummary,
            wiredAnalogCapabilitiesSummary = wiredSummary,
            maxVerifiedPcmBitDepth = ProvenancedValue(
                value = "$maxInternalBits-bit PCM",
                classification = CapabilityClassification.FRAMEWORK_REPORTED,
                detail = "Maximum integer/PCM bit depth advertised on internal/wired AudioDeviceInfo."
            ),
            maxVerifiedSampleRate = ProvenancedValue(
                value = "$maxInternalRate Hz (${formatKhz(maxInternalRate)})",
                classification = CapabilityClassification.FRAMEWORK_REPORTED,
                detail = "Maximum sample rate reported on internal/wired AudioDeviceInfo or HAL property."
            )
        )
    }

    private fun inspectMmapAndArchitecture(
        telemetry: StreamRuntimeTelemetry?,
        settings: AudiophileSettings,
        isPlaying: Boolean,
        halNativeRate: Int,
        halBurstFrames: Int,
        activeRouteDev: AudioDeviceInfo?
    ): MmapAndArchitectureDiagnostics {
        val nativeLoaded = NativeAAudioEngine.isNativeLoaded()
        val aaudioSupportedApi = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1
        val isAAudioActive = telemetry?.audioApi == "AAudio"
        val mmapReq = settings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE && settings.isMmapExclusiveEnabled
        val exclusiveReq = settings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE && settings.isMmapExclusiveEnabled
        val mmapUsed = telemetry?.isMmapUsed == true

        val mmapAvailProv = when {
            !aaudioSupportedApi -> ProvenancedValue("Unsupported (API < 27)", CapabilityClassification.UNSUPPORTED)
            !nativeLoaded -> ProvenancedValue("Unavailable (Native libauris_aaudio missing)", CapabilityClassification.UNSUPPORTED)
            mmapUsed -> ProvenancedValue("Supported & Verified Active", CapabilityClassification.VERIFIED_OUTPUT)
            telemetry != null && isAAudioActive && !mmapUsed -> ProvenancedValue(
                "Declined by Device HAL (${telemetry.actualSharingMode})",
                CapabilityClassification.HAL_ADVERTISED,
                "AAudio opened ${telemetry.actualSharingMode}; HAL did not grant MMAP Exclusive."
            )
            telemetry != null -> ProvenancedValue(
                "Bypassed (AudioTrack active)",
                CapabilityClassification.FRAMEWORK_REPORTED
            )
            else -> ProvenancedValue(
                "Pending Stream (Native NDK ready; HAL grant verifiable only when stream opens)",
                CapabilityClassification.UNKNOWN
            )
        }

        val actualSharing = when {
            telemetry == null -> "UNKNOWN"
            telemetry.audioApi == "AAudio" && telemetry.actualSharingMode == "EXCLUSIVE" -> "EXCLUSIVE"
            telemetry.audioApi == "AAudio" && telemetry.actualSharingMode == "SHARED" -> "SHARED"
            telemetry.audioApi == "AudioTrack" && telemetry.actualSharingMode == "BIT_PERFECT" -> "STANDARD"
            telemetry.audioApi == "AudioTrack" -> "STANDARD"
            else -> "UNKNOWN"
        }

        val fallback = telemetry != null && (
            (exclusiveReq && actualSharing != "EXCLUSIVE" && telemetry.actualSharingMode != "BIT_PERFECT") ||
                (mmapReq && !mmapUsed && !telemetry.isUsbRouted)
            )
        val fallbackNote = when {
            telemetry == null -> null
            telemetry.isUsbRouted && telemetry.usbFallbackReason != null -> telemetry.usbFallbackReason
            exclusiveReq && telemetry.audioApi == "AudioTrack" ->
                "Requested AAudio MMAP Exclusive, but stream opened via Android AudioTrack (SHARED/STANDARD)."
            exclusiveReq && telemetry.audioApi == "AAudio" && telemetry.actualSharingMode != "EXCLUSIVE" ->
                "Requested AAudio EXCLUSIVE, but vendor Audio HAL granted SHARED mode."
            else -> null
        }

        val routeLabel = telemetry?.routedDeviceName
            ?: activeRouteDev?.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: "Default Audio Output"

        val activeRate = telemetry?.actualSampleRate?.takeIf { it > 0 } ?: 0
        val activeFmt = if (telemetry != null && telemetry.actualEncoding != 0) {
            UsbAudioManager.formatEncodingName(telemetry.actualEncoding)
        } else {
            if (isPlaying) "PCM 16-bit" else "Idle"
        }

        val hwRate = telemetry?.hardwareSampleRate ?: 0
        val hwFmtLabel = if (telemetry != null && telemetry.hardwareFormat != 0) {
            UsbAudioManager.formatEncodingName(NativeAAudioEngine.aaudioFormatToAndroidEncoding(telemetry.hardwareFormat))
        } else {
            "Not Exposed"
        }

        return MmapAndArchitectureDiagnostics(
            aaudioAvailable = aaudioSupportedApi && nativeLoaded,
            nativeAAudioLoaded = nativeLoaded,
            mmapAvailable = mmapAvailProv,
            mmapRequested = mmapReq,
            mmapActuallyUsed = mmapUsed,
            exclusiveRequested = exclusiveReq,
            actualSharingMode = actualSharing,
            activeSampleRateHz = activeRate,
            activePcmFormat = activeFmt,
            hardwareSampleRateHz = hwRate,
            hardwareFormatLabel = hwFmtLabel,
            activeHalRoute = "$routeLabel (HAL Native ${halNativeRate} Hz)",
            framesPerBurst = telemetry?.framesPerBurst?.takeIf { it > 0 } ?: halBurstFrames,
            bufferSizeFrames = telemetry?.bufferSizeInFrames ?: 0,
            bufferCapacityFrames = telemetry?.bufferCapacityInFrames ?: 0,
            fallbackOccurred = fallback,
            fallbackReason = fallbackNote
        )
    }

    private fun inspectUsbCapabilities(
        usbInfo: UsbAudioDeviceInfo,
        currentTrack: Track?,
        telemetry: StreamRuntimeTelemetry?,
        settings: AudiophileSettings,
        dspSettings: DspSettings,
        stemSettings: StemSettings,
        isPlaying: Boolean,
        analogVolumeFraction: Float
    ): UsbCapabilityDiagnostics {
        if (!usbInfo.isConnected) {
            return UsbCapabilityDiagnostics(
                isConnected = false,
                bitPerfectVerdict = UsbBitPerfectVerdict.NOT_BIT_PERFECT,
                bitPerfectPipelineStages = emptyList(),
                summaryExplanation = "No external USB DAC attached. Internal phone speaker/headphone capabilities are reported separately."
            )
        }

        var descriptorCaps: UsbDescriptorCapabilities? = usbInfo.usbDescriptorCaps
        if (descriptorCaps == null) {
            try {
                val usbDevices = usbManager?.deviceList?.values ?: emptyList()
                val matchedUsb = findMatchingUsbHostDevice(usbDevices)
                if (matchedUsb != null) {
                    descriptorCaps = UsbAudioDescriptorParser.inspectUsbDevice(usbManager, matchedUsb)
                }
            } catch (_: Throwable) {}
        }

        val descriptorSummary = if (descriptorCaps != null && descriptorCaps.isAvailable) {
            ProvenancedValue(
                value = descriptorCaps.uacVersionLabel,
                classification = if (descriptorCaps.rawDescriptorReadSucceeded) {
                    CapabilityClassification.HAL_ADVERTISED
                } else {
                    CapabilityClassification.FRAMEWORK_REPORTED
                },
                detail = descriptorCaps.notes.ifBlank {
                    "Read from USB Host descriptors without claiming kernel audio interfaces."
                }
            )
        } else {
            ProvenancedValue(
                "USB Audio Class (Android Audio HAL)",
                CapabilityClassification.FRAMEWORK_REPORTED,
                "UsbManager did not expose raw USB audio interface descriptors (permission or non-host mode)."
            )
        }

        val interfaceDetails = if (descriptorCaps != null && descriptorCaps.isAvailable) {
            "${descriptorCaps.uacVersionLabel} • AC=${descriptorCaps.audioControlCount}, AS=${descriptorCaps.audioStreamingCount}, EPs=${descriptorCaps.endpointCount}, MaxIso=${descriptorCaps.maxIsoPacketBytes}B"
        } else {
            "AudioDeviceInfo #${usbInfo.audioDeviceId} (${usbInfo.deviceTypeLabel})"
        }
        val usbManagerDsdCheck = descriptorCaps?.supportsDsdOrRawData == true

        val descRatesProv = when {
            descriptorCaps == null || !descriptorCaps.isAvailable ->
                ProvenancedValue("Not Exposed (No UsbDevice descriptor)", CapabilityClassification.NOT_EXPOSED)
            descriptorCaps.sampleRatesHz.isNotEmpty() -> {
                val rangeNote = if (descriptorCaps.hasContinuousSampleRateRange) {
                    "Continuous ${formatKhz(descriptorCaps.continuousMinHz)} - ${formatKhz(descriptorCaps.continuousMaxHz)}"
                } else {
                    "Raw UAC descriptor rates (max ${formatKhz(descriptorCaps.maxSampleRateHz)})"
                }
                ProvenancedValue(
                    value = descriptorCaps.sampleRatesHz.joinToString(", ") { formatKhz(it) },
                    classification = CapabilityClassification.HAL_ADVERTISED,
                    detail = rangeNote
                )
            }
            !descriptorCaps.hasUsbPermission ->
                ProvenancedValue(
                    "USB Permission Required for Raw Descriptors",
                    CapabilityClassification.NOT_EXPOSED,
                    "UAC interface metadata available; raw configuration/clock descriptors require USB host permission."
                )
            else ->
                ProvenancedValue(
                    "Clock-Controlled (${descriptorCaps.uacVersionLabel})",
                    CapabilityClassification.HAL_ADVERTISED,
                    descriptorCaps.notes
                )
        }

        val descBitsProv = when {
            descriptorCaps != null && descriptorCaps.bitDepths.isNotEmpty() ->
                ProvenancedValue(
                    value = descriptorCaps.bitDepths.joinToString(", ") { "${it}-bit" },
                    classification = CapabilityClassification.HAL_ADVERTISED,
                    detail = "Reported by UAC FORMAT_TYPE bBitResolution descriptor."
                )
            descriptorCaps != null && !descriptorCaps.hasUsbPermission ->
                ProvenancedValue("USB Permission Required", CapabilityClassification.NOT_EXPOSED)
            else -> ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED)
        }

        val descChannelsProv = when {
            descriptorCaps != null && descriptorCaps.channelCounts.isNotEmpty() ->
                ProvenancedValue(
                    value = descriptorCaps.channelCounts.joinToString(", ") { "${it}ch" },
                    classification = CapabilityClassification.HAL_ADVERTISED,
                    detail = "Reported by UAC AS_GENERAL / FORMAT_TYPE bNrChannels."
                )
            else -> ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED)
        }

        val ratesStr = if (usbInfo.supportedSampleRates.isNotEmpty()) {
            usbInfo.supportedSampleRates.joinToString(", ") { formatKhz(it) }
        } else {
            "Not Exposed (Device-determined)"
        }
        val bitsStr = if (usbInfo.supportedEncodingLabels.isNotEmpty()) {
            usbInfo.supportedEncodingLabels.joinToString(", ")
        } else {
            "Not Exposed"
        }

        val chCounts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.id == usbInfo.audioDeviceId }
                ?.channelCounts?.filter { it > 0 }?.distinct()?.sorted()
                ?: listOf(2)
        } else listOf(2)
        val chStr = chCounts.joinToString(", ") { "${it}ch" }

        val halMaxRate = usbInfo.supportedSampleRates.maxOrNull() ?: 0
        val descMaxRate = descriptorCaps?.maxSampleRateHz ?: 0
        val halCapNotice = if (descMaxRate > 192000 && halMaxRate in 1..192000) {
            "USB DAC hardware descriptor advertises up to ${formatKhz(descMaxRate)}, whereas Android USB HAL (AudioDeviceInfo) reports max ${formatKhz(halMaxRate)}. Output via standard Android HAL stays capped at ${formatKhz(halMaxRate)}."
        } else null

        val activeRate = usbInfo.activeOutputSampleRate
        val activeEnc = usbInfo.activeOutputEncoding
        val srcRate = currentTrack?.sampleRate ?: 0
        val srcBits = currentTrack?.bitDepth ?: 0
        val dspActive = dspSettings.isMasterDspEnabled || (stemSettings.isEnabled && stemSettings.modifiesPcm)
        val volumeUnity = analogVolumeFraction >= 0.999f || settings.bypassAndroidVolume

        val pcmConversionNeeded = currentTrack != null && telemetry != null && (
            (srcRate > 0 && telemetry.actualSampleRate > 0 && srcRate != telemetry.actualSampleRate) ||
                (srcBits > 0 && activeEnc != 0 && srcBits != UsbAudioManager.encodingBitDepth(activeEnc)) ||
                dspActive
            )
        val conversionReason = when {
            currentTrack == null || telemetry == null -> "Idle (Start playback to check exact stream conversion)"
            !pcmConversionNeeded -> "1:1 rate & bit-depth match (${formatKhz(telemetry.actualSampleRate)} / ${UsbAudioManager.formatEncodingName(telemetry.actualEncoding)})"
            else -> buildString {
                if (srcRate > 0 && telemetry.actualSampleRate != srcRate) {
                    append("SRC ${formatKhz(srcRate)} -> ${formatKhz(telemetry.actualSampleRate)}. ")
                }
                if (srcBits > 0 && activeEnc != 0 && UsbAudioManager.encodingBitDepth(activeEnc) != srcBits) {
                    append("Depth ${srcBits}-bit -> ${UsbAudioManager.encodingBitDepth(activeEnc)}-bit. ")
                }
                if (dspActive) append("DSP/Stems active.")
            }.trim()
        }

        // Check DSD support honestly
        val dsdReportedInAndroid = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            usbInfo.supportedEncodings.any { enc ->
                enc == AudioFormat.ENCODING_DSD
            }
        val dsdValue = when {
            dsdReportedInAndroid -> ProvenancedValue(
                "HAL Advertised (AudioFormat.ENCODING_DSD)",
                CapabilityClassification.HAL_ADVERTISED,
                "Device reported ENCODING_DSD, though MediaExtractor/MediaCodec decodes DSF/DFF only when platform codec exists."
            )
            usbManagerDsdCheck -> ProvenancedValue(
                "USB Descriptor RAW_DATA / Vendor Alt (HAL Unverified)",
                CapabilityClassification.NOT_EXPOSED,
                "Raw USB UAC descriptor includes RAW_DATA/Type-III or vendor alt interface; Android AudioTrack does not verify native DSD/DoP."
            )
            else -> ProvenancedValue(
                "Unsupported / Not Exposed",
                CapabilityClassification.UNSUPPORTED,
                "No ENCODING_DSD reported in AudioDeviceInfo; native DSD is not supported on this Android audio route."
            )
        }

        val verdict = evaluateUsbBitPerfectVerdict(
            isConnected = true,
            hasBitPerfectConfigs = usbInfo.hasBitPerfectMixerSupport,
            isStreamActive = isPlaying && telemetry?.isStreamActive == true,
            usbStatus = usbInfo.bitPerfectStatus
        )

        val stages = buildUsb9StageAnalysis(
            currentTrack = currentTrack,
            telemetry = telemetry,
            usbInfo = usbInfo,
            dspActive = dspActive,
            volumeUnity = volumeUnity,
            pcmConversionNeeded = pcmConversionNeeded
        )

        val negotiatedFmt = if (activeRate > 0 && activeEnc != 0) {
            ProvenancedValue(
                value = "${formatKhz(activeRate)} / ${UsbAudioManager.formatEncodingName(activeEnc)} (${usbInfo.activeOutputChannels.coerceAtLeast(2)}ch)",
                classification = CapabilityClassification.SUCCESSFULLY_OPENED,
                detail = "Actual AudioTrack / AAudio opened USB output stream parameters."
            )
        } else {
            ProvenancedValue("Idle (No active USB stream)", CapabilityClassification.UNKNOWN)
        }

        return UsbCapabilityDiagnostics(
            isConnected = true,
            deviceName = usbInfo.productName,
            manufacturerName = usbInfo.manufacturerName ?: "Not Exposed",
            usbVendorProductIds = usbInfo.usbIdsFormatted,
            usbAudioClassSummary = descriptorSummary,
            usbInterfaceDetails = interfaceDetails,
            supportedBitDepths = ProvenancedValue(bitsStr, if (usbInfo.supportedEncodingLabels.isNotEmpty()) CapabilityClassification.FRAMEWORK_REPORTED else CapabilityClassification.NOT_EXPOSED, "Reported by Android USB HAL (AudioDeviceInfo.encodings)."),
            supportedSampleRates = ProvenancedValue(ratesStr, if (usbInfo.supportedSampleRates.isNotEmpty()) CapabilityClassification.FRAMEWORK_REPORTED else CapabilityClassification.NOT_EXPOSED, "Reported by Android USB HAL (AudioDeviceInfo.sampleRates)."),
            supportedChannels = ProvenancedValue(chStr, CapabilityClassification.FRAMEWORK_REPORTED, "Reported by Android USB HAL (AudioDeviceInfo.channelCounts)."),
            usbDescriptorHardwareRates = descRatesProv,
            usbDescriptorHardwareBitDepths = descBitsProv,
            usbDescriptorHardwareChannels = descChannelsProv,
            usbDescriptorMaxSampleRateHz = descMaxRate,
            halMaxSampleRateHz = halMaxRate,
            descriptorExceedsHalNotice = halCapNotice,
            negotiatedOutputFormat = negotiatedFmt,
            nativeDsdSupport = dsdValue,
            pcmConversionNeeded = pcmConversionNeeded,
            pcmConversionReason = conversionReason,
            audioMixerAttributesSupported = usbInfo.hasBitPerfectMixerSupport,
            bitPerfectVerdict = verdict,
            bitPerfectPipelineStages = stages,
            summaryExplanation = usbInfo.statusReason
        )
    }

    private fun inspectBluetoothCapabilities(
        outputs: Array<AudioDeviceInfo>,
        btDevice: BluetoothAudioDevice?,
        isBtRoute: Boolean
    ): BluetoothCapabilityDiagnostics {
        val btAudioDev = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            outputs.firstOrNull { isBtAudioDevice(it) }
        } else null

        if (btAudioDev == null && (btDevice == null || !btDevice.isConnected)) {
            return BluetoothCapabilityDiagnostics(isConnected = false)
        }

        val devName = btDevice?.name
            ?: btAudioDev?.productName?.toString()?.takeIf { it.isNotBlank() }
            ?: "Bluetooth Audio Device"

        val hasBtConnectPerm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val profileLabel = when (btAudioDev?.type) {
            AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "LE Audio / BAP"
            AudioDeviceInfo.TYPE_HEARING_AID -> "ASHA Hearing Aid"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "A2DP (Advanced Audio Distribution Profile)"
            else -> if (isBtRoute) "A2DP" else "Not Exposed"
        }

        val ratesList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && btAudioDev != null) {
            btAudioDev.sampleRates.filter { it > 0 }.distinct().sorted()
        } else emptyList()
        val rateProv = if (ratesList.isNotEmpty()) {
            ProvenancedValue(
                value = ratesList.joinToString(", ") { formatKhz(it) },
                classification = CapabilityClassification.FRAMEWORK_REPORTED,
                detail = "Reported by AudioDeviceInfo.sampleRates for active Bluetooth sink."
            )
        } else {
            ProvenancedValue(
                value = btDevice?.sampleRateHz?.takeIf { it > 0 }?.let { formatKhz(it) } ?: "Not Exposed",
                classification = CapabilityClassification.NOT_EXPOSED
            )
        }

        // Truthful codec provenance: unless real BluetoothCodecStatus was confirmed, never present heuristic as Verified
        val codecConfirmed = btDevice?.isCodecVerifiedByStack == true
        val codecProv = when {
            btDevice == null -> ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED)
            codecConfirmed -> ProvenancedValue(
                value = btDevice.negotiatedCodec,
                classification = CapabilityClassification.FRAMEWORK_REPORTED,
                detail = "Verified from Android BluetoothA2dp / BluetoothCodecStatus."
            )
            else -> ProvenancedValue(
                value = btDevice.negotiatedCodec,
                classification = CapabilityClassification.UNKNOWN,
                detail = if (!hasBtConnectPerm && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    "Exact A2DP codec requires BLUETOOTH_CONNECT runtime permission; Android AudioManager does not expose codec telemetry without it."
                } else {
                    "Android AudioDeviceInfo does not expose negotiated A2DP codec directly; active codec cannot be verified."
                }
            )
        }

        val bitDepthProv = if (codecConfirmed && (btDevice?.bitDepth ?: 0) > 0) {
            ProvenancedValue("${btDevice!!.bitDepth}-bit", CapabilityClassification.FRAMEWORK_REPORTED)
        } else {
            ProvenancedValue(
                "Not Exposed",
                CapabilityClassification.NOT_EXPOSED,
                "Bit depth inside wireless A2DP frames is not exposed unless BluetoothCodecStatus is accessible."
            )
        }

        val bitrateProv = when {
            codecConfirmed && (btDevice?.bitrateKbps ?: 0) > 0 -> {
                when (btDevice!!.bitrateProvenance) {
                    BluetoothBitrateProvenance.STACK_REPORTED -> ProvenancedValue(
                        "${btDevice.bitrateKbps} kbps",
                        CapabilityClassification.FRAMEWORK_REPORTED,
                        btDevice.bitrateDetail
                    )
                    BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG -> ProvenancedValue(
                        "~${btDevice.bitrateKbps} kbps (Estimated from Codec Config)",
                        CapabilityClassification.HAL_ADVERTISED,
                        btDevice.bitrateDetail
                    )
                    BluetoothBitrateProvenance.NOT_EXPOSED -> ProvenancedValue(
                        "Not Exposed",
                        CapabilityClassification.NOT_EXPOSED,
                        btDevice.bitrateDetail
                    )
                }
            }
            else -> ProvenancedValue(
                "Not Exposed",
                CapabilityClassification.NOT_EXPOSED,
                btDevice?.bitrateDetail
                    ?: "Dynamic A2DP ABR bitrate is controlled by system Bluetooth stack and not exposed directly."
            )
        }

        val chCounts = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && btAudioDev != null) {
            btAudioDev.channelCounts.filter { it > 0 }.distinct().sorted()
        } else listOf(2)
        val chModeStr = if (chCounts.contains(2)) "Stereo" else if (chCounts.contains(1)) "Mono" else "Not Exposed"

        val rangeFactors = evaluateBluetoothRangeFactors()

        return BluetoothCapabilityDiagnostics(
            isConnected = true,
            deviceName = devName,
            bluetoothVersion = ProvenancedValue(
                value = "Not Exposed",
                classification = CapabilityClassification.NOT_EXPOSED,
                detail = "LMP version of the remote headset is not exposed through unprivileged AudioManager APIs."
            ),
            supportedProfiles = ProvenancedValue(profileLabel, CapabilityClassification.FRAMEWORK_REPORTED),
            availableCodecs = if (codecConfirmed && !btDevice?.availableCodecsSummary.isNullOrBlank()) {
                ProvenancedValue(btDevice!!.availableCodecsSummary!!, CapabilityClassification.FRAMEWORK_REPORTED)
            } else {
                ProvenancedValue(
                    "Not Exposed",
                    CapabilityClassification.NOT_EXPOSED,
                    "Selectable codec list is only exposed to system Settings / privileged BluetoothA2dp callers."
                )
            },
            negotiatedCodec = codecProv,
            sampleRate = rateProv,
            bitDepth = bitDepthProv,
            bitrate = bitrateProv,
            channelMode = ProvenancedValue(chModeStr, CapabilityClassification.FRAMEWORK_REPORTED),
            phyAndConnectionQuality = ProvenancedValue(
                value = "Not Exposed",
                classification = CapabilityClassification.NOT_EXPOSED,
                detail = "Live Bluetooth A2DP RSSI, TX power, and packet retransmission rate are not exposed by Android public audio APIs."
            ),
            rangeAndStabilityFactors = rangeFactors,
            rangeAndStabilitySummary = "Real signal strength (RSSI) and physical range in meters cannot be measured directly without system Bluetooth stack privileges. Never calculated from Bluetooth version number."
        )
    }

    private fun buildPipelineDistinction(
        currentTrack: Track?,
        telemetry: StreamRuntimeTelemetry?,
        activeRouteDev: AudioDeviceInfo?,
        usbInfo: UsbAudioDeviceInfo,
        usbDiag: UsbCapabilityDiagnostics,
        btDiag: BluetoothCapabilityDiagnostics,
        dspSettings: DspSettings,
        stemSettings: StemSettings,
        halNativeRate: Int
    ): PipelineFormatDistinction {
        val srcRes = if (currentTrack != null) {
            "${currentTrack.bitDepth}-bit / ${formatKhz(currentTrack.sampleRate)} ${currentTrack.format} (${currentTrack.channels}ch)"
        } else {
            "Idle (No source file active)"
        }

        val decOut = if (telemetry != null && telemetry.decoderOutputEncoding != 0) {
            "${UsbAudioManager.formatEncodingName(telemetry.decoderOutputEncoding)} / ${formatKhz(telemetry.requestedSampleRate)} (${telemetry.decoderChannelCount.coerceAtLeast(2)}ch MediaCodec)"
        } else if (currentTrack != null) {
            "${currentTrack.bitDepth}-bit PCM / ${formatKhz(currentTrack.sampleRate)}"
        } else {
            "Idle"
        }

        val dspActive = dspSettings.isMasterDspEnabled || (stemSettings.isEnabled && stemSettings.modifiesPcm)
        val dspPrecision = when {
            dspActive && dspSettings.is64BitProcessingEnabled ->
                "64-bit Double IIR Biquads + 32-bit Float SRC/Mix (Internal Precision ONLY — NOT 32-bit Hardware Output)"
            dspActive ->
                "32-bit Float Internal DSP & SRC (Internal Precision ONLY — NOT 32-bit Hardware Output)"
            else ->
                "32-bit Float SRC / TPDF Dither Engine Ready (Bypassed when 1:1 native hardware match)"
        }

        val fwReported = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && activeRouteDev != null) {
            val r = activeRouteDev.sampleRates.filter { it > 0 }.distinct().sorted()
            val e = activeRouteDev.encodings.map { UsbAudioManager.formatEncodingName(it) }.distinct()
            val rText = if (r.isNotEmpty()) r.joinToString(", ") { formatKhz(it) } else "${formatKhz(halNativeRate)} (HAL default)"
            val eText = if (e.isNotEmpty()) e.joinToString(", ") else "PCM 16-bit default"
            "$eText @ $rText"
        } else {
            "PCM 16-bit @ ${formatKhz(halNativeRate)}"
        }

        val halAdvertised = when {
            usbInfo.isConnected && usbInfo.supportedMixerConfigs.isNotEmpty() -> {
                val descSuffix = if (usbDiag.usbDescriptorMaxSampleRateHz > 0) {
                    " • USB Descriptor max ${formatKhz(usbDiag.usbDescriptorMaxSampleRateHz)}"
                } else ""
                "${usbInfo.supportedMixerConfigs.size} AudioMixerAttributes profiles (${if (usbInfo.hasBitPerfectMixerSupport) "BIT_PERFECT + DEFAULT" else "DEFAULT only"})$descSuffix"
            }
            telemetry != null && telemetry.hardwareSampleRate > 0 ->
                "AAudio HAL Hardware: ${formatKhz(telemetry.hardwareSampleRate)} / ${if (telemetry.hardwareFormat != 0) UsbAudioManager.formatEncodingName(NativeAAudioEngine.aaudioFormatToAndroidEncoding(telemetry.hardwareFormat)) else "Not Exposed"}"
            usbInfo.isConnected -> {
                val descSuffix = if (usbDiag.usbDescriptorMaxSampleRateHz > 0) {
                    " • USB Descriptor max ${formatKhz(usbDiag.usbDescriptorMaxSampleRateHz)}"
                } else ""
                "USB Audio Class (${usbDiag.usbAudioClassSummary.value}) • Native ${formatKhz(halNativeRate)}$descSuffix"
            }
            btDiag.isConnected ->
                "Bluetooth Audio Server (${btDiag.negotiatedCodec.value})"
            else ->
                "Android Audio HAL Native ${formatKhz(halNativeRate)} (Vendor PCM profiles Not Exposed)"
        }

        val openedStream = if (telemetry != null && telemetry.actualSampleRate > 0) {
            "${telemetry.audioApi} ${telemetry.actualSharingMode}: ${UsbAudioManager.formatEncodingName(telemetry.actualEncoding)} / ${formatKhz(telemetry.actualSampleRate)} • ${telemetry.actualChannelCount}ch"
        } else {
            "Idle (No active AAudio/AudioTrack stream)"
        }

        val verifiedOut = if (telemetry != null && telemetry.actualSampleRate > 0) {
            val bits = UsbAudioManager.encodingBitDepth(telemetry.actualEncoding)
            val convNote = buildList {
                if (telemetry.isSampleRateConverted) add("Windowed-Sinc SRC")
                if (telemetry.isDitherActive) add("TPDF Dither")
                if (isEmpty() && telemetry.actualSharingMode != "SHARED") add("Unmodified 1:1")
            }.joinToString(" + ")
            val suffix = if (convNote.isNotEmpty()) " ($convNote)" else ""
            "${bits}-bit (${UsbAudioManager.formatEncodingName(telemetry.actualEncoding)}) / ${formatKhz(telemetry.actualSampleRate)} • ${telemetry.actualChannelCount}ch$suffix"
        } else {
            "Idle"
        }

        return PipelineFormatDistinction(
            sourceFileResolution = srcRes,
            decoderOutputFormat = decOut,
            internalDspPrecision = dspPrecision,
            frameworkReportedCapabilities = fwReported,
            halAdvertisedConfigurations = halAdvertised,
            successfullyOpenedStreamConfig = openedStream,
            verifiedFinalHardwareOutput = verifiedOut
        )
    }

    private fun buildCapabilitySummary(
        currentTrack: Track?,
        telemetry: StreamRuntimeTelemetry?,
        activeRouteDev: AudioDeviceInfo?,
        usbInfo: UsbAudioDeviceInfo,
        usbDiag: UsbCapabilityDiagnostics,
        btDiag: BluetoothCapabilityDiagnostics,
        dspSettings: DspSettings,
        stemSettings: StemSettings,
        pipeline: PipelineFormatDistinction,
        halNativeRate: Int
    ): DeviceCapabilitySummary {
        val routeCategory = when {
            usbInfo.isConnected -> "USB DAC"
            btDiag.isConnected -> "BLUETOOTH"
            activeRouteDev != null && isWiredAnalog(activeRouteDev) -> "WIRED ANALOG"
            else -> "INTERNAL"
        }

        val routeName = when {
            usbInfo.isConnected -> usbInfo.productName
            btDiag.isConnected -> btDiag.deviceName
            activeRouteDev != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ->
                activeRouteDev.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Internal Speaker"
            else -> "Internal Audio Sink"
        }

        val srcRate = currentTrack?.sampleRate ?: 0
        val outRate = telemetry?.actualSampleRate ?: 0
        val srcActive = (telemetry?.isSampleRateConverted == true) || (srcRate > 0 && outRate > 0 && srcRate != outRate)
        val srcDesc = when {
            telemetry == null -> "Idle (Adapts automatically to active route's verified rates)"
            srcActive -> "Active: ${formatKhz(srcRate)} -> ${formatKhz(outRate)} via anti-aliased Windowed-Sinc resampler"
            else -> "Bypassed (1:1 exact sample rate match at ${formatKhz(outRate.coerceAtLeast(halNativeRate))})"
        }

        val ditherActive = telemetry?.isDitherActive == true
        val ditherDesc = when {
            telemetry == null -> "Auto-enabled when reducing bit depth to 16-bit / 24-bit"
            ditherActive -> "Active: TPDF Dithering (${UsbAudioManager.encodingBitDepth(telemetry.actualEncoding)}-bit output noise shaping)"
            else -> "Bypassed (Bit-depth matched or unattenuated integer passthrough)"
        }

        return DeviceCapabilitySummary(
            activeRouteLabel = routeName,
            routeCategory = routeCategory,
            advertisedCapability = if (usbInfo.isConnected) usbDiag.usbAudioClassSummary.value else pipeline.frameworkReportedCapabilities,
            frameworkReportedCapability = pipeline.frameworkReportedCapabilities,
            halProfileCapability = pipeline.halAdvertisedConfigurations,
            openedStreamConfig = pipeline.successfullyOpenedStreamConfig,
            verifiedFinalOutput = pipeline.verifiedFinalHardwareOutput,
            srcActive = srcActive,
            srcDetail = srcDesc,
            ditheringActive = ditherActive,
            ditheringDetail = ditherDesc
        )
    }

    private fun buildUsb9StageAnalysis(
        currentTrack: Track?,
        telemetry: StreamRuntimeTelemetry?,
        usbInfo: UsbAudioDeviceInfo,
        dspActive: Boolean,
        volumeUnity: Boolean,
        pcmConversionNeeded: Boolean
    ): List<UsbPipelineStageCheck> {
        val srcStr = currentTrack?.let { "${it.bitDepth}-bit / ${formatKhz(it.sampleRate)} ${it.format}" } ?: "Idle"
        val decStr = telemetry?.let {
            if (it.decoderOutputEncoding != 0) "${UsbAudioManager.formatEncodingName(it.decoderOutputEncoding)} @ ${formatKhz(it.requestedSampleRate)}"
            else srcStr
        } ?: "Idle"

        val isGenericPath = telemetry?.isUsbGenericActive == true ||
            usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT ||
            usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_GENERIC_DSP ||
            usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_GENERIC_PERMISSION_NEEDED
        val mixerAccepted = usbInfo.actualMixerBehavior == "BIT_PERFECT" || isGenericPath
        val bitPerfectActive = usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_BIT_PERFECT ||
            usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT

        return listOf(
            UsbPipelineStageCheck(
                stageNumber = 1,
                stageName = "Audio Source Format",
                value = srcStr,
                status = if (currentTrack != null) CapabilityClassification.FRAMEWORK_REPORTED else CapabilityClassification.UNKNOWN,
                passesBitPerfect = currentTrack != null
            ),
            UsbPipelineStageCheck(
                stageNumber = 2,
                stageName = "Decoder Output",
                value = decStr,
                status = if (telemetry != null) CapabilityClassification.SUCCESSFULLY_OPENED else CapabilityClassification.UNKNOWN,
                passesBitPerfect = telemetry != null
            ),
            UsbPipelineStageCheck(
                stageNumber = 3,
                stageName = "Resampling & Bit-Depth Conversion",
                value = if (telemetry == null) "Idle" else if (!pcmConversionNeeded) "1:1 Exact Match (No SRC / No Truncation)" else "Conversion Active",
                status = if (telemetry != null) CapabilityClassification.VERIFIED_OUTPUT else CapabilityClassification.UNKNOWN,
                passesBitPerfect = telemetry != null && !pcmConversionNeeded
            ),
            UsbPipelineStageCheck(
                stageNumber = 4,
                stageName = "DSP & Audio Effects",
                value = if (!dspActive) "Bypassed (In-App DSP & Stems Off)" else "Active (Modifies PCM)",
                status = CapabilityClassification.VERIFIED_OUTPUT,
                passesBitPerfect = !dspActive
            ),
            UsbPipelineStageCheck(
                stageNumber = 5,
                stageName = "Android Digital Volume Scaling",
                value = if (isGenericPath) "Bypassed (Direct libusb Userspace USB Pipe)" else if (volumeUnity) "0.0 dBFS Unity Bypass" else "Software Volume Attenuated",
                status = CapabilityClassification.VERIFIED_OUTPUT,
                passesBitPerfect = isGenericPath || volumeUnity
            ),
            UsbPipelineStageCheck(
                stageNumber = 6,
                stageName = if (isGenericPath) "Generic Driver (libusb) Transport" else "Android AudioMixerAttributes",
                value = when {
                    isGenericPath -> "Kernel ALSA Detached • Direct libusb ${telemetry?.usbGenericUacLabel ?: "UAC"} Userspace Stream"
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> "Unsupported (Requires Android 14+)"
                    !usbInfo.hasBitPerfectMixerSupport -> "Not Supported by Vendor USB HAL"
                    mixerAccepted -> "Accepted & Confirmed (MIXER_BEHAVIOR_BIT_PERFECT)"
                    else -> "Supported by HAL, currently ${usbInfo.actualMixerBehavior}"
                },
                status = when {
                    isGenericPath -> CapabilityClassification.VERIFIED_OUTPUT
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> CapabilityClassification.UNSUPPORTED
                    !usbInfo.hasBitPerfectMixerSupport -> CapabilityClassification.UNSUPPORTED
                    mixerAccepted -> CapabilityClassification.VERIFIED_OUTPUT
                    else -> CapabilityClassification.HAL_ADVERTISED
                },
                passesBitPerfect = mixerAccepted
            ),
            UsbPipelineStageCheck(
                stageNumber = 7,
                stageName = "USB Audio Output Routing",
                value = if (usbInfo.isRoutingToUsb || telemetry?.isUsbGenericActive == true) "Routed to ${usbInfo.productName}" else "Stream not routed to USB DAC",
                status = if (usbInfo.isRoutingToUsb || telemetry?.isUsbGenericActive == true) CapabilityClassification.VERIFIED_OUTPUT else CapabilityClassification.UNKNOWN,
                passesBitPerfect = usbInfo.isRoutingToUsb || telemetry?.isUsbGenericActive == true
            ),
            UsbPipelineStageCheck(
                stageNumber = 8,
                stageName = "DAC Accepted PCM Format",
                value = if (usbInfo.activeOutputSampleRate > 0) "${formatKhz(usbInfo.activeOutputSampleRate)} / ${usbInfo.activeOutputEncodingLabel}" else "Idle",
                status = if (usbInfo.activeOutputSampleRate > 0) CapabilityClassification.SUCCESSFULLY_OPENED else CapabilityClassification.UNKNOWN,
                passesBitPerfect = usbInfo.activeOutputSampleRate > 0 && (bitPerfectActive || !pcmConversionNeeded)
            ),
            UsbPipelineStageCheck(
                stageNumber = 9,
                stageName = "Kernel USB Isochronous & DAC Silicon",
                value = if (telemetry?.isUsbGenericActive == true) {
                    "libusb Userspace ISO Active (${telemetry.usbGenericIsoCompleted} pkts, ${telemetry.usbGenericIsoErrors} err${if (telemetry.usbGenericIsKtMicro) ", KT02H20 Quirk" else ""})"
                } else {
                    "Not Exposed (Kernel ALSA / DAC analog stage uninspectable by Android apps)"
                },
                status = if (telemetry?.isUsbGenericActive == true) CapabilityClassification.VERIFIED_OUTPUT else CapabilityClassification.NOT_EXPOSED,
                passesBitPerfect = if (telemetry?.isUsbGenericActive == true) true else null
            )
        )
    }

    private fun selectActiveOutputDevice(
        outputs: Array<AudioDeviceInfo>,
        telemetry: StreamRuntimeTelemetry?
    ): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M || outputs.isEmpty()) return null
        val routedId = telemetry?.routedDeviceId ?: 0
        if (routedId > 0) {
            outputs.firstOrNull { it.id == routedId }?.let { return it }
        }
        return outputs.firstOrNull { isUsbDevice(it) }
            ?: outputs.firstOrNull { isBtAudioDevice(it) }
            ?: outputs.firstOrNull { isWiredAnalog(it) }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
            ?: outputs.firstOrNull()
    }

    private fun isUsbDevice(dev: AudioDeviceInfo): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
    }

    private fun isBtAudioDevice(dev: AudioDeviceInfo): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
            dev.type == AudioDeviceInfo.TYPE_HEARING_AID
    }

    private fun isWiredAnalog(dev: AudioDeviceInfo): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
            dev.type == AudioDeviceInfo.TYPE_AUX_LINE
    }

    private fun findMatchingUsbHostDevice(devices: Collection<UsbDevice>): UsbDevice? {
        return devices.firstOrNull { u ->
            for (i in 0 until u.interfaceCount) {
                if (u.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) return@firstOrNull true
            }
            false
        } ?: devices.singleOrNull()
    }

    data class ParsedUsbDescriptors(
        val classLabel: String,
        val detail: String,
        val interfaceSummary: String,
        val mentionsDsdOrRawData: Boolean
    )

    private fun parseUsbAudioClassDescriptorSummary(device: UsbDevice): ParsedUsbDescriptors {
        var uacProtocol = 0
        var audioControlCount = 0
        var audioStreamCount = 0
        var endpointCount = 0
        var maxIsoPacket = 0
        var hasRawDataSub = false

        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                if (intf.interfaceProtocol > uacProtocol) {
                    uacProtocol = intf.interfaceProtocol
                }
                when (intf.interfaceSubclass) {
                    1 -> audioControlCount++
                    2 -> audioStreamCount++
                    else -> Unit
                }
                for (e in 0 until intf.endpointCount) {
                    val ep = intf.getEndpoint(e)
                    endpointCount++
                    if (ep.maxPacketSize > maxIsoPacket) {
                        maxIsoPacket = ep.maxPacketSize
                    }
                }
            } else if (intf.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC) {
                hasRawDataSub = true
            }
        }

        val uacVersion = when (uacProtocol) {
            0x20 -> "USB Audio Class 2.0 (UAC2)"
            0x30 -> "USB Audio Class 3.0 (UAC3)"
            0x00 -> "USB Audio Class 1.0 (UAC1)"
            else -> "USB Audio Class (Protocol 0x${Integer.toHexString(uacProtocol)})"
        }
        val summary = "$uacVersion • AC=$audioControlCount, AS=$audioStreamCount, EPs=$endpointCount, MaxIso=${maxIsoPacket}B"
        val detail = "Read from Android UsbManager descriptors (UsbInterface / UsbEndpoint) without claiming kernel audio interface."
        return ParsedUsbDescriptors(
            classLabel = uacVersion,
            detail = detail,
            interfaceSummary = summary,
            mentionsDsdOrRawData = hasRawDataSub
        )
    }

    private fun readSystemPropertySafe(key: String): String? {
        return try {
            val cls = Class.forName("android.os.SystemProperties")
            val getMethod = cls.getMethod("get", String::class.java)
            val result = getMethod.invoke(null, key) as? String
            result?.takeIf { it.isNotBlank() }
        } catch (_: Throwable) {
            null
        }
    }

    companion object {
        fun formatKhz(rateHz: Int): String {
            if (rateHz <= 0) return "—"
            return if (rateHz % 1000 == 0) {
                "${rateHz / 1000} kHz"
            } else {
                String.format(Locale.US, "%.1f kHz", rateHz / 1000.0)
            }
        }

        @JvmStatic
        fun evaluateUsbBitPerfectVerdict(
            isConnected: Boolean,
            hasBitPerfectConfigs: Boolean,
            isStreamActive: Boolean,
            usbStatus: UsbBitPerfectStatus
        ): UsbBitPerfectVerdict {
            if (!isConnected) return UsbBitPerfectVerdict.NOT_BIT_PERFECT
            return when (usbStatus) {
                UsbBitPerfectStatus.USB_BIT_PERFECT -> UsbBitPerfectVerdict.VERIFIED_BIT_PERFECT
                UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT -> UsbBitPerfectVerdict.VERIFIED_BIT_PERFECT
                UsbBitPerfectStatus.USB_GENERIC_DSP -> UsbBitPerfectVerdict.NOT_BIT_PERFECT
                UsbBitPerfectStatus.USB_GENERIC_PERMISSION_NEEDED -> UsbBitPerfectVerdict.BIT_PERFECT_CAPABILITY_AVAILABLE
                UsbBitPerfectStatus.USB_STANDARD -> if (!isStreamActive && hasBitPerfectConfigs) {
                    UsbBitPerfectVerdict.BIT_PERFECT_CAPABILITY_AVAILABLE
                } else if (hasBitPerfectConfigs) {
                    UsbBitPerfectVerdict.BIT_PERFECT_CAPABILITY_AVAILABLE
                } else {
                    UsbBitPerfectVerdict.NOT_BIT_PERFECT
                }
                UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK -> if (hasBitPerfectConfigs) {
                    UsbBitPerfectVerdict.BIT_PERFECT_CAPABILITY_AVAILABLE
                } else {
                    UsbBitPerfectVerdict.NOT_BIT_PERFECT
                }
                UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE -> UsbBitPerfectVerdict.NOT_BIT_PERFECT
                UsbBitPerfectStatus.USB_DISCONNECTED -> UsbBitPerfectVerdict.NOT_BIT_PERFECT
            }
        }

        @JvmStatic
        fun evaluateBypassAudit(
            telemetry: StreamRuntimeTelemetry?,
            settings: AudiophileSettings,
            dspSettings: DspSettings,
            stemSettings: StemSettings,
            usbInfo: UsbAudioDeviceInfo,
            isBtRoute: Boolean,
            isUsbRoute: Boolean,
            analogVolumeFraction: Float
        ): MixerEffectsBypassReport {
            val isStreamActive = telemetry != null && telemetry.isStreamActive
            val isExclusive = telemetry?.audioApi == "AAudio" && telemetry.actualSharingMode == "EXCLUSIVE"
            val isUsbGeneric = isUsbRoute && (telemetry?.isUsbGenericActive == true ||
                usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT ||
                usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_GENERIC_DSP)
            val isUsbBp = isUsbRoute && usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_BIT_PERFECT
            val wantsMixerBypass = settings.isBitPerfectEnabled || settings.bypassDeviceDsp || settings.isMmapExclusiveEnabled || isUsbGeneric

            // 1. Android Mixer Bypass
            val mixerState: BypassTruthState
            val mixerSummary: String
            when {
                isBtRoute -> {
                    mixerState = BypassTruthState.NOT_SUPPORTED
                    mixerSummary = "Bluetooth A2DP audio requires Android bt_a2dp AudioFlinger encoder thread."
                }
                isUsbGeneric && isStreamActive -> {
                    mixerState = BypassTruthState.VERIFIED_EFFECTIVE
                    mixerSummary = "Verified: Generic Driver (libusb) sends PCM directly over USB-C Host FD, completely bypassing Android AudioFlinger & ALSA."
                }
                !wantsMixerBypass -> {
                    mixerState = BypassTruthState.NOT_SUPPORTED
                    mixerSummary = "Mixer bypass is disabled in Auris Engine Settings."
                }
                !isStreamActive -> {
                    mixerState = BypassTruthState.REQUESTED
                    mixerSummary = "Requested via Settings; AudioFlinger bypass is only verifiable once stream opens."
                }
                isUsbBp -> {
                    mixerState = BypassTruthState.VERIFIED_EFFECTIVE
                    mixerSummary = "Verified: Android 14+ AudioMixerAttributes BIT_PERFECT active on USB DAC."
                }
                isExclusive -> {
                    mixerState = BypassTruthState.VERIFIED_EFFECTIVE
                    mixerSummary = "Verified: AAudio EXCLUSIVE stream bypasses Android AudioFlinger shared mixer."
                }
                else -> {
                    mixerState = BypassTruthState.NOT_SUPPORTED
                    mixerSummary = "Active stream runs in ${telemetry?.audioApi ?: "AudioTrack"} SHARED/DEFAULT mode through AudioFlinger."
                }
            }

            // 2. Android Audio Effects
            val dspFree = !dspSettings.isMasterDspEnabled && !(stemSettings.isEnabled && stemSettings.modifiesPcm)
            val effectsState: BypassTruthState
            val effectsSummary: String
            when {
                !dspFree -> {
                    effectsState = BypassTruthState.NOT_SUPPORTED
                    effectsSummary = "Auris in-app EQ/DSP or 4-Stem processing is modifying PCM samples."
                }
                isUsbBp || isExclusive || (isUsbGeneric && isStreamActive) -> {
                    effectsState = BypassTruthState.VERIFIED_EFFECTIVE
                    effectsSummary = "Auris DSP bypassed AND stream bypasses global Android AudioEffect session mixer."
                }
                settings.bypassDeviceDsp -> {
                    effectsState = BypassTruthState.ACCEPTED_BY_SYSTEM
                    effectsSummary = "No AudioEffect session attached by Auris; global system effects on SHARED mixer remain vendor-controlled."
                }
                else -> {
                    effectsState = BypassTruthState.UNKNOWN
                    effectsSummary = "Bypass system effects preference disabled."
                }
            }

            // 3. OEM Sound Enhancements (Dolby Atmos, Dirac, DTS, Samsung Adapt Sound, Xiaomi Mi Sound, etc.)
            val oemState: BypassTruthState = when {
                isUsbBp || (isUsbGeneric && isStreamActive) -> BypassTruthState.VERIFIED_EFFECTIVE
                isExclusive -> BypassTruthState.ACCEPTED_BY_SYSTEM
                else -> BypassTruthState.NOT_EXPOSED
            }
            val oemSummary = when {
                isUsbGeneric && isStreamActive ->
                    "Direct libusb USB Host isochronous transfer bypasses vendor Android Audio HAL and OEM sound effects completely."
                oemState == BypassTruthState.VERIFIED_EFFECTIVE ->
                    "USB BIT_PERFECT mixer path bypasses framework output effects per AOSP design."
                oemState == BypassTruthState.ACCEPTED_BY_SYSTEM ->
                    "AAudio EXCLUSIVE requested direct HAL path; post-HAL vendor DSP inside proprietary firmware cannot be queried."
                else ->
                    "OEM system-wide sound enhancements (Dolby, Dirac, DTS, vendor HAL DSP) are opaque to non-root Android apps."
            }

            // 4. Android Digital Volume Scaling
            val isUnity = analogVolumeFraction >= 0.999f || settings.bypassAndroidVolume
            val volState: BypassTruthState
            val volSummary: String
            when {
                isBtRoute -> {
                    volState = BypassTruthState.NOT_SUPPORTED
                    volSummary = "Bluetooth volume is governed by Android media stream / AVRCP gain stage."
                }
                !isUnity -> {
                    volState = BypassTruthState.NOT_SUPPORTED
                    volSummary = "App / Android stream volume is attenuated below 100% (0.0 dBFS)."
                }
                settings.bypassAndroidVolume -> {
                    volState = BypassTruthState.VERIFIED_EFFECTIVE
                    volSummary = "Auris stream gain locked at unity 1.0 (0.0 dBFS); downstream OS/HAL attenuation beyond app stream is not exposed."
                }
                else -> {
                    volState = BypassTruthState.ACCEPTED_BY_SYSTEM
                    volSummary = "Stream volume at 100%; enable Bypass Android Digital Volume to lock 0.0 dBFS."
                }
            }

            return MixerEffectsBypassReport(
                entries = listOf(
                    BypassAuditEntry(
                        title = "Android Mixer Bypass",
                        state = mixerState,
                        summary = mixerSummary,
                        technicalLimitationNote = "Requires AAudio EXCLUSIVE or Android 14+ USB AudioMixerAttributes BIT_PERFECT."
                    ),
                    BypassAuditEntry(
                        title = "Android Audio Effects",
                        state = effectsState,
                        summary = effectsSummary,
                        technicalLimitationNote = "Non-root apps cannot enumerate or turn off global AudioEffects registered by OEM system services on SHARED mixes."
                    ),
                    BypassAuditEntry(
                        title = "OEM Sound Enhancements",
                        state = oemState,
                        summary = oemSummary,
                        technicalLimitationNote = "Proprietary vendor HAL tuning (Dolby/Dirac/SRS/DTS/speaker protection) executes inside system_server or audio HAL without public query APIs."
                    ),
                    BypassAuditEntry(
                        title = "Android Digital Volume Scaling",
                        state = volState,
                        summary = volSummary,
                        technicalLimitationNote = "Auris enforces 1.0 unity float/integer gain on its stream, while hardware DAC attenuation or OS AudioFlinger master volume remains outside app control unless USB BIT_PERFECT is active."
                    )
                )
            )
        }

        @JvmStatic
        fun evaluateBluetoothRangeFactors(): List<String> = listOf(
            "Wireless distance is governed by real-world 2.4 GHz RF attenuation, body/wall obstructions, antenna tuning, and Wi-Fi/BLE interference—not by Bluetooth version number alone.",
            "Higher-bitrate codecs (LDAC 990 kbps, aptX Adaptive) require higher signal-to-noise ratio and shorten stable range compared with AAC/SBC under congested RF conditions.",
            "Android public AudioManager APIs do not expose live A2DP RSSI, TX power, or packet retransmission counters to regular apps, so Auris never estimates distance in meters or fake signal bars."
        )

        @JvmStatic
        fun buildAudioQualitySpecs(
            currentTrack: Track?,
            telemetry: StreamRuntimeTelemetry?,
            isUsbConnected: Boolean
        ): AudioQualitySpecReport {
            val activeBits = if (telemetry != null && telemetry.actualEncoding != 0) {
                UsbAudioManager.encodingBitDepth(telemetry.actualEncoding)
            } else {
                0
            }
            val theoreticalPcmCeiling = if (activeBits > 0) {
                val maxFloorDb = activeBits * 6.02f
                String.format(Locale.US, "Digital PCM Floor ~ -%.1f dBFS (%d-bit Quantization Only)", maxFloorDb, activeBits)
            } else {
                "Not Exposed"
            }

            val metrics = listOf(
                AudioQualityMetric(
                    metricName = "THD+N (Total Harmonic Distortion + Noise)",
                    value = "Not Exposed",
                    provenance = MeasurementProvenance.NOT_EXPOSED,
                    note = "Requires external audio analyzer (APx / oscilloscope); never exposed by Android AudioFormat."
                ),
                AudioQualityMetric(
                    metricName = "SNR (Signal-to-Noise Ratio)",
                    value = "Not Exposed",
                    provenance = MeasurementProvenance.NOT_EXPOSED,
                    note = "Analog output SNR depends on DAC/amp stage; Android only exposes digital PCM container format."
                ),
                AudioQualityMetric(
                    metricName = "Dynamic Range",
                    value = "Not Exposed",
                    provenance = MeasurementProvenance.NOT_EXPOSED,
                    note = if (activeBits > 0) "Analog DR Not Exposed. ($theoreticalPcmCeiling)" else "Analog DR requires physical measurement."
                ),
                AudioQualityMetric(
                    metricName = "Output Impedance",
                    value = "Not Exposed",
                    provenance = MeasurementProvenance.NOT_EXPOSED,
                    note = if (isUsbConnected) "External USB DAC output impedance is not transmitted in USB Audio Class descriptors." else "Internal headphone/speaker impedance is not exposed by Android OS."
                ),
                AudioQualityMetric(
                    metricName = "Max Output Voltage (Vrms)",
                    value = "Not Exposed",
                    provenance = MeasurementProvenance.NOT_EXPOSED,
                    note = "Physical analog swing (Vrms) cannot be read by software APIs."
                ),
                AudioQualityMetric(
                    metricName = "Max Output Power (mW)",
                    value = "Not Exposed",
                    provenance = MeasurementProvenance.NOT_EXPOSED,
                    note = "Load power (mW @ Ohm) cannot be inspected from Android audio endpoints."
                ),
                AudioQualityMetric(
                    metricName = "Frequency Response",
                    value = "Not Exposed",
                    provenance = MeasurementProvenance.NOT_EXPOSED,
                    note = if (telemetry != null && telemetry.actualSampleRate > 0) {
                        "Analog FR Not Exposed (Digital Nyquist limit: ${formatKhz(telemetry.actualSampleRate / 2)} at ${formatKhz(telemetry.actualSampleRate)} sample rate)."
                    } else {
                        "Analog frequency response sweep is not exposed by Android OS."
                    }
                )
            )
            return AudioQualitySpecReport(metrics = metrics)
        }
    }
}
