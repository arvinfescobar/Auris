package com.example.ui.components

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.SpectrumVisualizerDamping
import com.example.audio.engine.SpectrumVisualizerStyle
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DISPLAY_BAR_COUNT = 32

/**
 * Pure cover-art Audio Spectrum Visualizer overlay.
 * Renders strictly the animated spectrum geometry with zero text labels or configuration buttons
 * on top of the album artwork.
 */
@Composable
fun NowPlayingSpectrumVisualizer(
    spectrumBands: FloatArray,
    isPlaying: Boolean,
    style: SpectrumVisualizerStyle,
    damping: SpectrumVisualizerDamping,
    showPeaks: Boolean,
    showColor: Boolean = false,
    isCompact: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (isCompact) 10.dp else 16.dp, vertical = if (isCompact) 10.dp else 16.dp)
            .testTag("now_playing_spectrum_visualizer")
    ) {
        NowPlayingSpectrumCanvas(
            spectrumBands = spectrumBands,
            isPlaying = isPlaying,
            style = style,
            damping = damping,
            showPeaks = showPeaks,
            showColor = showColor,
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Pop-up configuration container opened from the Now Playing top bar Spectrum button.
 * Lets the user choose style, damping, peak hold, and frequency color with a live preview
 * before displaying the visualizer on the album cover art—or turn the visualizer off from inside the config.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpectrumVisualizerConfigDialog(
    isEnabled: Boolean,
    spectrumBands: FloatArray,
    isPlaying: Boolean,
    style: SpectrumVisualizerStyle,
    damping: SpectrumVisualizerDamping,
    showPeaks: Boolean,
    showColor: Boolean = false,
    onSelectStyle: (SpectrumVisualizerStyle) -> Unit,
    onSelectDamping: (SpectrumVisualizerDamping) -> Unit,
    onToggleShowPeaks: (Boolean) -> Unit,
    onToggleShowColor: (Boolean) -> Unit = {},
    onSetEnabled: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val primaryTone = if (palette.isDark) {
        lerp(palette.textPrimary, palette.electricCyan, 0.38f)
    } else {
        lerp(palette.textPrimary, palette.electricCyan, 0.42f)
    }
    val previewBands = remember(spectrumBands, isPlaying) {
        val hasEnergy = isPlaying && spectrumBands.any { it > 0.01f }
        if (hasEnergy) {
            spectrumBands
        } else {
            // Static gentle reference contour for popup style comparison when paused/silent
            FloatArray(64) { idx ->
                val x = idx / 63f
                (0.24f + 0.48f * kotlin.math.abs(sin(x * PI * 2.4f + 0.5f)).toFloat() * (1f - 0.32f * x))
                    .coerceIn(0.08f, 0.92f)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.elevatedSurface,
        shape = RoundedCornerShape(24.dp),
        title = {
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
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = primaryTone,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "SPECTRUM VISUALIZER",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(100.dp),
                            tintColor = if (isEnabled) palette.electricCyan else palette.secondarySurface,
                            tintAlpha = if (isEnabled) 0.16f else 0.55f,
                            borderColor = if (isEnabled) palette.electricCyan.copy(alpha = 0.45f) else palette.glassBorder,
                            borderWidth = 0.75.dp
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (isEnabled) "ON COVER" else "OFF",
                        color = if (isEnabled) palette.electricCyan else palette.textTertiary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .testTag("spectrum_config_panel"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Style Preview Container inside the popup
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(74.dp)
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(14.dp),
                            tintColor = palette.secondarySurface,
                            tintAlpha = if (palette.isDark) 0.62f else 0.74f,
                            borderColor = palette.glassBorder,
                            borderWidth = 0.75.dp
                        )
                        .padding(horizontal = 12.dp, vertical = 10.dp)
                ) {
                    NowPlayingSpectrumCanvas(
                        spectrumBands = previewBands,
                        isPlaying = true,
                        style = style,
                        damping = damping,
                        showPeaks = showPeaks,
                        showColor = showColor,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "VISUALIZER STYLE",
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpectrumVisualizerStyle.entries.forEach { item ->
                            VisualizerConfigChip(
                                label = item.title,
                                selected = item == style,
                                accentColor = primaryTone,
                                onClick = { onSelectStyle(item) },
                                modifier = Modifier.testTag("spectrum_style_${item.name.lowercase()}")
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "RESPONSE & PEAKS",
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpectrumVisualizerDamping.entries.forEach { mode ->
                            VisualizerConfigChip(
                                label = mode.title,
                                selected = mode == damping,
                                accentColor = primaryTone,
                                onClick = { onSelectDamping(mode) },
                                modifier = Modifier.testTag("spectrum_damping_${mode.name.lowercase()}")
                            )
                        }
                        VisualizerConfigChip(
                            label = if (showPeaks) "Peak Hold: On" else "Peak Hold: Off",
                            selected = showPeaks,
                            accentColor = primaryTone,
                            onClick = { onToggleShowPeaks(!showPeaks) },
                            modifier = Modifier.testTag("spectrum_peaks_toggle")
                        )
                        VisualizerConfigChip(
                            label = if (showColor) "Spectrum Color: On" else "Spectrum Color: Off",
                            selected = showColor,
                            accentColor = primaryTone,
                            onClick = { onToggleShowColor(!showColor) },
                            modifier = Modifier.testTag("spectrum_color_toggle")
                        )
                    }
                }

                // Explicit action bar inside config popup: Turn Off Visualizer + Display on Cover Art
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            onSetEnabled(false)
                            onDismiss()
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("spectrum_turn_off_button")
                    ) {
                        Text(
                            text = "Turn Off",
                            color = if (isEnabled) palette.errorRed else palette.textSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    Button(
                        onClick = {
                            onSetEnabled(true)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.electricCyan,
                            contentColor = palette.accentOnPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("spectrum_apply_display_button")
                    ) {
                        Text(
                            text = if (isEnabled) "Done" else "Display on Cover",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }
        },
        confirmButton = {}
    )
}

@Composable
fun NowPlayingSpectrumCanvas(
    spectrumBands: FloatArray,
    isPlaying: Boolean,
    style: SpectrumVisualizerStyle,
    damping: SpectrumVisualizerDamping,
    showPeaks: Boolean,
    showColor: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors

    val targetBands = remember(spectrumBands, isPlaying) {
        FloatArray(DISPLAY_BAR_COUNT) { idx ->
            if (!isPlaying || spectrumBands.isEmpty()) {
                0f
            } else {
                val srcStart = (idx * spectrumBands.size) / DISPLAY_BAR_COUNT
                val srcEnd = (((idx + 1) * spectrumBands.size) / DISPLAY_BAR_COUNT).coerceAtLeast(srcStart + 1)
                var sum = 0f
                var count = 0
                for (s in srcStart until srcEnd.coerceAtMost(spectrumBands.size)) {
                    val v = spectrumBands[s]
                    if (v.isFinite()) {
                        sum += v.coerceIn(0f, 1f)
                        count++
                    }
                }
                if (count > 0) (sum / count).coerceIn(0f, 1f) else 0f
            }
        }
    }

    val smoothedLevels = remember { FloatArray(DISPLAY_BAR_COUNT) { 0f } }
    val peakLevels = remember { FloatArray(DISPLAY_BAR_COUNT) { 0f } }
    var frameTick by remember { mutableIntStateOf(0) }

    val targetHash = remember(targetBands, isPlaying) {
        var h = if (isPlaying) 1 else 0
        for (i in targetBands.indices) {
            h = 31 * h + (targetBands[i] * 1000f).roundToInt()
        }
        h
    }

    LaunchedEffect(targetHash, damping, showPeaks) {
        for (step in 0 until 90) {
            var maxDiff = 0f
            var activePeakDecay = false
            withFrameNanos {
                for (i in 0 until DISPLAY_BAR_COUNT) {
                    val target = targetBands[i]
                    val cur = smoothedLevels[i]
                    val alpha = if (target >= cur) damping.attackAlpha else damping.releaseAlpha
                    val next = if (abs(target - cur) < 0.002f) target else cur + (target - cur) * alpha
                    smoothedLevels[i] = next
                    val diff = abs(target - next)
                    if (diff > maxDiff) maxDiff = diff

                    if (showPeaks) {
                        if (next >= peakLevels[i]) {
                            peakLevels[i] = next
                        } else {
                            val dropped = (peakLevels[i] - 0.0085f).coerceAtLeast(next)
                            if (abs(dropped - peakLevels[i]) > 0.001f) activePeakDecay = true
                            peakLevels[i] = dropped
                        }
                    } else {
                        peakLevels[i] = 0f
                    }
                }
                frameTick++
            }
            if (maxDiff < 0.002f && !activePeakDecay) break
        }
    }

    val primaryTone = if (palette.isDark) {
        lerp(palette.textPrimary, palette.electricCyan, 0.38f)
    } else {
        lerp(palette.textPrimary, palette.electricCyan, 0.42f)
    }
    val secondaryTone = if (palette.isDark) {
        palette.textSecondary.copy(alpha = 0.45f)
    } else {
        palette.textSecondary.copy(alpha = 0.36f)
    }
    val peakTone = if (palette.isDark) {
        lerp(palette.textSecondary, palette.tubeAmber, 0.32f).copy(alpha = 0.72f)
    } else {
        palette.textPrimary.copy(alpha = 0.58f)
    }
    val gridHairline = palette.glassBorder.copy(alpha = if (palette.isDark) 0.50f else 0.72f)
    val spectrumLowColor = if (palette.isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    val spectrumMidColor = if (palette.isDark) Color(0xFF34D399) else Color(0xFF059669)
    val spectrumHighColor = if (palette.isDark) Color(0xFFFBBF24) else Color(0xFFD97706)

    fun toneForBand(fraction: Float): Color {
        if (!showColor) return primaryTone
        val t = fraction.coerceIn(0f, 1f)
        return if (t <= 0.5f) {
            lerp(spectrumLowColor, spectrumMidColor, t * 2f)
        } else {
            lerp(spectrumMidColor, spectrumHighColor, (t - 0.5f) * 2f)
        }
    }

    Canvas(modifier = modifier) {
        val tickObserver = frameTick
        if (tickObserver < 0) return@Canvas

        val w = size.width
        val h = size.height
        if (w <= 2f || h <= 2f) return@Canvas

        val topPad = 2.dp.toPx()
        val bottomPad = 2.dp.toPx()
        val usableH = (h - topPad - bottomPad).coerceAtLeast(1f)
        val baseY = topPad + usableH

        drawLine(
            color = gridHairline,
            start = Offset(0f, baseY),
            end = Offset(w, baseY),
            strokeWidth = 0.75.dp.toPx()
        )

        when (style) {
            SpectrumVisualizerStyle.REFINED_BARS -> {
                val slotW = w / DISPLAY_BAR_COUNT
                val barW = (slotW * 0.56f).coerceIn(2.dp.toPx(), 7.dp.toPx())
                val capR = barW * 0.45f
                for (i in 0 until DISPLAY_BAR_COUNT) {
                    val amp = smoothedLevels[i].coerceIn(0.025f, 1f)
                    val barH = (amp * usableH).coerceAtLeast(1.5.dp.toPx())
                    val leftX = i * slotW + (slotW - barW) / 2f
                    val topY = baseY - barH
                    val bandFrac = if (DISPLAY_BAR_COUNT > 1) i.toFloat() / (DISPLAY_BAR_COUNT - 1f) else 0f
                    val barTone = toneForBand(bandFrac)

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                barTone.copy(alpha = 0.88f),
                                barTone.copy(alpha = 0.34f)
                            ),
                            startY = topY,
                            endY = baseY
                        ),
                        topLeft = Offset(leftX, topY),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(capR, capR)
                    )

                    if (showPeaks && peakLevels[i] > 0.04f) {
                        val peakY = (baseY - peakLevels[i].coerceIn(0f, 1f) * usableH).coerceAtLeast(topPad)
                        drawLine(
                            color = if (showColor) barTone.copy(alpha = 0.82f) else peakTone,
                            start = Offset(leftX, peakY),
                            end = Offset(leftX + barW, peakY),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            SpectrumVisualizerStyle.HARMONIC_RIBBON -> {
                val pts = Array(DISPLAY_BAR_COUNT) { i ->
                    val x = if (DISPLAY_BAR_COUNT > 1) {
                        (i.toFloat() / (DISPLAY_BAR_COUNT - 1)) * w
                    } else 0f
                    val amp = smoothedLevels[i].coerceIn(0.02f, 1f)
                    Offset(x, baseY - amp * usableH)
                }
                val strokePath = Path()
                val fillPath = Path()
                strokePath.moveTo(pts[0].x, pts[0].y)
                fillPath.moveTo(pts[0].x, baseY)
                fillPath.lineTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val prev = pts[i - 1]
                    val cur = pts[i]
                    val midX = (prev.x + cur.x) * 0.5f
                    strokePath.cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                    fillPath.cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                }
                fillPath.lineTo(pts.last().x, baseY)
                fillPath.close()

                if (showColor) {
                    drawPath(
                        path = fillPath,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                spectrumLowColor.copy(alpha = 0.24f),
                                spectrumMidColor.copy(alpha = 0.24f),
                                spectrumHighColor.copy(alpha = 0.24f)
                            ),
                            startX = 0f,
                            endX = w
                        )
                    )
                    drawPath(
                        path = strokePath,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                spectrumLowColor.copy(alpha = 0.90f),
                                spectrumMidColor.copy(alpha = 0.90f),
                                spectrumHighColor.copy(alpha = 0.90f)
                            ),
                            startX = 0f,
                            endX = w
                        ),
                        style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
                    )
                } else {
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                primaryTone.copy(alpha = 0.26f),
                                primaryTone.copy(alpha = 0.02f)
                            ),
                            startY = topPad,
                            endY = baseY
                        )
                    )
                    drawPath(
                        path = strokePath,
                        color = primaryTone.copy(alpha = 0.90f),
                        style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                if (showPeaks) {
                    val peakPath = Path()
                    for (i in 0 until DISPLAY_BAR_COUNT) {
                        val x = if (DISPLAY_BAR_COUNT > 1) (i.toFloat() / (DISPLAY_BAR_COUNT - 1)) * w else 0f
                        val py = (baseY - peakLevels[i].coerceIn(0.02f, 1f) * usableH).coerceAtLeast(topPad)
                        if (i == 0) peakPath.moveTo(x, py)
                        else {
                            val pxPrev = ((i - 1).toFloat() / (DISPLAY_BAR_COUNT - 1)) * w
                            val pyPrev = (baseY - peakLevels[i - 1].coerceIn(0.02f, 1f) * usableH).coerceAtLeast(topPad)
                            val mx = (pxPrev + x) * 0.5f
                            peakPath.cubicTo(mx, pyPrev, mx, py, x, py)
                        }
                    }
                    drawPath(
                        path = peakPath,
                        color = secondaryTone,
                        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            SpectrumVisualizerStyle.MIRROR_PULSE -> {
                val centerY = topPad + usableH * 0.5f
                drawLine(
                    color = gridHairline,
                    start = Offset(0f, centerY),
                    end = Offset(w, centerY),
                    strokeWidth = 0.7.dp.toPx()
                )
                val slotW = w / DISPLAY_BAR_COUNT
                val strokeW = (slotW * 0.36f).coerceIn(1.5.dp.toPx(), 3.6.dp.toPx())
                for (i in 0 until DISPLAY_BAR_COUNT) {
                    val amp = smoothedLevels[i].coerceIn(0.03f, 1f)
                    val halfH = (amp * usableH * 0.48f).coerceAtLeast(1.5.dp.toPx())
                    val cx = i * slotW + slotW * 0.5f
                    val bandFrac = if (DISPLAY_BAR_COUNT > 1) i.toFloat() / (DISPLAY_BAR_COUNT - 1f) else 0f
                    val pulseTone = toneForBand(bandFrac)

                    drawLine(
                        color = pulseTone.copy(alpha = 0.86f),
                        start = Offset(cx, centerY - halfH),
                        end = Offset(cx, centerY + halfH),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )

                    if (showPeaks && peakLevels[i] > 0.05f) {
                        val peakHalf = (peakLevels[i].coerceIn(0f, 1f) * usableH * 0.48f)
                        val dotTint = if (showColor) pulseTone.copy(alpha = 0.85f) else peakTone
                        drawCircle(
                            color = dotTint,
                            radius = strokeW * 0.55f,
                            center = Offset(cx, (centerY - peakHalf).coerceAtLeast(topPad))
                        )
                        drawCircle(
                            color = dotTint,
                            radius = strokeW * 0.55f,
                            center = Offset(cx, (centerY + peakHalf).coerceAtMost(baseY))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VisualizerConfigChip(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(
                if (selected) accentColor.copy(alpha = if (palette.isDark) 0.22f else 0.14f)
                else palette.interactiveSurface.copy(alpha = 0.45f)
            )
            .border(
                width = 0.75.dp,
                color = if (selected) accentColor.copy(alpha = 0.65f) else palette.glassBorder,
                shape = RoundedCornerShape(100.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) palette.textPrimary else palette.textSecondary,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = PlusJakartaSans,
            maxLines = 1
        )
    }
}
