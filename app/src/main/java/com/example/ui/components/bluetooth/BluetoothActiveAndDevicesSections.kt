package com.example.ui.components.bluetooth

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.bluetooth.BluetoothAudioDevice
import com.example.audio.bluetooth.BluetoothBitrateProvenance
import com.example.audio.bluetooth.BluetoothDiscoveryStatus
import com.example.audio.bluetooth.BluetoothPermissionState
import com.example.audio.bluetooth.NearbyBluetoothDevice
import com.example.audio.bluetooth.PairedBluetoothAudioDevice
import com.example.audio.capabilities.BluetoothCapabilityDiagnostics
import com.example.ui.components.cinencciGlassPanel
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ActiveConnectionSection(
    connectedDevice: BluetoothAudioDevice?,
    btDiagnostics: BluetoothCapabilityDiagnostics?
) {
    val palette = CinencciColors

    if (connectedDevice != null && connectedDevice.isConnected) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(
                    shape = RoundedCornerShape(16.dp),
                    borderColor = palette.electricCyan.copy(alpha = 0.5f)
                )
                .padding(16.dp)
                .testTag("bt_active_device_card")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        BtCategoryIconBadge(connectedDevice.category, palette.electricCyan)
                        Column {
                            Text(
                                text = connectedDevice.name,
                                color = palette.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = connectedDevice.category.label,
                                color = palette.textTertiary,
                                fontSize = 11.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                    BtStatusPill("CONNECTED", palette.bitPerfectEmerald)
                }
                Text(
                    text = connectedDevice.connectionStatus,
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }
    } else {
        BtEmptyOrNoticeCard(
            icon = Icons.Default.BluetoothDisabled,
            title = "No Bluetooth Audio Device Active",
            message = "Connect Bluetooth headphones or a receiver via Android settings to inspect live audio telemetry."
        )
    }

    BtSectionLabel("AUDIO ROUTE & HARDWARE TELEMETRY")

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
            BtInfoRow("Device Category", connectedDevice?.category?.label ?: "—")
            HorizontalDivider(color = palette.glassBorder)
            BtInfoRow(
                "Bluetooth Profile",
                connectedDevice?.profileLabel ?: btDiagnostics?.supportedProfiles?.value ?: "Not Exposed"
            )
            HorizontalDivider(color = palette.glassBorder)
            BtInfoRow(
                "Active Audio Route",
                connectedDevice?.activeRouteLabel ?: "Not Active"
            )
            HorizontalDivider(color = palette.glassBorder)
            val ratesText = when {
                connectedDevice == null -> "—"
                connectedDevice.supportedSampleRatesHz.isNotEmpty() ->
                    connectedDevice.supportedSampleRatesHz.joinToString(", ") {
                        val khz = it / 1000.0
                        if (khz % 1.0 == 0.0) "${khz.toInt()} kHz" else String.format(Locale.US, "%.1f kHz", khz)
                    }
                connectedDevice.sampleRateHz > 0 ->
                    String.format(Locale.US, "%.1f kHz", connectedDevice.sampleRateHz / 1000.0)
                else -> "Not Exposed"
            }
            BtInfoRow("Supported Sample Rates", ratesText)
            HorizontalDivider(color = palette.glassBorder)
            val encodingsText = when {
                connectedDevice == null -> "—"
                connectedDevice.availablePcmEncodings.isNotEmpty() ->
                    connectedDevice.availablePcmEncodings.joinToString(", ")
                else -> "Not Exposed"
            }
            BtInfoRow("Available PCM Encodings", encodingsText)
            HorizontalDivider(color = palette.glassBorder)
            BtInfoRow(
                "Channel Configuration",
                connectedDevice?.channelConfigLabel ?: "—"
            )
            HorizontalDivider(color = palette.glassBorder)
            val codecValue = when {
                connectedDevice == null -> "—"
                connectedDevice.isCodecVerifiedByStack -> "${connectedDevice.negotiatedCodec} (Stack Verified)"
                else -> "Not Exposed"
            }
            BtInfoRow(
                label = "Negotiated Codec",
                value = codecValue,
                highlight = connectedDevice?.isCodecVerifiedByStack == true
            )
            if (!connectedDevice?.availableCodecsSummary.isNullOrBlank() && connectedDevice?.isCodecVerifiedByStack == true) {
                HorizontalDivider(color = palette.glassBorder)
                BtInfoRow("Available Codecs", connectedDevice.availableCodecsSummary ?: "Not Exposed")
            }
            HorizontalDivider(color = palette.glassBorder)
            val bitDepthText = when {
                connectedDevice == null -> "—"
                connectedDevice.isCodecVerifiedByStack && connectedDevice.bitDepth > 0 -> "${connectedDevice.bitDepth}-bit"
                else -> "Not Exposed"
            }
            BtInfoRow("Codec Bit Depth", bitDepthText)
            HorizontalDivider(color = palette.glassBorder)
            val bitrateText = when {
                connectedDevice == null -> "—"
                connectedDevice.isCodecVerifiedByStack &&
                    connectedDevice.bitrateProvenance == BluetoothBitrateProvenance.STACK_REPORTED &&
                    connectedDevice.bitrateKbps > 0 ->
                    "${connectedDevice.bitrateKbps} kbps (Stack Reported)"
                connectedDevice.isCodecVerifiedByStack &&
                    connectedDevice.bitrateProvenance == BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG &&
                    connectedDevice.bitrateKbps > 0 ->
                    "~${connectedDevice.bitrateKbps} kbps (Estimated)"
                else -> "Not Exposed"
            }
            BtInfoRow(
                label = "Transmission Bitrate",
                value = bitrateText,
                highlight = connectedDevice?.isCodecVerifiedByStack == true && (connectedDevice.bitrateKbps > 0)
            )
            if (connectedDevice != null && connectedDevice.bitrateDetail.isNotBlank()) {
                Text(
                    text = connectedDevice.bitrateDetail,
                    color = palette.textTertiary,
                    fontSize = 10.5.sp,
                    lineHeight = 14.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            HorizontalDivider(color = palette.glassBorder)
            BtInfoRow(
                "Connected-Link RSSI",
                connectedDevice?.connectedLinkRssiDbm?.let { "$it dBm" } ?: "Not Exposed"
            )
            HorizontalDivider(color = palette.glassBorder)
            BtInfoRow("Bluetooth PHY", connectedDevice?.bluetoothPhyLabel ?: "Not Exposed")
            HorizontalDivider(color = palette.glassBorder)
            BtInfoRow("Retransmission Stats", connectedDevice?.packetRetransmissionStats ?: "Not Exposed")
            HorizontalDivider(color = palette.glassBorder)
            BtInfoRow(
                "A2DP Buffer Latency",
                when {
                    connectedDevice == null -> "—"
                    connectedDevice.latencyMs > 0 -> "~${connectedDevice.latencyMs} ms"
                    else -> "Not Exposed"
                }
            )
        }
    }

    BtSectionLabel("RANGE & WIRELESS STABILITY")
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = btDiagnostics?.rangeAndStabilitySummary
                    ?: "Android does not expose real-time radio distance or link packet statistics through unprivileged audio APIs.",
                color = palette.textSecondary,
                fontSize = 11.sp,
                lineHeight = 15.5.sp,
                fontFamily = PlusJakartaSans
            )
            val factors = btDiagnostics?.rangeAndStabilityFactors?.takeIf { it.isNotEmpty() } ?: listOf(
                "2.4 GHz congestion, walls, and body shielding affect stability.",
                "Higher-bitrate codecs require cleaner signal-to-noise ratio than SBC/AAC."
            )
            factors.forEach { factor ->
                Text(
                    text = "• $factor",
                    color = palette.textTertiary,
                    fontSize = 10.5.sp,
                    lineHeight = 14.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }
    }
}

