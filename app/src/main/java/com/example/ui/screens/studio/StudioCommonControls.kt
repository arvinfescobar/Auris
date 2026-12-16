package com.example.ui.screens.studio

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.MaterialYouSwitch
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.ensureContrastForeground
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun StudioSectionCard(
    title: String,
    subtitle: String? = null,
    onResetSection: (() -> Unit)? = null,
    resetTestTag: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(scheme.surfaceContainer)
            .border(1.dp, scheme.outlineVariant.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = scheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS)
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        color = scheme.onSurfaceVariant,
                        fontSize = 11.5.sp,
                        fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
                    )
                }
            }
            if (onResetSection != null) {
                IconButton(
                    onClick = onResetSection,
                    modifier = Modifier
                        .size(48.dp)
                        .let { if (resetTestTag != null) it.testTag(resetTestTag) else it }
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Reset $title",
                        tint = scheme.primary
                    )
                }
            }
        }
        content()
    }
}

@Composable
fun StudioLabeledSlider(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    onValueChange: (Float) -> Unit,
    steps: Int = 0,
    testTag: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                color = scheme.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
            )
            Text(
                text = valueText,
                color = scheme.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier
                .fillMaxWidth()
                .let { if (testTag != null) it.testTag(testTag) else it }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun <T> StudioChoiceChips(
    label: String? = null,
    items: List<T>,
    selected: T,
    itemLabel: (T) -> String,
    onSelect: (T) -> Unit,
    scrollable: Boolean = false,
    tagPrefix: String = "studio_chip"
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                color = scheme.onSurfaceVariant,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
            )
        }
        val chipContent: @Composable (T) -> Unit = { item ->
            val active = item == selected
            Box(
                modifier = Modifier
                    .heightIn(min = 38.dp)
                    .testTag("${tagPrefix}_${item.toString().lowercase()}")
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (active) scheme.primaryContainer else scheme.surfaceContainerHigh)
                    .border(
                        width = if (active) 1.5.dp else 1.dp,
                        color = if (active) scheme.primary else scheme.outlineVariant.copy(alpha = 0.6f),
                        shape = RoundedCornerShape(12.dp)
                    )
                    .clickable { onSelect(item) }
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = itemLabel(item),
                    color = if (active) scheme.onPrimaryContainer else scheme.onSurface,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                )
            }
        }
        if (scrollable) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items.forEach { chipContent(it) }
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items.forEach { chipContent(it) }
            }
        }
    }
}

@Composable
fun StudioToggleRow(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(
                text = title,
                color = scheme.onSurface,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = scheme.onSurfaceVariant,
                    fontSize = 11.sp,
                    fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
                )
            }
        }
        MaterialYouSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.let { if (testTag != null) it.testTag(testTag) else it }
        )
    }
}

