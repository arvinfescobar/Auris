package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.LazyGridState
import com.example.audio.dsp.AudioAnalysisSnapshot
import com.example.audio.dsp.DspClipTelemetry
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.dsp.DspPresetRepository
import com.example.audio.dsp.DspProcessorStage
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.DynamicsTelemetry
import com.example.audio.dsp.FirEngineDiagnostics
import com.example.audio.dsp.FirImpulseSummary
import com.example.audio.engine.AppThemeMode
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.AudioRoutingPreference
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.BookmarkPlaybackState
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.SignalPathInfo
import com.example.audio.engine.StreamLockdownStatus
import com.example.audio.engine.TransferEngineMode
import com.example.audio.radio.DataLimitUnit
import com.example.audio.radio.DataResetPeriod
import com.example.audio.radio.DataTrackingScope
import com.example.audio.radio.RadioCategory
import com.example.audio.radio.RadioPlaybackState
import com.example.audio.radio.RadioStation
import com.example.audio.stems.StemSettings
import com.example.audio.usb.GenericDriverDiagnostics
import com.example.audio.usb.UsbAudioDeviceInfo
import com.example.data.art.RawArtworkCapabilityReport
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.audio.spatial.SpatialRuntimeState
import com.example.data.db.AppDatabase
import com.example.data.model.Track
import com.example.data.model.TrackBookmark
import com.example.data.repository.MediaRepository
import com.example.data.repository.ScanResult
import com.example.data.scanner.HybridScanProgress
import com.example.data.scanner.ScanStage
import com.example.data.scanner.StageStatus
import com.example.ui.screens.LibraryCategory
import com.example.ui.screens.LibraryDetailScreen
import com.example.ui.theme.materialyou.AppIconSwitcher
import com.example.ui.theme.materialyou.AppIconVariant
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouProfile
import com.example.ui.theme.materialyou.MaterialYouRepository
import com.example.ui.theme.materialyou.ProfileImportResult
import com.example.ui.widget.CinencciMusicWidgetProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class ScreenTab {
    NOW_PLAYING,
    LIBRARY,
    ACOUSTICS,
    SETTINGS
}

enum class LibraryFilter {
    ALL,
    HI_RES_ONLY
}

enum class LibrarySortOption(val label: String) {
    TITLE("Title"),
    ARTIST("Artist"),
    ALBUM("Album"),
    SAMPLE_RATE("Sample Rate"),
    DURATION("Duration"),
    TRACK_NUMBER("Track #")
}

