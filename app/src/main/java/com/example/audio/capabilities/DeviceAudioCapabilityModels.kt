package com.example.audio.capabilities

import android.os.Build

/**
 * Truthful classification separating OEM claims, framework APIs, HAL capabilities,
 * stream open parameters, and verified hardware output.
 */
enum class CapabilityClassification(val label: String) {
    MANUFACTURER_SPECIFIED("Manufacturer Specified"),
    FRAMEWORK_REPORTED("Framework Reported"),
    HAL_ADVERTISED("HAL Advertised"),
    SUCCESSFULLY_OPENED("Successfully Opened"),
    VERIFIED_OUTPUT("Verified Output"),
    UNSUPPORTED("Unsupported"),
    NOT_EXPOSED("Not Exposed"),
    UNKNOWN("Unknown")
}

/**
 * Truthful bypass audit status distinguishing request from system acceptance and verification.
 */
enum class BypassTruthState(val label: String) {
    REQUESTED("Requested"),
    ACCEPTED_BY_SYSTEM("Accepted by System"),
    VERIFIED_EFFECTIVE("Verified Effective"),
    NOT_SUPPORTED("Not Supported"),
    NOT_EXPOSED("Not Exposed"),
    UNKNOWN("Unknown")
}

/**
 * Strict provenance classification for analog/audio measurement specs (THD+N, SNR, etc.).
 * Android AudioFormat APIs do NOT expose analog lab measurements.
 */
enum class MeasurementProvenance(val label: String) {
    MANUFACTURER_SPECIFICATION("Manufacturer Specification"),
    INDEPENDENT_LAB_MEASUREMENT("Independent Lab Measurement"),
    CINENCCI_MEASUREMENT("Cinencci Measurement"),
    NOT_EXPOSED("Not Exposed")
}

enum class UsbBitPerfectVerdict(val label: String) {
    VERIFIED_BIT_PERFECT("VERIFIED BIT-PERFECT"),
    NOT_BIT_PERFECT("NOT BIT-PERFECT"),
    BIT_PERFECT_CAPABILITY_AVAILABLE("BIT-PERFECT CAPABILITY AVAILABLE"),
    UNKNOWN_NOT_VERIFIABLE("UNKNOWN / NOT VERIFIABLE")
}

data class ProvenancedValue(
    val value: String,
    val classification: CapabilityClassification,
    val detail: String = ""
)

/**
 * Explicitly distinguishes the 7 pipeline format stages so internal float DSP precision,
 * source file specs, framework caps, and verified sink hardware output are never conflated.
 */
data class PipelineFormatDistinction(
    val sourceFileResolution: String = "Idle (No track loaded)",
    val decoderOutputFormat: String = "Idle (MediaCodec inactive)",
    val internalDspPrecision: String = "64-bit Double / 32-bit Float Internal Engine (Never reported as 32-bit hardware output)",
    val frameworkReportedCapabilities: String = "Querying AudioDeviceInfo...",
    val halAdvertisedConfigurations: String = "Not Exposed",
    val successfullyOpenedStreamConfig: String = "Idle (No active output stream)",
    val verifiedFinalHardwareOutput: String = "Idle (Awaiting verified playback stream)"
)

data class AudioProfileSummary(
    val deviceId: Int,
    val deviceName: String,
    val routeKind: String, // e.g., "Internal Speaker", "Wired Analog Headphones", "Line Analog"
    val supportedSampleRates: List<Int>,
    val supportedEncodings: List<String>,
    val channelCounts: List<Int>,
    val maxBitDepth: Int,
    val maxSampleRateHz: Int,
    val classification: CapabilityClassification = CapabilityClassification.FRAMEWORK_REPORTED
)

/**
 * Internal phone / tablet / DAP hardware capabilities, strictly kept separate from external USB DACs.
 */
data class InternalAudioHardwareInfo(
    val manufacturer: String = Build.MANUFACTURER ?: "Unknown",
    val model: String = Build.MODEL ?: "Unknown",
    val hardwareBoard: String = Build.HARDWARE ?: "Unknown",
    val androidVersion: String = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()}",
    val apiLevel: Int = Build.VERSION.SDK_INT,
    val socChipset: ProvenancedValue = ProvenancedValue("Unknown", CapabilityClassification.UNKNOWN),
    val internalCodecOrDac: ProvenancedValue = ProvenancedValue(
        "Not Exposed",
        CapabilityClassification.NOT_EXPOSED,
        "Android user-space APIs do not expose internal SoC codec or integrated DAC silicon model without privileged vendor HAL/root access."
    ),
    val audioHalProfileInfo: ProvenancedValue = ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED),
    val internalProfiles: List<AudioProfileSummary> = emptyList(),
    val speakerCapabilitiesSummary: String = "Standard Android internal speaker route",
    val wiredAnalogCapabilitiesSummary: String = "No 3.5mm / analog wired headset connected",
    val maxVerifiedPcmBitDepth: ProvenancedValue = ProvenancedValue("16-bit PCM", CapabilityClassification.FRAMEWORK_REPORTED),
    val maxVerifiedSampleRate: ProvenancedValue = ProvenancedValue("48000 Hz", CapabilityClassification.FRAMEWORK_REPORTED)
)

