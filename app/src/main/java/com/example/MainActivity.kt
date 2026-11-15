package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.MainViewModel
import com.example.ui.ScreenTab
import com.example.ui.components.AudiophileHeader
import com.example.ui.components.BottomNavBar
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.BluetoothConnectionSheet
import com.example.ui.components.MediaScanDialog
import com.example.ui.components.PlaybackQueueSheet
import com.example.ui.components.SignalPathSheet
import com.example.ui.components.SplashScreen
import com.example.ui.screens.AcousticsScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.theme.AurisTheme
import com.example.ui.theme.rememberAnimatedNoirBrush
import com.example.ui.widget.AurisMusicWidgetProvider
import com.example.audio.service.AurisPlaybackService
import com.example.audio.service.AudioEngineHolder
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            AurisTheme {
                var isSplashVisible by remember { mutableStateOf(true) }

                AnimatedContent(
                    targetState = isSplashVisible,
                    transitionSpec = {
                        fadeIn(animationSpec = tween(400)) togetherWith
                            fadeOut(animationSpec = tween(400))
                    },
                    label = "splash_crossfade"
                ) { splash ->
                    if (splash) {
                        SplashScreen(onSplashFinished = { isSplashVisible = false })
                    } else {
                        MainAppScreen(viewModel = viewModel)
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        com.example.data.art.ArtworkManager.onTrimMemory(level)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            "ACTION_PLAY_PAUSE" -> viewModel.togglePlayPause()
            "ACTION_NEXT" -> viewModel.skipNext()
            "ACTION_PREV" -> viewModel.skipPrevious()
            Intent.ACTION_VIEW -> {
                val dataUri = intent.data ?: return
                playExternalAudioUri(dataUri)
            }
        }
    }

    private fun playExternalAudioUri(uri: android.net.Uri) {
        try {
            val mmr = android.media.MediaMetadataRetriever()
            mmr.setDataSource(this, uri)
            val title = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.')
                ?: "External Audio"
            val artist = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: "External Source"
            val album = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM) ?: "Direct File Playback"
            val dur = mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 180000L
            val bitrate = (mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull() ?: 1411000) / 1000
            val lyrics: String? = null
            val pic = mmr.embeddedPicture
            val artworkPath: String? = if (pic != null && pic.isNotEmpty()) {
                com.example.data.art.ArtworkManager.saveArtworkBytesToDisk(
                    context = this,
                    hash = "external_${uri.hashCode()}",
                    bytes = pic
                )
            } else null
            mmr.release()

            val formatType = com.example.data.model.AudioFormatType.fromFileName(uri.lastPathSegment ?: uri.toString())

            val track = com.example.data.model.Track(
                id = -System.currentTimeMillis(), // Negative ID indicates ephemeral track (never duplicated in DB library)
                uri = uri.toString(),
                filePath = uri.path ?: uri.toString(),
                title = title,
                artist = artist,
                album = album,
                durationMs = dur,
                sampleRate = 44100,
                bitDepth = formatType.defaultBitDepth,
                channels = 2,
                bitrateKbps = bitrate,
                format = formatType.displayName,
                fileSizeBytes = 0L,
                signatureHash = "ephemeral_${uri.hashCode()}",
                dynamicRangeScore = 14,
                artworkDrawable = null,
                artworkUri = artworkPath,
                isHiRes = formatType.isHiRes,
                lyricsRaw = lyrics
            )
            viewModel.playEphemeralTrack(track)
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error playing external audio file", e)
        }
    }
}

