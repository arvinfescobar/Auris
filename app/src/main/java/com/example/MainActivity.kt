package com.example

import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.audio.engine.AppThemeMode
import com.example.audio.engine.OutputEngineType
import com.example.ui.MainViewModel
import com.example.ui.ScreenTab
import com.example.ui.components.AudiophileHeader
import com.example.ui.components.CinencciAmbientBlurBackdrop
import com.example.ui.components.CinencciNavigationRail
import com.example.ui.components.BottomNavBar
import com.example.ui.components.MiniPlayerBar
import com.example.ui.components.BluetoothConnectionSheet
import com.example.ui.components.DeviceAudioCapabilitiesSheet
import com.example.ui.components.MediaScanDialog
import com.example.ui.components.PlaybackQueueSheet
import com.example.ui.components.SignalPathSheet
import com.example.ui.components.SplashScreen
import com.example.ui.components.UsbAudioSheet
import com.example.ui.screens.AcousticsScreen
import com.example.ui.screens.LibraryScreen
import com.example.ui.screens.NowPlayingScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.studio.MaterialYouStudioSheet
import com.example.ui.screens.studio.library.MaterialYouLibraryStudioSheet
import com.example.ui.theme.CinencciTheme
import com.example.ui.theme.materialyou.resolveMaterialYouIsDark
import com.example.ui.theme.rememberAnimatedNoirBrush
import com.example.ui.widget.CinencciMusicWidgetProvider
import com.example.audio.service.CinencciPlaybackService
import com.example.audio.service.AudioEngineHolder
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()
    private var wallpaperRefreshTick by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleIncomingIntent(intent)

        setContent {
            val settings by viewModel.audiophileSettings.collectAsStateWithLifecycle()
            val materialYouConfig by viewModel.materialYouConfig.collectAsStateWithLifecycle()
            val systemDark = isSystemInDarkTheme()
            val isMaterialYou = settings.themeMode == AppThemeMode.MATERIAL_YOU
            val darkTheme = when (settings.themeMode) {
                AppThemeMode.DARK -> true
                AppThemeMode.LIGHT -> false
                AppThemeMode.FOLLOW_SYSTEM -> systemDark
                AppThemeMode.MATERIAL_YOU -> resolveMaterialYouIsDark(materialYouConfig.color, systemDark)
            }
            val activityContext = LocalContext.current
            SideEffect {
                (activityContext as? ComponentActivity)?.enableEdgeToEdge(
                    statusBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    },
                    navigationBarStyle = if (darkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT
                        )
                    }
                )
            }

            CinencciTheme(
                darkTheme = darkTheme,
                isMaterialYou = isMaterialYou,
                materialYouConfig = materialYouConfig,
                systemDark = systemDark,
                wallpaperRefreshTick = wallpaperRefreshTick
            ) {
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
                        MainAppScreen(
                            viewModel = viewModel,
                            onWallpaperRefreshRequested = { wallpaperRefreshTick++ }
                        )
                    }
                }
            }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        wallpaperRefreshTick++
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        com.example.data.art.ArtworkManager.onTrimMemory(level)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (viewModel.isBitPerfectHardwareVolumeRockerActive()) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        viewModel.adjustBitPerfectVolumeStep(+1)
                    }
                    return true
                }
                KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        viewModel.adjustBitPerfectVolumeStep(-1)
                    }
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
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
            var extractedSampleRate = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
            } else null
            var extractedBitDepth = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                mmr.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
            } else null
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

            var extractedChannels = 2
            if (extractedSampleRate == null || extractedBitDepth == null) {
                val extractor = android.media.MediaExtractor()
                try {
                    extractor.setDataSource(this, uri, null)
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        val mime = fmt.getString(android.media.MediaFormat.KEY_MIME) ?: continue
                        if (mime.startsWith("audio/")) {
                            if (extractedSampleRate == null && fmt.containsKey(android.media.MediaFormat.KEY_SAMPLE_RATE)) {
                                extractedSampleRate = fmt.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (fmt.containsKey(android.media.MediaFormat.KEY_CHANNEL_COUNT)) {
                                extractedChannels = fmt.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                            }
                            if (extractedBitDepth == null && fmt.containsKey("bits-per-sample")) {
                                extractedBitDepth = fmt.getInteger("bits-per-sample")
                            }
                            if (extractedBitDepth == null &&
                                android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.N &&
                                fmt.containsKey(android.media.MediaFormat.KEY_PCM_ENCODING)
                            ) {
                                extractedBitDepth = when (fmt.getInteger(android.media.MediaFormat.KEY_PCM_ENCODING)) {
                                    android.media.AudioFormat.ENCODING_PCM_16BIT -> 16
                                    android.media.AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                                    android.media.AudioFormat.ENCODING_PCM_32BIT,
                                    android.media.AudioFormat.ENCODING_PCM_FLOAT -> 32
                                    else -> null
                                }
                            }
                            break
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    try { extractor.release() } catch (_: Exception) {}
                }
            }

            val formatType = com.example.data.model.AudioFormatType.fromFileName(uri.lastPathSegment ?: uri.toString())
            val finalSampleRate = (extractedSampleRate ?: 44100).coerceIn(8000, 768000)
            val finalBitDepth = (extractedBitDepth ?: formatType.defaultBitDepth).coerceIn(8, 32)
            val isTrackHiRes = finalSampleRate >= 88200 || finalBitDepth >= 24

            val baseTrack = com.example.data.model.Track(
                id = -System.currentTimeMillis(), // Negative ID indicates ephemeral track (never duplicated in DB library)
                uri = uri.toString(),
                filePath = uri.path ?: uri.toString(),
                title = title,
                artist = artist,
                album = album,
                durationMs = dur,
                sampleRate = finalSampleRate,
                bitDepth = finalBitDepth,
                channels = extractedChannels,
                bitrateKbps = bitrate,
                format = formatType.displayName,
                fileSizeBytes = 0L,
                signatureHash = "ephemeral_${uri.hashCode()}",
                dynamicRangeScore = null,
                dynamicRangeSource = com.example.data.model.DynamicRangeSource.UNAVAILABLE.name,
                dynamicRangeStatus = com.example.data.model.Track.DR_PENDING,
                artworkDrawable = null,
                artworkUri = artworkPath,
                isHiRes = isTrackHiRes,
                lyricsRaw = lyrics
            )
            val embeddedDr = com.example.audio.analysis.DynamicRangeAnalyzer.extractEmbeddedDynamicRange(this@MainActivity, baseTrack)
            val track = if (embeddedDr.score != null) {
                baseTrack.copy(
                    dynamicRangeScore = embeddedDr.score,
                    dynamicRangeSource = embeddedDr.source.name,
                    dynamicRangeStatus = com.example.data.model.Track.DR_RESOLVED
                )
            } else {
                baseTrack
            }
            viewModel.playEphemeralTrack(track)
        } catch (e: Exception) {
            android.util.Log.e("MainActivity", "Error playing external audio file", e)
        }
    }
}

