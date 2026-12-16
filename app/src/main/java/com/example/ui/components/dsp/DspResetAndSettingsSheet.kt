package com.example.ui.components.dsp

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.dsp.DspProcessorStage
import com.example.audio.dsp.DspSettings
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DspResetAndSettingsSheet(
    dspSettings: DspSettings,
    activeStage: DspProcessorStage,
    onUpdateDspSettings: (DspSettings) -> Unit,
    onToggleAntiClipping: (Boolean) -> Unit,
    onResetEqBands: () -> Unit,
    onResetSelectedProcessor: (DspProcessorStage) -> Unit,
    onResetFirConfiguration: () -> Unit,
    onResetDynamicsSettings: () -> Unit,
    onResetSpatialSettings: () -> Unit,
    onResetCurrentPresetParameters: () -> Unit,
    onRestoreFactoryPresets: () -> Unit,
    onResetAllDspSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showConfirmResetAll by remember { mutableStateOf(false) }

    if (showConfirmResetAll) {
        AlertDialog(
            onDismissRequest = { showConfirmResetAll = false },
            containerColor = palette.elevatedSurface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "Reset All Studio DSP Settings?",
                    color = palette.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            },
            text = {
                Text(
                    text = "Resets Parametric EQ, FIR Convolution, Crossfeed, Spatial, Dynamics, Harmonic Saturation, ReplayGain, and 64-bit Processing back to neutral factory defaults.",
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    fontFamily = PlusJakartaSans
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onResetAllDspSettings()
                        showConfirmResetAll = false
                        onDismiss()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.errorRed),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.testTag("confirm_reset_all_dsp_button")
                ) {
                    Text("Reset All DSP", color = Color.White, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showConfirmResetAll = false },
                    modifier = Modifier.testTag("cancel_reset_all_dsp_button")
                ) {
                    Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.pitchBlack,
        dragHandle = null,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("dsp_settings_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "STUDIO DSP SETTINGS & RESETS",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Internal precision, output dither & selective reset actions",
                        color = palette.textTertiary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close DSP Settings", tint = palette.textSecondary)
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            // 64-Bit Processing (explicitly OFF by default; strictly internal math precision)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.elevatedSurface)
                    .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "64-Bit Internal Processing",
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                    Text(
                        text = if (dspSettings.is64BitProcessingEnabled) {
                            "Enabled: Double-precision 64-bit internal biquad & headroom accumulators (does not alter output PCM bit depth)"
                        } else {
                            "Disabled (Default): Standard 32-bit floating-point internal DSP math"
                        },
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                Switch(
                    checked = dspSettings.is64BitProcessingEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateDspSettings(dspSettings.copy(is64BitProcessingEnabled = enabled))
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.electricCyan,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.testTag("dsp_64bit_switch")
                )
            }

            // Anti-Clipping Guard
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.elevatedSurface)
                    .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = "Anti-Clipping Headroom Guard",
                        color = palette.textPrimary,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                    Text(
                        text = "Automatically lowers ReplayGain preamp when EQ boost exceeds 0.0 dBFS",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                Switch(
                    checked = dspSettings.replayGain.preventClipping,
                    onCheckedChange = onToggleAntiClipping,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.bitPerfectEmerald,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.testTag("sheet_anti_clipping_switch")
                )
            }

            // Dither mode selector
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(palette.elevatedSurface)
                    .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp))
                    .padding(12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.weight(1f).widthIn(min = 160.dp).padding(end = 8.dp)) {
                    Text("Output Dithering", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                    Text("Triangular PDF quantization noise shaping on bit-depth reduction", color = palette.textSecondary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("TPDF", "None").forEach { mode ->
                        val active = dspSettings.dither.mode.equals(mode, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { onUpdateDspSettings(dspSettings.copy(dither = dspSettings.dither.copy(mode = mode))) }
                                .background(if (active) palette.electricCyan.copy(alpha = 0.16f) else palette.secondarySurface)
                                .border(1.dp, if (active) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                                .testTag("dither_mode_${mode.lowercase()}")
                        ) {
                            Text(
                                text = mode,
                                color = if (active) palette.electricCyan else palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            Text(
                text = "SELECTIVE & PREDICTABLE RESETS",
                color = palette.electricCyan,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectiveResetRow("Reset EQ Bands", "Sets all 7 PEQ bands back to 0.0 dB flat", "reset_eq_bands_button") {
                    onResetEqBands()
                }
                if (activeStage != DspProcessorStage.ANALYSIS) {
                    SelectiveResetRow("Reset Selected Processor (${activeStage.title})", "Resets only the active ${activeStage.title} processor", "reset_selected_processor_button") {
                        onResetSelectedProcessor(activeStage)
                    }
                }
                SelectiveResetRow("Reset FIR Configuration", "Disables convolution and clears custom IR", "reset_fir_config_button") {
                    onResetFirConfiguration()
                }
                SelectiveResetRow("Reset Dynamics Settings", "Restores threshold, ratio, and limiter defaults", "reset_dynamics_button") {
                    onResetDynamicsSettings()
                }
                SelectiveResetRow("Reset Spatial Settings", "Resets SAF 3D, custom SOFA, head tracking, width, M/S, balance & crossfeed", "reset_spatial_button") {
                    onResetSpatialSettings()
                }
                SelectiveResetRow("Reset Current Preset Parameters", "Reverts modified bands back to saved preset values", "reset_current_preset_button") {
                    onResetCurrentPresetParameters()
                }
                SelectiveResetRow("Restore Factory Presets", "Re-creates any missing built-in presets without deleting custom ones", "restore_factory_presets_button") {
                    onRestoreFactoryPresets()
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            Button(
                onClick = { showConfirmResetAll = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.errorRed.copy(alpha = 0.14f),
                    contentColor = palette.errorRed
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("reset_all_dsp_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Reset All Studio DSP Settings", fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun SelectiveResetRow(
    title: String,
    subtitle: String,
    testTag: String,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(palette.elevatedSurface)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
            Text(subtitle, color = palette.textTertiary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans)
        }
        OutlinedButton(
            onClick = onClick,
            shape = RoundedCornerShape(8.dp)
        ) {
            Text("Reset", color = palette.tubeAmber, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
        }
    }
}