@Composable
internal fun PairedDevicesSection(
    permissionState: BluetoothPermissionState,
    pairedDevices: List<PairedBluetoothAudioDevice>,
    unclassifiedDevices: List<PairedBluetoothAudioDevice>,
    excludedNonAudioCount: Int,
    onRequestConnectPermission: () -> Unit,
    onSelectPreferred: (PairedBluetoothAudioDevice) -> Unit,
    onClearPreferred: () -> Unit,
    onOpenSystemBluetoothSettings: () -> Unit = {}
) {
    val palette = CinencciColors
    var showUnclassified by remember { mutableStateOf(false) }

    when {
        !permissionState.isBluetoothSupported -> {
            BtEmptyOrNoticeCard(
                icon = Icons.Default.BluetoothDisabled,
                title = "Bluetooth Unavailable",
                message = "This device does not report a Bluetooth adapter."
            )
        }
        !permissionState.hasConnectPermission -> {
            BtPermissionDeniedCard(
                title = "Paired Device Access Needed",
                description = if (permissionState.connectPermissionDenied) {
                    "BLUETOOTH_CONNECT was declined. Active-connection telemetry still works; grant access to list paired audio devices."
                } else {
                    "Allow BLUETOOTH_CONNECT to view paired audio devices, bond states, and connection status."
                },
                buttonLabel = "Allow Paired Device Access",
                testTag = "bt_request_connect_permission_btn",
                onRequestPermission = onRequestConnectPermission
            )
        }
        !permissionState.isBluetoothEnabled -> {
            BtEmptyOrNoticeCard(
                icon = Icons.Default.BluetoothDisabled,
                title = "Bluetooth Is Off",
                message = "Turn on Bluetooth in Android settings to view paired audio device status."
            )
        }
        else -> {
            val activeDevices = remember(pairedDevices, unclassifiedDevices) {
                (pairedDevices + unclassifiedDevices).filter {
                    it.connectionState == com.example.audio.bluetooth.BluetoothBondConnectionState.PAIRED_CONNECTED
                }
            }
            if (activeDevices.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(14.dp),
                            borderColor = palette.bitPerfectEmerald.copy(alpha = 0.55f)
                        )
                        .padding(12.dp)
                        .testTag("bt_active_summary_banner")
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        BtStatusPill(
                            text = if (activeDevices.size == 1) "ACTIVE BLUETOOTH DEVICE" else "${activeDevices.size} ACTIVE BLUETOOTH DEVICES",
                            color = palette.bitPerfectEmerald
                        )
                        Text(
                            text = activeDevices.joinToString(" · ") { it.name },
                            color = palette.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            BtSectionLabel("PAIRED AUDIO DEVICES (${pairedDevices.size})")

            if (pairedDevices.isEmpty()) {
                BtEmptyOrNoticeCard(
                    icon = Icons.Default.BluetoothDisabled,
                    title = "No Paired Audio Devices Found",
                    message = "Pair headphones, earbuds, speakers, or a Bluetooth receiver in Android settings. Non-audio peripherals are filtered out."
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    pairedDevices.forEach { device ->
                        PairedDeviceRow(
                            device = device,
                            onTogglePreferred = {
                                if (device.isPreferred) onClearPreferred() else onSelectPreferred(device)
                            }
                        )
                    }
                }
            }

            if (unclassifiedDevices.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { showUnclassified = !showUnclassified }
                        .padding(vertical = 4.dp)
                        .testTag("bt_toggle_unclassified_row"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Other / Unclassified (${unclassifiedDevices.size})",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                    Icon(
                        imageVector = if (showUnclassified) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showUnclassified) "Collapse" else "Expand",
                        tint = palette.textSecondary
                    )
                }
                if (showUnclassified) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        unclassifiedDevices.forEach { device ->
                            PairedDeviceRow(
                                device = device,
                                onTogglePreferred = {
                                    if (device.isPreferred) onClearPreferred() else onSelectPreferred(device)
                                }
                            )
                        }
                    }
                }
            }

            if (excludedNonAudioCount > 0) {
                Text(
                    text = "$excludedNonAudioCount non-audio paired peripheral(s) hidden from the audio inventory.",
                    color = palette.textTertiary,
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairedDeviceRow(
    device: PairedBluetoothAudioDevice,
    onTogglePreferred: () -> Unit
) {
    val palette = CinencciColors
    val isActive = device.connectionState == com.example.audio.bluetooth.BluetoothBondConnectionState.PAIRED_CONNECTED
    val badgeColor = stateBadgeColor(device.connectionState)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(14.dp),
                borderColor = when {
                    isActive -> palette.bitPerfectEmerald.copy(alpha = 0.6f)
                    device.isPreferred -> palette.electricCyan.copy(alpha = 0.55f)
                    else -> palette.glassBorder
                }
            )
            .padding(12.dp)
            .testTag("bt_paired_device_${device.address}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BtCategoryIconBadge(device.category, if (device.isPreferred) palette.electricCyan else badgeColor)
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = device.name,
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${device.category.label} · ${device.profileSummary}",
                        color = palette.textTertiary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Box(
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(48.dp)
                        .clickable { onTogglePreferred() }
                        .testTag("bt_set_preferred_${device.address}"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (device.isPreferred) Icons.Default.Star else Icons.Outlined.StarBorder,
                        contentDescription = if (device.isPreferred) "Clear preferred device" else "Set as preferred device",
                        tint = if (device.isPreferred) palette.electricCyan else palette.textTertiary,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BtStatusPill(device.connectionState.label, badgeColor)
                if (isActive) {
                    BtStatusPill("ACTIVE", palette.bitPerfectEmerald)
                }
                if (device.isPreferred) {
                    BtStatusPill("PREFERRED", palette.electricCyan)
                }
                if (device.previouslyConnectedInCinencci) {
                    val ts = formatBluetoothTimestamp(device.lastConnectedEpochMs)
                    BtStatusPill(
                        if (ts.isNotEmpty()) "Previously connected · $ts" else "Previously connected",
                        palette.textSecondary
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NearbyDevicesSection(
    permissionState: BluetoothPermissionState,
    nearbyDevices: List<NearbyBluetoothDevice>,
    discoveryStatus: BluetoothDiscoveryStatus,
    discoveryError: String?,
    bondingAddresses: Set<String> = emptySet(),
    actionNotice: String? = null,
    onRequestScanPermission: () -> Unit,
    onStartScan: () -> Unit,
    onStopScan: () -> Unit,
    onRefreshScan: () -> Unit,
    onPairDevice: (String) -> Unit = {},
    onOpenSystemBluetoothSettings: () -> Unit = {}
) {
    val palette = CinencciColors
    var showOther by remember { mutableStateOf(false) }

    val likelyAudio = remember(nearbyDevices) {
        nearbyDevices.filter { it.category.isPrimaryAudio }
    }
    val unclassified = remember(nearbyDevices) {
        nearbyDevices.filter { it.category.isUncertainOrOther }
    }

    when {
        !permissionState.isBluetoothSupported -> {
            BtEmptyOrNoticeCard(
                icon = Icons.Default.BluetoothDisabled,
                title = "Bluetooth Unavailable",
                message = "This device does not support Bluetooth discovery."
            )
        }
        !permissionState.hasScanPermission -> {
            val permLabel = if (permissionState.requiresLegacyLocationForScan) {
                "Allow Coarse Location for Scan"
            } else {
                "Allow Nearby Device Scan"
            }
            val desc = if (permissionState.requiresLegacyLocationForScan) {
                "Android 11 and below require location permission to deliver classic Bluetooth discovery results. Cinencci never tracks your location."
            } else if (permissionState.scanPermissionDenied) {
                "BLUETOOTH_SCAN was declined. Grant it to run user-initiated nearby Bluetooth audio scans."
            } else {
                "Grant BLUETOOTH_SCAN when you want to discover nearby Bluetooth audio devices. Cinencci never scans continuously in the background."
            }
            BtPermissionDeniedCard(
                title = "Scan Permission Required",
                description = desc,
                buttonLabel = permLabel,
                testTag = "bt_request_scan_permission_btn",
                onRequestPermission = onRequestScanPermission
            )
        }
        !permissionState.isBluetoothEnabled -> {
            BtEmptyOrNoticeCard(
                icon = Icons.Default.BluetoothDisabled,
                title = "Bluetooth Is Off",
                message = "Turn on Bluetooth in Android settings before scanning for nearby devices."
            )
        }
        else -> {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (discoveryStatus == BluetoothDiscoveryStatus.SCANNING) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = palette.electricCyan
                        )
                    }
                    Text(
                        text = discoveryStatus.label,
                        color = if (discoveryStatus == BluetoothDiscoveryStatus.SCANNING) palette.electricCyan else palette.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            if (!discoveryError.isNullOrBlank()) {
                Text(
                    text = discoveryError,
                    color = palette.tubeAmber,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (discoveryStatus == BluetoothDiscoveryStatus.SCANNING) {
                    Button(
                        onClick = onStopScan,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.interactiveSurface,
                            contentColor = palette.textPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bt_stop_scan_btn")
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Stop Scan", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }
                } else {
                    Button(
                        onClick = onStartScan,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.electricCyan,
                            contentColor = palette.accentOnPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bt_start_scan_btn")
                    ) {
                        Icon(Icons.Default.BluetoothSearching, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Start Scan", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }
                }

                OutlinedButton(
                    onClick = onRefreshScan,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("bt_refresh_scan_btn")
                ) {
                    Icon(
                        Icons.Default.Refresh,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        "Refresh Results",
                        color = palette.electricCyan,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            if (!actionNotice.isNullOrBlank()) {
                Text(
                    text = actionNotice,
                    color = palette.electricCyan,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.testTag("bt_action_notice_text")
                )
            }

            Text(
                text = "Tap Pair & Connect on a discovered device to send an official Android pairing request. Already-paired devices switch audio output in System Bluetooth.",
                color = palette.textTertiary,
                fontSize = 10.5.sp,
                lineHeight = 14.5.sp,
                fontFamily = PlusJakartaSans
            )

            BtSectionLabel("LIKELY AUDIO DEVICES (${likelyAudio.size})")
            if (likelyAudio.isEmpty()) {
                BtEmptyOrNoticeCard(
                    icon = Icons.Default.BluetoothSearching,
                    title = if (discoveryStatus == BluetoothDiscoveryStatus.SCANNING) "Listening for Audio Devices..." else "No Nearby Audio Devices",
                    message = "Put headphones or speakers into pairing/discoverable mode and tap Start Scan."
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    likelyAudio.forEach { dev ->
                        NearbyDeviceRow(
                            device = dev,
                            isBonding = bondingAddresses.contains(dev.address.uppercase()),
                            onPairClick = { onPairDevice(dev.address) },
                            onOpenSystemBtClick = onOpenSystemBluetoothSettings
                        )
                    }
                }
            }

            if (unclassified.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clickable { showOther = !showOther }
                        .padding(vertical = 4.dp)
                        .testTag("bt_nearby_toggle_other"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Other / Unclassified (${unclassified.size})",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                    Icon(
                        imageVector = if (showOther) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = if (showOther) "Collapse" else "Expand",
                        tint = palette.textSecondary
                    )
                }
                if (showOther) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        unclassified.forEach { dev ->
                            NearbyDeviceRow(
                                device = dev,
                                isBonding = bondingAddresses.contains(dev.address.uppercase()),
                                onPairClick = { onPairDevice(dev.address) },
                                onOpenSystemBtClick = onOpenSystemBluetoothSettings
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NearbyDeviceRow(
    device: NearbyBluetoothDevice,
    isBonding: Boolean = false,
    onPairClick: () -> Unit = {},
    onOpenSystemBtClick: () -> Unit = {}
) {
    val palette = CinencciColors
    val isPaired = device.bondStateLabel.equals("Paired", ignoreCase = true)
    val isPairing = isBonding || device.bondStateLabel.equals("Pairing", ignoreCase = true)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(14.dp))
            .padding(12.dp)
            .testTag("bt_nearby_device_${device.address}")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                BtCategoryIconBadge(device.category, if (isPaired) palette.electricCyan else palette.textSecondary)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = device.name,
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        BtStatusPill(device.category.label, palette.textSecondary)
                        BtStatusPill(device.bondStateLabel, if (isPaired) palette.bitPerfectEmerald else palette.electricCyan)
                        device.rssiDbm?.let { rssi ->
                            BtStatusPill("$rssi dBm", palette.textTertiary)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                if (isPaired) {
                    OutlinedButton(
                        onClick = onOpenSystemBtClick,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bt_open_settings_${device.address}")
                    ) {
                        Text(
                            text = "Switch in BT Settings",
                            color = palette.electricCyan,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                } else {
                    Button(
                        onClick = onPairClick,
                        enabled = !isPairing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.electricCyan,
                            contentColor = palette.accentOnPrimary
                        ),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bt_pair_device_${device.address}")
                    ) {
                        if (isPairing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = palette.accentOnPrimary
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pairing...", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                        } else {
                            Text("Pair & Connect", fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                        }
                    }
                }
            }
        }
    }
}
