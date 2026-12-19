package com.example.audio.radio

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.audio.analysis.SpectralObservatoryEngine
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.engine.AudiophileSettings
import com.example.audio.usb.UsbGenericDriverManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Coordinates Internet Radio directory discovery, offline caching, asynchronous stream
 * compatibility detection, byte-accurate Data Limiter enforcement, Favorites/Recents,
 * and Radio stream playback through Cinencci DSP.
 */
class RadioPlaybackManager(
    context: Context,
    val dataLimiter: RadioDataLimiter = RadioDataLimiter(context),
    private val repository: RadioRepository = RadioRepository(context, dataLimiter = dataLimiter),
    private val internetPlayer: InternetRadioPlayer = InternetRadioPlayer(context, dataLimiter = dataLimiter)
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _allStations = MutableStateFlow<List<RadioStation>>(emptyList())
    val allStations: StateFlow<List<RadioStation>> = _allStations.asStateFlow()

    private val _favoriteStations = MutableStateFlow<List<RadioStation>>(emptyList())
    val favoriteStations: StateFlow<List<RadioStation>> = _favoriteStations.asStateFlow()

    private val _recentStations = MutableStateFlow<List<RadioStation>>(emptyList())
    val recentStations: StateFlow<List<RadioStation>> = _recentStations.asStateFlow()

    private val _selectedCategory = MutableStateFlow(RadioCategory.ALL)
    val selectedCategory: StateFlow<RadioCategory> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _isDirectoryLoading = MutableStateFlow(false)
    val isDirectoryLoading: StateFlow<Boolean> = _isDirectoryLoading.asStateFlow()

    private val _showIncompatibleStations = MutableStateFlow(false)
    val showIncompatibleStations: StateFlow<Boolean> = _showIncompatibleStations.asStateFlow()

    private val _radioState = MutableStateFlow(
        RadioPlaybackState(
            dataLimiter = dataLimiter.state.value,
            internetAvailability = if (dataLimiter.state.value.isExhausted) {
                InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
            } else {
                InternetRadioAvailability.AVAILABLE
            }
        )
    )
    val radioState: StateFlow<RadioPlaybackState> = _radioState.asStateFlow()

    private var directoryJob: Job? = null
    private var validationJob: Job? = null
    private var retryJob: Job? = null
    private var reconnectAttempt: Int = 0
    private var activeExternalStateCallback: ((RadioPlaybackState) -> Unit)? = null
    private var networkCallbackRegistered = false
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    init {
        scope.launch {
            dataLimiter.state.collect { limiterState ->
                val cur = _radioState.value
                val nextAvail = when {
                    limiterState.isExhausted -> InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
                    cur.internetAvailability == InternetRadioAvailability.DATA_LIMIT_EXHAUSTED &&
                        cur.isInternetConnected -> InternetRadioAvailability.AVAILABLE
                    else -> cur.internetAvailability
                }
                val updated = cur.copy(
                    dataLimiter = limiterState,
                    internetAvailability = nextAvail
                )
                if (updated != cur) {
                    _radioState.value = updated
                    activeExternalStateCallback?.invoke(updated)
                }
            }
        }
        dataLimiter.onLimitExhausted = { limiterState ->
            internetPlayer.stopStream()
            val exhausted = _radioState.value.copy(
                dataLimiter = limiterState,
                internetAvailability = InternetRadioAvailability.DATA_LIMIT_EXHAUSTED,
                isBuffering = false,
                isPlaying = false,
                isPaused = false,
                dspStatus = RadioDspStatus.DSP_BYPASSED,
                errorMessage = "Data allowance exhausted (${limiterState.usedFormatted} / ${limiterState.limitFormatted})."
            )
            _radioState.value = exhausted
            activeExternalStateCallback?.invoke(exhausted)
        }
    }

    fun initialize() {
        dataLimiter.checkPeriodResetIfNeeded()
        registerNetworkCallbackIfNeeded()
        val cached = repository.loadCachedDirectory()
        updateStationMetrics(cached.stations)
        _favoriteStations.value = cached.favorites
        _recentStations.value = cached.recents
        val limiter = dataLimiter.state.value
        _radioState.value = _radioState.value.copy(
            isInternetConnected = cached.isInternetConnected,
            internetAvailability = if (limiter.isExhausted) {
                InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
            } else {
                cached.availability
            },
            isUsingCachedDirectory = cached.stations.isNotEmpty() && !cached.isInternetConnected,
            lastDirectorySyncEpochMs = cached.lastSyncEpochMs,
            dataLimiter = limiter
        )
        refreshDirectory(autoTriggered = true)
    }

    private fun registerNetworkCallbackIfNeeded() {
        if (networkCallbackRegistered) return
        networkCallbackRegistered = true
        try {
            val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    if (_allStations.value.isNotEmpty()) {
                        validateCurrentStations(forceRefresh = true)
                    } else {
                        refreshDirectory(autoTriggered = true)
                    }
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    dataLimiter.canStartOrContinueStreaming()
                }
            }
            networkCallback = callback
            cm.registerNetworkCallback(req, callback)
        } catch (_: Throwable) {
        }
    }

    fun refreshFavoritesFromCache() {
        _favoriteStations.value = repository.getFavoriteStations()
        _recentStations.value = repository.getRecentStations()
    }

    fun selectCategory(category: RadioCategory) {
        _selectedCategory.value = category
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setShowIncompatibleStations(show: Boolean) {
        _showIncompatibleStations.value = show
    }

    fun setDataLimiterEnabled(enabled: Boolean) {
        val nextLimiter = dataLimiter.setEnabled(enabled)
        if (nextLimiter.isExhausted) {
            internetPlayer.stopStream()
            val blocked = _radioState.value.copy(
                dataLimiter = nextLimiter,
                internetAvailability = InternetRadioAvailability.DATA_LIMIT_EXHAUSTED,
                isBuffering = false,
                isPlaying = false,
                isPaused = false,
                dspStatus = RadioDspStatus.DSP_BYPASSED,
                errorMessage = "Data allowance exhausted (${nextLimiter.usedFormatted} / ${nextLimiter.limitFormatted})."
            )
            _radioState.value = blocked
            activeExternalStateCallback?.invoke(blocked)
        } else {
            val cur = _radioState.value
            val clearedErr = if (cur.internetAvailability == InternetRadioAvailability.DATA_LIMIT_EXHAUSTED) {
                null
            } else cur.errorMessage
            val updated = cur.copy(
                dataLimiter = nextLimiter,
                internetAvailability = if (cur.isInternetConnected) {
                    InternetRadioAvailability.AVAILABLE
                } else {
                    InternetRadioAvailability.INTERNET_REQUIRED
                },
                errorMessage = clearedErr
            )
            _radioState.value = updated
            activeExternalStateCallback?.invoke(updated)
        }
    }

    fun updateDataLimiterConfig(
        limitAmount: Double = dataLimiter.state.value.limitAmount,
        unit: DataLimitUnit = dataLimiter.state.value.unit,
        trackingScope: DataTrackingScope = dataLimiter.state.value.trackingScope,
        resetPeriod: DataResetPeriod = dataLimiter.state.value.resetPeriod
    ) {
        val nextLimiter = dataLimiter.updateConfiguration(limitAmount, unit, trackingScope, resetPeriod)
        val cur = _radioState.value
        val nextAvail = when {
            nextLimiter.isExhausted -> InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
            !cur.isInternetConnected -> InternetRadioAvailability.INTERNET_REQUIRED
            else -> InternetRadioAvailability.AVAILABLE
        }
        val next = cur.copy(
            dataLimiter = nextLimiter,
            internetAvailability = nextAvail,
            errorMessage = if (nextLimiter.isExhausted) cur.errorMessage else if (cur.internetAvailability == InternetRadioAvailability.DATA_LIMIT_EXHAUSTED) null else cur.errorMessage
        )
        _radioState.value = next
        activeExternalStateCallback?.invoke(next)
    }

    fun resetDataLimiterUsage() {
        val nextLimiter = dataLimiter.resetUsageNow()
        val cur = _radioState.value
        val next = cur.copy(
            dataLimiter = nextLimiter,
            internetAvailability = if (cur.isInternetConnected) {
                InternetRadioAvailability.AVAILABLE
            } else {
                InternetRadioAvailability.INTERNET_REQUIRED
            },
            errorMessage = if (cur.internetAvailability == InternetRadioAvailability.DATA_LIMIT_EXHAUSTED) {
                null
            } else {
                cur.errorMessage
            }
        )
        _radioState.value = next
        activeExternalStateCallback?.invoke(next)
    }

    fun refreshDirectory(autoTriggered: Boolean = false) {
        directoryJob?.cancel()
        directoryJob = scope.launch {
            _isDirectoryLoading.value = true
            val result = repository.fetchLiveDirectory(
                searchQuery = _searchQuery.value,
                category = _selectedCategory.value
            )
            updateStationMetrics(result.stations)
            _favoriteStations.value = result.favorites
            _recentStations.value = result.recents
            val limiter = dataLimiter.state.value
            _radioState.value = _radioState.value.copy(
                isInternetConnected = result.isInternetConnected,
                internetAvailability = if (limiter.isExhausted) {
                    InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
                } else {
                    result.availability
                },
                isUsingCachedDirectory = result.isFromCache,
                lastDirectorySyncEpochMs = result.lastSyncEpochMs,
                dataLimiter = limiter,
                errorMessage = if (!autoTriggered) result.errorMessage else _radioState.value.errorMessage
            )
            _isDirectoryLoading.value = false

            if (result.isInternetConnected && result.stations.isNotEmpty() && !limiter.isExhausted) {
                validateCurrentStations(forceRefresh = !autoTriggered)
            }
        }
    }

    fun validateCurrentStations(forceRefresh: Boolean = false) {
        val current = _allStations.value
        if (current.isEmpty()) return
        if (!repository.isInternetConnected()) return
        validationJob?.cancel()
        validationJob = scope.launch {
            _radioState.value = _radioState.value.copy(isValidatingStations = true)
            val validated = repository.validateStations(current, forceRefresh = forceRefresh)
            updateStationMetrics(validated)
            _radioState.value = _radioState.value.copy(isValidatingStations = false)
        }
    }

    private fun updateStationMetrics(stations: List<RadioStation>) {
        _allStations.value = stations
        val compatible = stations.count { it.isCompatible }
        val rejected = stations.count { it.isRejected }
        _radioState.value = _radioState.value.copy(
            compatibleStationCount = compatible,
            rejectedStationCount = rejected
        )
    }

    fun searchStationsLive(query: String) {
        _searchQuery.value = query
        if (query.trim().length >= 2) {
            refreshDirectory(autoTriggered = true)
        }
    }

    fun toggleFavorite(station: RadioStation): Boolean {
        val isFav = repository.toggleFavorite(station)
        _allStations.value = _allStations.value.map {
            if (it.stationUuid == station.stationUuid) it.copy(isFavorite = isFav) else it
        }
        _favoriteStations.value = repository.getFavoriteStations()
        _recentStations.value = repository.getRecentStations()
        val active = _radioState.value.activeStation
        if (active?.stationUuid == station.stationUuid) {
            _radioState.value = _radioState.value.copy(
                activeStation = active.copy(isFavorite = isFav)
            )
        }
        return isFav
    }

    fun nextPlayableStation(): RadioStation? {
        val candidates = _allStations.value.filter { it.isCompatible }
        if (candidates.isEmpty()) return null
        val activeUuid = _radioState.value.activeStation?.stationUuid
        val idx = candidates.indexOfFirst { it.stationUuid == activeUuid }
        return if (idx >= 0) candidates[(idx + 1) % candidates.size] else candidates.first()
    }

    fun previousPlayableStation(): RadioStation? {
        val candidates = _allStations.value.filter { it.isCompatible }
        if (candidates.isEmpty()) return null
        val activeUuid = _radioState.value.activeStation?.stationUuid
        val idx = candidates.indexOfFirst { it.stationUuid == activeUuid }
        return if (idx >= 0) {
            candidates[(idx - 1 + candidates.size) % candidates.size]
        } else {
            candidates.last()
        }
    }

    fun playInternetStation(
        station: RadioStation,
        dspProcessor: DspProcessor,
        dspSettingsProvider: () -> DspSettings,
        engineSettingsProvider: () -> AudiophileSettings,
        spectralObservatory: SpectralObservatoryEngine?,
        usbGenericDriverManager: UsbGenericDriverManager?,
        onStopLocalPlayback: () -> Unit,
        onStateChanged: (RadioPlaybackState) -> Unit
    ) {
        retryJob?.cancel()
        reconnectAttempt = 0
        startInternetStationInternal(
            station = station,
            dspProcessor = dspProcessor,
            dspSettingsProvider = dspSettingsProvider,
            engineSettingsProvider = engineSettingsProvider,
            spectralObservatory = spectralObservatory,
            usbGenericDriverManager = usbGenericDriverManager,
            onStopLocalPlayback = onStopLocalPlayback,
            onStateChanged = onStateChanged,
            isRetryAttempt = false
        )
    }

    private fun startInternetStationInternal(
        station: RadioStation,
        dspProcessor: DspProcessor,
        dspSettingsProvider: () -> DspSettings,
        engineSettingsProvider: () -> AudiophileSettings,
        spectralObservatory: SpectralObservatoryEngine?,
        usbGenericDriverManager: UsbGenericDriverManager?,
        onStopLocalPlayback: () -> Unit,
        onStateChanged: (RadioPlaybackState) -> Unit,
        isRetryAttempt: Boolean
    ) {
        activeExternalStateCallback = onStateChanged
        if (!isRetryAttempt) onStopLocalPlayback()

        if (!dataLimiter.canStartOrContinueStreaming()) {
            val lim = dataLimiter.state.value
            val blockedState = _radioState.value.copy(
                isRadioModeActive = true,
                isBuffering = false,
                isPlaying = false,
                isPaused = false,
                activeStation = station,
                dataLimiter = lim,
                internetAvailability = InternetRadioAvailability.DATA_LIMIT_EXHAUSTED,
                dspStatus = RadioDspStatus.DSP_BYPASSED,
                errorMessage = "Data allowance exhausted (${lim.usedFormatted} / ${lim.limitFormatted}). Reset or raise limit to resume."
            )
            _radioState.value = blockedState
            onStateChanged(blockedState)
            return
        }

        val online = repository.isInternetConnected()
        if (!online) {
            val offlineState = _radioState.value.copy(
                isRadioModeActive = true,
                isInternetConnected = false,
                internetAvailability = InternetRadioAvailability.INTERNET_REQUIRED,
                isBuffering = false,
                isPlaying = false,
                isPaused = false,
                activeStation = station,
                dspStatus = RadioDspStatus.DSP_BYPASSED,
                errorMessage = "Internet connection required to stream ${station.name}."
            )
            _radioState.value = offlineState
            onStateChanged(offlineState)
            return
        }

        repository.recordRecentlyPlayed(station)
        _recentStations.value = repository.getRecentStations()

        internetPlayer.startStream(
            station = station,
            dspProcessor = dspProcessor,
            dspSettingsProvider = dspSettingsProvider,
            engineSettingsProvider = engineSettingsProvider,
            spectralObservatory = spectralObservatory,
            usbGenericDriverManager = usbGenericDriverManager,
            listener = object : InternetRadioPlayer.Listener {
                override fun onStreamBuffering(station: RadioStation) {
                    val next = _radioState.value.copy(
                        isRadioModeActive = true,
                        isInternetConnected = true,
                        internetAvailability = InternetRadioAvailability.AVAILABLE,
                        isBuffering = true,
                        isPlaying = false,
                        isPaused = false,
                        activeStation = station,
                        liveIcyTitle = null,
                        errorMessage = null
                    )
                    _radioState.value = next
                    onStateChanged(next)
                }

                override fun onStreamStarted(
                    station: RadioStation,
                    sampleRateHz: Int,
                    channels: Int,
                    codecLabel: String,
                    dspVerified: Boolean
                ) {
                    val validatedStation = station.copy(
                        availability = RadioStationAvailability.AVAILABLE,
                        compatibilityReason = "",
                        lastValidatedEpochMs = System.currentTimeMillis()
                    )
                    val next = _radioState.value.copy(
                        isRadioModeActive = true,
                        isInternetConnected = true,
                        internetAvailability = InternetRadioAvailability.AVAILABLE,
                        isBuffering = false,
                        isPlaying = true,
                        isPaused = false,
                        activeStation = validatedStation,
                        streamSampleRateHz = sampleRateHz,
                        streamChannels = channels,
                        streamCodecLabel = codecLabel,
                        dspStatus = if (dspVerified) RadioDspStatus.DSP_VERIFIED else RadioDspStatus.DSP_BYPASSED,
                        errorMessage = null
                    )
                    reconnectAttempt = 0
                    retryJob?.cancel()
                    _radioState.value = next
                    onStateChanged(next)
                }

                override fun onIcyMetadata(title: String) {
                    val next = _radioState.value.copy(liveIcyTitle = title)
                    _radioState.value = next
                    onStateChanged(next)
                }

                override fun onStreamPaused() {
                    val next = _radioState.value.copy(
                        isBuffering = false,
                        isPlaying = false,
                        isPaused = true
                    )
                    _radioState.value = next
                    onStateChanged(next)
                }

                override fun onStreamStopped() {
                    val next = _radioState.value.copy(
                        isBuffering = false,
                        isPlaying = false,
                        isPaused = false,
                        dspStatus = RadioDspStatus.DSP_BYPASSED
                    )
                    _radioState.value = next
                    onStateChanged(next)
                }

                override fun onStreamError(message: String, availability: InternetRadioAvailability) {
                    val active = _radioState.value.activeStation
                    val canRetry = availability == InternetRadioAvailability.STREAM_UNAVAILABLE &&
                        active != null &&
                        repository.isInternetConnected() &&
                        dataLimiter.canStartOrContinueStreaming() &&
                        reconnectAttempt < MAX_RECONNECT_ATTEMPTS

                    if (canRetry && active != null) {
                        reconnectAttempt++
                        val attempt = reconnectAttempt
                        val backoffMs = retryDelayMsForAttempt(attempt)
                        val reconnecting = _radioState.value.copy(
                            isBuffering = true,
                            isPlaying = false,
                            isPaused = false,
                            internetAvailability = InternetRadioAvailability.AVAILABLE,
                            dspStatus = RadioDspStatus.DSP_BYPASSED,
                            errorMessage = "Stream interrupted. Reconnecting ($attempt/$MAX_RECONNECT_ATTEMPTS)..."
                        )
                        _radioState.value = reconnecting
                        onStateChanged(reconnecting)
                        retryJob?.cancel()
                        retryJob = scope.launch {
                            delay(backoffMs)
                            startInternetStationInternal(
                                station = active,
                                dspProcessor = dspProcessor,
                                dspSettingsProvider = dspSettingsProvider,
                                engineSettingsProvider = engineSettingsProvider,
                                spectralObservatory = spectralObservatory,
                                usbGenericDriverManager = usbGenericDriverManager,
                                onStopLocalPlayback = onStopLocalPlayback,
                                onStateChanged = onStateChanged,
                                isRetryAttempt = true
                            )
                        }
                        return
                    }

                    if (availability == InternetRadioAvailability.STREAM_UNAVAILABLE && active != null) {
                        val updatedStations = _allStations.value.map {
                            if (it.stationUuid == active.stationUuid) {
                                it.copy(
                                    availability = RadioStationAvailability.UNAVAILABLE,
                                    compatibilityReason = message,
                                    lastValidatedEpochMs = System.currentTimeMillis()
                                )
                            } else it
                        }
                        updateStationMetrics(updatedStations)
                        repository.persistValidatedStations(updatedStations)
                    }
                    val next = _radioState.value.copy(
                        isBuffering = false,
                        isPlaying = false,
                        isPaused = false,
                        internetAvailability = availability,
                        dataLimiter = dataLimiter.state.value,
                        dspStatus = RadioDspStatus.DSP_BYPASSED,
                        errorMessage = message
                    )
                    _radioState.value = next
                    onStateChanged(next)
                }
            }
        )
    }

    fun setVolumeFraction(fraction: Float) {
        internetPlayer.setVolumeFraction(fraction)
    }

    fun pauseRadioPlayback(onStateChanged: ((RadioPlaybackState) -> Unit)? = null) {
        retryJob?.cancel()
        reconnectAttempt = 0
        internetPlayer.pauseStream()
        val next = _radioState.value.copy(isPlaying = false, isPaused = true, isBuffering = false)
        _radioState.value = next
        onStateChanged?.invoke(next)
    }

    fun resumeRadioPlayback(
        dspProcessor: DspProcessor,
        dspSettingsProvider: () -> DspSettings,
        engineSettingsProvider: () -> AudiophileSettings,
        spectralObservatory: SpectralObservatoryEngine?,
        usbGenericDriverManager: UsbGenericDriverManager?,
        onStopLocalPlayback: () -> Unit,
        onStateChanged: (RadioPlaybackState) -> Unit
    ) {
        activeExternalStateCallback = onStateChanged
        if (!dataLimiter.canStartOrContinueStreaming()) {
            val lim = dataLimiter.state.value
            val blocked = _radioState.value.copy(
                dataLimiter = lim,
                internetAvailability = InternetRadioAvailability.DATA_LIMIT_EXHAUSTED,
                isBuffering = false,
                isPlaying = false,
                isPaused = false,
                errorMessage = "Data allowance exhausted (${lim.usedFormatted} / ${lim.limitFormatted})."
            )
            _radioState.value = blocked
            onStateChanged(blocked)
            return
        }

        val cur = _radioState.value
        if (cur.isPaused) {
            internetPlayer.resumeStream()
            val next = cur.copy(isPlaying = true, isPaused = false)
            _radioState.value = next
            onStateChanged(next)
        } else if (cur.activeStation != null) {
            playInternetStation(
                station = cur.activeStation,
                dspProcessor = dspProcessor,
                dspSettingsProvider = dspSettingsProvider,
                engineSettingsProvider = engineSettingsProvider,
                spectralObservatory = spectralObservatory,
                usbGenericDriverManager = usbGenericDriverManager,
                onStopLocalPlayback = onStopLocalPlayback,
                onStateChanged = onStateChanged
            )
        }
    }

    fun stopRadioPlayback(exitRadioMode: Boolean = false) {
        retryJob?.cancel()
        reconnectAttempt = 0
        internetPlayer.stopStream()
        _radioState.value = _radioState.value.copy(
            isRadioModeActive = if (exitRadioMode) false else _radioState.value.isRadioModeActive,
            isBuffering = false,
            isPlaying = false,
            isPaused = false,
            dspStatus = RadioDspStatus.DSP_BYPASSED
        )
    }

    fun setRadioModeActive(active: Boolean) {
        _radioState.value = _radioState.value.copy(isRadioModeActive = active)
    }

    fun clearError() {
        _radioState.value = _radioState.value.copy(errorMessage = null)
    }

    fun release() {
        retryJob?.cancel()
        directoryJob?.cancel()
        validationJob?.cancel()
        internetPlayer.stopStream()
        if (networkCallbackRegistered) {
            networkCallbackRegistered = false
            try {
                val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                networkCallback?.let { cm?.unregisterNetworkCallback(it) }
            } catch (_: Throwable) {
            }
            networkCallback = null
        }
        scope.cancel()
    }

    companion object {
        const val MAX_RECONNECT_ATTEMPTS = 3

        fun retryDelayMsForAttempt(attempt: Int): Long {
            val clamped = attempt.coerceIn(1, MAX_RECONNECT_ATTEMPTS)
            return 2000L shl (clamped - 1)
        }
    }
}
