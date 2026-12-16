package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.bluetooth.BluetoothAudioDevice
import com.example.audio.bluetooth.BluetoothBitrateProvenance
import com.example.audio.capabilities.BluetoothCapabilityDiagnostics
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BluetoothConnectionSheet(
    connectedDevice: BluetoothAudioDevice?,
    isAutoReconnect: Boolean,
    btDiagnostics: BluetoothCapabilityDiagnostics? = null,
    onToggleAutoReconnect: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.pitchBlack,
        contentColor = palette.textPrimary,
        dragHandle = null,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("bluetooth_connection_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(palette.electricCyan.copy(alpha = 0.15f))
                            .border(1.dp, palette.electricCyan.copy(alpha = 0.4f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.BluetoothAudio,
                            contentDescription = "Bluetooth Engine",
                            tint = palette.electricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "BLUETOOTH CONNECTION",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Audio Transport & Codec Inspector",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh",
                            tint = palette.electricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            // Device Status Card
            if (connectedDevice != null && connectedDevice.isConnected) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(16.dp),
                            borderColor = palette.electricCyan.copy(alpha = 0.5f)
                        )
                        .padding(16.dp)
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
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Headphones,
                                    contentDescription = null,
                                    tint = palette.electricCyan,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = connectedDevice.name,
                                    color = palette.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .cinencciGlassPanel(
                                        shape = RoundedCornerShape(100.dp),
                                        tintColor = palette.bitPerfectEmerald,
                                        tintAlpha = 0.15f,
                                        accentColor = palette.bitPerfectEmerald,
                                        borderColor = palette.bitPerfectEmerald.copy(alpha = 0.4f)
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "CONNECTED",
                                    color = palette.bitPerfectEmerald,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }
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
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.BluetoothDisabled,
                            contentDescription = null,
                            tint = palette.textDisabled,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No Bluetooth Audio Device Active",
                            color = palette.textSecondary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = "Connect Bluetooth headphones or receiver via system settings to engage Bluetooth transport",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Audio Info: Real Negotiated Codec
            Text(
                text = "NEGOTIATED CODEC & HARDWARE TELEMETRY",
                color = palette.electricCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    val codecValue = when {
                        connectedDevice == null -> "None Active"
                        connectedDevice.isCodecVerifiedByStack -> "${connectedDevice.negotiatedCodec} (Stack Verified)"
                        else -> "${connectedDevice.negotiatedCodec} (Not Verified)"
                    }
                    BluetoothInfoRow(
                        label = "Negotiated Codec",
                        value = codecValue,
                        highlight = connectedDevice?.isCodecVerifiedByStack == true
                    )
                    if (!connectedDevice?.availableCodecsSummary.isNullOrBlank()) {
                        HorizontalDivider(color = palette.glassBorder)
                        BluetoothInfoRow(
                            label = "Available Codecs",
                            value = connectedDevice?.availableCodecsSummary ?: "Not Exposed"
                        )
                    }
                    HorizontalDivider(color = palette.glassBorder)
                    val rateText = if (connectedDevice != null && connectedDevice.sampleRateHz > 0) {
                        "${connectedDevice.sampleRateHz / 1000.0} kHz"
                    } else "Not Exposed"
                    val depthText = if (connectedDevice != null && connectedDevice.bitDepth > 0) {
                        "${connectedDevice.bitDepth}-bit"
                    } else "Not Exposed"
                    BluetoothInfoRow(
                        label = "Sample Rate / Bit Depth",
                        value = if (connectedDevice != null) "$rateText / $depthText" else "—"
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    val bitrateText = when {
                        connectedDevice == null -> "—"
                        connectedDevice.bitrateProvenance == BluetoothBitrateProvenance.STACK_REPORTED &&
                            connectedDevice.bitrateKbps > 0 ->
                            "${connectedDevice.bitrateKbps} kbps (${connectedDevice.bitrateProvenance.label})"
                        connectedDevice.bitrateProvenance == BluetoothBitrateProvenance.ESTIMATED_FROM_CODEC_CONFIG &&
                            connectedDevice.bitrateKbps > 0 ->
                            "~${connectedDevice.bitrateKbps} kbps (${connectedDevice.bitrateProvenance.label})"
                        else -> BluetoothBitrateProvenance.NOT_EXPOSED.label
                    }
                    BluetoothInfoRow(
                        label = "Transmission Bitrate",
                        value = bitrateText,
                        highlight = connectedDevice?.bitrateKbps?.let { it > 0 } == true
                    )
                    if (connectedDevice != null && connectedDevice.bitrateDetail.isNotBlank()) {
                        Text(
                            text = connectedDevice.bitrateDetail,
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    HorizontalDivider(color = palette.glassBorder)
                    BluetoothInfoRow(
                        label = "A2DP Buffer Latency",
                        value = when {
                            connectedDevice == null -> "—"
                            connectedDevice.latencyMs > 0 -> "~${connectedDevice.latencyMs} ms"
                            else -> "Not Exposed"
                        }
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    BluetoothInfoRow(
                        label = "Bluetooth Spec / PHY",
                        value = btDiagnostics?.bluetoothVersion?.value ?: "Not Exposed"
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    BluetoothInfoRow(
                        label = "Signal Path Badge",
                        value = if (connectedDevice != null) "BLUETOOTH" else "—",
                        highlight = connectedDevice != null
                    )
                }
            }

            // Honest Bluetooth Range & Wireless Stability Card
            Text(
                text = "BLUETOOTH RANGE & STABILITY FACTORS",
                color = palette.electricCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = btDiagnostics?.rangeAndStabilitySummary
                            ?: "Android does not expose real-time radio distance in meters or peer Class-1/2 RF power. Range stability depends on active codec bitrate, 2.4 GHz congestion, and physical obstacles.",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        fontFamily = PlusJakartaSans
                    )
                    val factors = btDiagnostics?.rangeAndStabilityFactors?.takeIf { it.isNotEmpty() } ?: listOf(
                        "2.4 GHz RF attenuation from walls, human body shielding, and Wi-Fi interference limits open-air vs indoor range.",
                        "Higher-bitrate A2DP modes (such as LDAC 990 kbps) require cleaner SNR and shrink stable distance compared to SBC/AAC.",
                        "Android OS APIs mark RSSI/PHY packet counters as Not Exposed without privileged Bluetooth system permissions."
                    )
                    factors.forEach { factor ->
                        Text(
                            text = "- $factor",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            // Automatic Reconnect & Interruption Safety
            Text(
                text = "CONNECTION BEHAVIOR & SAFETY",
                color = palette.electricCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Automatic Reconnection",
                                color = palette.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "Seamlessly reconnects to paired audiophile Bluetooth sink when in range",
                                color = palette.textTertiary,
                                fontSize = 11.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                        Switch(
                            checked = isAutoReconnect,
                            onCheckedChange = onToggleAutoReconnect,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = palette.accentOnPrimary,
                                checkedTrackColor = palette.electricCyan,
                                uncheckedThumbColor = palette.textTertiary,
                                uncheckedTrackColor = palette.interactiveSurface
                            )
                        )
                    }

                    HorizontalDivider(color = palette.glassBorder)

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = palette.bitPerfectEmerald,
                            modifier = Modifier.size(18.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Connection Interruption Auto-Pause",
                                color = palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "Playback instantly halts if Bluetooth disconnects (ACTION_AUDIO_BECOMING_NOISY)",
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun BluetoothInfoRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    val palette = CinencciColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = palette.textSecondary,
            fontSize = 12.5.sp,
            fontFamily = PlusJakartaSans,
            modifier = Modifier
                .weight(0.44f)
                .padding(end = 8.dp)
        )
        Text(
            text = value,
            color = if (highlight) palette.electricCyan else palette.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.56f)
        )
    }
}
