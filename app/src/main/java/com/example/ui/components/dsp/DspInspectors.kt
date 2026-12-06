package com.example.ui.components.dsp

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.dsp.AudioAnalysisSnapshot
import com.example.audio.dsp.DspClipTelemetry
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.DynamicsTelemetry
import com.example.audio.dsp.FirEngineDiagnostics
import com.example.audio.dsp.FirImpulseEngine
import com.example.audio.dsp.FirImpulseSummary
import com.example.audio.dsp.PeqBandUtils
import com.example.audio.dsp.PeqFilterType
import com.example.audio.spatial.SafAmbiChannelOrder
import com.example.audio.spatial.SafAmbiNorm
import com.example.audio.spatial.SafAmbiOrder
import com.example.audio.spatial.SafSpatialMode
import com.example.audio.spatial.SafSurroundLayout
import com.example.audio.spatial.SafVirtualLayout
import com.example.audio.spatial.SpatialRuntimeState
import com.example.ui.components.aurisGlassPanel
import com.example.ui.theme.AurisColors
import com.example.ui.theme.PlusJakartaSans
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private const val INSPECTOR_MIN_FREQ_HZ = 20f
private const val INSPECTOR_MAX_FREQ_HZ = 22500f
private const val INSPECTOR_FREQ_RATIO = 1125f
private const val INSPECTOR_MAX_GAIN_DB = 60f

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PeqBandInspector(
    dspSettings: DspSettings,
    selectedBandIndex: Int,
    showLiveFftOverlay: Boolean,
    onToggleLiveFftOverlay: (Boolean) -> Unit,
    onSelectBand: (Int) -> Unit,
    onUpdateSettings: (DspSettings) -> Unit,
    onResetEqBands: () -> Unit
) {
    val palette = AurisColors
    val bands = dspSettings.peqBands
    val safeIndex = selectedBandIndex.coerceIn(0, bands.lastIndex.coerceAtLeast(0))
    val activeBand = bands.getOrNull(safeIndex) ?: return
    val hasGainControl = activeBand.filterType != PeqFilterType.HIGH_PASS &&
        activeBand.filterType != PeqFilterType.LOW_PASS &&
        activeBand.filterType != PeqFilterType.NOTCH &&
        activeBand.filterType != PeqFilterType.BAND_PASS
    val hasSlopeControl = activeBand.filterType == PeqFilterType.HIGH_PASS ||
        activeBand.filterType == PeqFilterType.LOW_PASS

    InspectorShell(
        title = "PARAMETRIC EQ INSPECTOR",
        trailingActionLabel = "Reset EQ",
        trailingActionTag = "inspector_reset_eq_button",
        onTrailingAction = onResetEqBands
    ) {
        // Stage-level Parametric EQ ON/OFF Toggle (preserves bands when bypassed)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .aurisGlassPanel(
                    shape = RoundedCornerShape(10.dp),
                    tintColor = palette.secondarySurface,
                    tintAlpha = if (palette.isDark) 0.58f else 0.68f
                )
                .padding(horizontal = 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Parametric EQ Active",
                    color = palette.textPrimary,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = if (dspSettings.isPeqEnabled) "All enabled biquad bands active in signal path" else "PEQ bypassed — band curves and settings preserved",
                    color = if (dspSettings.isPeqEnabled) palette.bitPerfectEmerald else palette.tubeAmber,
                    fontSize = 10.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Switch(
                checked = dspSettings.isPeqEnabled,
                onCheckedChange = { enabled ->
                    onUpdateSettings(dspSettings.copy(isPeqEnabled = enabled))
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.bitPerfectEmerald,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("peq_enable_switch")
            )
        }

        // Compact Band Selector Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            bands.forEachIndexed { idx, band ->
                val selected = idx == safeIndex
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectBand(idx) }
                        .background(if (selected) palette.electricCyan else palette.secondarySurface)
                        .border(1.dp, if (selected) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("peq_band_chip_$idx")
                ) {
                    Text(
                        text = "B${idx + 1}",
                        color = if (selected) palette.accentOnPrimary else if (band.isEnabled) palette.textPrimary else palette.textTertiary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
            if (bands.size < 12) {
                IconButton(
                    onClick = {
                        val (nextBands, insertedIdx) = PeqBandUtils.insertBandInLargestGap(bands)
                        onUpdateSettings(dspSettings.copy(peqBands = nextBands, activePresetName = "Custom"))
                        onSelectBand(insertedIdx)
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("add_peq_band_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add Band", tint = palette.electricCyan, modifier = Modifier.size(18.dp))
                }
            }
            if (bands.size > 1) {
                IconButton(
                    onClick = {
                        val trimmed = PeqBandUtils.reindexSorted(
                            bands.filterIndexed { i, _ -> i != safeIndex }
                        )
                        onUpdateSettings(dspSettings.copy(peqBands = trimmed, activePresetName = "Custom"))
                        onSelectBand((safeIndex - 1).coerceIn(0, trimmed.lastIndex.coerceAtLeast(0)))
                    },
                    modifier = Modifier
                        .size(34.dp)
                        .testTag("remove_peq_band_button")
                ) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove Selected Band", tint = palette.errorRed, modifier = Modifier.size(16.dp))
                }
            }
        }

        // Band Active + Live Spectrum Overlay Toggles
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Band ${safeIndex + 1} Active", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Switch(
                    checked = activeBand.isEnabled,
                    onCheckedChange = { en ->
                        val updated = bands.toMutableList()
                        updated[safeIndex] = activeBand.copy(isEnabled = en)
                        onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.electricCyan,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.testTag("peq_band_enable_switch")
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("FFT Overlay", color = palette.textSecondary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                Switch(
                    checked = showLiveFftOverlay,
                    onCheckedChange = onToggleLiveFftOverlay,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.bitPerfectEmerald,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.testTag("peq_fft_overlay_switch")
                )
            }
        }

        // Filter Type Chips (incl. Notch & Band-Pass)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            PeqFilterType.entries.forEach { fType ->
                val isCurrent = activeBand.filterType == fType
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            val updated = bands.toMutableList()
                            updated[safeIndex] = activeBand.copy(filterType = fType)
                            onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                        }
                        .background(if (isCurrent) palette.electricCyan.copy(alpha = 0.18f) else palette.secondarySurface)
                        .border(1.dp, if (isCurrent) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 9.dp, vertical = 6.dp)
                        .testTag("peq_type_${fType.name.lowercase()}")
                ) {
                    Text(
                        text = fType.shortLabel,
                        color = if (isCurrent) palette.electricCyan else palette.textSecondary,
                        fontSize = 11.sp,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }

        // Slope Toggle for HPF / LPF (12 dB/oct vs 24 dB/oct Linkwitz-Riley / Butterworth cascade)
        if (hasSlopeControl) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text("Filter Slope", color = palette.textSecondary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(12, 24).forEach { slope ->
                        val active = activeBand.slopeDbPerOct == slope
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    val updated = bands.toMutableList()
                                    updated[safeIndex] = activeBand.copy(slopeDbPerOct = slope)
                                    onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                                }
                                .background(if (active) palette.electricCyan.copy(alpha = 0.18f) else palette.secondarySurface)
                                .border(1.dp, if (active) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                                .testTag("peq_slope_${slope}db")
                        ) {
                            Text(
                                text = "$slope dB/oct",
                                color = if (active) palette.electricCyan else palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }
        }

        // Frequency: Precision numeric input + fine steppers + log slider (20 Hz - 22.5 kHz)
        val commitFrequency: (Float, Boolean) -> Unit = { rawHz, sortNow ->
            val clampedHz = rawHz.coerceIn(INSPECTOR_MIN_FREQ_HZ, INSPECTOR_MAX_FREQ_HZ)
            val edited = activeBand.copy(freqHz = clampedHz)
            if (sortNow) {
                val (sortedBands, newIdx) = PeqBandUtils.updateBandAndSortByFrequency(bands, safeIndex, edited)
                onUpdateSettings(dspSettings.copy(peqBands = sortedBands, activePresetName = "Custom"))
                onSelectBand(newIdx)
            } else {
                val updated = bands.toMutableList()
                updated[safeIndex] = edited
                onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
            }
        }
        val freqNormalized = (ln(activeBand.freqHz.coerceIn(INSPECTOR_MIN_FREQ_HZ, INSPECTOR_MAX_FREQ_HZ) / INSPECTOR_MIN_FREQ_HZ) / ln(INSPECTOR_FREQ_RATIO)).coerceIn(0f, 1f)
        val freqStep = when {
            activeBand.freqHz < 100f -> 1f
            activeBand.freqHz < 1000f -> 10f
            activeBand.freqHz < 5000f -> 50f
            else -> 100f
        }
        PeqNumericParameterControl(
            label = "Frequency",
            unitSuffix = "Hz",
            numericText = "${activeBand.freqHz.roundToInt()}",
            sliderValue = freqNormalized,
            sliderRange = 0f..1f,
            accent = palette.electricCyan,
            inputTestTag = "peq_freq_input",
            decTestTag = "peq_freq_dec",
            incTestTag = "peq_freq_inc",
            sliderTestTag = "peq_freq_slider",
            onParseAndCommit = { txt ->
                val cleaned = txt.replace(",", "").trim()
                val parsed = cleaned.toFloatOrNull() ?: return@PeqNumericParameterControl false
                commitFrequency(parsed.roundToInt().toFloat(), true)
                true
            },
            onStepDecrement = { commitFrequency((activeBand.freqHz - freqStep).roundToInt().toFloat(), true) },
            onStepIncrement = { commitFrequency((activeBand.freqHz + freqStep).roundToInt().toFloat(), true) },
            onSliderChange = { norm ->
                val hz = (INSPECTOR_MIN_FREQ_HZ * INSPECTOR_FREQ_RATIO.pow(norm)).roundToInt().toFloat().coerceIn(INSPECTOR_MIN_FREQ_HZ, INSPECTOR_MAX_FREQ_HZ)
                commitFrequency(hz, false)
            },
            onSliderFinished = {
                val (sortedBands, newIdx) = PeqBandUtils.updateBandAndSortByFrequency(bands, safeIndex, activeBand)
                onUpdateSettings(dspSettings.copy(peqBands = sortedBands, activePresetName = "Custom"))
                onSelectBand(newIdx)
            }
        )

        if (hasGainControl) {
            PeqNumericParameterControl(
                label = "Gain",
                unitSuffix = "dB",
                numericText = "%.1f".format(activeBand.gainDb.coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB)),
                sliderValue = activeBand.gainDb.coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB),
                sliderRange = -INSPECTOR_MAX_GAIN_DB..INSPECTOR_MAX_GAIN_DB,
                accent = palette.bitPerfectEmerald,
                inputTestTag = "peq_gain_input",
                decTestTag = "peq_gain_dec",
                incTestTag = "peq_gain_inc",
                sliderTestTag = "peq_gain_slider",
                allowNegative = true,
                onResetNeutral = {
                    val updated = bands.toMutableList()
                    updated[safeIndex] = activeBand.copy(gainDb = 0f)
                    onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                },
                resetNeutralTestTag = "peq_gain_reset_zero",
                onParseAndCommit = { txt ->
                    val parsed = txt.trim().toFloatOrNull() ?: return@PeqNumericParameterControl false
                    val snapped = (Math.round(parsed.coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB) * 10f) / 10f)
                    val updated = bands.toMutableList()
                    updated[safeIndex] = activeBand.copy(gainDb = snapped)
                    onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                    true
                },
                onStepDecrement = {
                    val snapped = (Math.round((activeBand.gainDb - 0.5f).coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB) * 10f) / 10f)
                    val updated = bands.toMutableList()
                    updated[safeIndex] = activeBand.copy(gainDb = snapped)
                    onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                },
                onStepIncrement = {
                    val snapped = (Math.round((activeBand.gainDb + 0.5f).coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB) * 10f) / 10f)
                    val updated = bands.toMutableList()
                    updated[safeIndex] = activeBand.copy(gainDb = snapped)
                    onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                },
                onSliderChange = { g ->
                    val snapped = (Math.round(g.coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB) * 10f) / 10f)
                    val updated = bands.toMutableList()
                    updated[safeIndex] = activeBand.copy(gainDb = snapped)
                    onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                }
            )
        }

        PeqNumericParameterControl(
            label = "Q Factor",
            unitSuffix = "Q",
            numericText = "%.2f".format(activeBand.qFactor),
            sliderValue = activeBand.qFactor.coerceIn(0.3f, 8.0f),
            sliderRange = 0.3f..8.0f,
            accent = palette.textPrimary,
            inputTestTag = "peq_q_input",
            decTestTag = "peq_q_dec",
            incTestTag = "peq_q_inc",
            sliderTestTag = "peq_q_slider",
            onParseAndCommit = { txt ->
                val parsed = txt.trim().toFloatOrNull() ?: return@PeqNumericParameterControl false
                val snapped = (Math.round(parsed.coerceIn(0.2f, 12.0f) * 100f) / 100f)
                val updated = bands.toMutableList()
                updated[safeIndex] = activeBand.copy(qFactor = snapped)
                onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                true
            },
            onStepDecrement = {
                val snapped = (Math.round((activeBand.qFactor - 0.1f).coerceIn(0.2f, 12.0f) * 100f) / 100f)
                val updated = bands.toMutableList()
                updated[safeIndex] = activeBand.copy(qFactor = snapped)
                onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
            },
            onStepIncrement = {
                val snapped = (Math.round((activeBand.qFactor + 0.1f).coerceIn(0.2f, 12.0f) * 100f) / 100f)
                val updated = bands.toMutableList()
                updated[safeIndex] = activeBand.copy(qFactor = snapped)
                onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
            },
            onSliderChange = { q ->
                val snapped = (Math.round(q.coerceIn(0.3f, 8.0f) * 100f) / 100f)
                val updated = bands.toMutableList()
                updated[safeIndex] = activeBand.copy(qFactor = snapped)
                onUpdateSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PeqNumericParameterControl(
    label: String,
    unitSuffix: String,
    numericText: String,
    sliderValue: Float,
    sliderRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    inputTestTag: String,
    decTestTag: String,
    incTestTag: String,
    sliderTestTag: String,
    allowNegative: Boolean = false,
    onResetNeutral: (() -> Unit)? = null,
    resetNeutralTestTag: String? = null,
    onParseAndCommit: (String) -> Boolean,
    onStepDecrement: () -> Unit,
    onStepIncrement: () -> Unit,
    onSliderChange: (Float) -> Unit,
    onSliderFinished: (() -> Unit)? = null
) {
    val palette = AurisColors
    val focusManager = LocalFocusManager.current
    var draftText by remember(numericText) { mutableStateOf(numericText) }
    var isFocused by remember { mutableStateOf(false) }

    LaunchedEffect(numericText, isFocused) {
        if (!isFocused) {
            draftText = numericText
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(label, color = palette.textSecondary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                if (onResetNeutral != null) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable {
                                focusManager.clearFocus()
                                onResetNeutral()
                            }
                            .background(palette.secondarySurface)
                            .border(0.8.dp, palette.glassBorder, RoundedCornerShape(6.dp))
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .let { mod ->
                                if (resetNeutralTestTag != null) mod.testTag(resetNeutralTestTag) else mod
                            }
                    ) {
                        Text(
                            text = "0 dB",
                            color = palette.textSecondary,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 34.dp, minHeight = 34.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            focusManager.clearFocus()
                            onStepDecrement()
                        }
                        .background(palette.secondarySurface)
                        .border(0.8.dp, palette.glassBorder, RoundedCornerShape(6.dp))
                        .testTag(decTestTag),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Remove, contentDescription = "Decrease $label", tint = palette.textSecondary, modifier = Modifier.size(14.dp))
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.pitchBlack)
                        .border(1.dp, if (isFocused) accent else palette.glassBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp)
                ) {
                    BasicTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = accent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            textAlign = TextAlign.End
                        ),
                        cursorBrush = SolidColor(accent),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (allowNegative) KeyboardType.Text else KeyboardType.Decimal,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                if (!onParseAndCommit(draftText)) {
                                    draftText = numericText
                                }
                                focusManager.clearFocus()
                            }
                        ),
                        modifier = Modifier
                            .widthIn(min = 54.dp, max = 96.dp)
                            .onFocusChanged { state ->
                                if (isFocused && !state.isFocused) {
                                    if (!onParseAndCommit(draftText)) {
                                        draftText = numericText
                                    }
                                }
                                isFocused = state.isFocused
                            }
                            .testTag(inputTestTag)
                    )
                    Spacer(modifier = Modifier.width(3.dp))
                    Text(
                        text = unitSuffix,
                        color = palette.textTertiary,
                        fontSize = 9.5.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }

                Box(
                    modifier = Modifier
                        .defaultMinSize(minWidth = 34.dp, minHeight = 34.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            focusManager.clearFocus()
                            onStepIncrement()
                        }
                        .background(palette.secondarySurface)
                        .border(0.8.dp, palette.glassBorder, RoundedCornerShape(6.dp))
                        .testTag(incTestTag),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Increase $label", tint = accent, modifier = Modifier.size(14.dp))
                }
            }
        }
        Slider(
            value = sliderValue.coerceIn(sliderRange.start, sliderRange.endInclusive),
            onValueChange = onSliderChange,
            onValueChangeFinished = onSliderFinished,
            valueRange = sliderRange,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = palette.interactiveSurface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 28.dp)
                .testTag(sliderTestTag)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FirConvolutionInspector(
    dspSettings: DspSettings,
    firSummary: FirImpulseSummary,
    onUpdateSettings: (DspSettings) -> Unit,
    onImportCustomFirWav: (uriStr: String, displayName: String) -> Unit,
    onResetFir: () -> Unit,
    firDiagnostics: FirEngineDiagnostics = FirEngineDiagnostics(),
    onRetryCustomFir: () -> Unit = {},
    onConfirmResampledCustomFir: () -> Unit = {},
    onDismissCustomFirWarning: () -> Unit = {},
    onRerunBenchmark: () -> Unit = {}
) {
    val palette = AurisColors
    val context = LocalContext.current
    val conv = dspSettings.convolution
    val wavPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "Custom IR.wav"
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) {
                            displayName = c.getString(idx) ?: displayName
                        }
                    }
                }
            } catch (_: Exception) {}
            onImportCustomFirWav(uri.toString(), displayName)
        }
    }

    InspectorShell(
        title = "FIR CONVOLUTION ENGINE",
        trailingActionLabel = "Reset FIR",
        trailingActionTag = "inspector_reset_fir_button",
        onTrailingAction = onResetFir
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("FIR Convolution Active", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Text(
                    text = if (conv.customIrName != null) "Custom IR: ${conv.customIrName}" else conv.profileName,
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Switch(
                checked = conv.isEnabled,
                onCheckedChange = { en ->
                    onUpdateSettings(dspSettings.copy(convolution = conv.copy(isEnabled = en)))
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.bitPerfectEmerald,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("fir_enable_switch")
            )
        }

        // Authentic IR Metadata Readout
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.secondarySurface)
                .border(1.dp, palette.glassBorder, RoundedCornerShape(10.dp))
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricChip("Taps", "${firSummary.tapCount}")
            MetricChip("Duration", "%.1f ms".format(firSummary.durationMs))
            MetricChip("Rate", "${firSummary.sampleRateHz} Hz")
            MetricChip("Ch", "${firSummary.channelCount}")
            MetricChip("Latency", "%.1f ms".format(firSummary.fftLatencyMs))
        }

        // Adaptive FIR Capability & Live Telemetry Readout
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.secondarySurface)
                .border(1.dp, palette.glassBorder, RoundedCornerShape(10.dp))
                .padding(10.dp)
                .testTag("fir_adaptive_telemetry_card"),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "ADAPTIVE ENGINE • ${firDiagnostics.convolutionEngine.uppercase()}",
                    color = palette.electricCyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = firDiagnostics.benchmarkStatus,
                    color = palette.bitPerfectEmerald,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MetricChip("Verified Cap", if (firDiagnostics.maxVerifiedBuiltInTaps > 0) "${firDiagnostics.maxVerifiedBuiltInTaps}" else "Pending")
                MetricChip("Load", "%.1f%%".format(firDiagnostics.processingLoadPercent))
                MetricChip("RAM", "%.2f MB".format(firDiagnostics.memoryUsageMb))
                MetricChip("XRuns", "${firDiagnostics.audioUnderrunCount}")
                MetricChip("Stability", firDiagnostics.processingStability)
            }
            Text(
                text = "Partitions: ${firDiagnostics.partitionConfiguration} • Out: ${firDiagnostics.activeOutputSampleRateHz} Hz • Route: ${firDiagnostics.outputRoute}",
                color = palette.textTertiary,
                fontSize = 10.sp,
                fontFamily = PlusJakartaSans
            )
            if (firDiagnostics.importedIrOriginalSampleCount != null && firDiagnostics.importedIrSampleRateHz != null) {
                Text(
                    text = "Custom WAV Preserved: ${firDiagnostics.importedIrOriginalSampleCount} samples @ ${firDiagnostics.importedIrSampleRateHz} Hz (${firDiagnostics.importedIrChannelCount ?: firSummary.channelCount}ch)",
                    color = palette.bitPerfectEmerald,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
            }
            OutlinedButton(
                onClick = onRerunBenchmark,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("fir_rebenchmark_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(15.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Re-Evaluate Device FIR Capability",
                    color = palette.electricCyan,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Strict Custom IR Compatibility Warning Banner (Non-destructive; keeps previous valid IR intact)
        val warn = firDiagnostics.customIrWarning
        if (warn.hasPendingWarning) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.tubeAmber.copy(alpha = 0.12f))
                    .border(1.dp, palette.tubeAmber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                    .padding(10.dp)
                    .testTag("fir_custom_warning_banner"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Warning, contentDescription = "Custom IR Warning", tint = palette.tubeAmber, modifier = Modifier.size(16.dp))
                    Text(
                        text = "Custom IR Compatibility Warning",
                        color = palette.tubeAmber,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
                Text(
                    text = warn.warningMessage ?: "Selected custom WAV impulse exceeds safe real-time limits. Original file untouched.",
                    color = palette.textPrimary,
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onRetryCustomFir,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.tubeAmber, contentColor = palette.accentOnPrimary),
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("fir_custom_retry_button")
                    ) {
                        Text("Retry", fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans, textAlign = TextAlign.Center)
                    }
                    OutlinedButton(
                        onClick = onDismissCustomFirWarning,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("fir_custom_dismiss_button")
                    ) {
                        Text("Dismiss", color = palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans, textAlign = TextAlign.Center)
                    }
                }
                if (warn.canOfferResampledCopy) {
                    OutlinedButton(
                        onClick = onConfirmResampledCustomFir,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("fir_custom_resample_copy_button")
                    ) {
                        Text(
                            text = "Create Processing Copy @ ${warn.activeOutputSampleRateHz} Hz (Original Preserved)",
                            color = palette.electricCyan,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
        }

        // Built-in target IR profiles
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            FirImpulseEngine.BUILTIN_TARGETS.forEach { profile ->
                val selected = conv.customIrUri == null && conv.profileName == profile
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onUpdateSettings(
                                dspSettings.copy(
                                    convolution = conv.copy(
                                        isEnabled = true,
                                        profileName = profile,
                                        customIrUri = null,
                                        customIrName = null
                                    )
                                )
                            )
                        }
                        .background(if (selected) palette.electricCyan.copy(alpha = 0.16f) else palette.secondarySurface)
                        .border(1.dp, if (selected) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                ) {
                    Text(profile, color = if (selected) palette.electricCyan else palette.textSecondary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                }
            }
        }

        OutlinedButton(
            onClick = { wavPicker.launch(arrayOf("audio/wav", "audio/x-wav", "*/*")) },
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("load_custom_wav_ir_button")
        ) {
            Icon(Icons.Default.FolderOpen, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Load Custom .WAV Impulse Response", color = palette.electricCyan, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans, textAlign = TextAlign.Center)
        }

        CompactParameterSlider(
            label = "Wet / Dry Mix",
            valueText = "%.0f%%".format(conv.wetDryMix * 100f),
            value = conv.wetDryMix,
            valueRange = 0f..1f,
            accent = palette.bitPerfectEmerald,
            testTag = "fir_wet_dry_slider",
            onValueChange = { w ->
                onUpdateSettings(dspSettings.copy(convolution = conv.copy(wetDryMix = w)))
            }
        )

        PeqNumericParameterControl(
            label = "Convolution Pre-Gain",
            unitSuffix = "dB",
            numericText = "%.1f".format(conv.preGainDb.coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB)),
            sliderValue = conv.preGainDb.coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB),
            sliderRange = -INSPECTOR_MAX_GAIN_DB..INSPECTOR_MAX_GAIN_DB,
            accent = palette.electricCyan,
            inputTestTag = "fir_pregain_input",
            decTestTag = "fir_pregain_dec",
            incTestTag = "fir_pregain_inc",
            sliderTestTag = "fir_pregain_slider",
            allowNegative = true,
            onResetNeutral = {
                onUpdateSettings(dspSettings.copy(convolution = conv.copy(preGainDb = 0f)))
            },
            resetNeutralTestTag = "fir_pregain_reset_zero",
            onParseAndCommit = { txt ->
                val parsed = txt.trim().toFloatOrNull() ?: return@PeqNumericParameterControl false
                val snapped = (Math.round(parsed.coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB) * 10f) / 10f)
                onUpdateSettings(dspSettings.copy(convolution = conv.copy(preGainDb = snapped)))
                true
            },
            onStepDecrement = {
                val snapped = (Math.round((conv.preGainDb - 0.1f).coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB) * 10f) / 10f)
                onUpdateSettings(dspSettings.copy(convolution = conv.copy(preGainDb = snapped)))
            },
            onStepIncrement = {
                val snapped = (Math.round((conv.preGainDb + 0.1f).coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB) * 10f) / 10f)
                onUpdateSettings(dspSettings.copy(convolution = conv.copy(preGainDb = snapped)))
            },
            onSliderChange = { g ->
                val snapped = (Math.round(g.coerceIn(-INSPECTOR_MAX_GAIN_DB, INSPECTOR_MAX_GAIN_DB) * 10f) / 10f)
                onUpdateSettings(dspSettings.copy(convolution = conv.copy(preGainDb = snapped)))
            }
        )
    }
}