/**
 * Honest MMAP & audio transport architecture diagnostics.
 */
data class MmapAndArchitectureDiagnostics(
    val aaudioAvailable: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1,
    val nativeAAudioLoaded: Boolean = false,
    val mmapAvailable: ProvenancedValue = ProvenancedValue("Unknown", CapabilityClassification.UNKNOWN),
    val mmapRequested: Boolean = false,
    val mmapActuallyUsed: Boolean = false,
    val exclusiveRequested: Boolean = false,
    val actualSharingMode: String = "UNKNOWN", // EXCLUSIVE, SHARED, STANDARD, UNKNOWN
    val activeSampleRateHz: Int = 0,
    val activePcmFormat: String = "Idle",
    val hardwareSampleRateHz: Int = 0,
    val hardwareFormatLabel: String = "Not Exposed",
    val activeHalRoute: String = "Idle",
    val framesPerBurst: Int = 0,
    val bufferSizeFrames: Int = 0,
    val bufferCapacityFrames: Int = 0,
    val fallbackOccurred: Boolean = false,
    val fallbackReason: String? = null
)

data class BypassAuditEntry(
    val title: String,
    val state: BypassTruthState,
    val summary: String,
    val technicalLimitationNote: String
)

data class MixerEffectsBypassReport(
    val entries: List<BypassAuditEntry> = emptyList()
)

data class UsbPipelineStageCheck(
    val stageNumber: Int,
    val stageName: String,
    val value: String,
    val status: CapabilityClassification,
    val passesBitPerfect: Boolean? // true = preserved, false = altered/blocked, null = uninspectable
)

/**
 * Comprehensive External USB DAC diagnostics integrated with Android AudioMixerAttributes & USB Host descriptors.
 */
data class UsbCapabilityDiagnostics(
    val isConnected: Boolean = false,
    val deviceName: String = "No External USB DAC Connected",
    val manufacturerName: String = "Not Exposed",
    val usbVendorProductIds: String = "—",
    val usbAudioClassSummary: ProvenancedValue = ProvenancedValue("Not Connected", CapabilityClassification.NOT_EXPOSED),
    val usbInterfaceDetails: String = "No USB Audio Class interface attached.",
    val supportedBitDepths: ProvenancedValue = ProvenancedValue("Not Connected", CapabilityClassification.NOT_EXPOSED),
    val supportedSampleRates: ProvenancedValue = ProvenancedValue("Not Connected", CapabilityClassification.NOT_EXPOSED),
    val supportedChannels: ProvenancedValue = ProvenancedValue("Not Connected", CapabilityClassification.NOT_EXPOSED),
    val usbDescriptorHardwareRates: ProvenancedValue = ProvenancedValue("Not Connected", CapabilityClassification.NOT_EXPOSED),
    val usbDescriptorHardwareBitDepths: ProvenancedValue = ProvenancedValue("Not Connected", CapabilityClassification.NOT_EXPOSED),
    val usbDescriptorHardwareChannels: ProvenancedValue = ProvenancedValue("Not Connected", CapabilityClassification.NOT_EXPOSED),
    val usbDescriptorMaxSampleRateHz: Int = 0,
    val halMaxSampleRateHz: Int = 0,
    val descriptorExceedsHalNotice: String? = null,
    val negotiatedOutputFormat: ProvenancedValue = ProvenancedValue("Idle", CapabilityClassification.UNKNOWN),
    val nativeDsdSupport: ProvenancedValue = ProvenancedValue(
        "Unsupported / Not Exposed",
        CapabilityClassification.NOT_EXPOSED,
        "Android standard AudioDeviceInfo/MediaCodec pipeline outputs PCM; native DoP/DSD passthrough is not exposed by Android USB HAL here."
    ),
    val pcmConversionNeeded: Boolean = false,
    val pcmConversionReason: String = "No active stream",
    val audioMixerAttributesSupported: Boolean = false,
    val bitPerfectVerdict: UsbBitPerfectVerdict = UsbBitPerfectVerdict.NOT_BIT_PERFECT,
    val bitPerfectPipelineStages: List<UsbPipelineStageCheck> = emptyList(),
    val summaryExplanation: String = "Connect a USB-C DAC or OTG USB audio interface to inspect USB Audio Class descriptors and AudioMixerAttributes."
)

