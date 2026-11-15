package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.dsp.DspPresetRepository
import com.example.audio.dsp.DspSettings
import com.example.audio.engine.AudioEngine
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.SignalPathInfo
import com.example.audio.stems.StemSettings
import android.content.Context
import com.example.data.db.AppDatabase
import com.example.data.model.Track
import com.example.data.model.TrackBookmark
import com.example.data.repository.MediaRepository
import com.example.data.repository.ScanResult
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

data class ScanProgressState(
    val isScanning: Boolean = false,
    val filesScanned: Int = 0,
    val currentFile: String = ""
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application)
    private val repository = MediaRepository(application, database.trackDao(), database.playlistDao(), database.trackBookmarkDao())
    val audioEngine = AudioEngine(application)
    val dspPresetRepository = DspPresetRepository(database.dspPresetDao())

    private val prefs = application.getSharedPreferences("auris_preferences", Context.MODE_PRIVATE)

    private val _currentTab = MutableStateFlow(ScreenTab.LIBRARY)
    val currentTab: StateFlow<ScreenTab> = _currentTab.asStateFlow()

    private val _libraryFilter = MutableStateFlow(LibraryFilter.ALL)
    val libraryFilter: StateFlow<LibraryFilter> = _libraryFilter.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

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
    val playbackPositionMs: StateFlow<Long> = audioEngine.playbackPositionMs
    val durationMs: StateFlow<Long> = audioEngine.durationMs
    val spectrumBands: StateFlow<FloatArray> = audioEngine.spectrumBands
    val vuMeterLeftDb: StateFlow<Float> = audioEngine.vuMeterLeftDb
    val vuMeterRightDb: StateFlow<Float> = audioEngine.vuMeterRightDb
    val signalPath: StateFlow<SignalPathInfo> = audioEngine.signalPath
    val streamDiagnostics: StateFlow<com.example.audio.engine.AudioEngineDiagnostics> = audioEngine.streamDiagnostics
    val audioFocusState: StateFlow<String> = audioEngine.audioFocusState
    val audiophileSettings: StateFlow<AudiophileSettings> = audioEngine.settings
    val isGaplessPreloaded: StateFlow<Boolean> = audioEngine.isGaplessPreloaded
    val playbackQueue: StateFlow<List<Track>> = audioEngine.playbackQueue
    val playbackError: StateFlow<String?> = audioEngine.playbackError
    fun clearPlaybackError() = audioEngine.clearPlaybackError()

    // Playback modes, sleep timer & analog volume
    val repeatMode = audioEngine.repeatMode
    val isShuffle = audioEngine.isShuffle
    val sleepTimerRemainingSec = audioEngine.sleepTimerRemainingSec
    val analogVolumeFraction = audioEngine.analogVolumeFraction
    val analogVolumeDb = audioEngine.analogVolumeDb

    // A/B Playback Loop
    val isLoopActive = audioEngine.isLoopActive
    val loopStartMs = audioEngine.loopStartMs
    val loopEndMs = audioEngine.loopEndMs

    fun setLoopA(timeMs: Long) = audioEngine.setLoopA(timeMs)
    fun setLoopB(timeMs: Long) = audioEngine.setLoopB(timeMs)
    fun toggleLoopActive(active: Boolean) = audioEngine.toggleLoopActive(active)
    fun clearLoop() = audioEngine.clearLoop()
    fun nudgeLoopA(deltaMs: Long) = audioEngine.nudgeLoopA(deltaMs)
    fun nudgeLoopB(deltaMs: Long) = audioEngine.nudgeLoopB(deltaMs)

    // Playback Speed with Pitch Lock
    val playbackSpeed = audioEngine.playbackSpeed
    val isPitchLock = audioEngine.isPitchLock

    fun setPlaybackSpeed(speed: Float) = audioEngine.setPlaybackSpeed(speed)
    fun togglePitchLock(enabled: Boolean) = audioEngine.togglePitchLock(enabled)
    fun resetPlaybackSpeed() = audioEngine.resetPlaybackSpeed()

    // 4-Stem Audio Source Separation
    val stemSettings: StateFlow<StemSettings> = audioEngine.stemSettings
    fun updateStemSettings(settings: StemSettings) = audioEngine.updateStemSettings(settings)
    fun resetStemSettingsNeutral() = audioEngine.resetStemSettingsNeutral()

    // Track Bookmarks
    fun getBookmarksForTrack(signatureHash: String) = repository.getBookmarksForTrack(signatureHash)

    fun saveBookmark(trackId: Long, signatureHash: String, name: String, timestampMs: Long) {
        viewModelScope.launch {
            repository.saveBookmark(trackId, signatureHash, name, timestampMs)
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
    val dspPresets: StateFlow<List<DspPresetEntity>> = dspPresetRepository.allPresets.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun addToQueue(track: Track) = audioEngine.addToQueue(track)
    fun removeFromQueue(index: Int) = audioEngine.removeFromQueue(index)
    fun clearQueue() = audioEngine.clearQueue()
    fun cycleRepeatMode() = audioEngine.cycleRepeatMode()
    fun toggleShuffle() = audioEngine.toggleShuffle()
    fun setSleepTimer(minutes: Int?) = audioEngine.setSleepTimer(minutes)
    fun setSleepTimerEndOfTrack() = audioEngine.setSleepTimerEndOfTrack()
    fun setAnalogVolume(fraction: Float) = audioEngine.setAnalogVolume(fraction)

    // DSP mutations
    fun updateDspSettings(settings: DspSettings) {
        audioEngine.updateDspSettings(settings)
    }

    fun saveCustomPreset(name: String, settings: DspSettings) {
        viewModelScope.launch {
            dspPresetRepository.saveCustomPreset(name, "Custom", settings)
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
            fmt.contains("FLAC", ignoreCase = true) -> "FLAC"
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

    // Reactive track list with filtering, search, folder toggles, and format toggles
    val displayedTracks: StateFlow<List<Track>> = combine(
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
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    fun playNext(track: Track) = audioEngine.playNext(track)
    fun playNextList(tracks: List<Track>) = audioEngine.playNextList(tracks)
    fun addToQueueList(tracks: List<Track>) = audioEngine.addToQueueList(tracks)

    fun playEphemeralTrack(track: Track) {
        audioEngine.playEphemeralTrack(track)
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    fun reorderPlaylistTracks(playlistId: Long, trackIds: List<Long>) {
        viewModelScope.launch {
            repository.reorderPlaylistTracks(playlistId, trackIds)
        }
    }

    // Bluetooth Connection Engine State
    val bluetoothManager = audioEngine.bluetoothManager
    val connectedBluetoothDevice = bluetoothManager.connectedDevice
    val isBluetoothActive: StateFlow<Boolean> = bluetoothManager.connectedDevice.map { it?.isA2dpActive == true }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = false
    )
    val isAutoReconnect: StateFlow<Boolean> = bluetoothManager.isAutoReconnectEnabled
    fun setAutoReconnect(enabled: Boolean) = bluetoothManager.setAutoReconnect(enabled)
    fun refreshBluetooth() = bluetoothManager.refreshBluetoothState()

    val adaptiveVolumeLabel: StateFlow<String> = audioEngine.adaptiveVolumeLabel

    private val _scanProgress = MutableStateFlow(ScanProgressState())
    val scanProgress: StateFlow<ScanProgressState> = _scanProgress.asStateFlow()

    init {
        com.example.audio.service.AudioEngineHolder.instance = audioEngine

        audioEngine.onGhostTrackDetected = { ghostTrack ->
            viewModelScope.launch {
                repository.deleteTrack(ghostTrack.id)
                _scanBannerText.value = "File '${ghostTrack.title}' no longer exists on disk and was removed from library"
            }
        }

        viewModelScope.launch {
            repository.purgeTestTracksAndPlaylists()
            dspPresetRepository.seedBuiltInPresetsIfEmpty()
        }
    }

    fun selectTab(tab: ScreenTab) {
        _currentTab.value = tab
    }

    fun setLibraryFilter(filter: LibraryFilter) {
        _libraryFilter.value = filter
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun playTrackList(tracks: List<Track>, startIndex: Int) {
        audioEngine.playTrackList(tracks, startIndex)
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    fun playTrack(track: Track) {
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
        audioEngine.playQueueIndex(index)
        _currentTab.value = ScreenTab.NOW_PLAYING
    }

    fun togglePlayPause() = audioEngine.togglePlayPause()

    fun skipNext() = audioEngine.skipToNext()

    fun skipPrevious() = audioEngine.skipToPrevious()

    fun seekTo(positionMs: Long) = audioEngine.seekTo(positionMs)

    fun startMediaScan(customFolders: List<String>? = null) {
        viewModelScope.launch {
            _isScanning.value = true
            _scanProgress.value = ScanProgressState(isScanning = true, filesScanned = 0, currentFile = "Preparing storage scanner...")
            _scanBannerText.value = if (!customFolders.isNullOrEmpty()) "Scanning selected folder(s)..." else "Scanning storage for high-res media..."
            val result = repository.scanMediaLibrary(
                customFolders = customFolders,
                onProgress = { scanned, current ->
                    _scanProgress.value = ScanProgressState(isScanning = true, filesScanned = scanned, currentFile = current)
                }
            )
            _lastScanResult.value = result
            _isScanning.value = false
            _scanProgress.value = ScanProgressState(isScanning = false, filesScanned = result.totalDiscovered, currentFile = "Completed")
            _scanBannerText.value = "Indexed ${result.totalDiscovered} files • ${result.duplicatesSkipped} duplicates skipped • ${result.ghostFilesPruned} ghost files pruned (${result.scanDurationMs}ms)"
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
        audioEngine.updateSettings(audioEngine.settings.value.copy(outputEngine = type))
    }

    fun toggleBitPerfect(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(isBitPerfectEnabled = enabled))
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

    fun toggleBypassAndroidVolume(enabled: Boolean) {
        audioEngine.updateSettings(audioEngine.settings.value.copy(bypassAndroidVolume = enabled))
    }

    override fun onCleared() {
        super.onCleared()
        audioEngine.release()
    }
}
