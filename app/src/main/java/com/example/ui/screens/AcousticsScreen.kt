package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.PeqBand
import com.example.audio.stems.StemSettings
import com.example.ui.theme.AuroraColors
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow

@Composable
fun AcousticsScreen(
    dspSettings: DspSettings,
    presets: List<DspPresetEntity>,
    stemSettings: StemSettings,
    onUpdateDspSettings: (DspSettings) -> Unit,
    onSaveCustomPreset: (String, DspSettings) -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onApplyDspPreset: (DspPresetEntity) -> Unit,
    onUpdateStemSettings: (StemSettings) -> Unit,
    onResetStemNeutral: () -> Unit,
    modifier: Modifier = Modifier
) {
    var selectedSection by remember { mutableIntStateOf(0) } // 0 = Studio DSP, 1 = Stem Isolation
    var selectedBandIndex by remember { mutableIntStateOf(0) }
    var showSavePresetDialog by remember { mutableStateOf(false) }
    var newPresetName by remember { mutableStateOf("") }

    if (showSavePresetDialog) {
        AlertDialog(
            onDismissRequest = { showSavePresetDialog = false },
            title = {
                Text(
                    text = "Save Custom DSP Preset",
                    color = TextPrimary,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            },
            text = {
                OutlinedTextField(
                    value = newPresetName,
                    onValueChange = { newPresetName = it },
                    placeholder = { Text("e.g. My Acoustic Profile", color = TextTertiary, fontFamily = PlusJakartaSans) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = GlassBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("custom_preset_name_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = newPresetName.trim()
                        if (trimmed.isNotEmpty()) {
                            onSaveCustomPreset(trimmed, dspSettings)
                            showSavePresetDialog = false
                            newPresetName = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.testTag("confirm_save_preset_button")
                ) {
                    Text("Save", color = NoirPitchBlack, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSavePresetDialog = false }) {
                    Text("Cancel", color = TextSecondary, fontFamily = PlusJakartaSans)
                }
            },
            containerColor = NoirElevatedSurface,
            shape = RoundedCornerShape(24.dp)
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NoirPitchBlack)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("acoustics_screen"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Acoustics Header & Quick Status Summary
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(NoirSecondarySurface)
                            .border(1.dp, GlassBorder, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Equalizer,
                            contentDescription = "Acoustics",
                            tint = ElectricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "ACOUSTICS ENGINE",
                            color = TextPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Independent DSP & 4-Stem Source Separation",
                            color = TextSecondary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            // Segmented Category Switcher: Studio DSP vs Stem Isolation
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(NoirSecondarySurface)
                    .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AcousticsTabPill(
                    title = "Studio DSP",
                    isActive = dspSettings.isMasterDspEnabled,
                    isSelected = selectedSection == 0,
                    activeColor = ElectricCyan,
                    onClick = { selectedSection = 0 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("acoustics_tab_dsp")
                )
                AcousticsTabPill(
                    title = "Stem Isolation",
                    isActive = stemSettings.isEnabled,
                    isSelected = selectedSection == 1,
                    activeColor = Color(0xFFC084FC),
                    onClick = { selectedSection = 1 },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("acoustics_tab_stems")
                )
            }
        }

        if (selectedSection == 0) {
            // ==================== STUDIO DSP SECTION ====================
            StudioDspSection(
                dspSettings = dspSettings,
                presets = presets,
                selectedBandIndex = selectedBandIndex,
                onSelectBand = { selectedBandIndex = it },
                onUpdateSettings = onUpdateDspSettings,
                onOpenSavePreset = { showSavePresetDialog = true },
                onDeleteCustomPreset = onDeleteCustomPreset,
                onApplyPreset = onApplyDspPreset
            )
        } else {
            // ==================== 4-STEM SOURCE SEPARATION SECTION ====================
            StemIsolationSection(
                stemSettings = stemSettings,
                onUpdateStemSettings = onUpdateStemSettings,
                onResetNeutral = onResetStemNeutral
            )
        }

        Spacer(modifier = Modifier.height(80.dp))
    }
}

@Composable
private fun AcousticsTabPill(
    title: String,
    isActive: Boolean,
    isSelected: Boolean,
    activeColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) NoirInteractiveSurface else Color.Transparent)
            .border(
                1.dp,
                if (isSelected) activeColor.copy(alpha = 0.55f) else Color.Transparent,
                RoundedCornerShape(10.dp)
            )
            .clickable { onClick() }
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (isActive) activeColor else TextTertiary.copy(alpha = 0.4f))
            )
            Text(
                text = title,
                color = if (isSelected) TextPrimary else TextSecondary,
                fontSize = 12.5.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@Composable
private fun StudioDspSection(
    dspSettings: DspSettings,
    presets: List<DspPresetEntity>,
    selectedBandIndex: Int,
    onSelectBand: (Int) -> Unit,
    onUpdateSettings: (DspSettings) -> Unit,
    onOpenSavePreset: () -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onApplyPreset: (DspPresetEntity) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Master DSP Toggle & 64-Bit Processing Toggle Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "Master DSP Processing",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                    Text(
                        text = if (dspSettings.isMasterDspEnabled) "Active on audio playback" else "Disabled (Direct Passthrough)",
                        color = if (dspSettings.isMasterDspEnabled) ElectricCyan else TextTertiary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "64-Bit",
                            color = if (dspSettings.is64BitProcessingEnabled) ElectricCyan else TextTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans,
                            fontWeight = FontWeight.Bold
                        )
                        Switch(
                            checked = dspSettings.is64BitProcessingEnabled,
                            onCheckedChange = { onUpdateSettings(dspSettings.copy(is64BitProcessingEnabled = it)) },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = ElectricCyan,
                                checkedTrackColor = ElectricCyan.copy(alpha = 0.35f),
                                uncheckedThumbColor = TextTertiary,
                                uncheckedTrackColor = NoirInteractiveSurface
                            ),
                            modifier = Modifier.padding(start = 6.dp)
                        )
                    }

                    Switch(
                        checked = dspSettings.isMasterDspEnabled,
                        onCheckedChange = { onUpdateSettings(dspSettings.copy(isMasterDspEnabled = it)) },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = ElectricCyan,
                            checkedTrackColor = ElectricCyan.copy(alpha = 0.35f),
                            uncheckedThumbColor = TextTertiary,
                            uncheckedTrackColor = NoirInteractiveSurface
                        ),
                        modifier = Modifier.testTag("master_dsp_switch")
                    )
                }
            }
        }

        // Presets Bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "DSP PRESETS (${dspSettings.activePresetName})",
                color = TextSecondary,
                fontSize = 11.sp,
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Bold
            )

            TextButton(
                onClick = onOpenSavePreset,
                modifier = Modifier.testTag("open_save_preset_dialog_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Save Preset", color = ElectricCyan, fontSize = 11.5.sp, fontFamily = PlusJakartaSans, fontWeight = FontWeight.SemiBold)
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            items(presets) { preset ->
                val isSelected = dspSettings.activePresetName == preset.name
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (isSelected) ElectricCyan else NoirSecondarySurface)
                        .border(1.dp, if (isSelected) ElectricCyan else GlassBorder, RoundedCornerShape(12.dp))
                        .clickable { onApplyPreset(preset) }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = preset.name,
                            color = if (isSelected) NoirPitchBlack else TextPrimary,
                            fontSize = 11.5.sp,
                            fontFamily = PlusJakartaSans,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                        )
                        if (!preset.isBuiltIn) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Delete Preset",
                                tint = if (isSelected) NoirPitchBlack else TextTertiary,
                                modifier = Modifier
                                    .size(16.dp)
                                    .clickable { onDeleteCustomPreset(preset.id) }
                            )
                        }
                    }
                }
            }
        }

        // SECTION 1: 7-BAND PARAMETRIC EQ
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "7-BAND PARAMETRIC EQUALIZER",
                        color = TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Text(
                    text = "±12 dB / 0.1dB steps",
                    color = TextTertiary,
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            PeqResponseCanvas(
                bands = dspSettings.peqBands,
                selectedBandIndex = selectedBandIndex,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(95.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(NoirPitchBlack)
                    .border(0.5.dp, GlassBorder, RoundedCornerShape(12.dp))
            )

            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                dspSettings.peqBands.forEachIndexed { idx, band ->
                    val isBandSelected = selectedBandIndex == idx
                    val freqLabel = when {
                        band.freqHz >= 1000 -> "${(band.freqHz / 1000).toInt()}k"
                        else -> "${band.freqHz.toInt()}"
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 2.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isBandSelected) ElectricCyan else NoirInteractiveSurface)
                            .border(
                                0.5.dp,
                                if (isBandSelected) ElectricCyan else GlassBorder,
                                RoundedCornerShape(10.dp)
                            )
                            .clickable { onSelectBand(idx) }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = freqLabel,
                                color = if (isBandSelected) NoirPitchBlack else TextPrimary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "%+.1fdB".format(band.gainDb),
                                color = if (isBandSelected) NoirPitchBlack else TextTertiary,
                                fontSize = 9.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            val safeIndex = selectedBandIndex.coerceIn(0, dspSettings.peqBands.lastIndex.coerceAtLeast(0))
            val activeBand = dspSettings.peqBands[safeIndex]

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Band ${safeIndex + 1} (${activeBand.freqHz.toInt()} Hz • ${activeBand.filterType.displayName})",
                    color = ElectricCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "Gain: %+.1f dB".format(activeBand.gainDb),
                    color = TextPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }

            Slider(
                value = activeBand.gainDb,
                onValueChange = { newGain ->
                    val updated = dspSettings.peqBands.toMutableList()
                    updated[safeIndex] = activeBand.copy(gainDb = (Math.round(newGain * 10) / 10f))
                    onUpdateSettings(dspSettings.copy(peqBands = updated))
                },
                valueRange = -12.0f..12.0f,
                enabled = dspSettings.isMasterDspEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = ElectricCyan,
                    activeTrackColor = ElectricCyan,
                    inactiveTrackColor = NoirInteractiveSurface
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("peq_gain_slider")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Q-Factor: %.2f".format(activeBand.qFactor),
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "Bandwidth: %.1f oct".format(2.0f / activeBand.qFactor),
                    color = TextTertiary,
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        // SECTION 2: FIR CONVOLUTION (IR Acoustic Targets)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bookmark,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "FIR CONVOLUTION (IR ACOUSTIC)",
                        color = TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Switch(
                    checked = dspSettings.convolution.isEnabled,
                    onCheckedChange = {
                        onUpdateSettings(dspSettings.copy(convolution = dspSettings.convolution.copy(isEnabled = it)))
                    },
                    enabled = dspSettings.isMasterDspEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ElectricCyan,
                        checkedTrackColor = ElectricCyan.copy(alpha = 0.35f),
                        uncheckedThumbColor = TextTertiary,
                        uncheckedTrackColor = NoirInteractiveSurface
                    )
                )
            }

            AnimatedVisibility(visible = dspSettings.convolution.isEnabled) {
                Column(modifier = Modifier.padding(top = 10.dp)) {
                    val irTargets = listOf(
                        "Harman In-Ear 2019v2 Target",
                        "Diffuse Field Flat (ER4S)",
                        "Studio Acoustic Hall (Abbey Road)",
                        "Analog 300B Triode Tube"
                    )
                    irTargets.forEach { target ->
                        val isChosen = dspSettings.convolution.profileName == target
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isChosen) ElectricCyan.copy(alpha = 0.12f) else NoirInteractiveSurface)
                                .border(
                                    1.dp,
                                    if (isChosen) ElectricCyan.copy(alpha = 0.6f) else GlassBorder,
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable {
                                    onUpdateSettings(dspSettings.copy(convolution = dspSettings.convolution.copy(profileName = target)))
                                }
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = target,
                                    color = if (isChosen) ElectricCyan else TextSecondary,
                                    fontSize = 12.sp,
                                    fontFamily = PlusJakartaSans,
                                    fontWeight = if (isChosen) FontWeight.Bold else FontWeight.Normal
                                )
                                if (isChosen) {
                                    Text(
                                        text = "ACTIVE",
                                        color = ElectricCyan,
                                        fontSize = 9.sp,
                                        fontFamily = PlusJakartaSans,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // SECTION 3: HEADPHONE CROSSFEED
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Headphones,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "NATURAL HEADPHONE CROSSFEED",
                        color = TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Switch(
                    checked = dspSettings.crossfeed.isEnabled,
                    onCheckedChange = {
                        onUpdateSettings(dspSettings.copy(crossfeed = dspSettings.crossfeed.copy(isEnabled = it)))
                    },
                    enabled = dspSettings.isMasterDspEnabled,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = ElectricCyan,
                        checkedTrackColor = ElectricCyan.copy(alpha = 0.35f),
                        uncheckedThumbColor = TextTertiary,
                        uncheckedTrackColor = NoirInteractiveSurface
                    )
                )
            }

            Text(
                text = "Bauer / Jan Meier analog binaural model: reduces headphone listening fatigue from hard-panned stereo recordings.",
                color = TextSecondary,
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
            )

            if (dspSettings.crossfeed.isEnabled) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Feed Level", color = TextSecondary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
                    Text("%.1f dB".format(dspSettings.crossfeed.crossfeedLevelDb), color = ElectricCyan, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
                }

                Slider(
                    value = dspSettings.crossfeed.crossfeedLevelDb,
                    onValueChange = {
                        onUpdateSettings(dspSettings.copy(crossfeed = dspSettings.crossfeed.copy(crossfeedLevelDb = it)))
                    },
                    valueRange = -9.0f..-4.0f,
                    enabled = dspSettings.isMasterDspEnabled,
                    colors = SliderDefaults.colors(
                        thumbColor = ElectricCyan,
                        activeTrackColor = ElectricCyan,
                        inactiveTrackColor = NoirInteractiveSurface
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // SECTION 4: CHANNEL BALANCE & REPLAYGAIN
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(16.dp)
        ) {
            Text(
                text = "CHANNEL BALANCE & REPLAYGAIN",
                color = TextPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans
            )

            Spacer(modifier = Modifier.height(10.dp))

            val balanceTrim = dspSettings.balance.balanceTrimDb
            val balanceLabel = when {
                balanceTrim < -0.1f -> "L %+.1f dB".format(balanceTrim)
                balanceTrim > 0.1f -> "R %+.1f dB".format(balanceTrim)
                else -> "Center 0.0 dB"
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("L/R Balance", color = TextSecondary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
                Text(balanceLabel, color = ElectricCyan, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
            }

            Slider(
                value = balanceTrim,
                onValueChange = {
                    val snapped = if (it in -0.2f..0.2f) 0.0f else (Math.round(it * 10) / 10f)
                    onUpdateSettings(dspSettings.copy(balance = dspSettings.balance.copy(balanceTrimDb = snapped)))
                },
                valueRange = -6.0f..6.0f,
                enabled = dspSettings.isMasterDspEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = ElectricCyan,
                    activeTrackColor = ElectricCyan,
                    inactiveTrackColor = NoirInteractiveSurface
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("ReplayGain Preamp", color = TextSecondary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
                Text("%+.1f dB".format(dspSettings.replayGain.preampGainDb), color = ElectricCyan, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
            }

            Slider(
                value = dspSettings.replayGain.preampGainDb,
                onValueChange = {
                    onUpdateSettings(dspSettings.copy(replayGain = dspSettings.replayGain.copy(isEnabled = true, preampGainDb = (Math.round(it * 10) / 10f))))
                },
                valueRange = -12.0f..12.0f,
                enabled = dspSettings.isMasterDspEnabled,
                colors = SliderDefaults.colors(
                    thumbColor = ElectricCyan,
                    activeTrackColor = ElectricCyan,
                    inactiveTrackColor = NoirInteractiveSurface
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun StemIsolationSection(
    stemSettings: StemSettings,
    onUpdateStemSettings: (StemSettings) -> Unit,
    onResetNeutral: () -> Unit
) {
    var vocals by remember(stemSettings.vocalsGain) { mutableFloatStateOf(stemSettings.vocalsGain) }
    var drums by remember(stemSettings.drumsGain) { mutableFloatStateOf(stemSettings.drumsGain) }
    var bass by remember(stemSettings.bassGain) { mutableFloatStateOf(stemSettings.bassGain) }
    var instruments by remember(stemSettings.instrumentsGain) { mutableFloatStateOf(stemSettings.instrumentsGain) }

    fun formatGainDb(factor: Float): String {
        return when {
            factor <= 0.001f -> "Muted (-inf)"
            abs(factor - 1.0f) < 0.02f -> "0.0 dB (1.0×)"
            else -> {
                val db = 20.0 * log10(factor.toDouble())
                val sign = if (db > 0) "+" else ""
                "$sign%.1f dB (%.2f×)".format(db, factor)
            }
        }
    }

    val stemViolet = Color(0xFFC084FC)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        // Master Stem Isolation Toggle Card
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Real-Time 4-Stem Isolation",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = if (stemSettings.isEnabled) "Stem separation active independently of DSP" else "Bypassed (Original stereo mix)",
                    color = if (stemSettings.isEnabled) stemViolet else TextTertiary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Switch(
                checked = stemSettings.isEnabled,
                onCheckedChange = { en ->
                    onUpdateStemSettings(stemSettings.copy(isEnabled = en))
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = NoirPitchBlack,
                    checkedTrackColor = stemViolet,
                    uncheckedThumbColor = TextTertiary,
                    uncheckedTrackColor = NoirInteractiveSurface
                ),
                modifier = Modifier.testTag("master_stems_switch")
            )
        }

        // Stem Controls Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(NoirElevatedSurface)
                .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = stemViolet, modifier = Modifier.size(18.dp))
                    Text(
                        text = "4-STEM MIX LEVELS",
                        color = TextPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                TextButton(
                    onClick = {
                        vocals = 1.0f
                        drums = 1.0f
                        bass = 1.0f
                        instruments = 1.0f
                        onResetNeutral()
                    },
                    modifier = Modifier.testTag("reset_stems_neutral_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = Color(0xFFFFB347), modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset 0 dB", color = Color(0xFFFFB347), fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                }
            }

            AcousticsStemSliderCard(
                stemName = "Vocals",
                gain = vocals,
                gainFormatted = formatGainDb(vocals),
                accentColor = ElectricCyan,
                enabled = stemSettings.isEnabled,
                onGainChange = { g ->
                    vocals = g
                    onUpdateStemSettings(stemSettings.copy(vocalsGain = g))
                }
            )

            AcousticsStemSliderCard(
                stemName = "Drums & Percussion",
                gain = drums,
                gainFormatted = formatGainDb(drums),
                accentColor = Color(0xFFFFB347),
                enabled = stemSettings.isEnabled,
                onGainChange = { g ->
                    drums = g
                    onUpdateStemSettings(stemSettings.copy(drumsGain = g))
                }
            )

            AcousticsStemSliderCard(
                stemName = "Bass & Low-End",
                gain = bass,
                gainFormatted = formatGainDb(bass),
                accentColor = stemViolet,
                enabled = stemSettings.isEnabled,
                onGainChange = { g ->
                    bass = g
                    onUpdateStemSettings(stemSettings.copy(bassGain = g))
                }
            )

            AcousticsStemSliderCard(
                stemName = "Melodies & Instruments",
                gain = instruments,
                gainFormatted = formatGainDb(instruments),
                accentColor = BitPerfectEmerald,
                enabled = stemSettings.isEnabled,
                onGainChange = { g ->
                    instruments = g
                    onUpdateStemSettings(stemSettings.copy(instrumentsGain = g))
                }
            )

            HorizontalDivider(color = GlassBorder)

            Text(
                text = "Stem Isolation operates independently of Studio DSP. Adjusting stem levels alters the PCM output and reflects accurately in the Audio Signal Path audit.",
                color = TextTertiary,
                fontSize = 10.5.sp,
                fontFamily = PlusJakartaSans,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun AcousticsStemSliderCard(
    stemName: String,
    gain: Float,
    gainFormatted: String,
    accentColor: Color,
    enabled: Boolean,
    onGainChange: (Float) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(NoirSecondarySurface)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stemName, color = if (enabled) TextPrimary else TextTertiary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, fontFamily = PlusJakartaSans)
            Text(gainFormatted, color = if (enabled) accentColor else TextTertiary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
        }

        Slider(
            value = gain,
            onValueChange = onGainChange,
            valueRange = 0.0f..2.0f,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = NoirInteractiveSurface
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun PeqResponseCanvas(
    bands: List<PeqBand>,
    selectedBandIndex: Int,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val width = size.width
        val height = size.height
        val midY = height / 2f

        drawLine(
            color = Color(0x33FFFFFF),
            start = Offset(0f, midY),
            end = Offset(width, midY),
            strokeWidth = 1.dp.toPx()
        )

        val path = Path()
        val numPoints = 120
        var isFirst = true

        for (i in 0..numPoints) {
            val frac = i / numPoints.toFloat()
            val logFreq = 20.0 * 10.0.pow(frac.toDouble() * 3.0)
            val x = frac * width

            var totalGainDb = 0f
            for (band in bands) {
                if (band.isEnabled) {
                    val dist = (log10(logFreq) - log10(band.freqHz.toDouble())) * band.qFactor
                    val factor = 1.0 / (1.0 + dist * dist)
                    totalGainDb += (band.gainDb * factor).toFloat()
                }
            }

            val y = midY - (totalGainDb / 12f) * (height * 0.42f)

            if (isFirst) {
                path.moveTo(x, y.coerceIn(4f, height - 4f))
                isFirst = false
            } else {
                path.lineTo(x, y.coerceIn(4f, height - 4f))
            }
        }

        drawPath(
            path = path,
            brush = Brush.horizontalGradient(AuroraColors),
            style = Stroke(width = 2.5.dp.toPx())
        )

        bands.forEachIndexed { idx, band ->
            val logFreq = band.freqHz.toDouble().coerceIn(20.0, 20000.0)
            val frac = ((log10(logFreq) - log10(20.0)) / 3.0).toFloat().coerceIn(0f, 1f)
            val x = frac * width
            val y = midY - (band.gainDb / 12f) * (height * 0.42f)
            val isSelected = idx == selectedBandIndex

            drawCircle(
                color = if (isSelected) Color.White else ElectricCyan,
                radius = if (isSelected) 5.5.dp.toPx() else 3.5.dp.toPx(),
                center = Offset(x, y.coerceIn(4f, height - 4f))
            )
        }
    }
}
