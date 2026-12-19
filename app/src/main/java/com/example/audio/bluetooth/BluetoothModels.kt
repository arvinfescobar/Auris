package com.example.audio.bluetooth

enum class BluetoothDeviceCategory(
    val label: String,
    val isPrimaryAudio: Boolean,
    val isUncertainOrOther: Boolean = false
) {
    HEADPHONES("Headphones", isPrimaryAudio = true),
    EARPHONES("Wireless Earphones", isPrimaryAudio = true),
    HEADSET("Headset", isPrimaryAudio = true),
    SPEAKER("Bluetooth Speaker", isPrimaryAudio = true),
    SOUNDBAR("Soundbar", isPrimaryAudio = true),
    RECEIVER("Audio Receiver", isPrimaryAudio = true),
    CAR_AUDIO("Car Audio", isPrimaryAudio = true),
    HEARING_AID("Hearing Device", isPrimaryAudio = true),
    UNKNOWN_AUDIO("Unknown Audio", isPrimaryAudio = false, isUncertainOrOther = true),
    OTHER("Other / Unclassified", isPrimaryAudio = false, isUncertainOrOther = true),
    NON_AUDIO("Non-Audio Peripheral", isPrimaryAudio = false)
}

enum class BluetoothBondConnectionState(val label: String) {
    PAIRED_CONNECTED("Paired · Connected"),
    PAIRED_CONNECTING("Paired · Connecting"),
    PAIRED_DISCONNECTED("Paired · Disconnected"),
    PAIRING("Pairing"),
    UNPAIRED("Unpaired"),
    UNKNOWN("Unknown")
}

enum class BluetoothDiscoveryStatus(val label: String) {
    IDLE("Ready to scan"),
    SCANNING("Scanning nearby devices..."),
    STOPPED("Scan stopped"),
    BLUETOOTH_OFF("Bluetooth is turned off"),
    UNAVAILABLE("Bluetooth unavailable on this device"),
    PERMISSION_REQUIRED("Scan permission required"),
    ERROR("Scan could not be started")
}

enum class BluetoothManagerTab(val label: String, val testTag: String) {
    ACTIVE_CONNECTION("Active", "bt_tab_active"),
    PAIRED_DEVICES("Paired", "bt_tab_paired"),
    NEARBY_DEVICES("Nearby", "bt_tab_nearby"),
    PREFERRED_DEVICE("Preferred", "bt_tab_preferred"),
    BEHAVIOR_SAFETY("Safety", "bt_tab_safety")
}

data class BluetoothPermissionState(
    val isBluetoothSupported: Boolean = true,
    val isBluetoothEnabled: Boolean = false,
    val hasConnectPermission: Boolean = false,
    val hasScanPermission: Boolean = false,
    val requiresLegacyLocationForScan: Boolean = false,
    val connectPermissionDenied: Boolean = false,
    val scanPermissionDenied: Boolean = false
)

data class BluetoothAudioDevice(
    val name: String,
    val address: String = "",
    val isConnected: Boolean,
    val isA2dpActive: Boolean,
    val negotiatedCodec: String,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val bitrateKbps: Int,
    val latencyMs: Int,
    val connectionStatus: String,
    val isCodecVerifiedByStack: Boolean = false,
    val availableCodecsSummary: String? = null,
    val bitrateProvenance: BluetoothBitrateProvenance = BluetoothBitrateProvenance.NOT_EXPOSED,
    val bitrateDetail: String = "Dynamic A2DP bitrate not exposed by OS",
    val category: BluetoothDeviceCategory = BluetoothDeviceCategory.UNKNOWN_AUDIO,
    val profileLabel: String = "Not Exposed",
    val activeRouteLabel: String = "Bluetooth Audio Output",
    val supportedSampleRatesHz: List<Int> = emptyList(),
    val availablePcmEncodings: List<String> = emptyList(),
    val channelConfigLabel: String = "Not Exposed",
    val connectedLinkRssiDbm: Int? = null,
    val bluetoothPhyLabel: String = "Not Exposed",
    val packetRetransmissionStats: String = "Not Exposed"
)

data class PairedBluetoothAudioDevice(
    val address: String,
    val name: String,
    val category: BluetoothDeviceCategory,
    val bondState: Int,
    val connectionState: BluetoothBondConnectionState,
    val profileSummary: String,
    val previouslyConnectedInCinencci: Boolean = false,
    val lastConnectedEpochMs: Long? = null,
    val isPreferred: Boolean = false
)

data class NearbyBluetoothDevice(
    val address: String,
    val name: String,
    val category: BluetoothDeviceCategory,
    val isLikelyAudio: Boolean,
    val bondStateLabel: String,
    val rssiDbm: Int? = null,
    val discoveryTimestampMs: Long = System.currentTimeMillis()
)

data class PreferredBluetoothDeviceState(
    val address: String? = null,
    val name: String? = null,
    val category: BluetoothDeviceCategory = BluetoothDeviceCategory.UNKNOWN_AUDIO,
    val isMonitoringEnabled: Boolean = false,
    val connectionState: BluetoothBondConnectionState = BluetoothBondConnectionState.UNKNOWN,
    val lastEventMessage: String? = null,
    val lastEventEpochMs: Long? = null,
    val didMigrateLegacyReconnect: Boolean = false
) {
    val hasSelection: Boolean get() = !address.isNullOrBlank()
}
