package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeMute
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BlurLinear
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import android.graphics.BitmapFactory
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.SignalPathInfo
import com.example.data.art.AurisArtworkImage
import com.example.data.model.Track
import com.example.ui.components.AbLoopDialog
import com.example.ui.components.PlaybackSpeedDialog
import com.example.ui.components.SignalPathSheet
import com.example.ui.components.TrackBookmarksSheet
import com.example.ui.theme.AuroraHorizontalBrush
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.GlassBorderSubtle
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextDisabled
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.TubeAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingScreen(
    currentTrack: Track?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    signalPath: SignalPathInfo,
    streamDiagnostics: com.example.audio.engine.AudioEngineDiagnostics = com.example.audio.engine.AudioEngineDiagnostics(),
    repeatMode: PlaybackRepeatMode,
    isShuffle: Boolean,
    sleepTimerRemainingSec: Int?,
    analogVolumeFraction: Float,
    analogVolumeDb: Float,
    volumeLabel: String = "Device Volume",
    // Audiophile Playback Features: A/B Loop, Speed with Pitch Lock, Bookmarks
    isLoopActive: Boolean = false,
    loopStartMs: Long? = null,
    loopEndMs: Long? = null,
    onSetLoopA: (Long) -> Unit = {},
    onSetLoopB: (Long) -> Unit = {},
    onToggleLoopActive: (Boolean) -> Unit = {},
    onClearLoop: () -> Unit = {},
    onNudgeLoopA: (Long) -> Unit = {},
    onNudgeLoopB: (Long) -> Unit = {},
    playbackSpeed: Float = 1.0f,
    isPitchLock: Boolean = true,
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onTogglePitchLock: (Boolean) -> Unit = {},
    onResetPlaybackSpeed: () -> Unit = {},
    bookmarks: List<com.example.data.model.TrackBookmark> = emptyList(),
    onSaveBookmark: (trackId: Long, signatureHash: String, name: String, timestampMs: Long) -> Unit = { _, _, _, _ -> },
    onUpdateBookmark: (com.example.data.model.TrackBookmark) -> Unit = {},
    onDeleteBookmark: (Long) -> Unit = {},
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onSetSleepTimer: (Int?) -> Unit,
    onSetSleepTimerEndOfTrack: () -> Unit,
    onSetAnalogVolume: (Float) -> Unit,
    onOpenQueue: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showSignalPathSheet by remember { mutableStateOf(false) }
    var showTrackInfoSheet by remember { mutableStateOf(false) }
    var showSleepTimerDialog by remember { mutableStateOf(false) }
    var showDedicatedLyricsScreen by remember { mutableStateOf(false) }
    var showAbLoopDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }

    var isDraggingSeekSlider by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    val lyricsList = remember(currentTrack) {
        currentTrack?.parseLyrics() ?: emptyList()
    }
    val lyricsListState = rememberLazyListState()

    val activeLyricIndex = remember(positionMs, lyricsList) {
        val synced = lyricsList.filter { it.timeMs >= 0L }
        if (synced.isEmpty()) -1
        else {
            val idx = synced.indexOfLast { it.timeMs <= positionMs }
            if (idx >= 0) idx else 0
        }
    }

    LaunchedEffect(activeLyricIndex, showDedicatedLyricsScreen) {
        if (showDedicatedLyricsScreen && activeLyricIndex >= 0 && activeLyricIndex < lyricsList.size) {
            lyricsListState.animateScrollToItem((activeLyricIndex - 2).coerceAtLeast(0))
        }
    }

    if (showSignalPathSheet) {
        SignalPathSheet(
            signalPath = signalPath,
            diagnostics = streamDiagnostics,
            onDismiss = { showSignalPathSheet = false }
        )
    }

    if (showTrackInfoSheet && currentTrack != null) {
        TrackInfoSheet(
            track = currentTrack,
            signalPath = signalPath,
            onDismiss = { showTrackInfoSheet = false }
        )
    }

    if (showSleepTimerDialog) {
        SleepTimerDialog(
            currentRemainingSec = sleepTimerRemainingSec,
            onSelectMinutes = { mins ->
                onSetSleepTimer(mins)
                showSleepTimerDialog = false
            },
            onSelectEndOfTrack = {
                onSetSleepTimerEndOfTrack()
                showSleepTimerDialog = false
            },
            onCancelTimer = {
                onSetSleepTimer(null)
                showSleepTimerDialog = false
            },
            onDismiss = { showSleepTimerDialog = false }
        )
    }

    if (showAbLoopDialog) {
        AbLoopDialog(
            isLoopActive = isLoopActive,
            loopStartMs = loopStartMs,
            loopEndMs = loopEndMs,
            currentPositionMs = positionMs,
            durationMs = durationMs,
            onSetA = onSetLoopA,
            onSetB = onSetLoopB,
            onToggleActive = onToggleLoopActive,
            onClearLoop = onClearLoop,
            onNudgeA = onNudgeLoopA,
            onNudgeB = onNudgeLoopB,
            onDismiss = { showAbLoopDialog = false }
        )
    }

    if (showSpeedDialog) {
        PlaybackSpeedDialog(
            playbackSpeed = playbackSpeed,
            isPitchLock = isPitchLock,
            onSetSpeed = onSetPlaybackSpeed,
            onTogglePitchLock = onTogglePitchLock,
            onResetSpeed = onResetPlaybackSpeed,
            onDismiss = { showSpeedDialog = false }
        )
    }

    if (showBookmarksSheet && currentTrack != null) {
        TrackBookmarksSheet(
            trackId = currentTrack.id,
            signatureHash = currentTrack.signatureHash,
            currentPositionMs = positionMs,
            bookmarks = bookmarks,
            onJumpTo = onSeek,
            onSaveBookmark = onSaveBookmark,
            onUpdateBookmark = onUpdateBookmark,
            onDeleteBookmark = onDeleteBookmark,
            onDismiss = { showBookmarksSheet = false }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NoirPitchBlack)
    ) {
        // Main Now Playing Content
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Dedicated Now Playing Top Bar (Clean, intentional)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Verified Playback Transport Status Pill (DIRECT, DIRECT+DSP, SHARED, STANDARD)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(NoirElevatedSurface)
                        .border(
                            0.5.dp,
                            if (signalPath.isBitPerfect) BitPerfectEmerald.copy(alpha = 0.5f) else GlassBorder,
                            RoundedCornerShape(100.dp)
                        )
                        .clickable { showSignalPathSheet = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("now_playing_signal_pill")
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (signalPath.isBitPerfect) BitPerfectEmerald else ElectricCyan)
                        )
                        Text(
                            text = signalPath.transportBadge,
                            color = if (signalPath.isBitPerfect) BitPerfectEmerald else TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 0.5.sp
                        )
                    }
                }

                // Top Right Utility Buttons: A/B Loop, Speed, Crossfade, Bookmarks, DSP, Sleep Timer, Queue
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    // 1. A/B Loop Button (Distinct Amber Pill with A↺B look)
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (isLoopActive) Color(0x33FFB347) else Color.Transparent)
                            .border(0.5.dp, if (isLoopActive) Color(0xFFFFB347) else Color.Transparent, RoundedCornerShape(8.dp))
                            .clickable { showAbLoopDialog = true }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                            .testTag("ab_loop_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "A",
                                color = if (isLoopActive) Color(0xFFFFB347) else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = "↺",
                                color = if (isLoopActive) Color(0xFFFFB347) else TextTertiary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "B",
                                color = if (isLoopActive) Color(0xFFFFB347) else TextSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    // Separator
                    Box(modifier = Modifier.width(1.dp).height(14.dp).background(GlassBorder.copy(alpha = 0.6f)))

                    // 2. Playback Speed Button with live speed display
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (playbackSpeed !in 0.98f..1.02f) ElectricCyan.copy(alpha = 0.15f) else Color.Transparent)
                            .clickable { showSpeedDialog = true }
                            .padding(horizontal = 4.dp, vertical = 4.dp)
                            .testTag("speed_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = "Playback Speed",
                                tint = if (playbackSpeed !in 0.98f..1.02f) ElectricCyan else TextSecondary,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = "%.1f×".format(playbackSpeed),
                                color = if (playbackSpeed !in 0.98f..1.02f) ElectricCyan else TextSecondary,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    // Separator
                    Box(modifier = Modifier.width(1.dp).height(14.dp).background(GlassBorder.copy(alpha = 0.6f)))

                    // 4. Track Bookmarks Button (Distinct Emerald Ribbon look)
                    IconButton(
                        onClick = { showBookmarksSheet = true },
                        modifier = Modifier.size(34.dp).testTag("bookmarks_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Bookmark,
                                contentDescription = "Bookmarks",
                                tint = if (bookmarks.isNotEmpty()) BitPerfectEmerald else TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            if (bookmarks.isNotEmpty()) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(BitPerfectEmerald)
                                        .align(Alignment.TopEnd)
                                )
                            }
                        }
                    }

                    // Separator
                    Box(modifier = Modifier.width(1.dp).height(14.dp).background(GlassBorder.copy(alpha = 0.6f)))

                    // 6. Sleep Timer Button
                    IconButton(
                        onClick = { showSleepTimerDialog = true },
                        modifier = Modifier.size(34.dp).testTag("sleep_timer_button")
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = if (sleepTimerRemainingSec != null) Icons.Default.Timer else Icons.Default.Bedtime,
                                contentDescription = "Sleep Timer",
                                tint = if (sleepTimerRemainingSec != null) ElectricCyan else TextSecondary,
                                modifier = Modifier.size(19.dp)
                            )
                            if (sleepTimerRemainingSec != null) {
                                Box(
                                    modifier = Modifier
                                        .size(5.dp)
                                        .clip(CircleShape)
                                        .background(ElectricCyan)
                                        .align(Alignment.TopEnd)
                                )
                            }
                        }
                    }

                    // Separator
                    Box(modifier = Modifier.width(1.dp).height(14.dp).background(GlassBorder.copy(alpha = 0.6f)))

                    // 7. Queue Button
                    IconButton(
                        onClick = onOpenQueue,
                        modifier = Modifier.size(34.dp).testTag("now_playing_queue_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.QueueMusic,
                            contentDescription = "Queue",
                            tint = TextSecondary,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Dedicated fixed-height Sleep Timer reservation slot above artwork
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
                    .height(44.dp)
                    .padding(bottom = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                if (sleepTimerRemainingSec != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0x1F00D9F5))
                            .border(0.5.dp, ElectricCyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                            .clickable { showSleepTimerDialog = true }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        val timerLabel = if (sleepTimerRemainingSec == -1) {
                            "Sleep Timer: Stopping after current track"
                        } else {
                            val m = sleepTimerRemainingSec / 60
                            val s = sleepTimerRemainingSec % 60
                            "Sleep Timer active: %02d:%02d remaining".format(m, s)
                        }
                        Text(
                            text = timerLabel,
                            color = ElectricCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            // Center 1:1 Aspect Ratio Album Art (full 1:1 display with memory-lean downscaled bitmap)
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.85f)
                    .widthIn(max = 420.dp)
                    .aspectRatio(1f)
                    .shadow(
                        elevation = 20.dp,
                        shape = RoundedCornerShape(20.dp),
                        spotColor = ElectricCyan.copy(alpha = 0.15f)
                    )
                    .clip(RoundedCornerShape(20.dp))
                    .background(NoirElevatedSurface)
                    .border(1.dp, GlassBorder, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                AurisArtworkImage(
                    artworkUri = currentTrack?.artworkUri,
                    artworkDrawable = currentTrack?.artworkDrawable,
                    track = currentTrack,
                    targetSizePx = 512,
                    contentDescription = currentTrack?.title ?: "Cover Art",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("now_playing_album_art"),
                    placeholder = {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.radialGradient(
                                        colors = listOf(Color(0xFF1B202D), Color(0xFF090B10))
                                    )
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = ElectricCyan,
                                modifier = Modifier.size(72.dp)
                            )
                        }
                    }
                )

                // Lyrics button ONLY appears if there are lyrics on that track!
                if (lyricsList.isNotEmpty() || currentTrack?.hasLyrics == true) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(Color(0xCC090B10))
                            .border(1.dp, GlassBorder, RoundedCornerShape(100.dp))
                            .clickable { showDedicatedLyricsScreen = true }
                            .padding(horizontal = 14.dp, vertical = 6.dp)
                            .testTag("open_fullscreen_lyrics_button")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.FormatQuote,
                                contentDescription = "Lyrics",
                                tint = ElectricCyan,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "LYRICS",
                                color = TextPrimary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans,
                                letterSpacing = 1.sp
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // Track Title & Artist Metadata (Plus Jakarta Sans)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = currentTrack?.title ?: "Select a Track",
                    color = TextPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .basicMarquee()
                        .testTag("now_playing_title")
                )

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = "${currentTrack?.artist ?: "Auris Master"} • ${currentTrack?.album ?: "Studio Direct"}",
                    color = TextSecondary,
                    fontSize = 13.5.sp,
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Normal,
                    maxLines = 1,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .basicMarquee()
                        .testTag("now_playing_artist")
                )

                Spacer(modifier = Modifier.height(8.dp))

                // Audio Spec Tag Pill (fully rounded pill)
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(NoirElevatedSurface)
                        .border(0.5.dp, GlassBorder, RoundedCornerShape(100.dp))
                        .clickable { showTrackInfoSheet = true }
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "${currentTrack?.format ?: "FLAC"} • ${currentTrack?.sampleRateFormatted ?: "192.0 kHz"} / ${currentTrack?.bitDepthFormatted ?: "24-bit"} • DR${currentTrack?.dynamicRangeScore ?: 14}",
                        color = ElectricCyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Playback Scrubber with Aurora gradient
            val safeDuration = durationMs.coerceAtLeast(1L)
            val currentProgress = if (isDraggingSeekSlider) dragProgress else (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
            ) {
                androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val availableWidth = maxWidth
                    Slider(
                        value = currentProgress,
                        onValueChange = {
                            isDraggingSeekSlider = true
                            dragProgress = it
                        },
                        onValueChangeFinished = {
                            isDraggingSeekSlider = false
                            val newPos = (dragProgress * safeDuration).toLong()
                            onSeek(newPos)
                        },
                        colors = SliderDefaults.colors(
                            thumbColor = ElectricCyan,
                            activeTrackColor = ElectricCyan,
                            inactiveTrackColor = NoirInteractiveSurface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("playback_scrubber")
                    )

                    // Non-interfering A/B Marker Indicators above seek track
                    if (loopStartMs != null && safeDuration > 0) {
                        val fractionA = (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
                        val offsetA = ((availableWidth - 24.dp) * fractionA).coerceAtLeast(0.dp)
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(start = offsetA)
                                .clip(RoundedCornerShape(4.dp))
                                .background(if (isLoopActive) ElectricCyan else TextSecondary)
                                .border(0.5.dp, NoirPitchBlack, RoundedCornerShape(4.dp))
                                .clickable {
                                    // Jump directly to Marker A
                                    onSeek(loopStartMs)
                                }
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                .testTag("seek_marker_pin_a"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "A",
                                color = NoirPitchBlack,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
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
                                .background(if (isLoopActive) ElectricCyan else TextSecondary)
                                .border(0.5.dp, NoirPitchBlack, RoundedCornerShape(4.dp))
                                .clickable {
                                    // Jump directly to Marker A to replay the looped section
                                    if (loopStartMs != null) {
                                        onSeek(loopStartMs)
                                    } else {
                                        onSeek((loopEndMs - 1000L).coerceAtLeast(0L))
                                    }
                                }
                                .padding(horizontal = 4.dp, vertical = 1.dp)
                                .testTag("seek_marker_pin_b"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "B",
                                color = NoirPitchBlack,
                                fontSize = 8.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }

                // Time Labels & Active Loop Duration Badge
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val displayMs = if (isDraggingSeekSlider) (dragProgress * safeDuration).toLong() else positionMs
                    Text(
                        text = formatDuration(displayMs),
                        color = TextSecondary,
                        fontSize = 11.5.sp,
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Medium
                    )

                    if (isLoopActive && loopStartMs != null && loopEndMs != null && loopEndMs > loopStartMs) {
                        val durSec = (loopEndMs - loopStartMs) / 1000.0
                        Text(
                            text = "A/B: %.1fs".format(durSec),
                            color = ElectricCyan,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    Text(
                        text = "-${formatDuration((safeDuration - displayMs).coerceAtLeast(0L))}",
                        color = TextTertiary,
                        fontSize = 11.5.sp,
                        fontFamily = PlusJakartaSans,
                        fontWeight = FontWeight.Normal
                    )
                }

                // Quick Direct A/B Loop Set Chips below seekbar
                if (isLoopActive || loopStartMs != null || loopEndMs != null) {
                    val displayMs = if (isDraggingSeekSlider) (dragProgress * safeDuration).toLong() else positionMs
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(NoirElevatedSurface)
                                    .border(1.dp, GlassBorder, RoundedCornerShape(100.dp))
                                    .clickable { onSetLoopA(displayMs) }
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (loopStartMs != null) "A: ${formatDuration(loopStartMs)}" else "Set A Here",
                                    color = if (loopStartMs != null) ElectricCyan else TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(NoirElevatedSurface)
                                    .border(1.dp, GlassBorder, RoundedCornerShape(100.dp))
                                    .clickable { onSetLoopB(displayMs) }
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = if (loopEndMs != null) "B: ${formatDuration(loopEndMs)}" else "Set B Here",
                                    color = if (loopEndMs != null) ElectricCyan else TextSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(NoirElevatedSurface)
                                    .border(1.dp, GlassBorder, RoundedCornerShape(100.dp))
                                    .clickable { onClearLoop() }
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = "Clear Loop",
                                    color = TextTertiary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Normal,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Transport Controls Deck
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Shuffle Button
                IconButton(
                    onClick = onToggleShuffle,
                    modifier = Modifier.testTag("shuffle_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Shuffle,
                        contentDescription = "Shuffle",
                        tint = if (isShuffle) ElectricCyan else TextDisabled,
                        modifier = Modifier.size(24.dp)
                    )
                }

                // Previous Track Button
                IconButton(
                    onClick = onSkipPrevious,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("previous_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipPrevious,
                        contentDescription = "Previous Track",
                        tint = TextPrimary,
                        modifier = Modifier.size(32.dp)
                    )
                }

                // Prominent Play/Pause Button with Aurora Gradient
                Box(
                    modifier = Modifier
                        .size(68.dp)
                        .shadow(16.dp, CircleShape, spotColor = ElectricCyan.copy(alpha = 0.4f))
                        .clip(CircleShape)
                        .background(AuroraHorizontalBrush)
                        .clickable { onTogglePlayPause() }
                        .testTag("play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = NoirPitchBlack,
                        modifier = Modifier.size(34.dp)
                    )
                }

                // Next Track Button
                IconButton(
                    onClick = onSkipNext,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("next_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.SkipNext,
                        contentDescription = "Next Track",
                        tint = TextPrimary,
                        modifier = Modifier.size(32.dp)
                    )
                }

                // Repeat Mode Button
                IconButton(
                    onClick = onCycleRepeatMode,
                    modifier = Modifier.testTag("repeat_mode_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        when (repeatMode) {
                            PlaybackRepeatMode.REPEAT_ALL -> {
                                Icon(
                                    imageVector = Icons.Default.Repeat,
                                    contentDescription = "Repeat All",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            PlaybackRepeatMode.REPEAT_ONE -> {
                                Icon(
                                    imageVector = Icons.Default.RepeatOne,
                                    contentDescription = "Repeat Once",
                                    tint = ElectricCyan,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            PlaybackRepeatMode.PLAY_THEN_STOP -> {
                                Icon(
                                    imageVector = Icons.Default.StopCircle,
                                    contentDescription = "Play Then Stop",
                                    tint = TubeAmber,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            PlaybackRepeatMode.REPEAT_OFF -> {
                                Icon(
                                    imageVector = Icons.Default.Repeat,
                                    contentDescription = "Repeat Off",
                                    tint = TextDisabled,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // True Analog Volume Slider Container (18dp rounded)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 600.dp)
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = when {
                                analogVolumeFraction <= 0.001f -> Icons.AutoMirrored.Filled.VolumeMute
                                analogVolumeFraction < 0.5f -> Icons.AutoMirrored.Filled.VolumeDown
                                else -> Icons.AutoMirrored.Filled.VolumeUp
                            },
                            contentDescription = "Volume Icon",
                            tint = if (analogVolumeFraction >= 0.99f) BitPerfectEmerald else ElectricCyan,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = volumeLabel.uppercase(),
                            color = TextSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                    }

                    // Live dB Readout
                    val dbString = when {
                        analogVolumeFraction <= 0.001f -> "-∞ dB (Mute)"
                        analogVolumeFraction >= 0.995f -> "0.0 dB (Unity Gain)"
                        else -> "%.1f dB".format(analogVolumeDb)
                    }
                    Text(
                        text = dbString,
                        color = if (analogVolumeFraction >= 0.99f) BitPerfectEmerald else TextPrimary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Slider(
                    value = analogVolumeFraction,
                    onValueChange = { onSetAnalogVolume(it) },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = if (analogVolumeFraction >= 0.99f) BitPerfectEmerald else ElectricCyan,
                        activeTrackColor = if (analogVolumeFraction >= 0.99f) BitPerfectEmerald else ElectricCyan,
                        inactiveTrackColor = NoirInteractiveSurface
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("analog_volume_slider")
                )
            }

            Spacer(modifier = Modifier.height(24.dp))
        }

        // Dedicated Fullscreen Lyrics Screen Overlay
        AnimatedVisibility(
            visible = showDedicatedLyricsScreen,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(NoirPitchBlack)
                    .testTag("dedicated_fullscreen_lyrics_screen")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp, vertical = 16.dp)
                ) {
                    // Dedicated Lyrics Header: Only Track info and Close button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = currentTrack?.title ?: "Lyrics",
                                color = TextPrimary,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = currentTrack?.artist ?: "",
                                    color = ElectricCyan,
                                    fontSize = 12.sp,
                                    fontFamily = PlusJakartaSans,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )

                                val isAutoSynced = lyricsList.any { it.timeMs > 0 }
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(100.dp))
                                        .background(if (isAutoSynced) BitPerfectEmerald.copy(alpha = 0.15f) else NoirElevatedSurface)
                                        .border(0.5.dp, if (isAutoSynced) BitPerfectEmerald.copy(alpha = 0.4f) else GlassBorder, RoundedCornerShape(100.dp))
                                        .padding(horizontal = 8.dp, vertical = 2.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(5.dp)
                                                .clip(CircleShape)
                                                .background(if (isAutoSynced) BitPerfectEmerald else ElectricCyan)
                                        )
                                        Text(
                                            text = if (isAutoSynced) "Auto-synced (LRC)" else "Plain Text (Unsynced)",
                                            color = if (isAutoSynced) BitPerfectEmerald else TextSecondary,
                                            fontSize = 9.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }
                            }
                        }

                        // Close button (ONLY button on lyrics screen)
                        IconButton(
                            onClick = { showDedicatedLyricsScreen = false },
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(NoirElevatedSurface)
                                .border(1.dp, GlassBorder, CircleShape)
                                .testTag("close_lyrics_screen_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Close Lyrics",
                                tint = TextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = GlassBorder)
                    Spacer(modifier = Modifier.height(16.dp))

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
                                    tint = TextTertiary,
                                    modifier = Modifier.size(48.dp)
                                )
                                Text(
                                    text = "No lyrics metadata found for this track",
                                    color = TextSecondary,
                                    fontSize = 14.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                    } else {
                        val isAutoSynced = lyricsList.any { it.timeMs > 0 }
                        LazyColumn(
                            state = lyricsListState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            itemsIndexed(lyricsList) { index, lyric ->
                                val isCurrent = isAutoSynced && index == activeLyricIndex
                                val textColor = when {
                                    !isAutoSynced -> Color(0xFFF1F5F9) // Clearly highlighted, high-contrast readable text!
                                    isCurrent -> TextPrimary
                                    index < activeLyricIndex -> TextTertiary
                                    else -> Color(0xFF475569)
                                }
                                val textSize = if (isCurrent) 20.sp else if (!isAutoSynced) 16.sp else 15.sp
                                val fontWeight = if (isCurrent || !isAutoSynced) FontWeight.SemiBold else FontWeight.Normal

                                Text(
                                    text = lyric.text,
                                    color = textColor,
                                    fontSize = textSize,
                                    fontWeight = fontWeight,
                                    fontFamily = PlusJakartaSans,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 28.sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (lyric.timeMs >= 0L) {
                                                onSeek(lyric.timeMs)
                                            }
                                        }
                                        .padding(vertical = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SleepTimerDialog(
    currentRemainingSec: Int?,
    onSelectMinutes: (Int) -> Unit,
    onSelectEndOfTrack: () -> Unit,
    onCancelTimer: () -> Unit,
    onDismiss: () -> Unit
) {
    var customMinutes by remember { mutableStateOf(20) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Bedtime,
                    contentDescription = null,
                    tint = ElectricCyan,
                    modifier = Modifier.size(20.dp)
                )
                Text(
                    text = "Sleep Timer",
                    color = TextPrimary,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // If active, show countdown banner
                if (currentRemainingSec != null) {
                    val remainingText = if (currentRemainingSec == -1) "At end of track" else "${currentRemainingSec / 60}m ${currentRemainingSec % 60}s remaining"
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(ElectricCyan.copy(alpha = 0.15f))
                            .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column {
                                Text("TIMER ACTIVE", color = ElectricCyan, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                                Text(remainingText, color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                            }
                            TextButton(
                                onClick = onCancelTimer
                            ) {
                                Text("Turn Off", color = Color(0xFFF87171), fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                            }
                        }
                    }
                }

                // Section 1: Quick Duration Presets
                Text(
                    text = "QUICK DURATION PRESETS",
                    color = TextTertiary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.8.sp
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(15, 30, 45, 60).forEach { mins ->
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(NoirElevatedSurface)
                                .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                                .clickable {
                                    onSelectMinutes(mins)
                                    onDismiss()
                                }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "${mins}m",
                                color = TextPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }

                // End of track preset
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(NoirElevatedSurface)
                        .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                        .clickable {
                            onSelectEndOfTrack()
                            onDismiss()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Play then Stop at End of Current Track",
                            color = ElectricCyan,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Icon(Icons.Default.StopCircle, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                // Section 2: Custom Minutes Input with -5 and +5 buttons
                Text(
                    text = "CUSTOM MINUTES",
                    color = TextTertiary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.8.sp
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(NoirElevatedSurface)
                        .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                        .padding(12.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // -5 button
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(NoirInteractiveSurface)
                                    .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                                    .clickable {
                                        customMinutes = (customMinutes - 5).coerceAtLeast(1)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("-5m", color = TextPrimary, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans, fontSize = 12.sp)
                            }

                            // Current custom minutes display
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    text = "$customMinutes",
                                    color = ElectricCyan,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                                Text(
                                    text = "minutes",
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }

                            // +5 button
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(NoirInteractiveSurface)
                                    .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                                    .clickable {
                                        customMinutes = (customMinutes + 5).coerceAtMost(300)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Text("+5m", color = TextPrimary, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans, fontSize = 12.sp)
                            }
                        }

                        // Start custom timer button
                        androidx.compose.material3.Button(
                            onClick = {
                                onSelectMinutes(customMinutes)
                                onDismiss()
                            },
                            colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Start ${customMinutes}-Minute Timer",
                                color = NoirPitchBlack,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Close",
                    color = TextSecondary,
                    fontFamily = PlusJakartaSans
                )
            }
        },
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(24.dp)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackInfoSheet(
    track: Track,
    signalPath: SignalPathInfo,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp,
        modifier = Modifier.testTag("track_info_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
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
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "AUDIO METADATA",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                }

                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                MetadataRow("Title", track.title)
                MetadataRow("Artist", track.artist)
                MetadataRow("Album", track.album)
                MetadataRow("Format", track.format)
                MetadataRow("Sample Rate", track.sampleRateFormatted)
                MetadataRow("Bit Depth", track.bitDepthFormatted)
                MetadataRow("Channels", if (track.channels == 2) "2.0 Stereo" else "${track.channels} Channels")
                MetadataRow("Bitrate", "${track.bitrateKbps} kbps")
                MetadataRow("Dynamic Range", "DR${track.dynamicRangeScore}")
                MetadataRow("Duration", track.durationFormatted)
                MetadataRow("File Size", formatFileSize(track.fileSizeBytes))
                MetadataRow("Path / URI", track.filePath)
                MetadataRow("Engine Status", signalPath.engineMode)
                MetadataRow("Signal Path", if (signalPath.isBitPerfect) "DIRECT HAL" else signalPath.transportBadge)
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

@Composable
private fun MetadataRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 12.sp,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.width(110.dp)
        )
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1f)
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "Unknown"
    val mb = bytes / (1024.0 * 1024.0)
    return "%.1f MB".format(mb)
}