@Composable
fun MainAppScreen(
    viewModel: MainViewModel,
    onWallpaperRefreshRequested: () -> Unit = {}
) {
    val currentTab by viewModel.currentTab.collectAsStateWithLifecycle()
    val currentTrack by viewModel.currentTrack.collectAsStateWithLifecycle()
    val isPlaying by viewModel.isPlaying.collectAsStateWithLifecycle()
    val playbackLifecycleState by viewModel.playbackLifecycleState.collectAsStateWithLifecycle()
    val statusPresentation by viewModel.statusPresentation.collectAsStateWithLifecycle()
    val playbackPositionMs by viewModel.playbackPositionMs.collectAsStateWithLifecycle()
    val durationMs by viewModel.durationMs.collectAsStateWithLifecycle()
    val signalPath by viewModel.signalPath.collectAsStateWithLifecycle()

    val displayedTracks by viewModel.displayedTracks.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val selectedLibraryCategory by viewModel.selectedLibraryCategory.collectAsStateWithLifecycle()
    val librarySortOption by viewModel.librarySortOption.collectAsStateWithLifecycle()
    val isLibrarySortAscending by viewModel.isLibrarySortAscending.collectAsStateWithLifecycle()
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
    val categoryGridLayouts by viewModel.categoryGridLayouts.collectAsStateWithLifecycle()
    val libraryBackStack by viewModel.libraryBackStack.collectAsStateWithLifecycle()
    val isScanning by viewModel.isScanning.collectAsStateWithLifecycle()
    val playbackQueue by viewModel.playbackQueue.collectAsStateWithLifecycle()
    val playedQueueTrackIds by viewModel.playedQueueTrackIds.collectAsStateWithLifecycle()
    val nextTrackInQueue by viewModel.nextTrackInQueue.collectAsStateWithLifecycle()
    val playlists by viewModel.playlists.collectAsStateWithLifecycle()

    val repeatMode by viewModel.repeatMode.collectAsStateWithLifecycle()
    val isShuffle by viewModel.isShuffle.collectAsStateWithLifecycle()
    val sleepTimerRemainingSec by viewModel.sleepTimerRemainingSec.collectAsStateWithLifecycle()
    val analogVolumeFraction by viewModel.analogVolumeFraction.collectAsStateWithLifecycle()
    val analogVolumeDb by viewModel.analogVolumeDb.collectAsStateWithLifecycle()

    val settings by viewModel.audiophileSettings.collectAsStateWithLifecycle()
    val isExternalAudioOutputConnected by viewModel.isExternalAudioOutputConnected.collectAsStateWithLifecycle()
    val activeDspSummary by viewModel.activeDspSummary.collectAsStateWithLifecycle()

    val dspSettings by viewModel.dspSettings.collectAsStateWithLifecycle()
    val dspClipTelemetry by viewModel.dspClipTelemetry.collectAsStateWithLifecycle()
    val dynamicsTelemetry by viewModel.dynamicsTelemetry.collectAsStateWithLifecycle()
    val analysisSnapshot by viewModel.analysisSnapshot.collectAsStateWithLifecycle()
    val spectrumBands by viewModel.spectrumBands.collectAsStateWithLifecycle()
    val firSummary by viewModel.firSummary.collectAsStateWithLifecycle()
    val firDiagnostics by viewModel.firDiagnostics.collectAsStateWithLifecycle()
    val presetNotes by viewModel.presetNotes.collectAsStateWithLifecycle()
    val dspPresets by viewModel.dspPresets.collectAsStateWithLifecycle()
    val spatialRuntimeState by viewModel.spatialRuntimeState.collectAsStateWithLifecycle()
    val spectralTelemetry by viewModel.spectralTelemetry.collectAsStateWithLifecycle()
    val spectralConfig by viewModel.spectralConfig.collectAsStateWithLifecycle()
    val spectralFrozen by viewModel.spectralFrozen.collectAsStateWithLifecycle()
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
    val pairedBluetoothDevices by viewModel.pairedBluetoothDevices.collectAsStateWithLifecycle()
    val unclassifiedPairedBluetoothDevices by viewModel.unclassifiedPairedBluetoothDevices.collectAsStateWithLifecycle()
    val excludedNonAudioBluetoothCount by viewModel.excludedNonAudioBluetoothCount.collectAsStateWithLifecycle()
    val nearbyBluetoothDevices by viewModel.nearbyBluetoothDevices.collectAsStateWithLifecycle()
    val bluetoothDiscoveryStatus by viewModel.bluetoothDiscoveryStatus.collectAsStateWithLifecycle()
    val bluetoothDiscoveryError by viewModel.bluetoothDiscoveryError.collectAsStateWithLifecycle()
    val bondingBluetoothAddresses by viewModel.bondingBluetoothAddresses.collectAsStateWithLifecycle()
    val bluetoothActionNotice by viewModel.bluetoothActionNotice.collectAsStateWithLifecycle()
    val bluetoothPermissionState by viewModel.bluetoothPermissionState.collectAsStateWithLifecycle()
    val preferredBluetoothDeviceState by viewModel.preferredBluetoothDeviceState.collectAsStateWithLifecycle()
    val isPreferredBtMonitoringEnabled by viewModel.isPreferredBtMonitoringEnabled.collectAsStateWithLifecycle()
    val isBtAutoPauseOnInterruptionEnabled by viewModel.isBtAutoPauseOnInterruptionEnabled.collectAsStateWithLifecycle()
    val lastBtInterruptionNote by viewModel.lastBtInterruptionNote.collectAsStateWithLifecycle()
    val deviceEqProfiles by viewModel.deviceEqProfiles.collectAsStateWithLifecycle()
    val isDeviceEqAutoSwitchEnabled by viewModel.isDeviceEqAutoSwitchEnabled.collectAsStateWithLifecycle()
    val activeAudioOutputDevice by viewModel.activeAudioOutputDevice.collectAsStateWithLifecycle()
    val deviceProfileNotice by viewModel.deviceProfileNotice.collectAsStateWithLifecycle()
    val backupStatusMessage by viewModel.backupStatusMessage.collectAsStateWithLifecycle()
    val isBackupBusy by viewModel.isBackupBusy.collectAsStateWithLifecycle()
    val isBackupError by viewModel.isBackupError.collectAsStateWithLifecycle()
    val usbAudioDeviceState by viewModel.usbAudioDeviceState.collectAsStateWithLifecycle()
    val genericDriverDiagnostics by viewModel.genericDriverDiagnostics.collectAsStateWithLifecycle()
    val adaptiveVolumeLabel by viewModel.adaptiveVolumeLabel.collectAsStateWithLifecycle()
    val streamDiagnostics by viewModel.streamDiagnostics.collectAsStateWithLifecycle()
    val capabilityReport by viewModel.capabilityReport.collectAsStateWithLifecycle()
    val scanProgress by viewModel.scanProgress.collectAsStateWithLifecycle()
    val hybridScanProgress by viewModel.hybridScanProgress.collectAsStateWithLifecycle()
    val safTreeUris by viewModel.safTreeUris.collectAsStateWithLifecycle()
    val autoScanSelectedFoldersOnStartup by viewModel.autoScanSelectedFoldersOnStartup.collectAsStateWithLifecycle()
    val selectedScanFolders by viewModel.selectedScanFolders.collectAsStateWithLifecycle()
    val selectedSafScanUris by viewModel.selectedSafScanUris.collectAsStateWithLifecycle()
    val scanBannerText by viewModel.scanBannerText.collectAsStateWithLifecycle()
    val playbackError by viewModel.playbackError.collectAsStateWithLifecycle()
    val isLyricsVisible by viewModel.isLyricsVisible.collectAsStateWithLifecycle()
    val streamLockdownStatus by viewModel.streamLockdownStatus.collectAsStateWithLifecycle()
    val rawCoverArtReport by viewModel.rawCoverArtReport.collectAsStateWithLifecycle()
    val bookmarkPlaybackState by viewModel.bookmarkPlaybackState.collectAsStateWithLifecycle()
    val adaptiveDmaPlan by viewModel.adaptiveDmaPlan.collectAsStateWithLifecycle()
    val materialYouConfig by viewModel.materialYouConfig.collectAsStateWithLifecycle()
    val materialYouProfiles by viewModel.materialYouProfiles.collectAsStateWithLifecycle()
    val activeMaterialYouProfileId by viewModel.activeMaterialYouProfileId.collectAsStateWithLifecycle()
    val materialYouNotice by viewModel.materialYouNotice.collectAsStateWithLifecycle()
    val recentTrackIds by viewModel.recentTrackIds.collectAsStateWithLifecycle()
    val recentSearchQueries by viewModel.recentSearchQueries.collectAsStateWithLifecycle()
    val radioState by viewModel.radioState.collectAsStateWithLifecycle()
    val filteredRadioStations by viewModel.filteredRadioStations.collectAsStateWithLifecycle()
    val radioCategory by viewModel.radioCategory.collectAsStateWithLifecycle()
    val radioSearchQuery by viewModel.radioSearchQuery.collectAsStateWithLifecycle()
    val radioDirectoryLoading by viewModel.radioDirectoryLoading.collectAsStateWithLifecycle()
    val isRadioDeckSelected by viewModel.isRadioDeckSelected.collectAsStateWithLifecycle()

    var showHeaderSignalPathSheet by remember { mutableStateOf(false) }
    var showDeviceCapabilitiesSheet by remember { mutableStateOf(false) }
    var showQueueSheet by remember { mutableStateOf(false) }
    var pendingPlaylistTracksFromQueue by remember { mutableStateOf<List<com.example.data.model.Track>?>(null) }
    var showBluetoothSheet by remember { mutableStateOf(false) }
    var showUsbAudioSheet by remember { mutableStateOf(false) }
    var showScanDialog by remember { mutableStateOf(false) }
    var showMaterialYouStudio by rememberSaveable { mutableStateOf(false) }
    var showMaterialYouLibraryStudio by rememberSaveable { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val animatedNoirBrush = rememberAnimatedNoirBrush()
    val context = LocalContext.current
    val hapticFeedback = LocalHapticFeedback.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Dedicated onboarding state isolated from playback state and audio preferences
    val onboardingPrefs = remember(context) {
        com.example.ui.components.OnboardingPreferencesStore(context)
    }
    val onboardingAnchorRegistry = remember {
        com.example.ui.components.OnboardingAnchorRegistry()
    }
    var onboardingStage by remember {
        mutableStateOf(
            if (onboardingPrefs.shouldShowOnLaunch()) {
                com.example.ui.components.OnboardingStage.WELCOME
            } else {
                com.example.ui.components.OnboardingStage.HIDDEN
            }
        )
    }
    var onboardingDontShowAgain by remember { mutableStateOf(onboardingPrefs.dontShowAgain) }
    var onboardingStepIndex by remember { mutableStateOf(0) }
    val onboardingSteps = remember {
        com.example.ui.components.buildOnboardingTourSteps(includeRadioStreaming = true)
    }

    LaunchedEffect(onboardingStage, onboardingStepIndex) {
        onboardingAnchorRegistry.isTrackingEnabled =
            onboardingStage == com.example.ui.components.OnboardingStage.TOUR
        if (onboardingStage == com.example.ui.components.OnboardingStage.TOUR) {
            val activeStep = onboardingSteps.getOrNull(onboardingStepIndex)
            if (activeStep != null) {
                viewModel.selectTab(
                    tab = activeStep.targetTab,
                    openRadioDeck = if (activeStep.targetTab == ScreenTab.NOW_PLAYING) activeStep.openRadioDeck else null
                )
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> viewModel.setShakeMotionActive(true)
                Lifecycle.Event.ON_RESUME -> {
                    viewModel.refreshStreamLockdownPermission()
                    viewModel.refreshRawArtworkCapability()
                    viewModel.setShakeMotionActive(true)
                    onWallpaperRefreshRequested()
                }
                Lifecycle.Event.ON_STOP -> viewModel.setShakeMotionActive(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            viewModel.setShakeMotionActive(false)
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(materialYouNotice) {
        val notice = materialYouNotice
        if (!notice.isNullOrBlank()) {
            snackbarHostState.showSnackbar(notice, duration = SnackbarDuration.Short)
            viewModel.clearMaterialYouNotice()
        }
    }

    LaunchedEffect(deviceProfileNotice) {
        val notice = deviceProfileNotice
        if (!notice.isNullOrBlank()) {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(notice, duration = SnackbarDuration.Short)
            viewModel.clearDeviceProfileNotice()
        }
    }

    LaunchedEffect(Unit) {
        viewModel.shuffleEventNotice.collect { notice ->
            if (notice.triggeredByMotion) {
                snackbarHostState.currentSnackbarData?.dismiss()
                if (notice.trackCount > 0) {
                    hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                    val msg = if (!notice.nextTrackTitle.isNullOrBlank() && notice.trackCount > 1) {
                        "Shuffled ${notice.trackCount} tracks • Next: ${notice.nextTrackTitle}"
                    } else {
                        "Playlist shuffled (${notice.trackCount} tracks)"
                    }
                    snackbarHostState.showSnackbar(
                        message = msg,
                        duration = SnackbarDuration.Short
                    )
                } else {
                    snackbarHostState.showSnackbar(
                        message = "Load a playlist or queue to shuffle by shaking",
                        duration = SnackbarDuration.Short
                    )
                }
            }
        }
    }

    LaunchedEffect(currentTab) {
        if (currentTab != ScreenTab.NOW_PLAYING && isLyricsVisible) {
            viewModel.setLyricsVisible(false)
        }
    }

    LaunchedEffect(playbackError) {
        val err = playbackError
        if (!err.isNullOrBlank()) {
            snackbarHostState.showSnackbar(err)
            viewModel.clearPlaybackError()
        }
    }

    // Bind AudioEngineHolder so CinencciPlaybackService can control playback & AVRCP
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

    val showIncompatibleRadioStations by viewModel.showIncompatibleRadioStations.collectAsStateWithLifecycle()

    // Keep home-screen widget and media notification synchronized across local & Internet Radio playback
    LaunchedEffect(
        currentTrack,
        isPlaying,
        playbackLifecycleState,
        statusPresentation,
        durationMs,
        signalPath,
        isShuffle,
        repeatMode,
        radioState
    ) {
        if (radioState.isRadioModeActive) {
            val st = radioState.activeStation
            val radioTitle = when {
                radioState.isDataLimitExhausted -> "Data Allowance Exhausted"
                st != null -> st.name
                else -> "Internet Radio"
            }
            val errMsg = radioState.errorMessage
            val icyTitle = radioState.liveIcyTitle
            val radioArtist: String = when {
                radioState.isDataLimitExhausted ->
                    "Streaming stopped • ${radioState.dataLimiter.usedFormatted} used"
                !errMsg.isNullOrBlank() -> errMsg
                radioState.isBuffering -> "Buffering stream..."
                !icyTitle.isNullOrBlank() -> icyTitle
                radioState.isPaused && st != null -> "Paused • ${st.locationLabel}"
                st != null -> "${st.locationLabel} • ${st.technicalSpec}"
                else -> "Select a station to stream"
            }
            val radioCodec = radioState.streamCodecLabel.ifBlank { st?.codec?.ifBlank { "LIVE" } ?: "LIVE" }
            val radioAlbum = if (st != null) "Internet Radio • $radioCodec" else "Cinencci Internet Radio"
            val favicon = st?.faviconUrl?.takeIf { it.isNotBlank() }

            CinencciMusicWidgetProvider.updatePlaybackState(
                context = context,
                title = radioTitle,
                artist = radioArtist,
                album = radioAlbum,
                isPlaying = radioState.isPlaying,
                artworkDrawable = "ic_cinencci_splash_logo",
                artworkUri = favicon,
                positionMs = 0L,
                durationMs = 0L,
                isShuffle = isShuffle,
                repeatMode = repeatMode,
                trackUri = st?.resolvedUrl,
                trackFilePath = null,
                trackSignatureHash = "radio_${st?.stationUuid ?: "idle"}"
            )

            val notifyTrack = com.example.data.model.Track(
                id = -1001L,
                title = radioTitle,
                artist = radioArtist,
                album = radioAlbum,
                durationMs = 0L,
                filePath = st?.resolvedUrl.orEmpty(),
                uri = st?.resolvedUrl.orEmpty(),
                artworkUri = favicon,
                artworkDrawable = "ic_cinencci_splash_logo",
                sampleRate = radioState.streamSampleRateHz.takeIf { it > 0 } ?: 44100,
                bitDepth = 16,
                channels = radioState.streamChannels.coerceIn(1, 2),
                format = radioCodec,
                bitrateKbps = st?.bitrateKbps ?: 0,
                fileSizeBytes = 0L,
                signatureHash = "radio_${st?.stationUuid ?: "idle"}",
                dateAdded = 0L
            )
            CinencciPlaybackService.updateNotification(
                context = context,
                track = notifyTrack,
                isPlaying = radioState.isPlaying,
                positionMs = 0L,
                durationMs = 0L,
                transportBadge = if (radioState.isDataLimitExhausted) {
                    radioState.internetAvailability.badgeText
                } else {
                    radioState.dspStatus.badgeText
                },
                isShuffle = isShuffle,
                repeatMode = repeatMode,
                lifecycleState = playbackLifecycleState
            )
        } else {
            CinencciMusicWidgetProvider.updatePlaybackState(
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
                repeatMode = repeatMode,
                trackUri = currentTrack?.uri,
                trackFilePath = currentTrack?.filePath,
                trackSignatureHash = currentTrack?.signatureHash
            )

            CinencciPlaybackService.updateNotification(
                context = context,
                track = currentTrack,
                isPlaying = isPlaying,
                positionMs = playbackPositionMs,
                durationMs = durationMs,
                transportBadge = statusPresentation.badgeText,
                isShuffle = isShuffle,
                repeatMode = repeatMode,
                lifecycleState = playbackLifecycleState
            )
        }
    }

    // Android Hardware Back button handling (yields to Studio / fullscreen lyrics / onboarding overlays)
    BackHandler(enabled = onboardingStage == com.example.ui.components.OnboardingStage.HIDDEN && !showMaterialYouStudio && !showMaterialYouLibraryStudio && currentTab != ScreenTab.LIBRARY && !(currentTab == ScreenTab.NOW_PLAYING && isLyricsVisible)) {
        viewModel.selectTab(ScreenTab.LIBRARY)
    }
    BackHandler(enabled = onboardingStage != com.example.ui.components.OnboardingStage.HIDDEN) {
        onboardingStage = com.example.ui.components.OnboardingStage.HIDDEN
    }

    if (showHeaderSignalPathSheet) {
        SignalPathSheet(
            signalPath = signalPath,
            diagnostics = streamDiagnostics,
            statusPresentation = statusPresentation,
            onOpenDeviceCapabilities = {
                showHeaderSignalPathSheet = false
                viewModel.refreshDeviceCapabilities()
                showDeviceCapabilitiesSheet = true
            },
            onDismiss = { showHeaderSignalPathSheet = false }
        )
    }

    if (showDeviceCapabilitiesSheet) {
        DeviceAudioCapabilitiesSheet(
            report = capabilityReport,
            onRefresh = { viewModel.refreshDeviceCapabilities() },
            onOpenUsbAudioSheet = {
                showDeviceCapabilitiesSheet = false
                viewModel.refreshUsbAudio()
                showUsbAudioSheet = true
            },
            onOpenBluetoothSheet = {
                showDeviceCapabilitiesSheet = false
                viewModel.refreshBluetooth()
                showBluetoothSheet = true
            },
            onDismiss = { showDeviceCapabilitiesSheet = false }
        )
    }

    if (showQueueSheet) {
        PlaybackQueueSheet(
            queue = playbackQueue,
            currentTrack = currentTrack,
            isPlaying = isPlaying,
            playedTrackIds = playedQueueTrackIds,
            repeatMode = repeatMode,
            rawArtworkEnabled = settings.isRawCoverArtEnabled,
            onTrackClick = { index, _ -> viewModel.playQueueTrack(index) },
            onPlayNext = { viewModel.playNext(it) },
            onRemoveFromQueue = { viewModel.removeFromQueue(it) },
            onMoveQueueItem = { from, to -> viewModel.moveQueueTrackToPosition(from, to) },
            onRemoveQueueIndices = { viewModel.removeQueueIndices(it) },
            onMoveQueueIndicesNext = { viewModel.moveQueueIndicesNext(it) },
            onAddSelectedTracksToPlaylist = { selectedTracks ->
                pendingPlaylistTracksFromQueue = selectedTracks
            },
            onClearQueue = { viewModel.clearQueue() },
            onDismiss = { showQueueSheet = false }
        )
    }

    pendingPlaylistTracksFromQueue?.let { tracksToAdd ->
        val dialogPalette = com.example.ui.theme.CinencciColors
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { pendingPlaylistTracksFromQueue = null },
            containerColor = dialogPalette.elevatedSurface,
            title = {
                androidx.compose.material3.Text(
                    text = "Add ${tracksToAdd.size} ${if (tracksToAdd.size == 1) "track" else "tracks"} to playlist",
                    color = dialogPalette.textPrimary
                )
            },
            text = {
                androidx.compose.foundation.layout.Column(
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp)
                ) {
                    if (playlists.isEmpty()) {
                        androidx.compose.material3.Text(
                            text = "No playlists yet. Create one in Library → Playlists.",
                            color = dialogPalette.textSecondary
                        )
                    } else {
                        playlists.forEach { pl ->
                            androidx.compose.material3.TextButton(
                                onClick = {
                                    tracksToAdd.forEach { tr ->
                                        viewModel.addTrackToPlaylist(pl.id, tr.id)
                                    }
                                    pendingPlaylistTracksFromQueue = null
                                },
                                modifier = androidx.compose.ui.Modifier.fillMaxWidth()
                            ) {
                                androidx.compose.material3.Text(
                                    text = "${pl.name} (${pl.trackCount})",
                                    color = dialogPalette.electricCyan
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = { pendingPlaylistTracksFromQueue = null }
                ) {
                    androidx.compose.material3.Text("Close", color = dialogPalette.textSecondary)
                }
            }
        )
    }

    if (showBluetoothSheet) {
        BluetoothConnectionSheet(
            connectedDevice = connectedBluetoothDevice,
            pairedDevices = pairedBluetoothDevices,
            unclassifiedPairedDevices = unclassifiedPairedBluetoothDevices,
            excludedNonAudioCount = excludedNonAudioBluetoothCount,
            nearbyDevices = nearbyBluetoothDevices,
            discoveryStatus = bluetoothDiscoveryStatus,
            discoveryError = bluetoothDiscoveryError,
            bondingAddresses = bondingBluetoothAddresses,
            actionNotice = bluetoothActionNotice,
            permissionState = bluetoothPermissionState,
            preferredDeviceState = preferredBluetoothDeviceState,
            isPreferredMonitoringEnabled = isPreferredBtMonitoringEnabled,
            isAutoPauseOnInterruptionEnabled = isBtAutoPauseOnInterruptionEnabled,
            lastInterruptionNote = lastBtInterruptionNote,
            btDiagnostics = capabilityReport.bluetoothDiagnostics,
            onConnectPermissionResult = { viewModel.onBtConnectPermissionResult(it) },
            onScanPermissionResult = { viewModel.onBtScanPermissionResult(it) },
            onSelectPreferred = { viewModel.selectPreferredBluetoothDevice(it) },
            onClearPreferred = { viewModel.clearPreferredBluetoothDevice() },
            onTogglePreferredMonitoring = { viewModel.setPreferredBtMonitoringEnabled(it) },
            onDismissLegacyMigrationNotice = { viewModel.dismissLegacyBtReconnectNotice() },
            onToggleAutoPauseOnInterruption = { viewModel.setBtAutoPauseOnInterruptionEnabled(it) },
            onStartScan = { viewModel.startNearbyBluetoothScan() },
            onStopScan = { viewModel.stopNearbyBluetoothScan() },
            onRefreshScan = { viewModel.refreshNearbyBluetoothScan() },
            onPairDevice = { viewModel.pairNearbyBluetoothDevice(it) },
            onOpenSystemBluetoothSettings = { viewModel.openSystemBluetoothSettings(context) },
            onRefresh = {
                viewModel.refreshBluetooth()
                viewModel.refreshDeviceCapabilities()
            },
            onSheetClosed = { viewModel.onBluetoothSheetClosed() },
            onDismiss = { showBluetoothSheet = false }
        )
    }

    if (showUsbAudioSheet) {
        UsbAudioSheet(
            usbDeviceInfo = usbAudioDeviceState,
            diagnostics = streamDiagnostics,
            usbDiagnostics = capabilityReport.usbDiagnostics,
            isBitPerfectSettingEnabled = settings.isBitPerfectEnabled,
            onToggleBitPerfect = { viewModel.toggleBitPerfect(it) },
            onRestoreUnityVolume = { viewModel.restoreUnityVolume() },
            genericDiagnostics = genericDriverDiagnostics,
            isGenericDriverSelected = settings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB,
            isGenericUsbHardwareVolumeEnabled = settings.isGenericUsbHardwareVolumeEnabled,
            onToggleGenericHardwareVolume = { viewModel.toggleGenericUsbHardwareVolume(it) },
            onRequestUsbPermission = { viewModel.requestUsbGenericPermission() },
            onClearGenericDiagnosticLog = { viewModel.clearUsbGenericDiagnosticLog() },
            onRefresh = {
                viewModel.refreshUsbAudio()
                viewModel.refreshDeviceCapabilities()
            },
            onDismiss = { showUsbAudioSheet = false }
        )
    }

    if (showScanDialog) {
        MediaScanDialog(
            scanProgress = scanProgress,
            hybridProgress = hybridScanProgress,
            scanBannerText = scanBannerText,
            savedSafFolders = safTreeUris,
            persistedSelectedFolders = selectedScanFolders,
            persistedSelectedSafFolders = selectedSafScanUris,
            autoScanOnStartupEnabled = autoScanSelectedFoldersOnStartup,
            onToggleAutoScanOnStartup = { viewModel.setAutoScanSelectedFoldersOnStartup(it) },
            onUpdateSelectedScanTargets = { local, saf -> viewModel.setSelectedScanTargets(local, saf) },
            onAddSafFolder = { viewModel.addSafTreeUri(it) },
            onRemoveSafFolder = { viewModel.removeSafTreeUri(it) },
            onImportAudioFiles = { uris -> viewModel.importAudioDocumentUris(uris) },
            onStartScan = { folders, safUris -> viewModel.startMediaScan(folders, safUris) },
            onCancelScan = { viewModel.cancelMediaScan() },
            onDismiss = {
                showScanDialog = false
                viewModel.dismissScanBanner()
            }
        )
    }

    androidx.compose.runtime.CompositionLocalProvider(
        com.example.ui.components.LocalOnboardingAnchorRegistry provides onboardingAnchorRegistry
    ) {
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(animatedNoirBrush)
    ) {
        val isCompactDisplay = maxWidth < 360.dp || maxHeight < 480.dp
        val useNavRail = maxWidth >= 680.dp && maxHeight >= 460.dp
        val isRadioViewActive = currentTab == ScreenTab.NOW_PLAYING && isRadioDeckSelected
        val hideNavChrome = currentTab == ScreenTab.NOW_PLAYING && !isRadioViewActive

        if (currentTab != ScreenTab.NOW_PLAYING) {
            CinencciAmbientBlurBackdrop(
                track = currentTrack,
                isLibraryLayer = true,
                modifier = Modifier.fillMaxSize()
            )
        }

        Row(modifier = Modifier.fillMaxSize()) {
            if (useNavRail && !hideNavChrome) {
                CinencciNavigationRail(
                    currentTab = currentTab,
                    onTabSelected = { tab ->
                        if (tab == ScreenTab.NOW_PLAYING) viewModel.openRadioDeckFromNav()
                        else viewModel.selectTab(tab)
                    }
                )
            }

            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxSize(),
                containerColor = Color.Transparent,
                snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                contentWindowInsets = if (hideNavChrome) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
                topBar = {
                    // Top headers (Cinencci, Bit-Perfect, Scan Media, Queue) are hidden when on Now Playing Screen
                    if (currentTab != ScreenTab.NOW_PLAYING) {
                        AudiophileHeader(
                            signalPath = signalPath,
                            isScanning = isScanning,
                            isEnriching = hybridScanProgress.isBackgroundEnriching,
                            queueCount = playbackQueue.size,
                            isCompact = isCompactDisplay,
                            isSimpleMode = settings.isSimpleModeEnabled,
                            onScanClick = { showScanDialog = true },
                            onQueueClick = { showQueueSheet = true },
                            onSignalPathClick = { showHeaderSignalPathSheet = true },
                            statusPresentation = statusPresentation
                        )
                    }
                },
                bottomBar = {
                    if (!hideNavChrome) {
                        Column {
                            val hasActiveRadioForMini = radioState.isRadioModeActive && (
                                radioState.activeStation != null ||
                                    radioState.isPlaying ||
                                    radioState.isBuffering ||
                                    radioState.isDataLimitExhausted
                                )
                            if (currentTab != ScreenTab.NOW_PLAYING && (currentTrack != null || hasActiveRadioForMini)) {
                                MiniPlayerBar(
                                    track = currentTrack,
                                    isPlaying = isPlaying,
                                    positionMs = playbackPositionMs,
                                    durationMs = durationMs,
                                    rawArtworkEnabled = settings.isRawCoverArtEnabled,
                                    isCompact = isCompactDisplay,
                                    radioState = radioState,
                                    onBarClick = { viewModel.openPlaybackDeckFromMiniPlayer() },
                                    onTogglePlayPause = { viewModel.togglePlayPause() },
                                    onSkipNext = { viewModel.skipNext() }
                                )
                            }
                            if (!useNavRail) {
                                BottomNavBar(
                                    currentTab = currentTab,
                                    onTabSelected = { tab ->
                                        if (tab == ScreenTab.NOW_PLAYING) viewModel.openRadioDeckFromNav()
                                        else viewModel.selectTab(tab)
                                    },
                                    isCompact = isCompactDisplay
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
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
                        statusPresentation = statusPresentation,
                        repeatMode = repeatMode,
                        isShuffle = isShuffle,
                        sleepTimerRemainingSec = sleepTimerRemainingSec,
                        analogVolumeFraction = analogVolumeFraction,
                        analogVolumeDb = analogVolumeDb,
                        volumeLabel = adaptiveVolumeLabel,
                        isClippingDetected = dspClipTelemetry.isClipping,
                        isVolumeAntiClippingGuardEnabled = settings.isVolumeAntiClippingGuardEnabled,
                        rawArtworkEnabled = settings.isRawCoverArtEnabled,
                        isSimpleMode = settings.isSimpleModeEnabled,
                        spectrumBands = spectrumBands,
                        isSpectrumVisualizerEnabled = settings.isNowPlayingSpectrumEnabled,
                        spectrumVisualizerStyle = settings.spectrumVisualizerStyle,
                        spectrumVisualizerDamping = settings.spectrumVisualizerDamping,
                        spectrumVisualizerShowPeaks = settings.spectrumVisualizerShowPeaks,
                        isSpectrumColorEnabled = settings.isSpectrumColorEnabled,
                        spectrumPresentationMode = settings.spectrumPresentationMode,
                        isArtworkDimEnabled = settings.isNowPlayingArtworkDimEnabled,
                        artworkVisibilityMode = settings.artworkVisibilityMode,
                        artworkDarknessLevel = settings.artworkDarknessLevel,
                        onToggleSpectrumVisualizer = { viewModel.toggleNowPlayingSpectrum(it) },
                        onSelectSpectrumStyle = { viewModel.setSpectrumVisualizerStyle(it) },
                        onSelectSpectrumDamping = { viewModel.setSpectrumVisualizerDamping(it) },
                        onToggleSpectrumShowPeaks = { viewModel.toggleSpectrumVisualizerShowPeaks(it) },
                        onToggleSpectrumColor = { viewModel.toggleSpectrumColor(it) },
                        onSelectSpectrumPresentationMode = { viewModel.setSpectrumPresentationMode(it) },
                        onToggleArtworkDim = { viewModel.toggleNowPlayingArtworkDim(it) },
                        nextTrack = nextTrackInQueue,
                        activeDspSummary = activeDspSummary,
                        isCinencciSoundEnabled = settings.isCinencciSoundEnabled,
                        isExternalAudioOutputConnected = isExternalAudioOutputConnected,
                        onToggleCinencciSound = { viewModel.toggleCinencciSound(it) },
                        onNavigateToAcoustics = { viewModel.selectTab(ScreenTab.ACOUSTICS) },
                        onSelectDestination = { viewModel.selectTab(it) },
                        isLoopActive = isLoopActive,
                        loopStartMs = loopStartMs,
                        loopEndMs = loopEndMs,
                        abLoopPreampDb = settings.abLoopPreampDb,
                        onSetLoopA = { viewModel.setLoopA(it) },
                        onSetLoopB = { viewModel.setLoopB(it) },
                        onToggleLoopActive = { viewModel.toggleLoopActive(it) },
                        onClearLoop = { viewModel.clearLoop() },
                        onNudgeLoopA = { viewModel.nudgeLoopA(it) },
                        onNudgeLoopB = { viewModel.nudgeLoopB(it) },
                        onSetAbLoopPreampDb = { viewModel.setAbLoopPreampDb(it) },
                        onSaveLoopBookmark = { startMs, endMs, name ->
                            currentTrack?.let { tr ->
                                viewModel.saveBookmark(tr.id, tr.signatureHash, name, startMs, endMs)
                            }
                        },
                        bookmarkPlaybackState = bookmarkPlaybackState,
                        onPlayAllBookmarks = { viewModel.playAllBookmarks(it) },
                        onStopBookmarkPlayback = { viewModel.stopBookmarkPlayback() },
                        lyricsAutoMmapSyncEnabled = settings.lyricsAutoMmapSyncEnabled,
                        lyricsManualOffsetMs = currentTrack?.id?.let { id ->
                            settings.lyricsTrackOffsetsMs[id]
                        } ?: settings.lyricsManualOffsetMs,
                        lyricsFontSizeSp = settings.lyricsFontSizeSp,
                        lyricsFontWeight = settings.lyricsFontWeight,
                        lyricsTextAlign = settings.lyricsTextAlign,
                        lyricsLineSpacing = settings.lyricsLineSpacing,
                        isTrackOffsetActive = currentTrack?.id?.let { settings.lyricsTrackOffsetsMs.containsKey(it) } == true,
                        onToggleLyricsAutoMmapSync = { viewModel.setLyricsAutoMmapSync(it) },
                        onAdjustLyricsOffsetMs = { viewModel.adjustLyricsManualOffsetMs(it, currentTrack?.id) },
                        onSetLyricsOffsetMs = { viewModel.setLyricsManualOffsetMs(it, currentTrack?.id) },
                        onResetLyricsOffset = { viewModel.resetLyricsManualOffset(currentTrack?.id) },
                        onToggleTrackOffsetScope = { useTrack ->
                            currentTrack?.id?.let { id ->
                                viewModel.toggleLyricsTrackOffsetScope(id, useTrack)
                            }
                        },
                        onAdjustLyricsFontSizeSp = { viewModel.adjustLyricsFontSizeSp(it) },
                        onSetLyricsFontSizeSp = { viewModel.setLyricsFontSizeSp(it) },
                        onSetLyricsFontWeight = { viewModel.setLyricsFontWeight(it) },
                        onSetLyricsTextAlign = { viewModel.setLyricsTextAlign(it) },
                        onSetLyricsLineSpacing = { viewModel.setLyricsLineSpacing(it) },
                        onResetLyricsFontSize = { viewModel.resetLyricsFontSizeSp() },
                        onLyricsVisibilityChanged = { viewModel.setLyricsVisible(it) },
                        playbackSpeed = playbackSpeed,
                        isPitchLock = isPitchLock,
                        onSetPlaybackSpeed = { viewModel.setPlaybackSpeed(it) },
                        onTogglePitchLock = { viewModel.togglePitchLock(it) },
                        onResetPlaybackSpeed = { viewModel.resetPlaybackSpeed() },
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
                        onLockUnityVolume = { viewModel.restoreUnityVolume() },
                        onToggleVolumeAntiClippingGuard = { viewModel.toggleVolumeAntiClippingGuard(it) },
                        onOpenDeviceCapabilities = {
                            viewModel.refreshDeviceCapabilities()
                            showDeviceCapabilitiesSheet = true
                        },
                        onOpenQueue = { showQueueSheet = true },
                        onBackClick = { viewModel.selectTab(ScreenTab.LIBRARY) },
                        isRadioView = isRadioDeckSelected,
                        radioState = radioState,
                        radioStations = filteredRadioStations,
                        radioCategory = radioCategory,
                        radioSearchQuery = radioSearchQuery,
                        isRadioDirectoryLoading = radioDirectoryLoading,
                        showIncompatibleRadioStations = showIncompatibleRadioStations,
                        onSwitchViewMode = { viewModel.setRadioDeckSelected(it) },
                        onSelectRadioCategory = { viewModel.selectRadioCategory(it) },
                        onRadioSearchQueryChange = { viewModel.setRadioSearchQuery(it) },
                        onRadioSearchSubmit = { viewModel.searchRadioStationsLive(it) },
                        onRefreshRadioDirectory = { viewModel.refreshRadioDirectory() },
                        onToggleShowIncompatibleStations = { viewModel.setShowIncompatibleRadioStations(it) },
                        onPlayRadioStation = { viewModel.playRadioStation(it) },
                        onToggleRadioFavorite = { viewModel.toggleRadioFavorite(it) },
                        onSkipNextRadioStation = { viewModel.skipNextRadioStation() },
                        onSkipPreviousRadioStation = { viewModel.skipPreviousRadioStation() },
                        onStopRadio = { viewModel.stopRadioPlayback() },
                        onSetRadioDataLimitEnabled = { viewModel.setRadioDataLimiterEnabled(it) },
                        onUpdateRadioDataLimitConfig = { amt, u, sc, per ->
                            viewModel.updateRadioDataLimiterConfig(amt, u, sc, per)
                        },
                        onResetRadioDataUsage = { viewModel.resetRadioDataLimiterUsage() }
                    )
                }

                ScreenTab.LIBRARY -> {
                    LibraryScreen(
                        tracks = displayedTracks,
                        playlists = playlists,
                        currentTrack = currentTrack,
                        isPlaying = isPlaying,
                        rawArtworkEnabled = settings.isRawCoverArtEnabled,
                        searchQuery = searchQuery,
                        selectedCategory = selectedLibraryCategory,
                        onSelectCategory = { viewModel.selectLibraryCategory(it) },
                        sortOption = librarySortOption,
                        isSortAscending = isLibrarySortAscending,
                        onSortOptionChange = { viewModel.setLibrarySortOption(it) },
                        onToggleSortDirection = { viewModel.toggleLibrarySortDirection() },
                        libraryFilter = libraryFilter,
                        onLibraryFilterChange = { viewModel.setLibraryFilter(it) },
                        categoryGridLayouts = categoryGridLayouts,
                        onToggleCategoryLayout = { viewModel.toggleLibraryLayout(it) },
                        detailBackStack = libraryBackStack,
                        onPushDetail = { viewModel.pushLibraryDetail(it) },
                        onPopDetail = { viewModel.popLibraryDetail() },
                        getCategoryListState = { viewModel.getCategoryListState(it) },
                        getCategoryGridState = { viewModel.getCategoryGridState(it) },
                        getDetailListState = { viewModel.getDetailListState(it) },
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
                            viewModel.playTrackList(list, idx)
                        },
                        onScanClick = { showScanDialog = true },
                        recentTrackIds = recentTrackIds,
                        recentSearchQueries = recentSearchQueries,
                        onRecordSearchQuery = { viewModel.recordSearchQuery(it) },
                        onClearSearchHistory = { viewModel.clearRecentSearchQueries() },
                        onOpenLibraryStudio = { showMaterialYouLibraryStudio = true }
                    )
                }

                ScreenTab.ACOUSTICS -> {
                    val activeRate = currentTrack?.sampleRate?.takeIf { it > 0 } ?: 48000
                    AcousticsScreen(
                        dspSettings = dspSettings,
                        presets = dspPresets,
                        stemSettings = stemSettings,
                        dspClipTelemetry = dspClipTelemetry,
                        dynamicsTelemetry = dynamicsTelemetry,
                        analysisSnapshot = analysisSnapshot,
                        firSummary = firSummary,
                        presetNotes = presetNotes,
                        activeSampleRateHz = activeRate,
                        onUpdateDspSettings = { viewModel.updateDspSettings(it) },
                        onToggleAntiClipping = { viewModel.toggleAntiClipping(it) },
                        onSaveCustomPreset = { name, s -> viewModel.saveCustomPreset(name, s) },
                        onSaveCustomPresetDetailed = { name, cat, s, notes ->
                            viewModel.saveCustomPreset(name, s, cat, notes)
                        },
                        onDeleteCustomPreset = { viewModel.deleteCustomPreset(it) },
                        onApplyDspPreset = { viewModel.applyDspPreset(it) },
                        onDuplicatePreset = { src, name -> viewModel.duplicatePreset(src, name) },
                        onRenameCustomPreset = { id, newName -> viewModel.renameCustomPreset(id, newName) },
                        onUpdatePresetNote = { preset, _, notes ->
                            if (preset != null) {
                                viewModel.updatePresetNotes(preset, notes)
                            }
                        },
                        onRestoreFactoryPresets = { viewModel.restoreFactoryPresets() },
                        onImportCustomFirWav = { uriStr, name -> viewModel.importCustomFirWav(uriStr, name) },
                        onResetEqBands = { viewModel.resetDspEqBands() },
                        onResetFirConfiguration = { viewModel.resetDspFirConfiguration() },
                        onResetDynamicsSettings = { viewModel.resetDspDynamics() },
                        onResetSpatialSettings = { viewModel.resetDspSpatial() },
                        onResetSelectedProcessor = { viewModel.resetDspSelectedProcessor(it) },
                        onResetCurrentPresetParameters = { viewModel.resetDspCurrentPresetParameters() },
                        onResetAllDspSettings = { viewModel.resetAllDspSettings() },
                        onUpdateStemSettings = { viewModel.updateStemSettings(it) },
                        onResetStemNeutral = { viewModel.resetStemSettingsNeutral() },
                        spatialRuntimeState = spatialRuntimeState,
                        onLoadCustomSofa = { uri, name -> viewModel.loadCustomSofaUri(uri, name) },
                        onClearCustomSofa = { viewModel.clearCustomSofa() },
                        onRecenterHeadTracking = { viewModel.recenterHeadTracking() },
                        spectralTelemetry = spectralTelemetry,
                        spectralConfig = spectralConfig,
                        spectralFrozen = spectralFrozen,
                        onCopySpectralWaterfallPixels = { viewModel.copySpectralWaterfallPixels(it) },
                        onSampleSpectralCursor = { x, y -> viewModel.sampleSpectralCursor(x, y) },
                        onUpdateSpectralConfig = { viewModel.updateSpectralConfig(it) },
                        onToggleSpectralFreeze = { viewModel.setSpectralFrozen(it) },
                        onResetSpectralPeakHold = { viewModel.resetSpectralPeakHold() },
                        firDiagnostics = firDiagnostics,
                        onRetryCustomFir = { viewModel.retryPendingCustomFirImport() },
                        onConfirmResampledCustomFir = { viewModel.confirmResampledCustomFirCopy() },
                        onDismissCustomFirWarning = { viewModel.dismissCustomFirWarning() },
                        onRerunFirBenchmark = { viewModel.rerunAdaptiveFirBenchmark() },
                        isSimpleMode = settings.isSimpleModeEnabled,
                        isCinencciSoundEnabled = settings.isCinencciSoundEnabled,
                        onToggleCinencciSound = { viewModel.toggleCinencciSound(it) },
                        onSwitchToStudioMode = { viewModel.toggleSimpleMode(false) },
                        activeOutputDevice = activeAudioOutputDevice,
                        deviceEqProfiles = deviceEqProfiles,
                        isDeviceEqAutoSwitchEnabled = isDeviceEqAutoSwitchEnabled,
                        onToggleDeviceEqAutoSwitch = { viewModel.toggleDeviceEqAutoSwitch(it) },
                        onAssignPresetToDevice = { dev, preset -> viewModel.assignPresetToDevice(dev, preset) },
                        onAssignCurrentPresetToActiveDevice = { viewModel.assignCurrentPresetToActiveDevice() },
                        onToggleDeviceProfileAutoApply = { key, enabled -> viewModel.toggleDeviceProfileAutoApply(key, enabled) },
                        onRemoveDeviceEqProfile = { viewModel.removeDeviceEqProfile(it) },
                        onApplyDeviceEqProfile = { viewModel.applyDeviceEqProfile(it) }
                    )
                }

                ScreenTab.SETTINGS -> {
                    SettingsScreen(
                        settings = settings,
                        streamLockdownStatus = streamLockdownStatus,
                        rawCoverArtReport = rawCoverArtReport,
                        autoScanSelectedFoldersOnStartup = autoScanSelectedFoldersOnStartup,
                        onToggleAutoScanSelectedFoldersOnStartup = {
                            viewModel.setAutoScanSelectedFoldersOnStartup(it)
                        },
                        onThemeModeChange = { viewModel.setThemeMode(it) },
                        onToggleRawCoverArt = { viewModel.toggleRawCoverArt(it) },
                        isAccelerometerAvailable = viewModel.isAccelerometerAvailable,
                        onToggleShakeToShuffle = { viewModel.toggleShakeToShuffle(it) },
                        onShakeSensitivityChange = { viewModel.setShakeSensitivity(it) },
                        onToggleStreamLockdown = { viewModel.toggleStreamLockdown(it) },
                        onToggleStreamLockdownMuteAlarms = { viewModel.toggleStreamLockdownMuteAlarms(it) },
                        onRefreshStreamLockdownPermission = { viewModel.refreshStreamLockdownPermission() },
                        isBluetoothActive = isBluetoothActive,
                        bluetoothDeviceName = connectedBluetoothDevice?.name,
                        onOpenBluetoothSheet = { showBluetoothSheet = true },
                        isUsbAudioConnected = usbAudioDeviceState.isConnected,
                        usbDeviceName = usbAudioDeviceState.productName,
                        usbBitPerfectStatusLabel = usbAudioDeviceState.bitPerfectStatus.label,
                        genericDriverDiagnostics = genericDriverDiagnostics,
                        onRequestUsbGenericPermission = { viewModel.requestUsbGenericPermission() },
                        onToggleGenericUsbHardwareVolume = { viewModel.toggleGenericUsbHardwareVolume(it) },
                        onOpenUsbAudioSheet = {
                            viewModel.refreshUsbAudio()
                            showUsbAudioSheet = true
                        },
                        activeRouteSummary = "${capabilityReport.summary.activeRouteLabel} • ${capabilityReport.summary.frameworkReportedCapability}",
                        onOpenDeviceCapabilities = {
                            viewModel.refreshDeviceCapabilities()
                            showDeviceCapabilitiesSheet = true
                        },
                        onOutputEngineChange = { viewModel.setOutputEngine(it) },
                        onToggleBitPerfect = { viewModel.toggleBitPerfect(it) },
                        onToggleRawPcm = { viewModel.toggleRawPcm(it) },
                        onToggleMmapExclusive = { viewModel.toggleMmapExclusive(it) },
                        onToggleBypassDsp = { viewModel.toggleBypassDsp(it) },
                        onToggleGapless = { viewModel.toggleGapless(it) },
                        onDsdPlaybackModeChange = { viewModel.setDsdPlaybackMode(it) },
                        onAdaptiveNoiseShapingModeChange = { viewModel.setAdaptiveNoiseShapingMode(it) },
                        onLatencyProfileChange = { viewModel.setLatencyProfile(it) },
                        adaptiveDmaPlanSummary = adaptiveDmaPlan.summary,
                        onToggleAdaptiveDmaBuffer = { viewModel.toggleAdaptiveDmaBuffer(it) },
                        onToggleBypassVolume = { viewModel.toggleBypassAndroidVolume(it) },
                        diagnostics = streamDiagnostics,
                        signalPath = signalPath,
                        statusPresentation = statusPresentation,
                        onTransferEngineToggle = { viewModel.setTransferEngineEnabled(it) },
                        onTransferEngineModeChange = { viewModel.setTransferEngineMode(it) },
                        onRoutingPreferenceChange = { viewModel.setAudioRoutingPreference(it) },
                        onResetBufferConfiguration = { viewModel.resetBufferConfiguration() },
                        onResetAudioRoutingPreferences = { viewModel.resetAudioRoutingPreferences() },
                        onResetTransferEngineConfiguration = { viewModel.resetTransferEngineConfiguration() },
                        onResetAndroidBypassRequests = { viewModel.resetAndroidBypassRequests() },
                        onResetAllEngineSettings = { viewModel.resetAllEngineSettings() },
                        onRerunFirBenchmark = { viewModel.rerunAdaptiveFirBenchmark() },
                        onOpenMaterialYouStudio = { showMaterialYouStudio = true },
                        onToggleSimpleMode = { viewModel.toggleSimpleMode(it) },
                        onToggleArtworkDim = { viewModel.toggleNowPlayingArtworkDim(it) },
                        previewTrack = currentTrack,
                        onArtworkVisibilityModeChange = { viewModel.setArtworkVisibilityMode(it) },
                        onArtworkDarknessLevelChange = { viewModel.setArtworkDarknessLevel(it) },
                        onToggleShowArtwork = { viewModel.toggleShowNowPlayingArtwork(it) },
                        onStartApplicationTour = {
                            onboardingStepIndex = 0
                            onboardingDontShowAgain = onboardingPrefs.dontShowAgain
                            onboardingStage = com.example.ui.components.OnboardingStage.TOUR
                        },
                        backupStatusMessage = backupStatusMessage,
                        isBackupBusy = isBackupBusy,
                        isBackupError = isBackupError,
                        onExportBackupUri = { viewModel.exportBackupToUri(it) },
                        onImportBackupUri = { viewModel.importBackupFromUri(it) }
                    )
                }
            }
        }
            }
        }

        AnimatedVisibility(
            visible = showMaterialYouStudio,
            enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut()
        ) {
            MaterialYouStudioSheet(
                activeConfig = materialYouConfig,
                profiles = materialYouProfiles,
                activeProfileId = activeMaterialYouProfileId,
                currentTrack = currentTrack,
                isPlaying = isPlaying,
                onConfigChange = { viewModel.updateMaterialYouConfig(it) },
                onRestoreDefault = { viewModel.restoreDefaultMaterialYou() },
                onApplyProfile = { viewModel.applyMaterialYouProfile(it) },
                onSaveProfile = { name, cfg ->
                    viewModel.updateMaterialYouConfig(cfg, refreshWidgets = false)
                    viewModel.saveMaterialYouProfile(name)
                },
                onUpdateProfile = { id, cfg ->
                    viewModel.updateMaterialYouConfig(cfg, refreshWidgets = false)
                    viewModel.updateMaterialYouProfile(id)
                },
                onDuplicateProfile = { id, name -> viewModel.duplicateMaterialYouProfile(id, name) },
                onRenameProfile = { id, name -> viewModel.renameMaterialYouProfile(id, name) },
                onDeleteProfile = { viewModel.deleteMaterialYouProfile(it) },
                onExportJson = { viewModel.exportMaterialYouJson(it) },
                onImportJson = { viewModel.importMaterialYouJson(it) },
                onSelectAppIcon = { viewModel.selectAppIconVariant(it) },
                onRefreshWidgets = { viewModel.refreshHomeWidgets() },
                onOpenLibraryStudio = { showMaterialYouLibraryStudio = true },
                onDismiss = { showMaterialYouStudio = false }
            )
        }

        AnimatedVisibility(
            visible = showMaterialYouLibraryStudio,
            enter = slideInVertically(initialOffsetY = { it / 6 }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it / 6 }) + fadeOut()
        ) {
            MaterialYouLibraryStudioSheet(
                activeConfig = materialYouConfig,
                sampleTracks = displayedTracks,
                onConfigChange = { viewModel.updateMaterialYouConfig(it) },
                onDismiss = { showMaterialYouLibraryStudio = false }
            )
        }

        com.example.ui.components.OnboardingWelcomeOverlay(
            visible = onboardingStage == com.example.ui.components.OnboardingStage.WELCOME,
            dontShowAgain = onboardingDontShowAgain,
            onToggleDontShowAgain = { checked ->
                onboardingDontShowAgain = checked
                onboardingPrefs.dontShowAgain = checked
            },
            onStartTour = {
                onboardingStepIndex = 0
                onboardingStage = com.example.ui.components.OnboardingStage.TOUR
            },
            onSkip = {
                onboardingPrefs.hasCompletedTour = false
                onboardingStage = com.example.ui.components.OnboardingStage.HIDDEN
            }
        )

        com.example.ui.components.InteractiveNavigationTourOverlay(
            visible = onboardingStage == com.example.ui.components.OnboardingStage.TOUR,
            steps = onboardingSteps,
            currentStepIndex = onboardingStepIndex,
            anchorRegistry = onboardingAnchorRegistry,
            dontShowAgain = onboardingDontShowAgain,
            onToggleDontShowAgain = { checked ->
                onboardingDontShowAgain = checked
                onboardingPrefs.dontShowAgain = checked
            },
            onPrevious = {
                if (onboardingStepIndex > 0) onboardingStepIndex -= 1
            },
            onNext = {
                if (onboardingStepIndex < onboardingSteps.lastIndex) onboardingStepIndex += 1
            },
            onSkipTour = {
                onboardingStage = com.example.ui.components.OnboardingStage.HIDDEN
            },
            onFinishTour = {
                onboardingPrefs.hasCompletedTour = true
                onboardingStage = com.example.ui.components.OnboardingStage.HIDDEN
            }
        )
    }
    }
}