@Composable
fun DynamicsInspector(
    dspSettings: DspSettings,
    telemetry: DynamicsTelemetry,
    onUpdateSettings: (DspSettings) -> Unit,
    onResetDynamics: () -> Unit
) {
    val palette = AurisColors
    val dyn = dspSettings.dynamics
    InspectorShell(
        title = "DYNAMICS & LIMITER",
        trailingActionLabel = "Reset Dyn",
        trailingActionTag = "inspector_reset_dynamics_button",
        onTrailingAction = onResetDynamics
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Compressor", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Text("In ${"%.1f".format(telemetry.inputPeakDb)} dBFS • Out ${"%.1f".format(telemetry.outputPeakDb)} dBFS", color = palette.textTertiary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans)
            }
            Switch(
                checked = dyn.isEnabled,
                onCheckedChange = { onUpdateSettings(dspSettings.copy(dynamics = dyn.copy(isEnabled = it))) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.electricCyan,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("dynamics_enable_switch")
            )
        }

        CompactParameterSlider("Threshold", "%.1f dB".format(dyn.thresholdDb), dyn.thresholdDb, -48f..0f, palette.electricCyan, "dyn_threshold_slider") {
            onUpdateSettings(dspSettings.copy(dynamics = dyn.copy(thresholdDb = Math.round(it * 2f) / 2f)))
        }
        CompactParameterSlider("Ratio", "%.1f : 1".format(dyn.ratio), dyn.ratio, 1f..20f, palette.electricCyan, "dyn_ratio_slider") {
            onUpdateSettings(dspSettings.copy(dynamics = dyn.copy(ratio = Math.round(it * 10f) / 10f)))
        }
        CompactParameterSlider("Attack", "%.0f ms".format(dyn.attackMs), dyn.attackMs, 1f..150f, palette.textPrimary, "dyn_attack_slider") {
            onUpdateSettings(dspSettings.copy(dynamics = dyn.copy(attackMs = it.roundToInt().toFloat())))
        }
        CompactParameterSlider("Release", "%.0f ms".format(dyn.releaseMs), dyn.releaseMs, 10f..1000f, palette.textPrimary, "dyn_release_slider") {
            onUpdateSettings(dspSettings.copy(dynamics = dyn.copy(releaseMs = it.roundToInt().toFloat())))
        }
        CompactParameterSlider("Makeup Gain", "%+.1f dB".format(dyn.makeupGainDb), dyn.makeupGainDb, 0f..12f, palette.bitPerfectEmerald, "dyn_makeup_slider") {
            onUpdateSettings(dspSettings.copy(dynamics = dyn.copy(makeupGainDb = Math.round(it * 10f) / 10f)))
        }

        HorizontalDivider(color = palette.glassBorder)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "True-Peak Limiter",
                color = palette.textPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Switch(
                checked = dyn.limiterEnabled,
                onCheckedChange = { onUpdateSettings(dspSettings.copy(dynamics = dyn.copy(limiterEnabled = it))) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.tubeAmber,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("limiter_enable_switch")
            )
        }
        if (dyn.limiterEnabled) {
            CompactParameterSlider("Limiter Ceiling", "%.1f dB".format(dyn.limiterCeilingDb), dyn.limiterCeilingDb, -6f..0f, palette.tubeAmber, "dyn_ceiling_slider") {
                onUpdateSettings(dspSettings.copy(dynamics = dyn.copy(limiterCeilingDb = Math.round(it * 10f) / 10f)))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpatialInspector(
    dspSettings: DspSettings,
    onUpdateSettings: (DspSettings) -> Unit,
    onResetSpatial: () -> Unit,
    spatialRuntimeState: SpatialRuntimeState = SpatialRuntimeState(),
    onLoadCustomSofa: (Uri, String?) -> Unit = { _, _ -> },
    onClearCustomSofa: () -> Unit = {},
    onRecenterHeadTracking: () -> Unit = {}
) {
    val palette = AurisColors
    val context = LocalContext.current
    val cf = dspSettings.crossfeed
    val sp = dspSettings.spatial
    val saf = sp.safConfig
    val bal = dspSettings.balance
    val activeMode = SafSpatialMode.fromCode(saf.modeCode)
    var sofaLoadFeedback by remember { mutableStateOf<String?>(null) }

    val sofaPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } catch (_: Exception) {}
            var displayName = uri.lastPathSegment ?: "custom_hrtf.sofa"
            try {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) displayName = c.getString(idx) ?: displayName
                    }
                }
            } catch (_: Exception) {}
            if (!displayName.lowercase().endsWith(".sofa")) {
                sofaLoadFeedback = "Rejected '$displayName': only .sofa HRTF files are supported."
            } else {
                sofaLoadFeedback = null
                onLoadCustomSofa(uri, displayName)
            }
        }
    }

    InspectorShell(
        title = "SPATIAL AUDIO & CROSSFEED",
        trailingActionLabel = "Reset Spatial",
        trailingActionTag = "inspector_reset_spatial_button",
        onTrailingAction = onResetSpatial
    ) {
        // Master SAF 3D Spatial Engine switch
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("SAF Spatial Audio Engine (C++)", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                Text(
                    text = if (sp.safEnabled) {
                        "${activeMode.label} • ${if (spatialRuntimeState.sofaStatus.isCustomLoaded) "Custom .SOFA" else "Built-in KEMAR"}"
                    } else {
                        "Bypassed • Enable for 3D Binaural, Virtual Speakers, Surround, Ambisonics & Room"
                    },
                    color = if (sp.safEnabled) palette.electricCyan else palette.textSecondary,
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Switch(
                checked = sp.safEnabled,
                onCheckedChange = { enabled ->
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safEnabled = enabled)))
                },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.electricCyan,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("saf_spatial_enable_switch")
            )
        }

        // Spatial processing mode selector
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SafSpatialMode.entries.forEach { m ->
                val selected = saf.modeCode == m.code
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onUpdateSettings(
                                dspSettings.copy(
                                    spatial = sp.copy(safConfig = saf.copy(modeCode = m.code))
                                )
                            )
                        }
                        .background(if (selected) palette.electricCyan.copy(alpha = 0.18f) else palette.secondarySurface)
                        .border(1.dp, if (selected) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("saf_mode_${m.name.lowercase()}")
                ) {
                    Text(
                        text = m.shortLabel,
                        color = if (selected) palette.electricCyan else palette.textSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }

        // Mode-specific SAF controls
        when (activeMode) {
            SafSpatialMode.BINAURAL_3D -> {
                CompactParameterSlider("Source Azimuth", "%+.0f deg".format(saf.azimuthOffsetDeg), saf.azimuthOffsetDeg, -180f..180f, palette.electricCyan, "saf_azimuth_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(azimuthOffsetDeg = Math.round(it).toFloat()))))
                }
                CompactParameterSlider("Source Elevation", "%+.0f deg".format(saf.elevationOffsetDeg), saf.elevationOffsetDeg, -90f..90f, palette.electricCyan, "saf_elevation_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(elevationOffsetDeg = Math.round(it).toFloat()))))
                }
                CompactParameterSlider("Source Distance", "%.2f m".format(saf.sourceDistanceMeters), saf.sourceDistanceMeters, 0.3f..8.0f, palette.bitPerfectEmerald, "saf_distance_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(sourceDistanceMeters = Math.round(it * 20f) / 20f))))
                }
                CompactParameterSlider("Stereo Spread", "%.0f%%".format(saf.stereoSpread * 100f), saf.stereoSpread, 0f..2f, palette.bitPerfectEmerald, "saf_spread_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(stereoSpread = Math.round(it * 20f) / 20f))))
                }
            }
            SafSpatialMode.VIRTUAL_SPEAKER -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SafVirtualLayout.entries.forEach { layout ->
                        ToggleChip(layout.label, saf.virtualLayoutCode == layout.code, "saf_vlayout_${layout.name.lowercase()}", Modifier.weight(1f)) {
                            onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(virtualLayoutCode = layout.code))))
                        }
                    }
                }
                CompactParameterSlider("Speaker Angle", "%.0f deg".format(saf.speakerAngleDeg), saf.speakerAngleDeg, 15f..60f, palette.electricCyan, "saf_speaker_angle_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(speakerAngleDeg = Math.round(it).toFloat()))))
                }
                CompactParameterSlider("Speaker Separation", "%.2fx".format(saf.speakerSeparation), saf.speakerSeparation, 0.5f..1.8f, palette.bitPerfectEmerald, "saf_speaker_sep_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(speakerSeparation = Math.round(it * 20f) / 20f))))
                }
                CompactParameterSlider("Phantom Center Gain", "%.2fx".format(saf.phantomCenterGain), saf.phantomCenterGain, 0f..1.5f, palette.tubeAmber, "saf_phantom_center_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(phantomCenterGain = Math.round(it * 20f) / 20f))))
                }
            }
            SafSpatialMode.SURROUND -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SafSurroundLayout.entries.forEach { layout ->
                        ToggleChip(layout.label, saf.surroundLayoutCode == layout.code, "saf_surround_${layout.name.lowercase()}", Modifier.weight(1f)) {
                            onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(surroundLayoutCode = layout.code))))
                        }
                    }
                }
                Text(
                    text = if (spatialRuntimeState.telemetry.validationWarning.isNotBlank()) {
                        spatialRuntimeState.telemetry.validationWarning
                    } else {
                        "Decodes ${SafSurroundLayout.fromCode(saf.surroundLayoutCode).label} virtual speaker array onto active headphone HRTF."
                    },
                    color = if (spatialRuntimeState.telemetry.validationWarning.isNotBlank()) palette.tubeAmber else palette.textSecondary,
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            SafSpatialMode.AMBISONICS -> {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SafAmbiOrder.entries.forEach { ord ->
                        ToggleChip(ord.label, saf.ambisonicsOrder == ord.order, "saf_ambi_order_${ord.order}", Modifier.weight(1f)) {
                            onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(ambisonicsOrder = ord.order))))
                        }
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SafAmbiChannelOrder.entries.forEach { chOrd ->
                        ToggleChip(chOrd.label, saf.ambisonicsChannelOrderCode == chOrd.code, "saf_ambi_ch_${chOrd.name.lowercase()}", Modifier.weight(1f)) {
                            onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(ambisonicsChannelOrderCode = chOrd.code))))
                        }
                    }
                    SafAmbiNorm.entries.forEach { norm ->
                        ToggleChip(norm.label, saf.ambisonicsNormCode == norm.code, "saf_ambi_norm_${norm.name.lowercase()}", Modifier.weight(1f)) {
                            onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(ambisonicsNormCode = norm.code))))
                        }
                    }
                }
                CompactParameterSlider("Scene Yaw", "%+.0f deg".format(saf.sceneYawDeg), saf.sceneYawDeg, -180f..180f, palette.electricCyan, "saf_ambi_yaw_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(sceneYawDeg = Math.round(it).toFloat()))))
                }
                CompactParameterSlider("Scene Pitch", "%+.0f deg".format(saf.scenePitchDeg), saf.scenePitchDeg, -90f..90f, palette.electricCyan, "saf_ambi_pitch_slider") {
                    onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(scenePitchDeg = Math.round(it).toFloat()))))
                }
            }
            SafSpatialMode.ROOM_ACOUSTICS,
            SafSpatialMode.HEAD_TRACKING -> Unit
        }

        // Room Acoustics block (toggleable alongside any mode, primary in Room mode)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Room Acoustics (Early Reflections + FDN)", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Text("Size %.0f%% • RT60 %.2fs • Wet %.0f%%".format(saf.roomSize * 100f, saf.roomReverbTimeSec, saf.roomWetDryMix * 100f), color = palette.textSecondary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans)
            }
            Switch(
                checked = saf.roomEnabled,
                onCheckedChange = { onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(roomEnabled = it)))) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.tubeAmber,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("saf_room_enable_switch")
            )
        }
        if (saf.roomEnabled || activeMode == SafSpatialMode.ROOM_ACOUSTICS) {
            CompactParameterSlider("Room Size", "%.0f%%".format(saf.roomSize * 100f), saf.roomSize, 0f..1f, palette.tubeAmber, "saf_room_size_slider") {
                onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(roomSize = Math.round(it * 20f) / 20f))))
            }
            CompactParameterSlider("Reverb Time (RT60)", "%.2f s".format(saf.roomReverbTimeSec), saf.roomReverbTimeSec, 0.1f..2.5f, palette.tubeAmber, "saf_room_rt60_slider") {
                onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(roomReverbTimeSec = Math.round(it * 20f) / 20f))))
            }
            CompactParameterSlider("Room Wet/Dry", "%.0f%%".format(saf.roomWetDryMix * 100f), saf.roomWetDryMix, 0f..1f, palette.bitPerfectEmerald, "saf_room_mix_slider") {
                onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(roomWetDryMix = Math.round(it * 20f) / 20f))))
            }
        }

        // Custom SOFA HRTF / SourceDirectivity Import + Status
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.secondarySurface)
                .border(1.dp, palette.glassBorder, RoundedCornerShape(10.dp))
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Column(modifier = Modifier.widthIn(min = 180.dp).padding(end = 8.dp)) {
                    Text("SOFA Personalized HRTF", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                    val sofa = spatialRuntimeState.sofaStatus
                    val importErr = spatialRuntimeState.sofaImportError
                    val activeSizeSuffix = if (spatialRuntimeState.sofaFileSizeBytes > 0L) {
                        val sizeMb = spatialRuntimeState.sofaFileSizeBytes / (1024f * 1024f)
                        if (sizeMb >= 1f) String.format(java.util.Locale.US, " • %.1f MB", sizeMb) else ""
                    } else ""
                    val rLabel = if (sofa.numReceivers == 1) "Directivity R=1" else "${sofa.numReceivers} ears"
                    Text(
                        text = when {
                            spatialRuntimeState.isLoadingSofa -> "Importing & streaming .SOFA dataset..."
                            sofaLoadFeedback != null -> sofaLoadFeedback!!
                            importErr.isNotBlank() -> importErr
                            !sofa.isValid && sofa.errorMessage.isNotBlank() -> sofa.errorMessage
                            sofa.isCustomLoaded -> "${spatialRuntimeState.activeSofaName.ifBlank { "Custom" }} • ${sofa.numMeasurements} dirs • $rLabel • ${sofa.irLength} taps @ ${sofa.sampleRate} Hz$activeSizeSuffix"
                            else -> "Built-in KEMAR Minimal-Phase HRIR Dataset"
                        },
                        color = when {
                            spatialRuntimeState.isLoadingSofa -> palette.electricCyan
                            sofaLoadFeedback != null || importErr.isNotBlank() || !sofa.isValid -> palette.tubeAmber
                            else -> palette.textSecondary
                        },
                        fontSize = 10.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OutlinedButton(
                        onClick = { sofaPickerLauncher.launch(arrayOf("*/*")) },
                        enabled = !spatialRuntimeState.isLoadingSofa,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.heightIn(min = 48.dp).testTag("spatial_sofa_load_button")
                    ) {
                        Icon(Icons.Default.FolderOpen, contentDescription = "Load SOFA HRTF", tint = palette.electricCyan, modifier = Modifier.size(14.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = if (spatialRuntimeState.isLoadingSofa) "Loading..." else "Load .SOFA",
                            color = palette.electricCyan,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    if (spatialRuntimeState.sofaStatus.isCustomLoaded && !spatialRuntimeState.isLoadingSofa) {
                        IconButton(
                            onClick = {
                                sofaLoadFeedback = null
                                onClearCustomSofa()
                            },
                            modifier = Modifier.size(48.dp).testTag("spatial_sofa_clear_button")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Clear Custom SOFA", tint = palette.tubeAmber, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
            if (spatialRuntimeState.isLoadingSofa) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(2.dp))
                        .testTag("spatial_sofa_loading_indicator"),
                    color = palette.electricCyan,
                    trackColor = palette.interactiveSurface
                )
            }
            val sofaNote = spatialRuntimeState.telemetry.validationWarning
            if (sofaNote.isNotBlank() && spatialRuntimeState.sofaStatus.isCustomLoaded && !spatialRuntimeState.isLoadingSofa) {
                Text(
                    text = sofaNote,
                    color = palette.textTertiary,
                    fontSize = 10.sp,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.testTag("spatial_sofa_validation_note")
                )
            }
        }

        // Real Gyroscope Head Tracking (TYPE_ROTATION_VECTOR)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(modifier = Modifier.widthIn(min = 180.dp).padding(end = 8.dp)) {
                Text("Head Tracking (3-DOF Rotation Vector)", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Text(
                    text = when {
                        !spatialRuntimeState.isSensorAvailable -> "Hardware TYPE_ROTATION_VECTOR sensor unavailable on this device"
                        saf.headTrackingEnabled && spatialRuntimeState.isTrackingActive ->
                            String.format(java.util.Locale.US, "Active • Yaw %+.1f° / Pitch %+.1f° / Roll %+.1f°", spatialRuntimeState.headOrientation.yawDeg, spatialRuntimeState.headOrientation.pitchDeg, spatialRuntimeState.headOrientation.rollDeg)
                        saf.headTrackingEnabled -> "Armed • Activates automatically while audio is playing"
                        else -> "Disabled • Keeps soundfield locked to listener center"
                    },
                    color = if (!spatialRuntimeState.isSensorAvailable && saf.headTrackingEnabled) palette.tubeAmber else palette.textSecondary,
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (saf.headTrackingEnabled && spatialRuntimeState.isSensorAvailable) {
                    OutlinedButton(
                        onClick = onRecenterHeadTracking,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.heightIn(min = 44.dp).testTag("recenter_head_tracking_button")
                    ) {
                        Text("Recenter", color = palette.tubeAmber, fontSize = 10.5.sp, fontFamily = PlusJakartaSans)
                    }
                }
                Switch(
                    checked = saf.headTrackingEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateSettings(dspSettings.copy(spatial = sp.copy(safConfig = saf.copy(headTrackingEnabled = enabled))))
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.tubeAmber,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.testTag("saf_head_tracking_switch")
                )
            }
        }

        HorizontalDivider(color = palette.glassBorder)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Binaural Crossfeed (Jan Meier)", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Text("${cf.cutoffFreqHz} Hz ILD low-pass • %.1f dB feed".format(cf.crossfeedLevelDb), color = palette.textSecondary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans)
            }
            Switch(
                checked = cf.isEnabled,
                onCheckedChange = { onUpdateSettings(dspSettings.copy(crossfeed = cf.copy(isEnabled = it))) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.electricCyan,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("crossfeed_enable_switch")
            )
        }

        CompactParameterSlider("Crossfeed Cutoff", "${cf.cutoffFreqHz} Hz", cf.cutoffFreqHz.toFloat(), 250f..2000f, palette.electricCyan, "crossfeed_cutoff_slider") {
            onUpdateSettings(dspSettings.copy(crossfeed = cf.copy(cutoffFreqHz = it.roundToInt())))
        }
        CompactParameterSlider("Crossfeed Level", "%.1f dB".format(cf.crossfeedLevelDb), cf.crossfeedLevelDb, -12f..-1f, palette.electricCyan, "crossfeed_level_slider") {
            onUpdateSettings(dspSettings.copy(crossfeed = cf.copy(crossfeedLevelDb = Math.round(it * 10f) / 10f)))
        }

        HorizontalDivider(color = palette.glassBorder)

        CompactParameterSlider("Stereo Width (M/S)", "%.0f%%".format(sp.stereoWidth * 100f), sp.stereoWidth, 0f..2f, palette.bitPerfectEmerald, "spatial_width_slider") {
            onUpdateSettings(dspSettings.copy(spatial = sp.copy(stereoWidth = Math.round(it * 100f) / 100f)))
        }
        CompactParameterSlider("Mid/Side Trim", "%+.1f dB".format(sp.midSideBalanceDb), sp.midSideBalanceDb, -6f..6f, palette.electricCyan, "spatial_ms_slider") {
            onUpdateSettings(dspSettings.copy(spatial = sp.copy(midSideBalanceDb = Math.round(it * 10f) / 10f)))
        }
        CompactParameterSlider("L/R Channel Balance", "%+.1f dB".format(bal.balanceTrimDb), bal.balanceTrimDb, -6f..6f, palette.textPrimary, "channel_balance_slider") {
            onUpdateSettings(dspSettings.copy(balance = bal.copy(balanceTrimDb = Math.round(it * 10f) / 10f)))
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ToggleChip("Mono Fold", sp.isMonoFold, "spatial_mono_fold_chip", Modifier.weight(1f)) {
                onUpdateSettings(dspSettings.copy(spatial = sp.copy(isMonoFold = !sp.isMonoFold)))
            }
            ToggleChip("Invert R Phase", sp.invertRightPolarity, "spatial_invert_r_chip", Modifier.weight(1f)) {
                onUpdateSettings(dspSettings.copy(spatial = sp.copy(invertRightPolarity = !sp.invertRightPolarity)))
            }
        }
    }
}

@Composable
fun HarmonicInspector(
    dspSettings: DspSettings,
    onUpdateSettings: (DspSettings) -> Unit,
    onResetHarmonic: () -> Unit
) {
    val palette = AurisColors
    val harm = dspSettings.harmonic
    InspectorShell(
        title = "HARMONIC SATURATION",
        trailingActionLabel = "Reset Harm",
        trailingActionTag = "inspector_reset_harmonic_button",
        onTrailingAction = onResetHarmonic
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Harmonic Waveshaper (DC-Blocked)", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Text(if (harm.isEnabled) "Active: Asymmetric even/odd saturation" else "Off by default for transparent reference output", color = palette.textSecondary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans)
            }
            Switch(
                checked = harm.isEnabled,
                onCheckedChange = { onUpdateSettings(dspSettings.copy(harmonic = harm.copy(isEnabled = it))) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.tubeAmber,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("harmonic_enable_switch")
            )
        }
        CompactParameterSlider("Drive", "%.0f%%".format(harm.drive * 100f), harm.drive, 0f..1f, palette.tubeAmber, "harmonic_drive_slider") {
            onUpdateSettings(dspSettings.copy(harmonic = harm.copy(drive = it)))
        }
        CompactParameterSlider("Even Harmonic Bias (2nd)", "%.0f%%".format(harm.evenHarmonicBias * 100f), harm.evenHarmonicBias, 0f..1f, palette.electricCyan, "harmonic_even_slider") {
            onUpdateSettings(dspSettings.copy(harmonic = harm.copy(evenHarmonicBias = it)))
        }
        CompactParameterSlider("Wet / Dry Mix", "%.0f%%".format(harm.wetDryMix * 100f), harm.wetDryMix, 0f..1f, palette.bitPerfectEmerald, "harmonic_mix_slider") {
            onUpdateSettings(dspSettings.copy(harmonic = harm.copy(wetDryMix = it)))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MasteringInspector(
    dspSettings: DspSettings,
    dspClipTelemetry: DspClipTelemetry,
    analysisSnapshot: AudioAnalysisSnapshot,
    onUpdateSettings: (DspSettings) -> Unit,
    onToggleAntiClipping: (Boolean) -> Unit,
    onResetMastering: () -> Unit
) {
    val palette = AurisColors
    InspectorShell(
        title = "MASTERING, REPLAYGAIN & LOUDNESS",
        trailingActionLabel = "Reset Master",
        trailingActionTag = "inspector_reset_mastering_button",
        onTrailingAction = onResetMastering
    ) {
        // Real Loudness & Headroom Metrics
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.secondarySurface)
                .border(1.dp, palette.glassBorder, RoundedCornerShape(10.dp))
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricChip("M-LUFS", "%.1f".format(analysisSnapshot.lufsMomentary))
            MetricChip("S-LUFS", "%.1f".format(analysisSnapshot.lufsShortTerm))
            MetricChip("I-LUFS", "%.1f".format(analysisSnapshot.lufsIntegrated))
            MetricChip("Peak", "%.1f".format(analysisSnapshot.truePeakDb))
            MetricChip("Crest", "%.1f dB".format(analysisSnapshot.crestFactorDb))
        }

        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("ReplayGain Preamp", color = palette.textSecondary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans)
            Text(
                text = "%+.1f dB".format(dspSettings.replayGain.preampGainDb),
                color = if (dspClipTelemetry.isClipping) palette.errorRed else palette.electricCyan,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.testTag("replaygain_preamp_value")
            )
        }

        Slider(
            value = dspSettings.replayGain.preampGainDb.coerceIn(-INSPECTOR_MAX_GAIN_DB, 12f),
            onValueChange = {
                onUpdateSettings(
                    dspSettings.copy(
                        replayGain = dspSettings.replayGain.copy(
                            isEnabled = true,
                            preampGainDb = (Math.round(it.coerceIn(-INSPECTOR_MAX_GAIN_DB, 12f) * 10f) / 10f)
                        )
                    )
                )
            },
            valueRange = -INSPECTOR_MAX_GAIN_DB..12f,
            enabled = dspSettings.isMasterDspEnabled,
            colors = SliderDefaults.colors(
                thumbColor = if (dspClipTelemetry.isClipping) palette.errorRed else palette.electricCyan,
                activeTrackColor = if (dspClipTelemetry.isClipping) palette.errorRed else palette.electricCyan,
                inactiveTrackColor = palette.interactiveSurface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .testTag("replaygain_preamp_slider")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Anti-Clipping Guard", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Text("Auto-attenuates Preamp when EQ boost exceeds headroom", color = palette.textSecondary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans)
            }
            Switch(
                checked = dspSettings.replayGain.preventClipping,
                onCheckedChange = onToggleAntiClipping,
                enabled = dspSettings.isMasterDspEnabled,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.bitPerfectEmerald,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("anti_clipping_switch")
            )
        }

        val clipBgColor = when {
            dspClipTelemetry.isClipping -> palette.errorRed.copy(alpha = 0.14f)
            dspSettings.replayGain.preventClipping && dspSettings.isMasterDspEnabled -> palette.bitPerfectEmerald.copy(alpha = 0.1f)
            else -> palette.secondarySurface
        }
        val clipBorderColor = when {
            dspClipTelemetry.isClipping -> palette.errorRed.copy(alpha = 0.45f)
            dspSettings.replayGain.preventClipping && dspSettings.isMasterDspEnabled -> palette.bitPerfectEmerald.copy(alpha = 0.45f)
            else -> palette.glassBorder
        }
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(clipBgColor)
                .border(1.dp, clipBorderColor, RoundedCornerShape(10.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .testTag("clip_telemetry_banner"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.widthIn(min = 180.dp)) {
                Icon(
                    imageVector = if (dspClipTelemetry.isClipping) Icons.Default.Warning else Icons.Default.Verified,
                    contentDescription = null,
                    tint = if (dspClipTelemetry.isClipping) palette.errorRed else if (dspSettings.replayGain.preventClipping) palette.bitPerfectEmerald else palette.electricCyan,
                    modifier = Modifier.size(17.dp)
                )
                Column {
                    Text(
                        text = when {
                            !dspSettings.isMasterDspEnabled -> "DSP BYPASSED"
                            dspClipTelemetry.isClipping -> "CLIPPING DETECTED (${"%+.1f".format(maxOf(dspClipTelemetry.preLimiterPeakDb, dspClipTelemetry.predictedPeakBoostDb))} dB)"
                            dspSettings.replayGain.preventClipping -> "ZERO CLIPPING • PREAMP PROTECTED"
                            else -> "HEADROOM CLEAN"
                        },
                        color = if (dspClipTelemetry.isClipping) palette.errorRed else if (dspSettings.replayGain.preventClipping) palette.bitPerfectEmerald else palette.textPrimary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                    Text(
                        text = if (dspClipTelemetry.recommendedPreampDb < -0.05f) {
                            "Recommended Preamp: %+.1f dB".format(dspClipTelemetry.recommendedPreampDb)
                        } else {
                            "No negative preamp reduction required"
                        },
                        color = palette.textSecondary,
                        fontSize = 10.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
            if (dspClipTelemetry.clipCount > 0) {
                Text("${dspClipTelemetry.clipCount} clips", color = palette.tubeAmber, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalysisInspector(
    mode: AnalysisDisplayMode,
    isFrozen: Boolean,
    snapshot: AudioAnalysisSnapshot,
    onSelectMode: (AnalysisDisplayMode) -> Unit,
    onToggleFreeze: (Boolean) -> Unit
) {
    val palette = AurisColors
    InspectorShell(title = "REAL-TIME SIGNAL TELEMETRY") {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            AnalysisDisplayMode.entries.forEach { m ->
                val active = mode == m
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onSelectMode(m) }
                        .background(if (active) palette.electricCyan.copy(alpha = 0.16f) else palette.secondarySurface)
                        .border(1.dp, if (active) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
                        .padding(horizontal = 10.dp, vertical = 7.dp)
                        .testTag("analysis_mode_${m.name.lowercase()}")
                ) {
                    Text(m.label, color = if (active) palette.electricCyan else palette.textSecondary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Freeze Telemetry Frame",
                color = palette.textPrimary,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Switch(
                checked = isFrozen,
                onCheckedChange = onToggleFreeze,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.tubeAmber,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("analysis_freeze_switch")
            )
        }

        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(palette.secondarySurface)
                .border(1.dp, palette.glassBorder, RoundedCornerShape(10.dp))
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            MetricChip("L RMS", "%.1f dB".format(snapshot.rmsLeftDb))
            MetricChip("R RMS", "%.1f dB".format(snapshot.rmsRightDb))
            MetricChip("Phase", "%+.2f".format(snapshot.phaseCorrelation))
            MetricChip("DC", "%.4f".format(snapshot.dcOffset))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InspectorShell(
    title: String,
    trailingActionLabel: String? = null,
    trailingActionTag: String? = null,
    onTrailingAction: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val palette = AurisColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .aurisGlassPanel(shape = RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                color = palette.electricCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 0.8.sp
            )
            if (trailingActionLabel != null && onTrailingAction != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onTrailingAction() }
                        .padding(horizontal = 6.dp, vertical = 4.dp)
                        .let { if (trailingActionTag != null) it.testTag(trailingActionTag) else it }
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = palette.tubeAmber, modifier = Modifier.size(13.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(trailingActionLabel, color = palette.tubeAmber, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                }
            }
        }
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactParameterSlider(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    accent: Color,
    testTag: String,
    onValueChange: (Float) -> Unit
) {
    val palette = AurisColors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, color = palette.textSecondary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
            Text(valueText, color = accent, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = palette.interactiveSurface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 28.dp)
                .testTag(testTag)
        )
    }
}

@Composable
private fun MetricChip(label: String, value: String) {
    val palette = AurisColors
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = palette.textTertiary, fontSize = 9.sp, fontFamily = PlusJakartaSans, textAlign = TextAlign.Center)
        Text(value, color = palette.textPrimary, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ToggleChip(
    label: String,
    active: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = AurisColors
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 38.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable { onClick() }
            .background(if (active) palette.electricCyan.copy(alpha = 0.16f) else palette.secondarySurface)
            .border(1.dp, if (active) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) palette.electricCyan else palette.textSecondary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.Center
        )
    }
}