/**
 * Honest Bluetooth Audio Capability & Range/Stability diagnostics (zero heuristic brand guessing).
 */
data class BluetoothCapabilityDiagnostics(
    val isConnected: Boolean = false,
    val deviceName: String = "No Bluetooth Audio Sink Connected",
    val bluetoothVersion: ProvenancedValue = ProvenancedValue(
        "Not Exposed",
        CapabilityClassification.NOT_EXPOSED,
        "Android does not expose peer LMP/Bluetooth radio spec revision reliably via unprivileged AudioManager APIs."
    ),
    val supportedProfiles: ProvenancedValue = ProvenancedValue("None Active", CapabilityClassification.NOT_EXPOSED),
    val availableCodecs: ProvenancedValue = ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED),
    val negotiatedCodec: ProvenancedValue = ProvenancedValue("None", CapabilityClassification.UNKNOWN),
    val sampleRate: ProvenancedValue = ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED),
    val bitDepth: ProvenancedValue = ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED),
    val bitrate: ProvenancedValue = ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED),
    val channelMode: ProvenancedValue = ProvenancedValue("Not Exposed", CapabilityClassification.NOT_EXPOSED),
    val phyAndConnectionQuality: ProvenancedValue = ProvenancedValue(
        "Not Exposed",
        CapabilityClassification.NOT_EXPOSED,
        "Bluetooth Classic A2DP RSSI / link packet loss / EDR PHY counters are restricted to privileged system BT stack APIs on Android."
    ),
    val rangeAndStabilityFactors: List<String> = emptyList(),
    val rangeAndStabilitySummary: String = "No active Bluetooth wireless audio route."
)

data class AudioQualityMetric(
    val metricName: String,
    val value: String,
    val provenance: MeasurementProvenance,
    val note: String
)

data class AudioQualitySpecReport(
    val metrics: List<AudioQualityMetric> = emptyList(),
    val disclaimer: String = "Android AudioFormat & AudioDeviceInfo expose digital PCM caps only—never analog stage measurements. Cinencci marks unmeasured analog figures as Not Exposed."
)

data class DeviceCapabilitySummary(
    val activeRouteLabel: String = "Internal Audio Output",
    val routeCategory: String = "INTERNAL",
    val advertisedCapability: String = "16-bit / 48 kHz",
    val frameworkReportedCapability: String = "16-bit / 48 kHz",
    val halProfileCapability: String = "Not Exposed",
    val openedStreamConfig: String = "Idle",
    val verifiedFinalOutput: String = "Idle",
    val srcActive: Boolean = false,
    val srcDetail: String = "Not active (Idle)",
    val ditheringActive: Boolean = false,
    val ditheringDetail: String = "Not required",
    val antiChipmunkExplanation: String = "Cinencci adapts its final PCM output strictly to the active route's verified sample rate and bit depth. When reducing sample rate or bit depth (for example 24-bit/192 kHz onto a 16-bit/48 kHz phone HAL), Cinencci runs anti-aliased windowed-sinc resampling and TPDF dithering in 32-bit/64-bit internal float space before packing to hardware integers—eliminating speed drift, chipmunk pitch, and aliasing hiss."
)

/**
 * Complete Device Audio Capabilities & Output Configuration Inspector snapshot.
 */
data class DeviceAudioCapabilityReport(
    val inspectedAtMs: Long = System.currentTimeMillis(),
    val summary: DeviceCapabilitySummary = DeviceCapabilitySummary(),
    val pipelineDistinction: PipelineFormatDistinction = PipelineFormatDistinction(),
    val internalHardware: InternalAudioHardwareInfo = InternalAudioHardwareInfo(),
    val mmapArchitecture: MmapAndArchitectureDiagnostics = MmapAndArchitectureDiagnostics(),
    val mixerEffectsBypass: MixerEffectsBypassReport = MixerEffectsBypassReport(),
    val usbDiagnostics: UsbCapabilityDiagnostics = UsbCapabilityDiagnostics(),
    val bluetoothDiagnostics: BluetoothCapabilityDiagnostics = BluetoothCapabilityDiagnostics(),
    val audioQualitySpecs: AudioQualitySpecReport = AudioQualitySpecReport()
)
