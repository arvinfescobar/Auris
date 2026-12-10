package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.audio.engine.SignalPathInfo
import com.example.data.art.AurisArtworkImage
import com.example.data.model.LyricLine
import com.example.data.model.Track
import com.example.ui.theme.AurisColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.AurisMaterialYou
import com.example.ui.theme.materialyou.TypographyRole
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Formats a lyric timestamp in milliseconds to `[m:ss]` for compact synchronized badges.
 */
fun formatLyricTimestampBadge(timeMs: Long): String {
    if (timeMs < 0L) return ""
    val totalSec = (timeMs / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format("%d:%02d", mins, secs)
}

/**
 * Computes kinetic scale and alpha for a lyric line based on distance from the active line.
 */
internal fun computeKineticLineStyle(
    index: Int,
    activeIndex: Int,
    isAutoSynced: Boolean
): Pair<Float, Float> {
    if (!isAutoSynced || activeIndex < 0) return 1.0f to 0.92f
    val distance = abs(index - activeIndex)
    return when {
        distance == 0 -> 1.06f to 1.0f
        distance == 1 -> 0.96f to 0.66f
        distance == 2 -> 0.92f to 0.50f
        index < activeIndex -> 0.89f to 0.42f
        else -> 0.89f to 0.38f
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SyncedLyricsOverlay(
    visible: Boolean,
    currentTrack: Track?,
    lyricsList: List<LyricLine>,
    activeLyricIndex: Int,
    lyricsListState: LazyListState,
    signalPath: SignalPathInfo,
    autoMmapLatencyCompMs: Long,
    lyricsAutoMmapSyncEnabled: Boolean,
    lyricsManualOffsetMs: Long,
    lyricsFontSizeSp: Float,
    onToggleLyricsAutoMmapSync: (Boolean) -> Unit,
    onAdjustLyricsOffsetMs: (Long) -> Unit,
    onResetLyricsOffset: () -> Unit,
    onAdjustLyricsFontSizeSp: (Float) -> Unit,
    onResetLyricsFontSize: () -> Unit,
    onSeek: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = AurisColors
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    val coroutineScope = rememberCoroutineScope()

    val isAutoSynced = remember(lyricsList) { lyricsList.any { it.timeMs >= 0L } }
    var isUserScrollPaused by remember(currentTrack?.id, visible) { mutableStateOf(false) }

    val scrollDetector = remember(isAutoSynced) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (isAutoSynced && source == NestedScrollSource.UserInput && abs(available.y) > 1.5f) {
                    isUserScrollPaused = true
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
        }
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(animationSpec = tween(260)),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(animationSpec = tween(220))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(if (my.isActive) scheme.background else palette.pitchBlack)
                .testTag("dedicated_fullscreen_lyrics_screen")
        ) {
            // Layer 1: Ambient theme backdrop
            AurisAmbientBlurBackdrop(
                track = currentTrack,
                isLibraryLayer = false,
                modifier = Modifier.fillMaxSize()
            )

            // Layer 2: Dedicated blurred cover aura for lyric immersion (with graceful < API 31 scrim fallback)
            if (currentTrack != null) {
                AurisArtworkImage(
                    artworkUri = currentTrack.artworkUri,
                    artworkDrawable = currentTrack.artworkDrawable,
                    track = currentTrack,
                    targetSizePx = 192,
                    rawArtworkEnabled = false,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .aurisBackdropBlur(46.dp)
                        .alpha(if (palette.isDark || my.isDark) 0.24f else 0.16f),
                    placeholder = {}
                )
            }

            // Readability atmospheric vignette scrim
            val baseBg = if (my.isActive) scheme.background else palette.pitchBlack
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colorStops = arrayOf(
                                0.0f to baseBg.copy(alpha = 0.84f),
                                0.28f to baseBg.copy(alpha = 0.62f),
                                0.68f to baseBg.copy(alpha = 0.72f),
                                1.0f to baseBg.copy(alpha = 0.92f)
                            )
                        )
                    )
            )

            // Modal input barrier: absorbs taps/gestures outside controls
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            while (true) {
                                val event = awaitPointerEvent()
                                event.changes.forEach { it.consume() }
                                if (event.changes.none { it.pressed }) break
                            }
                        }
                    }
            )

            var showLyricsSyncControls by remember(currentTrack?.id) { mutableStateOf(false) }

            val accentColor = if (my.isActive) scheme.primary else palette.electricCyan
            val primaryTextColor = if (my.isActive) scheme.onSurface else palette.textPrimary
            val secondaryTextColor = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary
            val subtleBorder = if (my.isActive) scheme.outlineVariant.copy(alpha = 0.45f) else palette.glassBorder
            val lyricsFontFamily = if (my.isActive) my.fontFamilyFor(TypographyRole.TRACK_TITLES) else PlusJakartaSans

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        AurisMarqueeText(
                            text = currentTrack?.title ?: "Lyrics",
                            color = primaryTextColor,
                            fontSize = 16.5.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lyrics_header_title")
                        )
                        AurisMarqueeText(
                            text = currentTrack?.artist ?: "",
                            color = accentColor,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("lyrics_header_artist")
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { showLyricsSyncControls = !showLyricsSyncControls }
                                .padding(horizontal = 4.dp, vertical = 2.dp)
                                .testTag("lyrics_sync_toggle_button")
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.ic_lyrics_sync_chevron),
                                contentDescription = if (showLyricsSyncControls) "Hide Sync Controls" else "Show Sync Controls",
                                tint = secondaryTextColor,
                                modifier = Modifier
                                    .size(14.dp)
                                    .rotate(if (showLyricsSyncControls) 180f else 0f)
                            )
                            Text(
                                text = "Sync",
                                color = secondaryTextColor,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = lyricsFontFamily
                            )
                        }
                    }

                    // Font Size Controls + Close button
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 34.dp, minHeight = 36.dp)
                                .aurisGlassPanel(shape = RoundedCornerShape(10.dp))
                                .clickable { onAdjustLyricsFontSizeSp(-1f) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("lyrics_font_minus_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "A-",
                                color = primaryTextColor,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = lyricsFontFamily
                            )
                        }

                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 36.dp)
                                .aurisGlassPanel(
                                    shape = RoundedCornerShape(10.dp),
                                    tintColor = palette.secondarySurface,
                                    tintAlpha = if (palette.isDark) 0.62f else 0.72f,
                                    borderWidth = 0.75.dp
                                )
                                .clickable { onResetLyricsFontSize() }
                                .padding(horizontal = 7.dp, vertical = 4.dp)
                                .testTag("lyrics_font_size_label"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${lyricsFontSizeSp.roundToInt()}sp",
                                color = accentColor,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = lyricsFontFamily
                            )
                        }

                        Box(
                            modifier = Modifier
                                .defaultMinSize(minWidth = 34.dp, minHeight = 36.dp)
                                .aurisGlassPanel(shape = RoundedCornerShape(10.dp))
                                .clickable { onAdjustLyricsFontSizeSp(1f) }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                .testTag("lyrics_font_plus_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "A+",
                                color = primaryTextColor,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = lyricsFontFamily
                            )
                        }

                        IconButton(
                            onClick = onDismiss,
                            modifier = Modifier
                                .size(44.dp)
                                .aurisGlassPanel(shape = CircleShape)
                                .testTag("close_lyrics_screen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close Lyrics",
                                tint = primaryTextColor,
                                modifier = Modifier.size(19.dp)
                            )
                        }
                    }
                }

                // Collapsible Sync & Latency Offset Bar
                AnimatedVisibility(visible = showLyricsSyncControls) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .aurisGlassPanel(shape = RoundedCornerShape(14.dp), borderWidth = 0.75.dp)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("lyrics_sync_controls_panel"),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .aurisGlassPanel(
                                        shape = RoundedCornerShape(100.dp),
                                        tintColor = if (isAutoSynced) palette.bitPerfectEmerald else palette.secondarySurface,
                                        tintAlpha = if (isAutoSynced) 0.14f else (if (palette.isDark) 0.62f else 0.72f),
                                        accentColor = if (isAutoSynced) palette.bitPerfectEmerald else accentColor,
                                        borderColor = if (isAutoSynced) palette.bitPerfectEmerald.copy(alpha = 0.45f) else subtleBorder,
                                        borderWidth = 0.75.dp
                                    )
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(5.dp)
                                            .clip(CircleShape)
                                            .background(if (isAutoSynced) palette.bitPerfectEmerald else accentColor)
                                    )
                                    Text(
                                        text = if (isAutoSynced) "LRC Synced" else "Plain Text",
                                        color = if (isAutoSynced) palette.bitPerfectEmerald else secondaryTextColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = lyricsFontFamily
                                    )
                                }
                            }

                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 32.dp)
                                        .aurisGlassPanel(
                                            shape = RoundedCornerShape(100.dp),
                                            tintColor = if (lyricsAutoMmapSyncEnabled) accentColor else palette.secondarySurface,
                                            tintAlpha = if (lyricsAutoMmapSyncEnabled) 0.16f else (if (palette.isDark) 0.62f else 0.72f),
                                            borderColor = if (lyricsAutoMmapSyncEnabled) accentColor else subtleBorder,
                                            borderWidth = 0.75.dp
                                        )
                                        .clickable { onToggleLyricsAutoMmapSync(!lyricsAutoMmapSyncEnabled) }
                                        .padding(horizontal = 9.dp, vertical = 4.dp)
                                        .testTag("lyrics_auto_mmap_sync_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val mmapLabel = if (lyricsAutoMmapSyncEnabled) {
                                        if (signalPath.isMmapExclusiveVerified) "Auto MMAP (-${autoMmapLatencyCompMs}ms)"
                                        else "Auto MMAP On"
                                    } else {
                                        "Manual Sync"
                                    }
                                    Text(
                                        text = mmapLabel,
                                        color = if (lyricsAutoMmapSyncEnabled) accentColor else secondaryTextColor,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = lyricsFontFamily
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 32.dp)
                                        .aurisGlassPanel(
                                            shape = RoundedCornerShape(8.dp),
                                            tintColor = palette.interactiveSurface,
                                            tintAlpha = if (palette.isDark) 0.68f else 0.76f
                                        )
                                        .clickable { onAdjustLyricsOffsetMs(-50L) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("lyrics_delay_minus_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("-50ms", color = primaryTextColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = lyricsFontFamily)
                                }

                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 32.dp)
                                        .aurisGlassPanel(
                                            shape = RoundedCornerShape(8.dp),
                                            tintColor = palette.secondarySurface,
                                            tintAlpha = if (palette.isDark) 0.62f else 0.72f,
                                            borderWidth = 0.75.dp
                                        )
                                        .clickable { onResetLyricsOffset() }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("lyrics_delay_reset_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val sign = if (lyricsManualOffsetMs >= 0L) "+" else ""
                                    Text(
                                        text = "${sign}${lyricsManualOffsetMs}ms",
                                        color = if (lyricsManualOffsetMs == 0L) secondaryTextColor else palette.tubeAmber,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = lyricsFontFamily
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 32.dp)
                                        .aurisGlassPanel(
                                            shape = RoundedCornerShape(8.dp),
                                            tintColor = palette.interactiveSurface,
                                            tintAlpha = if (palette.isDark) 0.68f else 0.76f
                                        )
                                        .clickable { onAdjustLyricsOffsetMs(50L) }
                                        .padding(horizontal = 8.dp, vertical = 4.dp)
                                        .testTag("lyrics_delay_plus_button"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text("+50ms", color = primaryTextColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = lyricsFontFamily)
                                }
                            }
                        }

                        Text(
                            text = "Use Auto MMAP Sync or manual delay (-/+ ms, tap offset to reset) whenever lyrics fall ahead of or behind audio playback due to output latency or buffer size changes.",
                            color = palette.textTertiary,
                            fontSize = 10.sp,
                            lineHeight = 13.5.sp,
                            fontFamily = lyricsFontFamily
                        )
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                HorizontalDivider(color = subtleBorder)
                Spacer(modifier = Modifier.height(6.dp))

                if (lyricsList.isEmpty()) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FormatQuote,
                                contentDescription = null,
                                tint = palette.textTertiary,
                                modifier = Modifier.size(48.dp)
                            )
                            Text(
                                text = "No lyrics metadata found for this track",
                                color = secondaryTextColor,
                                fontSize = 14.sp,
                                fontFamily = lyricsFontFamily
                            )
                        }
                    }
                } else {
                    val baseLyricsSp = lyricsFontSizeSp.coerceIn(12f, 28f)
                    val density = LocalDensity.current

                    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                        val centerScrollOffsetPx = with(density) {
                            (-(maxHeight * 0.28f).toPx()).roundToInt()
                        }
                        val edgeVerticalPad = (maxHeight * 0.18f).coerceIn(28.dp, 96.dp)

                        // Centered kinetic auto-scroll whenever active line advances and user isn't manually browsing
                        LaunchedEffect(activeLyricIndex, isUserScrollPaused, visible, centerScrollOffsetPx) {
                            if (visible && !isUserScrollPaused && isAutoSynced &&
                                activeLyricIndex in lyricsList.indices
                            ) {
                                try {
                                    lyricsListState.animateScrollToItem(
                                        index = activeLyricIndex,
                                        scrollOffset = centerScrollOffsetPx
                                    )
                                } catch (_: Throwable) {
                                }
                            }
                        }

                        LazyColumn(
                            state = lyricsListState,
                            modifier = Modifier
                                .fillMaxSize()
                                .nestedScroll(scrollDetector)
                                .testTag("synced_lyrics_lazy_column"),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            contentPadding = PaddingValues(top = 12.dp, bottom = edgeVerticalPad)
                        ) {
                            itemsIndexed(lyricsList) { index, lyric ->
                                val isCurrent = isAutoSynced && index == activeLyricIndex
                                val (targetScale, targetAlpha) = computeKineticLineStyle(
                                    index = index,
                                    activeIndex = activeLyricIndex,
                                    isAutoSynced = isAutoSynced
                                )

                                val animScale by animateFloatAsState(
                                    targetValue = targetScale,
                                    animationSpec = spring(
                                        dampingRatio = Spring.DampingRatioNoBouncy,
                                        stiffness = Spring.StiffnessMediumLow
                                    ),
                                    label = "lyricScale_$index"
                                )
                                val animAlpha by animateFloatAsState(
                                    targetValue = if (isUserScrollPaused && isAutoSynced && !isCurrent) {
                                        maxOf(targetAlpha, 0.72f)
                                    } else {
                                        targetAlpha
                                    },
                                    animationSpec = tween(durationMillis = 240),
                                    label = "lyricAlpha_$index"
                                )
                                val targetColor = when {
                                    !isAutoSynced -> primaryTextColor
                                    isCurrent -> primaryTextColor
                                    isUserScrollPaused -> primaryTextColor.copy(alpha = 0.86f)
                                    index < activeLyricIndex -> secondaryTextColor
                                    else -> secondaryTextColor
                                }
                                val animColor by animateColorAsState(
                                    targetValue = targetColor,
                                    animationSpec = tween(durationMillis = 220),
                                    label = "lyricColor_$index"
                                )

                                val hasTimestamp = lyric.timeMs >= 0L
                                val computedSp = if (isCurrent) baseLyricsSp + 3f else baseLyricsSp
                                val highlightBg = if (isCurrent) {
                                    accentColor.copy(alpha = if (palette.isDark || my.isDark) 0.14f else 0.10f)
                                } else {
                                    Color.Transparent
                                }

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .minimumInteractiveComponentSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(highlightBg)
                                        .then(
                                            if (hasTimestamp) {
                                                Modifier.clickable(role = Role.Button) {
                                                    isUserScrollPaused = false
                                                    onSeek(lyric.timeMs)
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                        .graphicsLayer {
                                            scaleX = animScale
                                            scaleY = animScale
                                            alpha = animAlpha
                                        }
                                        .testTag("lyrics_line_$index"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (hasTimestamp) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(
                                                    if (isCurrent) accentColor.copy(alpha = 0.22f)
                                                    else primaryTextColor.copy(alpha = 0.08f)
                                                )
                                                .border(
                                                    width = 0.6.dp,
                                                    color = if (isCurrent) accentColor.copy(alpha = 0.55f) else subtleBorder,
                                                    shape = RoundedCornerShape(8.dp)
                                                )
                                                .padding(horizontal = 7.dp, vertical = 3.dp)
                                                .testTag("lyrics_timestamp_$index")
                                        ) {
                                            Text(
                                                text = formatLyricTimestampBadge(lyric.timeMs),
                                                color = if (isCurrent) accentColor else secondaryTextColor,
                                                fontSize = 10.5.sp,
                                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                fontFamily = lyricsFontFamily
                                            )
                                        }
                                    }

                                    Text(
                                        text = lyric.text,
                                        color = animColor,
                                        fontSize = computedSp.sp,
                                        fontWeight = when {
                                            isCurrent -> FontWeight.Bold
                                            !isAutoSynced -> FontWeight.Medium
                                            else -> FontWeight.Normal
                                        },
                                        fontFamily = lyricsFontFamily,
                                        textAlign = if (hasTimestamp) TextAlign.Start else TextAlign.Center,
                                        lineHeight = (computedSp * 1.46f).sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }

                        // Floating Resync Pill when user manually scrolled through synced lyrics
                        androidx.compose.animation.AnimatedVisibility(
                            visible = isAutoSynced && isUserScrollPaused && activeLyricIndex in lyricsList.indices,
                            enter = fadeIn() + slideInVertically { it / 2 },
                            exit = fadeOut() + slideOutVertically { it / 2 },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(accentColor)
                                    .clickable(role = Role.Button) {
                                        isUserScrollPaused = false
                                        coroutineScope.launch {
                                            if (activeLyricIndex in lyricsList.indices) {
                                                lyricsListState.animateScrollToItem(
                                                    index = activeLyricIndex,
                                                    scrollOffset = centerScrollOffsetPx
                                                )
                                            }
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                                    .testTag("lyrics_resync_pill"),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MyLocation,
                                    contentDescription = "Resync lyrics to active playback position",
                                    tint = if (my.isActive) scheme.onPrimary else Color(0xFF0A0E14),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Sync Lyrics",
                                    color = if (my.isActive) scheme.onPrimary else Color(0xFF0A0E14),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = lyricsFontFamily
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
