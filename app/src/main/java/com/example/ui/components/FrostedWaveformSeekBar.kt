package com.example.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import kotlin.math.abs

/**
 * High-performance frosted glass seekbar rendering a static audio waveform envelope.
 *
 * Designed for bit-perfect playback scrubbing with:
 * - Zero per-frame object allocations inside [Canvas] onDraw (only scalar math + precomputed colors).
 * - Translucent specular-rimmed glass housing (`cinencciGlassPanel`) with subtle bottom waveform reflection.
 * - Fractional pixel-accurate split between played gradient energy and unplayed frosted glass bars.
 * - Tap-to-seek, 1:1 horizontal drag, and vertical precision modes (`1:1 SCRUB`, `HALF 0.5×`, `FINE 0.25×`).
 * - A/B loop translucent region band and clickable markers (`seek_marker_pin_a` / `seek_marker_pin_b`).
 */
@Composable
fun FrostedWaveformSeekBar(
    waveformBars: FloatArray,
    animatedProgress: Float,
    safeDuration: Long,
    positionMs: Long,
    isDraggingSeekSlider: Boolean,
    isLoopActive: Boolean,
    loopStartMs: Long?,
    loopEndMs: Long?,
    isCompact: Boolean,
    scrubPrecisionLabel: String,
    onDragStart: (progress: Float, precision: String, deltaMs: Long) -> Unit,
    onDragMove: (progress: Float, precision: String, deltaMs: Long) -> Unit,
    onDragEnd: (seekTargetMs: Long) -> Unit,
    onTapSeek: (seekTargetMs: Long) -> Unit,
    onJumpToLoopPoint: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current

    val containerHeightDp = if (isCompact) 58.dp else 68.dp
    val panelCorner = RoundedCornerShape(if (isCompact) 15.dp else 18.dp)

    val cursorGlowRadiusDp by animateDpAsState(
        targetValue = if (isDraggingSeekSlider) 9.dp else 5.dp,
        animationSpec = spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMedium),
        label = "frosted_cursor_glow"
    )

    val playedStartColor = palette.electricCyan
    val playedEndColor = palette.bitPerfectEmerald
    val unplayedColor = if (palette.isDark) {
        Color.White.copy(alpha = 0.22f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.18f)
    }
    val cursorColor = if (palette.isDark) Color.White else palette.textPrimary
    val loopBandColor = palette.electricCyan.copy(alpha = 0.16f)
    val baselineColor = if (palette.isDark) {
        Color.White.copy(alpha = 0.10f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.08f)
    }

    // Precompute per-bar played colors so onDraw performs zero allocations
    val barCount = waveformBars.size.coerceAtLeast(1)
    val playedBarColors = remember(barCount, playedStartColor, playedEndColor) {
        Array(barCount) { idx ->
            val t = if (barCount > 1) idx.toFloat() / (barCount - 1) else 0f
            lerp(playedStartColor, playedEndColor, t)
        }
    }

    val loopAFrac = if (isLoopActive && loopStartMs != null && safeDuration > 0L) {
        (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    } else null
    val loopBFrac = if (isLoopActive && loopEndMs != null && safeDuration > 0L) {
        (loopEndMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    } else null

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = containerHeightDp)
    ) {
        val availableWidth = maxWidth
        val horizontalInsetDp = 12.dp
        val innerWidthPx = with(density) { (availableWidth - horizontalInsetDp * 2).toPx().coerceAtLeast(1f) }
        val insetPx = with(density) { horizontalInsetDp.toPx() }
        val fineBand1Px = with(density) { 48.dp.toPx() }
        val fineBand2Px = with(density) { 96.dp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(containerHeightDp)
                .cinencciGlassPanel(
                    shape = panelCorner,
                    tintColor = if (palette.isDark) palette.elevatedSurface else Color.White,
                    tintAlpha = if (palette.isDark) 0.56f else 0.72f,
                    accentColor = palette.electricCyan,
                    accentGlowAlpha = if (isDraggingSeekSlider) 0.13f else 0.07f,
                    borderColor = if (isDraggingSeekSlider) {
                        palette.electricCyan.copy(alpha = 0.52f)
                    } else {
                        palette.glassBorder
                    },
                    borderWidth = if (isDraggingSeekSlider) 1.15.dp else 0.9.dp,
                    shadowElevation = if (palette.isDark) 0.dp else 6.dp
                )
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(animatedProgress.coerceIn(0f, 1f), 0f..1f)
                    setProgress { target ->
                        val clamped = target.coerceIn(0f, 1f)
                        val newPos = (clamped * safeDuration).toLong().coerceIn(0L, safeDuration)
                        onTapSeek(newPos)
                        true
                    }
                }
                .pointerInput(safeDuration, innerWidthPx, insetPx) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val downProgress = ((downPos.x - insetPx) / innerWidthPx).coerceIn(0f, 1f)
                        var lockedScrub = false
                        var anchorY = downPos.y
                        var latestProgress = downProgress
                        var accumDx = 0f
                        var accumDy = 0f
                        var curLabel = scrubPrecisionLabel

                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            if (!change.pressed) {
                                if (lockedScrub) {
                                    val newPos = (latestProgress * safeDuration).toLong().coerceIn(0L, safeDuration)
                                    onDragEnd(newPos)
                                } else {
                                    val tapPos = (downProgress * safeDuration).toLong().coerceIn(0L, safeDuration)
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onTapSeek(tapPos)
                                }
                                break
                            }

                            val delta = change.positionChange()
                            if (!lockedScrub) {
                                accumDx += delta.x
                                accumDy += delta.y
                                if (abs(accumDx) > touchSlop && abs(accumDx) >= abs(accumDy)) {
                                    lockedScrub = true
                                    anchorY = change.position.y
                                    latestProgress = (downProgress + (accumDx / innerWidthPx)).coerceIn(0f, 1f)
                                    curLabel = "1:1 SCRUB"
                                    onDragStart(
                                        latestProgress,
                                        curLabel,
                                        (latestProgress * safeDuration).toLong() - positionMs
                                    )
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    change.consume()
                                } else if (abs(accumDy) > touchSlop && abs(accumDy) > abs(accumDx)) {
                                    break
                                }
                            } else {
                                val verticalOffset = abs(change.position.y - anchorY)
                                val sensitivity = when {
                                    verticalOffset >= fineBand2Px -> 0.25f
                                    verticalOffset >= fineBand1Px -> 0.5f
                                    else -> 1.0f
                                }
                                val nextLabel = when {
                                    verticalOffset >= fineBand2Px -> "FINE 0.25×"
                                    verticalOffset >= fineBand1Px -> "HALF 0.5×"
                                    else -> "1:1 SCRUB"
                                }
                                if (nextLabel != curLabel) {
                                    curLabel = nextLabel
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                }
                                latestProgress = (latestProgress + (delta.x / innerWidthPx) * sensitivity).coerceIn(0f, 1f)
                                onDragMove(
                                    latestProgress,
                                    curLabel,
                                    (latestProgress * safeDuration).toLong() - positionMs
                                )
                                change.consume()
                            }
                        }
                    }
                }
                .testTag("playback_scrubber")
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = horizontalInsetDp, vertical = if (isCompact) 7.dp else 8.dp)
            ) {
                val drawW = size.width
                val drawH = size.height
                if (drawW <= 4f || drawH <= 4f) return@Canvas

                // Split vertically: upper 72% primary waveform, subtle 24% frosted reflection below axis
                val axisY = drawH * 0.72f
                val maxUpperH = (axisY - 2.dp.toPx()).coerceAtLeast(4f)
                val maxLowerH = (drawH - axisY - 2.dp.toPx()).coerceAtLeast(2f)

                val clampedProgress = animatedProgress.coerceIn(0f, 1f)
                val playheadX = clampedProgress * drawW

                // Translucent A/B Loop span band behind waveform
                if (loopAFrac != null && loopBFrac != null && loopBFrac > loopAFrac) {
                    val startX = loopAFrac * drawW
                    val endX = loopBFrac * drawW
                    drawRoundRect(
                        color = loopBandColor,
                        topLeft = Offset(startX, 0f),
                        size = Size((endX - startX).coerceAtLeast(2f), drawH),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }

                // Hairline glass baseline separating waveform & reflection
                drawLine(
                    color = baselineColor,
                    start = Offset(0f, axisY),
                    end = Offset(drawW, axisY),
                    strokeWidth = 0.8.dp.toPx()
                )

                val minGap = 1.1.dp.toPx()
                val step = drawW / barCount
                val barW = (step - minGap).coerceAtLeast(1.4f)
                val radiusPx = barW / 2f
                val minBarH = 2.5.dp.toPx()

                for (i in 0 until barCount) {
                    val amp = waveformBars[i].coerceIn(0.08f, 1f)
                    val bx = i * step + (step - barW) * 0.5f
                    val upperH = (amp * maxUpperH).coerceAtLeast(minBarH)
                    val lowerH = (upperH * 0.34f).coerceAtMost(maxLowerH).coerceAtLeast(1.5.dp.toPx())

                    val playedColor = playedBarColors[i]
                    val barEndX = bx + barW

                    if (barEndX <= playheadX) {
                        // Fully played bar
                        drawRoundRect(
                            color = playedColor,
                            topLeft = Offset(bx, axisY - upperH),
                            size = Size(barW, upperH),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                        drawRoundRect(
                            color = playedColor.copy(alpha = 0.28f),
                            topLeft = Offset(bx, axisY + 1.dp.toPx()),
                            size = Size(barW, lowerH),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                    } else if (bx >= playheadX) {
                        // Fully unplayed bar
                        drawRoundRect(
                            color = unplayedColor,
                            topLeft = Offset(bx, axisY - upperH),
                            size = Size(barW, upperH),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                        drawRoundRect(
                            color = unplayedColor.copy(alpha = 0.42f),
                            topLeft = Offset(bx, axisY + 1.dp.toPx()),
                            size = Size(barW, lowerH),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                    } else {
                        // Fractional crossover bar right under playhead: blend color smoothly
                        val fracPlayed = ((playheadX - bx) / barW).coerceIn(0f, 1f)
                        val splitColor = lerp(unplayedColor, playedColor, fracPlayed)
                        drawRoundRect(
                            color = splitColor,
                            topLeft = Offset(bx, axisY - upperH),
                            size = Size(barW, upperH),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                        drawRoundRect(
                            color = splitColor.copy(alpha = 0.32f),
                            topLeft = Offset(bx, axisY + 1.dp.toPx()),
                            size = Size(barW, lowerH),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                    }
                }

                // Glowing hairline playhead cursor
                val cursorStrokePx = if (isDraggingSeekSlider) 2.5.dp.toPx() else 2.dp.toPx()
                val glowR = cursorGlowRadiusDp.toPx()
                drawCircle(
                    color = playedStartColor.copy(alpha = if (isDraggingSeekSlider) 0.34f else 0.20f),
                    radius = glowR,
                    center = Offset(playheadX, axisY)
                )
                drawLine(
                    color = playedStartColor.copy(alpha = 0.55f),
                    start = Offset(playheadX, 1.dp.toPx()),
                    end = Offset(playheadX, drawH - 1.dp.toPx()),
                    strokeWidth = cursorStrokePx * 2.1f
                )
                drawLine(
                    color = cursorColor,
                    start = Offset(playheadX, 1.dp.toPx()),
                    end = Offset(playheadX, drawH - 1.dp.toPx()),
                    strokeWidth = cursorStrokePx
                )
            }
        }

        // Loop A/B interactive pin badges aligned above the frosted waveform bar
        if (loopStartMs != null && safeDuration > 0L) {
            val fractionA = (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
            val offsetA = ((availableWidth - 26.dp) * fractionA).coerceAtLeast(2.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = offsetA, top = 2.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isLoopActive) palette.electricCyan else palette.textSecondary)
                    .border(0.6.dp, scheme.surface.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                    .clickable { onJumpToLoopPoint(loopStartMs) }
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    .testTag("seek_marker_pin_a"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "A",
                    color = palette.accentOnPrimary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        if (loopEndMs != null && safeDuration > 0L) {
            val fractionB = (loopEndMs.toFloat() / safeDuration).coerceIn(0f, 1f)
            val offsetB = ((availableWidth - 26.dp) * fractionB).coerceAtLeast(2.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = offsetB, top = 2.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isLoopActive) palette.electricCyan else palette.textSecondary)
                    .border(0.6.dp, scheme.surface.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                    .clickable {
                        onJumpToLoopPoint(loopStartMs ?: (loopEndMs - 1000L).coerceAtLeast(0L))
                    }
                    .padding(horizontal = 5.dp, vertical = 1.5.dp)
                    .testTag("seek_marker_pin_b"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "B",
                    color = palette.accentOnPrimary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }
    }
}