@Composable
fun MainAppScreen(viewModel: MainViewModel) {
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val currentTrack by viewModel.currentTrack.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val playbackPositionMs by viewModel.playbackPositionMs.collectAsStateWithLifecycle()
    val durationMs by viewModel.durationMs.collectAsStateWithLifecycle()
    val signalPath by viewModel.signalPath.collectAsStateWithLifecycle()

    val displayedTracks by viewModel.displayedTracks.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val playbackQueue by viewModel.playbackQueue.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()

    val repeatMode by viewModel.repeatMode.collectAsStateWithLifecycle()
    val isShuffle by viewModel.isShuffle.collectAsStateWithLifecycle()
    val sleepTimerRemainingSec by viewModel.sleepTimerRemainingSec.collectAsStateWithLifecycle()
    val analogVolumeFraction by viewModel.analogVolumeFraction.collectAsStateWithLifecycle()
    val analogVolumeDb by viewModel.analogVolumeDb.collectAsStateWithLifecycle()

    val settings by viewModel.audiophileSettings.collectAsStateWithLifecycle()

    val dspSettings by viewModel.dspSettings.collectAsStateWithLifecycle()
    val dspPresets by viewModel.dspPresets.collectAsStateWithLifecycle()
    val discoveredFormats by viewModel.discoveredFormats.collectAsStateWithLifecycle()
    val enabledFormats by viewModel.enabledFormats.collectAsStateWithLifecycle()
    val hiddenFolderPaths by viewModel.hiddenFolderPaths.collectAsStateWithLifecycle()

    // Audiophile playback controls
    val isLoopActive by viewModel.isLoopActive.collectAsStateWithLifecycle()
    val loopStartMs by viewModel.loopStartMs.collectAsStateWithLifecycle()
    val loopEndMs by viewModel.loopEndMs.collectAsStateWithLifecycle()
    val playbackSpeed by viewModel.playbackSpeed.collectAsStateWithLifecycle()
    val isPitchLock by viewModel.isPitchLock.collectAsStateWithLifecycle()
    val stemSettings by viewModel.stemSettings.collectAsStateWithLifecycle()
    val trackBookmarks by remember(currentTrack) {
        if (currentTrack != null) viewModel.getBookmarksForTrack(currentTrack!!.signatureHash)
        else kotlinx.coroutines.flow.flowOf(emptyList())
    }.collectAsStateWithLifecycle(initialValue = emptyList())

    val isBluetoothActive by viewModel.isBluetoothActive.collectAsStateWithLifecycle()
    val connectedBluetoothDevice by viewModel.connectedBluetoothDevice.collectAsStateWithLifecycle()
    val isAutoReconnect by viewModel.isAutoReconnect.collectAsStateWithLifecycle()
    val adaptiveVolumeLabel by viewModel.adaptiveVolumeLabel.collectAsStateWithLifecycle()
    val streamDiagnostics by viewModel.streamDiagnostics.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val scanBannerText by viewModel.scanBannerText.collectAsStateWithLifecycle()
    val playbackError by viewModel.playbackError.collectAsStateWithLifecycle()

    var showHeaderSignalPathSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var showBluetoothSheet by remember { mutableStateOf(false) }
    var showScanDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val animatedNoirBrush = rememberAnimatedNoirBrush()
    val context = LocalContext.current

    LaunchedEffect(playbackError) {
        val err = playbackError
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
            viewModel.clearPlaybackError()
        }
    }

    // Bind AudioEngineHolder so AurisPlaybackService can control playback & AVRCP
    LaunchedEffect(Unit) {
        AudioEngineHolder.instance = viewModel.audioEngine
    }

    // Request Audio and Notification Permissions on initial launch
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> }

    LaunchedEffect(Unit) {
        val perms = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(Manifest.permission.READ_MEDIA_AUDIO)
            perms.add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            perms.add(Manifest.permission.READ_EXTERNAL_STORAGE)
        }
        permissionLauncher.launch(perms.toTypedArray())
    }

    // Keep home-screen widget and media notification updated in real-time
    LaunchedEffect(currentTrack, isPlaying, playbackPositionMs, durationMs, signalPath, isShuffle, repeatMode) {
        AurisMusicWidgetProvider.updatePlaybackState(
            context = context,
            title = currentTrack?.title,
            artist = currentTrack?.artist,
            album = currentTrack?.album,
            isPlaying = isPlaying,
            artworkDrawable = currentTrack?.artworkDrawable,
            artworkUri = currentTrack?.artworkUri,
            positionMs = playbackPositionMs,
            durationMs = durationMs,
            isShuffle = isShuffle,
            repeatMode = repeatMode
        )

        AurisPlaybackService.updateNotification(
            context = context,
            track = currentTrack,
            isPlaying = isPlaying,
            positionMs = playbackPositionMs,
            durationMs = durationMs,
            transportBadge = signalPath.transportBadge,
            isShuffle = isShuffle,
            repeatMode = repeatMode
        )
    }

    // Android Hardware Back button handling
    BackHandler(enabled = currentTab != ScreenTab.LIBRARY) {
        viewModel.selectTab(ScreenTab.LIBRARY)
    }

    if (showHeaderSignalPathSheet) {
        SignalPathSheet(
            signalPath = signalPath,
            diagnostics = streamDiagnostics,
            onDismiss = { showHeaderSignalPathSheet = false }
        )
    }

    if (showQueueSheet) {
        PlaybackQueueSheet(
            queue = playbackQueue,
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            onTrackClick = { index, _ -> viewModel.playQueueTrack(index) },
            onPlayNext = { viewModel.playNext(it) },
            onRemoveFromQueue = { viewModel.removeFromQueue(it) },
            onMoveQueueItem = { from, to -> viewModel.moveQueueTrackToPosition(from, to) },
            onClearQueue = { viewModel.clearQueue() },
            onDismiss = { showQueueSheet = false }
        )
    }

    if (showBluetoothSheet) {
        BluetoothConnectionSheet(
            connectedDevice = connectedBluetoothDevice,
            isAutoReconnect = isAutoReconnect,
            onToggleAutoReconnect = { viewModel.setAutoReconnect(it) },
            onRefresh = { viewModel.refreshBluetooth() },
            onDismiss = { showBluetoothSheet = false }
        )
    }

    if (showScanDialog) {
        MediaScanDialog(
            scanProgress = scanProgress,
            scanBannerText = scanBannerText,
            onStartScan = { folders -> viewModel.startMediaScan(folders) },
            onDismiss = {
                showScanDialog = false
                viewModel.dismissScanBanner()
            }
        )
    }

    Scaffold(
        modifier = Modifier
            .fillMaxSize()
            .background(animatedNoirBrush),
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        contentWindowInsets = WindowInsets.safeDrawing,
        topBar = {
            // Top headers (Auris, Bit-Perfect, Scan Media, Queue) are hidden when on Now Playing Screen
            if (currentTab != ScreenTab.NOW_PLAYING) {
                AudiophileHeader(
                    signalPath = signalPath,
                    isScanning = isScanning,
                    queueCount = playbackQueue.size,
                    onScanClick = { showScanDialog = true },
                    onQueueClick = { showQueueSheet = true },
                    onSignalPathClick = { showHeaderSignalPathSheet = true }
                )
            }
        },
        bottomBar = {
            Column {
                if (currentTab != ScreenTab.NOW_PLAYING && currentTrack != null) {
                    MiniPlayerBar(
                        track = currentTrack,
                        isPlaying = isPlaying,
                        positionMs = playbackPositionMs,
                        durationMs = durationMs,
                        onBarClick = { viewModel.selectTab(ScreenTab.NOW_PLAYING) },
                        onTogglePlayPause = { viewModel.togglePlayPause() },
                        onSkipNext = { viewModel.skipNext() }
                    )
                }
                BottomNavBar(
                    currentTab = currentTab,
                    onTabSelected = { viewModel.selectTab(it) }
                )
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .background(animatedNoirBrush)
        ) {
            when (currentTab) {
                ScreenTab.NOW_PLAYING -> {
                    NowPlayingScreen(
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        positionMs = playbackPositionMs,
                        durationMs = durationMs,
                        signalPath = signalPath,
                        streamDiagnostics = streamDiagnostics,
                        repeatMode = repeatMode,
                        isShuffle = isShuffle,
                        sleepTimerRemainingSec = sleepTimerRemainingSec,
                        analogVolumeFraction = analogVolumeFraction,
                        analogVolumeDb = analogVolumeDb,
                        volumeLabel = adaptiveVolumeLabel,
                        isLoopActive = isLoopActive,
                        loopStartMs = loopStartMs,
                        loopEndMs = loopEndMs,
                        onSetLoopA = { viewModel.setLoopA(it) },
                        onSetLoopB = { viewModel.setLoopB(it) },
                        onToggleLoopActive = { viewModel.toggleLoopActive(it) },
                        onClearLoop = { viewModel.clearLoop() },
                        onNudgeLoopA = { viewModel.nudgeLoopA(it) },
                        onNudgeLoopB = { viewModel.nudgeLoopB(it) },
                        playbackSpeed = playbackSpeed,
                        isPitchLock = isPitchLock,
                        onSetPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                        onTogglePitchLock = { viewModel.togglePitchLock(it) },
                        bookmarks = trackBookmarks,
                        onSaveBookmark = { id, hash, name, ts -> viewModel.saveBookmark(id, hash, name, ts) },
                        onUpdateBookmark = { viewModel.updateBookmark(it) },
                        onDeleteBookmark = { viewModel.deleteBookmark(it) },
                        onTogglePlayPause = { viewModel.togglePlayPause() },
                        onSkipNext = { viewModel.skipNext() },
                        onSkipPrevious = { viewModel.skipPrevious() },
                        onSeek = { viewModel.seekTo(it) },
                        onToggleShuffle = { viewModel.toggleShuffle() },
                        onCycleRepeatMode = { viewModel.cycleRepeatMode() },
                        onSetSleepTimer = { viewModel.setSleepTimer(it) },
                        onSetSleepTimerEndOfTrack = { viewModel.setSleepTimerEndOfTrack() },
                        onSetAnalogVolume = { viewModel.setAnalogVolume(it) },
                        onOpenQueue = { showQueueSheet = true },
                        onBackClick = { viewModel.selectTab(ScreenTab.LIBRARY) }
                    )
                }

                ScreenTab.LIBRARY -> {
                    LibraryScreen(
                        tracks = displayedTracks,
                        playlists = playlists,
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        searchQuery = searchQuery,
                        discoveredFormats = discoveredFormats,
                        enabledFormats = enabledFormats,
                        hiddenFolderPaths = hiddenFolderPaths,
                        onToggleFormatFilter = { viewModel.toggleFormatFilter(it) },
                        onToggleFolderVisibility = { viewModel.toggleFolderVisibility(it) },
                        onSearchChange = { viewModel.setSearchQuery(it) },
                        onTrackClick = { viewModel.playTrack(it) },
                        onPlayNext = { viewModel.playNext(it) },
                        onAddToQueue = { viewModel.addToQueue(it) },
                        onPlayNextList = { viewModel.playNextList(it) },
                        onAddToQueueList = { viewModel.addToQueueList(it) },
                        onCreatePlaylist = { viewModel.createPlaylist(it) },
                        onDeletePlaylist = { viewModel.deletePlaylist(it) },
                        onAddTrackToPlaylist = { pId, tId -> viewModel.addTrackToPlaylist(pId, tId) },
                        onRemoveTrackFromPlaylist = { pId, tId -> viewModel.removeTrackFromPlaylist(pId, tId) },
                        onReorderPlaylist = { pId, list -> viewModel.reorderPlaylistTracks(pId, list) },
                        getTracksForPlaylist = { viewModel.getTracksForPlaylist(it) },
                        onPlayTrackList = { list, idx ->
                            viewModel.audioEngine.playTrackList(list, idx)
                            viewModel.selectTab(ScreenTab.NOW_PLAYING)
                        },
                        onScanClick = { showScanDialog = true }
                    )
                }

                ScreenTab.ACOUSTICS -> {
                    AcousticsScreen(
                        dspSettings = dspSettings,
                        presets = dspPresets,
                        stemSettings = stemSettings,
                        onUpdateDspSettings = { viewModel.updateDspSettings(it) },
                        onSaveCustomPreset = { name, s -> viewModel.saveCustomPreset(name, s) },
                        onDeleteCustomPreset = { viewModel.deleteCustomPreset(it) },
                        onApplyDspPreset = { viewModel.applyDspPreset(it) },
                        onUpdateStemSettings = { viewModel.updateStemSettings(it) },
                        onResetStemNeutral = { viewModel.resetStemSettingsNeutral() }
                    )
                }

                ScreenTab.SETTINGS -> {
                    SettingsScreen(
                        settings = settings,
                        isBluetoothActive = isBluetoothActive,
                        bluetoothDeviceName = connectedBluetoothDevice?.name,
                        onOpenBluetoothSheet = { showBluetoothSheet = true },
                        onOutputEngineChange = { viewModel.setOutputEngine(it) },
                        onToggleBitPerfect = { viewModel.toggleBitPerfect(it) },
                        onToggleMmapExclusive = { viewModel.toggleMmapExclusive(it) },
                        onToggleBypassDsp = { viewModel.toggleBypassDsp(it) },
                        onToggleGapless = { viewModel.toggleGapless(it) },
                        onLatencyProfileChange = { viewModel.setLatencyProfile(it) },
                        onToggleBypassVolume = { viewModel.toggleBypassAndroidVolume(it) }
                    )
                }
            }
        }
    }
}
