package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FormatQuote
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import kotlin.math.abs
import kotlin.math.roundToInt
import com.example.audio.engine.BookmarkPlaybackState
import com.example.audio.engine.PlaybackRepeatMode
import com.example.audio.engine.PlaybackStatusPresentation
import com.example.audio.engine.SignalPathInfo
import com.example.audio.engine.SpectrumVisualizerDamping
import com.example.audio.engine.SpectrumVisualizerStyle
import com.example.data.art.AurisArtworkImage
import com.example.data.model.Track
import com.example.data.model.TrackBookmark
import com.example.ui.ScreenTab
import com.example.ui.components.AbLoopDialog
import com.example.ui.components.AurisAmbientBlurBackdrop
import com.example.ui.components.AurisMarqueeText
import com.example.ui.components.GlassmorphicPill
import com.example.ui.components.GlassmorphicStyle
import com.example.ui.components.GlassmorphicSurface
import com.example.ui.components.MaterialYouPlaybackSeekBar
import com.example.ui.components.NextTrackPreviewBar
import com.example.ui.components.NowPlayingSpectrumVisualizer
import com.example.ui.components.PlaybackSpeedDialog
import com.example.ui.components.SleepTimerSheet
import com.example.ui.theme.materialyou.AurisMaterialYou
import com.example.ui.theme.materialyou.MaterialYouPlayShape
import com.example.ui.theme.materialyou.MaterialYouTransportStyle
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.ensureContrastForeground
import com.example.ui.theme.materialyou.toComposeShape
import com.example.ui.theme.materialyou.toContentScale
import com.example.ui.components.SpectrumVisualizerConfigDialog
import com.example.ui.components.TrackBookmarksSheet
import com.example.ui.components.aurisGlassPanel
import com.example.ui.components.aurisBackdropBlur
import com.example.ui.theme.AuroraColors
import com.example.ui.theme.AurisColors
import com.example.ui.theme.MistySlateColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(
    currentTrack: Track?,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    signalPath: SignalPathInfo,
    streamDiagnostics: com.example.audio.engine.AudioEngineDiagnostics = com.example.audio.engine.AudioEngineDiagnostics(),
    statusPresentation: PlaybackStatusPresentation? = null,
    repeatMode: PlaybackRepeatMode,
    isShuffle: Boolean,
    sleepTimerRemainingSec: Int?,
    analogVolumeFraction: Float,
    analogVolumeDb: Float,
    volumeLabel: String = "Device Volume",
    isClippingDetected: Boolean = false,
    isVolumeAntiClippingGuardEnabled: Boolean = false,
    onToggleVolumeAntiClippingGuard: (Boolean) -> Unit = {},
    rawArtworkEnabled: Boolean = false,
    // Refined configurable Audio Spectrum Visualizer
    spectrumBands: FloatArray = FloatArray(64) { 0f },
    isSpectrumVisualizerEnabled: Boolean = false,
    spectrumVisualizerStyle: SpectrumVisualizerStyle = SpectrumVisualizerStyle.REFINED_BARS,
    spectrumVisualizerDamping: SpectrumVisualizerDamping = SpectrumVisualizerDamping.SILK,
    spectrumVisualizerShowPeaks: Boolean = true,
    isSpectrumColorEnabled: Boolean = false,
    onToggleSpectrumVisualizer: (Boolean) -> Unit = {},
    onSelectSpectrumStyle: (SpectrumVisualizerStyle) -> Unit = {},
    onSelectSpectrumDamping: (SpectrumVisualizerDamping) -> Unit = {},
    onToggleSpectrumShowPeaks: (Boolean) -> Unit = {},
    onToggleSpectrumColor: (Boolean) -> Unit = {},
    // Next Track Preview, DSP Status Shortcut, Destination Switcher & Auris Sound
    nextTrack: Track? = null,
    activeDspSummary: String = "",
    isAurisSoundEnabled: Boolean = false,
    isExternalAudioOutputConnected: Boolean = false,
    onToggleAurisSound: (Boolean) -> Unit = {},
    onNavigateToAcoustics: () -> Unit = {},
    onSelectDestination: (ScreenTab) -> Unit = {},
    // Audiophile Playback Features: A/B Loop, Speed with Pitch Lock, Bookmarks, Lyrics
    isLoopActive: Boolean = false,
    loopStartMs: Long? = null,
    loopEndMs: Long? = null,
    abLoopPreampDb: Float = 0f,
    onSetLoopA: (Long) -> Unit = {},
    onSetLoopB: (Long) -> Unit = {},
    onToggleLoopActive: (Boolean) -> Unit = {},
    onClearLoop: () -> Unit = {},
    onNudgeLoopA: (Long) -> Unit = {},
    onNudgeLoopB: (Long) -> Unit = {},
    onSetAbLoopPreampDb: (Float) -> Unit = {},
    onSaveLoopBookmark: ((Long, Long, String) -> Unit)? = null,
    bookmarkPlaybackState: BookmarkPlaybackState = BookmarkPlaybackState(),
    onPlayAllBookmarks: (List<TrackBookmark>) -> Unit = {},
    onStopBookmarkPlayback: () -> Unit = {},
    lyricsAutoMmapSyncEnabled: Boolean = true,
    lyricsManualOffsetMs: Long = 0L,
    lyricsFontSizeSp: Float = 16f,
    onToggleLyricsAutoMmapSync: (Boolean) -> Unit = {},
    onAdjustLyricsOffsetMs: (Long) -> Unit = {},
    onResetLyricsOffset: () -> Unit = {},
    onAdjustLyricsFontSizeSp: (Float) -> Unit = {},
    onResetLyricsFontSize: () -> Unit = {},
    onLyricsVisibilityChanged: (Boolean) -> Unit = {},
    playbackSpeed: Float = 1.0f,
    isPitchLock: Boolean = true,
    onSetPlaybackSpeed: (Float) -> Unit = {},
    onTogglePitchLock: (Boolean) -> Unit = {},
    onResetPlaybackSpeed: () -> Unit = {},
    bookmarks: List<TrackBookmark> = emptyList(),
    onSaveBookmark: (trackId: Long, signatureHash: String, name: String, timestampMs: Long) -> Unit = { _, _, _, _ -> },
    onUpdateBookmark: (TrackBookmark) -> Unit = {},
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
    onLockUnityVolume: () -> Unit = {},
    onOpenDeviceCapabilities: (() -> Unit)? = null,
    onOpenQueue: () -> Unit,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = AurisColors
    var showTrackInfoSheet by remember { mutableStateOf(false) }
    var showDedicatedLyricsScreen by remember { mutableStateOf(false) }
    var showAbLoopDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showBookmarksSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showSpectrumConfigDialog by remember { mutableStateOf(false) }
    var showVolumePopup by remember { mutableStateOf(false) }

    LaunchedEffect(showDedicatedLyricsScreen) {
        if (showDedicatedLyricsScreen) {
            showVolumePopup = false
            showSpectrumConfigDialog = false
        }
        onLyricsVisibilityChanged(showDedicatedLyricsScreen)
    }
    DisposableEffect(Unit) {
        onDispose { onLyricsVisibilityChanged(false) }
    }
    BackHandler(enabled = showSleepTimerSheet && !showDedicatedLyricsScreen) {
        showSleepTimerSheet = false
    }
    BackHandler(enabled = showSpectrumConfigDialog && !showDedicatedLyricsScreen) {
        showSpectrumConfigDialog = false
    }
    BackHandler(enabled = showVolumePopup && !showDedicatedLyricsScreen) {
        showVolumePopup = false
    }
    BackHandler(enabled = showDedicatedLyricsScreen) {
        showDedicatedLyricsScreen = false
    }

    val lyricsList = remember(currentTrack) {
        currentTrack?.parseLyrics() ?: emptyList()
    }
    val lyricsListState = rememberLazyListState()

    val autoMmapLatencyCompMs = if (lyricsAutoMmapSyncEnabled && signalPath.isMmapExclusiveVerified) {
        signalPath.effectiveOutputLatencyMs.coerceAtLeast(0).toLong()
    } else {
        0L
    }
    val effectiveLyricPositionMs = (positionMs - autoMmapLatencyCompMs + lyricsManualOffsetMs).coerceAtLeast(0L)

    val activeLyricIndex = remember(effectiveLyricPositionMs, lyricsList) {
        val firstSyncedIdx = lyricsList.indexOfFirst { it.timeMs >= 0L }
        if (firstSyncedIdx < 0) -1
        else {
            val idx = lyricsList.indexOfLast { it.timeMs in 0L..effectiveLyricPositionMs }
            if (idx >= 0) idx else firstSyncedIdx
        }
    }

    LaunchedEffect(activeLyricIndex, showDedicatedLyricsScreen) {
        if (showDedicatedLyricsScreen && activeLyricIndex >= 0 && activeLyricIndex < lyricsList.size) {
            lyricsListState.animateScrollToItem((activeLyricIndex - 2).coerceAtLeast(0))
        }
    }

    if (showTrackInfoSheet && currentTrack != null) {
        TrackInfoSheet(
            track = currentTrack,
            signalPath = signalPath,
            onDismiss = { showTrackInfoSheet = false }
        )
    }

    if (showAbLoopDialog) {
        AbLoopDialog(
            isLoopActive = isLoopActive,
            loopStartMs = loopStartMs,
            loopEndMs = loopEndMs,
            abLoopPreampDb = abLoopPreampDb,
            currentPositionMs = positionMs,
            durationMs = durationMs,
            onSetA = onSetLoopA,
            onSetB = onSetLoopB,
            onToggleActive = onToggleLoopActive,
            onClearLoop = onClearLoop,
            onNudgeA = onNudgeLoopA,
            onNudgeB = onNudgeLoopB,
            onSetAbLoopPreampDb = onSetAbLoopPreampDb,
            onSaveLoopBookmark = onSaveLoopBookmark,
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
            bookmarkPlaybackState = bookmarkPlaybackState,
            onJumpTo = onSeek,
            onSaveBookmark = onSaveBookmark,
            onUpdateBookmark = onUpdateBookmark,
            onDeleteBookmark = onDeleteBookmark,
            onPlayAllBookmarks = onPlayAllBookmarks,
            onStopBookmarkPlayback = onStopBookmarkPlayback,
            onDismiss = { showBookmarksSheet = false }
        )
    }

    if (showSleepTimerSheet) {
        SleepTimerSheet(
            sleepTimerRemainingSec = sleepTimerRemainingSec,
            onSetSleepTimer = onSetSleepTimer,
            onSetSleepTimerEndOfTrack = onSetSleepTimerEndOfTrack,
            onDismiss = { showSleepTimerSheet = false }
        )
    }

    if (showSpectrumConfigDialog) {
        SpectrumVisualizerConfigDialog(
            isEnabled = isSpectrumVisualizerEnabled,
            spectrumBands = spectrumBands,
            isPlaying = isPlaying,
            style = spectrumVisualizerStyle,
            damping = spectrumVisualizerDamping,
            showPeaks = spectrumVisualizerShowPeaks,
            showColor = isSpectrumColorEnabled,
            onSelectStyle = onSelectSpectrumStyle,
            onSelectDamping = onSelectSpectrumDamping,
            onToggleShowPeaks = onToggleSpectrumShowPeaks,
            onToggleShowColor = onToggleSpectrumColor,
            onSetEnabled = onToggleSpectrumVisualizer,
            onDismiss = { showSpectrumConfigDialog = false }
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.pitchBlack)
    ) {
        // Glassmorphic blurred cover-art atmosphere tuned for dark & light readability
        AurisAmbientBlurBackdrop(
            track = currentTrack,
            isLibraryLayer = false,
            modifier = Modifier.fillMaxSize()
        )

        val hasLyricsAvailable = lyricsList.isNotEmpty() || currentTrack?.hasLyrics == true
        val hasBookmarkActivity = bookmarks.isNotEmpty() || bookmarkPlaybackState.isActive

        // Responsive container handling phones, tablets, split multi-window, foldables & back/cover displays
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize()
        ) {
            val isCompactCover = maxWidth < 340.dp || maxHeight < 480.dp
            val isLandscapeSplit = (maxWidth >= 540.dp && maxWidth > maxHeight) ||
                (maxHeight < 500.dp && maxWidth >= 420.dp)
            val horizontalPad = if (isCompactCover) 12.dp else 18.dp
            val verticalPad = if (isCompactCover) 4.dp else 6.dp

            if (isLandscapeSplit) {
                val splitArtSize = minOf(maxHeight - 16.dp, maxWidth * 0.45f).coerceIn(116.dp, 420.dp)
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = horizontalPad, vertical = verticalPad),
                    horizontalArrangement = Arrangement.spacedBy(if (maxWidth >= 680.dp) 22.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .weight(0.47f)
                            .fillMaxHeight(),
                        contentAlignment = Alignment.Center
                    ) {
                        NowPlayingArtworkCard(
                            currentTrack = currentTrack,
                            rawArtworkEnabled = rawArtworkEnabled,
                            artworkSizeDp = splitArtSize,
                            isCompact = isCompactCover,
                            isSpectrumVisualizerEnabled = isSpectrumVisualizerEnabled,
                            spectrumBands = spectrumBands,
                            isPlaying = isPlaying,
                            spectrumVisualizerStyle = spectrumVisualizerStyle,
                            spectrumVisualizerDamping = spectrumVisualizerDamping,
                            spectrumVisualizerShowPeaks = spectrumVisualizerShowPeaks,
                            isSpectrumColorEnabled = isSpectrumColorEnabled,
                            onArtworkClick = { onSelectDestination(ScreenTab.LIBRARY) }
                        )
                    }

                    Column(
                        modifier = Modifier
                            .weight(0.53f)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (activeDspSummary.isNotBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 4.dp),
                                    horizontalArrangement = Arrangement.End
                                ) {
                                    NowPlayingDspStatusButton(
                                        activeDspSummary = activeDspSummary,
                                        onClick = onNavigateToAcoustics
                                    )
                                }
                            }
                            NowPlayingTopBar(
                                hasLyricsAvailable = hasLyricsAvailable,
                                isSpectrumVisualizerEnabled = isSpectrumVisualizerEnabled,
                                isLoopActive = isLoopActive,
                                playbackSpeed = playbackSpeed,
                                hasBookmarkActivity = hasBookmarkActivity,
                                sleepTimerRemainingSec = sleepTimerRemainingSec,
                                isVolumePopupOpen = showVolumePopup,
                                isClippingDetected = isClippingDetected,
                                isVolumeAntiClippingGuardEnabled = isVolumeAntiClippingGuardEnabled,
                                analogVolumeFraction = analogVolumeFraction,
                                isExternalAudioOutputConnected = isExternalAudioOutputConnected,
                                isAurisSoundEnabled = isAurisSoundEnabled,
                                isCompact = isCompactCover,
                                onOpenLyrics = { showDedicatedLyricsScreen = true },
                                onToggleSpectrumVisualizer = {
                                    showSpectrumConfigDialog = true
                                },
                                onShowAbLoop = { showAbLoopDialog = true },
                                onShowSpeed = { showSpeedDialog = true },
                                onShowBookmarks = { showBookmarksSheet = true },
                                onOpenSleepTimer = { showSleepTimerSheet = true },
                                onClearSleepTimer = { onSetSleepTimer(null) },
                                onToggleVolumePopup = { showVolumePopup = !showVolumePopup },
                                onToggleAurisSound = { onToggleAurisSound(!isAurisSoundEnabled) }
                            )
                        }

                        NowPlayingStatusBanner(
                            bookmarkPlaybackState = bookmarkPlaybackState,
                            onBookmarksClick = { showBookmarksSheet = true }
                        )

                        NowPlayingMetadataSection(
                            currentTrack = currentTrack,
                            isCompact = isCompactCover,
                            onShowTrackInfo = { showTrackInfoSheet = true }
                        )

                        Spacer(modifier = Modifier.height(if (isCompactCover) 4.dp else 8.dp))

                        NowPlayingOpenTransportDeck(
                            trackKey = currentTrack?.id,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            repeatMode = repeatMode,
                            isShuffle = isShuffle,
                            isLoopActive = isLoopActive,
                            loopStartMs = loopStartMs,
                            loopEndMs = loopEndMs,
                            isCompact = isCompactCover,
                            onSeek = onSeek,
                            onToggleShuffle = onToggleShuffle,
                            onSkipPrevious = onSkipPrevious,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipNext = onSkipNext,
                            onCycleRepeatMode = onCycleRepeatMode,
                            onSetLoopA = onSetLoopA,
                            onSetLoopB = onSetLoopB,
                            onClearLoop = onClearLoop
                        )

                        NextTrackPreviewBar(
                            nextTrack = nextTrack,
                            rawArtworkEnabled = rawArtworkEnabled,
                            isCompact = isCompactCover,
                            onClick = onOpenQueue
                        )
                    }
                }
            } else {
                val portraitArtSize = if (isCompactCover) {
                    minOf(maxWidth - 24.dp, maxHeight * 0.42f).coerceIn(104.dp, 240.dp)
                } else {
                    minOf(maxWidth - 20.dp, maxHeight * 0.54f, 500.dp).coerceAtLeast(180.dp)
                }

                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = horizontalPad, vertical = verticalPad),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (activeDspSummary.isNotBlank()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .widthIn(max = 580.dp)
                                    .padding(bottom = if (isCompactCover) 2.dp else 4.dp),
                                horizontalArrangement = Arrangement.End
                            ) {
                                NowPlayingDspStatusButton(
                                    activeDspSummary = activeDspSummary,
                                    onClick = onNavigateToAcoustics
                                )
                            }
                        }

                        NowPlayingTopBar(
                            hasLyricsAvailable = hasLyricsAvailable,
                            isSpectrumVisualizerEnabled = isSpectrumVisualizerEnabled,
                            isLoopActive = isLoopActive,
                            playbackSpeed = playbackSpeed,
                            hasBookmarkActivity = hasBookmarkActivity,
                            sleepTimerRemainingSec = sleepTimerRemainingSec,
                            isVolumePopupOpen = showVolumePopup,
                            isClippingDetected = isClippingDetected,
                            isVolumeAntiClippingGuardEnabled = isVolumeAntiClippingGuardEnabled,
                            analogVolumeFraction = analogVolumeFraction,
                            isExternalAudioOutputConnected = isExternalAudioOutputConnected,
                            isAurisSoundEnabled = isAurisSoundEnabled,
                            isCompact = isCompactCover,
                            onOpenLyrics = { showDedicatedLyricsScreen = true },
                            onToggleSpectrumVisualizer = {
                                showSpectrumConfigDialog = true
                            },
                            onShowAbLoop = { showAbLoopDialog = true },
                            onShowSpeed = { showSpeedDialog = true },
                            onShowBookmarks = { showBookmarksSheet = true },
                            onOpenSleepTimer = { showSleepTimerSheet = true },
                            onClearSleepTimer = { onSetSleepTimer(null) },
                            onToggleVolumePopup = { showVolumePopup = !showVolumePopup },
                            onToggleAurisSound = { onToggleAurisSound(!isAurisSoundEnabled) }
                        )

                        NowPlayingStatusBanner(
                            bookmarkPlaybackState = bookmarkPlaybackState,
                            onBookmarksClick = { showBookmarksSheet = true }
                        )

                        NowPlayingArtworkCard(
                            currentTrack = currentTrack,
                            rawArtworkEnabled = rawArtworkEnabled,
                            artworkSizeDp = portraitArtSize,
                            isCompact = isCompactCover,
                            isSpectrumVisualizerEnabled = isSpectrumVisualizerEnabled,
                            spectrumBands = spectrumBands,
                            isPlaying = isPlaying,
                            spectrumVisualizerStyle = spectrumVisualizerStyle,
                            spectrumVisualizerDamping = spectrumVisualizerDamping,
                            spectrumVisualizerShowPeaks = spectrumVisualizerShowPeaks,
                            isSpectrumColorEnabled = isSpectrumColorEnabled,
                            onArtworkClick = { onSelectDestination(ScreenTab.LIBRARY) }
                        )

                        Spacer(modifier = Modifier.height(if (isCompactCover) 8.dp else 12.dp))

                        NowPlayingMetadataSection(
                            currentTrack = currentTrack,
                            isCompact = isCompactCover,
                            onShowTrackInfo = { showTrackInfoSheet = true }
                        )

                        Spacer(modifier = Modifier.height(if (isCompactCover) 6.dp else 10.dp))

                        NowPlayingOpenTransportDeck(
                            trackKey = currentTrack?.id,
                            currentTrack = currentTrack,
                            isPlaying = isPlaying,
                            positionMs = positionMs,
                            durationMs = durationMs,
                            repeatMode = repeatMode,
                            isShuffle = isShuffle,
                            isLoopActive = isLoopActive,
                            loopStartMs = loopStartMs,
                            loopEndMs = loopEndMs,
                            isCompact = isCompactCover,
                            onSeek = onSeek,
                            onToggleShuffle = onToggleShuffle,
                            onSkipPrevious = onSkipPrevious,
                            onTogglePlayPause = onTogglePlayPause,
                            onSkipNext = onSkipNext,
                            onCycleRepeatMode = onCycleRepeatMode,
                            onSetLoopA = onSetLoopA,
                            onSetLoopB = onSetLoopB,
                            onClearLoop = onClearLoop
                        )

                        Spacer(modifier = Modifier.height(if (isCompactCover) 4.dp else 6.dp))
                    }

                    NextTrackPreviewBar(
                        nextTrack = nextTrack,
                        rawArtworkEnabled = rawArtworkEnabled,
                        isCompact = isCompactCover,
                        onClick = onOpenQueue,
                        modifier = Modifier
                            .widthIn(max = 580.dp)
                            .padding(horizontal = horizontalPad)
                    )
                }
            }

            // Right-side vertical Volume Pop-up with vertical audio routing label, clip detection & SVG Anti-Clipping Guard
            AnimatedVisibility(
                visible = showVolumePopup && !showDedicatedLyricsScreen,
                enter = slideInHorizontally(initialOffsetX = { it / 2 }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it / 2 }) + fadeOut(),
                modifier = Modifier.fillMaxSize()
            ) {
                NowPlayingVolumePopup(
                    analogVolumeFraction = analogVolumeFraction,
                    analogVolumeDb = analogVolumeDb,
                    volumeLabel = volumeLabel,
                    isClippingDetected = isClippingDetected,
                    isVolumeAntiClippingGuardEnabled = isVolumeAntiClippingGuardEnabled,
                    availableHeight = maxHeight,
                    isCompact = isCompactCover,
                    onSetAnalogVolume = onSetAnalogVolume,
                    onToggleVolumeAntiClippingGuard = onToggleVolumeAntiClippingGuard,
                    onLockUnityVolume = onLockUnityVolume,
                    onDismiss = { showVolumePopup = false }
                )
            }
        }

        // Dedicated Strictly-Modal Fullscreen Lyrics Screen Overlay
        AnimatedVisibility(
            visible = showDedicatedLyricsScreen,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(palette.pitchBlack)
                    .testTag("dedicated_fullscreen_lyrics_screen")
            ) {
                AurisAmbientBlurBackdrop(
                    track = currentTrack,
                    isLibraryLayer = false,
                    modifier = Modifier.fillMaxSize()
                )

                // Modal input barrier: absorbs all taps/gestures outside controls so they never click through to A/B Loop, Sleep Timer, Seekbar, or Queue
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
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    // Dedicated Lyrics Header positioned high at top of viewport (Scaffold already supplies safeDrawing inset)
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
                                color = palette.textPrimary,
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("lyrics_header_title")
                            )
                            AurisMarqueeText(
                                text = currentTrack?.artist ?: "",
                                color = palette.electricCyan,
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
                                    tint = palette.textSecondary,
                                    modifier = Modifier
                                        .size(14.dp)
                                        .rotate(if (showLyricsSyncControls) 180f else 0f)
                                )
                                Text(
                                    text = "Sync",
                                    color = palette.textSecondary,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }

                        // Direct Lyrics Font Size Controls (A- / size / A+) + Close button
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
                                    color = palette.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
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
                                    color = palette.electricCyan,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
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
                                    color = palette.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }

                            IconButton(
                                onClick = { showDedicatedLyricsScreen = false },
                                modifier = Modifier
                                    .size(44.dp)
                                    .aurisGlassPanel(shape = CircleShape)
                                    .testTag("close_lyrics_screen_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Close Lyrics",
                                    tint = palette.textPrimary,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }

                    // Collapsible Auto MMAP Exclusive Sync + Manual Delay Controls Bar (hidden by default)
                    val isAutoSynced = lyricsList.any { it.timeMs >= 0L }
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
                                // Auto Sync status pill
                                Box(
                                    modifier = Modifier
                                        .aurisGlassPanel(
                                            shape = RoundedCornerShape(100.dp),
                                            tintColor = if (isAutoSynced) palette.bitPerfectEmerald else palette.secondarySurface,
                                            tintAlpha = if (isAutoSynced) 0.14f else (if (palette.isDark) 0.62f else 0.72f),
                                            accentColor = if (isAutoSynced) palette.bitPerfectEmerald else palette.electricCyan,
                                            borderColor = if (isAutoSynced) palette.bitPerfectEmerald.copy(alpha = 0.45f) else palette.glassBorder,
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
                                                .background(if (isAutoSynced) palette.bitPerfectEmerald else palette.electricCyan)
                                        )
                                        Text(
                                            text = if (isAutoSynced) "LRC Synced" else "Plain Text",
                                            color = if (isAutoSynced) palette.bitPerfectEmerald else palette.textSecondary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }

                                // Auto MMAP Sync + Manual Delay Stepper Controls
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minHeight = 32.dp)
                                            .aurisGlassPanel(
                                                shape = RoundedCornerShape(100.dp),
                                                tintColor = if (lyricsAutoMmapSyncEnabled) palette.electricCyan else palette.secondarySurface,
                                                tintAlpha = if (lyricsAutoMmapSyncEnabled) 0.16f else (if (palette.isDark) 0.62f else 0.72f),
                                                borderColor = if (lyricsAutoMmapSyncEnabled) palette.electricCyan else palette.glassBorder,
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
                                            color = if (lyricsAutoMmapSyncEnabled) palette.electricCyan else palette.textSecondary,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = PlusJakartaSans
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
                                        Text("-50ms", color = palette.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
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
                                            color = if (lyricsManualOffsetMs == 0L) palette.textSecondary else palette.tubeAmber,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = PlusJakartaSans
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
                                        Text("+50ms", color = palette.textPrimary, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                                    }
                                }
                            }

                            Text(
                                text = "Use Auto MMAP Sync or manual delay (-/+ ms, tap offset to reset) whenever lyrics fall ahead of or behind audio playback due to output latency or buffer size changes.",
                                color = palette.textTertiary,
                                fontSize = 10.sp,
                                lineHeight = 13.5.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    HorizontalDivider(color = palette.glassBorder)
                    Spacer(modifier = Modifier.height(8.dp))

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
                                    color = palette.textSecondary,
                                    fontSize = 14.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                    } else {
                        val baseLyricsSp = lyricsFontSizeSp.coerceIn(12f, 28f)
                        LazyColumn(
                            state = lyricsListState,
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(vertical = 8.dp)
                        ) {
                            itemsIndexed(lyricsList) { index, lyric ->
                                val isCurrent = isAutoSynced && index == activeLyricIndex
                                val textColor = when {
                                    !isAutoSynced -> palette.textPrimary
                                    isCurrent -> palette.textPrimary
                                    index < activeLyricIndex -> palette.textTertiary
                                    else -> palette.textDisabled
                                }
                                val computedSp = if (isCurrent) baseLyricsSp + 4f else baseLyricsSp
                                val fontWeight = when {
                                    isCurrent -> FontWeight.Bold
                                    !isAutoSynced -> FontWeight.Medium
                                    else -> FontWeight.Normal
                                }

                                Text(
                                    text = lyric.text,
                                    color = textColor,
                                    fontSize = computedSp.sp,
                                    fontWeight = fontWeight,
                                    fontFamily = PlusJakartaSans,
                                    textAlign = TextAlign.Center,
                                    lineHeight = (computedSp * 1.52f).sp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (lyric.timeMs >= 0L) {
                                                onSeek(lyric.timeMs)
                                            }
                                        }
                                        .padding(vertical = 3.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrackInfoSheet(
    track: Track,
    signalPath: SignalPathInfo,
    onDismiss: () -> Unit
) {
    val palette = AurisColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.elevatedSurface,
        contentColor = palette.textPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("track_info_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "AUDIO METADATA",
                        color = palette.textPrimary,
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
                        tint = palette.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = palette.glassBorder)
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
                val drInspector = track.dynamicRangeBadgeText?.let { badge ->
                    "$badge (${track.resolvedDynamicRangeSource.label})"
                } ?: "Unavailable"
                MetadataRow("Dynamic Range", drInspector)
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
    val palette = AurisColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = palette.textSecondary,
            fontSize = 12.sp,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.weight(0.38f).padding(end = 8.dp)
        )
        Text(
            text = value,
            color = palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.62f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
private fun NowPlayingTopBar(
    hasLyricsAvailable: Boolean,
    isSpectrumVisualizerEnabled: Boolean,
    isLoopActive: Boolean,
    playbackSpeed: Float,
    hasBookmarkActivity: Boolean,
    sleepTimerRemainingSec: Int?,
    isVolumePopupOpen: Boolean,
    isClippingDetected: Boolean,
    isVolumeAntiClippingGuardEnabled: Boolean,
    analogVolumeFraction: Float,
    isExternalAudioOutputConnected: Boolean,
    isAurisSoundEnabled: Boolean,
    isCompact: Boolean,
    onOpenLyrics: () -> Unit,
    onToggleSpectrumVisualizer: () -> Unit,
    onShowAbLoop: () -> Unit,
    onShowSpeed: () -> Unit,
    onShowBookmarks: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onClearSleepTimer: () -> Unit,
    onToggleVolumePopup: () -> Unit,
    onToggleAurisSound: () -> Unit
) {
    val palette = AurisColors
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 580.dp)
            .padding(bottom = if (isCompact) 4.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(if (isCompact) 2.dp else 4.dp, Alignment.CenterHorizontally),
        verticalArrangement = Arrangement.spacedBy(if (isCompact) 2.dp else 4.dp)
    ) {
        // 1. Lyrics (SVG) — appears cleanly only when the current track has lyrics
        if (hasLyricsAvailable) {
            IconButton(
                onClick = onOpenLyrics,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .size(if (isCompact) 32.dp else 36.dp)
                    .testTag("open_fullscreen_lyrics_button")
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_lyrics_svg),
                    contentDescription = "Lyrics",
                    tint = palette.electricCyan,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // 2. Audio Spectrum Visualizer Toggle (SVG)
        IconButton(
            onClick = onToggleSpectrumVisualizer,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .size(if (isCompact) 32.dp else 36.dp)
                .testTag("now_playing_spectrum_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    painter = painterResource(R.drawable.ic_spectrum_visualizer),
                    contentDescription = "Audio Spectrum Visualizer",
                    tint = if (isSpectrumVisualizerEnabled) palette.electricCyan else palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                if (isSpectrumVisualizerEnabled) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(palette.electricCyan)
                            .align(Alignment.TopEnd)
                    )
                }
            }
        }

        // 3. A/B Playback Loop
        Box(
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .defaultMinSize(minHeight = if (isCompact) 32.dp else 36.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { onShowAbLoop() }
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
                    color = if (isLoopActive) palette.tubeAmber else palette.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "↺",
                    color = if (isLoopActive) palette.tubeAmber else palette.textTertiary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "B",
                    color = if (isLoopActive) palette.tubeAmber else palette.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        // 4. Playback Speed
        Box(
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .defaultMinSize(minHeight = if (isCompact) 32.dp else 36.dp)
                .clip(RoundedCornerShape(10.dp))
                .clickable { onShowSpeed() }
                .padding(horizontal = 6.dp, vertical = 4.dp)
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
                    tint = if (playbackSpeed !in 0.98f..1.02f) palette.electricCyan else palette.textSecondary,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "%.1f×".format(playbackSpeed),
                    color = if (playbackSpeed !in 0.98f..1.02f) palette.electricCyan else palette.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        // 5. Bookmarks
        IconButton(
            onClick = onShowBookmarks,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .size(if (isCompact) 32.dp else 36.dp)
                .testTag("bookmarks_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Default.Bookmark,
                    contentDescription = "Bookmarks",
                    tint = if (hasBookmarkActivity) palette.bitPerfectEmerald else palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
                if (hasBookmarkActivity) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(palette.bitPerfectEmerald)
                            .align(Alignment.TopEnd)
                    )
                }
            }
        }

        // 6. Sleep Timer (Timer icon when off; tapping opens Quick Presets & Custom SleepTimerSheet; displays minutes remaining or Stop icon when active; long-press cancels)
        val remainingMinutes = if (sleepTimerRemainingSec != null && sleepTimerRemainingSec > 0) {
            ((sleepTimerRemainingSec + 59) / 60).coerceAtLeast(1)
        } else {
            null
        }
        val sleepTimerDescription = when {
            sleepTimerRemainingSec == null -> "Sleep Timer"
            sleepTimerRemainingSec == -1 -> "Sleep Timer: Stop after current track"
            else -> "Sleep Timer: ${remainingMinutes}m remaining"
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .defaultMinSize(minWidth = if (isCompact) 32.dp else 36.dp, minHeight = if (isCompact) 32.dp else 36.dp)
                .clip(RoundedCornerShape(10.dp))
                .combinedClickable(
                    onClick = onOpenSleepTimer,
                    onLongClick = onClearSleepTimer
                )
                .padding(horizontal = 4.dp, vertical = 4.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = sleepTimerDescription
                }
                .testTag("sleep_timer_button"),
            contentAlignment = Alignment.Center
        ) {
            when {
                sleepTimerRemainingSec == null -> {
                    Icon(
                        imageVector = Icons.Default.Timer,
                        contentDescription = null,
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                sleepTimerRemainingSec == -1 -> {
                    Icon(
                        imageVector = Icons.Default.StopCircle,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                }
                else -> {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(palette.electricCyan.copy(alpha = 0.14f))
                            .border(0.75.dp, palette.electricCyan.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 5.dp, vertical = 2.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${remainingMinutes}m",
                            color = palette.electricCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            maxLines = 1,
                            modifier = Modifier.testTag("sleep_timer_minutes_text")
                        )
                    }
                }
            }
        }

        // 7. Volume
        IconButton(
            onClick = onToggleVolumePopup,
            modifier = Modifier
                .align(Alignment.CenterVertically)
                .minimumInteractiveComponentSize()
                .size(if (isCompact) 32.dp else 36.dp)
                .testTag("now_playing_volume_button")
        ) {
            Box(contentAlignment = Alignment.Center) {
                val volTint = when {
                    isClippingDetected -> palette.errorRed
                    isVolumePopupOpen -> palette.electricCyan
                    isVolumeAntiClippingGuardEnabled -> palette.bitPerfectEmerald
                    else -> palette.textSecondary
                }
                Icon(
                    imageVector = when {
                        analogVolumeFraction <= 0.001f -> Icons.AutoMirrored.Filled.VolumeMute
                        analogVolumeFraction < 0.5f -> Icons.AutoMirrored.Filled.VolumeDown
                        else -> Icons.AutoMirrored.Filled.VolumeUp
                    },
                    contentDescription = "Volume Control",
                    tint = volTint,
                    modifier = Modifier.size(18.dp)
                )
                if (isClippingDetected || isVolumeAntiClippingGuardEnabled) {
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(if (isClippingDetected) palette.errorRed else palette.bitPerfectEmerald)
                            .align(Alignment.TopEnd)
                    )
                }
            }
        }

        // 8. Auris Sound (appears strictly beside Volume when external audio output is connected)
        if (isExternalAudioOutputConnected) {
            IconButton(
                onClick = onToggleAurisSound,
                modifier = Modifier
                    .align(Alignment.CenterVertically)
                    .minimumInteractiveComponentSize()
                    .size(if (isCompact) 32.dp else 36.dp)
                    .testTag("now_playing_auris_sound_button")
            ) {
                Icon(
                    painter = painterResource(R.drawable.ic_auris_sound),
                    contentDescription = "Auris Sound",
                    tint = if (isAurisSoundEnabled) palette.electricCyan else palette.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun NowPlayingStatusBanner(
    bookmarkPlaybackState: BookmarkPlaybackState,
    onBookmarksClick: () -> Unit
) {
    val palette = AurisColors
    if (!bookmarkPlaybackState.isActive) return
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 580.dp)
            .padding(bottom = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aurisGlassPanel(
                    shape = RoundedCornerShape(12.dp),
                    tintColor = palette.bitPerfectEmerald,
                    tintAlpha = 0.14f,
                    accentColor = palette.bitPerfectEmerald,
                    borderColor = palette.bitPerfectEmerald.copy(alpha = 0.38f),
                    borderWidth = 0.75.dp
                )
                .clickable { onBookmarksClick() }
                .padding(horizontal = 12.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            val curBm = bookmarkPlaybackState.bookmarks.getOrNull(bookmarkPlaybackState.activeIndex)
            Text(
                text = "Bookmark Sequence ${bookmarkPlaybackState.activeIndex + 1}/${bookmarkPlaybackState.bookmarks.size}" +
                    (curBm?.let { ": ${it.name}" } ?: ""),
                color = palette.bitPerfectEmerald,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NowPlayingDspStatusButton(
    activeDspSummary: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = AurisColors
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 32.dp)
            .aurisGlassPanel(
                shape = RoundedCornerShape(100.dp),
                tintColor = palette.secondarySurface,
                tintAlpha = if (palette.isDark) 0.62f else 0.76f,
                borderColor = palette.electricCyan.copy(alpha = 0.36f),
                borderWidth = 0.75.dp
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
            .testTag("now_playing_dsp_status_button"),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(palette.electricCyan)
            )
            Text(
                text = "DSP • $activeDspSummary",
                color = palette.textPrimary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun NowPlayingArtworkCard(
    currentTrack: Track?,
    rawArtworkEnabled: Boolean,
    artworkSizeDp: Dp,
    isCompact: Boolean,
    isSpectrumVisualizerEnabled: Boolean = false,
    spectrumBands: FloatArray = FloatArray(64) { 0f },
    isPlaying: Boolean = false,
    spectrumVisualizerStyle: SpectrumVisualizerStyle = SpectrumVisualizerStyle.REFINED_BARS,
    spectrumVisualizerDamping: SpectrumVisualizerDamping = SpectrumVisualizerDamping.SILK,
    spectrumVisualizerShowPeaks: Boolean = true,
    isSpectrumColorEnabled: Boolean = false,
    onArtworkClick: () -> Unit = {}
) {
    val palette = AurisColors
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    val artStyle = if (my.isActive) my.config.artwork.nowPlaying else null
    val effectiveArtSize = if (artStyle != null) {
        (artworkSizeDp * artStyle.sizeScale.coerceIn(0.70f, 1.18f)).coerceAtLeast(96.dp)
    } else {
        artworkSizeDp
    }
    val artShape = artStyle?.toComposeShape() ?: RoundedCornerShape(if (isCompact) 10.dp else 12.dp)
    val artElevation = artStyle?.shadowElevationDp?.coerceIn(0f, 28f)?.dp ?: if (isCompact) 12.dp else 22.dp
    val artContainerBg = if (artStyle != null) {
        artStyle.containerBgArgb?.let { Color(it) } ?: scheme.surfaceContainerHigh
    } else {
        palette.pitchBlack
    }
    val artInnerPad = if (artStyle != null && !artStyle.edgeToEdge) {
        artStyle.paddingDp.coerceIn(0f, 20f).dp
    } else {
        0.dp
    }
    val artContentScale = artStyle?.toContentScale() ?: ContentScale.Fit
    val artworkOpacity by animateFloatAsState(
        targetValue = if (isSpectrumVisualizerEnabled) {
            if (palette.isDark) 0.24f else 0.20f
        } else {
            1f
        },
        label = "artwork_visualizer_opacity"
    )
    Box(
        modifier = Modifier
            .size(effectiveArtSize)
            .aspectRatio(1f)
            .shadow(
                elevation = artElevation,
                shape = artShape,
                spotColor = if (my.isActive) scheme.primary.copy(alpha = 0.22f) else palette.electricCyan.copy(alpha = 0.18f)
            )
            .clip(artShape)
            .background(artContainerBg)
            .let { m ->
                if (my.isActive) {
                    m.border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.55f), artShape)
                } else {
                    m.border(1.dp, palette.glassBorder, artShape)
                }
            }
            .padding(artInnerPad)
            .testTag("now_playing_album_art"),
        contentAlignment = Alignment.Center
    ) {
        AurisArtworkImage(
            artworkUri = currentTrack?.artworkUri,
            artworkDrawable = currentTrack?.artworkDrawable,
            track = currentTrack,
            targetSizePx = 1080,
            rawArtworkEnabled = rawArtworkEnabled,
            contentDescription = currentTrack?.title ?: "Cover Art",
            contentScale = artContentScale,
            modifier = Modifier
                .fillMaxSize()
                .let { m -> if (artInnerPad > 0.dp) m.clip(artShape) else m }
                .alpha(artworkOpacity),
            placeholder = {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.radialGradient(
                                colors = listOf(palette.interactiveSurface, palette.darkBackground)
                            )
                        )
                        .testTag("now_playing_artwork_placeholder"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = "Open Navigation",
                        tint = palette.electricCyan,
                        modifier = Modifier.size(if (isCompact) 44.dp else 72.dp)
                    )
                }
            }
        )

        if (isSpectrumVisualizerEnabled) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        palette.elevatedSurface.copy(alpha = if (palette.isDark) 0.42f else 0.56f)
                    )
            )
        }

        AnimatedVisibility(
            visible = isSpectrumVisualizerEnabled,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.fillMaxSize()
        ) {
            NowPlayingSpectrumVisualizer(
                spectrumBands = spectrumBands,
                isPlaying = isPlaying,
                style = spectrumVisualizerStyle,
                damping = spectrumVisualizerDamping,
                showPeaks = spectrumVisualizerShowPeaks,
                showColor = isSpectrumColorEnabled,
                isCompact = isCompact,
                modifier = Modifier.fillMaxSize()
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    onClickLabel = "Open navigation",
                    onClick = onArtworkClick
                )
                .testTag("now_playing_artwork_nav_trigger")
        )
    }
}

@Composable
private fun NowPlayingMetadataSection(
    currentTrack: Track?,
    isCompact: Boolean,
    onShowTrackInfo: () -> Unit
) {
    val palette = AurisColors
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 580.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AurisMarqueeText(
            text = currentTrack?.title ?: "No Active Track",
            color = if (my.isActive) scheme.onSurface else palette.textPrimary,
            fontSize = if (isCompact) 19.sp else 24.sp,
            fontWeight = FontWeight.Bold,
            typographyRole = TypographyRole.TRACK_TITLES,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("now_playing_title")
        )

        Spacer(modifier = Modifier.height(if (isCompact) 2.dp else 4.dp))

        AurisMarqueeText(
            text = if (currentTrack != null) {
                "${currentTrack.artist} • ${currentTrack.album}"
            } else {
                "Auris Audio Engine • Idle"
            },
            color = if (my.isActive) scheme.onSurfaceVariant else palette.textSecondary,
            fontSize = if (isCompact) 11.5.sp else 13.sp,
            fontWeight = FontWeight.Normal,
            typographyRole = TypographyRole.ARTIST_NAMES,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("now_playing_artist")
        )

        Spacer(modifier = Modifier.height(if (isCompact) 4.dp else 7.dp))

        val metadataPillText = if (currentTrack != null) {
            listOfNotNull(
                currentTrack.format,
                "${currentTrack.sampleRateFormatted} / ${currentTrack.bitDepthFormatted}",
                currentTrack.dynamicRangeBadgeText
            ).joinToString(" • ")
        } else {
            "Auris Audio Engine • Ready"
        }

        if (my.isActive) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(scheme.secondaryContainer)
                    .clickable { onShowTrackInfo() }
                    .padding(horizontal = 12.dp, vertical = 4.dp)
            ) {
                Text(
                    text = metadataPillText,
                    color = scheme.onSecondaryContainer,
                    fontSize = if (isCompact) 9.sp else 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = my.fontFamilyFor(TypographyRole.METADATA),
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("now_playing_quality_pill")
                )
            }
        } else {
            GlassmorphicPill(
                tintAlpha = 0.56f,
                modifier = Modifier.clickable { onShowTrackInfo() }
            ) {
                Text(
                    text = metadataPillText,
                    color = palette.electricCyan,
                    fontSize = if (isCompact) 9.sp else 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                        .testTag("now_playing_quality_pill")
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NowPlayingOpenTransportDeck(
    trackKey: Long?,
    currentTrack: Track? = null,
    isPlaying: Boolean,
    positionMs: Long,
    durationMs: Long,
    repeatMode: PlaybackRepeatMode,
    isShuffle: Boolean,
    isLoopActive: Boolean,
    loopStartMs: Long?,
    loopEndMs: Long?,
    isCompact: Boolean,
    onSeek: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onSkipPrevious: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    onCycleRepeatMode: () -> Unit,
    onSetLoopA: (Long) -> Unit,
    onSetLoopB: (Long) -> Unit,
    onClearLoop: () -> Unit
) {
    val palette = AurisColors
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    var isDraggingSeekSlider by remember { mutableStateOf(false) }
    var dragProgress by remember { mutableFloatStateOf(0f) }

    val safeDuration = durationMs.coerceAtLeast(1L)
    val rawProgress = (positionMs.toFloat() / safeDuration).coerceIn(0f, 1f)
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var scrubPrecisionLabel by remember { mutableStateOf("1:1 SCRUB") }
    var scrubDeltaMs by remember { mutableStateOf(0L) }
    var pendingSeekTargetMs by remember(trackKey) { mutableStateOf<Long?>(null) }

    LaunchedEffect(positionMs) {
        val pending = pendingSeekTargetMs
        if (pending != null && abs(positionMs - pending) <= 1500L) {
            pendingSeekTargetMs = null
        }
    }
    LaunchedEffect(pendingSeekTargetMs) {
        if (pendingSeekTargetMs != null) {
            kotlinx.coroutines.delay(500L)
            pendingSeekTargetMs = null
        }
    }

    val targetProgress = when {
        isDraggingSeekSlider -> dragProgress
        pendingSeekTargetMs != null -> ((pendingSeekTargetMs ?: positionMs).toFloat() / safeDuration).coerceIn(0f, 1f)
        else -> rawProgress
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = if (isDraggingSeekSlider) {
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
        },
        label = "seekBarProgress"
    )

    val displayMs = when {
        isDraggingSeekSlider -> (dragProgress * safeDuration).toLong()
        pendingSeekTargetMs != null -> pendingSeekTargetMs ?: positionMs
        else -> positionMs
    }

    // Minimal, open, borderless transport deck floating directly over the blurred ambient artwork
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .widthIn(max = 560.dp)
            .padding(horizontal = if (isCompact) 2.dp else 6.dp, vertical = if (isCompact) 2.dp else 4.dp)
            .testTag("playback_controls_container"),
        verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 10.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (my.isActive) {
                MaterialYouPlaybackSeekBar(
                    config = my.config.progressBar,
                    currentTrack = currentTrack,
                    isPlaying = isPlaying,
                    animatedProgress = animatedProgress,
                    safeDuration = safeDuration,
                    positionMs = positionMs,
                    isDraggingSeekSlider = isDraggingSeekSlider,
                    isLoopActive = isLoopActive,
                    loopStartMs = loopStartMs,
                    loopEndMs = loopEndMs,
                    isCompact = isCompact,
                    scrubPrecisionLabel = scrubPrecisionLabel,
                    onDragStart = { progress, precision, delta ->
                        isDraggingSeekSlider = true
                        dragProgress = progress
                        scrubPrecisionLabel = precision
                        scrubDeltaMs = delta
                    },
                    onDragMove = { progress, precision, delta ->
                        dragProgress = progress
                        scrubPrecisionLabel = precision
                        scrubDeltaMs = delta
                    },
                    onDragEnd = { targetMs ->
                        isDraggingSeekSlider = false
                        pendingSeekTargetMs = targetMs
                        onSeek(targetMs)
                    },
                    onTapSeek = { targetMs ->
                        pendingSeekTargetMs = targetMs
                        onSeek(targetMs)
                    },
                    onJumpToLoopPoint = { jumpMs ->
                        pendingSeekTargetMs = jumpMs
                        onSeek(jumpMs)
                    }
                )
            } else {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isCompact) 40.dp else 48.dp)
            ) {
                val availableWidth = maxWidth
                val widthPx = with(density) { availableWidth.toPx().coerceAtLeast(1f) }
                val trackHeightDp by animateDpAsState(
                    targetValue = if (isDraggingSeekSlider) 7.dp else 4.dp,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "seekTrackHeight"
                )
                val thumbHeightDp by animateDpAsState(
                    targetValue = if (isDraggingSeekSlider) 26.dp else 18.dp,
                    animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                    label = "seekThumbHeight"
                )
                val thumbWidthDp by animateDpAsState(
                    targetValue = if (isDraggingSeekSlider) 6.dp else 4.5.dp,
                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                    label = "seekThumbWidth"
                )
                val fineBand1Px = with(density) { 48.dp.toPx() }
                val fineBand2Px = with(density) { 96.dp.toPx() }

                val loopAFrac = if (isLoopActive && loopStartMs != null && safeDuration > 0) {
                    (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
                } else null
                val loopBFrac = if (isLoopActive && loopEndMs != null && safeDuration > 0) {
                    (loopEndMs.toFloat() / safeDuration).coerceIn(0f, 1f)
                } else null

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = if (isCompact) 40.dp else 48.dp)
                        .align(Alignment.Center)
                        .semantics {
                            progressBarRangeInfo = ProgressBarRangeInfo(animatedProgress, 0f..1f)
                            setProgress { target ->
                                val clamped = target.coerceIn(0f, 1f)
                                val newPos = (clamped * safeDuration).toLong().coerceIn(0L, safeDuration)
                                pendingSeekTargetMs = newPos
                                onSeek(newPos)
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

                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        if (lockedScrub) {
                                            val newPos = (latestProgress * safeDuration).toLong().coerceIn(0L, safeDuration)
                                            isDraggingSeekSlider = false
                                            pendingSeekTargetMs = newPos
                                            onSeek(newPos)
                                        } else {
                                            val tapPos = (downProgress * safeDuration).toLong().coerceIn(0L, safeDuration)
                                            pendingSeekTargetMs = tapPos
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onSeek(tapPos)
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
                                            isDraggingSeekSlider = true
                                            dragProgress = latestProgress
                                            scrubPrecisionLabel = "1:1 SCRUB"
                                            scrubDeltaMs = (latestProgress * safeDuration).toLong() - positionMs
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
                                        if (nextLabel != scrubPrecisionLabel) {
                                            scrubPrecisionLabel = nextLabel
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        }
                                        latestProgress = (latestProgress + (delta.x / widthPx) * sensitivity).coerceIn(0f, 1f)
                                        dragProgress = latestProgress
                                        scrubDeltaMs = (latestProgress * safeDuration).toLong() - positionMs
                                        change.consume()
                                    }
                                }
                                if (lockedScrub && isDraggingSeekSlider) {
                                    isDraggingSeekSlider = false
                                }
                            }
                        }
                        .testTag("playback_scrubber"),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(26.dp)
                    ) {
                        val trackH = trackHeightDp.toPx()
                        val centerY = size.height / 2f
                        val topY = centerY - trackH / 2f

                        drawRoundRect(
                            color = palette.interactiveSurface.copy(alpha = 0.72f),
                            topLeft = Offset(0f, topY),
                            size = Size(size.width, trackH),
                            cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                        )

                        val tickCount = 24
                        val tickMajorColor = if (palette.isDark) Color(0x45FFFFFF) else Color(0x400F172A)
                        val tickMinorColor = if (palette.isDark) Color(0x20FFFFFF) else Color(0x1E0F172A)
                        for (i in 1 until tickCount) {
                            val tx = (i / tickCount.toFloat()) * size.width
                            val isMajor = i % 6 == 0
                            val tickHalf = if (isMajor) 4.5.dp.toPx() else 2.2.dp.toPx()
                            drawLine(
                                color = if (isMajor) tickMajorColor else tickMinorColor,
                                start = Offset(tx, centerY - tickHalf),
                                end = Offset(tx, centerY + tickHalf),
                                strokeWidth = 1.dp.toPx()
                            )
                        }

                        if (loopAFrac != null && loopBFrac != null && loopBFrac > loopAFrac) {
                            val startX = loopAFrac * size.width
                            val endX = loopBFrac * size.width
                            drawRoundRect(
                                color = palette.electricCyan.copy(alpha = 0.30f),
                                topLeft = Offset(startX, topY - 1.5.dp.toPx()),
                                size = Size((endX - startX).coerceAtLeast(2f), trackH + 3.dp.toPx()),
                                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                            )
                        }

                        val activeW = (animatedProgress * size.width).coerceAtLeast(0f)
                        if (activeW > 0f) {
                            if (isDraggingSeekSlider) {
                                drawRoundRect(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(palette.electricCyan.copy(alpha = 0.25f), palette.bitPerfectEmerald.copy(alpha = 0.28f)),
                                        startX = 0f,
                                        endX = size.width
                                    ),
                                    topLeft = Offset(0f, topY - 2.5.dp.toPx()),
                                    size = Size(activeW, trackH + 5.dp.toPx()),
                                    cornerRadius = CornerRadius((trackH + 5.dp.toPx()) / 2f, (trackH + 5.dp.toPx()) / 2f)
                                )
                            }
                            drawRoundRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(palette.electricCyan, palette.bitPerfectEmerald),
                                    startX = 0f,
                                    endX = size.width
                                ),
                                topLeft = Offset(0f, topY),
                                size = Size(activeW, trackH),
                                cornerRadius = CornerRadius(trackH / 2f, trackH / 2f)
                            )
                        }
                    }

                    val thumbW = with(density) { thumbWidthDp.toPx() }
                    val thumbX = ((animatedProgress * widthPx) - thumbW / 2f)
                        .coerceIn(0f, (widthPx - thumbW).coerceAtLeast(0f))
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(thumbX.roundToInt(), 0) }
                            .width(thumbWidthDp)
                            .height(thumbHeightDp)
                            .shadow(if (isDraggingSeekSlider) 12.dp else 8.dp, RoundedCornerShape(3.dp), spotColor = palette.electricCyan)
                            .clip(RoundedCornerShape(3.dp))
                            .background(if (palette.isDark) Color.White else palette.textPrimary)
                            .border(1.2.dp, palette.electricCyan, RoundedCornerShape(3.dp))
                    )
                }

                if (loopStartMs != null && safeDuration > 0) {
                    val fractionA = (loopStartMs.toFloat() / safeDuration).coerceIn(0f, 1f)
                    val offsetA = ((availableWidth - 24.dp) * fractionA).coerceAtLeast(0.dp)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = offsetA)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isLoopActive) palette.electricCyan else palette.textSecondary)
                            .border(0.5.dp, palette.pitchBlack, RoundedCornerShape(4.dp))
                            .clickable {
                                pendingSeekTargetMs = loopStartMs
                                onSeek(loopStartMs)
                            }
                            .padding(horizontal = 4.dp, vertical = 1.dp)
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

                if (loopEndMs != null && safeDuration > 0) {
                    val fractionB = (loopEndMs.toFloat() / safeDuration).coerceIn(0f, 1f)
                    val offsetB = ((availableWidth - 24.dp) * fractionB).coerceAtLeast(0.dp)
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(start = offsetB)
                            .clip(RoundedCornerShape(4.dp))
                            .background(if (isLoopActive) palette.electricCyan else palette.textSecondary)
                            .border(0.5.dp, palette.pitchBlack, RoundedCornerShape(4.dp))
                            .clickable {
                                val jumpTarget = loopStartMs ?: (loopEndMs - 1000L).coerceAtLeast(0L)
                                pendingSeekTargetMs = jumpTarget
                                onSeek(jumpTarget)
                            }
                            .padding(horizontal = 4.dp, vertical = 1.dp)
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

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = formatDuration(displayMs),
                    color = if (isDraggingSeekSlider) (if (my.isActive) scheme.primary else palette.electricCyan) else palette.textSecondary,
                    fontSize = 11.5.sp,
                    fontFamily = if (my.isActive) my.fontFamilyFor(TypographyRole.METADATA) else PlusJakartaSans,
                    fontWeight = if (isDraggingSeekSlider) FontWeight.Bold else FontWeight.Medium
                )

                AnimatedVisibility(
                    visible = isDraggingSeekSlider,
                    enter = fadeIn() + scaleIn(initialScale = 0.9f),
                    exit = fadeOut() + scaleOut(targetScale = 0.9f)
                ) {
                    val sign = if (scrubDeltaMs >= 0L) "+" else "-"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(palette.electricCyan.copy(alpha = 0.16f))
                            .border(0.75.dp, palette.electricCyan.copy(alpha = 0.45f), RoundedCornerShape(100.dp))
                            .padding(horizontal = 10.dp, vertical = 2.dp)
                            .testTag("scrub_hud_pill")
                    ) {
                        Text(
                            text = "$scrubPrecisionLabel • $sign${formatDuration(abs(scrubDeltaMs))}",
                            color = palette.electricCyan,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                if (!isDraggingSeekSlider && isLoopActive && loopStartMs != null && loopEndMs != null && loopEndMs > loopStartMs) {
                    val durSec = (loopEndMs - loopStartMs) / 1000.0
                    Text(
                        text = "A/B: %.3fs".format(durSec),
                        color = palette.electricCyan,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Text(
                    text = "-${formatDuration((safeDuration - displayMs).coerceAtLeast(0L))}",
                    color = palette.textTertiary,
                    fontSize = 11.5.sp,
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Normal
                )
            }

            if (isLoopActive || loopStartMs != null || loopEndMs != null) {
                Spacer(modifier = Modifier.height(2.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .aurisGlassPanel(
                                shape = RoundedCornerShape(100.dp),
                                tintColor = palette.secondarySurface,
                                tintAlpha = if (palette.isDark) 0.64f else 0.74f,
                                borderWidth = 0.75.dp
                            )
                            .clickable { onSetLoopA(displayMs) }
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (loopStartMs != null) "A: ${TrackBookmark.formatMsPrecision(loopStartMs)}" else "Set A Here",
                            color = if (loopStartMs != null) palette.electricCyan else palette.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    Box(
                        modifier = Modifier
                            .aurisGlassPanel(
                                shape = RoundedCornerShape(100.dp),
                                tintColor = palette.secondarySurface,
                                tintAlpha = if (palette.isDark) 0.64f else 0.74f,
                                borderWidth = 0.75.dp
                            )
                            .clickable { onSetLoopB(displayMs) }
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (loopEndMs != null) "B: ${TrackBookmark.formatMsPrecision(loopEndMs)}" else "Set B Here",
                            color = if (loopEndMs != null) palette.electricCyan else palette.textSecondary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    Box(
                        modifier = Modifier
                            .aurisGlassPanel(
                                shape = RoundedCornerShape(100.dp),
                                tintColor = palette.secondarySurface,
                                tintAlpha = if (palette.isDark) 0.64f else 0.74f,
                                borderWidth = 0.75.dp
                            )
                            .clickable { onClearLoop() }
                            .padding(horizontal = 10.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = "Clear Loop",
                            color = palette.textTertiary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Normal,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }
        }

        // Open, unboxed transport controls floating smoothly on the ambient glass canvas
        val compCfg = if (my.isActive) my.config.components else null
        val playBtnSize = if (compCfg != null) {
            (compCfg.playButtonSizeDp * if (isCompact) 0.88f else 1f).coerceIn(50.dp.value, 78.dp.value).dp
        } else {
            if (isCompact) 56.dp else 66.dp
        }
        val skipIconSize = if (compCfg != null) {
            (compCfg.transportIconSizeDp * if (isCompact) 0.90f else 1f).coerceIn(20f, 36f).dp
        } else {
            if (isCompact) 28.dp else 32.dp
        }
        val modeIconSize = if (compCfg != null) {
            (compCfg.transportIconSizeDp * 0.72f).coerceIn(18f, 26f).dp
        } else {
            if (isCompact) 20.dp else 23.dp
        }
        val activeTransportTint = compCfg?.customTransportActiveArgb?.let { Color(it) }
            ?: if (my.isActive) scheme.primary else palette.electricCyan
        val inactiveTransportTint = compCfg?.customTransportInactiveArgb?.let { Color(it) }
            ?: if (my.isActive) scheme.onSurfaceVariant else palette.textDisabled
        val primaryIconTint = compCfg?.customTransportActiveArgb?.let { Color(it) }
            ?: if (my.isActive) scheme.onSurface else palette.textPrimary

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = if (compCfg != null && compCfg.transportSpacingDp > 0f) {
                Arrangement.spacedBy(compCfg.transportSpacingDp.coerceIn(2f, 18f).dp, Alignment.CenterHorizontally)
            } else {
                Arrangement.SpaceBetween
            },
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onToggleShuffle,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("shuffle_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Shuffle,
                    contentDescription = "Shuffle",
                    tint = if (isShuffle) activeTransportTint else inactiveTransportTint,
                    modifier = Modifier.size(modeIconSize)
                )
            }

            IconButton(
                onClick = onSkipPrevious,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .testTag("previous_button")
            ) {
                Icon(
                    imageVector = Icons.Default.SkipPrevious,
                    contentDescription = "Previous Track",
                    tint = primaryIconTint,
                    modifier = Modifier.size(skipIconSize)
                )
            }

            if (compCfg != null) {
                val playShape = compCfg.playButtonShape.toComposeShape()
                val customPlayBg = compCfg.customTransportActiveArgb?.let { Color(it) }
                val playBg = when (compCfg.transportStyle) {
                    MaterialYouTransportStyle.FILLED -> customPlayBg ?: scheme.primary
                    MaterialYouTransportStyle.TONAL -> customPlayBg?.copy(alpha = 0.22f) ?: scheme.primaryContainer
                    MaterialYouTransportStyle.OUTLINED -> Color.Transparent
                    MaterialYouTransportStyle.MINIMAL -> scheme.surfaceContainerHigh.copy(alpha = 0.45f)
                }
                val playFg = when (compCfg.transportStyle) {
                    MaterialYouTransportStyle.FILLED -> ensureContrastForeground(playBg)
                    MaterialYouTransportStyle.TONAL -> customPlayBg ?: scheme.onPrimaryContainer
                    MaterialYouTransportStyle.OUTLINED, MaterialYouTransportStyle.MINIMAL -> customPlayBg ?: scheme.primary
                }
                val playElev = when (compCfg.transportStyle) {
                    MaterialYouTransportStyle.FILLED -> 8.dp
                    MaterialYouTransportStyle.TONAL -> 2.dp
                    else -> 0.dp
                }
                Box(
                    modifier = Modifier
                        .size(playBtnSize)
                        .let { m -> if (playElev > 0.dp) m.shadow(playElev, playShape) else m }
                        .clip(playShape)
                        .background(playBg)
                        .let { m ->
                            if (compCfg.transportStyle == MaterialYouTransportStyle.OUTLINED) {
                                m.border(1.5.dp, customPlayBg ?: scheme.primary, playShape)
                            } else m
                        }
                        .clickable { onTogglePlayPause() }
                        .testTag("play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = playFg,
                        modifier = Modifier.size(if (isCompact) 28.dp else 34.dp)
                    )
                }
            } else {
                val playButtonBrush = remember(palette.isDark) {
                    Brush.horizontalGradient(if (palette.isDark) AuroraColors else MistySlateColors)
                }
                Box(
                    modifier = Modifier
                        .size(playBtnSize)
                        .shadow(
                            elevation = 14.dp,
                            shape = CircleShape,
                            ambientColor = if (palette.isDark) Color.Black.copy(alpha = 0.55f) else Color(0xFF334155).copy(alpha = 0.25f),
                            spotColor = if (palette.isDark) Color.Black.copy(alpha = 0.55f) else Color(0xFF334155).copy(alpha = 0.30f)
                        )
                        .clip(CircleShape)
                        .background(playButtonBrush)
                        .clickable { onTogglePlayPause() }
                        .testTag("play_pause_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = palette.accentOnPrimary,
                        modifier = Modifier.size(if (isCompact) 28.dp else 34.dp)
                    )
                }
            }

            IconButton(
                onClick = onSkipNext,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(48.dp)
                    .testTag("next_button")
            ) {
                Icon(
                    imageVector = Icons.Default.SkipNext,
                    contentDescription = "Next Track",
                    tint = primaryIconTint,
                    modifier = Modifier.size(skipIconSize)
                )
            }

            IconButton(
                onClick = onCycleRepeatMode,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("repeat_mode_button")
            ) {
                Box(contentAlignment = Alignment.Center) {
                    when (repeatMode) {
                        PlaybackRepeatMode.REPEAT_ALL -> {
                            Icon(
                                imageVector = Icons.Default.Repeat,
                                contentDescription = "Repeat All",
                                tint = activeTransportTint,
                                modifier = Modifier.size(modeIconSize)
                            )
                        }
                        PlaybackRepeatMode.REPEAT_ONE -> {
                            Icon(
                                imageVector = Icons.Default.RepeatOne,
                                contentDescription = "Repeat Once",
                                tint = activeTransportTint,
                                modifier = Modifier.size(modeIconSize)
                            )
                        }
                        PlaybackRepeatMode.PLAY_THEN_STOP -> {
                            Icon(
                                imageVector = Icons.Default.StopCircle,
                                contentDescription = "Play Then Stop",
                                tint = palette.tubeAmber,
                                modifier = Modifier.size(modeIconSize)
                            )
                        }
                        PlaybackRepeatMode.REPEAT_OFF -> {
                            Icon(
                                imageVector = Icons.Default.Repeat,
                                contentDescription = "Repeat Off",
                                tint = inactiveTransportTint,
                                modifier = Modifier.size(modeIconSize)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingVolumePopup(
    analogVolumeFraction: Float,
    analogVolumeDb: Float,
    volumeLabel: String,
    isClippingDetected: Boolean,
    isVolumeAntiClippingGuardEnabled: Boolean,
    availableHeight: Dp,
    isCompact: Boolean,
    onSetAnalogVolume: (Float) -> Unit,
    onToggleVolumeAntiClippingGuard: (Boolean) -> Unit,
    onLockUnityVolume: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = AurisColors
    val currentVolume by androidx.compose.runtime.rememberUpdatedState(analogVolumeFraction)
    val onSetVolumeCallback by androidx.compose.runtime.rememberUpdatedState(onSetAnalogVolume)

    val isTightHeight = availableHeight < 430.dp
    val topOffset = if (isTightHeight || isCompact) 42.dp else 54.dp
    val trackHeight = if (isTightHeight) {
        (availableHeight - 154.dp).coerceIn(104.dp, 180.dp)
    } else {
        (availableHeight * 0.34f).coerceIn(160.dp, 240.dp)
    }

    val accentColor = when {
        isClippingDetected -> palette.errorRed
        analogVolumeFraction >= 0.99f -> palette.bitPerfectEmerald
        else -> palette.electricCyan
    }
    val borderColor = if (isClippingDetected) palette.errorRed else palette.glassBorder
    val panelTint = if (isClippingDetected) palette.errorRed else palette.elevatedSurface
    val panelTintAlpha = if (isClippingDetected) 0.24f else if (palette.isDark) 0.84f else 0.88f

    Box(modifier = Modifier.fillMaxSize()) {
        // Outside-tap dismissal scrim
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
                .testTag("volume_popup_scrim")
        )

        GlassmorphicSurface(
            shape = RoundedCornerShape(24.dp),
            tintColor = panelTint,
            tintAlpha = panelTintAlpha,
            accentGlowColor = if (isClippingDetected) palette.errorRed else palette.electricCyan,
            borderColor = borderColor,
            borderWidth = if (isClippingDetected) 1.5.dp else 1.dp,
            shadowElevation = 16.dp,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = topOffset, end = if (isCompact) 8.dp else 14.dp)
                .width(if (isTightHeight) 66.dp else 72.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        down.consume()
                    }
                }
                .testTag("volume_popup_panel")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = if (isTightHeight) 8.dp else 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(if (isTightHeight) 6.dp else 8.dp)
            ) {
                val readout = when {
                    isClippingDetected -> "CLIP"
                    analogVolumeFraction <= 0.001f -> "MUTE"
                    analogVolumeFraction >= 0.995f -> "0.0dB"
                    else -> "%+.0fdB".format(analogVolumeDb)
                }
                Text(
                    text = readout,
                    color = accentColor,
                    fontSize = if (isTightHeight) 9.sp else 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Clip
                )

                // Side-by-side Vertical Audio Routing Label + Vertical Slider (Up = Increase, Down = Decrease)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = volumeLabel.uppercase(),
                            color = if (isClippingDetected) palette.errorRed else palette.textSecondary,
                            fontSize = if (isTightHeight) 7.5.sp else 8.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 0.8.sp,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .layout { measurable, constraints ->
                                    val swapped = Constraints(
                                        minWidth = 0,
                                        maxWidth = constraints.maxHeight,
                                        minHeight = 0,
                                        maxHeight = constraints.maxWidth
                                    )
                                    val placeable = measurable.measure(swapped)
                                    layout(placeable.height, placeable.width) {
                                        placeable.place(
                                            x = (placeable.height - placeable.width) / 2,
                                            y = (placeable.width - placeable.height) / 2
                                        )
                                    }
                                }
                                .rotate(-90f)
                                .testTag("volume_popup_routing_text")
                        )
                    }

                    Spacer(modifier = Modifier.width(4.dp))

                    val clampedFraction = analogVolumeFraction.coerceIn(0f, 1f)
                    val density = LocalDensity.current
                    val verticalPadPx = with(density) { 10.dp.toPx() }
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .width(34.dp)
                            .semantics {
                                progressBarRangeInfo = ProgressBarRangeInfo(clampedFraction, 0f..1f)
                                setProgress { value ->
                                    onSetVolumeCallback(value.coerceIn(0f, 1f))
                                    true
                                }
                            }
                            .pointerInput(Unit) {
                                awaitPointerEventScope {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        if (event.type == PointerEventType.Scroll) {
                                            val dy = event.changes.firstOrNull()?.scrollDelta?.y ?: 0f
                                            if (dy != 0f) {
                                                // Scroll up (negative dy) increases volume; scroll down decreases
                                                val next = (currentVolume - dy * 0.05f).coerceIn(0f, 1f)
                                                onSetVolumeCallback(next)
                                            }
                                            event.changes.forEach { it.consume() }
                                        }
                                    }
                                }
                            }
                            .pointerInput(verticalPadPx) {
                                awaitEachGesture {
                                    val first = awaitFirstDown(requireUnconsumed = false)
                                    val usableH = (size.height.toFloat() - verticalPadPx * 2f).coerceAtLeast(1f)
                                    val initialFraction = (1f - ((first.position.y - verticalPadPx) / usableH)).coerceIn(0f, 1f)
                                    onSetVolumeCallback(initialFraction)
                                    first.consume()
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val active = event.changes.firstOrNull { it.pressed }
                                        if (active != null) {
                                            val nextFraction = (1f - ((active.position.y - verticalPadPx) / usableH)).coerceIn(0f, 1f)
                                            onSetVolumeCallback(nextFraction)
                                            active.consume()
                                        } else {
                                            break
                                        }
                                    }
                                }
                            }
                            .testTag("analog_volume_slider"),
                        contentAlignment = Alignment.Center
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val trackWidth = 6.dp.toPx()
                            val centerX = size.width / 2f
                            val verticalPad = 10.dp.toPx()
                            val usableHeight = (size.height - verticalPad * 2f).coerceAtLeast(1f)
                            val topY = verticalPad
                            val bottomY = topY + usableHeight

                            // Unfilled track
                            drawRoundRect(
                                color = if (isClippingDetected) {
                                    palette.errorRed.copy(alpha = 0.25f)
                                } else {
                                    palette.interactiveSurface.copy(alpha = 0.72f)
                                },
                                topLeft = Offset(centerX - trackWidth / 2f, topY),
                                size = Size(trackWidth, usableHeight),
                                cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                            )

                            // Detents along vertical scale
                            val steps = 8
                            val detentUnlit = if (palette.isDark) Color(0x38FFFFFF) else Color(0x380F172A)
                            for (i in 0..steps) {
                                val stepFrac = i / steps.toFloat()
                                val ty = bottomY - stepFrac * usableHeight
                                val lit = stepFrac <= clampedFraction + 0.005f
                                drawLine(
                                    color = if (lit) accentColor.copy(alpha = 0.85f) else detentUnlit,
                                    start = Offset(centerX - trackWidth / 2f - 6.dp.toPx(), ty),
                                    end = Offset(centerX - trackWidth / 2f - 2.dp.toPx(), ty),
                                    strokeWidth = 1.2.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }

                            // Active volume fill from bottom upward
                            val fillHeight = (clampedFraction * usableHeight).coerceAtLeast(0f)
                            val thumbY = bottomY - fillHeight
                            if (fillHeight > 0f) {
                                drawRoundRect(
                                    color = accentColor,
                                    topLeft = Offset(centerX - trackWidth / 2f, thumbY),
                                    size = Size(trackWidth, fillHeight),
                                    cornerRadius = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                                )
                            }

                            // Horizontal studio fader cap thumb
                            val thumbW = 20.dp.toPx()
                            val thumbH = 12.dp.toPx()
                            drawRoundRect(
                                color = palette.secondarySurface,
                                topLeft = Offset(centerX - thumbW / 2f, thumbY - thumbH / 2f),
                                size = Size(thumbW, thumbH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                            )
                            drawRoundRect(
                                color = accentColor,
                                topLeft = Offset(centerX - thumbW / 2f, thumbY - thumbH / 2f),
                                size = Size(thumbW, thumbH),
                                cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.4.dp.toPx())
                            )
                            drawLine(
                                color = accentColor,
                                start = Offset(centerX - thumbW / 2f + 4.dp.toPx(), thumbY),
                                end = Offset(centerX + thumbW / 2f - 4.dp.toPx(), thumbY),
                                strokeWidth = 1.6.dp.toPx(),
                                cap = StrokeCap.Round
                            )
                        }
                    }
                }

                if (volumeLabel.contains("USB", ignoreCase = true) && analogVolumeFraction < 0.995f) {
                    Box(
                        modifier = Modifier
                            .aurisGlassPanel(
                                shape = RoundedCornerShape(100.dp),
                                tintColor = if (isClippingDetected) palette.errorRed else palette.bitPerfectEmerald,
                                tintAlpha = 0.14f,
                                accentColor = if (isClippingDetected) palette.errorRed else palette.bitPerfectEmerald,
                                borderColor = (if (isClippingDetected) palette.errorRed else palette.bitPerfectEmerald).copy(alpha = 0.6f),
                                borderWidth = 0.75.dp
                            )
                            .clickable { onLockUnityVolume() }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("usb_unity_lock_button")
                    ) {
                        Text(
                            text = "0dB",
                            color = if (isClippingDetected) palette.errorRed else palette.bitPerfectEmerald,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                // Pure SVG Anti-Clipping Guard toggle button (no text label)
                val guardTint = when {
                    isClippingDetected -> palette.errorRed
                    isVolumeAntiClippingGuardEnabled -> palette.bitPerfectEmerald
                    else -> palette.textSecondary
                }
                val guardBorder = when {
                    isClippingDetected -> palette.errorRed.copy(alpha = 0.75f)
                    isVolumeAntiClippingGuardEnabled -> palette.bitPerfectEmerald.copy(alpha = 0.7f)
                    else -> palette.glassBorder
                }
                val guardBgAlpha = when {
                    isClippingDetected || isVolumeAntiClippingGuardEnabled -> 0.20f
                    else -> 0.10f
                }
                IconButton(
                    onClick = { onToggleVolumeAntiClippingGuard(!isVolumeAntiClippingGuardEnabled) },
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(if (isTightHeight) 36.dp else 40.dp)
                        .aurisGlassPanel(
                            shape = CircleShape,
                            tintColor = guardTint,
                            tintAlpha = guardBgAlpha,
                            accentColor = guardTint,
                            borderColor = guardBorder,
                            borderWidth = 0.9.dp
                        )
                        .testTag("volume_anti_clip_button")
                ) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_anti_clip_guard),
                        contentDescription = "Anti-Clipping Guard",
                        tint = guardTint,
                        modifier = Modifier.size(if (isTightHeight) 18.dp else 20.dp)
                    )
                }
            }
        }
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