data class ScanProgressState(
    val isScanning: Boolean = false,
    val filesScanned: Int = 0,
    val currentFile: String = ""
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application)
    val audioEngine = AudioEngine(application)
    private val repository = MediaRepository(
        context = application,
        trackDao = database.trackDao(),
        playlistDao = database.playlistDao(),
        bookmarkDao = database.trackBookmarkDao(),
        isPlaybackActive = { audioEngine.isPlaying.value }
    )
    val dspPresetRepository = DspPresetRepository(database.dspPresetDao())
    val materialYouRepo = MaterialYouRepository(application)

    val materialYouConfig: StateFlow<MaterialYouConfig> = materialYouRepo.activeConfig
    val materialYouProfiles: StateFlow<List<MaterialYouProfile>> = materialYouRepo.profiles
    val activeMaterialYouProfileId: StateFlow<String> = materialYouRepo.activeProfileId
    private val _materialYouNotice = MutableStateFlow<String?>(null)
    val materialYouNotice: StateFlow<String?> = _materialYouNotice.asStateFlow()

    private val prefs = application.getSharedPreferences("cinencci_preferences", Context.MODE_PRIVATE).also { target ->
        if (!target.contains("cinencci_prefs_migrated")) {
            val legacy = application.getSharedPreferences("auris_preferences", Context.MODE_PRIVATE)
            if (legacy.all.isNotEmpty()) {
                val ed = target.edit()
                for ((k, v) in legacy.all) {
                    when (v) {
                        is Boolean -> ed.putBoolean(k, v)
                        is Int -> ed.putInt(k, v)
                        is Long -> ed.putLong(k, v)
                        is Float -> ed.putFloat(k, v)
                        is String -> ed.putString(k, v)
                        is Set<*> -> @Suppress("UNCHECKED_CAST") ed.putStringSet(k, v as Set<String>)
                    }
                }
                ed.putBoolean("cinencci_prefs_migrated", true).apply()
            } else {
                target.edit().putBoolean("cinencci_prefs_migrated", true).apply()
            }
        }
    }

    private val _currentTab = MutableStateFlow(ScreenTab.LIBRARY)
    val currentTab: StateFlow<ScreenTab> = _currentTab.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _recentTrackIds = MutableStateFlow(loadRecentTrackIds())
    val recentTrackIds: StateFlow<List<Long>> = _recentTrackIds.asStateFlow()

    private val _recentSearchQueries = MutableStateFlow(loadRecentSearchQueries())
    val recentSearchQueries: StateFlow<List<String>> = _recentSearchQueries.asStateFlow()

    // Hoisted Library Navigation & View State (survives detail navigation & bottom tab switching)
    private val _selectedLibraryCategory = MutableStateFlow(LibraryCategory.TRACKS)
    val selectedLibraryCategory: StateFlow<LibraryCategory> = _selectedLibraryCategory.asStateFlow()

    private val _librarySortOption = MutableStateFlow(LibrarySortOption.TITLE)
    val librarySortOption: StateFlow<LibrarySortOption> = _librarySortOption.asStateFlow()

    private val _isLibrarySortAscending = MutableStateFlow(true)
    val isLibrarySortAscending: StateFlow<Boolean> = _isLibrarySortAscending.asStateFlow()

    private val _categoryGridLayouts = MutableStateFlow(
        mapOf(
            LibraryCategory.TRACKS to false,
            LibraryCategory.ALBUMS to true,
            LibraryCategory.ARTISTS to false,
            LibraryCategory.PLAYLISTS to false,
            LibraryCategory.FOLDERS to false
        )
    )
    val categoryGridLayouts: StateFlow<Map<LibraryCategory, Boolean>> = _categoryGridLayouts.asStateFlow()

    private val _libraryBackStack = MutableStateFlow<List<LibraryDetailScreen>>(emptyList())
    val libraryBackStack: StateFlow<List<LibraryDetailScreen>> = _libraryBackStack.asStateFlow()

    // Persistent scroll positions keyed by category and detail route
    private val categoryListStates = mutableMapOf<LibraryCategory, LazyListState>()
    private val categoryGridStates = mutableMapOf<LibraryCategory, LazyGridState>()
    private val detailListStates = mutableMapOf<String, LazyListState>()

    fun getCategoryListState(category: LibraryCategory): LazyListState =
        categoryListStates.getOrPut(category) { LazyListState() }

    fun getCategoryGridState(category: LibraryCategory): LazyGridState =
        categoryGridStates.getOrPut(category) { LazyGridState() }

    fun getDetailListState(detailKey: String): LazyListState =
        detailListStates.getOrPut(detailKey) { LazyListState() }

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _hybridScanProgress = MutableStateFlow(HybridScanProgress())
    val hybridScanProgress: StateFlow<HybridScanProgress> = _hybridScanProgress.asStateFlow()

    private val _safTreeUris = MutableStateFlow<List<String>>(
        (prefs.getStringSet("saf_tree_uris", emptySet()) ?: emptySet()).sorted()
    )
    val safTreeUris: StateFlow<List<String>> = _safTreeUris.asStateFlow()

    private val _autoScanSelectedFoldersOnStartup = MutableStateFlow(
        prefs.getBoolean(KEY_AUTO_SCAN_STARTUP, false)
    )
    val autoScanSelectedFoldersOnStartup: StateFlow<Boolean> =
        _autoScanSelectedFoldersOnStartup.asStateFlow()

    private val _selectedScanFolders = MutableStateFlow(loadInitialSelectedScanFolders())
    val selectedScanFolders: StateFlow<List<String>> = _selectedScanFolders.asStateFlow()

    private val _selectedSafScanUris = MutableStateFlow(loadInitialSelectedSafScanUris())
    val selectedSafScanUris: StateFlow<List<String>> = _selectedSafScanUris.asStateFlow()

    private var hasEvaluatedColdBootAutoScan = false

    private var activeScanJob: Job? = null
    private var drBackgroundJob: Job? = null
    private val inFlightDrKeys = java.util.Collections.synchronizedSet(HashSet<String>())
    private val drAnalysisMutex = kotlinx.coroutines.sync.Mutex()

    private val _lastScanResult = MutableStateFlow<ScanResult?>(null)
    val lastScanResult: StateFlow<ScanResult?> = _lastScanResult.asStateFlow()

    private val _scanBannerText = MutableStateFlow<String?>(null)
    val scanBannerText: StateFlow<String?> = _scanBannerText.asStateFlow()

    // Folder and format filtering state (Persistent across app restarts)
    private val _hiddenFolderPaths = MutableStateFlow<Set<String>>(
        prefs.getStringSet("hidden_folders", emptySet()) ?: emptySet()
    )
    val hiddenFolderPaths: StateFlow<Set<String>> = _hiddenFolderPaths.asStateFlow()

    private val _enabledFormats = MutableStateFlow<Set<String>>(
        prefs.getStringSet("enabled_formats", emptySet()) ?: emptySet()
    )
    val enabledFormats: StateFlow<Set<String>> = _enabledFormats.asStateFlow()

    // Observable audio engine state
    val currentTrack: StateFlow<Track?> = audioEngine.currentTrack
    val isPlaying: StateFlow<Boolean> = audioEngine.isPlaying
    val playbackLifecycleState: StateFlow<com.example.audio.engine.PlaybackLifecycleState> = audioEngine.lifecycleState
    val statusPresentation: StateFlow<com.example.audio.engine.PlaybackStatusPresentation> = audioEngine.statusPresentation
    val playbackPositionMs: StateFlow<Long> = audioEngine.playbackPositionMs
    val durationMs: StateFlow<Long> = audioEngine.durationMs
    val spectrumBands: StateFlow<FloatArray> = audioEngine.spectrumBands
    val vuMeterLeftDb: StateFlow<Float> = audioEngine.vuMeterLeftDb
    val vuMeterRightDb: StateFlow<Float> = audioEngine.vuMeterRightDb
    val signalPath: StateFlow<SignalPathInfo> = audioEngine.signalPath
    val streamDiagnostics: StateFlow<com.example.audio.engine.AudioEngineDiagnostics> = audioEngine.streamDiagnostics
    val capabilityReport: StateFlow<com.example.audio.capabilities.DeviceAudioCapabilityReport> = audioEngine.capabilityReport
    fun refreshDeviceCapabilities() = audioEngine.refreshDeviceCapabilities()
    val audioFocusState: StateFlow<String> = audioEngine.audioFocusState
    val audiophileSettings: StateFlow<AudiophileSettings> = audioEngine.settings
    val genericDriverDiagnostics: StateFlow<GenericDriverDiagnostics> = audioEngine.genericDriverDiagnostics
    val isExternalAudioOutputConnected: StateFlow<Boolean> = audioEngine.isExternalAudioOutputConnected
    val activeDspSummary: StateFlow<String> = audioEngine.activeDspSummary
    val isGaplessPreloaded: StateFlow<Boolean> = audioEngine.isGaplessPreloaded
    val playbackQueue: StateFlow<List<Track>> = audioEngine.playbackQueue
    val playedQueueTrackIds: StateFlow<Set<Long>> = audioEngine.playedQueueTrackIds
    val playbackError: StateFlow<String?> = audioEngine.playbackError
    fun clearPlaybackError() = audioEngine.clearPlaybackError()

    // Internet Radio Streaming
    val radioState: StateFlow<RadioPlaybackState> = audioEngine.radioState
    val radioStations: StateFlow<List<RadioStation>> = audioEngine.radioStations
    val radioFavoriteStations: StateFlow<List<RadioStation>> = audioEngine.radioFavoriteStations
    val radioRecentStations: StateFlow<List<RadioStation>> = audioEngine.radioRecentStations
    val radioCategory: StateFlow<RadioCategory> = audioEngine.radioCategory
    val radioSearchQuery: StateFlow<String> = audioEngine.radioSearchQuery
    val radioDirectoryLoading: StateFlow<Boolean> = audioEngine.radioDirectoryLoading
    val showIncompatibleRadioStations: StateFlow<Boolean> = audioEngine.showIncompatibleRadioStations

    private val _isRadioDeckSelected = MutableStateFlow(true)
    val isRadioDeckSelected: StateFlow<Boolean> = _isRadioDeckSelected.asStateFlow()

    val filteredRadioStations: StateFlow<List<RadioStation>> = combine(
        radioStations,
        radioFavoriteStations,
        radioRecentStations,
        radioCategory,
        radioSearchQuery,
        showIncompatibleRadioStations
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val stations = values[0] as List<RadioStation>
        @Suppress("UNCHECKED_CAST")
        val favorites = values[1] as List<RadioStation>
        @Suppress("UNCHECKED_CAST")
        val recents = values[2] as List<RadioStation>
        val category = values[3] as RadioCategory
        val query = values[4] as String
        val showIncompatible = values[5] as Boolean
        val source = when (category) {
            RadioCategory.FAVORITES -> favorites
            RadioCategory.RECENT -> recents
            else -> stations
        }
        source.filter { st ->
            (showIncompatible || st.isCompatible) &&
                st.matchesCategory(category) &&
                st.matchesQuery(query)
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    // Playback modes, sleep timer & analog volume
    val repeatMode = audioEngine.repeatMode
    val isShuffle = audioEngine.isShuffle
    val nextTrackInQueue: StateFlow<Track?> = combine(
        playbackQueue,
        playedQueueTrackIds,
        repeatMode
    ) { queue, playedIds, mode ->
        if (queue.isEmpty()) return@combine null
        when (mode) {
            com.example.audio.engine.PlaybackRepeatMode.REPEAT_ALL ->
                if (queue.size > 1) queue[1] else queue.firstOrNull()
            com.example.audio.engine.PlaybackRepeatMode.REPEAT_ONE ->
                queue.firstOrNull()
            com.example.audio.engine.PlaybackRepeatMode.PLAY_THEN_STOP ->
                null
            com.example.audio.engine.PlaybackRepeatMode.REPEAT_OFF ->
                queue.drop(1).firstOrNull { !playedIds.contains(it.id) }
        }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = null
    )
    val sleepTimerRemainingSec = audioEngine.sleepTimerRemainingSec
    val analogVolumeFraction = audioEngine.analogVolumeFraction
    val analogVolumeDb = audioEngine.analogVolumeDb
    val volumeGuardAttenuationDb = audioEngine.volumeGuardAttenuationDb

    // Lyrics Modal Visibility (hoisted so BottomNavBar hides during modal lyrics)
    private val _isLyricsVisible = MutableStateFlow(false)
    val isLyricsVisible: StateFlow<Boolean> = _isLyricsVisible.asStateFlow()
    fun setLyricsVisible(visible: Boolean) {
        _isLyricsVisible.value = visible
    }

    // Stream Lockdown & Raw Cover Art hardware evaluation
    val streamLockdownStatus: StateFlow<StreamLockdownStatus> = audioEngine.streamLockdownStatus
    val rawCoverArtReport: StateFlow<RawArtworkCapabilityReport> = audioEngine.rawCoverArtReport
    fun refreshRawArtworkCapability() = audioEngine.refreshRawArtworkCapability()

    // A/B Playback Loop & Sequential Bookmark Playback
    val isLoopActive = audioEngine.isLoopActive
    val loopStartMs = audioEngine.loopStartMs
    val loopEndMs = audioEngine.loopEndMs
    val bookmarkPlaybackState: StateFlow<BookmarkPlaybackState> = audioEngine.bookmarkPlaybackState

    fun setLoopA(timeMs: Long) = audioEngine.setLoopA(timeMs)
    fun setLoopB(timeMs: Long) = audioEngine.setLoopB(timeMs)
    fun toggleLoopActive(active: Boolean) = audioEngine.toggleLoopActive(active)
    fun clearLoop() = audioEngine.clearLoop()
    fun nudgeLoopA(deltaMs: Long) = audioEngine.nudgeLoopA(deltaMs)
    fun nudgeLoopB(deltaMs: Long) = audioEngine.nudgeLoopB(deltaMs)
    fun setAbLoopPreampDb(db: Float) = audioEngine.setAbLoopPreampDb(db)
    fun playAllBookmarks(bookmarks: List<TrackBookmark>) = audioEngine.playAllBookmarks(bookmarks)
    fun stopBookmarkPlayback() = audioEngine.stopBookmarkPlayback()

    // Playback Speed with Pitch Lock
    val playbackSpeed = audioEngine.playbackSpeed
    val isPitchLock = audioEngine.isPitchLock

    fun setPlaybackSpeed(speed: Float) = audioEngine.setPlaybackSpeed(speed)
    fun togglePitchLock(enabled: Boolean) = audioEngine.togglePitchLock(enabled)
    fun resetPlaybackSpeed() = audioEngine.resetPlaybackSpeed()

    // 4-Stem Audio Source Separation
    val stemSettings: StateFlow<StemSettings> = audioEngine.stemSettings
    val adaptiveDmaPlan = audioEngine.adaptiveDmaPlan
    fun updateStemSettings(settings: StemSettings) = audioEngine.updateStemSettings(settings)
    fun resetStemSettingsNeutral() = audioEngine.resetStemSettingsNeutral()

    // Track Bookmarks
    fun getBookmarksForTrack(signatureHash: String) = repository.getBookmarksForTrack(signatureHash)

    fun saveBookmark(
        trackId: Long,
        signatureHash: String,
        name: String,
        timestampMs: Long,
        endTimestampMs: Long? = null
    ) {
        viewModelScope.launch {
            repository.saveBookmark(trackId, signatureHash, name, timestampMs, endTimestampMs)
        }
    }

    fun updateBookmark(bookmark: TrackBookmark) {
        viewModelScope.launch {
            repository.updateBookmark(bookmark)
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch {
            repository.deleteBookmark(id)
        }
    }

    // Queue & Playlist track reordering ("Play as" position input)
    fun moveQueueTrackToPosition(fromIndex: Int, targetPosition1Based: Int) {
        audioEngine.moveQueueTrackToPosition(fromIndex, targetPosition1Based)
    }

    fun movePlaylistTrackToPosition(playlistId: Long, trackId: Long, targetPosition1Based: Int) {
        viewModelScope.launch {
            val tracks = repository.getTracksForPlaylist(playlistId).firstOrNull() ?: return@launch
            val ids = tracks.map { it.id }.toMutableList()
            val fromIndex = ids.indexOf(trackId)
            if (fromIndex >= 0) {
                ids.removeAt(fromIndex)
                val targetIndex = (targetPosition1Based - 1).coerceIn(0, ids.size)
                ids.add(targetIndex, trackId)
                repository.reorderPlaylistTracks(playlistId, ids)
            }
        }
    }

    // DSP Engine State & Presets
    val dspSettings: StateFlow<DspSettings> = audioEngine.dspSettings
    val dspClipTelemetry: StateFlow<DspClipTelemetry> = audioEngine.dspClipTelemetry
    val dynamicsTelemetry: StateFlow<DynamicsTelemetry> = audioEngine.dynamicsTelemetry
    val analysisSnapshot: StateFlow<AudioAnalysisSnapshot> = audioEngine.analysisSnapshot
    val spectralTelemetry = audioEngine.spectralObservatory.telemetry
    val spectralConfig = audioEngine.spectralObservatory.config
    val spectralFrozen = audioEngine.spectralObservatory.isFrozen

    fun updateSpectralConfig(transform: (com.example.audio.analysis.SpectralConfig) -> com.example.audio.analysis.SpectralConfig) {
        audioEngine.spectralObservatory.updateConfig(transform)
    }

    fun setSpectralFrozen(frozen: Boolean) {
        audioEngine.spectralObservatory.setFrozen(frozen)
    }

    fun resetSpectralPeakHold() {
        audioEngine.spectralObservatory.resetPeakHold()
    }

    fun copySpectralWaterfallPixels(outPixels: IntArray): Boolean {
        return audioEngine.spectralObservatory.copyWaterfallArgbPixels(outPixels)
    }

    fun sampleSpectralCursor(normX: Float, normY: Float): com.example.audio.analysis.SpectralObservatoryEngine.CursorMeasurement {
        return audioEngine.spectralObservatory.sampleCursorMeasurement(normX, normY)
    }
    val firSummary: StateFlow<FirImpulseSummary> = audioEngine.firSummary
    val firDiagnostics: StateFlow<FirEngineDiagnostics> = audioEngine.firDiagnostics
    val presetNotes: StateFlow<Map<String, String>> = audioEngine.presetNotes
    val dspPresets: StateFlow<List<DspPresetEntity>> = dspPresetRepository.allPresets.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun addToQueue(track: Track) = audioEngine.addToQueue(track)
    fun removeFromQueue(index: Int) = audioEngine.removeFromQueue(index)
    fun removeQueueIndices(indices: Set<Int>) = audioEngine.removeQueueIndices(indices)
    fun moveQueueIndicesNext(indices: Set<Int>) = audioEngine.moveQueueIndicesNext(indices)
    fun clearQueue() = audioEngine.clearQueue()
    fun cycleRepeatMode() = audioEngine.cycleRepeatMode()
    fun toggleShuffle() = audioEngine.toggleShuffle()
    fun shuffleCurrentPlaylist(triggeredByMotion: Boolean = false) = audioEngine.shuffleCurrentPlaylist(triggeredByMotion)
    val shuffleEventNotice = audioEngine.shuffleEventNotice
    val isAccelerometerAvailable: Boolean get() = audioEngine.isAccelerometerAvailable
    fun toggleShakeToShuffle(enabled: Boolean) = audioEngine.toggleShakeToShuffle(enabled)
    fun setShakeSensitivity(sensitivity: com.example.audio.engine.ShakeSensitivity) = audioEngine.setShakeSensitivity(sensitivity)
    fun setShakeMotionActive(active: Boolean) = audioEngine.setMotionDetectionActive(active)
    fun setSleepTimer(minutes: Int?) = audioEngine.setSleepTimer(minutes)
    fun setSleepTimerEndOfTrack() = audioEngine.setSleepTimerEndOfTrack()
    fun setAnalogVolume(fraction: Float) = audioEngine.setAnalogVolume(fraction)
    fun toggleVolumeAntiClippingGuard(enabled: Boolean) = audioEngine.toggleVolumeAntiClippingGuard(enabled)
    fun toggleSimpleMode(enabled: Boolean) = audioEngine.toggleSimpleMode(enabled)

    // Local JSON Backup & Restore
    private val backupManager by lazy {
        com.example.data.backup.CinencciBackupManager(
            context = getApplication(),
            prefsStore = com.example.audio.engine.EnginePreferencesStore(getApplication()),
            dspPresetDao = database.dspPresetDao(),
            playlistDao = database.playlistDao(),
            trackDao = database.trackDao(),
            radioCacheStore = com.example.audio.radio.RadioCacheStore(getApplication())
        )
    }

    private val _backupStatusMessage = MutableStateFlow<String?>(null)
    val backupStatusMessage: StateFlow<String?> = _backupStatusMessage.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _isBackupError = MutableStateFlow(false)
    val isBackupError: StateFlow<Boolean> = _isBackupError.asStateFlow()

    fun exportBackupToUri(uri: android.net.Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isBackupBusy.value = true
            _isBackupError.value = false
            _backupStatusMessage.value = null
            when (val res = backupManager.exportToUri(uri, audioEngine.settings.value)) {
                is com.example.data.backup.BackupOperationResult.Success -> {
                    val s = res.data
                    _backupStatusMessage.value =
                        "Backup saved: settings, ${s.customPresetsCount} preset(s), ${s.playlistsCount} playlist(s), ${s.radioFavoritesCount} radio favorite(s)."
                }
                is com.example.data.backup.BackupOperationResult.Error -> {
                    _isBackupError.value = true
                    _backupStatusMessage.value = res.message
                }
            }
            _isBackupBusy.value = false
        }
    }

    fun importBackupFromUri(uri: android.net.Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isBackupBusy.value = true
            _isBackupError.value = false
            _backupStatusMessage.value = null
            when (
                val res = backupManager.importFromUri(uri) { restored ->
                    audioEngine.updateSettings(restored)
                }
            ) {
                is com.example.data.backup.BackupOperationResult.Success -> {
                    val r = res.data
                    audioEngine.radioPlaybackManager.refreshFavoritesFromCache()
                    val missingNote = if (r.playlistTracksMissing > 0) " (${r.playlistTracksMissing} missing locally)" else ""
                    _backupStatusMessage.value =
                        "Restored: settings, ${r.presetsAdded} preset(s), ${r.playlistsRestored} playlist(s) (${r.playlistTracksMatched} tracks matched$missingNote), ${r.radioFavoritesAdded} radio favorite(s)."
                }
                is com.example.data.backup.BackupOperationResult.Error -> {
                    _isBackupError.value = true
                    _backupStatusMessage.value = res.message
                }
            }
            _isBackupBusy.value = false
        }
    }

    // DSP mutations
    fun updateDspSettings(settings: DspSettings) {
        audioEngine.updateDspSettings(settings)
    }

    fun toggleAntiClipping(enabled: Boolean) {
        audioEngine.toggleAntiClipping(enabled)
    }

    fun saveCustomPreset(
        name: String,
        settings: DspSettings,
        category: String = "Custom",
        notes: String = ""
    ) {
        viewModelScope.launch {
            val newId = dspPresetRepository.saveCustomPreset(name, category, settings, notes)
            val trimmed = name.trim().ifEmpty { "Custom Preset" }
            if (notes.isNotBlank()) {
                audioEngine.updatePresetNote(trimmed, notes)
            }
            audioEngine.updateDspSettings(
                audioEngine.dspSettings.value.copy(
                    activePresetId = newId,
                    activePresetName = trimmed
                )
            )
        }
    }

    fun renameCustomPreset(id: Long, newName: String) {
        viewModelScope.launch {
            dspPresetRepository.renameCustomPreset(id, newName)
            val trimmed = newName.trim()
            if (trimmed.isNotEmpty() && audioEngine.dspSettings.value.activePresetId == id) {
                audioEngine.updateDspSettings(
                    audioEngine.dspSettings.value.copy(activePresetName = trimmed)
                )
            }
        }
    }

    fun duplicatePreset(source: DspPresetEntity, newName: String) {
        viewModelScope.launch {
            val newId = dspPresetRepository.duplicatePreset(source, newName)
            val resolvedName = newName.trim().ifEmpty { "${source.name} Copy" }
            val applied = DspPresetRepository.resolvePresetSettings(
                source.copy(id = newId, name = resolvedName, isBuiltIn = false),
                dspSettings.value
            )
            updateDspSettings(applied)
        }
    }

    fun updatePresetNotes(preset: DspPresetEntity, notes: String) {
        viewModelScope.launch {
            dspPresetRepository.updatePresetNotes(preset.id, notes)
            audioEngine.updatePresetNote(preset.name, notes)
        }
    }

    fun restoreFactoryPresets() {
        viewModelScope.launch {
            dspPresetRepository.restoreFactoryPresets()
        }
    }

    fun deleteCustomPreset(id: Long) {
        viewModelScope.launch {
            dspPresetRepository.deleteCustomPreset(id)
        }
    }

    fun applyDspPreset(preset: DspPresetEntity) {
        val updated = dspPresetRepository.applyPresetToSettings(preset, dspSettings.value)
        updateDspSettings(updated)
    }

    fun importCustomFirWav(uriStr: String, displayName: String) {
        audioEngine.importCustomFirWav(uriStr, displayName)
    }

    fun retryPendingCustomFirImport() = audioEngine.retryPendingCustomFirImport()
    fun confirmResampledCustomFirCopy() = audioEngine.confirmResampledCustomFirCopy()
    fun dismissCustomFirWarning() = audioEngine.dismissCustomFirWarning()
    fun rerunAdaptiveFirBenchmark() = audioEngine.rerunAdaptiveFirBenchmark()

    val spatialRuntimeState: StateFlow<SpatialRuntimeState> = audioEngine.spatialRuntimeState

    fun loadCustomSofaUri(uri: Uri, displayName: String?) =
        audioEngine.loadCustomSofaUri(uri, displayName)

    fun clearCustomSofa() = audioEngine.clearCustomSofa()

    fun recenterHeadTracking() = audioEngine.recenterHeadTracking()

    fun resetDspEqBands() = audioEngine.resetDspEqBands()
    fun resetDspFirConfiguration() = audioEngine.resetDspFirConfiguration()
    fun resetDspDynamics() = audioEngine.resetDspDynamics()
    fun resetDspSpatial() = audioEngine.resetDspSpatial()
    fun resetDspHarmonic() = audioEngine.resetDspHarmonic()
    fun resetDspMastering() = audioEngine.resetDspMastering()
    fun resetDspSelectedProcessor(stage: DspProcessorStage) = audioEngine.resetDspSelectedProcessor(stage)
    fun resetDspCurrentPresetParameters() = audioEngine.resetDspCurrentPresetParameters(dspPresets.value)
    fun resetAllDspSettings() = audioEngine.resetAllDspSettings()

    // Playlists
    val playlists = repository.allPlaylists.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun createPlaylist(name: String) {
        viewModelScope.launch {
            repository.createPlaylist(name)
        }
    }

    fun deletePlaylist(id: Long) {
        viewModelScope.launch {
            repository.deletePlaylist(id)
        }
    }

    fun addTrackToPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch {
            repository.addTrackToPlaylist(playlistId, trackId)
        }
    }

    fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) {
        viewModelScope.launch {
            repository.removeTrackFromPlaylist(playlistId, trackId)
        }
    }

    fun getTracksForPlaylist(playlistId: Long) = repository.getTracksForPlaylist(playlistId)

    // Discovered formats with counts
    val discoveredFormats: StateFlow<Map<String, Int>> = repository.allTracks.map { tracks ->
        val map = mutableMapOf<String, Int>()
        tracks.forEach { t ->
            val fmt = normalizeFormat(t.format)
            map[fmt] = (map[fmt] ?: 0) + 1
        }
        map
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun toggleFolderVisibility(folder: String) {
        val current = _hiddenFolderPaths.value.toMutableSet()
        if (current.contains(folder)) {
            current.remove(folder)
        } else {
            current.add(folder)
        }
        _hiddenFolderPaths.value = current
        prefs.edit().putStringSet("hidden_folders", current).apply()
    }

    fun toggleFormatFilter(format: String) {
        val allDiscovered = discoveredFormats.value.keys
        val current = if (_enabledFormats.value.isEmpty()) allDiscovered.toMutableSet() else _enabledFormats.value.toMutableSet()
        if (current.contains(format)) {
            current.remove(format)
        } else {
            current.add(format)
        }
        _enabledFormats.value = current
        prefs.edit().putStringSet("enabled_formats", current).apply()
    }

    private fun normalizeFormat(fmt: String): String {
        return when {
            fmt.contains("DSF", ignoreCase = true) -> "DSF"
            fmt.contains("DFF", ignoreCase = true) -> "DFF"
            fmt.contains("DSD", ignoreCase = true) -> "DSD"
            fmt.contains("FLAC", ignoreCase = true) -> "FLAC"
            fmt.contains("ALAC", ignoreCase = true) -> "ALAC"
            fmt.contains("AIFF", ignoreCase = true) -> "AIFF"
            fmt.contains("WAV", ignoreCase = true) -> "WAV"
            fmt.contains("M4A", ignoreCase = true) || fmt.contains("AAC", ignoreCase = true) -> "AAC/M4A"
            fmt.contains("MP3", ignoreCase = true) -> "MP3"
            else -> fmt.split(" ").firstOrNull() ?: "PCM"
        }
    }

    private fun getTrackFolder(filePath: String): String {
        return if (filePath.startsWith("demo://")) {
            "Studio Master Archive"
        } else {
            val idx = filePath.lastIndexOf('/')
            if (idx > 0) filePath.substring(0, idx) else "Internal Storage"
        }
    }

    private val filteredTracksFlow = combine(
        repository.allTracks,
        _libraryFilter,
        _searchQuery,
        _hiddenFolderPaths,
        _enabledFormats
    ) { tracks, filter, query, hiddenFolders, formats ->
        var list = tracks.filter { track ->
            val folder = getTrackFolder(track.filePath)
            !hiddenFolders.contains(folder)
        }

        if (formats.isNotEmpty()) {
            list = list.filter { track ->
                formats.contains(normalizeFormat(track.format))
            }
        }

        list = when (filter) {
            LibraryFilter.ALL -> list
            LibraryFilter.HI_RES_ONLY -> list.filter { it.isHiRes }
        }

        if (query.isNotBlank()) {
            val q = query.trim().lowercase()
            list = list.filter {
                it.title.lowercase().contains(q) ||
                it.artist.lowercase().contains(q) ||
                it.album.lowercase().contains(q) ||
                it.format.lowercase().contains(q)
            }
        }
        list
    }

    // Reactive track list with filtering, search, folder/format toggles, and preserved sort order
    val displayedTracks: StateFlow<List<Track>> = combine(
        filteredTracksFlow,
        _librarySortOption,
        _isLibrarySortAscending
    ) { list, sortOpt, sortAsc ->
        val comparator = when (sortOpt) {
            LibrarySortOption.TITLE -> compareBy<Track> { it.title.lowercase() }
            LibrarySortOption.ARTIST -> compareBy<Track> { it.artist.lowercase() }
                .thenBy { it.album.lowercase() }
                .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
            LibrarySortOption.ALBUM -> compareBy<Track> { it.album.lowercase() }
                .thenBy { it.discNumber }
                .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                .thenBy { it.title.lowercase() }
            LibrarySortOption.SAMPLE_RATE -> compareBy<Track> { it.sampleRate }
                .thenBy { it.bitDepth }
                .thenBy { it.title.lowercase() }
            LibrarySortOption.DURATION -> compareBy<Track> { it.durationMs }
                .thenBy { it.title.lowercase() }
            LibrarySortOption.TRACK_NUMBER -> compareBy<Track> { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                .thenBy { it.title.lowercase() }
        }
        val sorted = list.sortedWith(comparator)
        if (sortAsc) sorted else sorted.reversed()
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun playNext(track: Track) = audioEngine.playNext(track)
    fun playNextList(tracks: List<Track>) = audioEngine.playNextList(tracks)
    fun addToQueueList(tracks: List<Track>) = audioEngine.addToQueueList(tracks)

    fun playEphemeralTrack(track: Track) {
        _isRadioDeckSelected.value = false
        audioEngine.playEphemeralTrack(track)
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    fun reorderPlaylistTracks(playlistId: Long, trackIds: List<Long>) {
        viewModelScope.launch {
            repository.reorderPlaylistTracks(playlistId, trackIds)
        }
    }

    // Bluetooth Audio Device Manager & Connection Analyzer State
    val bluetoothManager = audioEngine.bluetoothManager
    val connectedBluetoothDevice = bluetoothManager.connectedDevice
    val pairedBluetoothDevices = bluetoothManager.pairedDevices
    val unclassifiedPairedBluetoothDevices = bluetoothManager.unclassifiedPairedDevices
    val excludedNonAudioBluetoothCount = bluetoothManager.excludedNonAudioCount
    val nearbyBluetoothDevices = bluetoothManager.nearbyDevices
    val bluetoothDiscoveryStatus = bluetoothManager.discoveryStatus
    val bluetoothDiscoveryError = bluetoothManager.discoveryError
    val bondingBluetoothAddresses: StateFlow<Set<String>> = bluetoothManager.bondingAddresses
    val bluetoothActionNotice: StateFlow<String?> = bluetoothManager.actionNotice
    val bluetoothPermissionState = bluetoothManager.permissionState
    val preferredBluetoothDeviceState = bluetoothManager.preferredDeviceState
    val isPreferredBtMonitoringEnabled: StateFlow<Boolean> = bluetoothManager.isPreferredDeviceMonitoringEnabled
    val isBtAutoPauseOnInterruptionEnabled: StateFlow<Boolean> = bluetoothManager.isAutoPauseOnInterruptionEnabled
    val lastBtInterruptionNote: StateFlow<String?> = bluetoothManager.lastInterruptionNote
    val isBluetoothActive: StateFlow<Boolean> = bluetoothManager.connectedDevice.map { it?.isA2dpActive == true }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )
    fun setPreferredBtMonitoringEnabled(enabled: Boolean) = bluetoothManager.setPreferredDeviceMonitoringEnabled(enabled)
    fun dismissLegacyBtReconnectNotice() = bluetoothManager.dismissLegacyMigrationNotice()
    fun selectPreferredBluetoothDevice(device: com.example.audio.bluetooth.PairedBluetoothAudioDevice) =
        bluetoothManager.selectPreferredDevice(device)
    fun clearPreferredBluetoothDevice() = bluetoothManager.clearPreferredDevice()
    fun setBtAutoPauseOnInterruptionEnabled(enabled: Boolean) = bluetoothManager.setAutoPauseOnInterruptionEnabled(enabled)
    fun onBtConnectPermissionResult(granted: Boolean) = bluetoothManager.onConnectPermissionResult(granted)
    fun onBtScanPermissionResult(granted: Boolean) = bluetoothManager.onScanPermissionResult(granted)
    fun startNearbyBluetoothScan() = bluetoothManager.startNearbyDiscovery()
    fun stopNearbyBluetoothScan() = bluetoothManager.stopNearbyDiscovery()
    fun refreshNearbyBluetoothScan() = bluetoothManager.refreshNearbyDiscovery()
    fun pairNearbyBluetoothDevice(address: String) = bluetoothManager.pairNearbyDevice(address)
    fun clearBluetoothActionNotice() = bluetoothManager.clearActionNotice()
    fun openSystemBluetoothSettings(context: android.content.Context) =
        bluetoothManager.openSystemBluetoothSettings(context)
    fun onBluetoothSheetClosed() = bluetoothManager.onManagerScreenClosed()
    fun refreshBluetooth() = bluetoothManager.refreshBluetoothState()

    // USB DAC Bit-Perfect Engine State (Android 14+ AudioMixerAttributes)
    val usbAudioManager = audioEngine.usbAudioManager
    val usbAudioDeviceState: StateFlow<UsbAudioDeviceInfo> = usbAudioManager.usbDeviceState
    fun refreshUsbAudio() = usbAudioManager.refreshUsbState()

    // Per-Device Audio & EQ Profiles (auto-switches preset with a quiet notice when output changes)
    private val deviceEqProfileStore = com.example.audio.dsp.DeviceEqProfileStore(application)
    private val _deviceEqProfiles = MutableStateFlow(deviceEqProfileStore.loadProfiles())
    val deviceEqProfiles: StateFlow<List<com.example.audio.dsp.DeviceEqProfile>> = _deviceEqProfiles.asStateFlow()
    private val _isDeviceEqAutoSwitchEnabled = MutableStateFlow(deviceEqProfileStore.isAutoSwitchEnabled())
    val isDeviceEqAutoSwitchEnabled: StateFlow<Boolean> = _isDeviceEqAutoSwitchEnabled.asStateFlow()
    private val _deviceProfileNotice = MutableStateFlow<String?>(null)
    val deviceProfileNotice: StateFlow<String?> = _deviceProfileNotice.asStateFlow()
    private var lastAutoSwitchedDeviceKey: String? = null

    val activeAudioOutputDevice: StateFlow<com.example.audio.dsp.DeviceOutputIdentity> = combine(
        connectedBluetoothDevice,
        usbAudioDeviceState,
        signalPath
    ) { bt, usb, path ->
        com.example.audio.dsp.DeviceEqProfileStore.resolveActiveDeviceIdentity(
            btConnected = bt?.isConnected == true,
            btAddress = bt?.address,
            btName = bt?.name,
            usbConnected = usb.isConnected,
            usbVendorId = usb.usbVendorId,
            usbProductId = usb.usbProductId,
            usbName = usb.productName,
            routeLabel = path.outputTarget
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = com.example.audio.dsp.DeviceOutputIdentity(
            key = "internal_speaker",
            displayName = "Internal Speaker",
            category = com.example.audio.dsp.AudioOutputCategory.SPEAKER
        )
    )

    fun clearDeviceProfileNotice() {
        _deviceProfileNotice.value = null
    }

    fun toggleDeviceEqAutoSwitch(enabled: Boolean) {
        deviceEqProfileStore.setAutoSwitchEnabled(enabled)
        _isDeviceEqAutoSwitchEnabled.value = enabled
        _deviceProfileNotice.value = if (enabled) {
            "Per-device EQ auto-switch enabled"
        } else {
            "Per-device EQ auto-switch paused"
        }
    }

    fun assignPresetToDevice(
        device: com.example.audio.dsp.DeviceOutputIdentity,
        preset: DspPresetEntity
    ) {
        val profile = com.example.audio.dsp.DeviceEqProfile(
            deviceKey = device.key,
            displayName = device.displayName,
            category = device.category,
            presetId = preset.id,
            presetName = preset.name,
            autoApply = true
        )
        _deviceEqProfiles.value = deviceEqProfileStore.saveProfile(profile)
        applyDspPreset(preset)
        _deviceProfileNotice.value = "${device.displayName} linked to \"${preset.name}\""
    }

    fun assignCurrentPresetToActiveDevice() {
        val device = activeAudioOutputDevice.value
        val cur = dspSettings.value
        val profile = com.example.audio.dsp.DeviceEqProfile(
            deviceKey = device.key,
            displayName = device.displayName,
            category = device.category,
            presetId = cur.activePresetId,
            presetName = cur.activePresetName.ifBlank { "Studio Reference" },
            autoApply = true
        )
        _deviceEqProfiles.value = deviceEqProfileStore.saveProfile(profile)
        _deviceProfileNotice.value = "Saved \"${profile.presetName}\" for ${device.displayName}"
    }

    fun toggleDeviceProfileAutoApply(deviceKey: String, autoApply: Boolean) {
        _deviceEqProfiles.value = deviceEqProfileStore.setProfileAutoApply(deviceKey, autoApply)
    }

    fun removeDeviceEqProfile(deviceKey: String) {
        _deviceEqProfiles.value = deviceEqProfileStore.removeProfile(deviceKey)
    }

    fun applyDeviceEqProfile(profile: com.example.audio.dsp.DeviceEqProfile) {
        val match = dspPresets.value.firstOrNull {
            (profile.presetId != 0L && it.id == profile.presetId) ||
                it.name.equals(profile.presetName, ignoreCase = true)
        }
        if (match != null) {
            applyDspPreset(match)
            _deviceProfileNotice.value = "EQ: ${match.name} (${profile.displayName})"
        } else {
            _deviceProfileNotice.value = "Preset \"${profile.presetName}\" not found"
        }
    }
    fun restoreUnityVolume() = audioEngine.setUnityVolume()

    val adaptiveVolumeLabel: StateFlow<String> = audioEngine.adaptiveVolumeLabel

    private val _scanProgress = MutableStateFlow(ScanProgressState())
    val scanProgress: StateFlow<ScanProgressState> = _scanProgress.asStateFlow()

    init {
        com.example.audio.service.AudioEngineHolder.instance = audioEngine
        viewModelScope.launch {
            activeAudioOutputDevice.collect { device ->
                val prevKey = lastAutoSwitchedDeviceKey
                lastAutoSwitchedDeviceKey = device.key
                if (prevKey != null && prevKey != device.key && _isDeviceEqAutoSwitchEnabled.value) {
                    val profile = _deviceEqProfiles.value.firstOrNull {
                        it.autoApply && it.deviceKey.equals(device.key, ignoreCase = true)
                    }
                    if (profile != null) {
                        val match = dspPresets.value.firstOrNull {
                            (profile.presetId != 0L && it.id == profile.presetId) ||
                                it.name.equals(profile.presetName, ignoreCase = true)
                        }
                        if (match != null) {
                            applyDspPreset(match)
                            _deviceProfileNotice.value = "Switched EQ to \"${match.name}\" for ${device.displayName}"
                        }
                    }
                }
            }
        }

        audioEngine.onGhostTrackDetected = { ghostTrack ->
            _scanBannerText.value = "Skipped '${ghostTrack.title}' (temporarily unreadable or storage unmounted; library record kept)"
        }

        viewModelScope.launch {
            repository.purgeTestTracksAndPlaylists()
            dspPresetRepository.seedBuiltInPresetsIfEmpty()
            dspPresetRepository.syncBuiltInPresets()
            val coldBootStarted = triggerColdBootAutoScanIfEnabled()
            if (!coldBootStarted) {
                if (repository.hasPendingEnrichment()) {
                    resumePendingEnrichmentInBackground()
                } else {
                    startBackgroundDynamicRangeWorker()
                }
            }
        }

        // Analyze currently playing / selected track Dynamic Range asynchronously off playback thread
        // and track genuinely played track IDs for Material You Library Recently Played.
        viewModelScope.launch {
            currentTrack.collect { track ->
                if (track != null) {
                    recordRecentTrack(track.id)
                    if (track.dynamicRangeScore == null &&
                        track.dynamicRangeStatus == Track.DR_PENDING
                    ) {
                        analyzeSingleTrackDynamicRangeAsync(track)
                    }
                }
            }
        }
    }

    private fun analyzeSingleTrackDynamicRangeAsync(track: Track) {
        val key = "${track.id}_${track.uri}"
        if (!inFlightDrKeys.add(key)) return
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = drAnalysisMutex.let { mutex ->
                    mutex.lock()
                    try {
                        com.example.audio.analysis.DynamicRangeAnalyzer.analyzeTrack(getApplication(), track)
                    } finally {
                        mutex.unlock()
                    }
                }
                if (track.id > 0L) {
                    repository.updateTrackDynamicRange(
                        trackId = track.id,
                        score = result.score,
                        source = result.source,
                        status = result.statusCode
                    )
                }
                audioEngine.updateTrackDynamicRange(
                    trackId = track.id,
                    uri = track.uri,
                    score = result.score,
                    source = result.source,
                    status = result.statusCode
                )
            } catch (_: Throwable) {
            } finally {
                inFlightDrKeys.remove(key)
            }
        }
    }

    private fun startBackgroundDynamicRangeWorker() {
        if (drBackgroundJob?.isActive == true) return
        drBackgroundJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                delay(1500L)
                while (true) {
                    val pending = repository.getTracksPendingDynamicRange(limit = 12)
                    if (pending.isEmpty()) break
                    for (t in pending) {
                        val key = "${t.id}_${t.uri}"
                        if (!inFlightDrKeys.add(key)) continue
                        try {
                            val result = drAnalysisMutex.let { mutex ->
                                mutex.lock()
                                try {
                                    com.example.audio.analysis.DynamicRangeAnalyzer.analyzeTrack(getApplication(), t)
                                } finally {
                                    mutex.unlock()
                                }
                            }
                            if (t.id > 0L) {
                                repository.updateTrackDynamicRange(
                                    trackId = t.id,
                                    score = result.score,
                                    source = result.source,
                                    status = result.statusCode
                                )
                            }
                            audioEngine.updateTrackDynamicRange(
                                trackId = t.id,
                                uri = t.uri,
                                score = result.score,
                                source = result.source,
                                status = result.statusCode
                            )
                        } finally {
                            inFlightDrKeys.remove(key)
                        }
                        delay(if (audioEngine.isPlaying.value) 250L else 40L)
                    }
                }
            } catch (_: CancellationException) {
            } catch (_: Throwable) {}
        }
    }

    fun selectTab(tab: ScreenTab, openRadioDeck: Boolean? = null) {
        if (tab == ScreenTab.NOW_PLAYING && openRadioDeck != null) {
            _isRadioDeckSelected.value = openRadioDeck
        }
        _currentTab.value = tab
    }

    fun openRadioDeckFromNav() {
        _isRadioDeckSelected.value = true
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    fun openPlaybackDeckFromMiniPlayer() {
        _isRadioDeckSelected.value = radioState.value.isRadioModeActive || currentTrack.value == null
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    fun setRadioDeckSelected(selected: Boolean) {
        _isRadioDeckSelected.value = selected
    }

    fun setShowIncompatibleRadioStations(show: Boolean) = audioEngine.setShowIncompatibleRadioStations(show)
    fun selectRadioCategory(category: RadioCategory) = audioEngine.selectRadioCategory(category)
    fun setRadioSearchQuery(query: String) = audioEngine.setRadioSearchQuery(query)
    fun searchRadioStationsLive(query: String) = audioEngine.searchRadioStationsLive(query)
    fun refreshRadioDirectory() = audioEngine.refreshRadioDirectory()
    fun toggleRadioFavorite(station: RadioStation): Boolean = audioEngine.toggleRadioFavorite(station)
    fun playRadioStation(station: RadioStation) {
        _isRadioDeckSelected.value = true
        audioEngine.playRadioStation(station)
    }
    fun skipNextRadioStation() = audioEngine.skipNextRadioStation()
    fun skipPreviousRadioStation() = audioEngine.skipPreviousRadioStation()
    fun setRadioDataLimiterEnabled(enabled: Boolean) = audioEngine.setRadioDataLimiterEnabled(enabled)
    fun updateRadioDataLimiterConfig(
        limitValue: Double,
        limitUnit: DataLimitUnit,
        trackingScope: DataTrackingScope,
        resetPeriod: DataResetPeriod
    ) = audioEngine.updateRadioDataLimiterConfig(limitValue, limitUnit, trackingScope, resetPeriod)
    fun resetRadioDataLimiterUsage() = audioEngine.resetRadioDataLimiterUsage()
    fun stopRadioPlayback() = audioEngine.stopRadioPlayback(exitRadioMode = false)

    fun selectLibraryCategory(category: LibraryCategory) {
        _selectedLibraryCategory.value = category
    }

    fun setLibrarySortOption(option: LibrarySortOption) {
        if (_librarySortOption.value == option) {
            _isLibrarySortAscending.value = !_isLibrarySortAscending.value
        } else {
            _librarySortOption.value = option
            _isLibrarySortAscending.value = true
        }
    }

    fun toggleLibrarySortDirection() {
        _isLibrarySortAscending.value = !_isLibrarySortAscending.value
    }

    fun toggleLibraryLayout(category: LibraryCategory) {
        val currentMap = _categoryGridLayouts.value.toMutableMap()
        val cur = currentMap[category] ?: (category == LibraryCategory.ALBUMS)
        currentMap[category] = !cur
        _categoryGridLayouts.value = currentMap
    }

    fun pushLibraryDetail(detail: LibraryDetailScreen) {
        _libraryBackStack.value = _libraryBackStack.value + detail
    }

    fun popLibraryDetail(): Boolean {
        val cur = _libraryBackStack.value
        if (cur.isEmpty()) return false
        _libraryBackStack.value = cur.dropLast(1)
        return true
    }

    fun clearLibraryBackStack() {
        _libraryBackStack.value = emptyList()
    }

    fun setLibraryFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun recordRecentTrack(trackId: Long) {
        if (trackId <= 0L) return
        val current = _recentTrackIds.value
        if (current.firstOrNull() == trackId) return
        val updated = (listOf(trackId) + current.filter { it != trackId }).take(40)
        _recentTrackIds.value = updated
        prefs.edit().putString("my_recent_track_ids", updated.joinToString(",")).apply()
    }

    fun recordSearchQuery(query: String) {
        val trimmed = query.trim()
        if (trimmed.length < 2) return
        val updated = (listOf(trimmed) + _recentSearchQueries.value.filter { !it.equals(trimmed, ignoreCase = true) }).take(16)
        _recentSearchQueries.value = updated
        prefs.edit().putString("my_recent_search_queries", updated.joinToString("\u001E")).apply()
    }

    fun removeRecentSearchQuery(query: String) {
        val updated = _recentSearchQueries.value.filter { it != query }
        _recentSearchQueries.value = updated
        prefs.edit().putString("my_recent_search_queries", updated.joinToString("\u001E")).apply()
    }

    fun clearRecentSearchQueries() {
        _recentSearchQueries.value = emptyList()
        prefs.edit().remove("my_recent_search_queries").apply()
    }

    private fun loadRecentTrackIds(): List<Long> =
        prefs.getString("my_recent_track_ids", null)
            ?.split(',')
            ?.mapNotNull { it.trim().toLongOrNull() }
            ?.distinct()
            ?.take(40)
            ?: emptyList()

    private fun loadRecentSearchQueries(): List<String> =
        prefs.getString("my_recent_search_queries", null)
            ?.split('\u001E')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.distinct()
            ?.take(16)
            ?: emptyList()

    fun playTrackList(tracks: List<Track>, startIndex: Int) {
        _isRadioDeckSelected.value = false
        tracks.getOrNull(startIndex)?.let { recordRecentTrack(it.id) }
        audioEngine.playTrackList(tracks, startIndex)
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    fun playTrack(track: Track) {
        _isRadioDeckSelected.value = false
        val tracks = displayedTracks.value
        val index = tracks.indexOfFirst { it.id == track.id }
        if (index >= 0) {
            audioEngine.playTrackList(tracks, index)
        } else {
            audioEngine.playTrack(track)
        }
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    // Direct Queue Track Playback (Plays track at index in queue without rebuilding from library)
    fun playQueueTrack(index: Int) {
        _isRadioDeckSelected.value = false
        audioEngine.playQueueIndex(index)
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    fun togglePlayPause() {
        if (_currentTab.value == ScreenTab.NOW_PLAYING &&
            !_isRadioDeckSelected.value &&
            radioState.value.isRadioModeActive
        ) {
            audioEngine.exitRadioMode()
        }
        audioEngine.togglePlayPause()
    }

    fun skipNext() {
        if (_currentTab.value == ScreenTab.NOW_PLAYING &&
            !_isRadioDeckSelected.value &&
            radioState.value.isRadioModeActive
        ) {
            audioEngine.exitRadioMode()
        }
        audioEngine.skipToNext()
    }

    fun skipPrevious() {
        if (_currentTab.value == ScreenTab.NOW_PLAYING &&
            !_isRadioDeckSelected.value &&
            radioState.value.isRadioModeActive
        ) {
            audioEngine.exitRadioMode()
        }
        audioEngine.skipToPrevious()
    }

    fun seekTo(positionMs: Long) {
        if (_currentTab.value == ScreenTab.NOW_PLAYING &&
            !_isRadioDeckSelected.value &&
            radioState.value.isRadioModeActive
        ) {
            audioEngine.exitRadioMode()
        }
        audioEngine.seekTo(positionMs)
    }

    fun addSafTreeUri(uriString: String) {
        if (uriString.isBlank()) return
        val updated = (_safTreeUris.value + uriString).distinct().sorted()
        _safTreeUris.value = updated
        val updatedSelected = (_selectedSafScanUris.value + uriString).distinct().sorted()
        _selectedSafScanUris.value = updatedSelected
        prefs.edit()
            .putStringSet("saf_tree_uris", updated.toSet())
            .putStringSet(KEY_SELECTED_SAF_SCAN_URIS, updatedSelected.toSet())
            .putBoolean(KEY_SELECTED_SAF_SCAN_URIS_INITIALIZED, true)
            .apply()
    }

    fun removeSafTreeUri(uriString: String) {
        val updated = _safTreeUris.value.filter { it != uriString }
        _safTreeUris.value = updated
        val updatedSelected = _selectedSafScanUris.value.filter { it != uriString }
        _selectedSafScanUris.value = updatedSelected
        prefs.edit()
            .putStringSet("saf_tree_uris", updated.toSet())
            .putStringSet(KEY_SELECTED_SAF_SCAN_URIS, updatedSelected.toSet())
            .putBoolean(KEY_SELECTED_SAF_SCAN_URIS_INITIALIZED, true)
            .apply()
    }

    fun setAutoScanSelectedFoldersOnStartup(enabled: Boolean) {
        _autoScanSelectedFoldersOnStartup.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_SCAN_STARTUP, enabled).apply()
    }

    fun setSelectedScanTargets(localFolders: List<String>, safUris: List<String>) {
        val cleanLocal = localFolders
            .map { com.example.data.scanner.ColdBootAutoScanPlanner.normalizePath(it) }
            .filter { it.isNotBlank() }
            .distinct()
        val cleanSaf = safUris
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
        _selectedScanFolders.value = cleanLocal
        _selectedSafScanUris.value = cleanSaf
        prefs.edit()
            .putStringSet(KEY_SELECTED_SCAN_FOLDERS, cleanLocal.toSet())
            .putBoolean(KEY_SELECTED_SCAN_FOLDERS_INITIALIZED, true)
            .putStringSet(KEY_SELECTED_SAF_SCAN_URIS, cleanSaf.toSet())
            .putBoolean(KEY_SELECTED_SAF_SCAN_URIS_INITIALIZED, true)
            .apply()
    }

    private fun getInternalDownloadRoots(): List<String> {
        val dl = try {
            android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)?.absolutePath
        } catch (_: Throwable) {
            null
        }
        return listOfNotNull(dl)
    }

    private fun loadInitialSelectedScanFolders(): List<String> {
        if (prefs.getBoolean(KEY_SELECTED_SCAN_FOLDERS_INITIALIZED, false)) {
            return (prefs.getStringSet(KEY_SELECTED_SCAN_FOLDERS, emptySet()) ?: emptySet())
                .map { com.example.data.scanner.ColdBootAutoScanPlanner.normalizePath(it) }
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
        val extraDl = getInternalDownloadRoots()
        val discovered = com.example.data.scanner.ColdBootAutoScanPlanner.discoverStandardScanFolders(extraDl)
        return com.example.data.scanner.ColdBootAutoScanPlanner.defaultSelectedFoldersExcludingDownloads(
            discoveredStandardFolders = discovered,
            extraInternalDownloadRoots = extraDl
        )
    }

    private fun loadInitialSelectedSafScanUris(): List<String> {
        if (prefs.getBoolean(KEY_SELECTED_SAF_SCAN_URIS_INITIALIZED, false)) {
            return (prefs.getStringSet(KEY_SELECTED_SAF_SCAN_URIS, emptySet()) ?: emptySet())
                .filter { it.isNotBlank() }
                .distinct()
                .sorted()
        }
        return _safTreeUris.value
    }

    /**
     * Evaluates Cold-Boot Auto-Scan once per fresh ViewModel/process startup.
     * Never fires when toggled Off, never fires on Activity resume, and never triggers a full scan.
     */
    private fun triggerColdBootAutoScanIfEnabled(): Boolean {
        if (hasEvaluatedColdBootAutoScan) return false
        hasEvaluatedColdBootAutoScan = true
        if (!_autoScanSelectedFoldersOnStartup.value) return false

        val filtered = com.example.data.scanner.ColdBootAutoScanPlanner.filterSelectedTargetsExcludingInternalDownloads(
            selectedLocalFolders = _selectedScanFolders.value,
            selectedSafTreeUris = _selectedSafScanUris.value,
            extraInternalDownloadRoots = getInternalDownloadRoots()
        )
        if (!com.example.data.scanner.ColdBootAutoScanPlanner.shouldTriggerColdBootScan(
                toggleEnabled = true,
                hasEvaluatedColdBoot = false,
                targets = filtered
            )
        ) {
            return false
        }
        val customLocal = filtered.localFolders.takeIf { it.isNotEmpty() }
        val customSaf = filtered.safTreeUris
        if (customLocal.isNullOrEmpty() && customSaf.isEmpty()) return false
        startMediaScan(customFolders = customLocal, safTreeUris = customSaf)
        return true
    }

    private fun resumePendingEnrichmentInBackground() {
        if (activeScanJob?.isActive == true) return
        activeScanJob = viewModelScope.launch {
            try {
                val baseProgress = HybridScanProgress(
                    isScanning = false,
                    isBackgroundEnriching = true,
                    activeStage = ScanStage.METADATA,
                    discoveryStatus = StageStatus.DONE,
                    indexingStatus = StageStatus.DONE
                )
                repository.runPendingEnrichment(initialProgress = baseProgress) { p ->
                    _hybridScanProgress.value = p
                    _scanProgress.value = ScanProgressState(
                        isScanning = p.isScanning || p.isBackgroundEnriching,
                        filesScanned = maxOf(p.metadataProcessed, p.discoveredCount),
                        currentFile = p.currentDetail
                    )
                }
                startBackgroundDynamicRangeWorker()
            } catch (_: CancellationException) {
            } catch (_: Exception) {}
        }
    }

    fun startMediaScan(
        customFolders: List<String>? = null,
        safTreeUris: List<String> = emptyList()
    ) {
        activeScanJob?.cancel()
        activeScanJob = viewModelScope.launch {
            val totalStartMs = System.currentTimeMillis()
            val isScoped = !customFolders.isNullOrEmpty() || safTreeUris.isNotEmpty()
            _isScanning.value = true
            _scanProgress.value = ScanProgressState(
                isScanning = true,
                filesScanned = 0,
                currentFile = if (isScoped) "Scanning selected folder(s)..." else "Querying MediaStore..."
            )
            _hybridScanProgress.value = HybridScanProgress(
                isScanning = true,
                activeStage = ScanStage.DISCOVERY,
                discoveryStatus = StageStatus.RUNNING,
                currentDetail = if (isScoped) "Scanning selected folder(s)..." else "Querying MediaStore..."
            )
            _scanBannerText.value = if (isScoped) "Discovering audio in selected folder(s)..." else "Discovering high-res library..."

            try {
                // Stage A + Stage B: Rapid discovery & bulk Room indexing (library usable immediately afterward)
                val discIdx = repository.discoverAndIndexLibrary(
                    customFolders = customFolders,
                    safTreeUris = safTreeUris,
                    persistedSafTreeUrisForFullScan = if (!isScoped) _safTreeUris.value else emptyList(),
                    requireStoragePermissionCheck = !isScoped,
                    onHybridProgress = { p ->
                        _hybridScanProgress.value = p
                        _scanProgress.value = ScanProgressState(
                            isScanning = true,
                            filesScanned = p.discoveredCount,
                            currentFile = p.currentDetail
                        )
                    }
                )

                if (discIdx.permissionMissing) {
                    _isScanning.value = false
                    _scanProgress.value = ScanProgressState(
                        isScanning = false,
                        filesScanned = 0,
                        currentFile = "Storage permission required"
                    )
                    _scanBannerText.value = "Storage permission missing — grant Audio access to run Full Storage scan"
                    return@launch
                }

                // Stage B committed: unlock library browsing/playback immediately while Stages C & D proceed
                _isScanning.value = false
                val stageBMs = System.currentTimeMillis() - totalStartMs
                val dupStr = if (discIdx.duplicatesSkipped > 0) " • ${discIdx.duplicatesSkipped} duplicates skipped" else ""
                _scanBannerText.value = "Discovered ${discIdx.discoveredCount} (${stageBMs}ms) • ${discIdx.newAdded} new • ${discIdx.alreadyIndexedSkipped} unchanged$dupStr — enriching tags & artwork..."

                val afterStageBProgress = HybridScanProgress(
                    isScanning = false,
                    isBackgroundEnriching = true,
                    isFullyComplete = false,
                    activeStage = ScanStage.METADATA,
                    discoveryStatus = StageStatus.DONE,
                    discoveredCount = discIdx.discoveredCount,
                    indexingStatus = StageStatus.DONE,
                    indexedCount = discIdx.newAdded + discIdx.updatedCount + discIdx.ghostFilesPruned,
                    indexingTotal = discIdx.newAdded + discIdx.updatedCount + discIdx.ghostFilesPruned
                )
                _hybridScanProgress.value = afterStageBProgress

                // Stage C + Stage D: Bounded background tag extraction & downsampled artwork thumbnails
                val enrichTimings = repository.runPendingEnrichment(
                    initialProgress = afterStageBProgress,
                    albumIdHintsByUri = discIdx.albumIdHintsByUri,
                    onHybridProgress = { p ->
                        _hybridScanProgress.value = p
                        _scanProgress.value = ScanProgressState(
                            isScanning = p.isScanning || p.isBackgroundEnriching,
                            filesScanned = p.discoveredCount,
                            currentFile = p.currentDetail
                        )
                    }
                )

                val totalWallMs = System.currentTimeMillis() - totalStartMs
                val finalNew = (discIdx.newAdded - enrichTimings.duplicatesRemoved).coerceAtLeast(0)
                val totalDups = discIdx.duplicatesSkipped + enrichTimings.duplicatesRemoved
                val finalResult = ScanResult(
                    totalDiscovered = discIdx.discoveredCount,
                    newAdded = finalNew,
                    duplicatesSkipped = totalDups,
                    ghostFilesPruned = discIdx.ghostFilesPruned,
                    scanDurationMs = totalWallMs,
                    alreadyIndexedSkipped = discIdx.alreadyIndexedSkipped,
                    updatedCount = discIdx.updatedCount
                )
                _lastScanResult.value = finalResult
                _scanProgress.value = ScanProgressState(
                    isScanning = false,
                    filesScanned = finalResult.totalDiscovered,
                    currentFile = "Completed"
                )
                val finalDupSuffix = if (totalDups > 0) " • $totalDups duplicates skipped" else ""
                val updatedSuffix = if (discIdx.updatedCount > 0) " • ${discIdx.updatedCount} updated" else ""
                _scanBannerText.value = "Scan complete: ${finalResult.totalDiscovered} tracks • $finalNew new$updatedSuffix • ${finalResult.alreadyIndexedSkipped} unchanged • ${finalResult.ghostFilesPruned} removed$finalDupSuffix (${discIdx.discoveryMs + discIdx.indexingMs}ms discovery, ${totalWallMs}ms total)"
                startBackgroundDynamicRangeWorker()
            } catch (_: CancellationException) {
                _isScanning.value = false
                _hybridScanProgress.value = _hybridScanProgress.value.copy(
                    isScanning = false,
                    isBackgroundEnriching = false,
                    activeStage = ScanStage.CANCELLED,
                    currentDetail = "Scan paused — partial index preserved"
                )
                _scanProgress.value = _scanProgress.value.copy(isScanning = false, currentFile = "Cancelled")
                _scanBannerText.value = "Scan paused — discovered tracks remain saved in library"
            } catch (t: Throwable) {
                _isScanning.value = false
                _hybridScanProgress.value = _hybridScanProgress.value.copy(
                    isScanning = false,
                    isBackgroundEnriching = false,
                    activeStage = ScanStage.ERROR,
                    errorMessage = t.message ?: "Scan error"
                )
                _scanProgress.value = _scanProgress.value.copy(isScanning = false, currentFile = "Error")
                _scanBannerText.value = "Scan encountered an issue: ${t.message ?: "unknown error"}"
            }
        }
    }

    fun cancelMediaScan() {
        activeScanJob?.cancel()
    }

    fun importAudioDocumentUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val appContext = getApplication<Application>()
        uris.forEach { uri ->
            try {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: SecurityException) {
            } catch (_: Exception) {}
        }

        activeScanJob?.cancel()
        activeScanJob = viewModelScope.launch {
            val totalStartMs = System.currentTimeMillis()
            _isScanning.value = true
            _scanBannerText.value = "Importing ${uris.size} audio file(s)..."
            _scanProgress.value = ScanProgressState(
                isScanning = true,
                filesScanned = 0,
                currentFile = "Inspecting selected files..."
            )
            try {
                val discIdx = repository.importDocumentUris(
                    documentUris = uris.map { it.toString() },
                    onHybridProgress = { p -> _hybridScanProgress.value = p }
                )
                _isScanning.value = false
                if (discIdx.discoveredCount == 0) {
                    _scanBannerText.value = "No supported audio or DSD (.dsf/.dff) files detected in selection"
                    return@launch
                }
                val afterStageB = HybridScanProgress(
                    isScanning = false,
                    isBackgroundEnriching = true,
                    isFullyComplete = false,
                    activeStage = ScanStage.METADATA,
                    discoveryStatus = StageStatus.DONE,
                    discoveredCount = discIdx.discoveredCount,
                    indexingStatus = StageStatus.DONE,
                    indexedCount = discIdx.newAdded,
                    indexingTotal = discIdx.newAdded
                )
                _hybridScanProgress.value = afterStageB
                val timings = repository.runPendingEnrichment(
                    initialProgress = afterStageB,
                    onHybridProgress = { p ->
                        _hybridScanProgress.value = p
                        _scanProgress.value = ScanProgressState(
                            isScanning = p.isScanning || p.isBackgroundEnriching,
                            filesScanned = p.discoveredCount,
                            currentFile = p.currentDetail
                        )
                    }
                )
                val totalWallMs = System.currentTimeMillis() - totalStartMs
                val finalNew = (discIdx.newAdded - timings.duplicatesRemoved).coerceAtLeast(0)
                _scanProgress.value = ScanProgressState(
                    isScanning = false,
                    filesScanned = discIdx.discoveredCount,
                    currentFile = "Completed"
                )
                _scanBannerText.value = "Imported $finalNew new track(s) (${discIdx.alreadyIndexedSkipped} already in library, ${totalWallMs}ms)"
                startBackgroundDynamicRangeWorker()
            } catch (_: CancellationException) {
                _isScanning.value = false
            } catch (t: Throwable) {
                _isScanning.value = false
                _scanBannerText.value = "File import encountered an issue: ${t.message ?: "unknown error"}"
            }
        }
    }

    fun dismissScanBanner() {
        _scanBannerText.value = null
    }

    fun resetDemoLibrary() {
        viewModelScope.launch {
            repository.clearAndResetLibrary()
            _scanBannerText.value = "Library reset to pristine Studio Masters"
        }
    }

    // Settings mutations
    fun setOutputEngine(type: OutputEngineType) {
        audioEngine.setOutputEngine(type)
    }

    fun requestUsbGenericPermission() = audioEngine.requestUsbGenericPermission()
    fun clearUsbGenericDiagnosticLog() = audioEngine.clearUsbGenericDiagnosticLog()
    fun toggleGenericUsbHardwareVolume(enabled: Boolean) = audioEngine.setGenericUsbHardwareVolumeEnabled(enabled)

    fun toggleBitPerfect(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(isBitPerfectEnabled = enabled))
    }

    fun toggleRawPcm(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(isRawPcmEnabled = enabled))
    }

    fun toggleMmapExclusive(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(isMmapExclusiveEnabled = enabled))
    }

    fun toggleBypassDsp(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(bypassDeviceDsp = enabled))
    }

    fun toggleGapless(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(isGaplessEnabled = enabled))
    }

    fun setLatencyProfile(profile: LatencyProfile) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(latencyProfile = profile))
    }

    fun toggleAdaptiveDmaBuffer(enabled: Boolean) = audioEngine.toggleAdaptiveDmaBuffer(enabled)

    fun toggleBypassAndroidVolume(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(bypassAndroidVolume = enabled))
    }

    fun setTransferEngineEnabled(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(isTransferEngineEnabled = enabled))
    }

    fun setTransferEngineMode(mode: TransferEngineMode) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(transferEngineMode = mode))
    }

    fun setAudioRoutingPreference(pref: AudioRoutingPreference) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(routingPreference = pref))
    }

    fun setThemeMode(mode: AppThemeMode) {
        audioEngine.setThemeMode(mode)
        CinencciMusicWidgetProvider.refreshAllWidgets(getApplication())
    }

    fun updateMaterialYouConfig(config: MaterialYouConfig, refreshWidgets: Boolean = true) {
        val prev = materialYouRepo.activeConfig.value
        materialYouRepo.updateActiveConfig(config)
        if (refreshWidgets && (config.widgets != prev.widgets || config.color != prev.color)) {
            CinencciMusicWidgetProvider.refreshAllWidgets(getApplication())
        }
    }

    fun refreshHomeWidgets() {
        CinencciMusicWidgetProvider.refreshAllWidgets(getApplication())
    }

    fun restoreDefaultMaterialYou() {
        materialYouRepo.restoreDefaultConfig()
        _materialYouNotice.value = "Restored default Material You configuration"
        CinencciMusicWidgetProvider.refreshAllWidgets(getApplication())
    }

    fun applyMaterialYouProfile(profileId: String) {
        materialYouRepo.applyProfile(profileId)
        val matched = materialYouRepo.profiles.value.firstOrNull { it.id == profileId }
        _materialYouNotice.value = matched?.let { "Applied profile \"${it.name}\"" }
        CinencciMusicWidgetProvider.refreshAllWidgets(getApplication())
    }

    fun saveMaterialYouProfile(name: String) {
        val created = materialYouRepo.saveCurrentAsNewProfile(name)
        _materialYouNotice.value = "Saved profile \"${created.name}\""
    }

    fun duplicateMaterialYouProfile(sourceId: String, newName: String? = null) {
        val dup = materialYouRepo.duplicateProfile(sourceId, newName)
        if (dup != null) {
            _materialYouNotice.value = "Duplicated as \"${dup.name}\""
        }
    }

    fun renameMaterialYouProfile(profileId: String, newName: String) {
        if (materialYouRepo.renameUserProfile(profileId, newName)) {
            _materialYouNotice.value = "Renamed profile to \"${newName.trim()}\""
        }
    }

    fun updateMaterialYouProfile(profileId: String) {
        if (materialYouRepo.updateUserProfileWithActiveConfig(profileId)) {
            _materialYouNotice.value = "Updated saved profile with current studio settings"
        }
    }

    fun deleteMaterialYouProfile(profileId: String) {
        if (materialYouRepo.deleteUserProfile(profileId)) {
            _materialYouNotice.value = "Deleted custom profile"
        }
    }

    fun exportMaterialYouJson(profileName: String): String =
        materialYouRepo.exportActiveAsJson(profileName)

    fun importMaterialYouJson(json: String): ProfileImportResult {
        val res = materialYouRepo.importAndApplyJson(json)
        when (res) {
            is ProfileImportResult.Success -> {
                _materialYouNotice.value = "Imported & applied \"${res.profile.name}\""
                CinencciMusicWidgetProvider.refreshAllWidgets(getApplication())
            }
            is ProfileImportResult.Error -> {
                _materialYouNotice.value = res.message
            }
        }
        return res
    }

    fun selectAppIconVariant(variant: AppIconVariant) {
        val applied = AppIconSwitcher.applyVariant(getApplication(), variant)
        val cur = materialYouRepo.activeConfig.value
        materialYouRepo.updateActiveConfig(cur.copy(appIcon = cur.appIcon.copy(variant = variant)))
        _materialYouNotice.value = if (applied) {
            "Launcher icon set to ${variant.label} (launcher may take a moment to refresh)"
        } else {
            "Could not switch launcher icon alias on this runtime"
        }
    }

    fun clearMaterialYouNotice() {
        _materialYouNotice.value = null
    }
    fun toggleRawCoverArt(enabled: Boolean) = audioEngine.toggleRawCoverArt(enabled)
    fun toggleStreamLockdown(enabled: Boolean) = audioEngine.toggleStreamLockdown(enabled)
    fun toggleStreamLockdownMuteAlarms(muteAlarms: Boolean) = audioEngine.toggleStreamLockdownMuteAlarms(muteAlarms)
    fun refreshStreamLockdownPermission() = audioEngine.refreshStreamLockdownPermission()
    fun setLyricsAutoMmapSync(enabled: Boolean) = audioEngine.setLyricsAutoMmapSync(enabled)
    fun setDsdPlaybackMode(mode: com.example.audio.engine.DsdPlaybackMode) = audioEngine.setDsdPlaybackMode(mode)
    fun setAdaptiveNoiseShapingMode(mode: com.example.audio.engine.AdaptiveNoiseShapingMode) =
        audioEngine.setAdaptiveNoiseShapingMode(mode)
    fun isBitPerfectHardwareVolumeRockerActive(): Boolean = audioEngine.isBitPerfectHardwareVolumeRockerActive()
    fun adjustBitPerfectVolumeStep(direction: Int) = audioEngine.adjustBitPerfectVolumeStep(direction)
    fun adjustLyricsManualOffsetMs(deltaMs: Long, trackId: Long? = null) =
        audioEngine.adjustLyricsManualOffsetMs(deltaMs, trackId)
    fun setLyricsManualOffsetMs(offsetMs: Long, trackId: Long? = null) =
        audioEngine.setLyricsManualOffsetMs(offsetMs, trackId)
    fun resetLyricsManualOffset(trackId: Long? = null) =
        audioEngine.resetLyricsManualOffset(trackId)
    fun toggleLyricsTrackOffsetScope(trackId: Long, useTrackScope: Boolean) =
        audioEngine.toggleLyricsTrackOffsetScope(trackId, useTrackScope)
    fun adjustLyricsFontSizeSp(deltaSp: Float) = audioEngine.adjustLyricsFontSizeSp(deltaSp)
    fun setLyricsFontSizeSp(sizeSp: Float) = audioEngine.setLyricsFontSizeSp(sizeSp)
    fun setLyricsFontWeight(weight: Int) = audioEngine.setLyricsFontWeight(weight)
    fun setLyricsTextAlign(align: String) = audioEngine.setLyricsTextAlign(align)
    fun setLyricsLineSpacing(spacing: Float) = audioEngine.setLyricsLineSpacing(spacing)
    fun resetLyricsFontSizeSp() = audioEngine.resetLyricsFontSizeSp()
    fun toggleNowPlayingSpectrum(enabled: Boolean) = audioEngine.toggleNowPlayingSpectrum(enabled)
    fun setSpectrumVisualizerStyle(style: com.example.audio.engine.SpectrumVisualizerStyle) =
        audioEngine.setSpectrumVisualizerStyle(style)
    fun setSpectrumVisualizerDamping(damping: com.example.audio.engine.SpectrumVisualizerDamping) =
        audioEngine.setSpectrumVisualizerDamping(damping)
    fun toggleSpectrumVisualizerShowPeaks(show: Boolean) = audioEngine.toggleSpectrumVisualizerShowPeaks(show)
    fun toggleSpectrumColor(enabled: Boolean) = audioEngine.toggleSpectrumColor(enabled)
    fun setSpectrumPresentationMode(mode: com.example.audio.engine.SpectrumPresentationMode) =
        audioEngine.setSpectrumPresentationMode(mode)
    fun toggleNowPlayingArtworkDim(enabled: Boolean) = audioEngine.toggleNowPlayingArtworkDim(enabled)
    fun setArtworkVisibilityMode(mode: com.example.audio.engine.ArtworkVisibilityMode) =
        audioEngine.setArtworkVisibilityMode(mode)
    fun setArtworkDarknessLevel(level: Float) = audioEngine.setArtworkDarknessLevel(level)
    fun toggleShowNowPlayingArtwork(show: Boolean) = audioEngine.toggleShowNowPlayingArtwork(show)
    fun toggleCinencciSound(enabled: Boolean) = audioEngine.toggleCinencciSound(enabled)

    fun resetBufferConfiguration() = audioEngine.resetBufferConfiguration()
    fun resetAudioRoutingPreferences() = audioEngine.resetAudioRoutingPreferences()
    fun resetTransferEngineConfiguration() = audioEngine.resetTransferEngineConfiguration()
    fun resetAndroidBypassRequests() = audioEngine.resetAndroidBypassRequests()
    fun resetAllEngineSettings() = audioEngine.resetAllEngineSettings()

    override fun onCleared() {
        super.onCleared()
        audioEngine.release()
    }

    companion object {
        private const val KEY_AUTO_SCAN_STARTUP = "auto_scan_selected_folders_on_startup"
        private const val KEY_SELECTED_SCAN_FOLDERS = "selected_scan_folders"
        private const val KEY_SELECTED_SCAN_FOLDERS_INITIALIZED = "selected_scan_folders_initialized"
        private const val KEY_SELECTED_SAF_SCAN_URIS = "selected_saf_scan_uris"
        private const val KEY_SELECTED_SAF_SCAN_URIS_INITIALIZED = "selected_saf_scan_uris_initialized"
    }
}
