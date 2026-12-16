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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import com.example.ui.theme.AuroraColors
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.MistySlateColors
import com.example.ui.theme.PlusJakartaSans
import kotlin.math.abs

/**
 * Clean, high-precision capsule sleek seekbar for Cinencci playback scrubbing.
 *
 * Supports tap-to-seek, 1:1 horizontal drag, vertical fine-scrubbing
 * (`1:1 SCRUB`, `HALF 0.5×`, `FINE 0.25×`), and A/B loop markers
 * (`seek_marker_pin_a` / `seek_marker_pin_b`).
 */
@Composable
fun CinencciSleekSeekBar(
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

    val touchContainerHeight = if (isCompact) 36.dp else 42.dp
    val trackHeightDp by animateDpAsState(
        targetValue = when {
            isDraggingSeekSlider -> if (isCompact) 8.dp else 9.dp
            isCompact -> 5.dp
            else -> 6.dp
        },
        animationSpec = spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMedium),
        label = "sleek_track_height"
    )
    val thumbRadiusDp by animateDpAsState(
        targetValue = when {
            isDraggingSeekSlider -> if (isCompact) 8.5.dp else 9.5.dp
            isCompact -> 6.5.dp
            else -> 7.5.dp
        },
        animationSpec = spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMedium),
        label = "sleek_thumb_radius"
    )

    val activeColors = if (palette.isDark) AuroraColors else MistySlateColors
    val unplayedTrackColor = if (palette.isDark) {
        Color.White.copy(alpha = 0.16f)
    } else {
        Color(0xFF0F172A).copy(alpha = 0.14f)
    }
    val loopBandColor = palette.electricCyan.copy(alpha = 0.26f)
    val thumbCoreColor = if (palette.isDark) Color.White else palette.textPrimary

    val loopAFrac = if (isLoopActive && loopStartMs != null && safeDuration > 0L) {
        (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    } else null
    val loopBFrac = if (isLoopActive && loopEndMs != null && safeDuration > 0L) {
        (loopEndMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    } else null

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = touchContainerHeight)
    ) {
        val availableWidth = maxWidth
        val horizontalInsetDp = 8.dp
        val innerWidthPx = with(density) { (availableWidth - horizontalInsetDp * 2).toPx().coerceAtLeast(1f) }
        val insetPx = with(density) { horizontalInsetDp.toPx() }
        val fineBand1Px = with(density) { 48.dp.toPx() }
        val fineBand2Px = with(density) { 96.dp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(touchContainerHeight)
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
                .testTag("playback_scrubber"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(touchContainerHeight)
                    .padding(horizontal = horizontalInsetDp)
            ) {
                val drawW = size.width
                val centerY = size.height * 0.54f
                val trackH = trackHeightDp.toPx()
                val trackTop = centerY - trackH * 0.5f
                val trackRadius = trackH * 0.5f
                val clampedProgress = animatedProgress.coerceIn(0f, 1f)
                val fillW = (clampedProgress * drawW).coerceIn(0f, drawW)

                // Capsule background track
                drawRoundRect(
                    color = unplayedTrackColor,
                    topLeft = Offset(0f, trackTop),
                    size = Size(drawW, trackH),
                    cornerRadius = CornerRadius(trackRadius, trackRadius)
                )

                // Translucent A/B loop highlight band along track
                if (loopAFrac != null && loopBFrac != null && loopBFrac > loopAFrac) {
                    val startX = loopAFrac * drawW
                    val endX = loopBFrac * drawW
                    drawRoundRect(
                        color = loopBandColor,
                        topLeft = Offset(startX, trackTop - 2.dp.toPx()),
                        size = Size((endX - startX).coerceAtLeast(3f), trackH + 4.dp.toPx()),
                        cornerRadius = CornerRadius(trackRadius, trackRadius)
                    )
                }

                // Active progress fill
                if (fillW > 0.5f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(activeColors),
                        topLeft = Offset(0f, trackTop),
                        size = Size(fillW, trackH),
                        cornerRadius = CornerRadius(trackRadius, trackRadius)
                    )
                }

                // Ambient glow + crisp thumb pill
                val thumbR = thumbRadiusDp.toPx()
                drawCircle(
                    color = palette.electricCyan.copy(alpha = if (isDraggingSeekSlider) 0.34f else 0.18f),
                    radius = thumbR * 1.55f,
                    center = Offset(fillW, centerY)
                )
                drawCircle(
                    color = thumbCoreColor,
                    radius = thumbR,
                    center = Offset(fillW, centerY)
                )
                drawCircle(
                    color = palette.electricCyan,
                    radius = thumbR * 0.46f,
                    center = Offset(fillW, centerY)
                )
            }
        }

        if (loopStartMs != null && safeDuration > 0L) {
            val fractionA = (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
            val offsetA = ((availableWidth - 24.dp) * fractionA).coerceAtLeast(2.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = offsetA)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isLoopActive) palette.electricCyan else palette.textSecondary)
                    .border(0.6.dp, scheme.surface.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                    .clickable { onJumpToLoopPoint(loopStartMs) }
                    .padding(horizontal = 5.dp, vertical = 1.dp)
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
            val offsetB = ((availableWidth - 24.dp) * fractionB).coerceAtLeast(2.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = offsetB)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (isLoopActive) palette.electricCyan else palette.textSecondary)
                    .border(0.6.dp, scheme.surface.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                    .clickable {
                        onJumpToLoopPoint(loopStartMs ?: (loopEndMs - 1000L).coerceAtLeast(0L))
                    }
                    .padding(horizontal = 5.dp, vertical = 1.dp)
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
