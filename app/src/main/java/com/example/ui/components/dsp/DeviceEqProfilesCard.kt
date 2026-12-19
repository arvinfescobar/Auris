package com.example.ui.components.dsp

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothAudio
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.dsp.AudioOutputCategory
import com.example.audio.dsp.DeviceEqProfile
import com.example.audio.dsp.DeviceOutputIdentity
import com.example.audio.dsp.DspPresetEntity
import com.example.ui.components.cinencciGlassPanel
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

/**
 * Compact, expandable per-device audio & EQ profile card for AcousticsScreen.
 * Shows only the active output device and bound preset when collapsed (progressive disclosure).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceEqProfilesCard(
    activeDevice: DeviceOutputIdentity,
    profiles: List<DeviceEqProfile>,
    presets: List<DspPresetEntity>,
    activePresetId: Long,
    activePresetName: String,
    isAutoSwitchEnabled: Boolean,
    onToggleAutoSwitch: (Boolean) -> Unit,
    onAssignPresetToDevice: (DeviceOutputIdentity, DspPresetEntity) -> Unit,
    onAssignCurrentPresetToActiveDevice: () -> Unit,
    onToggleProfileAutoApply: (String, Boolean) -> Unit,
    onRemoveProfile: (String) -> Unit,
    onApplyPresetByProfile: (DeviceEqProfile) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    var expanded by remember { mutableStateOf(false) }
    var showPresetPicker by remember { mutableStateOf(false) }

    val activeProfile = remember(profiles, activeDevice.key) {
        profiles.firstOrNull { it.deviceKey.equals(activeDevice.key, ignoreCase = true) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(16.dp),
                borderColor = if (activeProfile != null && isAutoSwitchEnabled) {
                    palette.electricCyan.copy(alpha = 0.42f)
                } else {
                    palette.glassBorder
                }
            )
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("device_eq_profiles_card")
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Essential collapsed header row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .minimumInteractiveComponentSize()
                    .clickable { expanded = !expanded }
                    .testTag("device_eq_profiles_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(palette.electricCyan.copy(alpha = 0.14f))
                        .border(0.75.dp, palette.electricCyan.copy(alpha = 0.4f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = activeDevice.category.icon(),
                        contentDescription = activeDevice.category.label,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(17.dp)
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = activeDevice.displayName,
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(palette.secondarySurface)
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Text(
                                text = activeDevice.category.label.uppercase(),
                                color = palette.textTertiary,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans,
                                letterSpacing = 0.5.sp
                            )
                        }
                    }
                    Text(
                        text = activeProfile?.let {
                            if (isAutoSwitchEnabled && it.autoApply) "Auto EQ: ${it.presetName}"
                            else "Linked: ${it.presetName} (Paused)"
                        } ?: "No device EQ profile yet · Tap to link",
                        color = if (activeProfile != null && isAutoSwitchEnabled) palette.electricCyan else palette.textSecondary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse device profiles" else "Expand device profiles",
                    tint = palette.textSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }

            // Expandable details
            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    HorizontalDivider(color = palette.glassBorder)

                    // Global auto-switch toggle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Text(
                                text = "Auto-Switch EQ by Device",
                                color = palette.textPrimary,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "Automatically applies the linked preset with a quiet notice whenever your Bluetooth, USB, or wired output changes.",
                                color = palette.textTertiary,
                                fontSize = 10.5.sp,
                                lineHeight = 14.5.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                        Switch(
                            checked = isAutoSwitchEnabled,
                            onCheckedChange = onToggleAutoSwitch,
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = palette.accentOnPrimary,
                                checkedTrackColor = palette.electricCyan,
                                uncheckedThumbColor = palette.textTertiary,
                                uncheckedTrackColor = palette.interactiveSurface
                            ),
                            modifier = Modifier.testTag("device_eq_auto_switch_toggle")
                        )
                    }

                    // Active device quick assignment actions
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = onAssignCurrentPresetToActiveDevice,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = palette.electricCyan,
                                contentColor = palette.accentOnPrimary
                            ),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("device_eq_save_current_btn")
                        ) {
                            Text(
                                text = "Save \"$activePresetName\" for Device",
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (presets.isNotEmpty()) {
                            Box {
                                OutlinedButton(
                                    onClick = { showPresetPicker = true },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("device_eq_pick_preset_btn")
                                ) {
                                    Text(
                                        text = "Choose Preset",
                                        color = palette.electricCyan,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = PlusJakartaSans
                                    )
                                }
                                DropdownMenu(
                                    expanded = showPresetPicker,
                                    onDismissRequest = { showPresetPicker = false },
                                    modifier = Modifier
                                        .background(palette.elevatedSurface)
                                        .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp))
                                ) {
                                    presets.take(24).forEach { preset ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = preset.name,
                                                    color = if (preset.id == activePresetId) palette.electricCyan else palette.textPrimary,
                                                    fontSize = 12.5.sp,
                                                    fontFamily = PlusJakartaSans
                                                )
                                            },
                                            onClick = {
                                                showPresetPicker = false
                                                onAssignPresetToDevice(activeDevice, preset)
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Saved profiles list
                    if (profiles.isNotEmpty()) {
                        HorizontalDivider(color = palette.glassBorder)
                        Text(
                            text = "SAVED DEVICE PROFILES (${profiles.size})",
                            color = palette.textTertiary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 0.8.sp
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            profiles.forEach { profile ->
                                val isCurrent = profile.deviceKey.equals(activeDevice.key, ignoreCase = true)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isCurrent) palette.electricCyan.copy(alpha = 0.10f)
                                            else palette.secondarySurface.copy(alpha = 0.65f)
                                        )
                                        .border(
                                            width = 0.75.dp,
                                            color = if (isCurrent) palette.electricCyan.copy(alpha = 0.4f) else palette.glassBorder,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable { onApplyPresetByProfile(profile) }
                                        .padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp)
                                        .testTag("device_eq_profile_row_${profile.deviceKey}"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = profile.category.icon(),
                                        contentDescription = profile.category.label,
                                        tint = if (isCurrent) palette.electricCyan else palette.textSecondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (isCurrent) "${profile.displayName} · Active" else profile.displayName,
                                            color = palette.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = profile.presetName,
                                            color = if (profile.autoApply) palette.electricCyan else palette.textTertiary,
                                            fontSize = 10.5.sp,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .clip(RoundedCornerShape(8.dp))
                                            .clickable { onToggleProfileAutoApply(profile.deviceKey, !profile.autoApply) }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (profile.autoApply) "Auto" else "Manual",
                                            color = if (profile.autoApply) palette.bitPerfectEmerald else palette.textTertiary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                    IconButton(
                                        onClick = { onRemoveProfile(profile.deviceKey) },
                                        modifier = Modifier.testTag("device_eq_remove_${profile.deviceKey}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Remove profile for ${profile.displayName}",
                                            tint = palette.textTertiary,
                                            modifier = Modifier.size(17.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun AudioOutputCategory.icon(): ImageVector = when (this) {
    AudioOutputCategory.BLUETOOTH -> Icons.Default.BluetoothAudio
    AudioOutputCategory.USB -> Icons.Default.Usb
    AudioOutputCategory.WIRED -> Icons.Default.Headphones
    AudioOutputCategory.SPEAKER -> Icons.Default.Speaker
}
