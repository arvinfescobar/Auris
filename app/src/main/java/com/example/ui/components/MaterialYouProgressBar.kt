package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Track
import com.example.data.model.TrackBookmark
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.MaterialYouProgressBarConfig
import com.example.ui.theme.materialyou.ProgressBarStyle
import com.example.ui.theme.materialyou.ProgressColorSource
import com.example.ui.theme.materialyou.ProgressThumbShape
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.rememberAlbumArtDerivedColor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun MaterialYouPlaybackSeekBar(
    config: MaterialYouProgressBarConfig,
    currentTrack: Track?,
    isPlaying: Boolean,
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
    waveformBars: FloatArray? = null,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    val density = LocalDensity.current
    val haptic = LocalHapticFeedback.current
    val palette = CinencciColors

    val albumAccent = if (config.colorSource == ProgressColorSource.ALBUM_ART_DERIVED) {
        rememberAlbumArtDerivedColor(
            track = currentTrack,
            fallback = scheme.primary,
            isDarkSurface = my.isDark
        )
    } else {
        scheme.primary
    }

    val activeColor = when (config.colorSource) {
        ProgressColorSource.THEME_PRIMARY -> scheme.primary
        ProgressColorSource.ALBUM_ART_DERIVED -> albumAccent
        ProgressColorSource.CUSTOM -> Color(config.customActiveArgb)
    }
    val inactiveColor = when (config.colorSource) {
        ProgressColorSource.CUSTOM -> Color(config.customInactiveArgb)
        else -> scheme.surfaceContainerHighest.copy(alpha = 0.85f)
    }

    val baseThickness = when (config.style) {
        ProgressBarStyle.THIN_LINEAR -> config.trackThicknessDp.coerceIn(2f, 5f)
        ProgressBarStyle.THICK_LINEAR -> config.trackThicknessDp.coerceIn(7f, 14f)
        ProgressBarStyle.ROUNDED_BAR -> config.trackThicknessDp.coerceIn(4f, 12f)
        ProgressBarStyle.M3_SLIDER -> config.trackThicknessDp.coerceIn(4f, 8f)
        ProgressBarStyle.EXPRESSIVE_SLIDER -> config.trackThicknessDp.coerceIn(5f, 10f)
        ProgressBarStyle.SEGMENTED_INDICATOR -> config.trackThicknessDp.coerceIn(5f, 11f)
        ProgressBarStyle.WAVEFORM_INSPIRED -> config.trackThicknessDp.coerceIn(6f, 14f)
    }

    val trackHeightDp by animateDpAsState(
        targetValue = (if (isDraggingSeekSlider) baseThickness + 2.5f else baseThickness).dp,
        animationSpec = spring(stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
        label = "my_seek_track_h"
    )

    val phaseTransition = rememberInfiniteTransition(label = "expressive_wave_phase")
    val wavePhase by phaseTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "wave_phase"
    )

    val thumbBase = config.thumbSizeDp.coerceIn(8f, 28f)
    val thumbSizeDp by animateDpAsState(
        targetValue = (if (isDraggingSeekSlider) thumbBase + 4f else thumbBase).dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = androidx.compose.animation.core.Spring.StiffnessMedium),
        label = "my_thumb_size"
    )

    val loopAFrac = if (isLoopActive && loopStartMs != null && safeDuration > 0) {
        (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    } else null
    val loopBFrac = if (isLoopActive && loopEndMs != null && safeDuration > 0) {
        (loopEndMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    } else null

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = if (isCompact) 42.dp else 48.dp)
    ) {
        val availableWidth = maxWidth
        val widthPx = with(density) { availableWidth.toPx().coerceAtLeast(1f) }
        val fineBand1Px = with(density) { 48.dp.toPx() }
        val fineBand2Px = with(density) { 96.dp.toPx() }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (isCompact) 42.dp else 48.dp)
                .align(Alignment.Center)
                .semantics {
                    progressBarRangeInfo = ProgressBarRangeInfo(animatedProgress, 0f..1f)
                    setProgress { target ->
                        val clamped = target.coerceIn(0f, 1f)
                        val newPos = (clamped * safeDuration).toLong().coerceIn(0L, safeDuration)
                        onTapSeek(newPos)
                        true
                    }
                }
                .pointerInput(safeDuration, widthPx) {
                    val touchSlop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val downPos = down.position
                        val downProgress = (downPos.x / widthPx).coerceIn(0f, 1f)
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
                                    latestProgress = (downProgress + (accumDx / widthPx)).coerceIn(0f, 1f)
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
                                latestProgress = (latestProgress + (delta.x / widthPx) * sensitivity).coerceIn(0f, 1f)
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
            contentAlignment = Alignment.CenterStart
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(34.dp)
            ) {
                val trackH = trackHeightDp.toPx()
                val centerY = size.height / 2f
                val topY = centerY - trackH / 2f
                val cornerPx = config.cornerRadiusDp.dp.toPx().coerceAtMost(trackH / 2f)
                val activeW = (animatedProgress * size.width).coerceIn(0f, size.width)

                when (config.style) {
                    ProgressBarStyle.SEGMENTED_INDICATOR -> {
                        val segments = 28
                        val gap = 3.dp.toPx()
                        val segW = ((size.width - gap * (segments - 1)) / segments).coerceAtLeast(2f)
                        for (i in 0 until segments) {
                            val sx = i * (segW + gap)
                            val frac = (sx + segW * 0.5f) / size.width
                            val filled = frac <= animatedProgress
                            drawRoundRect(
                                color = if (filled) activeColor else inactiveColor,
                                topLeft = Offset(sx, topY),
                                size = Size(segW, trackH),
                                cornerRadius = CornerRadius(cornerPx, cornerPx)
                            )
                        }
                    }

                    ProgressBarStyle.WAVEFORM_INSPIRED -> {
                        val bars = 46
                        val gap = 2.dp.toPx()
                        val barW = ((size.width - gap * (bars - 1)) / bars).coerceAtLeast(2f)
                        val seed = ((currentTrack?.id ?: 7L) * 31L).toInt()
                        val maxHalfH = (trackH * 1.45f).coerceIn(6.dp.toPx(), size.height * 0.44f)
                        val hasRealBars = waveformBars != null && waveformBars.isNotEmpty()
                        for (i in 0 until bars) {
                            val bx = i * (barW + gap)
                            val waveEnv = if (hasRealBars) {
                                val srcIdx = ((i * waveformBars!!.size) / bars).coerceIn(0, waveformBars.lastIndex)
                                waveformBars[srcIdx].coerceIn(0.10f, 1.0f)
                            } else {
                                0.35f + 0.65f * abs(sin((i * 0.68f + (seed % 17)) + if (isPlaying) wavePhase * 0.3f else 0f))
                            }
                            val halfH = (maxHalfH * waveEnv).coerceAtLeast(2.dp.toPx())
                            val frac = (bx + barW * 0.5f) / size.width
                            val barColor = if (frac <= animatedProgress) activeColor else inactiveColor
                            drawRoundRect(
                                color = barColor,
                                topLeft = Offset(bx, centerY - halfH),
                                size = Size(barW, halfH * 2f),
                                cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                            )
                        }
                    }

                    ProgressBarStyle.EXPRESSIVE_SLIDER -> {
                        // Track inactive segment
                        val inactiveStart = (activeW + 6.dp.toPx()).coerceAtMost(size.width)
                        if (size.width - inactiveStart > 2f) {
                            drawRoundRect(
                                color = inactiveColor,
                                topLeft = Offset(inactiveStart, topY),
                                size = Size(size.width - inactiveStart, trackH),
                                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                            )
                        }
                        // Expressive wavy active stroke
                        if (activeW > 3f) {
                            val amp = if (isPlaying) 3.2.dp.toPx() else 1.5.dp.toPx()
                            val freq = 0.14f
                            val path = Path().apply {
                                moveTo(0f, centerY)
                                val steps = (activeW / 3f).toInt().coerceAtLeast(4)
                                for (s in 1..steps) {
                                    val x = (s / steps.toFloat()) * activeW
                                    val y = centerY + sin(x * freq - if (isPlaying) wavePhase else 0f) * amp
                                    lineTo(x, y)
                                }
                            }
                            drawPath(
                                path = path,
                                color = activeColor,
                                style = Stroke(width = (trackH * 0.72f).coerceAtLeast(3.dp.toPx()), cap = StrokeCap.Round)
                            )
                        }
                    }

                    else -> {
                        // THIN_LINEAR, THICK_LINEAR, ROUNDED_BAR, M3_SLIDER
                        drawRoundRect(
                            color = inactiveColor,
                            topLeft = Offset(0f, topY),
                            size = Size(size.width, trackH),
                            cornerRadius = CornerRadius(cornerPx, cornerPx)
                        )
                        if (config.showWaveformTicks) {
                            val tickCount = 24
                            for (i in 1 until tickCount) {
                                val tx = (i / tickCount.toFloat()) * size.width
                                val major = i % 6 == 0
                                val h = if (major) 4.5.dp.toPx() else 2.2.dp.toPx()
                                drawLine(
                                    color = scheme.onSurface.copy(alpha = if (major) 0.24f else 0.12f),
                                    start = Offset(tx, centerY - h),
                                    end = Offset(tx, centerY + h),
                                    strokeWidth = 1.dp.toPx()
                                )
                            }
                        }
                        if (loopAFrac != null && loopBFrac != null && loopBFrac > loopAFrac) {
                            val startX = loopAFrac * size.width
                            val endX = loopBFrac * size.width
                            drawRoundRect(
                                color = activeColor.copy(alpha = 0.28f),
                                topLeft = Offset(startX, topY - 1.5.dp.toPx()),
                                size = Size((endX - startX).coerceAtLeast(2f), trackH + 3.dp.toPx()),
                                cornerRadius = CornerRadius(cornerPx, cornerPx)
                            )
                        }
                        if (activeW > 0f) {
                            drawRoundRect(
                                color = activeColor,
                                topLeft = Offset(0f, topY),
                                size = Size(activeW, trackH),
                                cornerRadius = CornerRadius(cornerPx, cornerPx)
                            )
                        }
                    }
                }
            }

            // Customizable Thumb
            if (config.thumbShape != ProgressThumbShape.NONE) {
                val thumbW = when (config.thumbShape) {
                    ProgressThumbShape.PILL -> 6.dp
                    ProgressThumbShape.VERTICAL_BAR -> 4.dp
                    ProgressThumbShape.CIRCLE -> thumbSizeDp
                    ProgressThumbShape.DIAMOND -> (thumbSizeDp * 0.78f)
                    ProgressThumbShape.NONE -> 0.dp
                }
                val thumbH = when (config.thumbShape) {
                    ProgressThumbShape.PILL, ProgressThumbShape.VERTICAL_BAR -> thumbSizeDp
                    ProgressThumbShape.CIRCLE -> thumbSizeDp
                    ProgressThumbShape.DIAMOND -> (thumbSizeDp * 0.78f)
                    ProgressThumbShape.NONE -> 0.dp
                }
                val thumbWPx = with(density) { thumbW.toPx() }
                val thumbX = ((animatedProgress * widthPx) - thumbWPx / 2f)
                    .coerceIn(0f, (widthPx - thumbWPx).coerceAtLeast(0f))
                val thumbShapeModifier = when (config.thumbShape) {
                    ProgressThumbShape.CIRCLE -> CircleShape
                    ProgressThumbShape.PILL -> RoundedCornerShape(999.dp)
                    ProgressThumbShape.VERTICAL_BAR -> RoundedCornerShape(2.dp)
                    ProgressThumbShape.DIAMOND -> RoundedCornerShape(3.dp)
                    ProgressThumbShape.NONE -> CircleShape
                }
                Box(
                    modifier = Modifier
                        .offset { IntOffset(thumbX.roundToInt(), 0) }
                        .width(thumbW)
                        .height(thumbH)
                        .let { m -> if (config.thumbShape == ProgressThumbShape.DIAMOND) m.rotate(45f) else m }
                        .shadow(if (isDraggingSeekSlider) 8.dp else 4.dp, thumbShapeModifier)
                        .clip(thumbShapeModifier)
                        .background(activeColor)
                        .border(1.5.dp, scheme.surface, thumbShapeModifier)
                )
            }
        }

        // Loop A/B markers
        if (loopStartMs != null && safeDuration > 0) {
            val fractionA = (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
            val offsetA = ((availableWidth - 24.dp) * fractionA).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = offsetA)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isLoopActive) activeColor else palette.textSecondary)
                    .clickable { onJumpToLoopPoint(loopStartMs) }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .testTag("seek_marker_pin_a"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "A",
                    color = scheme.onPrimary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                )
            }
        }

        if (loopEndMs != null && safeDuration > 0) {
            val fractionB = (loopEndMs.toFloat() / safeDuration).coerceIn(0f, 1f)
            val offsetB = ((availableWidth - 24.dp) * fractionB).coerceAtLeast(0.dp)
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(start = offsetB)
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (isLoopActive) activeColor else palette.textSecondary)
                    .clickable {
                        onJumpToLoopPoint(loopStartMs ?: (loopEndMs - 1000L).coerceAtLeast(0L))
                    }
                    .padding(horizontal = 4.dp, vertical = 1.dp)
                    .testTag("seek_marker_pin_b"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "B",
                    color = scheme.onPrimary,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                )
            }
        }
    }
}
