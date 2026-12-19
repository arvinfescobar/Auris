package com.example.audio.engine

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.example.BuildConfig
import com.example.audio.analysis.SpectralObservatoryEngine
import com.example.audio.bluetooth.BluetoothAudioManager
import com.example.audio.capabilities.DeviceAudioCapabilitiesInspector
import com.example.audio.capabilities.DeviceAudioCapabilityReport
import com.example.audio.decoder.CinencciMediaDecoder
import com.example.audio.decoder.LoopConfig
import com.example.audio.decoder.SpeedConfig
import com.example.audio.decoder.StreamRuntimeTelemetry
import com.example.audio.dsp.AudioAnalysisSnapshot
import com.example.audio.dsp.DspClipTelemetry
import com.example.audio.dsp.DspPreferencesStore
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.dsp.DspPresetRepository
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspProcessorStage
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.DynamicsTelemetry
import com.example.audio.dsp.FirEngineDiagnostics
import com.example.audio.dsp.FirImpulseEngine
import com.example.audio.dsp.FirImpulseSummary
import com.example.audio.dsp.LoadedImpulseResponse
import com.example.audio.dsp.NativeFirConvolver
import com.example.audio.hal.AdaptiveDmaBufferPlan
import com.example.audio.hal.DirectHalManager
import com.example.audio.nativeengine.NativeAAudioEngine
import com.example.audio.nativeengine.NativeDecodeEngine
import com.example.audio.service.CinencciPlaybackService
import com.example.audio.spatial.HeadOrientationEuler
import com.example.audio.spatial.HeadTrackingSensorManager
import com.example.audio.spatial.NativeSpatialEngine
import com.example.audio.spatial.SpatialPresetStore
import com.example.audio.spatial.SpatialRuntimeState
import com.example.audio.stems.StemSettings
import com.example.audio.usb.GenericDriverConnectionStatus
import com.example.audio.usb.GenericDriverDiagnostics
import com.example.audio.usb.UsbAudioManager
import com.example.audio.usb.UsbBitPerfectStatus
import com.example.audio.usb.UsbGenericDriverManager
import com.example.audio.usb.UsbStreamRuntimeSnapshot
import com.example.data.art.RawArtworkCapabilityEvaluator
import com.example.data.art.RawArtworkCapabilityReport
import com.example.data.model.DynamicRangeSource
import com.example.data.model.Track
import com.example.data.model.TrackBookmark
import com.example.data.scanner.BackgroundEnrichmentEngine
import com.example.audio.radio.DataLimitUnit
import com.example.audio.radio.DataResetPeriod
import com.example.audio.radio.DataTrackingScope
import com.example.audio.radio.RadioCategory
import com.example.audio.radio.RadioPlaybackManager
import com.example.audio.radio.RadioPlaybackState
import com.example.audio.radio.RadioStation
import com.example.ui.widget.CinencciMusicWidgetProvider
import java.io.File
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.round
import kotlin.math.roundToInt

enum class PlaybackRepeatMode(val label: String) {
    REPEAT_OFF("Off"),
    REPEAT_ALL("All"),
    REPEAT_ONE("Once"),
    PLAY_THEN_STOP("Play & Stop")
}

data class ShuffleEventNotice(
    val id: Long = System.nanoTime(),
    val trackCount: Int = 0,
    val triggeredByMotion: Boolean = false,
    val nextTrackTitle: String? = null
)

data class BookmarkPlaybackState(
    val isActive: Boolean = false,
    val bookmarks: List<TrackBookmark> = emptyList(),
    val activeIndex: Int = 0,
    val activeBookmarkId: Long? = null
)

data class SignalPathInfo(
    val sourceFormat: String,
    val sourceSpec: String,
    val engineMode: String,
    val isBitPerfect: Boolean,
    val isBitPerfectVerified: Boolean = false,
    val bitPerfectAuditReason: String = "Auditing hardware transport",
    val dspBypassed: Boolean,
    val audioFlingerBypassed: Boolean,
    val isMixerBypassedVerified: Boolean = false,
    val mixerBypassAuditReason: String = "Auditing mixer status",
    val isDigitalVolumeBypassed: Boolean = false,
    val isDigitalVolumeBypassedVerified: Boolean = false,
    val digitalVolumeAuditReason: String = "Auditing volume attenuation",
    val isMmapExclusiveRequested: Boolean = false,
    val isMmapExclusiveVerified: Boolean = false,
    val mmapAuditReason: String = "Auditing AAudio HAL metrics",
    val isRawPcmRequested: Boolean = true,
    val isRawPcmVerified: Boolean = false,
    val rawPcmAuditReason: String = "Auditing RAW PCM linear output path",
    val isBluetoothActive: Boolean = false,
    val bluetoothAuditReason: String? = null,
    val isUsbAudioConnected: Boolean = false,
    val isUsbBitPerfectVerified: Boolean = false,
    val usbBitPerfectStatusLabel: String = "USB DISCONNECTED",
    val usbAudioAuditReason: String? = null,
    val outputTarget: String,
    val outputSpec: String,
    val bufferLatencyMs: Float,
    val dynamicRange: Int? = null,
    val dynamicRangeSource: DynamicRangeSource = DynamicRangeSource.UNAVAILABLE,
    val transportBadge: String = "STANDARD",
    val halStatus: String = "AudioTrack Shared Transport (Standard)",
    val dspSummary: String = "Bypassed",
    val decodedFormatSpec: String = "Idle",
    val dspInternalPrecision: String = "32-bit Float / 64-bit Double Internal",
    val verifiedOutputFormatSpec: String = "Idle",
    val resamplerAndDitherNote: String = "Idle (Adapts to active output device capabilities)",
    val effectiveOutputLatencyMs: Int = 0,
    val noiseShapingStatus: String = "Off (Untouched)"
)

data class AudioEngineDiagnostics(
    val androidVersion: String = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()} (API ${Build.VERSION.SDK_INT})",
    val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
    val cinencciVersionBuild: String = "${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
    val audioApi: String = "AudioTrack",
    val requestedSharingMode: String = "EXCLUSIVE (Requested)",
    val actualSharingMode: String = "SHARED",
    val mmapStatus: String = if (NativeAAudioEngine.isNativeLoaded()) {
        "Idle (Native libcinencci_aaudio Ready • Pending Stream)"
    } else {
        "False (AudioTrack backend; native libcinencci_aaudio unavailable)"
    },
    val rawPcmStatus: String = "Idle (RAW PCM Requested • Pending Stream)",
    val performanceMode: String = "LOW_LATENCY",
    val actualOutputDevice: String = "Internal Speaker",
    val sampleRate: String = "48000 Hz",
    val pcmFormat: String = "PCM_I16",
    val channelCount: Int = 2,
    val framesPerBurst: Int = 192,
    val bufferSizeFrames: Int = 0,
    val bufferCapacityFrames: Int = 0,
    val underrunCount: Int = 0,
    val streamState: String = "IDLE",
    val errorCodes: String = "0 (OK)",
    val recoveryEvents: Int = 0,
    val audioFocusState: String = "IDLE",
    val usbDacName: String = "None",
    val usbDeviceIdInfo: String = "—",
    val usbBitPerfectStatus: String = "USB DISCONNECTED",
    val requestedMixerBehavior: String = "NONE",
    val actualMixerBehavior: String = "NONE",
    val usbFallbackReason: String? = null,
    val firDiagnostics: FirEngineDiagnostics = FirEngineDiagnostics(),
    val effectiveOutputLatencyMs: Int = 0,
    val adaptiveDmaSummary: String = "",
    val decoderEngine: String = "ANDE (Ready)",
    val neonSimdStatus: String = "Checking CPU SIMD"
)

class AudioEngine(private val context: Context) {

    private val audioScope = CoroutineScope(Dispatchers.Default)
    private val firScopeJob = SupervisorJob()
    private val firConfigScope = CoroutineScope(firScopeJob + Dispatchers.Default)
    private val firConfigMutex = Mutex()
    private val firConfigGeneration = AtomicLong(0L)
    private val sofaScopeJob = SupervisorJob()
    private val sofaLoadScope = CoroutineScope(sofaScopeJob + Dispatchers.IO)
    private val sofaLoadMutex = Mutex()
    private val sofaLoadGeneration = AtomicLong(0L)
    private var sleepTimerJob: Job? = null

    private val enginePrefsStore = EnginePreferencesStore(context)
    private val dspPrefsStore = DspPreferencesStore(context)

    val directHalManager = DirectHalManager(context)
    val dspProcessor = DspProcessor(context)
    val spectralObservatory = SpectralObservatoryEngine()
    private val mediaDecoder = CinencciMediaDecoder(context)

    private val _dspSettings = MutableStateFlow(dspPrefsStore.loadSettings())
    val dspSettings: StateFlow<DspSettings> = _dspSettings.asStateFlow()

    private val _dynamicsTelemetry = MutableStateFlow(DynamicsTelemetry())
    val dynamicsTelemetry: StateFlow<DynamicsTelemetry> = _dynamicsTelemetry.asStateFlow()

    private val _analysisSnapshot = MutableStateFlow(AudioAnalysisSnapshot())
    val analysisSnapshot: StateFlow<AudioAnalysisSnapshot> = _analysisSnapshot.asStateFlow()

    private val _firSummary = MutableStateFlow(dspProcessor.getFirSummary(_dspSettings.value.convolution))
    val firSummary: StateFlow<FirImpulseSummary> = _firSummary.asStateFlow()

    private val _firDiagnostics = MutableStateFlow(dspProcessor.getFirDiagnostics(_dspSettings.value.convolution.isEnabled))
    val firDiagnostics: StateFlow<FirEngineDiagnostics> = _firDiagnostics.asStateFlow()

    private val isFirBenchmarkRunning = java.util.concurrent.atomic.AtomicBoolean(false)

    @Volatile
    private var lastBenchmarkKey: Triple<Int, Int, String>? = null

    @Volatile
    private var pendingRejectedCustomIr: LoadedImpulseResponse? = null

    private val _presetNotes = MutableStateFlow(dspPrefsStore.loadAllPresetNotes())
    val presetNotes: StateFlow<Map<String, String>> = _presetNotes.asStateFlow()

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    private val _lifecycleState = MutableStateFlow(PlaybackLifecycleState.IDLE)
    val lifecycleState: StateFlow<PlaybackLifecycleState> = _lifecycleState.asStateFlow()

    private val _statusPresentation = MutableStateFlow(PlaybackStatusPresentation())
    val statusPresentation: StateFlow<PlaybackStatusPresentation> = _statusPresentation.asStateFlow()

    private val _playbackPositionMs = MutableStateFlow(0L)
    val playbackPositionMs: StateFlow<Long> = _playbackPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _spectrumBands = MutableStateFlow(FloatArray(64) { 0f })
    val spectrumBands: StateFlow<FloatArray> = _spectrumBands.asStateFlow()

    private val _vuMeterLeftDb = MutableStateFlow(-60f)
    val vuMeterLeftDb: StateFlow<Float> = _vuMeterLeftDb.asStateFlow()

    private val _vuMeterRightDb = MutableStateFlow(-60f)
    val vuMeterRightDb: StateFlow<Float> = _vuMeterRightDb.asStateFlow()

    private val _isGaplessPreloaded = MutableStateFlow(false)
    val isGaplessPreloaded: StateFlow<Boolean> = _isGaplessPreloaded.asStateFlow()

    private val _settings = MutableStateFlow(enginePrefsStore.loadSettings())
    val settings: StateFlow<AudiophileSettings> = _settings.asStateFlow()

    private val _isExternalAudioOutputConnected = MutableStateFlow(false)
    val isExternalAudioOutputConnected: StateFlow<Boolean> = _isExternalAudioOutputConnected.asStateFlow()

    private val _activeDspSummary = MutableStateFlow("")
    val activeDspSummary: StateFlow<String> = _activeDspSummary.asStateFlow()

    private val _signalPath = MutableStateFlow(defaultSignalPath())
    val signalPath: StateFlow<SignalPathInfo> = _signalPath.asStateFlow()

    private val _playbackQueue = MutableStateFlow<List<Track>>(emptyList())
    val playbackQueue: StateFlow<List<Track>> = _playbackQueue.asStateFlow()

    // Tracks already played during the current pass (visually & playback-disabled in queue until Repeat All / Play Again / Play Next / Play as)
    private val _playedQueueTrackIds = MutableStateFlow<Set<Long>>(emptySet())
    val playedQueueTrackIds: StateFlow<Set<Long>> = _playedQueueTrackIds.asStateFlow()

    // Live + preset DSP clipping telemetry & deterministic per-track Auto Preamp Gain state
    private val _dspClipTelemetry = MutableStateFlow(DspClipTelemetry())
    val dspClipTelemetry: StateFlow<DspClipTelemetry> = _dspClipTelemetry.asStateFlow()

    @Volatile
    private var currentTrackReplayGainDb: Float? = null

    @Volatile
    private var currentTrackReplayGainPeak: Float? = null

    @Volatile
    private var lockedAutoPreampDb: Float? = null

    // Playback modes: Repeat (defaults to OFF) & Shuffle
    private val _repeatMode = MutableStateFlow(PlaybackRepeatMode.REPEAT_OFF)
    val repeatMode: StateFlow<PlaybackRepeatMode> = _repeatMode.asStateFlow()

    private val _isShuffle = MutableStateFlow(false)
    val isShuffle: StateFlow<Boolean> = _isShuffle.asStateFlow()

    private val _shuffleEventNotice = MutableSharedFlow<ShuffleEventNotice>(extraBufferCapacity = 4)
    val shuffleEventNotice: SharedFlow<ShuffleEventNotice> = _shuffleEventNotice.asSharedFlow()

    // Sleep Timer
    private val _sleepTimerRemainingSec = MutableStateFlow<Int?>(null)
    val sleepTimerRemainingSec: StateFlow<Int?> = _sleepTimerRemainingSec.asStateFlow()
    private var stopAfterCurrentTrack = false

    // A/B Playback Loop & Sequential Bookmarks
    private val _isLoopActive = MutableStateFlow(false)
    val isLoopActive: StateFlow<Boolean> = _isLoopActive.asStateFlow()

    private val _loopStartMs = MutableStateFlow<Long?>(null)
    val loopStartMs: StateFlow<Long?> = _loopStartMs.asStateFlow()

    private val _loopEndMs = MutableStateFlow<Long?>(null)
    val loopEndMs: StateFlow<Long?> = _loopEndMs.asStateFlow()

    private val _bookmarkPlaybackState = MutableStateFlow(BookmarkPlaybackState())
    val bookmarkPlaybackState: StateFlow<BookmarkPlaybackState> = _bookmarkPlaybackState.asStateFlow()

    private val streamLockdownController = StreamLockdownController(context)
    private val _streamLockdownStatus = MutableStateFlow(StreamLockdownStatus())
    val streamLockdownStatus: StateFlow<StreamLockdownStatus> = _streamLockdownStatus.asStateFlow()

    private val _rawCoverArtReport = MutableStateFlow(
        RawArtworkCapabilityEvaluator.evaluate(context, heavyDspActive = false)
    )
    val rawCoverArtReport: StateFlow<RawArtworkCapabilityReport> = _rawCoverArtReport.asStateFlow()

