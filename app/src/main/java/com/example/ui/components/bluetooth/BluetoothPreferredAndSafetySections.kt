package com.example.ui.components.bluetooth

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.StarOutline
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.bluetooth.PreferredBluetoothDeviceState
import com.example.ui.components.cinencciGlassPanel
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PreferredDeviceSection(
    preferredState: PreferredBluetoothDeviceState,
    onOpenPairedTab: () -> Unit,
    onClearPreferred: () -> Unit
) {
    val palette = CinencciColors

    BtSectionLabel("PREFERRED AUDIO DEVICE")

    if (!preferredState.hasSelection) {
        BtEmptyOrNoticeCard(
            icon = Icons.Default.StarOutline,
            title = "No Preferred Device Selected",
            message = "Choose one paired Bluetooth audio device to monitor its disconnect and reconnect status. Android manages the actual Bluetooth connection.",
            actionLabel = "Select from Paired Devices",
            actionTestTag = "bt_preferred_open_paired_btn",
            onAction = onOpenPairedTab
        )
    } else {
        val isPreferredActive = preferredState.connectionState == com.example.audio.bluetooth.BluetoothBondConnectionState.PAIRED_CONNECTED
        val statusColor = stateBadgeColor(preferredState.connectionState)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(
                    shape = RoundedCornerShape(16.dp),
                    borderColor = if (isPreferredActive) {
                        palette.bitPerfectEmerald.copy(alpha = 0.6f)
                    } else {
                        palette.electricCyan.copy(alpha = 0.5f)
                    }
                )
                .padding(16.dp)
                .testTag("bt_preferred_device_card")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    BtCategoryIconBadge(
                        preferredState.category,
                        if (isPreferredActive) palette.bitPerfectEmerald else palette.electricCyan
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = preferredState.name ?: "Preferred Audio Device",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = preferredState.category.label,
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BtStatusPill(preferredState.connectionState.label, statusColor)
                    if (isPreferredActive) {
                        BtStatusPill("ACTIVE · AUTO-SELECTED", palette.bitPerfectEmerald)
                    }
                    BtStatusPill(
                        if (preferredState.isMonitoringEnabled) "MONITORING ON" else "MONITORING OFF",
                        if (preferredState.isMonitoringEnabled) palette.electricCyan else palette.textTertiary
                    )
                }

                if (!preferredState.lastEventMessage.isNullOrBlank()) {
                    HorizontalDivider(color = palette.glassBorder)
                    val ts = formatBluetoothTimestamp(preferredState.lastEventEpochMs)
                    BtInfoRow(
                        label = "Last Event",
                        value = if (ts.isNotEmpty()) "${preferredState.lastEventMessage} ($ts)" else preferredState.lastEventMessage
                    )
                }

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onOpenPairedTab,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.electricCyan,
                            contentColor = palette.accentOnPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bt_preferred_replace_btn")
                    ) {
                        Icon(Icons.Default.SwapHoriz, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Replace", fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }
                    OutlinedButton(
                        onClick = onClearPreferred,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("bt_preferred_clear_btn")
                    ) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = null,
                            tint = palette.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            "Clear",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Default.Info,
                contentDescription = null,
                tint = palette.textTertiary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Only one paired device can be preferred. On Android, apps do not have a public API to force A2DP reconnection; Android manages the actual Bluetooth connection.",
                color = palette.textTertiary,
                fontSize = 11.sp,
                lineHeight = 15.5.sp,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@Composable
internal fun ConnectionBehaviorAndSafetySection(
    preferredState: PreferredBluetoothDeviceState,
    isPreferredMonitoringEnabled: Boolean,
    isAutoPauseOnInterruptionEnabled: Boolean,
    lastInterruptionNote: String?,
    onTogglePreferredMonitoring: (Boolean) -> Unit,
    onToggleAutoPauseOnInterruption: (Boolean) -> Unit,
    onDismissMigrationNotice: () -> Unit
) {
    val palette = CinencciColors

    if (preferredState.didMigrateLegacyReconnect) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(
                    shape = RoundedCornerShape(14.dp),
                    borderColor = palette.tubeAmber.copy(alpha = 0.5f)
                )
                .padding(12.dp)
                .testTag("bt_legacy_migration_banner")
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Bluetooth Reconnect Renamed",
                    color = palette.tubeAmber,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "The previous Automatic Reconnection setting has been disabled and replaced with Preferred Device Monitoring because Android controls Bluetooth A2DP reconnection.",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = PlusJakartaSans
                )
                TextButton(
                    onClick = onDismissMigrationNotice,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        "Dismiss",
                        color = palette.electricCyan,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }
    }

    BtSectionLabel("CONNECTION BEHAVIOR & SAFETY")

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
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = "Preferred Device Monitoring",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                    Text(
                        text = "Monitor your selected Bluetooth audio device and detect when it disconnects or reconnects. Android manages the actual Bluetooth connection.",
                        color = palette.textTertiary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                Switch(
                    checked = isPreferredMonitoringEnabled,
                    onCheckedChange = onTogglePreferredMonitoring,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.electricCyan,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.testTag("bt_preferred_monitoring_switch")
                )
            }

            HorizontalDivider(color = palette.glassBorder)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = if (isAutoPauseOnInterruptionEnabled) Icons.Default.CheckCircle else Icons.Default.Shield,
                        contentDescription = null,
                        tint = if (isAutoPauseOnInterruptionEnabled) palette.bitPerfectEmerald else palette.textTertiary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = "Connection Interruption Auto-Pause",
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = "Pauses playback and preserves your queue when Bluetooth disconnects (ACTION_AUDIO_BECOMING_NOISY). Never auto-resumes or switches to the phone speaker.",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
                Switch(
                    checked = isAutoPauseOnInterruptionEnabled,
                    onCheckedChange = onToggleAutoPauseOnInterruption,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.bitPerfectEmerald,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.testTag("bt_auto_pause_switch")
                )
            }

            if (!lastInterruptionNote.isNullOrBlank()) {
                HorizontalDivider(color = palette.glassBorder)
                BtInfoRow(label = "Latest Route Event", value = lastInterruptionNote)
            }
        }
    }
}