@Composable
fun StudioColorSwatchRow(
    label: String,
    argb: Long?,
    fallbackColor: Color,
    allowClear: Boolean = false,
    onColorSelected: (Long?) -> Unit,
    testTag: String? = null
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    var showPicker by remember { mutableStateOf(false) }
    val displayColor = argb?.let { Color(it) } ?: fallbackColor

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable { showPicker = true }
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .let { if (testTag != null) it.testTag(testTag) else it },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = scheme.onSurface,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
            )
            Text(
                text = if (argb == null && allowClear) "Using Material You Default" else "#%08X".format(displayColor.toArgb()),
                color = scheme.onSurfaceVariant,
                fontSize = 11.sp,
                fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (allowClear && argb != null) {
                TextButton(onClick = { onColorSelected(null) }) {
                    Text("Auto", fontSize = 11.sp)
                }
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(displayColor)
                    .border(1.5.dp, scheme.outline, CircleShape)
            )
        }
    }

    if (showPicker) {
        StudioColorPickerDialog(
            title = label,
            initialArgb = displayColor.toArgb().toLong() and 0xFFFFFFFFL,
            referenceSurface = scheme.surface,
            onConfirm = { picked ->
                onColorSelected(picked)
                showPicker = false
            },
            onDismiss = { showPicker = false }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioColorPickerDialog(
    title: String,
    initialArgb: Long,
    referenceSurface: Color,
    onConfirm: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val initColor = Color(initialArgb)
    var red by remember { mutableFloatStateOf((initColor.red * 255f).roundToInt().toFloat()) }
    var green by remember { mutableFloatStateOf((initColor.green * 255f).roundToInt().toFloat()) }
    var blue by remember { mutableFloatStateOf((initColor.blue * 255f).roundToInt().toFloat()) }
    var hexInput by remember { mutableStateOf("#%06X".format(initColor.toArgb() and 0xFFFFFF)) }

    val currentColor = Color(
        red = (red.roundToInt().coerceIn(0, 255)) / 255f,
        green = (green.roundToInt().coerceIn(0, 255)) / 255f,
        blue = (blue.roundToInt().coerceIn(0, 255)) / 255f,
        alpha = 1f
    )
    val fgInk = ensureContrastForeground(currentColor)
    val ratioVsSurface = contrastRatio(currentColor, referenceSurface)

    val quickSwatches = listOf(
        0xFF3E6BA8L, 0xFF386A50L, 0xFF9C472FL, 0xFF6B539CL,
        0xFF825B12L, 0xFF1D6A78L, 0xFF9E3A53L, 0xFF494D54L,
        0xFF0E141CL, 0xFFF4F6FAL, 0xFF00B4D8L, 0xFF10B981L
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(currentColor)
                        .border(1.dp, scheme.outline, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "#%06X • Contrast vs Surface %.1f:1".format(currentColor.toArgb() and 0xFFFFFF, ratioVsSurface),
                        color = fgInk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickSwatches.forEach { hex ->
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(Color(hex))
                                .border(1.dp, scheme.outline, CircleShape)
                                .clickable {
                                    val c = Color(hex)
                                    red = (c.red * 255f).roundToInt().toFloat()
                                    green = (c.green * 255f).roundToInt().toFloat()
                                    blue = (c.blue * 255f).roundToInt().toFloat()
                                    hexInput = "#%06X".format(hex.toInt() and 0xFFFFFF)
                                }
                        )
                    }
                }

                OutlinedTextField(
                    value = hexInput,
                    onValueChange = { raw ->
                        hexInput = raw
                        val cleaned = raw.trim().removePrefix("#")
                        if (cleaned.length == 6) {
                            cleaned.toLongOrNull(16)?.let { rgb ->
                                val c = Color(0xFF000000L or rgb)
                                red = (c.red * 255f).roundToInt().toFloat()
                                green = (c.green * 255f).roundToInt().toFloat()
                                blue = (c.blue * 255f).roundToInt().toFloat()
                            }
                        }
                    },
                    label = { Text("Hex (#RRGGBB)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                StudioLabeledSlider("Red", red, 0f..255f, "${red.roundToInt()}", {
                    red = it
                    hexInput = "#%02X%02X%02X".format(red.roundToInt(), green.roundToInt(), blue.roundToInt())
                })
                StudioLabeledSlider("Green", green, 0f..255f, "${green.roundToInt()}", {
                    green = it
                    hexInput = "#%02X%02X%02X".format(red.roundToInt(), green.roundToInt(), blue.roundToInt())
                })
                StudioLabeledSlider("Blue", blue, 0f..255f, "${blue.roundToInt()}", {
                    blue = it
                    hexInput = "#%02X%02X%02X".format(red.roundToInt(), green.roundToInt(), blue.roundToInt())
                })
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm((currentColor.toArgb().toLong() and 0xFFFFFFFFL)) }) {
                Text("Apply Color")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

private fun contrastRatio(a: Color, b: Color): Float {
    val la = a.luminance()
    val lb = b.luminance()
    val lighter = max(la, lb)
    val darker = min(la, lb)
    return (lighter + 0.05f) / (darker + 0.05f)
}