    // Playback Speed with Pitch Lock
    private val _playbackSpeed = MutableStateFlow(1.0f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private val _isPitchLock = MutableStateFlow(true)
    val isPitchLock: StateFlow<Boolean> = _isPitchLock.asStateFlow()

    // 4-Stem Audio Source Separation
    private val _stemSettings = MutableStateFlow(StemSettings())
    val stemSettings: StateFlow<StemSettings> = _stemSettings.asStateFlow()

    // Analog Logarithmic Volume Control (0dBFS = 100% = 1.0f)
    private val _analogVolumeFraction = MutableStateFlow(1.0f)
    val analogVolumeFraction: StateFlow<Float> = _analogVolumeFraction.asStateFlow()

    private val _analogVolumeDb = MutableStateFlow(0.0f)
    val analogVolumeDb: StateFlow<Float> = _analogVolumeDb.asStateFlow()

    private val _volumeGuardAttenuationDb = MutableStateFlow(0.0f)
    val volumeGuardAttenuationDb: StateFlow<Float> = _volumeGuardAttenuationDb.asStateFlow()

    @Volatile
    private var userBaselineVolumeFraction: Float = 1.0f

    @Volatile
    private var lastGuardStreamWriteMs: Long = 0L

    @Volatile
    private var playbackVolumeGuardEvaluated: Boolean = false

    private val trackObservedClipExcessDb = java.util.concurrent.ConcurrentHashMap<String, Float>()

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var volumeReceiver: BroadcastReceiver? = null
    private var usbHotplugReceiver: BroadcastReceiver? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null

    @Volatile
    private var lastRouteRefreshMs: Long = 0L

    val spatialPresetStore = SpatialPresetStore(context)
    private val headTrackingManager = HeadTrackingSensorManager(context) { euler ->
        dspProcessor.updateHeadOrientation(euler.yawDeg, euler.pitchDeg, euler.rollDeg)
        refreshSpatialRuntimeState(eulerOverride = euler)
    }
    private val shakeDetector = ShakeToShuffleDetector(context) {
        if (_settings.value.isShakeToShuffleEnabled) {
            shuffleCurrentPlaylist(triggeredByMotion = true)
        }
    }.also { detector ->
        detector.setSensitivity(_settings.value.shakeSensitivity)
    }

    val isAccelerometerAvailable: Boolean
        get() = shakeDetector.isSensorAvailable

    @Volatile
    private var isMotionDetectionForeground: Boolean = false
    @Volatile
    private var cachedSofaMetadata: com.example.audio.spatial.SofaProfileMetadata? = null
    @Volatile
    private var isSofaLoading: Boolean = false
    @Volatile
    private var lastSofaImportError: String = ""
    private val _spatialRuntimeState = MutableStateFlow(SpatialRuntimeState())
    val spatialRuntimeState: StateFlow<SpatialRuntimeState> = _spatialRuntimeState.asStateFlow()

    private var currentIndex: Int = -1
    private var originalQueue: List<Track> = emptyList()
    private var remainingTracksInPass: Int = 0
    private val playbackGeneration = AtomicLong(0L)
    private var lastPreviousTapMs: Long = 0L
    private var lastNavigationDirection: Int = 1 // 1 = forward, -1 = backward
    private var consecutivePlaybackErrors: Int = 0

    private fun rotateQueueToIndexFirst(list: List<Track>, index: Int): List<Track> {
        if (list.isEmpty()) return emptyList()
        val idx = index.coerceIn(0, list.lastIndex)
        if (idx == 0) return ArrayList(list)
        return ArrayList<Track>(list.size).apply {
            addAll(list.subList(idx, list.size))
            addAll(list.subList(0, idx))
        }
    }

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    fun clearPlaybackError() {
        _playbackError.value = null
    }

    @Volatile
    private var lastTelemetry: StreamRuntimeTelemetry? = null

    val bluetoothManager = BluetoothAudioManager(context)
    val usbAudioManager = UsbAudioManager(context)
    val usbGenericDriverManager = UsbGenericDriverManager(context)
    val genericDriverDiagnostics: StateFlow<GenericDriverDiagnostics> = usbGenericDriverManager.diagnostics
    val capabilitiesInspector = DeviceAudioCapabilitiesInspector(context)
    val radioPlaybackManager = RadioPlaybackManager(context)
    val radioState: StateFlow<RadioPlaybackState> = radioPlaybackManager.radioState
    val radioStations: StateFlow<List<RadioStation>> = radioPlaybackManager.allStations
    val radioFavoriteStations: StateFlow<List<RadioStation>> = radioPlaybackManager.favoriteStations
    val radioRecentStations: StateFlow<List<RadioStation>> = radioPlaybackManager.recentStations
    val radioCategory: StateFlow<RadioCategory> = radioPlaybackManager.selectedCategory
    val radioSearchQuery: StateFlow<String> = radioPlaybackManager.searchQuery
    val radioDirectoryLoading: StateFlow<Boolean> = radioPlaybackManager.isDirectoryLoading
    var onGhostTrackDetected: ((Track) -> Unit)? = null

    private val _capabilityReport = MutableStateFlow(DeviceAudioCapabilityReport())
    val capabilityReport: StateFlow<DeviceAudioCapabilityReport> = _capabilityReport.asStateFlow()

    private val _adaptiveVolumeLabel = MutableStateFlow("Device Volume")
    val adaptiveVolumeLabel: StateFlow<String> = _adaptiveVolumeLabel.asStateFlow()

    private val _audioFocusState = MutableStateFlow("IDLE")
    val audioFocusState: StateFlow<String> = _audioFocusState.asStateFlow()

    private val _adaptiveDmaPlan = MutableStateFlow(computeAdaptiveDmaPlanSnapshot())
    val adaptiveDmaPlan: StateFlow<AdaptiveDmaBufferPlan> = _adaptiveDmaPlan.asStateFlow()

    private val _streamDiagnostics = MutableStateFlow(buildDiagnosticsSnapshot())
    val streamDiagnostics: StateFlow<AudioEngineDiagnostics> = _streamDiagnostics.asStateFlow()

    private val focusLock = Any()
    private var audioFocusRequest: AudioFocusRequest? = null
    private var hasAudioFocus = false
    private var resumeOnFocusGain = false
    private var playbackDelayed = false

    private val audioFocusChangeListener = AudioManager.OnAudioFocusChangeListener { focusChange ->
        when (focusChange) {
            AudioManager.AUDIOFOCUS_GAIN -> {
                synchronized(focusLock) {
                    hasAudioFocus = true
                    _audioFocusState.value = "AUDIOFOCUS_GAIN (Active)"
                    mediaDecoder.setDuckGain(1.0f)
                    if (playbackDelayed || resumeOnFocusGain) {
                        playbackDelayed = false
                        resumeOnFocusGain = false
                        _lifecycleState.value = PlaybackLifecycleState.PLAYING
                        _isPlaying.value = true
                        mediaDecoder.resume()
                        updateSignalPath()
                        syncPlaybackUiTargets()
                    }
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                synchronized(focusLock) {
                    hasAudioFocus = false
                    resumeOnFocusGain = false
                    playbackDelayed = false
                    _audioFocusState.value = "AUDIOFOCUS_LOSS (Paused)"
                }
                pauseInternal(abandonFocus = true)
                mediaDecoder.releaseWarmStream()
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                synchronized(focusLock) {
                    resumeOnFocusGain = _isPlaying.value
                    playbackDelayed = false
                    _audioFocusState.value = "AUDIOFOCUS_LOSS_TRANSIENT (Paused)"
                }
                pauseInternal(abandonFocus = false)
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (_streamLockdownStatus.value.isLockedDownActive) {
                    mediaDecoder.setDuckGain(1.0f)
                    _audioFocusState.value = "STREAM_LOCKDOWN (Ducking Blocked)"
                } else {
                    mediaDecoder.setDuckGain(0.25f)
                    _audioFocusState.value = "AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK (Ducking)"
                }
            }
        }
        updateSignalPath()
    }

    init {
        com.example.audio.service.AudioEngineHolder.instance = this
        mediaDecoder.setUsbGenericDriverManager(usbGenericDriverManager)
        mediaDecoder.setGenericUsbHardwareVolume(
            _settings.value.isGenericUsbHardwareVolumeEnabled,
            _analogVolumeFraction.value
        )
        spectralObservatory.startWorker()
        radioPlaybackManager.initialize()
        val savedSofa = spatialPresetStore.loadSavedSofaMetadata()
        cachedSofaMetadata = savedSofa
        if (savedSofa != null && NativeSpatialEngine.isLibraryLoaded) {
            val initGen = sofaLoadGeneration.incrementAndGet()
            isSofaLoading = true
            sofaLoadScope.launch {
                sofaLoadMutex.withLock {
                    if (sofaLoadGeneration.get() != initGen) return@withLock
                    val ok = dspProcessor.loadCustomSofaFile(savedSofa.internalFilePath)
                    if (!ok) {
                        lastSofaImportError = dspProcessor.getSofaStatusSnapshot().errorMessage
                            .ifBlank { "Previously saved SOFA profile could not be loaded; using KEMAR fallback." }
                    } else {
                        lastSofaImportError = ""
                    }
                    isSofaLoading = false
                    refreshSpatialRuntimeState()
                    updateSignalPath()
                }
            }
        }
        val initialConv = _dspSettings.value.convolution
        val initialExt = computeExternalAudioOutputConnected()
        _isExternalAudioOutputConnected.value = initialExt
        if (!initialExt && _settings.value.isCinencciSoundEnabled) {
            val disarmed = _settings.value.copy(isCinencciSoundEnabled = false)
            _settings.value = disarmed
            enginePrefsStore.saveSettings(disarmed)
            dspProcessor.setCinencciSoundEnabled(false)
        } else {
            dspProcessor.setCinencciSoundEnabled(initialExt && _settings.value.isCinencciSoundEnabled)
        }
        dspProcessor.updateFiltersWithoutFir(_dspSettings.value, 48000)
        if (initialConv.isEnabled) {
            if (NativeFirConvolver.isLibraryLoaded && Looper.myLooper() == Looper.getMainLooper()) {
                val initGen = firConfigGeneration.incrementAndGet()
                firConfigScope.launch {
                    firConfigMutex.withLock {
                        if (firConfigGeneration.get() == initGen && _dspSettings.value.convolution.isEnabled) {
                            dspProcessor.configureFirOnly(_dspSettings.value.convolution, 48000)
                            refreshFirTelemetryFlows()
                            updateSignalPath()
                        }
                    }
                }
            } else {
                dspProcessor.configureFirOnly(initialConv, 48000)
            }
        }
        _firSummary.value = dspProcessor.getFirSummary(_dspSettings.value.convolution)
        refreshStaticClipTelemetry(_dspSettings.value, 48000)
        refreshSpatialRuntimeState()

        dspProcessor.onDynamicsTelemetry = { dyn ->
            _dynamicsTelemetry.value = dyn
        }

        var lastDspAnalysisEmitMs = 0L
        dspProcessor.onAnalysisSnapshot = { snap ->
            lastDspAnalysisEmitMs = System.currentTimeMillis()
            _analysisSnapshot.value = snap
            if (snap.hasActiveSignal && _isPlaying.value) {
                _spectrumBands.value = snap.spectrum64.toFloatArray()
                _vuMeterLeftDb.value = snap.rmsLeftDb
                _vuMeterRightDb.value = snap.rmsRightDb
            } else {
                _spectrumBands.value = FloatArray(64) { 0f }
                _vuMeterLeftDb.value = -60f
                _vuMeterRightDb.value = -60f
            }
        }

        audioScope.launch {
            spectralObservatory.telemetry.collect { spec ->
                if (_isPlaying.value &&
                    spec.isPlaybackActive &&
                    spec.spectrumDb.isNotEmpty() &&
                    (System.currentTimeMillis() - lastDspAnalysisEmitMs) > 180L
                ) {
                    val src = spec.spectrumDb
                    val out = FloatArray(64) { band ->
                        val start = (band * src.size) / 64
                        val end = (((band + 1) * src.size) / 64).coerceAtLeast(start + 1)
                        var maxDb = -120f
                        for (i in start until end.coerceAtMost(src.size)) {
                            if (src[i] > maxDb) maxDb = src[i]
                        }
                        ((maxDb + 72f) / 72f).coerceIn(0f, 1f)
                    }
                    _spectrumBands.value = out
                }
            }
        }

        dspProcessor.onClipTelemetry = { telemetry ->
            // Per-track Auto Preamp Gain is locked on track start or active processing change
            // and never reacts to transient mid-track signal fluctuations.
            val current = _dspSettings.value
            val trackNow = _currentTrack.value
            val updatedTrackRate = trackNow?.sampleRate?.coerceIn(8000, 768000) ?: 48000
            val activeFirSum = if (current.convolution.isEnabled) _firSummary.value else null
            val cinencciBoostDb = dspProcessor.getCinencciSoundPredictedBoostDb()
            val resolvedAuto = DspProcessor.resolveAutoPreampDb(
                settings = current,
                sampleRate = updatedTrackRate,
                firSummary = activeFirSum,
                trackReplayGainDb = currentTrackReplayGainDb,
                trackReplayGainPeak = currentTrackReplayGainPeak,
                extraCinencciSoundBoostDb = cinencciBoostDb
            )
            _dspClipTelemetry.value = telemetry.copy(
                recommendedPreampDb = if ((current.isMasterDspEnabled || cinencciBoostDb > 0.01f) && current.replayGain.preventClipping) {
                    lockedAutoPreampDb ?: resolvedAuto
                } else {
                    resolvedAuto
                }
            )
            if (telemetry.isClipping && _isPlaying.value) {
                val trackKey = trackNow?.let { it.signatureHash.ifBlank { it.uri } }.orEmpty()
                if (trackKey.isNotEmpty()) {
                    val excess = if (telemetry.preLimiterPeakDb > 0.05f) {
                        telemetry.preLimiterPeakDb + 0.5f
                    } else {
                        maxOf(0.5f, telemetry.predictedPeakBoostDb)
                    }
                    val prev = trackObservedClipExcessDb[trackKey] ?: 0f
                    if (excess > prev) {
                        trackObservedClipExcessDb[trackKey] = excess
                    }
                }
            }
        }
        refreshRawArtworkCapability()
        evaluateStreamLockdown()
        updateSignalPath()
        triggerAdaptiveFirEvaluation(
            sampleRate = 48000,
            bufferFrames = _settings.value.latencyProfile.frames,
            outputRoute = resolveActiveRouteLabel(),
            force = true
        )
        schedulePrewarmOutputStream(delayMs = 0L)

        // Monitor audio output route changes (USB-C DAC, 3.5mm headphones, Bluetooth) in real time
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                val callback = object : AudioDeviceCallback() {
                    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                        val addedBt = addedDevices?.firstOrNull { dev ->
                            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                                dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                                dev.type == AudioDeviceInfo.TYPE_HEARING_AID
                        }
                        if (addedBt != null) {
                            bluetoothManager.onActiveAudioRouteChanged()
                            if (!_isPlaying.value && bluetoothManager.lastInterruptionNote.value != null) {
                                bluetoothManager.recordRouteRestored(addedBt.productName?.toString())
                            }
                        }
                        val nowMs = SystemClock.elapsedRealtime()
                        if (lastRouteRefreshMs == 0L || nowMs - lastRouteRefreshMs >= ROUTE_REFRESH_DEBOUNCE_MS) {
                            lastRouteRefreshMs = nowMs
                            refreshAudioRouteVolumeLabel()
                            refreshExternalAudioOutputAndSyncCinencciSound()
                            updateSignalPath()
                            val rate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 } ?: 48000
                            val buf = lastTelemetry?.bufferSizeInFrames?.takeIf { it > 0 } ?: _settings.value.latencyProfile.frames
                            triggerAdaptiveFirEvaluation(rate, buf, resolveActiveRouteLabel(), force = true)
                            schedulePrewarmOutputStream(delayMs = 120L)
                        }
                    }

                    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                        val removedBt = removedDevices?.any { dev ->
                            dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                                dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                                dev.type == AudioDeviceInfo.TYPE_HEARING_AID
                        } == true
                        val removedWired = removedDevices?.any { dev ->
                            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                                dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                                dev.type == AudioDeviceInfo.TYPE_AUX_LINE
                        } == true
                        val removedUsb = removedDevices?.any { dev ->
                            dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                                dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                                dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
                        } == true
                        val isGenericMode = _settings.value.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB
                        val usbStillAttachedOnBus = isGenericMode && usbGenericDriverManager.findAudioUsbDevice() != null
                        val shouldPauseForBt = removedBt && bluetoothManager.isAutoPauseOnInterruptionEnabled.value
                        val removedExternal = removedWired || removedBt || (removedUsb && !usbStillAttachedOnBus)
                        val shouldPause = removedWired || (removedUsb && !usbStillAttachedOnBus) || shouldPauseForBt
                        if (removedBt) {
                            if (shouldPauseForBt && _isPlaying.value) {
                                bluetoothManager.recordRouteInterruption(
                                    "Playback paused after Bluetooth audio disconnected. Queue preserved; never auto-switches to speaker."
                                )
                            } else if (removedBt && _isPlaying.value) {
                                bluetoothManager.recordRouteInterruption(
                                    "Bluetooth audio disconnected while Auto-Pause is turned off."
                                )
                            }
                            bluetoothManager.onActiveAudioRouteChanged()
                        }
                        if (shouldPause && _isPlaying.value) {
                            pause()
                        }
                        val nowMs = SystemClock.elapsedRealtime()
                        if (removedExternal || lastRouteRefreshMs == 0L || nowMs - lastRouteRefreshMs >= ROUTE_REFRESH_DEBOUNCE_MS) {
                            lastRouteRefreshMs = nowMs
                            refreshAudioRouteVolumeLabel()
                            refreshExternalAudioOutputAndSyncCinencciSound()
                            updateSignalPath()
                            val rate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 } ?: 48000
                            val buf = lastTelemetry?.bufferSizeInFrames?.takeIf { it > 0 } ?: _settings.value.latencyProfile.frames
                            triggerAdaptiveFirEvaluation(rate, buf, resolveActiveRouteLabel(), force = true)
                            if (removedExternal && !_isPlaying.value) {
                                mediaDecoder.releaseWarmStream()
                                lastTelemetry = null
                            }
                            schedulePrewarmOutputStream(delayMs = 120L)
                        }
                    }
                }
                audioDeviceCallback = callback
                audioManager.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
            } catch (_: Exception) {}
        }

        // Sync initial volume from system audio manager
        try {
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
            if (maxVol > 0) {
                val frac = (curVol / maxVol).coerceIn(0f, 1f)
                _analogVolumeFraction.value = frac
                userBaselineVolumeFraction = frac
                val db = if (frac <= 0.001f) -60.0f else ((1.0f - frac) * -60.0f)
                _analogVolumeDb.value = (Math.round(db * 10) / 10.0f)
            }

            volumeReceiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context?, intent: Intent?) {
                    if (intent?.action == "android.media.VOLUME_CHANGED_ACTION") {
                        if (isBitPerfectHardwareVolumeRockerActive()) {
                            syncHardwareVolumeRockerBinding()
                            return
                        }
                        val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).toFloat()
                        val current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat()
                        if (max > 0) {
                            val fraction = (current / max).coerceIn(0f, 1f)
                            _analogVolumeFraction.value = fraction
                            if (System.currentTimeMillis() - lastGuardStreamWriteMs > 600L) {
                                userBaselineVolumeFraction = fraction
                            }
                            val db = if (fraction <= 0.001f) -60.0f else ((1.0f - fraction) * -60.0f)
                            _analogVolumeDb.value = (Math.round(db * 10) / 10.0f)
                            mediaDecoder.setGenericUsbHardwareVolume(_settings.value.isGenericUsbHardwareVolumeEnabled, fraction)
                        }
                    }
                }
            }
            val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
            context.registerReceiver(volumeReceiver, filter)
        } catch (_: Exception) {}

        // Live USB Audio DAC hotplug detection
        try {
            usbHotplugReceiver = object : BroadcastReceiver() {
                override fun onReceive(ctx: Context?, intent: Intent?) {
                    when (intent?.action) {
                        UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                            usbAudioManager.refreshUsbState()
                            usbGenericDriverManager.refreshDeviceState()
                            refreshExternalAudioOutputAndSyncCinencciSound()
                            updateSignalPath()
                            refreshDeviceCapabilities()
                            val rate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 } ?: 48000
                            val buf = lastTelemetry?.bufferSizeInFrames?.takeIf { it > 0 } ?: _settings.value.latencyProfile.frames
                            triggerAdaptiveFirEvaluation(rate, buf, resolveActiveRouteLabel(), force = true)
                            schedulePrewarmOutputStream(delayMs = 100L)
                        }
                        UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                            usbAudioManager.refreshUsbState()
                            usbGenericDriverManager.refreshDeviceState()
                            refreshExternalAudioOutputAndSyncCinencciSound()
                            if (!_isPlaying.value) {
                                mediaDecoder.releaseWarmStream()
                                lastTelemetry = null
                            }
                            updateSignalPath()
                            refreshDeviceCapabilities()
                            val rate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 } ?: 48000
                            val buf = lastTelemetry?.bufferSizeInFrames?.takeIf { it > 0 } ?: _settings.value.latencyProfile.frames
                            triggerAdaptiveFirEvaluation(rate, buf, resolveActiveRouteLabel(), force = true)
                            schedulePrewarmOutputStream(delayMs = 120L)
                        }
                    }
                }
            }
            val usbFilter = IntentFilter().apply {
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(usbHotplugReceiver, usbFilter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(usbHotplugReceiver, usbFilter)
            }
        } catch (_: Exception) {}
    }

    private fun defaultSignalPath(): SignalPathInfo {
        val nativeReady = NativeAAudioEngine.isNativeLoaded()
        return SignalPathInfo(
            sourceFormat = "Ready",
            sourceSpec = "Select a track to inspect signal path",
            engineMode = if (nativeReady) {
                "AAudio Native C++ Engine (Idle • MMAP Exclusive Requested)"
            } else {
                "AudioTrack (Android Shared Pipeline)"
            },
            isBitPerfect = false,
            isBitPerfectVerified = false,
            bitPerfectAuditReason = if (nativeReady) {
                "Idle: Start playback to audit live AAudio Exclusive hardware path."
            } else {
                "False: Active backend uses Kotlin AudioTrack (STANDARD mode); native libcinencci_aaudio unavailable."
            },
            dspBypassed = true,
            audioFlingerBypassed = false,
            isMixerBypassedVerified = false,
            mixerBypassAuditReason = if (nativeReady) {
                "Idle: Waiting for active AAudio stream to verify AudioFlinger bypass."
            } else {
                "False: Audio routes through Android AudioFlinger shared mixer."
            },
            isDigitalVolumeBypassed = true,
            isDigitalVolumeBypassedVerified = true,
            digitalVolumeAuditReason = "Verified: True • Stream gain at unity (0.0 dBFS).",
            isMmapExclusiveRequested = true,
            isMmapExclusiveVerified = false,
            mmapAuditReason = if (nativeReady) {
                "Idle: libcinencci_aaudio loaded; MMAP Exclusive status verified once stream opens."
            } else {
                "False: MMAP direct ring requires native libcinencci_aaudio C++ stream; active playback uses AudioTrack."
            },
            isRawPcmRequested = _settings.value.isRawPcmEnabled,
            isRawPcmVerified = false,
            rawPcmAuditReason = if (_settings.value.isRawPcmEnabled) {
                "Idle: RAW PCM requested (linear integer PCM, native-rate FAST/RAW path, spatializer disabled). Start playback to verify."
            } else {
                "False: RAW PCM disabled by user."
            },
            outputTarget = "Device Audio Output",
            outputSpec = "Standard PCM 48.0 kHz / 16-bit",
            bufferLatencyMs = 10.6f,
            dynamicRange = null,
            dynamicRangeSource = DynamicRangeSource.UNAVAILABLE,
            transportBadge = "STANDARD",
            halStatus = if (nativeReady) "AAudio NDK Ready • No Active Stream" else "AudioTrack Shared • No Active Stream",
            dspSummary = "Bypassed",
            decodedFormatSpec = "Idle (MediaCodec inactive)",
            dspInternalPrecision = "64-bit Double / 32-bit Float Internal Engine (Never reported as 32-bit hardware output)",
            verifiedOutputFormatSpec = "Idle (Awaiting active output stream)",
            resamplerAndDitherNote = "Idle (Adapts to active output device capabilities)"
        )
    }

    private fun buildDiagnosticsSnapshot(): AudioEngineDiagnostics {
        val t = lastTelemetry
        val halCap = directHalManager.halCapabilities.value
        val st = _settings.value
        val appVer = try {
            val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0L)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            val vName = pkgInfo.versionName?.takeIf { it.isNotBlank() } ?: BuildConfig.VERSION_NAME
            val vCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                pkgInfo.longVersionCode
            } else {
                @Suppress("DEPRECATION")
                pkgInfo.versionCode.toLong()
            }
            "$vName (Build $vCode)"
        } catch (_: Exception) {
            "${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
        }
        val genDiag = usbGenericDriverManager.diagnostics.value
        val isGenericSelected = st.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB
        val isGenericActive = t?.isUsbGenericActive == true
        val reqSharing = t?.requestedSharingMode ?: when {
            isGenericSelected -> "LIBUSB_UAC_DIRECT"
            st.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE && st.isMmapExclusiveEnabled -> "EXCLUSIVE (Requested)"
            else -> "SHARED"
        }
        val pcmFmtName = when {
            t?.isNativeDsdActive == true || t?.actualEncoding == NativeDecodeEngine.ENCODING_DSD ->
                "DSD_RAW (1-bit)"
            t?.isDopActive == true -> when (t.actualEncoding) {
                21, AudioFormat.ENCODING_PCM_24BIT_PACKED -> "DoP_PCM (24-bit Carrier)"
                else -> "DoP_PCM (32-bit Carrier)"
            }
            else -> when (t?.actualEncoding ?: AudioFormat.ENCODING_PCM_16BIT) {
                AudioFormat.ENCODING_PCM_FLOAT -> "PCM_FLOAT (32-bit)"
                21, AudioFormat.ENCODING_PCM_24BIT_PACKED -> "PCM_I24_PACKED (24-bit)"
                22, AudioFormat.ENCODING_PCM_32BIT -> "PCM_I32 (32-bit)"
                else -> "PCM_I16 (16-bit)"
            }
        }
        val mmapTelemetryStr = when {
            isGenericActive ->
                "Bypassed (libusb ${genDiag.uacVersionLabel} Direct Isoc Endpoint • Zero Android Mixer)"
            isGenericSelected ->
                "Standby (Generic Driver Selected • Userspace libusb UAC1/2/3)"
            t == null && NativeAAudioEngine.isNativeLoaded() ->
                "Idle (Native libcinencci_aaudio Ready • Pending Stream)"
            t == null ->
                "False (AudioTrack backend; native libcinencci_aaudio unavailable)"
            t.audioApi == "AAudio" && t.isMmapUsed -> when (t.mmapVerificationMode) {
                1 -> "True (Active • Verified by AAudioStream_isMMapUsed)"
                2 -> "True (Active • AAudio EXCLUSIVE Low-Latency MMAP Grant)"
                else -> "True (Active)"
            }
            t.audioApi == "AAudio" ->
                "False (AAudio ${t.actualSharingMode}; device HAL declined MMAP Exclusive)"
            t.nativeLoaded ->
                "False (AudioTrack backend active)"
            else ->
                "False (AudioTrack backend; native libcinencci_aaudio unavailable)"
        }
        val rawPcmTelemetryStr = when {
            isGenericActive -> "Active • Direct libusb USB Isochronous Integer PCM"
            !st.isRawPcmEnabled -> "Disabled (User Off)"
            t == null -> "Idle (RAW PCM Requested • Pending Stream)"
            t.isRawPcmActive -> "Active • ${t.rawPcmAuditReason}"
            else -> "Inactive • ${t.rawPcmAuditReason}"
        }
        val usbInfo = usbAudioManager.usbDeviceState.value
        val effectiveLatency = t?.outputLatencyMs?.takeIf { it > 0 }
            ?: if (isGenericSelected && genDiag.estimatedLatencyMs > 0) {
                genDiag.estimatedLatencyMs
            } else {
                (((t?.bufferSizeInFrames ?: halCap.nativeBurstFrames).coerceAtLeast(1) * 1000f) /
                    (t?.actualSampleRate?.takeIf { it > 0 } ?: _currentTrack.value?.sampleRate ?: 48000)).roundToInt()
            }
        val andeCaps = com.example.audio.nativeengine.NativeDecodeEngine.queryCapabilities()
        val neonStatusStr = when {
            andeCaps.isNativeLoaded && andeCaps.hasNeon -> "Active (${andeCaps.architecture}, ${andeCaps.cpuCores} cores, NEON SIMD)"
            andeCaps.isNativeLoaded -> "Scalar Fallback (${andeCaps.architecture}, ${andeCaps.cpuCores} cores)"
            else -> "JVM Fallback (Native libcinencci_aaudio unavailable)"
        }
        val audioApiLabel = when {
            isGenericActive -> "libusb UAC (${genDiag.uacVersionLabel})"
            t != null -> t.audioApi
            isGenericSelected -> "libusb UAC (Standby)"
            else -> "AudioTrack"
        }
        return AudioEngineDiagnostics(
            androidVersion = "Android ${Build.VERSION.RELEASE ?: Build.VERSION.SDK_INT.toString()} (API ${Build.VERSION.SDK_INT})",
            deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
            cinencciVersionBuild = appVer,
            audioApi = audioApiLabel,
            requestedSharingMode = reqSharing,
            actualSharingMode = t?.actualSharingMode ?: if (isGenericSelected) "USB_HOST_DIRECT" else "SHARED",
            mmapStatus = mmapTelemetryStr,
            rawPcmStatus = rawPcmTelemetryStr,
            performanceMode = t?.actualPerformanceMode ?: "NONE",
            actualOutputDevice = t?.routedDeviceName
                ?: if (isGenericSelected && genDiag.isUsbDacAttached) genDiag.deviceName else halCap.internalSinkName,
            sampleRate = "${t?.actualSampleRate ?: _currentTrack.value?.sampleRate ?: 48000} Hz",
            pcmFormat = pcmFmtName,
            channelCount = t?.actualChannelCount ?: 2,
            framesPerBurst = t?.framesPerBurst?.takeIf { it > 0 } ?: halCap.nativeBurstFrames,
            bufferSizeFrames = t?.bufferSizeInFrames ?: 0,
            bufferCapacityFrames = t?.bufferCapacityInFrames ?: 0,
            underrunCount = t?.underrunCount ?: halCap.totalUnderruns,
            streamState = t?.streamState ?: "IDLE",
            errorCodes = if ((t?.lastErrorCode ?: 0) == 0) "0 (OK)" else "${t?.lastErrorCode}",
            recoveryEvents = t?.recoveryEvents ?: 0,
            audioFocusState = _audioFocusState.value,
            usbDacName = if (usbInfo.isConnected) {
                listOfNotNull(usbInfo.manufacturerName, usbInfo.productName).distinct().joinToString(" ")
            } else "None",
            usbDeviceIdInfo = usbInfo.usbIdsFormatted,
            usbBitPerfectStatus = usbInfo.bitPerfectStatus.label,
            requestedMixerBehavior = usbInfo.requestedMixerBehavior,
            actualMixerBehavior = usbInfo.actualMixerBehavior,
            usbFallbackReason = usbInfo.errorOrFallbackReason,
            firDiagnostics = _firDiagnostics.value,
            effectiveOutputLatencyMs = effectiveLatency,
            adaptiveDmaSummary = _adaptiveDmaPlan.value.summary,
            decoderEngine = t?.decoderEngine ?: if (andeCaps.isNativeLoaded) "ANDE Ready (Direct WAV + NDK Codec)" else "Kotlin Direct WAV + MediaCodec",
            neonSimdStatus = neonStatusStr
        )
    }

    private fun computeAdaptiveDmaPlanSnapshot(): AdaptiveDmaBufferPlan {
        val st = _settings.value
        val dsp = _dspSettings.value
        val stems = _stemSettings.value
        val track = _currentTrack.value
        val t = lastTelemetry
        val halCap = directHalManager.halCapabilities.value
        val genDiag = usbGenericDriverManager.diagnostics.value
        val isBt = bluetoothManager.isBluetoothAudioActive()
        val isUsb = !isBt && (usbAudioManager.isUsbAudioConnected() || genDiag.isUsbDacAttached || halCap.isUsbAudioDetected || t?.isUsbRouted == true)
        val isWired = !isBt && !isUsb && hasWiredAnalogOutput()
        val heavyDsp = (dsp.isMasterDspEnabled && (dsp.convolution.isEnabled || dsp.spatial.safEnabled)) ||
            (stems.isEnabled && stems.modifiesPcm) ||
            (st.isCinencciSoundEnabled && computeExternalAudioOutputConnected())
        val sr = t?.actualSampleRate?.takeIf { it > 0 } ?: track?.sampleRate?.takeIf { it > 0 } ?: 48000
        val bits = track?.bitDepth?.takeIf { it > 0 } ?: 16
        val burst = t?.framesPerBurst?.takeIf { it > 0 } ?: halCap.nativeBurstFrames
        val xruns = maxOf(t?.underrunCount ?: 0, halCap.totalUnderruns)
        return DirectHalManager.computeAdaptiveDmaPlan(
            baseProfile = st.latencyProfile,
            isAdaptiveEnabled = st.isAdaptiveDmaBufferEnabled,
            outputEngine = st.outputEngine,
            transferEngineMode = st.transferEngineMode,
            isMmapExclusiveEnabled = st.isMmapExclusiveEnabled,
            isUsbDevice = isUsb,
            isBluetoothDevice = isBt,
            isWiredAnalog = isWired,
            sampleRateHz = sr,
            bitDepth = bits,
            isHeavyDspActive = heavyDsp,
            nativeBurstFrames = burst,
            recentUnderruns = xruns
        )
    }

    private fun hasWiredAnalogOutput(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return try {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                    dev.type == AudioDeviceInfo.TYPE_AUX_LINE
            }
        } catch (_: Exception) {
            false
        }
    }

    fun computeExternalAudioOutputConnected(): Boolean {
        if (usbGenericDriverManager.diagnostics.value.isUsbDacAttached) return true
        if (usbAudioManager.isUsbAudioConnected()) return true
        if (bluetoothManager.isBluetoothAudioActive()) return true
        if (hasWiredAnalogOutput()) return true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return try {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                        dev.type == AudioDeviceInfo.TYPE_AUX_LINE ||
                        dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
                        dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY ||
                        dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            (dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                                dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
                }
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    private fun refreshExternalAudioOutputAndSyncCinencciSound(): Boolean {
        val extConnected = computeExternalAudioOutputConnected()
        _isExternalAudioOutputConnected.value = extConnected
        val cur = _settings.value
        val effectiveCinencciSound = extConnected && cur.isCinencciSoundEnabled
        if (!extConnected && cur.isCinencciSoundEnabled) {
            val disarmed = cur.copy(isCinencciSoundEnabled = false)
            _settings.value = disarmed
            enginePrefsStore.saveSettings(disarmed)
        }
        dspProcessor.setCinencciSoundEnabled(effectiveCinencciSound)
        return effectiveCinencciSound
    }

    private fun acquireAudioFocus(): Int {
        synchronized(focusLock) {
            val result = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                    .setAudioAttributes(attrs)
                    .setAcceptsDelayedFocusGain(true)
                    .setWillPauseWhenDucked(false)
                    .setOnAudioFocusChangeListener(audioFocusChangeListener, Handler(Looper.getMainLooper()))
                    .build()
                audioFocusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(
                    audioFocusChangeListener,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN
                )
            }

            when (result) {
                AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                    hasAudioFocus = true
                    playbackDelayed = false
                    mediaDecoder.setDuckGain(1.0f)
                    _audioFocusState.value = "AUDIOFOCUS_GAIN (Active)"
                }
                AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                    hasAudioFocus = false
                    playbackDelayed = true
                    _audioFocusState.value = "AUDIOFOCUS_REQUEST_DELAYED (Waiting)"
                }
                else -> {
                    hasAudioFocus = false
                    playbackDelayed = false
                    _audioFocusState.value = "AUDIOFOCUS_REQUEST_FAILED"
                }
            }
            return result
        }
    }

    private fun abandonAudioFocus() {
        synchronized(focusLock) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    audioFocusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.abandonAudioFocus(audioFocusChangeListener)
                }
            } catch (_: Exception) {}
            hasAudioFocus = false
            playbackDelayed = false
            resumeOnFocusGain = false
            _audioFocusState.value = "IDLE"
        }
    }

    private fun schedulePrewarmOutputStream(delayMs: Long = 0L) {
        if (!NativeAAudioEngine.isNativeLoaded()) return
        firConfigScope.launch(Dispatchers.IO) {
            if (delayMs > 0L) kotlinx.coroutines.delay(delayMs)
            if (_isPlaying.value || _lifecycleState.value.isTransitioning) return@launch
            val st = _settings.value
            val heavyDsp = (_dspSettings.value.isMasterDspEnabled &&
                (_dspSettings.value.convolution.isEnabled || _dspSettings.value.spatial.safEnabled)) ||
                (_stemSettings.value.isEnabled && _stemSettings.value.modifiesPcm) ||
                (st.isCinencciSoundEnabled && _isExternalAudioOutputConnected.value)
            val rateHint = _currentTrack.value?.sampleRate ?: 48000
            val warmSnap = mediaDecoder.prewarmOutputStream(
                engineSettings = st,
                sampleRateHint = rateHint,
                isHeavyDspActive = heavyDsp
            )
            if (!_isPlaying.value && !_lifecycleState.value.isTransitioning) {
                lastTelemetry = warmSnap
                updateSignalPath()
            }
        }
    }

    fun updateSettings(newSettings: AudiophileSettings) {
        val prevSettings = _settings.value
        val prevGapless = prevSettings.isGaplessEnabled
        val heavyDsp = _dspSettings.value.isMasterDspEnabled && _dspSettings.value.convolution.isEnabled
        val artReport = RawArtworkCapabilityEvaluator.evaluate(context, heavyDspActive = heavyDsp)
        _rawCoverArtReport.value = artReport
        val safeSettings = if (!artReport.isSupported && newSettings.isRawCoverArtEnabled) {
            newSettings.copy(isRawCoverArtEnabled = false)
        } else {
            newSettings
        }
        val extConnected = computeExternalAudioOutputConnected()
        _isExternalAudioOutputConnected.value = extConnected
        val clampedCinencci = safeSettings.copy(
            isCinencciSoundEnabled = safeSettings.isCinencciSoundEnabled && extConnected
        )
        dspProcessor.setCinencciSoundEnabled(clampedCinencci.isCinencciSoundEnabled)
        _settings.value = clampedCinencci
        enginePrefsStore.saveSettings(clampedCinencci)
        val audioPathChanged = prevSettings.outputEngine != clampedCinencci.outputEngine ||
            prevSettings.isMmapExclusiveEnabled != clampedCinencci.isMmapExclusiveEnabled ||
            prevSettings.isTransferEngineEnabled != clampedCinencci.isTransferEngineEnabled ||
            prevSettings.transferEngineMode != clampedCinencci.transferEngineMode ||
            prevSettings.routingPreference != clampedCinencci.routingPreference ||
            prevSettings.isRawPcmEnabled != clampedCinencci.isRawPcmEnabled
        if (audioPathChanged && !_isPlaying.value) {
            if (clampedCinencci.outputEngine != OutputEngineType.AAUDIO_MMAP_EXCLUSIVE ||
                !clampedCinencci.isTransferEngineEnabled ||
                clampedCinencci.transferEngineMode == TransferEngineMode.STANDARD_PCM
            ) {
                mediaDecoder.releaseWarmStream()
                lastTelemetry = null
            } else {
                schedulePrewarmOutputStream(delayMs = 0L)
            }
        }
        updateSignalPath()
        if (clampedCinencci.isGaplessEnabled != prevGapless) {
            preloadNextTrackForGapless()
        }
    }

    fun refreshRawArtworkCapability() {
        val dsp = _dspSettings.value
        val heavyDsp = dsp.isMasterDspEnabled && dsp.convolution.isEnabled
        val report = RawArtworkCapabilityEvaluator.evaluate(context, heavyDspActive = heavyDsp)
        _rawCoverArtReport.value = report
        if (!report.isSupported && _settings.value.isRawCoverArtEnabled) {
            val forcedOff = _settings.value.copy(isRawCoverArtEnabled = false)
            _settings.value = forcedOff
            enginePrefsStore.saveSettings(forcedOff)
        }
    }

    fun toggleRawCoverArt(enabled: Boolean) {
        refreshRawArtworkCapability()
        val safe = enabled && _rawCoverArtReport.value.isSupported
        updateSettings(_settings.value.copy(isRawCoverArtEnabled = safe))
    }

    fun setOutputEngine(type: OutputEngineType) {
        updateSettings(_settings.value.copy(outputEngine = type))
        usbGenericDriverManager.refreshDeviceState()
        if (type == OutputEngineType.USB_GENERIC_LIBUSB) {
            val diag = usbGenericDriverManager.diagnostics.value
            if (diag.isUsbDacAttached && !diag.hasUsbPermission) {
                usbGenericDriverManager.requestUsbPermission()
            }
        }
        updateSignalPath()
        refreshDeviceCapabilities()
    }

    fun requestUsbGenericPermission() {
        usbGenericDriverManager.requestUsbPermission { _, _ ->
            updateSignalPath()
            refreshDeviceCapabilities()
        }
    }

    fun clearUsbGenericDiagnosticLog() {
        usbGenericDriverManager.clearDiagnosticLog()
        updateSignalPath()
    }

    fun setGenericUsbHardwareVolumeEnabled(enabled: Boolean) {
        updateSettings(_settings.value.copy(isGenericUsbHardwareVolumeEnabled = enabled))
        mediaDecoder.setGenericUsbHardwareVolume(enabled, _analogVolumeFraction.value)
        syncHardwareVolumeRockerBinding()
        updateSignalPath()
    }

    fun shouldIgnoreBecomingNoisyBroadcast(): Boolean {
        if (_settings.value.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB &&
            usbGenericDriverManager.findAudioUsbDevice() != null
        ) {
            return true
        }
        val wasBluetoothRoute = _signalPath.value.isBluetoothActive ||
            _settings.value.outputEngine == OutputEngineType.BLUETOOTH_A2DP
        return wasBluetoothRoute && !bluetoothManager.isAutoPauseOnInterruptionEnabled.value
    }

    fun recordBecomingNoisyInterruption() {
        bluetoothManager.recordRouteInterruption(
            "Playback paused on audio-route interruption (ACTION_AUDIO_BECOMING_NOISY). Queue preserved."
        )
        bluetoothManager.onActiveAudioRouteChanged()
    }

    fun toggleAdaptiveDmaBuffer(enabled: Boolean) {
        updateSettings(_settings.value.copy(isAdaptiveDmaBufferEnabled = enabled))
    }

    fun setThemeMode(mode: AppThemeMode) {
        updateSettings(_settings.value.copy(themeMode = mode))
    }

    fun toggleSimpleMode(enabled: Boolean) {
        updateSettings(_settings.value.copy(isSimpleModeEnabled = enabled))
    }

    fun setLyricsAutoMmapSync(enabled: Boolean) {
        updateSettings(_settings.value.copy(lyricsAutoMmapSyncEnabled = enabled))
    }

    fun setDsdPlaybackMode(mode: DsdPlaybackMode) {
        updateSettings(_settings.value.copy(dsdPlaybackMode = mode))
        preloadNextTrackForGapless()
        updateSignalPath()
    }

    fun setAdaptiveNoiseShapingMode(mode: AdaptiveNoiseShapingMode) {
        updateSettings(_settings.value.copy(adaptiveNoiseShapingMode = mode))
        updateSignalPath()
    }

    fun adjustLyricsManualOffsetMs(deltaMs: Long, trackId: Long? = null) {
        val s = _settings.value
        if (trackId != null && s.lyricsTrackOffsetsMs.containsKey(trackId)) {
            val clamped = ((s.lyricsTrackOffsetsMs[trackId] ?: 0L) + deltaMs).coerceIn(-10_000L, 10_000L)
            val updatedMap = s.lyricsTrackOffsetsMs.toMutableMap().apply { put(trackId, clamped) }
            updateSettings(s.copy(lyricsTrackOffsetsMs = updatedMap))
        } else {
            val clamped = (s.lyricsManualOffsetMs + deltaMs).coerceIn(-10_000L, 10_000L)
            updateSettings(s.copy(lyricsManualOffsetMs = clamped))
        }
    }

    fun setLyricsManualOffsetMs(offsetMs: Long, trackId: Long? = null) {
        val s = _settings.value
        val clamped = offsetMs.coerceIn(-10_000L, 10_000L)
        if (trackId != null && s.lyricsTrackOffsetsMs.containsKey(trackId)) {
            val updatedMap = s.lyricsTrackOffsetsMs.toMutableMap().apply { put(trackId, clamped) }
            updateSettings(s.copy(lyricsTrackOffsetsMs = updatedMap))
        } else {
            updateSettings(s.copy(lyricsManualOffsetMs = clamped))
        }
    }

    fun resetLyricsManualOffset(trackId: Long? = null) {
        val s = _settings.value
        if (trackId != null && s.lyricsTrackOffsetsMs.containsKey(trackId)) {
            val updatedMap = s.lyricsTrackOffsetsMs.toMutableMap().apply { put(trackId, 0L) }
            updateSettings(s.copy(lyricsTrackOffsetsMs = updatedMap))
        } else {
            updateSettings(s.copy(lyricsManualOffsetMs = 0L))
        }
    }

    fun toggleLyricsTrackOffsetScope(trackId: Long, useTrackScope: Boolean) {
        val s = _settings.value
        val updatedMap = s.lyricsTrackOffsetsMs.toMutableMap()
        if (useTrackScope) {
            if (!updatedMap.containsKey(trackId)) {
                updatedMap[trackId] = s.lyricsManualOffsetMs
            }
        } else {
            updatedMap.remove(trackId)
        }
        val capped = if (updatedMap.size > 200) {
            updatedMap.entries.toList().takeLast(200).associate { it.key to it.value }
        } else updatedMap
        updateSettings(s.copy(lyricsTrackOffsetsMs = capped))
    }

    fun adjustLyricsFontSizeSp(deltaSp: Float) {
        val current = _settings.value.lyricsFontSizeSp
        val next = (round((current + deltaSp).coerceIn(12f, 28f) * 10f) / 10f)
        updateSettings(_settings.value.copy(lyricsFontSizeSp = next))
    }

    fun setLyricsFontSizeSp(sizeSp: Float) {
        val next = (round(sizeSp.coerceIn(12f, 28f) * 10f) / 10f)
        updateSettings(_settings.value.copy(lyricsFontSizeSp = next))
    }

    fun setLyricsFontWeight(weight: Int) {
        val normalized = when {
            weight <= 425 -> 400
            weight >= 650 -> 700
            else -> 500
        }
        updateSettings(_settings.value.copy(lyricsFontWeight = normalized))
    }

    fun setLyricsTextAlign(align: String) {
        val normalized = align.uppercase().takeIf { it == "LEFT" || it == "CENTER" || it == "RIGHT" } ?: "CENTER"
        updateSettings(_settings.value.copy(lyricsTextAlign = normalized))
    }

    fun setLyricsLineSpacing(spacing: Float) {
        updateSettings(_settings.value.copy(lyricsLineSpacing = spacing.coerceIn(1.2f, 1.9f)))
    }

    fun resetLyricsFontSizeSp() {
        updateSettings(_settings.value.copy(lyricsFontSizeSp = 16f))
    }

    fun setAbLoopPreampDb(db: Float) {
        val snapped = (round(db.coerceIn(-24f, 12f) * 10f) / 10f)
        updateSettings(_settings.value.copy(abLoopPreampDb = snapped))
    }

    fun toggleNowPlayingSpectrum(enabled: Boolean) {
        updateSettings(_settings.value.copy(isNowPlayingSpectrumEnabled = enabled))
    }

    fun setSpectrumVisualizerStyle(style: SpectrumVisualizerStyle) {
        updateSettings(_settings.value.copy(spectrumVisualizerStyle = style))
    }

    fun setSpectrumVisualizerDamping(damping: SpectrumVisualizerDamping) {
        updateSettings(_settings.value.copy(spectrumVisualizerDamping = damping))
    }

    fun toggleSpectrumVisualizerShowPeaks(show: Boolean) {
        updateSettings(_settings.value.copy(spectrumVisualizerShowPeaks = show))
    }

    fun toggleSpectrumColor(enabled: Boolean) {
        updateSettings(_settings.value.copy(isSpectrumColorEnabled = enabled))
    }

    fun setSpectrumPresentationMode(mode: SpectrumPresentationMode) {
        updateSettings(_settings.value.copy(spectrumPresentationMode = mode))
    }

    fun toggleNowPlayingArtworkDim(enabled: Boolean) {
        val current = _settings.value
        val nextMode = when {
            enabled -> ArtworkVisibilityMode.DIMMED
            current.artworkVisibilityMode == ArtworkVisibilityMode.HIDDEN -> ArtworkVisibilityMode.HIDDEN
            else -> ArtworkVisibilityMode.NORMAL
        }
        updateSettings(
            current.copy(
                isNowPlayingArtworkDimEnabled = enabled,
                artworkVisibilityMode = nextMode
            )
        )
    }

    fun setArtworkVisibilityMode(mode: ArtworkVisibilityMode) {
        updateSettings(
            _settings.value.copy(
                artworkVisibilityMode = mode,
                isNowPlayingArtworkDimEnabled = mode == ArtworkVisibilityMode.DIMMED
            )
        )
    }

    fun setArtworkDarknessLevel(level: Float) {
        val clamped = level.coerceIn(0f, 1f)
        val current = _settings.value
        updateSettings(
            current.copy(
                artworkDarknessLevel = clamped,
                artworkVisibilityMode = if (current.artworkVisibilityMode == ArtworkVisibilityMode.NORMAL && clamped > 0.01f) {
                    ArtworkVisibilityMode.DIMMED
                } else {
                    current.artworkVisibilityMode
                },
                isNowPlayingArtworkDimEnabled = if (current.artworkVisibilityMode == ArtworkVisibilityMode.NORMAL && clamped > 0.01f) {
                    true
                } else {
                    current.isNowPlayingArtworkDimEnabled
                }
            )
        )
    }

    fun toggleShowNowPlayingArtwork(show: Boolean) {
        val current = _settings.value
        val nextMode = if (show) {
            if (current.isNowPlayingArtworkDimEnabled) ArtworkVisibilityMode.DIMMED else ArtworkVisibilityMode.NORMAL
        } else {
            ArtworkVisibilityMode.HIDDEN
        }
        updateSettings(current.copy(artworkVisibilityMode = nextMode))
    }

    fun toggleCinencciSound(enabled: Boolean) {
        val extConnected = computeExternalAudioOutputConnected()
        _isExternalAudioOutputConnected.value = extConnected
        val effective = enabled && extConnected
        dspProcessor.setCinencciSoundEnabled(effective)
        updateSettings(_settings.value.copy(isCinencciSoundEnabled = effective))
        val isUsbBpActive = usbAudioManager.usbDeviceState.value.bitPerfectStatus == UsbBitPerfectStatus.USB_BIT_PERFECT
        if (effective && isUsbBpActive && _currentTrack.value != null) {
            loadAndPlayCurrent(startPositionMs = _playbackPositionMs.value)
        } else {
            val trackRate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 }
                ?: _currentTrack.value?.sampleRate?.coerceIn(8000, 768000)
                ?: 48000
            refreshStaticClipTelemetry(_dspSettings.value, trackRate)
            applyPerPlaybackVolumeGuard(forceReevaluate = true)
        }
    }

    fun toggleShakeToShuffle(enabled: Boolean) {
        updateSettings(_settings.value.copy(isShakeToShuffleEnabled = enabled))
        syncShakeDetectorState()
    }

    fun setShakeSensitivity(sensitivity: ShakeSensitivity) {
        shakeDetector.setSensitivity(sensitivity)
        updateSettings(_settings.value.copy(shakeSensitivity = sensitivity))
    }

    fun setMotionDetectionActive(active: Boolean) {
        isMotionDetectionForeground = active
        syncShakeDetectorState()
    }

    private fun syncShakeDetectorState() {
        val current = _settings.value
        shakeDetector.setSensitivity(current.shakeSensitivity)
        if (isMotionDetectionForeground && current.isShakeToShuffleEnabled) {
            shakeDetector.start()
        } else {
            shakeDetector.stop()
        }
    }

    fun evaluateMotionSampleForTest(x: Float, y: Float, z: Float, timestampMs: Long): Boolean {
        if (!_settings.value.isShakeToShuffleEnabled) return false
        shakeDetector.setSensitivity(_settings.value.shakeSensitivity)
        val triggered = shakeDetector.evaluateAcceleration(x, y, z, timestampMs)
        if (triggered) {
            shuffleCurrentPlaylist(triggeredByMotion = true)
        }
        return triggered
    }

    private fun evaluateStreamLockdown() {
        val currentSettings = _settings.value
        val status = streamLockdownController.evaluateAndApply(
            toggleEnabled = currentSettings.isStreamLockdownEnabled,
            isPlaying = _isPlaying.value,
            isMmapExclusiveVerified = _signalPath.value.isMmapExclusiveVerified,
            muteAlarms = currentSettings.isLockdownMuteAlarms
        )
        if (status.isLockedDownActive) {
            mediaDecoder.setDuckGain(1.0f)
            if (!hasAudioFocus) {
                acquireAudioFocus()
            }
        }
        _streamLockdownStatus.value = status
    }

    fun toggleStreamLockdown(enabled: Boolean) {
        updateSettings(_settings.value.copy(isStreamLockdownEnabled = enabled))
        evaluateStreamLockdown()
    }

    fun toggleStreamLockdownMuteAlarms(muteAlarms: Boolean) {
        updateSettings(_settings.value.copy(isLockdownMuteAlarms = muteAlarms))
        evaluateStreamLockdown()
    }

    fun refreshStreamLockdownPermission() {
        evaluateStreamLockdown()
    }

    fun resetBufferConfiguration() {
        _settings.value = enginePrefsStore.resetBufferConfiguration(_settings.value)
        updateSignalPath()
    }

    fun resetAudioRoutingPreferences() {
        _settings.value = enginePrefsStore.resetAudioRoutingPreferences(_settings.value)
        updateSignalPath()
    }

    fun resetTransferEngineConfiguration() {
        _settings.value = enginePrefsStore.resetTransferEngineConfiguration(_settings.value)
        updateSignalPath()
    }

    fun resetAndroidBypassRequests() {
        _settings.value = enginePrefsStore.resetAndroidBypassRequests(_settings.value)
        updateSignalPath()
    }

    fun resetAllEngineSettings() {
        val reset = enginePrefsStore.resetAllToDefaults()
        _settings.value = reset
        updateSignalPath()
    }

    fun refreshDeviceCapabilities() {
        try {
            _capabilityReport.value = capabilitiesInspector.inspect(
                currentTrack = _currentTrack.value,
                telemetry = lastTelemetry,
                settings = _settings.value,
                dspSettings = _dspSettings.value,
                stemSettings = _stemSettings.value,
                usbInfo = usbAudioManager.usbDeviceState.value,
                bluetoothDevice = bluetoothManager.connectedDevice.value,
                isPlaying = _isPlaying.value,
                analogVolumeFraction = _analogVolumeFraction.value
            )
        } catch (t: Throwable) {
            Log.w("AudioEngine", "Capabilities inspection skipped: ${t.message}")
        }
    }

    fun refreshAudioRouteVolumeLabel() {
        _adaptiveVolumeLabel.value = when {
            bluetoothManager.isBluetoothAudioActive() -> "Bluetooth Connection Volume"
            usbAudioManager.isUsbAudioConnected() -> "USB Hardware Volume"
            else -> {
                val outputs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                } else {
                    emptyArray()
                }
                var label = "Device Volume"
                for (dev in outputs) {
                    if (dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                        dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                        dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                        dev.type == AudioDeviceInfo.TYPE_AUX_LINE) {
                        label = "Analog Volume"
                        break
                    }
                }
                label
            }
        }
    }

    private fun resolveLockedAutoPreampSettings(
        candidate: DspSettings,
        sampleRate: Int,
        firSummaryOverride: FirImpulseSummary? = null
    ): DspSettings {
        val cinencciBoostDb = dspProcessor.getCinencciSoundPredictedBoostDb()
        if ((!candidate.isMasterDspEnabled && cinencciBoostDb <= 0.01f) || !candidate.replayGain.preventClipping) {
            lockedAutoPreampDb = null
            return candidate
        }
        val activeFirSum = if (candidate.isMasterDspEnabled && candidate.convolution.isEnabled) {
            firSummaryOverride ?: _firSummary.value
        } else {
            null
        }
        val resolvedPreamp = DspProcessor.resolveAutoPreampDb(
            settings = candidate,
            sampleRate = sampleRate,
            firSummary = activeFirSum,
            trackReplayGainDb = currentTrackReplayGainDb,
            trackReplayGainPeak = currentTrackReplayGainPeak,
            extraCinencciSoundBoostDb = cinencciBoostDb
        )
        lockedAutoPreampDb = resolvedPreamp
        return candidate.copy(
            replayGain = candidate.replayGain.copy(
                isEnabled = abs(resolvedPreamp) > 0.01f,
                preampGainDb = resolvedPreamp
            )
        )
    }

    private fun computeEffectiveRecommendedPreamp(settings: DspSettings, sampleRate: Int): Pair<Float, Float> {
        val activeFirSum = if (settings.isMasterDspEnabled && settings.convolution.isEnabled) _firSummary.value else null
        val cinencciBoostDb = dspProcessor.getCinencciSoundPredictedBoostDb()
        val (predictedBoostDb, _) = DspProcessor.computePresetClipHeadroom(settings, sampleRate, activeFirSum, cinencciBoostDb)
        val rec = DspProcessor.resolveAutoPreampDb(
            settings = settings,
            sampleRate = sampleRate,
            firSummary = activeFirSum,
            trackReplayGainDb = currentTrackReplayGainDb,
            trackReplayGainPeak = currentTrackReplayGainPeak,
            extraCinencciSoundBoostDb = cinencciBoostDb
        )
        return predictedBoostDb to rec
    }

    private fun refreshStaticClipTelemetry(
        settings: DspSettings,
        sampleRate: Int,
        resetClipState: Boolean = false
    ) {
        val cinencciBoostDb = dspProcessor.getCinencciSoundPredictedBoostDb()
        if (!settings.isMasterDspEnabled && cinencciBoostDb <= 0.01f) {
            _dspClipTelemetry.value = DspClipTelemetry()
            return
        }
        val activeFirSum = if (settings.isMasterDspEnabled && settings.convolution.isEnabled) _firSummary.value else null
        val (predictedNetBoostDb, _) = DspProcessor.computePresetClipHeadroom(settings, sampleRate, activeFirSum, cinencciBoostDb)
        val recPreamp = DspProcessor.resolveAutoPreampDb(
            settings = settings,
            sampleRate = sampleRate,
            firSummary = activeFirSum,
            trackReplayGainDb = currentTrackReplayGainDb,
            trackReplayGainPeak = currentTrackReplayGainPeak,
            extraCinencciSoundBoostDb = cinencciBoostDb
        )
        val current = if (resetClipState) DspClipTelemetry() else _dspClipTelemetry.value
        val liveStillClipping = !resetClipState && _isPlaying.value && current.isClipping &&
            !(settings.replayGain.preventClipping &&
                (if (settings.replayGain.isEnabled) settings.replayGain.preampGainDb else 0f) <= recPreamp + 0.05f)
        val predictedWillClip = !settings.replayGain.preventClipping && predictedNetBoostDb > 0.05f
        _dspClipTelemetry.value = current.copy(
            isClipping = liveStillClipping || predictedWillClip,
            predictedPeakBoostDb = predictedNetBoostDb,
            recommendedPreampDb = recPreamp
        )
    }

    fun updateDspSettings(newDsp: DspSettings) {
        val prevConv = _dspSettings.value.convolution
        val trackRate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 }
            ?: _currentTrack.value?.sampleRate?.coerceIn(8000, 768000)
            ?: 48000
        val resolved = resolveLockedAutoPreampSettings(newDsp, trackRate)
        _dspSettings.value = resolved
        dspPrefsStore.saveSettings(resolved)

        val firNeedsConfigure = resolved.convolution.isEnabled && (
            prevConv.profileName != resolved.convolution.profileName ||
                prevConv.customIrUri != resolved.convolution.customIrUri ||
                !prevConv.isEnabled
            )
        val firGen = firConfigGeneration.incrementAndGet()
        dspProcessor.updateFiltersWithoutFir(resolved, trackRate)

        val shouldOffloadFir = firNeedsConfigure &&
            NativeFirConvolver.isLibraryLoaded &&
            Looper.myLooper() == Looper.getMainLooper()
        if (shouldOffloadFir) {
            firConfigScope.launch {
                firConfigMutex.withLock {
                    if (firConfigGeneration.get() != firGen) return@withLock
                    val latest = _dspSettings.value
                    val latestConv = latest.convolution
                    if (latestConv.isEnabled) {
                        dspProcessor.configureFirOnly(latestConv, trackRate)
                    }
                    val newFirSum = dspProcessor.getFirSummary(_dspSettings.value.convolution)
                    _firSummary.value = newFirSum
                    if (_dspSettings.value.isMasterDspEnabled && _dspSettings.value.replayGain.preventClipping) {
                        val updatedPreampSettings = resolveLockedAutoPreampSettings(
                            _dspSettings.value,
                            trackRate,
                            firSummaryOverride = newFirSum
                        )
                        if (updatedPreampSettings != _dspSettings.value) {
                            _dspSettings.value = updatedPreampSettings
                            dspPrefsStore.saveSettings(updatedPreampSettings)
                            dspProcessor.updateFiltersWithoutFir(updatedPreampSettings, trackRate)
                        }
                    }
                    refreshFirTelemetryFlows()
                    refreshStaticClipTelemetry(_dspSettings.value, trackRate)
                    updateSignalPath()
                }
            }
        } else {
            if (firNeedsConfigure) {
                dspProcessor.configureFirOnly(resolved.convolution, trackRate)
                val newFirSum = dspProcessor.getFirSummary(resolved.convolution)
                _firSummary.value = newFirSum
                if (resolved.isMasterDspEnabled && resolved.replayGain.preventClipping) {
                    val recalc = resolveLockedAutoPreampSettings(resolved, trackRate, firSummaryOverride = newFirSum)
                    if (recalc != _dspSettings.value) {
                        _dspSettings.value = recalc
                        dspPrefsStore.saveSettings(recalc)
                        dspProcessor.updateFiltersWithoutFir(recalc, trackRate)
                    }
                }
            }
            refreshFirTelemetryFlows()
        }

        refreshRawArtworkCapability()
        refreshStaticClipTelemetry(_dspSettings.value, trackRate)
        applyPerPlaybackVolumeGuard(forceReevaluate = true)
        syncHeadTrackingState()
        refreshSpatialRuntimeState()
        updateSignalPath()
    }

    private fun refreshSpatialRuntimeState(eulerOverride: HeadOrientationEuler? = null) {
        val telemetry = dspProcessor.getSpatialTelemetrySnapshot()
        val sofaStatus = dspProcessor.getSofaStatusSnapshot()
        val meta = cachedSofaMetadata
        val storedSofaName = meta?.displayName
            ?: _dspSettings.value.spatial.safConfig.customSofaDisplayName
        val activeName = when {
            sofaStatus.isCustomLoaded && sofaStatus.isValid ->
                storedSofaName.ifBlank { sofaStatus.title }.ifBlank { "Custom .SOFA HRTF" }
            else -> ""
        }
        _spatialRuntimeState.value = SpatialRuntimeState(
            nativeLoaded = NativeSpatialEngine.isLibraryLoaded && dspProcessor.nativeSpatialEngine.isAvailable,
            telemetry = telemetry,
            sofaStatus = sofaStatus,
            activeSofaName = activeName,
            isSensorAvailable = headTrackingManager.isSensorAvailable,
            isTrackingActive = headTrackingManager.isTrackingActive,
            headOrientation = eulerOverride ?: headTrackingManager.latestOrientation,
            isLoadingSofa = isSofaLoading,
            sofaImportError = lastSofaImportError,
            sofaFileSizeBytes = if (sofaStatus.isCustomLoaded) (meta?.fileSizeBytes ?: 0L) else 0L
        )
    }

    private fun syncHeadTrackingState() {
        val st = _dspSettings.value
        val shouldTrack = _isPlaying.value &&
            st.isMasterDspEnabled &&
            st.spatial.safEnabled &&
            st.spatial.safConfig.headTrackingEnabled &&
            headTrackingManager.isSensorAvailable
        if (shouldTrack) {
            headTrackingManager.start()
        } else {
            headTrackingManager.stop()
        }
        refreshSpatialRuntimeState()
    }

    fun loadCustomSofaUri(uri: Uri, displayName: String?) {
        val loadGen = sofaLoadGeneration.incrementAndGet()
        isSofaLoading = true
        lastSofaImportError = ""
        refreshSpatialRuntimeState()

        sofaLoadScope.launch {
            sofaLoadMutex.withLock {
                if (sofaLoadGeneration.get() != loadGen) return@withLock
                val stageOutcome = spatialPresetStore.stageSofaFromUri(uri, displayName)
                val staged = stageOutcome.metadata
                if (staged == null) {
                    lastSofaImportError = stageOutcome.errorMessage.ifBlank { "Failed reading SOFA file." }
                    isSofaLoading = false
                    refreshSpatialRuntimeState()
                    return@withLock
                }

                val loaded = dspProcessor.loadCustomSofaFile(staged.internalFilePath)
                if (loaded) {
                    val committed = spatialPresetStore.commitStagedSofa(staged) ?: staged
                    cachedSofaMetadata = committed
                    lastSofaImportError = ""
                    isSofaLoading = false
                    val cur = _dspSettings.value
                    val updated = cur.copy(
                        spatial = cur.spatial.copy(
                            safConfig = cur.spatial.safConfig.copy(customSofaDisplayName = committed.displayName)
                        )
                    )
                    updateDspSettings(updated)
                } else {
                    val nativeErr = dspProcessor.getSofaStatusSnapshot().errorMessage
                    spatialPresetStore.discardStagedSofa(staged)
                    lastSofaImportError = nativeErr.ifBlank { "Unsupported or corrupted SOFA file." }
                    isSofaLoading = false
                    refreshSpatialRuntimeState()
                    updateSignalPath()
                }
            }
        }
    }

    fun clearCustomSofa() {
        sofaLoadGeneration.incrementAndGet()
        isSofaLoading = false
        lastSofaImportError = ""
        cachedSofaMetadata = null
        spatialPresetStore.clearCustomSofa()
        dspProcessor.clearCustomSofa()
        val cur = _dspSettings.value
        val updated = cur.copy(
            spatial = cur.spatial.copy(
                safConfig = cur.spatial.safConfig.copy(customSofaDisplayName = "")
            )
        )
        updateDspSettings(updated)
    }

    fun recenterHeadTracking() {
        headTrackingManager.recenter()
        dspProcessor.updateHeadOrientation(0f, 0f, 0f)
        refreshSpatialRuntimeState(eulerOverride = HeadOrientationEuler(0f, 0f, 0f))
    }

    fun toggleAntiClipping(enabled: Boolean) {
        val current = _dspSettings.value
        val updated = current.copy(
            replayGain = current.replayGain.copy(preventClipping = enabled)
        )
        updateDspSettings(updated)
    }

    fun updatePresetNote(presetKey: String, note: String) {
        dspPrefsStore.savePresetNote(presetKey, note)
        _presetNotes.value = dspPrefsStore.loadAllPresetNotes()
    }

    fun refreshFirSummary() {
        refreshFirTelemetryFlows()
    }

    private fun resolveActiveRouteLabel(): String {
        val genDiag = usbGenericDriverManager.diagnostics.value
        return when {
            _settings.value.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB && genDiag.isUsbDacAttached ->
                "libusb Generic: ${genDiag.deviceName}"
            bluetoothManager.isBluetoothAudioActive() ->
                "Bluetooth: ${bluetoothManager.connectedDevice.value?.name ?: "A2DP Sink"}"
            usbAudioManager.isUsbAudioConnected() ->
                "USB DAC: ${usbAudioManager.usbDeviceState.value.productName}"
            else -> directHalManager.halCapabilities.value.internalSinkName
        }
    }

    private fun refreshFirTelemetryFlows() {
        _firSummary.value = dspProcessor.getFirSummary(_dspSettings.value.convolution)
        _firDiagnostics.value = dspProcessor.getFirDiagnostics(_dspSettings.value.convolution.isEnabled)
        _streamDiagnostics.value = buildDiagnosticsSnapshot()
    }

    private fun triggerAdaptiveFirEvaluation(
        sampleRate: Int,
        bufferFrames: Int,
        outputRoute: String,
        force: Boolean = false
    ) {
        val sr = sampleRate.coerceIn(8000, 768000)
        val buf = bufferFrames.coerceIn(64, 16384)
        val key = Triple(sr, buf, outputRoute)
        if (!force && lastBenchmarkKey == key) return
        if (!isFirBenchmarkRunning.compareAndSet(false, true)) return
        firConfigScope.launch {
            try {
                firConfigMutex.withLock {
                    dspProcessor.runFirAdaptiveBenchmark(sr, buf, outputRoute)
                    lastBenchmarkKey = key
                    refreshFirTelemetryFlows()
                    updateSignalPath()
                }
            } finally {
                isFirBenchmarkRunning.set(false)
            }
        }
    }

    fun rerunAdaptiveFirBenchmark() {
        val rate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 }
            ?: _currentTrack.value?.sampleRate?.coerceIn(8000, 768000)
            ?: 48000
        val buf = lastTelemetry?.bufferSizeInFrames?.takeIf { it > 0 } ?: _settings.value.latencyProfile.frames
        triggerAdaptiveFirEvaluation(rate, buf, resolveActiveRouteLabel(), force = true)
    }

    fun importCustomFirWav(uriStr: String, displayName: String) {
        val resolvedName = displayName.ifBlank { "Custom IR.wav" }
        val (parsed, warningState) = dspProcessor.inspectAndActivateCustomFirWav(uriStr, resolvedName)
        if (!warningState.hasPendingWarning && parsed != null) {
            pendingRejectedCustomIr = null
            val cur = _dspSettings.value
            val updated = cur.copy(
                isMasterDspEnabled = true,
                convolution = cur.convolution.copy(
                    isEnabled = true,
                    profileName = parsed.profileName,
                    customIrUri = uriStr,
                    customIrName = resolvedName
                )
            )
            updateDspSettings(updated)
        } else {
            // Preserve previous working FIR configuration intact; expose warning for UI retry/dismiss
            pendingRejectedCustomIr = parsed
            refreshFirTelemetryFlows()
        }
    }

    fun retryPendingCustomFirImport() {
        val pending = pendingRejectedCustomIr
        val rate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 } ?: 48000
        val buf = lastTelemetry?.bufferSizeInFrames?.takeIf { it > 0 } ?: _settings.value.latencyProfile.frames
        firConfigScope.launch {
            firConfigMutex.withLock {
                dspProcessor.runFirAdaptiveBenchmark(rate, buf, resolveActiveRouteLabel())
                if (pending != null) {
                    val status = dspProcessor.tryActivateCustomFir(pending)
                    if (!status.hasPendingWarning) {
                        pendingRejectedCustomIr = null
                        val cur = _dspSettings.value
                        val updated = cur.copy(
                            isMasterDspEnabled = true,
                            convolution = cur.convolution.copy(
                                isEnabled = true,
                                profileName = pending.profileName,
                                customIrUri = pending.sourceUri,
                                customIrName = pending.profileName
                            )
                        )
                        updateDspSettings(updated)
                        return@withLock
                    }
                }
                refreshFirTelemetryFlows()
            }
        }
    }

    fun confirmResampledCustomFirCopy() {
        val pending = pendingRejectedCustomIr ?: return
        val targetRate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 }
            ?: dspProcessor.currentSampleRate
        val resampledCopy = FirImpulseEngine.createResampledProcessingCopy(pending, targetRate)
        val status = dspProcessor.tryActivateCustomFir(resampledCopy)
        if (!status.hasPendingWarning) {
            pendingRejectedCustomIr = null
            val cur = _dspSettings.value
            val updated = cur.copy(
                isMasterDspEnabled = true,
                convolution = cur.convolution.copy(
                    isEnabled = true,
                    profileName = resampledCopy.profileName,
                    customIrUri = pending.sourceUri,
                    customIrName = resampledCopy.profileName
                )
            )
            updateDspSettings(updated)
        } else {
            refreshFirTelemetryFlows()
        }
    }

    fun dismissCustomFirWarning() {
        pendingRejectedCustomIr = null
        dspProcessor.dismissCustomFirWarning()
        refreshFirTelemetryFlows()
    }

    fun resetDspEqBands() = updateDspSettings(dspPrefsStore.resetEqBands(_dspSettings.value))

    fun resetDspFirConfiguration() = updateDspSettings(dspPrefsStore.resetFirConfiguration(_dspSettings.value))

    fun resetDspDynamics() = updateDspSettings(dspPrefsStore.resetDynamicsSettings(_dspSettings.value))

    fun resetDspSpatial() {
        sofaLoadGeneration.incrementAndGet()
        isSofaLoading = false
        lastSofaImportError = ""
        cachedSofaMetadata = null
        spatialPresetStore.clearCustomSofa()
        dspProcessor.clearCustomSofa()
        headTrackingManager.stop()
        headTrackingManager.recenter()
        updateDspSettings(dspPrefsStore.resetSpatialSettings(_dspSettings.value))
    }

    fun resetDspHarmonic() = updateDspSettings(dspPrefsStore.resetHarmonicSettings(_dspSettings.value))

    fun resetDspMastering() = updateDspSettings(dspPrefsStore.resetMasteringSettings(_dspSettings.value))

    fun resetDspSelectedProcessor(stage: DspProcessorStage) {
        if (stage == DspProcessorStage.ANALYSIS) return
        if (stage == DspProcessorStage.SPATIAL) {
            resetDspSpatial()
            return
        }
        updateDspSettings(dspPrefsStore.resetSelectedProcessor(_dspSettings.value, stage))
    }

    fun resetDspCurrentPresetParameters(availablePresets: List<DspPresetEntity>) {
        val cur = _dspSettings.value
        val matched = availablePresets.firstOrNull {
            (cur.activePresetId != 0L && it.id == cur.activePresetId) ||
                it.name.equals(cur.activePresetName, ignoreCase = true)
        }
        if (matched != null) {
            updateDspSettings(DspPresetRepository.resolvePresetSettings(matched, cur))
        } else {
            updateDspSettings(
                DspSettings(
                    isMasterDspEnabled = cur.isMasterDspEnabled,
                    is64BitProcessingEnabled = cur.is64BitProcessingEnabled
                )
            )
        }
    }

    fun resetAllDspSettings() {
        sofaLoadGeneration.incrementAndGet()
        isSofaLoading = false
        lastSofaImportError = ""
        cachedSofaMetadata = null
        spatialPresetStore.clearCustomSofa()
        dspProcessor.clearCustomSofa()
        headTrackingManager.stop()
        headTrackingManager.recenter()
        val reset = dspPrefsStore.resetAllToDefaults()
        _dspSettings.value = reset
        firConfigGeneration.incrementAndGet()
        val trackRate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 }
            ?: _currentTrack.value?.sampleRate?.coerceIn(8000, 768000)
            ?: 48000
        dspProcessor.updateFiltersWithoutFir(reset, trackRate)
        refreshFirTelemetryFlows()
        refreshStaticClipTelemetry(reset, trackRate)
        refreshSpatialRuntimeState()
        updateSignalPath()
    }

    private fun updateSignalPath() {
        val track = _currentTrack.value
        val st = _settings.value
        val dsp = _dspSettings.value
        val t = lastTelemetry

        refreshAudioRouteVolumeLabel()

        val isCinencciSoundActive = refreshExternalAudioOutputAndSyncCinencciSound()
        val genDiag = usbGenericDriverManager.diagnostics.value
        val isGenericSelected = st.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB
        val isGenericActive = t?.isUsbGenericActive == true || (isGenericSelected && genDiag.isStreaming)
        val isBtActive = !isGenericSelected && !isGenericActive && bluetoothManager.isBluetoothAudioActive()
        val btDevice = bluetoothManager.connectedDevice.value
        val isMmapRequested = st.isMmapExclusiveEnabled && st.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE
        val isDspActive = dsp.isMasterDspEnabled
        val stems = _stemSettings.value
        val isStemsModifyingPcm = stems.isEnabled && stems.modifiesPcm
        val isUnityVolume = _analogVolumeFraction.value >= 0.999f || st.bypassAndroidVolume

        val isAAudioBackendActive = !isGenericActive && t?.audioApi == "AAudio"
        val isMmapInUse = !isGenericActive && t?.isMmapUsed == true
        directHalManager.setMMapStreamInUse(isMmapInUse)
        directHalManager.refreshCapabilities(track, st.latencyProfile, t?.underrunCount ?: 0)
        val halCap = directHalManager.halCapabilities.value

        val usbSnapshot = UsbStreamRuntimeSnapshot(
            isStreamActive = t?.isStreamActive == true || _isPlaying.value || isGenericActive,
            isPlaybackRequestedBitPerfect = st.isBitPerfectEnabled || isGenericSelected,
            isUsbRouted = t?.isUsbRouted == true || isGenericActive,
            routedDeviceId = t?.routedDeviceId ?: 0,
            requestedMixerBehavior = when {
                isGenericSelected -> "LIBUSB_UAC_DIRECT"
                t != null -> t.requestedMixerBehavior
                st.isBitPerfectEnabled -> "BIT_PERFECT"
                else -> "DEFAULT"
            },
            actualMixerBehavior = when {
                isGenericActive -> "LIBUSB_KERNEL_BYPASS"
                isGenericSelected -> "LIBUSB_READY"
                else -> t?.actualMixerBehavior ?: "NONE"
            },
            listenerConfirmedBitPerfect = t?.mixerBehaviorVerifiedByListener == true || isGenericActive,
            frameworkPreferredConfirmedBitPerfect = t?.frameworkPreferredConfirmedBitPerfect == true || isGenericActive,
            activeSampleRate = if (isGenericActive && genDiag.activeSampleRateHz > 0) genDiag.activeSampleRateHz else (t?.actualSampleRate ?: 0),
            activeEncoding = t?.actualEncoding ?: 0,
            activeChannels = if (isGenericActive && genDiag.activeChannels > 0) genDiag.activeChannels else (t?.actualChannelCount ?: 0),
            isDspBypassed = !isDspActive && !isStemsModifyingPcm && !isCinencciSoundActive,
            isSoftwareVolumeBypassed = isUnityVolume || (isGenericActive && st.isGenericUsbHardwareVolumeEnabled),
            fallbackOrErrorReason = t?.usbFallbackReason,
            isGenericDriverSelected = isGenericSelected,
            genericDriverDiagnostics = genDiag
        )
        val usbInfo = usbAudioManager.refreshUsbState(usbSnapshot)
        val isUsbConnected = !isBtActive && (usbInfo.isConnected || (isGenericSelected && genDiag.isUsbDacAttached))
        val isUsbGenericBitPerfect = isGenericActive &&
            !isDspActive && !isStemsModifyingPcm && !isCinencciSoundActive &&
            (isUnityVolume || st.isGenericUsbHardwareVolumeEnabled)
        val isUsbBitPerfectVerified = isUsbGenericBitPerfect || (isUsbConnected &&
            !isCinencciSoundActive &&
            usbInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_BIT_PERFECT)

        val usbRateStr = if (halCap.maxNativeSampleRate % 1000 == 0) {
            "${halCap.maxNativeSampleRate / 1000}"
        } else {
            String.format(java.util.Locale.US, "%.1f", halCap.maxNativeSampleRate / 1000.0)
        }
        val usbCapLabel = if (isGenericSelected) {
            "USB Direct (${genDiag.uacVersionLabel})"
        } else {
            "${halCap.maxNativeBitDepth}-bit / $usbRateStr kHz"
        }
        val usbReason = when {
            isGenericSelected && genDiag.isUsbDacAttached ->
                "${genDiag.deviceName} (${genDiag.vidPidFormatted}, ${genDiag.uacVersionLabel}) — ${genDiag.statusMessage}"
            isUsbConnected ->
                "${usbInfo.productName} (${usbInfo.usbIdsFormatted}, up to $usbCapLabel) — ${usbInfo.statusReason}"
            else -> null
        }

        val isVerifiedExclusiveNow = isAAudioBackendActive && t?.actualSharingMode == "EXCLUSIVE" && isMmapInUse
        val transportBadgeText = when {
            isGenericSelected -> when {
                isCinencciSoundActive -> "GENERIC + CINENCCI SOUND"
                !genDiag.isUsbDacAttached -> "GENERIC LIBUSB (NO DAC)"
                !genDiag.hasUsbPermission -> "USB PERMISSION NEEDED"
                genDiag.status == GenericDriverConnectionStatus.OPEN_ERROR -> "GENERIC USB ERROR"
                isUsbGenericBitPerfect -> "LIBUSB BIT-PERFECT"
                isGenericActive -> "USB GENERIC + DSP"
                else -> "GENERIC LIBUSB READY"
            }
            isCinencciSoundActive -> when {
                isBtActive -> "BLUETOOTH + CINENCCI SOUND"
                isVerifiedExclusiveNow -> "EXCLUSIVE + CINENCCI SOUND"
                isAAudioBackendActive -> "SHARED + CINENCCI SOUND"
                else -> "STANDARD + CINENCCI SOUND"
            }
            isBtActive -> if (isDspActive) "BLUETOOTH+DSP" else "BLUETOOTH"
            isUsbConnected && isAAudioBackendActive && t?.actualSharingMode == "EXCLUSIVE" ->
                directHalManager.determineVerifiedBadge(
                    outputEngine = st.outputEngine,
                    isMmapExclusiveRequested = isMmapRequested,
                    isMasterDspActive = isDspActive,
                    isMmapActuallyInUse = isMmapInUse,
                    isAAudioBackendActive = true
                ).badgeText
            isUsbConnected ->
                directHalManager.badgeForUsbStatus(usbInfo.bitPerfectStatus).badgeText
            else ->
                directHalManager.determineVerifiedBadge(
                    outputEngine = st.outputEngine,
                    isMmapExclusiveRequested = isMmapRequested,
                    isMasterDspActive = isDspActive,
                    isMmapActuallyInUse = isMmapInUse,
                    isAAudioBackendActive = isAAudioBackendActive
                ).badgeText
        }

        val isDsdTrack = track?.isDsdFormat == true
        val isDsdPassthrough = t?.isDsdPassthroughActive == true
        val isDopActive = t?.isDopActive == true
        val isNativeDsdActive = t?.isNativeDsdActive == true
        val dsdBadgeLabel = when {
            track?.isDsdFormat == true -> track.audioBadgeLabel
            (t?.dsdMultiplier ?: 0) > 0 -> "DSD${t!!.dsdMultiplier}"
            else -> "DSD"
        }

        val sourceFmt = if (isDsdTrack && track != null) {
            "${track.format} (${track.audioBadgeLabel})"
        } else {
            track?.format ?: "Idle"
        }
        val sampleRateStr = track?.sampleRateFormatted ?: "48.0 kHz"
        val bitDepthStr = track?.bitDepthFormatted ?: "16-bit"
        val sourceSpec = if (track != null) {
            "$sampleRateStr / $bitDepthStr / ${track.bitrateKbps} kbps"
        } else {
            "No active track"
        }

        val actualRateKhz = ((t?.actualSampleRate ?: if (isGenericActive && genDiag.activeSampleRateHz > 0) genDiag.activeSampleRateHz else track?.sampleRate ?: 48000) / 1000.0)
        val actualFormatBits = when {
            isNativeDsdActive || t?.actualEncoding == NativeDecodeEngine.ENCODING_DSD -> "1-bit Native DSD"
            isDopActive -> if (t?.actualEncoding == 21 || t?.actualEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) {
                "DoP v1.1 (24-bit)"
            } else {
                "DoP v1.1 (32-bit)"
            }
            else -> when (t?.actualEncoding ?: AudioFormat.ENCODING_PCM_16BIT) {
                AudioFormat.ENCODING_PCM_FLOAT -> "32-bit Float"
                21, AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24-bit Packed"
                22, AudioFormat.ENCODING_PCM_32BIT -> "32-bit Int"
                else -> "16-bit PCM"
            }
        }

        val engineStr = when {
            isGenericActive && isNativeDsdActive -> "libusb ${genDiag.uacVersionLabel} Raw DSD Isochronous (${genDiag.usbSpeedLabel})"
            isGenericActive && isDopActive -> "libusb ${genDiag.uacVersionLabel} DoP v1.1 Isochronous (${genDiag.usbSpeedLabel})"
            isGenericActive -> "libusb ${genDiag.uacVersionLabel} Direct Isochronous Driver (${genDiag.usbSpeedLabel})"
            isGenericSelected -> "Generic Driver (libusb UAC 1.0/2.0/3.0 — Kernel Bypass Standby)"
            isBtActive -> "Bluetooth A2DP Audio Stream (${btDevice?.negotiatedCodec ?: "A2DP Sink"})"
            isAAudioBackendActive -> "AAudio Native C++ (${t?.actualSharingMode ?: "SHARED"} • ${t?.actualPerformanceMode ?: "LOW_LATENCY"})"
            isUsbConnected -> "AudioTrack + AudioMixerAttributes (${usbInfo.actualMixerBehavior})"
            else -> "AudioTrack (${t?.actualPerformanceMode ?: "STANDARD"}) • Shared AudioFlinger"
        }

        val outTarget = when {
            isGenericSelected && genDiag.isUsbDacAttached -> genDiag.deviceName
            isGenericSelected -> "No USB DAC Connected (Generic Driver)"
            isBtActive -> "Bluetooth: ${btDevice?.name ?: "Connected Receiver"}"
            isUsbConnected && t != null && t.routedDeviceName.isNotBlank() -> t.routedDeviceName
            isUsbConnected -> usbInfo.productName
            t != null && t.routedDeviceName.isNotBlank() -> t.routedDeviceName
            else -> halCap.internalSinkName
        }

        val outSpec = when {
            isGenericActive && isNativeDsdActive ->
                "libusb Native $dsdBadgeLabel (Alt ${genDiag.activeAltSetting}): $actualRateKhz kHz Raw"
            isGenericActive && isDopActive ->
                "libusb DoP $dsdBadgeLabel (Alt ${genDiag.activeAltSetting}): $actualRateKhz kHz Carrier"
            isGenericActive -> "libusb UAC Alt ${genDiag.activeAltSetting}: $actualRateKhz kHz / $actualFormatBits"
            isGenericSelected -> if (genDiag.isUsbDacAttached) {
                "libusb Standby: ${genDiag.uacVersionLabel} (${genDiag.vidPidFormatted})"
            } else {
                "Awaiting USB-C / OTG Audio DAC"
            }
            isBtActive -> "A2DP Stream: ${btDevice?.negotiatedCodec ?: "SBC/AAC"} • ${(btDevice?.sampleRateHz ?: 44100) / 1000.0} kHz"
            isAAudioBackendActive -> "AAudio ${t?.actualSharingMode ?: "SHARED"} Sink: $actualRateKhz kHz / $actualFormatBits"
            isUsbConnected -> "USB DAC (${usbInfo.bitPerfectStatus.label}): $actualRateKhz kHz / $actualFormatBits"
            else -> "AudioTrack Shared Sink: $actualRateKhz kHz / $actualFormatBits"
        }

        val safSuffix = if (dsp.spatial.safEnabled) " + Spatial SAF" else ""
        val activeStageList = buildList {
            if (isDspActive) {
                if (dsp.isPeqEnabled && dsp.peqBands.any { it.isEnabled && (kotlin.math.abs(it.gainDb) > 0.01f || it.filterType != com.example.audio.dsp.PeqFilterType.PEAKING) }) add("PEQ")
                if (dsp.convolution.isEnabled) add("FIR")
                if (dsp.spatial.safEnabled) add("Spatial")
                if (dsp.crossfeed.isEnabled) add("Crossfeed")
                if (dsp.harmonic.isEnabled) add("Harmonic")
                if (dsp.dynamics.isEnabled || dsp.dynamics.limiterEnabled) add("Dynamics")
                if (dsp.replayGain.isEnabled || dsp.replayGain.preventClipping) add("Headroom")
                if (dsp.spatial.isMonoFold || dsp.spatial.invertRightPolarity ||
                    kotlin.math.abs(dsp.spatial.stereoWidth - 1f) > 0.01f ||
                    kotlin.math.abs(dsp.spatial.midSideBalanceDb) > 0.01f
                ) add("M/S")
                if (kotlin.math.abs(dsp.balance.balanceTrimDb) > 0.01f) add("Balance")
            }
            if (isStemsModifyingPcm) add("Stems")
            if (isCinencciSoundActive) add("Cinencci Sound")
        }
        _activeDspSummary.value = activeStageList.joinToString(" • ")

        val activeStagesLabel = buildList {
            if (dsp.isPeqEnabled && dsp.peqBands.any { it.isEnabled && (kotlin.math.abs(it.gainDb) > 0.01f || it.filterType != com.example.audio.dsp.PeqFilterType.PEAKING) }) add("PEQ")
            if (dsp.convolution.isEnabled) add("FIR")
            if (dsp.crossfeed.isEnabled) add("Crossfeed")
        }.ifEmpty { listOf("Active") }.joinToString(" + ")
        val cinencciSoundSuffix = if (isCinencciSoundActive) " + Cinencci Sound" else ""
        val dspDesc = when {
            isBtActive && isDspActive -> "Bluetooth Pre-Transmission DSP Active$safSuffix$cinencciSoundSuffix"
            isDspActive -> (if (dsp.is64BitProcessingEnabled) "64-Bit Precision DSP Active ($activeStagesLabel$safSuffix)" else "32-Bit DSP Active ($activeStagesLabel$safSuffix)") + cinencciSoundSuffix
            isCinencciSoundActive -> "64-Bit Cinencci Sound Active"
            else -> "Bypassed (In-App DSP Disabled)"
        }

        // REAL-TIME AUDIO PATH TRUTH AUDIT (Never report requested settings as granted hardware state)
        val isExclusiveGranted = isAAudioBackendActive && t?.actualSharingMode == "EXCLUSIVE"
        val isSampleRateMatched = t != null && (track == null || track.sampleRate <= 0 || isDsdPassthrough || t.actualSampleRate == track.sampleRate)

        val verifiedDirectPcm: Boolean
        val directPcmReason: String
        val verifiedMmap: Boolean
        val mmapReason: String
        val verifiedMixerBypass: Boolean
        val mixerBypassReason: String
        val verifiedDigitalVolumeBypass: Boolean
        val digitalVolumeReason: String
        val btReason: String?

        if (isBtActive) {
            verifiedDirectPcm = false
            directPcmReason = "False: Bluetooth A2DP transport uses compressed wireless codec (${btDevice?.negotiatedCodec ?: "SBC/AAC"})."
            verifiedMmap = false
            mmapReason = "False: Audio routed via Bluetooth Audio Server (bt_a2dp); MMAP hardware ring unavailable."
            verifiedMixerBypass = false
            mixerBypassReason = "False: Android AudioFlinger audio_a2dp_hw encoder mixer active."
            verifiedDigitalVolumeBypass = false
            digitalVolumeReason = "False: Digital attenuation controlled by Bluetooth AVRCP volume."
            btReason = "Connected to ${btDevice?.name ?: "Bluetooth Device"} via ${btDevice?.negotiatedCodec ?: "A2DP"}."
        } else {
            verifiedMmap = isAAudioBackendActive && isMmapInUse
            mmapReason = when {
                isGenericActive ->
                    "Bypassed: Userspace libusb UAC (${genDiag.uacVersionLabel}) writes directly to USB Isochronous IN/OUT endpoints without Android Audio HAL."
                verifiedMmap && t?.mmapVerificationMode == 1 ->
                    "Verified: True • AAudio MMAP EXCLUSIVE verified via AAudioStream_isMMapUsed() (${t.framesPerBurst}f burst)."
                verifiedMmap ->
                    "Verified: True • AAudio EXCLUSIVE Low-Latency MMAP hardware ring granted (${t?.framesPerBurst ?: halCap.nativeBurstFrames}f burst)."
                isUsbBitPerfectVerified ->
                    "False: USB BIT-PERFECT uses Android 14+ AudioMixerAttributes + AudioTrack (internal MMAP Exclusive reserved for internal audio HAL)."
                isAAudioBackendActive ->
                    "False: AAudio requested EXCLUSIVE MMAP, but device HAL granted ${t?.actualSharingMode ?: "SHARED"} mode."
                isMmapRequested ->
                    "False: Active playback uses Kotlin AudioTrack (SHARED); AAudio MMAP stream not active."
                else ->
                    "False: MMAP direct stream not requested; AudioTrack SHARED pipeline active."
            }

            verifiedMixerBypass = isExclusiveGranted || isUsbBitPerfectVerified || isGenericActive
            mixerBypassReason = when {
                isGenericActive ->
                    "Verified: True • Userspace libusb claimed USB audio interface with snd-usb-audio kernel detach (zero Android AudioFlinger mixer)."
                isUsbBitPerfectVerified ->
                    "Verified: True • Android AudioMixerAttributes (MIXER_BEHAVIOR_BIT_PERFECT) confirmed by listener & framework for USB DAC."
                isExclusiveGranted ->
                    "Verified: True • AAudio EXCLUSIVE bypasses Android AudioFlinger shared mixer."
                isAAudioBackendActive ->
                    "False: AAudio fell back to SHARED mode through AudioFlinger mixer."
                isGenericSelected ->
                    "Standby: Generic Driver bypasses Android mixer once playback starts (${genDiag.status.label})."
                isUsbConnected ->
                    "False: ${usbInfo.statusReason}"
                else ->
                    "False: AudioTrack routes through Android AudioFlinger shared mixer."
            }

            verifiedDigitalVolumeBypass = when {
                isGenericActive && st.isGenericUsbHardwareVolumeEnabled -> true
                isGenericActive -> isUnityVolume
                isUsbConnected -> isUnityVolume
                else -> (_analogVolumeFraction.value >= 0.999f)
            }
            digitalVolumeReason = when {
                isGenericActive && st.isGenericUsbHardwareVolumeEnabled ->
                    "Verified: True • USB Feature Unit hardware volume active (PCM sample words untouched)."
                verifiedDigitalVolumeBypass && (isUsbConnected || isGenericActive) && st.bypassAndroidVolume ->
                    "Verified: True • USB Unity Bypass active (0.0 dBFS digital full-scale output)."
                verifiedDigitalVolumeBypass ->
                    "Verified: True • Android stream volume at unity (100% / 0.0 dBFS)."
                else ->
                    "False: Digital stream attenuation active (${_analogVolumeDb.value} dB)."
            }

            verifiedDirectPcm = verifiedMixerBypass &&
                !isDspActive &&
                !isStemsModifyingPcm &&
                !isCinencciSoundActive &&
                isSampleRateMatched &&
                verifiedDigitalVolumeBypass

            directPcmReason = when {
                isGenericActive && isNativeDsdActive && verifiedDirectPcm ->
                    "Verified: True • Bit-exact Native $dsdBadgeLabel ($actualRateKhz kHz Raw) via libusb ${genDiag.uacVersionLabel} on ${genDiag.deviceName}."
                isGenericActive && isDopActive && verifiedDirectPcm ->
                    "Verified: True • Bit-exact DoP v1.1 ($dsdBadgeLabel over $actualRateKhz kHz) via libusb ${genDiag.uacVersionLabel} on ${genDiag.deviceName}."
                isGenericActive && verifiedDirectPcm ->
                    "Verified: True • Direct libusb ${genDiag.uacVersionLabel} bit-perfect PCM ($actualRateKhz kHz / $actualFormatBits) on ${genDiag.deviceName}."
                isUsbBitPerfectVerified && isDopActive && verifiedDirectPcm ->
                    "Verified: True • Bit-exact DoP v1.1 ($dsdBadgeLabel) via Android 14+ USB BIT-PERFECT mixer bypass."
                isUsbBitPerfectVerified && verifiedDirectPcm ->
                    "Verified: True • Official Android USB BIT-PERFECT unmodified PCM ($actualRateKhz kHz / $actualFormatBits) verified via AudioMixerAttributes."
                isNativeDsdActive && verifiedDirectPcm ->
                    "Verified: True • Bit-exact Native Hardware $dsdBadgeLabel passthrough."
                verifiedDirectPcm ->
                    "Verified: True • Bit-perfect unmodified PCM ($actualRateKhz kHz / $actualFormatBits) direct to AAudio EXCLUSIVE."
                isCinencciSoundActive ->
                    "False: Cinencci Sound modifies PCM before output."
                isStemsModifyingPcm ->
                    "False: 4-Stem Source Separation modifies PCM before output."
                isDspActive ->
                    "False: In-app DSP modifies PCM before output."
                isGenericSelected && !isGenericActive ->
                    "Standby: ${genDiag.statusMessage}"
                !isExclusiveGranted && isAAudioBackendActive ->
                    "False: Device HAL granted AAudio SHARED mode (AudioFlinger active)."
                isUsbConnected ->
                    "False: ${usbInfo.statusReason}"
                !isAAudioBackendActive ->
                    "False: AudioTrack operates in SHARED mode through Android AudioFlinger."
                !isSampleRateMatched ->
                    "False: Sample rate converted (${track?.sampleRate ?: 0} Hz -> ${t?.actualSampleRate ?: 0} Hz) to match HAL."
                else ->
                    "False: Digital stream attenuation active (${_analogVolumeDb.value} dB)."
            }
            btReason = null
        }

        val finalDirectReason = if (!isBtActive && isStemsModifyingPcm) {
            "False: 4-Stem Source Separation active (Vocals/Drums/Bass/Melodies modify PCM)."
        } else {
            directPcmReason
        }

        val finalTransportBadge = when {
            isCinencciSoundActive -> transportBadgeText
            isStemsModifyingPcm && isDspActive -> "ACOUSTICS ACTIVE"
            isStemsModifyingPcm -> "STEMS ACTIVE"
            isNativeDsdActive && isUsbBitPerfectVerified -> "NATIVE $dsdBadgeLabel"
            isDopActive && isUsbBitPerfectVerified -> "DoP $dsdBadgeLabel"
            else -> transportBadgeText
        }

        val finalDspSummary = when {
            isDsdPassthrough -> "Strict DSD Bit-Exact Bypass (${t?.dsdSignalLabel ?: dsdBadgeLabel})"
            isStemsModifyingPcm && isDspActive && isCinencciSoundActive -> "DSP + 4-Stem Separation + Cinencci Sound"
            isStemsModifyingPcm && isDspActive -> "DSP + 4-Stem Separation Active"
            isStemsModifyingPcm && isCinencciSoundActive -> "4-Stem Separation + Cinencci Sound"
            isStemsModifyingPcm -> "4-Stem DSP Separation"
            else -> dspDesc
        }

        val actualFrames = t?.bufferSizeInFrames?.takeIf { it > 0 } ?: halCap.nativeBurstFrames
        val actualRate = t?.actualSampleRate?.takeIf { it > 0 }
            ?: if (isGenericActive && genDiag.activeSampleRateHz > 0) genDiag.activeSampleRateHz else (track?.sampleRate ?: 48000)
        val latencyMs = Math.round((actualFrames * 1000f / actualRate) * 10f) / 10f

        val decodedEncStr = when (t?.decoderOutputEncoding ?: AudioFormat.ENCODING_PCM_16BIT) {
            NativeDecodeEngine.ENCODING_DSD -> "1-bit Native DSD"
            AudioFormat.ENCODING_PCM_FLOAT -> "32-bit Float PCM"
            21, AudioFormat.ENCODING_PCM_24BIT_PACKED -> "24-bit Int PCM"
            22, AudioFormat.ENCODING_PCM_32BIT -> "32-bit Int PCM"
            else -> "16-bit Int PCM"
        }
        val decodedFormatSpecStr = if (track != null) {
            when {
                t != null && (t.isDsdPassthroughActive || t.dsdMultiplier > 0) ->
                    "${t.dsdSignalLabel.ifBlank { dsdBadgeLabel }} (${t.decoderChannelCount}ch)"
                t != null -> "${track.sampleRateFormatted} / $decodedEncStr (${t.decoderChannelCount}ch)"
                else -> "$sampleRateStr / $bitDepthStr"
            }
        } else {
            "Idle (Codec inactive)"
        }
        val dspInternalPrecisionStr = when {
            isDsdPassthrough -> "Bypassed (1-bit DSD words unmodified)"
            dsp.is64BitProcessingEnabled -> "64-bit Double / 32-bit Float Internal DSP (Not 32-bit hardware output)"
            else -> "32-bit Float Internal DSP (Not 32-bit hardware output)"
        }
        val actualRateKhzFormatted = if (actualRate % 1000 == 0) {
            "${actualRate / 1000}"
        } else {
            String.format(java.util.Locale.US, "%.1f", actualRate / 1000.0)
        }
        val actualBitsNum = when {
            isNativeDsdActive || t?.actualEncoding == NativeDecodeEngine.ENCODING_DSD -> 1
            else -> when (t?.actualEncoding ?: AudioFormat.ENCODING_PCM_16BIT) {
                21, AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                22, AudioFormat.ENCODING_PCM_32BIT, AudioFormat.ENCODING_PCM_FLOAT -> 32
                else -> if (isGenericActive && genDiag.activeBitResolution > 0) genDiag.activeBitResolution else 16
            }
        }
        val verifiedOutputFormatSpecStr = when {
            isGenericActive && isNativeDsdActive ->
                "1-bit Native $dsdBadgeLabel ($actualRateKhzFormatted kHz Raw) • libusb ${genDiag.uacVersionLabel}"
            isGenericActive && isDopActive ->
                "DoP v1.1 $dsdBadgeLabel ($actualBitsNum-bit / $actualRateKhzFormatted kHz) • libusb ${genDiag.uacVersionLabel}"
            isGenericActive -> "${actualBitsNum}-bit / $actualRateKhzFormatted kHz ($actualFormatBits) • libusb ${genDiag.uacVersionLabel}"
            t == null -> "Idle (Awaiting active output stream)"
            isNativeDsdActive -> "1-bit Native $dsdBadgeLabel ($actualRateKhzFormatted kHz) • HAL DSD"
            isDopActive -> "DoP v1.1 $dsdBadgeLabel ($actualBitsNum-bit / $actualRateKhzFormatted kHz)"
            isBtActive -> "${btDevice?.negotiatedCodec ?: "A2DP"} • ${(btDevice?.sampleRateHz ?: actualRate) / 1000.0} kHz Wireless"
            isAAudioBackendActive -> "${actualBitsNum}-bit / $actualRateKhzFormatted kHz ($actualFormatBits) • AAudio ${t.actualSharingMode}"
            isUsbConnected -> "${actualBitsNum}-bit / $actualRateKhzFormatted kHz ($actualFormatBits) • AudioTrack (${usbInfo.bitPerfectStatus.label})"
            else -> "${actualBitsNum}-bit / $actualRateKhzFormatted kHz ($actualFormatBits) • AudioTrack Shared"
        }
        val srcConverted = !isDsdPassthrough && (
            t?.isSampleRateConverted == true ||
                (t != null && track != null && track.sampleRate > 0 && !track.isDsdFormat && t.actualSampleRate != track.sampleRate)
            )
        val ditherOn = t?.isDitherActive == true
        val shapingDecision = com.example.audio.dsp.evaluateNoiseShapingDecision(
            mode = st.adaptiveNoiseShapingMode,
            isDsdPassthrough = isDsdPassthrough,
            isDsdToPcmConversion = isDsdTrack && !isDsdPassthrough,
            isExactNativePcmBypass = !isDsdTrack && !isDspActive && !isStemsModifyingPcm && !isCinencciSoundActive && !srcConverted &&
                ((track?.bitDepth ?: 16) <= actualBitsNum),
            isBitDepthReduction = !isDsdTrack && ((track?.bitDepth ?: 16) > actualBitsNum),
            isDspQuantizationRequired = !isDsdTrack && (isDspActive || isStemsModifyingPcm || isCinencciSoundActive || srcConverted) &&
                (t?.actualEncoding != AudioFormat.ENCODING_PCM_FLOAT),
            sampleRateHz = actualRate.coerceAtLeast(44100)
        )
        val resolvedNoiseShapingStatus = t?.noiseShapingModeLabel?.takeIf { it.isNotBlank() } ?: shapingDecision.statusLabel
        val resamplerAndDitherNoteStr = when {
            isNativeDsdActive ->
                "1:1 Bit-Exact Native DSD Passthrough (Zero DSP / Zero SRC / Zero Dither / Shaping Bypassed)"
            isDopActive ->
                "1:1 Bit-Exact DoP v1.1 0x05/0xFA Marker Lock (Zero Conversion / Zero Dither / Shaping Bypassed)"
            t != null && isDsdTrack && !isDsdPassthrough ->
                "${t.dsdPlanReason.ifBlank { "Calibrated +6 dB 64-tap LUT DSD-to-PCM Decimation ($actualRateKhzFormatted kHz)" }} • $resolvedNoiseShapingStatus"
            isGenericActive && !srcConverted && !ditherOn -> "1:1 Direct USB DAC Clock Lock (${actualRateKhzFormatted} kHz • Feedback ${if (genDiag.isAsyncFeedbackActive) "Async Active" else "Adaptive/Sync"} • Shaping Bypassed)"
            t == null -> "Idle (Adaptive Noise Shaping: ${st.adaptiveNoiseShapingMode.title})"
            srcConverted && ditherOn -> "Windowed-Sinc SRC + $resolvedNoiseShapingStatus"
            srcConverted -> "Windowed-Sinc Anti-Aliased SRC Active (${track?.sampleRate ?: 0} -> ${t.actualSampleRate} Hz)"
            ditherOn -> resolvedNoiseShapingStatus
            else -> "1:1 Direct Sample Rate & Bit-Depth Match (No SRC / No Dither)"
        }

        val rawPcmRequested = st.isRawPcmEnabled || isGenericSelected || isDsdTrack
        val verifiedRawPcm = when {
            isDsdPassthrough -> true
            !rawPcmRequested -> false
            isBtActive -> false
            isGenericActive -> true
            t != null -> t.isRawPcmActive
            else -> false
        }
        val rawPcmReason = when {
            isNativeDsdActive ->
                "Verified: True • Bit-exact 1-bit Native DSD ($dsdBadgeLabel) passthrough to hardware endpoint."
            isDopActive ->
                "Verified: True • Bit-exact DoP v1.1 ($dsdBadgeLabel) stream over unmodified $actualBitsNum-bit carrier."
            isGenericActive ->
                "Verified: True • Direct libusb integer PCM ($actualBitsNum-bit / $actualRateKhzFormatted kHz) to USB endpoint."
            !rawPcmRequested ->
                "False: RAW PCM disabled by user; standard float/mixer output path allowed."
            isBtActive ->
                "False: Bluetooth A2DP wireless route uses compressed codec (${btDevice?.negotiatedCodec ?: "SBC/AAC"})."
            t == null ->
                "Idle: RAW PCM requested (linear integer PCM, native-rate FAST/RAW path, spatializer disabled). Start playback to verify."
            else -> t.rawPcmAuditReason
        }

        val effectiveLatencyMs = t?.outputLatencyMs?.takeIf { it > 0 }
            ?: when {
                isBtActive -> (btDevice?.latencyMs ?: 150)
                isGenericSelected && genDiag.estimatedLatencyMs > 0 -> genDiag.estimatedLatencyMs
                else -> latencyMs.roundToInt().coerceAtLeast(1)
            }

        val dmaPlan = computeAdaptiveDmaPlanSnapshot()
        _adaptiveDmaPlan.value = dmaPlan

        _signalPath.value = SignalPathInfo(
            sourceFormat = sourceFmt,
            sourceSpec = sourceSpec,
            engineMode = engineStr,
            isBitPerfect = verifiedDirectPcm,
            isBitPerfectVerified = verifiedDirectPcm,
            bitPerfectAuditReason = finalDirectReason,
            dspBypassed = !isDspActive && !isStemsModifyingPcm && !isCinencciSoundActive,
            audioFlingerBypassed = verifiedMixerBypass,
            isMixerBypassedVerified = verifiedMixerBypass,
            mixerBypassAuditReason = mixerBypassReason,
            isDigitalVolumeBypassed = verifiedDigitalVolumeBypass,
            isDigitalVolumeBypassedVerified = verifiedDigitalVolumeBypass,
            digitalVolumeAuditReason = digitalVolumeReason,
            isMmapExclusiveRequested = isMmapRequested,
            isMmapExclusiveVerified = verifiedMmap,
            mmapAuditReason = mmapReason,
            isRawPcmRequested = rawPcmRequested,
            isRawPcmVerified = verifiedRawPcm,
            rawPcmAuditReason = rawPcmReason,
            isBluetoothActive = isBtActive,
            bluetoothAuditReason = btReason,
            isUsbAudioConnected = isUsbConnected,
            isUsbBitPerfectVerified = isUsbBitPerfectVerified,
            usbBitPerfectStatusLabel = usbInfo.bitPerfectStatus.label,
            usbAudioAuditReason = usbReason,
            outputTarget = outTarget,
            outputSpec = outSpec,
            bufferLatencyMs = if (isBtActive) (btDevice?.latencyMs?.toFloat() ?: 150f) else latencyMs,
            dynamicRange = track?.dynamicRangeScore,
            dynamicRangeSource = track?.resolvedDynamicRangeSource ?: DynamicRangeSource.UNAVAILABLE,
            transportBadge = finalTransportBadge,
            halStatus = when {
                isGenericActive -> "libusb ${genDiag.uacVersionLabel} Alt ${genDiag.activeAltSetting} • ${genDiag.isoCompleted} ISO pkts • ${genDiag.underrunCount} xruns • ${if (genDiag.isAsyncFeedbackActive) "Async Feedback" else "Sync"}"
                isGenericSelected -> "Generic Driver (libusb) • ${genDiag.status.label} • ${dmaPlan.summary}"
                isBtActive -> "Bluetooth A2DP Sink (${btDevice?.negotiatedCodec ?: "SBC"}) • ${dmaPlan.summary}"
                isAAudioBackendActive -> "AAudio ${t?.actualSharingMode ?: "SHARED"} • Burst ${t?.framesPerBurst ?: halCap.nativeBurstFrames}f • Buf ${t?.bufferSizeInFrames ?: dmaPlan.effectiveTargetFrames}/${t?.bufferCapacityInFrames ?: 0}f • ${t?.underrunCount ?: halCap.totalUnderruns} xruns"
                isUsbConnected -> "AudioTrack (${usbInfo.bitPerfectStatus.label}) • Burst ${t?.framesPerBurst ?: halCap.nativeBurstFrames}f • Buf ${t?.bufferSizeInFrames ?: dmaPlan.effectiveTargetFrames}/${t?.bufferCapacityInFrames ?: 0}f"
                else -> "AudioTrack • Burst ${t?.framesPerBurst ?: halCap.nativeBurstFrames}f • Buf ${t?.bufferSizeInFrames ?: dmaPlan.effectiveTargetFrames}/${t?.bufferCapacityInFrames ?: 0}f • ${t?.underrunCount ?: halCap.totalUnderruns} xruns"
            },
            dspSummary = finalDspSummary,
            decodedFormatSpec = decodedFormatSpecStr,
            dspInternalPrecision = dspInternalPrecisionStr,
            verifiedOutputFormatSpec = verifiedOutputFormatSpecStr,
            resamplerAndDitherNote = resamplerAndDitherNoteStr,
            effectiveOutputLatencyMs = effectiveLatencyMs,
            noiseShapingStatus = resolvedNoiseShapingStatus
        )
        evaluateStreamLockdown()
        syncHardwareVolumeRockerBinding()
        _streamDiagnostics.value = buildDiagnosticsSnapshot()
        refreshStatusPresentation()
        refreshDeviceCapabilities()
    }

    private fun refreshStatusPresentation(lifecycle: PlaybackLifecycleState = _lifecycleState.value) {
        val st = _settings.value
        val requestedMmap = st.isMmapExclusiveEnabled && st.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE
        _statusPresentation.value = resolvePlaybackBadge(
            lifecycleState = lifecycle,
            signalPath = _signalPath.value,
            requestedMmapExclusive = requestedMmap,
            isDspEnabled = _dspSettings.value.isMasterDspEnabled
        )
    }

    private fun applyDecoderLifecycleState(state: PlaybackLifecycleState) {
        _lifecycleState.value = state
        val activePlaying = state == PlaybackLifecycleState.PLAYING
        _isPlaying.value = activePlaying
        spectralObservatory.markPlaybackActive(activePlaying)
        syncHeadTrackingState()
        evaluateStreamLockdown()
        refreshStatusPresentation(state)
        if (!state.isTransitioning || state == PlaybackLifecycleState.SELECTED || state == PlaybackLifecycleState.STARTING) {
            syncPlaybackUiTargets()
        }
    }

    private fun clearPlayedStateForTrackIds(ids: Collection<Long>) {
        if (ids.isEmpty() || _playedQueueTrackIds.value.isEmpty()) return
        val updated = _playedQueueTrackIds.value.toMutableSet()
        updated.removeAll(ids.toSet())
        _playedQueueTrackIds.value = updated
    }

    private fun recomputeRemainingUnplayedCount(queue: List<Track>, played: Set<Long> = _playedQueueTrackIds.value): Int {
        if (queue.size <= 1) return 0
        if (_repeatMode.value == PlaybackRepeatMode.REPEAT_ALL) return queue.size - 1
        return queue.drop(1).count { !played.contains(it.id) }
    }

    fun playTrackList(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        lastNavigationDirection = 1
        lastPreviousTapMs = 0L
        consecutivePlaybackErrors = 0
        _playedQueueTrackIds.value = emptySet()
        originalQueue = ArrayList(tracks)
        val safeStart = startIndex.coerceIn(0, tracks.lastIndex)
        if (_isShuffle.value && tracks.size > 1) {
            val startTrack = tracks[safeStart]
            val list = tracks.toMutableList()
            list.removeAt(safeStart)
            list.shuffle()
            list.add(0, startTrack)
            _playbackQueue.value = list
        } else {
            _playbackQueue.value = rotateQueueToIndexFirst(tracks, safeStart)
        }
        currentIndex = 0
        remainingTracksInPass = (_playbackQueue.value.size - 1).coerceAtLeast(0)
        loadAndPlayCurrent()
    }

    fun playTrack(track: Track) {
        lastNavigationDirection = 1
        lastPreviousTapMs = 0L
        consecutivePlaybackErrors = 0
        clearPlayedStateForTrackIds(listOf(track.id))
        val list = _playbackQueue.value.toMutableList()
        val idx = list.indexOfFirst { it.id == track.id }
        if (idx >= 0) {
            _playbackQueue.value = rotateQueueToIndexFirst(list, idx)
        } else {
            list.add(0, track)
            _playbackQueue.value = list
            originalQueue = ArrayList(list)
        }
        currentIndex = 0
        remainingTracksInPass = recomputeRemainingUnplayedCount(_playbackQueue.value)
        loadAndPlayCurrent()
    }

    fun updateTrackDynamicRange(
        trackId: Long,
        uri: String,
        score: Int?,
        source: DynamicRangeSource,
        status: Int
    ) {
        fun Track.matchesTarget(): Boolean =
            (trackId > 0L && id == trackId) || (uri.isNotBlank() && this.uri == uri)

        fun Track.applyDr(): Track = copy(
            dynamicRangeScore = score,
            dynamicRangeSource = source.name,
            dynamicRangeStatus = status
        )

        var currentUpdated = false
        val cur = _currentTrack.value
        if (cur != null && cur.matchesTarget()) {
            _currentTrack.value = cur.applyDr()
            currentUpdated = true
        }
        val queue = _playbackQueue.value
        if (queue.any { it.matchesTarget() }) {
            _playbackQueue.value = queue.map { if (it.matchesTarget()) it.applyDr() else it }
        }
        if (originalQueue.any { it.matchesTarget() }) {
            originalQueue = originalQueue.mapTo(ArrayList()) { if (it.matchesTarget()) it.applyDr() else it }
        }
        if (currentUpdated) {
            updateSignalPath()
        }
    }

    fun playEphemeralTrack(track: Track) {
        lastNavigationDirection = 1
        lastPreviousTapMs = 0L
        consecutivePlaybackErrors = 0
        _playedQueueTrackIds.value = emptySet()
        val list = _playbackQueue.value.toMutableList()
        list.add(0, track)
        _playbackQueue.value = list
        currentIndex = 0
        remainingTracksInPass = (list.size - 1).coerceAtLeast(0)
        originalQueue = ArrayList(list)
        loadAndPlayCurrent()
    }

    fun playNext(track: Track) {
        clearPlayedStateForTrackIds(listOf(track.id))
        val list = _playbackQueue.value.toMutableList()
        val insertIdx = if (list.isNotEmpty()) 1 else 0
        list.add(insertIdx, track)
        _playbackQueue.value = list
        remainingTracksInPass = recomputeRemainingUnplayedCount(list)
        val orig = originalQueue.toMutableList()
        orig.add(track)
        originalQueue = orig
        preloadNextTrackForGapless()
    }

    fun playNextList(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        clearPlayedStateForTrackIds(tracks.map { it.id })
        val list = _playbackQueue.value.toMutableList()
        val insertIdx = if (list.isNotEmpty()) 1 else 0
        list.addAll(insertIdx, tracks)
        _playbackQueue.value = list
        remainingTracksInPass = recomputeRemainingUnplayedCount(list)
        val orig = originalQueue.toMutableList()
        orig.addAll(tracks)
        originalQueue = orig
        preloadNextTrackForGapless()
    }

    fun addToQueue(track: Track) {
        clearPlayedStateForTrackIds(listOf(track.id))
        val list = _playbackQueue.value.toMutableList()
        list.add(track)
        _playbackQueue.value = list
        remainingTracksInPass = recomputeRemainingUnplayedCount(list)
        val orig = originalQueue.toMutableList()
        orig.add(track)
        originalQueue = orig
        preloadNextTrackForGapless()
    }

    fun addToQueueList(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        clearPlayedStateForTrackIds(tracks.map { it.id })
        val list = _playbackQueue.value.toMutableList()
        list.addAll(tracks)
        _playbackQueue.value = list
        remainingTracksInPass = recomputeRemainingUnplayedCount(list)
        val orig = originalQueue.toMutableList()
        orig.addAll(tracks)
        originalQueue = orig
        preloadNextTrackForGapless()
    }

    fun removeFromQueue(index: Int) {
        val list = _playbackQueue.value.toMutableList()
        if (index in list.indices) {
            val removed = list.removeAt(index)
            clearPlayedStateForTrackIds(listOf(removed.id))
            _playbackQueue.value = list
            originalQueue = originalQueue.filter { it.id != removed.id }
            remainingTracksInPass = recomputeRemainingUnplayedCount(list)
            if (list.isEmpty()) {
                currentIndex = -1
                _currentTrack.value = null
                _lifecycleState.value = PlaybackLifecycleState.STOPPED
                _isPlaying.value = false
                mediaDecoder.clearPreloadedTrack()
                _isGaplessPreloaded.value = false
                mediaDecoder.stop()
                updateSignalPath()
                syncPlaybackUiTargets()
            } else {
                currentIndex = 0
                if (index == 0) {
                    loadAndPlayCurrent()
                } else {
                    preloadNextTrackForGapless()
                }
            }
        }
    }

    fun removeQueueIndices(indices: Set<Int>) {
        if (indices.isEmpty()) return
        val currentQueue = _playbackQueue.value
        val validIndices = indices.filter { it in currentQueue.indices }.toSet()
        if (validIndices.isEmpty()) return
        val removedCurrent = validIndices.contains(0)
        val removedIds = validIndices.map { currentQueue[it].id }.toSet()
        val updated = currentQueue.filterIndexed { idx, _ -> idx !in validIndices }
        clearPlayedStateForTrackIds(removedIds.toList())
        _playbackQueue.value = updated
        originalQueue = originalQueue.filter { it.id !in removedIds }
        remainingTracksInPass = recomputeRemainingUnplayedCount(updated)
        if (updated.isEmpty()) {
            currentIndex = -1
            _currentTrack.value = null
            _lifecycleState.value = PlaybackLifecycleState.STOPPED
            _isPlaying.value = false
            mediaDecoder.clearPreloadedTrack()
            _isGaplessPreloaded.value = false
            mediaDecoder.stop()
            updateSignalPath()
            syncPlaybackUiTargets()
        } else {
            currentIndex = 0
            if (removedCurrent) {
                loadAndPlayCurrent()
            } else {
                preloadNextTrackForGapless()
            }
        }
    }

    fun moveQueueIndicesNext(indices: Set<Int>) {
        val currentQueue = _playbackQueue.value
        if (currentQueue.size <= 1 || indices.isEmpty()) return
        val selectedUpcoming = indices.filter { it in 1..currentQueue.lastIndex }.sorted()
        if (selectedUpcoming.isEmpty()) return
        val selectedSet = selectedUpcoming.toSet()
        val currentHead = currentQueue.first()
        val promoted = selectedUpcoming.map { currentQueue[it] }
        val rest = currentQueue.filterIndexed { idx, _ -> idx > 0 && idx !in selectedSet }
        val updated = listOf(currentHead) + promoted + rest
        _playbackQueue.value = updated
        currentIndex = 0
        preloadNextTrackForGapless()
        syncPlaybackUiTargets()
    }

    fun clearQueue() {
        val current = _currentTrack.value
        val newList = if (current != null) listOf(current) else emptyList()
        _playbackQueue.value = newList
        _playedQueueTrackIds.value = emptySet()
        originalQueue = newList
        currentIndex = if (current != null) 0 else -1
        remainingTracksInPass = 0
        preloadNextTrackForGapless()
    }

    fun toggleShuffle() {
        val newShuffle = !_isShuffle.value
        _isShuffle.value = newShuffle
        val current = _currentTrack.value

        if (newShuffle) {
            if (originalQueue.isEmpty() || originalQueue.size != _playbackQueue.value.size) {
                originalQueue = ArrayList(_playbackQueue.value)
            }
            if (_playbackQueue.value.size > 1) {
                val list = _playbackQueue.value.toMutableList()
                if (current != null) {
                    val curIdx = list.indexOfFirst { it.id == current.id }
                    if (curIdx >= 0) list.removeAt(curIdx)
                    list.shuffle()
                    list.add(0, current)
                } else {
                    list.shuffle()
                }
                currentIndex = 0
                _playbackQueue.value = list
                remainingTracksInPass = recomputeRemainingUnplayedCount(list)
            }
        } else {
            if (originalQueue.isNotEmpty()) {
                val orig = ArrayList(originalQueue)
                val idx = if (current != null) orig.indexOfFirst { it.id == current.id }.coerceAtLeast(0) else 0
                val rotated = rotateQueueToIndexFirst(orig, idx)
                _playbackQueue.value = rotated
                currentIndex = 0
                remainingTracksInPass = recomputeRemainingUnplayedCount(rotated)
            }
        }
        preloadNextTrackForGapless()
        syncPlaybackUiTargets()
    }

    /**
     * Enables shuffle mode (preserving original order for un-shuffle) and randomizes
     * the remaining tracks in the active playlist/queue without interrupting current playback.
     */
    fun shuffleCurrentPlaylist(triggeredByMotion: Boolean = false): Boolean {
        val queue = _playbackQueue.value
        if (queue.isEmpty()) {
            _shuffleEventNotice.tryEmit(
                ShuffleEventNotice(
                    trackCount = 0,
                    triggeredByMotion = triggeredByMotion,
                    nextTrackTitle = null
                )
            )
            return false
        }

        if (!_isShuffle.value || originalQueue.isEmpty() || originalQueue.size != queue.size) {
            if (originalQueue.isEmpty() || originalQueue.size != queue.size) {
                originalQueue = ArrayList(queue)
            }
        }
        _isShuffle.value = true

        val current = _currentTrack.value ?: queue.getOrNull(currentIndex)
        if (queue.size > 1) {
            val list = queue.toMutableList()
            val prevRest = if (current != null) {
                val curIdx = list.indexOfFirst { it.id == current.id }
                if (curIdx >= 0) {
                    list.removeAt(curIdx)
                    list.toList()
                } else {
                    list.toList()
                }
            } else {
                list.toList()
            }

            list.shuffle()
            if (list.size >= 2 && list.map { it.id } == prevRest.map { it.id }) {
                val first = list.removeAt(0)
                list.add(first)
            }
            clearPlayedStateForTrackIds(list.map { it.id })

            if (current != null) {
                list.add(0, current)
                currentIndex = 0
            } else {
                currentIndex = 0
            }
            _playbackQueue.value = list
            remainingTracksInPass = recomputeRemainingUnplayedCount(list)
        }

        preloadNextTrackForGapless()
        syncPlaybackUiTargets()
        val updatedQueue = _playbackQueue.value
        val nextTitle = if (updatedQueue.size > 1) updatedQueue[1].title else updatedQueue.firstOrNull()?.title
        _shuffleEventNotice.tryEmit(
            ShuffleEventNotice(
                trackCount = updatedQueue.size,
                triggeredByMotion = triggeredByMotion,
                nextTrackTitle = nextTitle
            )
        )
        return true
    }

    fun cycleRepeatMode() {
        val nextMode = when (_repeatMode.value) {
            PlaybackRepeatMode.REPEAT_OFF -> PlaybackRepeatMode.REPEAT_ALL
            PlaybackRepeatMode.REPEAT_ALL -> PlaybackRepeatMode.REPEAT_ONE
            PlaybackRepeatMode.REPEAT_ONE -> PlaybackRepeatMode.PLAY_THEN_STOP
            PlaybackRepeatMode.PLAY_THEN_STOP -> PlaybackRepeatMode.REPEAT_OFF
        }
        _repeatMode.value = nextMode
        if (nextMode == PlaybackRepeatMode.REPEAT_ALL) {
            _playedQueueTrackIds.value = emptySet()
        }
        remainingTracksInPass = recomputeRemainingUnplayedCount(_playbackQueue.value)
        preloadNextTrackForGapless()
        syncPlaybackUiTargets()
    }

    fun setSleepTimer(minutes: Int?) {
        sleepTimerJob?.cancel()
        stopAfterCurrentTrack = false
        preloadNextTrackForGapless()
        if (minutes == null || minutes <= 0) {
            _sleepTimerRemainingSec.value = null
            return
        }
        val totalSec = minutes * 60
        _sleepTimerRemainingSec.value = totalSec
        sleepTimerJob = audioScope.launch {
            var remaining = totalSec
            while (isActive && remaining > 0) {
                delay(1000)
                remaining--
                _sleepTimerRemainingSec.value = remaining
            }
            if (remaining <= 0) {
                pause()
                _sleepTimerRemainingSec.value = null
            }
        }
    }

    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        stopAfterCurrentTrack = true
        _sleepTimerRemainingSec.value = -1
        preloadNextTrackForGapless()
    }

    fun isBitPerfectHardwareVolumeRockerActive(): Boolean {
        val st = _settings.value
        val usbAttached = usbGenericDriverManager.diagnostics.value.isUsbDacAttached ||
            lastTelemetry?.isUsbGenericActive == true
        return st.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB &&
            st.isGenericUsbHardwareVolumeEnabled &&
            usbAttached
    }

    fun syncHardwareVolumeRockerBinding() {
        val useRemote = isBitPerfectHardwareVolumeRockerActive()
        val step100 = (_analogVolumeFraction.value * 100f).roundToInt().coerceIn(0, 100)
        com.example.audio.service.CinencciPlaybackService.syncRemoteVolumeState(useRemote, step100)
    }

    fun adjustBitPerfectVolumeStep(direction: Int) {
        if (direction == 0) return
        val stepDelta = if (direction > 0) 0.04f else -0.04f
        val next = (_analogVolumeFraction.value + stepDelta).coerceIn(0f, 1f)
        setAnalogVolume(next)
    }

    fun setBitPerfectVolumeStep100(step: Int) {
        val next = (step.coerceIn(0, 100) / 100f)
        setAnalogVolume(next)
    }

    fun setAnalogVolume(fraction: Float) {
        val clamped = fraction.coerceIn(0f, 1f)
        userBaselineVolumeFraction = clamped
        _volumeGuardAttenuationDb.value = 0.0f
        _analogVolumeFraction.value = clamped
        val db = if (clamped <= 0.001f) -60.0f else ((1.0f - clamped) * -60.0f)
        _analogVolumeDb.value = (Math.round(db * 10) / 10.0f)

        if (!isBitPerfectHardwareVolumeRockerActive()) {
            try {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val target = (clamped * maxVol).toInt().coerceIn(0, maxVol)
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            } catch (_: Exception) {}
        }
        mediaDecoder.setGenericUsbHardwareVolume(_settings.value.isGenericUsbHardwareVolumeEnabled, clamped)
        radioPlaybackManager.setVolumeFraction(clamped)
        syncHardwareVolumeRockerBinding()
        updateSignalPath()
    }

    fun setUnityVolume() = setAnalogVolume(1.0f)

    fun toggleVolumeAntiClippingGuard(enabled: Boolean) {
        updateSettings(_settings.value.copy(isVolumeAntiClippingGuardEnabled = enabled))
        if (enabled) {
            applyPerPlaybackVolumeGuard(forceReevaluate = true)
        } else {
            playbackVolumeGuardEvaluated = false
            _volumeGuardAttenuationDb.value = 0.0f
            if (abs(_analogVolumeFraction.value - userBaselineVolumeFraction) > 0.005f) {
                applyGuardedVolumeInternal(userBaselineVolumeFraction)
            }
        }
    }

    private fun applyGuardedVolumeInternal(targetFraction: Float) {
        val clamped = targetFraction.coerceIn(0f, 1f)
        lastGuardStreamWriteMs = System.currentTimeMillis()
        _analogVolumeFraction.value = clamped
        val db = if (clamped <= 0.001f) -60.0f else ((1.0f - clamped) * -60.0f)
        _analogVolumeDb.value = (Math.round(db * 10) / 10.0f)
        try {
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            if (maxVol > 0) {
                val target = (clamped * maxVol).toInt().coerceIn(0, maxVol)
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
            }
        } catch (_: Exception) {}
        mediaDecoder.setGenericUsbHardwareVolume(_settings.value.isGenericUsbHardwareVolumeEnabled, clamped)
        updateSignalPath()
    }

    private fun computeTrackOrDspExcessDb(track: Track?, settings: DspSettings, sampleRate: Int): Float {
        var excessDb = 0f
        val cinencciBoostDb = dspProcessor.getCinencciSoundPredictedBoostDb()
        if ((settings.isMasterDspEnabled || cinencciBoostDb > 0.01f) && !settings.replayGain.preventClipping) {
            val activeFirSum = if (settings.isMasterDspEnabled && settings.convolution.isEnabled) _firSummary.value else null
            val (predictedBoostDb, _) = DspProcessor.computePresetClipHeadroom(settings, sampleRate, activeFirSum, cinencciBoostDb)
            val appliedPreamp = if (settings.replayGain.isEnabled) settings.replayGain.preampGainDb else 0f
            excessDb = maxOf(excessDb, (predictedBoostDb + appliedPreamp).coerceAtLeast(0f))
        }
        val trackPeak = currentTrackReplayGainPeak
        if (trackPeak != null && trackPeak > 1.0005f) {
            val peakDb = (20.0 * kotlin.math.log10(trackPeak.toDouble())).toFloat()
            val appliedPreamp = if (settings.isMasterDspEnabled && settings.replayGain.isEnabled) settings.replayGain.preampGainDb else 0f
            excessDb = maxOf(excessDb, (peakDb + appliedPreamp).coerceAtLeast(0f))
        }
        val trackKey = track?.let { it.signatureHash.ifBlank { it.uri } }.orEmpty()
        if (trackKey.isNotEmpty()) {
            val observed = trackObservedClipExcessDb[trackKey]
            if (observed != null && observed > 0.05f) {
                excessDb = maxOf(excessDb, observed)
            }
        }
        val live = _dspClipTelemetry.value
        if (live.isClipping) {
            val liveExcess = if (live.preLimiterPeakDb > 0.05f) {
                live.preLimiterPeakDb + 0.5f
            } else {
                maxOf(0.5f, live.predictedPeakBoostDb)
            }
            excessDb = maxOf(excessDb, liveExcess)
        }
        return excessDb
    }

    private fun applyPerPlaybackVolumeGuard(forceReevaluate: Boolean = true) {
        if (!_settings.value.isVolumeAntiClippingGuardEnabled) {
            playbackVolumeGuardEvaluated = false
            _volumeGuardAttenuationDb.value = 0.0f
            return
        }
        if (!forceReevaluate && playbackVolumeGuardEvaluated) return
        val track = _currentTrack.value
        val sampleRate = lastTelemetry?.actualSampleRate?.takeIf { it > 0 }
            ?: track?.sampleRate?.coerceIn(8000, 768000)
            ?: 48000
        val excessDb = computeTrackOrDspExcessDb(track, _dspSettings.value, sampleRate)
        playbackVolumeGuardEvaluated = true
        if (excessDb > 0.05f) {
            val attenFrac = (excessDb / 60.0f).coerceIn(0.02f, 0.90f)
            var safeTarget = (userBaselineVolumeFraction - attenFrac).coerceIn(0.05f, 1.0f)
            try {
                val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                if (maxVol > 0) {
                    val baseStep = (userBaselineVolumeFraction * maxVol).toInt().coerceIn(0, maxVol)
                    val targetStep = (safeTarget * maxVol).toInt().coerceIn(0, maxVol)
                    if (baseStep > 1 && targetStep >= baseStep) {
                        safeTarget = ((baseStep - 1).toFloat() / maxVol.toFloat()).coerceIn(0.05f, 1.0f)
                    }
                }
            } catch (_: Exception) {}
            val appliedDropDb = -((userBaselineVolumeFraction - safeTarget).coerceAtLeast(0f) * 60.0f)
            _volumeGuardAttenuationDb.value = (Math.round(appliedDropDb * 10) / 10.0f)
            if (abs(_analogVolumeFraction.value - safeTarget) > 0.005f) {
                applyGuardedVolumeInternal(safeTarget)
            }
        } else {
            _volumeGuardAttenuationDb.value = 0.0f
            if (abs(_analogVolumeFraction.value - userBaselineVolumeFraction) > 0.005f) {
                applyGuardedVolumeInternal(userBaselineVolumeFraction)
            }
        }
    }

    // Direct Queue Index Playback (Rotates selected track to 1st while keeping upcoming tracks in order; re-enables if previously played)
    fun playQueueIndex(index: Int) {
        val q = _playbackQueue.value
        if (index in q.indices) {
            lastNavigationDirection = 1
            lastPreviousTapMs = 0L
            consecutivePlaybackErrors = 0
            clearPlayedStateForTrackIds(listOf(q[index].id))
            val rotated = rotateQueueToIndexFirst(q, index)
            _playbackQueue.value = rotated
            currentIndex = 0
            remainingTracksInPass = recomputeRemainingUnplayedCount(rotated)
            loadAndPlayCurrent()
        }
    }

    // A/B Loop controls (millisecond precision & preamp gain)
    fun setLoopA(timeMs: Long) {
        stopBookmarkPlayback()
        val clampedTime = timeMs.coerceAtLeast(0L)
        _loopStartMs.value = clampedTime
        _loopEndMs.value?.let { end ->
            if (end <= clampedTime) {
                _loopEndMs.value = (clampedTime + 5000L).coerceAtMost(_durationMs.value.takeIf { it > 0 } ?: (clampedTime + 10000L))
            }
        }
        if (_loopStartMs.value != null && _loopEndMs.value != null) {
            _isLoopActive.value = true
        }
        // Jump playback directly to marker A so it starts right from marker A
        seekTo(clampedTime)
    }

    fun setLoopB(timeMs: Long) {
        stopBookmarkPlayback()
        val start = _loopStartMs.value ?: 0L
        _loopEndMs.value = timeMs.coerceAtLeast(start + 1L)
        _loopStartMs.value = start
        _isLoopActive.value = true
    }

    fun toggleLoopActive(active: Boolean) {
        if (active) stopBookmarkPlayback()
        _isLoopActive.value = active
    }

    fun clearLoop() {
        _isLoopActive.value = false
        _loopStartMs.value = null
        _loopEndMs.value = null
    }

    fun nudgeLoopA(deltaMs: Long) {
        val cur = _loopStartMs.value ?: _playbackPositionMs.value
        val newA = (cur + deltaMs).coerceAtLeast(0L)
        _loopEndMs.value?.let { end ->
            if (newA >= end) return
        }
        _loopStartMs.value = newA
    }

    fun nudgeLoopB(deltaMs: Long) {
        val cur = _loopEndMs.value ?: _durationMs.value
        val start = _loopStartMs.value ?: 0L
        val newB = (cur + deltaMs).coerceAtLeast(start + 1L).coerceAtMost(_durationMs.value.takeIf { it > 0 } ?: (start + 300000L))
        _loopEndMs.value = newB
    }

    // Sequential track bookmark playback (supports saved A/B loop regions and speed + pitch lock)
    fun playAllBookmarks(bookmarks: List<TrackBookmark>) {
        val track = _currentTrack.value ?: return
        val filtered = bookmarks
            .filter { it.signatureHash == track.signatureHash }
            .sortedBy { it.timestampMs }
        if (filtered.isEmpty()) return
        _isLoopActive.value = false
        val first = filtered.first()
        _bookmarkPlaybackState.value = BookmarkPlaybackState(
            isActive = true,
            bookmarks = filtered,
            activeIndex = 0,
            activeBookmarkId = first.id
        )
        if (!_isPlaying.value && _playbackQueue.value.isNotEmpty()) {
            loadAndPlayCurrent(startPositionMs = first.timestampMs)
        } else {
            seekTo(first.timestampMs)
            if (!_isPlaying.value) resume()
        }
    }

    fun stopBookmarkPlayback() {
        if (_bookmarkPlaybackState.value.isActive) {
            _bookmarkPlaybackState.value = BookmarkPlaybackState()
        }
    }

    // Playback speed & pitch lock controls (live WSOLA across MMAP Exclusive & all backends;
    // restarts only if active USB Bit-Perfect mixer must step down to float domain)
    fun setPlaybackSpeed(speed: Float) {
        val clamped = (Math.round(speed.coerceIn(0.5f, 2.0f) * 20) / 20.0f)
        _playbackSpeed.value = clamped
        val isUsbBpActive = usbAudioManager.usbDeviceState.value.bitPerfectStatus == UsbBitPerfectStatus.USB_BIT_PERFECT
        if ((clamped != 1.0f || !_isPitchLock.value) &&
            isUsbBpActive &&
            _currentTrack.value != null
        ) {
            loadAndPlayCurrent(startPositionMs = _playbackPositionMs.value)
        } else {
            mediaDecoder.updatePlaybackSpeed(clamped, _isPitchLock.value)
        }
    }

    fun togglePitchLock(enabled: Boolean) {
        _isPitchLock.value = enabled
        val isUsbBpActive = usbAudioManager.usbDeviceState.value.bitPerfectStatus == UsbBitPerfectStatus.USB_BIT_PERFECT
        if ((_playbackSpeed.value != 1.0f || !enabled) &&
            isUsbBpActive &&
            _currentTrack.value != null
        ) {
            loadAndPlayCurrent(startPositionMs = _playbackPositionMs.value)
        } else {
            mediaDecoder.updatePlaybackSpeed(_playbackSpeed.value, enabled)
        }
    }

    fun resetPlaybackSpeed() {
        _playbackSpeed.value = 1.0f
        _isPitchLock.value = true
        mediaDecoder.updatePlaybackSpeed(1.0f, true)
    }

    // Crossfade controls
    // 4-Stem Audio Source Separation controls
    fun updateStemSettings(settings: StemSettings) {
        _stemSettings.value = settings
        updateSignalPath()
    }

    fun resetStemSettingsNeutral() {
        _stemSettings.value = StemSettings(isEnabled = _stemSettings.value.isEnabled)
        updateSignalPath()
    }

    // Move track to specific position in queue (1-based: 2 = second / next after current, 3 = third, etc.)
    fun moveQueueTrackToPosition(fromIndex: Int, targetPosition1Based: Int) {
        val list = _playbackQueue.value.toMutableList()
        if (fromIndex !in list.indices || list.size <= 1) return
        // Position 1 (index 0) is always reserved for the currently playing track
        if (fromIndex == 0 && _currentTrack.value != null) return
        val item = list.removeAt(fromIndex)
        clearPlayedStateForTrackIds(listOf(item.id))
        val targetIndex = (targetPosition1Based - 1).coerceIn(1, list.size)
        list.add(targetIndex, item)
        _playbackQueue.value = list
        originalQueue = ArrayList(list)
        currentIndex = 0
        remainingTracksInPass = recomputeRemainingUnplayedCount(list)
        preloadNextTrackForGapless()
    }

    private fun syncPlaybackUiTargets(posOverrideMs: Long? = null, durOverrideMs: Long? = null) {
        val activeRadio = radioState.value
        if (activeRadio.isRadioModeActive) {
            val st = activeRadio.activeStation
            val radioTitle = when {
                activeRadio.isDataLimitExhausted -> "Data Allowance Exhausted"
                st != null -> st.name
                else -> "Internet Radio"
            }
            val radioArtist = when {
                activeRadio.isDataLimitExhausted ->
                    "Streaming stopped • ${activeRadio.dataLimiter.usedFormatted} used"
                !activeRadio.errorMessage.isNullOrBlank() -> activeRadio.errorMessage
                activeRadio.isBuffering -> "Buffering stream..."
                !activeRadio.liveIcyTitle.isNullOrBlank() -> activeRadio.liveIcyTitle
                activeRadio.isPaused && st != null -> "Paused • ${st.locationLabel}"
                st != null -> "${st.locationLabel} • ${st.technicalSpec}"
                else -> "Select a station to stream"
            }
            val radioCodec = activeRadio.streamCodecLabel.ifBlank { st?.codec?.ifBlank { "LIVE" } ?: "LIVE" }
            val radioAlbum = if (st != null) "Internet Radio • $radioCodec" else "Cinencci Internet Radio"
            val favicon = st?.faviconUrl?.takeIf { it.isNotBlank() }

            CinencciMusicWidgetProvider.updatePlaybackState(
                context = context,
                title = radioTitle,
                artist = radioArtist,
                album = radioAlbum,
                isPlaying = activeRadio.isPlaying,
                artworkDrawable = "ic_cinencci_splash_logo",
                artworkUri = favicon,
                positionMs = 0L,
                durationMs = 0L,
                isShuffle = _isShuffle.value,
                repeatMode = _repeatMode.value,
                trackUri = st?.resolvedUrl,
                trackFilePath = null,
                trackSignatureHash = "radio_${st?.stationUuid ?: "idle"}"
            )

            val notifyTrack = Track(
                id = -1001L,
                title = radioTitle,
                artist = radioArtist,
                album = radioAlbum,
                durationMs = 0L,
                filePath = st?.resolvedUrl.orEmpty(),
                uri = st?.resolvedUrl.orEmpty(),
                artworkUri = favicon,
                artworkDrawable = "ic_cinencci_splash_logo",
                sampleRate = activeRadio.streamSampleRateHz.takeIf { it > 0 } ?: 44100,
                bitDepth = 16,
                channels = activeRadio.streamChannels.coerceIn(1, 2),
                format = radioCodec,
                bitrateKbps = st?.bitrateKbps ?: 0,
                fileSizeBytes = 0L,
                signatureHash = "radio_${st?.stationUuid ?: "idle"}",
                dateAdded = 0L
            )
            CinencciPlaybackService.updateNotification(
                context = context,
                track = notifyTrack,
                isPlaying = activeRadio.isPlaying,
                positionMs = 0L,
                durationMs = 0L,
                transportBadge = if (activeRadio.isDataLimitExhausted) {
                    activeRadio.internetAvailability.badgeText
                } else {
                    activeRadio.dspStatus.badgeText
                },
                isShuffle = _isShuffle.value,
                repeatMode = _repeatMode.value,
                lifecycleState = _lifecycleState.value
            )
            return
        }

        val track = _currentTrack.value
        val pos = posOverrideMs ?: _playbackPositionMs.value
        val dur = durOverrideMs ?: _durationMs.value
        CinencciMusicWidgetProvider.updatePlaybackState(
            context = context,
            title = track?.title,
            artist = track?.artist,
            album = track?.album,
            isPlaying = _isPlaying.value,
            artworkDrawable = track?.artworkDrawable,
            artworkUri = track?.artworkUri,
            positionMs = pos,
            durationMs = dur,
            isShuffle = _isShuffle.value,
            repeatMode = _repeatMode.value,
            trackUri = track?.uri,
            trackFilePath = track?.filePath,
            trackSignatureHash = track?.signatureHash
        )
        if (track != null) {
            CinencciPlaybackService.updateNotification(
                context = context,
                track = track,
                isPlaying = _isPlaying.value,
                positionMs = pos,
                durationMs = dur,
                transportBadge = _statusPresentation.value.badgeText,
                isShuffle = _isShuffle.value,
                repeatMode = _repeatMode.value,
                lifecycleState = _lifecycleState.value
            )
        }
    }

    private fun pauseInternal(abandonFocus: Boolean) {
        _lifecycleState.value = PlaybackLifecycleState.PAUSED
        _isPlaying.value = false
        spectralObservatory.markPlaybackActive(false)
        syncHeadTrackingState()
        if (radioState.value.isRadioModeActive && (radioState.value.isPlaying || radioState.value.isBuffering)) {
            radioPlaybackManager.pauseRadioPlayback { onRadioStateUpdated(it) }
        } else {
            mediaDecoder.pause()
        }
        if (abandonFocus) {
            abandonAudioFocus()
        }
        evaluateStreamLockdown()
        updateSignalPath()
        syncPlaybackUiTargets()
    }

    fun pause() {
        resumeOnFocusGain = false
        playbackDelayed = false
        pauseInternal(abandonFocus = true)
    }

    fun resume() {
        if (radioState.value.isRadioModeActive) {
            val focusResult = acquireAudioFocus()
            if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            radioPlaybackManager.resumeRadioPlayback(
                dspProcessor = dspProcessor,
                dspSettingsProvider = { _dspSettings.value },
                engineSettingsProvider = { _settings.value },
                spectralObservatory = spectralObservatory,
                usbGenericDriverManager = usbGenericDriverManager,
                onStopLocalPlayback = { stopLocalPlaybackForRadio() },
                onStateChanged = { onRadioStateUpdated(it) }
            )
            return
        }
        if (_currentTrack.value == null && _playbackQueue.value.isNotEmpty()) {
            currentIndex = 0
            loadAndPlayCurrent()
            return
        }
        val focusResult = acquireAudioFocus()
        if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            _lifecycleState.value = PlaybackLifecycleState.PAUSED
            _isPlaying.value = false
            spectralObservatory.markPlaybackActive(false)
            syncHeadTrackingState()
            syncPlaybackUiTargets()
            updateSignalPath()
            return
        }
        _lifecycleState.value = PlaybackLifecycleState.PLAYING
        _isPlaying.value = true
        spectralObservatory.markPlaybackActive(true)
        syncHeadTrackingState()
        mediaDecoder.resume()
        updateSignalPath()
        syncPlaybackUiTargets()
    }

    fun togglePlayPause() {
        if (_isPlaying.value) {
            pause()
        } else {
            resume()
        }
    }

    val showIncompatibleRadioStations: StateFlow<Boolean> = radioPlaybackManager.showIncompatibleStations

    fun setShowIncompatibleRadioStations(show: Boolean) =
        radioPlaybackManager.setShowIncompatibleStations(show)

    fun setRadioDataLimiterEnabled(enabled: Boolean) {
        radioPlaybackManager.setDataLimiterEnabled(enabled)
        syncPlaybackUiTargets()
    }

    fun updateRadioDataLimiterConfig(
        limitAmount: Double,
        unit: DataLimitUnit,
        trackingScope: DataTrackingScope,
        resetPeriod: DataResetPeriod
    ) {
        radioPlaybackManager.updateDataLimiterConfig(limitAmount, unit, trackingScope, resetPeriod)
        syncPlaybackUiTargets()
    }

    fun resetRadioDataLimiterUsage() {
        radioPlaybackManager.resetDataLimiterUsage()
        syncPlaybackUiTargets()
    }

    fun selectRadioCategory(category: RadioCategory) = radioPlaybackManager.selectCategory(category)

    fun setRadioSearchQuery(query: String) = radioPlaybackManager.setSearchQuery(query)

    fun searchRadioStationsLive(query: String) = radioPlaybackManager.searchStationsLive(query)

    fun refreshRadioDirectory() = radioPlaybackManager.refreshDirectory(autoTriggered = false)

    fun toggleRadioFavorite(station: RadioStation): Boolean = radioPlaybackManager.toggleFavorite(station)

    fun exitRadioMode() {
        if (radioState.value.isRadioModeActive) {
            radioPlaybackManager.stopRadioPlayback(exitRadioMode = true)
            _isPlaying.value = false
            _lifecycleState.value = PlaybackLifecycleState.STOPPED
            spectralObservatory.markPlaybackActive(false)
            updateSignalPath()
            syncPlaybackUiTargets()
        }
    }

    fun playRadioStation(station: RadioStation) {
        val focusResult = acquireAudioFocus()
        if (focusResult != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
            _playbackError.value = "Audio focus denied by system."
            return
        }
        radioPlaybackManager.setVolumeFraction(_analogVolumeFraction.value)
        radioPlaybackManager.playInternetStation(
            station = station,
            dspProcessor = dspProcessor,
            dspSettingsProvider = { _dspSettings.value },
            engineSettingsProvider = { _settings.value },
            spectralObservatory = spectralObservatory,
            usbGenericDriverManager = usbGenericDriverManager,
            onStopLocalPlayback = { stopLocalPlaybackForRadio() },
            onStateChanged = { onRadioStateUpdated(it) }
        )
    }

    fun skipNextRadioStation() {
        val next = radioPlaybackManager.nextPlayableStation() ?: return
        playRadioStation(next)
    }

    fun skipPreviousRadioStation() {
        val prev = radioPlaybackManager.previousPlayableStation() ?: return
        playRadioStation(prev)
    }

    fun stopRadioPlayback(exitRadioMode: Boolean = false) {
        radioPlaybackManager.stopRadioPlayback(exitRadioMode = exitRadioMode)
        if (!_isPlaying.value && radioState.value.isRadioModeActive) {
            _lifecycleState.value = PlaybackLifecycleState.STOPPED
        }
        syncPlaybackUiTargets()
    }

    private fun stopLocalPlaybackForRadio() {
        playbackGeneration.incrementAndGet()
        mediaDecoder.clearPreloadedTrack()
        _isGaplessPreloaded.value = false
        mediaDecoder.stop()
        _isPlaying.value = false
        spectralObservatory.markPlaybackActive(false)
        _playbackPositionMs.value = 0L
        _playbackError.value = null
    }

    private fun onRadioStateUpdated(next: RadioPlaybackState) {
        if (!next.isRadioModeActive) return
        _isPlaying.value = next.isPlaying
        _lifecycleState.value = when {
            next.isBuffering -> PlaybackLifecycleState.PREPARING
            next.isPlaying -> PlaybackLifecycleState.PLAYING
            next.isPaused -> PlaybackLifecycleState.PAUSED
            next.errorMessage != null -> PlaybackLifecycleState.ERROR
            else -> PlaybackLifecycleState.STOPPED
        }
        spectralObservatory.markPlaybackActive(next.isPlaying)
        if (!next.errorMessage.isNullOrBlank()) {
            _playbackError.value = next.errorMessage
        } else {
            _playbackError.value = null
        }
        updateSignalPath()
        syncPlaybackUiTargets()
    }

    fun seekTo(positionMs: Long) {
        val dur = _durationMs.value.coerceAtLeast(1L)
        val clamped = positionMs.coerceIn(0L, dur)
        _playbackPositionMs.value = clamped
        mediaDecoder.seekTo(clamped)
        syncPlaybackUiTargets(posOverrideMs = clamped, durOverrideMs = dur)
    }

    fun skipToNext() {
        if (radioState.value.isRadioModeActive) {
            skipNextRadioStation()
            return
        }
        val queue = _playbackQueue.value
        if (queue.isEmpty()) return
        lastNavigationDirection = 1
        consecutivePlaybackErrors = 0
        lastPreviousTapMs = 0L
        if (_repeatMode.value == PlaybackRepeatMode.REPEAT_ALL) {
            _playedQueueTrackIds.value = emptySet()
            if (queue.size > 1) {
                _playbackQueue.value = rotateQueueToIndexFirst(queue, 1)
                remainingTracksInPass = queue.lastIndex
            }
            currentIndex = 0
            loadAndPlayCurrent()
            return
        }

        // Mark outgoing current track as played/disabled unless Repeat All is on
        val updatedPlayed = _playedQueueTrackIds.value.toMutableSet().apply {
            add(queue[0].id)
        }
        _playedQueueTrackIds.value = updatedPlayed

        // Find the next unplayed track in queue order (skipping disabled already-played tracks)
        var nextUnplayedIdx = -1
        for (i in 1 until queue.size) {
            if (!updatedPlayed.contains(queue[i].id)) {
                nextUnplayedIdx = i
                break
            }
        }

        if (nextUnplayedIdx >= 1) {
            val rotated = rotateQueueToIndexFirst(queue, nextUnplayedIdx)
            _playbackQueue.value = rotated
            remainingTracksInPass = recomputeRemainingUnplayedCount(rotated, updatedPlayed)
            currentIndex = 0
            loadAndPlayCurrent()
        } else {
            // Every track in the queue pass has been played: stop cleanly instead of looping infinitely
            remainingTracksInPass = 0
            _lifecycleState.value = PlaybackLifecycleState.STOPPED
            _isPlaying.value = false
            spectralObservatory.markPlaybackActive(false)
            _playbackPositionMs.value = 0L
            mediaDecoder.stop()
            abandonAudioFocus()
            updateSignalPath()
            syncPlaybackUiTargets(posOverrideMs = 0L)
        }
    }

    fun skipToPrevious() {
        if (radioState.value.isRadioModeActive) {
            skipPreviousRadioStation()
            return
        }
        val queue = _playbackQueue.value
        if (queue.isEmpty()) return
        val now = System.currentTimeMillis()
        // Only restart current track if > 3s AND user did not already press Previous within 2.5s
        if (_playbackPositionMs.value > 3000L && (now - lastPreviousTapMs) > 2500L) {
            lastPreviousTapMs = now
            seekTo(0L)
            return
        }
        lastPreviousTapMs = 0L
        lastNavigationDirection = -1
        consecutivePlaybackErrors = 0
        if (queue.size > 1) {
            clearPlayedStateForTrackIds(listOf(queue[0].id, queue.last().id))
            val rotated = rotateQueueToIndexFirst(queue, queue.lastIndex)
            _playbackQueue.value = rotated
            remainingTracksInPass = recomputeRemainingUnplayedCount(rotated)
        }
        currentIndex = 0
        loadAndPlayCurrent()
    }

    private var lastProgressNotifyMs = 0L

    private fun canOpenContentUri(uriStr: String): Boolean {
        return try {
            context.contentResolver.openAssetFileDescriptor(Uri.parse(uriStr), "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    private fun isTrackSourceMissing(track: Track): Boolean {
        val filePath = track.filePath
        val uriStr = track.uri
        if (filePath.isEmpty() && uriStr.isEmpty()) return true
        if (filePath.startsWith("demo://") || uriStr.startsWith("demo://")) return false
        if (filePath.startsWith("content://")) {
            return !canOpenContentUri(filePath)
        }
        if (filePath.isNotEmpty() && File(filePath).exists()) return false
        if (uriStr.startsWith("content://")) {
            return !canOpenContentUri(uriStr)
        }
        return true
    }

    private fun loadAndPlayCurrent(startPositionMs: Long = 0L) {
        if (radioState.value.isRadioModeActive || radioState.value.isPlaying || radioState.value.isBuffering) {
            radioPlaybackManager.stopRadioPlayback(exitRadioMode = true)
        }
        val queue = _playbackQueue.value
        if (currentIndex !in queue.indices) return
        val track = queue[currentIndex]

        // Ghost file check: only treat as missing when both file path and content URI are inaccessible
        if (isTrackSourceMissing(track)) {
            Log.w("AudioEngine", "Track file no longer exists at path=${track.filePath}, uri=${track.uri}")
            onGhostTrackDetected?.invoke(track)
            val q = _playbackQueue.value.toMutableList()
            if (currentIndex in q.indices) {
                q.removeAt(currentIndex)
                if (q.isNotEmpty()) {
                    val rotated = if (lastNavigationDirection < 0) {
                        rotateQueueToIndexFirst(q, q.lastIndex)
                    } else {
                        q
                    }
                    _playbackQueue.value = rotated
                    currentIndex = 0
                    remainingTracksInPass = remainingTracksInPass.coerceAtMost(rotated.lastIndex)
                    loadAndPlayCurrent()
                } else {
                    _playbackQueue.value = emptyList()
                    currentIndex = -1
                    remainingTracksInPass = 0
                    _lifecycleState.value = PlaybackLifecycleState.STOPPED
                    _isPlaying.value = false
                    _currentTrack.value = null
                    _playbackPositionMs.value = 0L
                    abandonAudioFocus()
                    updateSignalPath()
                    syncPlaybackUiTargets(posOverrideMs = 0L)
                }
            }
            return
        }

        val myGeneration = playbackGeneration.incrementAndGet()
        val focusResult = acquireAudioFocus()
        val canStartNow = focusResult == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        val safeStartMs = startPositionMs.coerceAtLeast(0L)

        _playbackError.value = null
        _currentTrack.value = track
        _durationMs.value = track.durationMs
        _playbackPositionMs.value = safeStartMs
        // Never report PLAYING merely because a track was selected; wait for verified PLAYING transition from decoder
        _isPlaying.value = false
        _lifecycleState.value = if (canStartNow) PlaybackLifecycleState.SELECTED else PlaybackLifecycleState.PAUSED
        // Automatically reset A/B loop & sequential bookmark run when changing tracks from start
        if (safeStartMs == 0L) {
            clearLoop()
            stopBookmarkPlayback()
        }

        // Resolve per-track ReplayGain metadata and lock the track's deterministic Auto Preamp Gain once
        val (metaRgDb, metaRgPeak) = if (track.replayGainTrackDb != null || track.replayGainTrackPeak != null) {
            track.replayGainTrackDb to track.replayGainTrackPeak
        } else if (track.uri.isNotBlank() && !track.uri.startsWith("demo://")) {
            try {
                BackgroundEnrichmentEngine.extractReplayGainForTrack(context, track)
            } catch (_: Throwable) {
                null to null
            }
        } else {
            null to null
        }
        currentTrackReplayGainDb = metaRgDb
        currentTrackReplayGainPeak = metaRgPeak
        val trackRate = track.sampleRate.takeIf { it > 0 }?.coerceIn(8000, 768000) ?: 48000
        val currentDsp = _dspSettings.value
        val activeFirSum = if (currentDsp.convolution.isEnabled) dspProcessor.getFirSummary(currentDsp.convolution) else null
        val trackAutoPreampDsp = resolveLockedAutoPreampSettings(currentDsp, trackRate, firSummaryOverride = activeFirSum)
        if (trackAutoPreampDsp != currentDsp) {
            _dspSettings.value = trackAutoPreampDsp
            dspPrefsStore.saveSettings(trackAutoPreampDsp)
            dspProcessor.updateFiltersWithoutFir(trackAutoPreampDsp, trackRate)
        }
        refreshStaticClipTelemetry(_dspSettings.value, trackRate, resetClipState = true)
        playbackVolumeGuardEvaluated = false
        applyPerPlaybackVolumeGuard(forceReevaluate = true)

        updateSignalPath()

        preloadNextTrackForGapless()

        syncPlaybackUiTargets(posOverrideMs = safeStartMs, durOverrideMs = track.durationMs)

        if (track.lyricsRaw.isNullOrBlank() && !track.uri.startsWith("demo://")) {
            audioScope.launch(Dispatchers.IO) {
                val foundLyrics = try {
                    BackgroundEnrichmentEngine.extractLyricsForTrack(context, track)
                } catch (_: Throwable) {
                    null
                }
                if (!foundLyrics.isNullOrBlank()) {
                    val cur = _currentTrack.value
                    if (cur != null && cur.id == track.id && playbackGeneration.get() == myGeneration) {
                        _currentTrack.value = cur.copy(lyricsRaw = foundLyrics)
                    }
                }
            }
        }

        if (!canStartNow || track.filePath.startsWith("demo://") || track.uri.startsWith("demo://")) {
            spectralObservatory.markPlaybackActive(false)
            mediaDecoder.stop()
            return
        }

        spectralObservatory.resetForNewTrack()
        spectralObservatory.markPlaybackActive(false)

        mediaDecoder.play(
            track = track,
            dspProcessor = dspProcessor,
            dspSettings = { _dspSettings.value },
            stemSettings = { _stemSettings.value },
            loopConfig = {
                val s = _loopStartMs.value
                val e = _loopEndMs.value
                val preamp = _settings.value.abLoopPreampDb
                val bmActive = _bookmarkPlaybackState.value.isActive
                when {
                    !bmActive && _isLoopActive.value && s != null && e != null && e > s ->
                        LoopConfig(isActive = true, startMs = s, endMs = e, preampDb = preamp, wrapLoop = true)
                    bmActive && abs(preamp) > 0.01f ->
                        LoopConfig(isActive = true, startMs = 0L, endMs = Long.MAX_VALUE, preampDb = preamp, wrapLoop = false)
                    else -> null
                }
            },
            speedConfig = {
                SpeedConfig(speed = _playbackSpeed.value, pitchLock = _isPitchLock.value)
            },
            latencyProfile = { _settings.value.latencyProfile },
            audiophileSettings = { _settings.value },
            isUnityVolume = { _analogVolumeFraction.value >= 0.999f || _settings.value.bypassAndroidVolume },
            onLifecycleStateChanged = { state ->
                if (playbackGeneration.get() == myGeneration) {
                    applyDecoderLifecycleState(state)
                }
            },
            onTelemetry = { telemetry ->
                if (playbackGeneration.get() == myGeneration) {
                    val prevRate = lastTelemetry?.actualSampleRate
                    val prevBuf = lastTelemetry?.bufferSizeInFrames
                    lastTelemetry = telemetry
                    if (telemetry.actualSampleRate > 0 && telemetry.actualSampleRate != prevRate) {
                        dspProcessor.updateFiltersWithoutFir(_dspSettings.value, telemetry.actualSampleRate)
                    }
                    dspProcessor.recordFirUnderrunTelemetry(telemetry.underrunCount)
                    if (telemetry.actualSampleRate > 0 &&
                        (telemetry.actualSampleRate != prevRate || telemetry.bufferSizeInFrames != prevBuf)
                    ) {
                        val buf = telemetry.bufferSizeInFrames.takeIf { it > 0 } ?: _settings.value.latencyProfile.frames
                        triggerAdaptiveFirEvaluation(
                            sampleRate = telemetry.actualSampleRate,
                            bufferFrames = buf,
                            outputRoute = resolveActiveRouteLabel()
                        )
                    }
                    refreshFirTelemetryFlows()
                    updateSignalPath()
                }
            },
            onExternalSinkRemoved = {
                if (playbackGeneration.get() == myGeneration && _isPlaying.value) {
                    pause()
                }
                updateSignalPath()
            },
            onError = { reason ->
                if (playbackGeneration.get() == myGeneration) {
                    handlePlaybackError(track, reason)
                }
            },
            onProgress = { posMs, durMs ->
                if (playbackGeneration.get() != myGeneration) return@play
                consecutivePlaybackErrors = 0
                _playbackPositionMs.value = posMs
                if (durMs > 0) _durationMs.value = durMs
                val bmState = _bookmarkPlaybackState.value
                if (bmState.isActive && bmState.bookmarks.isNotEmpty()) {
                    val curBm = bmState.bookmarks.getOrNull(bmState.activeIndex)
                    if (curBm != null) {
                        val trackDur = if (durMs > 0) durMs else _durationMs.value
                        val regionEnd = curBm.endTimestampMs?.takeIf { it > curBm.timestampMs }
                            ?: (curBm.timestampMs + 4000L).coerceAtMost(trackDur.coerceAtLeast(curBm.timestampMs + 4000L))
                        if (posMs >= regionEnd) {
                            val nextIdx = bmState.activeIndex + 1
                            if (nextIdx < bmState.bookmarks.size) {
                                val nextBm = bmState.bookmarks[nextIdx]
                                _bookmarkPlaybackState.value = bmState.copy(
                                    activeIndex = nextIdx,
                                    activeBookmarkId = nextBm.id
                                )
                                seekTo(nextBm.timestampMs)
                            } else if (_repeatMode.value == PlaybackRepeatMode.REPEAT_ALL) {
                                val firstBm = bmState.bookmarks.first()
                                _bookmarkPlaybackState.value = bmState.copy(
                                    activeIndex = 0,
                                    activeBookmarkId = firstBm.id
                                )
                                seekTo(firstBm.timestampMs)
                            } else {
                                stopBookmarkPlayback()
                                pause()
                            }
                        }
                    }
                }
                val now = System.currentTimeMillis()
                if (now - lastProgressNotifyMs > 1500L) {
                    lastProgressNotifyMs = now
                    syncPlaybackUiTargets(posOverrideMs = posMs, durOverrideMs = if (durMs > 0) durMs else _durationMs.value)
                }
            },
            onCompletion = {
                if (playbackGeneration.get() == myGeneration) {
                    handleTrackCompleted()
                }
            },
            startPositionMs = safeStartMs,
            spectralObservatory = spectralObservatory,
            onProvideGaplessNextTrack = {
                if (playbackGeneration.get() == myGeneration) {
                    resolveNextAutoTransitionTrack()
                } else {
                    null
                }
            },
            onGaplessTrackTransition = { nextTrack, durMs ->
                if (playbackGeneration.get() == myGeneration) {
                    handleSeamlessGaplessTransition(nextTrack, durMs)
                }
            }
        )
    }

    private fun handleSeamlessGaplessTransition(nextTrack: Track, durMs: Long) {
        consecutivePlaybackErrors = 0
        lastNavigationDirection = 1
        lastPreviousTapMs = 0L

        val queue = _playbackQueue.value
        when (_repeatMode.value) {
            PlaybackRepeatMode.REPEAT_ONE -> {
                // Keep active track at index 0
            }
            PlaybackRepeatMode.REPEAT_ALL -> {
                _playedQueueTrackIds.value = emptySet()
                if (queue.size > 1) {
                    val targetIdx = queue.drop(1).indexOfFirst { it.id == nextTrack.id }
                        .let { if (it >= 0) it + 1 else 1 }
                    _playbackQueue.value = rotateQueueToIndexFirst(queue, targetIdx)
                    remainingTracksInPass = queue.lastIndex
                }
            }
            PlaybackRepeatMode.REPEAT_OFF -> {
                val curId = queue.firstOrNull()?.id
                val updatedPlayed = if (curId != null) {
                    _playedQueueTrackIds.value + curId
                } else {
                    _playedQueueTrackIds.value
                }
                _playedQueueTrackIds.value = updatedPlayed
                val targetIdx = queue.drop(1).indexOfFirst { it.id == nextTrack.id && !updatedPlayed.contains(it.id) }
                    .let { if (it >= 0) it + 1 else 1 }
                if (queue.size > 1 && targetIdx in queue.indices) {
                    val rotated = rotateQueueToIndexFirst(queue, targetIdx)
                    _playbackQueue.value = rotated
                    remainingTracksInPass = recomputeRemainingUnplayedCount(rotated, updatedPlayed)
                }
            }
            PlaybackRepeatMode.PLAY_THEN_STOP -> Unit
        }
        currentIndex = 0

        val resolvedDur = durMs.takeIf { it > 0L } ?: nextTrack.durationMs
        _playbackError.value = null
        _currentTrack.value = nextTrack
        _durationMs.value = resolvedDur
        _playbackPositionMs.value = 0L
        clearLoop()
        stopBookmarkPlayback()

        val (metaRgDb, metaRgPeak) = if (nextTrack.replayGainTrackDb != null || nextTrack.replayGainTrackPeak != null) {
            nextTrack.replayGainTrackDb to nextTrack.replayGainTrackPeak
        } else if (nextTrack.uri.isNotBlank() && !nextTrack.uri.startsWith("demo://")) {
            try {
                BackgroundEnrichmentEngine.extractReplayGainForTrack(context, nextTrack)
            } catch (_: Throwable) {
                null to null
            }
        } else {
            null to null
        }
        currentTrackReplayGainDb = metaRgDb
        currentTrackReplayGainPeak = metaRgPeak

        val trackRate = nextTrack.sampleRate.takeIf { it > 0 }?.coerceIn(8000, 768000) ?: 48000
        val currentDsp = _dspSettings.value
        val activeFirSum = if (currentDsp.convolution.isEnabled) dspProcessor.getFirSummary(currentDsp.convolution) else null
        val trackAutoPreampDsp = resolveLockedAutoPreampSettings(currentDsp, trackRate, firSummaryOverride = activeFirSum)
        if (trackAutoPreampDsp != currentDsp) {
            _dspSettings.value = trackAutoPreampDsp
            dspPrefsStore.saveSettings(trackAutoPreampDsp)
            dspProcessor.updateFiltersWithoutFir(trackAutoPreampDsp, trackRate)
        }
        refreshStaticClipTelemetry(_dspSettings.value, trackRate, resetClipState = true)
        playbackVolumeGuardEvaluated = false
        applyPerPlaybackVolumeGuard(forceReevaluate = true)

        updateSignalPath()
        preloadNextTrackForGapless()
        syncPlaybackUiTargets(posOverrideMs = 0L, durOverrideMs = resolvedDur)
    }

    private fun handlePlaybackError(failedTrack: Track, reason: String) {
        _playbackError.value = "${failedTrack.title}: $reason"
        val queue = _playbackQueue.value
        consecutivePlaybackErrors++
        val isGenericUsbError = _settings.value.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB
        if (isGenericUsbError || queue.size <= 1 || consecutivePlaybackErrors >= queue.size) {
            // Stop cleanly on Generic Driver USB DAC/permission failures or after a full queue error sweep
            _lifecycleState.value = PlaybackLifecycleState.ERROR
            _isPlaying.value = false
            spectralObservatory.markPlaybackActive(false)
            abandonAudioFocus()
            updateSignalPath()
            syncPlaybackUiTargets()
            return
        }
        // Step in the same navigation direction the user chose while keeping active track 1st
        _playbackQueue.value = if (lastNavigationDirection < 0) {
            rotateQueueToIndexFirst(queue, queue.lastIndex)
        } else {
            rotateQueueToIndexFirst(queue, 1)
        }
        currentIndex = 0
        loadAndPlayCurrent()
    }

    private fun handleTrackCompleted() {
        consecutivePlaybackErrors = 0
        lastNavigationDirection = 1
        if (stopAfterCurrentTrack || _repeatMode.value == PlaybackRepeatMode.PLAY_THEN_STOP) {
            stopAfterCurrentTrack = false
            _sleepTimerRemainingSec.value = null
            _lifecycleState.value = PlaybackLifecycleState.STOPPED
            _isPlaying.value = false
            spectralObservatory.markPlaybackActive(false)
            _playbackPositionMs.value = 0L
            abandonAudioFocus()
            updateSignalPath()
            syncPlaybackUiTargets(posOverrideMs = 0L)
            return
        }

        when (_repeatMode.value) {
            PlaybackRepeatMode.REPEAT_ONE -> {
                loadAndPlayCurrent()
            }
            PlaybackRepeatMode.REPEAT_ALL -> {
                skipToNext()
            }
            PlaybackRepeatMode.REPEAT_OFF -> {
                val queue = _playbackQueue.value
                val currentId = queue.firstOrNull()?.id
                val updatedPlayed = if (currentId != null) {
                    _playedQueueTrackIds.value + currentId
                } else {
                    _playedQueueTrackIds.value
                }
                val hasMoreUnplayed = queue.drop(1).any { !updatedPlayed.contains(it.id) }
                if (hasMoreUnplayed && remainingTracksInPass > 0) {
                    skipToNext()
                } else {
                    _playedQueueTrackIds.value = updatedPlayed
                    remainingTracksInPass = 0
                    _lifecycleState.value = PlaybackLifecycleState.STOPPED
                    _isPlaying.value = false
                    spectralObservatory.markPlaybackActive(false)
                    _playbackPositionMs.value = 0L
                    abandonAudioFocus()
                    updateSignalPath()
                    syncPlaybackUiTargets(posOverrideMs = 0L)
                }
            }
            PlaybackRepeatMode.PLAY_THEN_STOP -> {
                _lifecycleState.value = PlaybackLifecycleState.STOPPED
                _isPlaying.value = false
                spectralObservatory.markPlaybackActive(false)
                _playbackPositionMs.value = 0L
                abandonAudioFocus()
                updateSignalPath()
                syncPlaybackUiTargets(posOverrideMs = 0L)
            }
        }
    }

    private fun resolveNextAutoTransitionTrack(): Track? {
        if (stopAfterCurrentTrack || _repeatMode.value == PlaybackRepeatMode.PLAY_THEN_STOP) {
            return null
        }
        val queue = _playbackQueue.value
        if (queue.isEmpty()) return null
        return when (_repeatMode.value) {
            PlaybackRepeatMode.REPEAT_ONE -> queue.firstOrNull()
            PlaybackRepeatMode.REPEAT_ALL -> if (queue.size > 1) queue[1] else queue.firstOrNull()
            PlaybackRepeatMode.REPEAT_OFF -> {
                if (remainingTracksInPass <= 0 || queue.size <= 1) return null
                val updatedPlayed = _playedQueueTrackIds.value + queue[0].id
                queue.drop(1).firstOrNull { !updatedPlayed.contains(it.id) }
            }
            PlaybackRepeatMode.PLAY_THEN_STOP -> null
        }
    }

    private fun preloadNextTrackForGapless() {
        if (!_settings.value.isGaplessEnabled) {
            mediaDecoder.clearPreloadedTrack()
            _isGaplessPreloaded.value = false
            return
        }
        val nextTrack = resolveNextAutoTransitionTrack()
        if (nextTrack == null || isTrackSourceMissing(nextTrack)) {
            mediaDecoder.clearPreloadedTrack()
            _isGaplessPreloaded.value = false
            return
        }
        mediaDecoder.preloadNextTrack(
            track = nextTrack,
            dspSettings = { _dspSettings.value },
            stemSettings = { _stemSettings.value },
            speedConfig = { SpeedConfig(_playbackSpeed.value, _isPitchLock.value) },
            audiophileSettings = { _settings.value },
            onPreloadReady = { ready -> _isGaplessPreloaded.value = ready }
        )
    }

    fun release() {
        streamLockdownController.release()
        abandonAudioFocus()
        headTrackingManager.stop()
        shakeDetector.stop()
        try {
            volumeReceiver?.let { context.unregisterReceiver(it) }
        } catch (_: Exception) {}
        try {
            usbHotplugReceiver?.let { context.unregisterReceiver(it) }
        } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                audioDeviceCallback?.let { audioManager.unregisterAudioDeviceCallback(it) }
            } catch (_: Exception) {}
        }
        firScopeJob.cancel()
        sofaScopeJob.cancel()
        mediaDecoder.clearPreloadedTrack()
        mediaDecoder.releaseWarmStream()
        mediaDecoder.stop()
        radioPlaybackManager.release()
        usbGenericDriverManager.release()
        bluetoothManager.release()
        dspProcessor.resetAnalysis()
        dspProcessor.release()
        spectralObservatory.markPlaybackActive(false)
        spectralObservatory.shutdown()
        sleepTimerJob?.cancel()
        if (com.example.audio.service.AudioEngineHolder.instance === this) {
            com.example.audio.service.AudioEngineHolder.instance = null
        }
    }

    companion object {
        private const val ROUTE_REFRESH_DEBOUNCE_MS = 250L
    }
}
