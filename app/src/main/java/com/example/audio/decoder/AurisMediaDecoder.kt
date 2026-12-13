package com.example.audio.decoder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioMixerAttributes
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.Log
import com.example.audio.analysis.SpectralObservatoryEngine
import com.example.audio.analysis.SpectralSourcePoint
import com.example.audio.dsp.AdaptiveNoiseShaper
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.WsolaTimeStretcher
import com.example.audio.dsp.evaluateNoiseShapingDecision
import com.example.audio.engine.AdaptiveNoiseShapingMode
import com.example.audio.engine.AudioRoutingPreference
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.DsdPlaybackMode
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.PlaybackLifecycleState
import com.example.audio.engine.TransferEngineMode
import com.example.audio.hal.DirectHalManager
import com.example.audio.nativeengine.NativeAAudioEngine
import com.example.audio.nativeengine.NativeDecodeEngine
import com.example.audio.nativeengine.NativeUsbDacEngine
import com.example.audio.stems.StemIsolationProcessor
import com.example.audio.stems.StemSettings
import com.example.audio.usb.UsbGenericDriverManager
import com.example.data.model.Track
import java.io.File
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

data class LoopConfig(
    val isActive: Boolean,
    val startMs: Long,
    val endMs: Long,
    val preampDb: Float = 0f,
    val wrapLoop: Boolean = true
)
data class SpeedConfig(val speed: Float = 1.0f, val pitchLock: Boolean = true)

data class StreamRuntimeTelemetry(
    val audioApi: String = "AudioTrack",
    val requestedSharingMode: String = "SHARED",
    val actualSharingMode: String = "SHARED",
    val isMmapUsed: Boolean = false,
    val requestedPerformanceMode: String = "LOW_LATENCY",
    val actualPerformanceMode: String = "NONE",
    val routedDeviceId: Int = 0,
    val routedDeviceName: String = "Default Audio Output",
    val routedDeviceType: Int = 0,
    val requestedSampleRate: Int = 48000,
    val actualSampleRate: Int = 48000,
    val requestedChannelCount: Int = 2,
    val actualChannelCount: Int = 2,
    val requestedEncoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val actualEncoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val framesPerBurst: Int = 0,
    val bufferSizeInFrames: Int = 0,
    val bufferCapacityInFrames: Int = 0,
    val underrunCount: Int = 0,
    val streamState: String = "IDLE",
    val lastErrorCode: Int = 0,
    val recoveryEvents: Int = 0,
    val isStreamActive: Boolean = false,
    val mmapVerificationMode: Int = 0,
    val nativeLoaded: Boolean = false,
    val isUsbRouted: Boolean = false,
    val requestedMixerBehavior: String = "NONE",
    val actualMixerBehavior: String = "NONE",
    val mixerBehaviorVerifiedByListener: Boolean = false,
    val frameworkPreferredConfirmedBitPerfect: Boolean = false,
    val usbMixerChannelMask: Int = 0,
    val usbFallbackReason: String? = null,
    val hardwareSampleRate: Int = 0,
    val hardwareChannelCount: Int = 0,
    val hardwareFormat: Int = 0,
    val decoderOutputEncoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val decoderChannelCount: Int = 2,
    val isSampleRateConverted: Boolean = false,
    val isDitherActive: Boolean = false,
    val isRawPcmRequested: Boolean = true,
    val isRawPcmActive: Boolean = false,
    val rawPcmAuditReason: String = "Idle",
    val outputLatencyMs: Int = 0,
    val decoderEngine: String = "ANDE",
    val neonSimdActive: Boolean = false,
    val isUsbGenericActive: Boolean = false,
    val usbGenericSampleRate: Int = 0,
    val usbGenericBitResolution: Int = 0,
    val usbGenericSubslotBytes: Int = 0,
    val usbGenericUacLabel: String = "",
    val usbGenericIsKtMicro: Boolean = false,
    val usbGenericIsoCompleted: Long = 0L,
    val usbGenericIsoErrors: Long = 0L,
    val isDsdPassthroughActive: Boolean = false,
    val isDopActive: Boolean = false,
    val isNativeDsdActive: Boolean = false,
    val dsdSampleRateHz: Int = 0,
    val dsdMultiplier: Int = 0,
    val dsdSignalLabel: String = "",
    val dsdPlanReason: String = "",
    val noiseShapingModeLabel: String = "Off",
    val isNoiseShapingApplied: Boolean = false
)

class AurisMediaDecoder(
    private val context: Context
) {

    private val decoderScope = CoroutineScope(Dispatchers.IO)
    private val trackLock = Any()
    private val activeSessionId = AtomicLong(0L)
    private var playbackJob: Job? = null
    private var audioTrack: AudioTrack? = null
    private var nativeAAudio: NativeAAudioEngine? = null
    private var activeUsbDacEngineRef: NativeUsbDacEngine? = null
    private var usbKeepAliveTrack: UsbAudioFlingerKeepAlive? = null
    private var routingListener: AudioRouting.OnRoutingChangedListener? = null
    private var aaudioDeviceCallback: AudioDeviceCallback? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
    private val preloadLock = Any()
    private val warmNativeLock = Any()

    @Volatile
    private var usbGenericDriverManager: UsbGenericDriverManager? = null

    @Volatile
    private var genericUsbHwVolumeEnabled: Boolean = false

    @Volatile
    private var genericUsbHwVolumeFraction: Float = 1.0f

    fun setUsbGenericDriverManager(manager: UsbGenericDriverManager) {
        usbGenericDriverManager = manager
    }

    fun setGenericUsbHardwareVolume(enabled: Boolean, fraction: Float) {
        genericUsbHwVolumeEnabled = enabled
        genericUsbHwVolumeFraction = fraction.coerceIn(0f, 1f)
        if (enabled) {
            synchronized(trackLock) {
                try {
                    activeUsbDacEngineRef?.setHardwareVolume(genericUsbHwVolumeFraction)
                } catch (_: Exception) {}
            }
        }
    }

    private data class WarmStreamKey(
        val sampleRate: Int,
        val channelCount: Int,
        val androidEncoding: Int,
        val preferExclusive: Boolean,
        val perfMode: Int,
        val preferredDeviceId: Int,
        val isRawPcmEnabled: Boolean,
        val halNativeRate: Int,
        val dsdSilenceMode: Int = 0
    )

    @Volatile
    private var warmNativeAAudio: NativeAAudioEngine? = null

    @Volatile
    private var warmStreamKey: WarmStreamKey? = null

    @Volatile
    private var preloadedPipeline: PreloadedTrackPipeline? = null
    private var preloadJob: Job? = null

    /**
     * Proactively claims or refreshes an open (stopped) AAudio stream on app launch or route change
     * so pressing Play starts streaming immediately without per-track MMAP negotiation latency.
     */
    fun prewarmOutputStream(
        engineSettings: AudiophileSettings,
        sampleRateHint: Int = 48000,
        isHeavyDspActive: Boolean = false
    ): StreamRuntimeTelemetry? {
        if (isPlaying || isPaused) return null
        if (!NativeAAudioEngine.isNativeLoaded()) return null
        val useDirectTransfer = engineSettings.isTransferEngineEnabled &&
            engineSettings.transferEngineMode == TransferEngineMode.DIRECT_HAL
        val canUseAAudio = engineSettings.isTransferEngineEnabled &&
            engineSettings.transferEngineMode != TransferEngineMode.STANDARD_PCM &&
            engineSettings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE
        if (!canUseAAudio) {
            releaseWarmStream()
            return null
        }

        val curTargetDevice = resolvePreferredTargetDevice(engineSettings.routingPreference, engineSettings.outputEngine)
        val curIsUsbTarget = isUsbDevice(curTargetDevice)
        val curIsBtTarget = isBluetoothAudioDevice(curTargetDevice)
        val curIsWiredTarget = isWiredAnalogDevice(curTargetDevice)
        val curHalNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val curDeviceRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            curTargetDevice?.sampleRates ?: intArrayOf()
        } else intArrayOf()
        val curDeviceEncs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            curTargetDevice?.encodings ?: intArrayOf()
        } else intArrayOf()

        // Prefer USB Bit-Perfect AudioTrack path when an eligible USB DAC + UAC bit-perfect path is active
        if (curIsUsbTarget &&
            curTargetDevice != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            engineSettings.isBitPerfectEnabled
        ) {
            val hasBp = try {
                audioManager.getSupportedMixerAttributes(curTargetDevice)
                    .any { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            } catch (_: Throwable) {
                false
            }
            if (hasBp) {
                releaseWarmStream()
                return null
            }
        }

        val safeHintRate = sampleRateHint.takeIf { it in 8000..768000 } ?: curHalNativeRate
        val plan = DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = safeHintRate,
            sourceBitDepth = if (engineSettings.isRawPcmEnabled) 24 else 32,
            decodedEncoding = if (engineSettings.isRawPcmEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                AudioFormat.ENCODING_PCM_24BIT_PACKED
            } else {
                AudioFormat.ENCODING_PCM_FLOAT
            },
            deviceSampleRates = curDeviceRates,
            deviceEncodings = curDeviceEncs,
            halNativeRate = curHalNativeRate,
            isUsbDevice = curIsUsbTarget,
            isBluetoothDevice = curIsBtTarget,
            apiLevel = Build.VERSION.SDK_INT,
            preferRawPcm = engineSettings.isRawPcmEnabled
        )

        val nativeBurst = audioManager
            .getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
            ?.toIntOrNull()
            ?.takeIf { it > 0 } ?: engineSettings.latencyProfile.frames
        val dmaPlan = DirectHalManager.computeAdaptiveDmaPlan(
            baseProfile = engineSettings.latencyProfile,
            isAdaptiveEnabled = engineSettings.isAdaptiveDmaBufferEnabled,
            outputEngine = engineSettings.outputEngine,
            transferEngineMode = engineSettings.transferEngineMode,
            isMmapExclusiveEnabled = engineSettings.isMmapExclusiveEnabled,
            isUsbDevice = curIsUsbTarget,
            isBluetoothDevice = curIsBtTarget,
            isWiredAnalog = curIsWiredTarget,
            sampleRateHz = plan.sampleRateHz,
            bitDepth = plan.bitDepth,
            isHeavyDspActive = isHeavyDspActive,
            nativeBurstFrames = nativeBurst,
            recentUnderruns = 0
        )
        val allowRawLowLatency = DirectHalManager.shouldRequestRawLowLatencyTrack(
            isRawPcmEnabled = engineSettings.isRawPcmEnabled,
            isBluetoothDevice = curIsBtTarget,
            isUsbDevice = curIsUsbTarget,
            targetSampleRateHz = plan.sampleRateHz,
            halNativeRateHz = curHalNativeRate
        )
        val aaudioPerfMode = if (allowRawLowLatency) {
            NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY
        } else {
            dmaPlan.aaudioPerformanceModeInt
        }
        val targetDeviceId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
            (curIsUsbTarget || engineSettings.routingPreference != AudioRoutingPreference.AUTO)
        ) {
            curTargetDevice?.id ?: 0
        } else 0
        val wantMmapExclusive = engineSettings.isMmapExclusiveEnabled && useDirectTransfer
        val rawPcmFlag = engineSettings.isRawPcmEnabled && !curIsBtTarget

        val key = WarmStreamKey(
            sampleRate = plan.sampleRateHz,
            channelCount = 2,
            androidEncoding = plan.androidEncoding,
            preferExclusive = wantMmapExclusive,
            perfMode = aaudioPerfMode,
            preferredDeviceId = targetDeviceId,
            isRawPcmEnabled = rawPcmFlag,
            halNativeRate = curHalNativeRate,
            dsdSilenceMode = NativeAAudioEngine.DSD_SILENCE_PCM
        )

        synchronized(warmNativeLock) {
            if (isPlaying || isPaused) return null
            val existing = warmNativeAAudio
            if (existing != null && warmStreamKey == key) {
                val snap = existing.getTelemetry()
                if (snap != null && snap.isStreamOpen && !snap.isDisconnected) {
                    return buildWarmTelemetry(snap, curTargetDevice, dmaPlan.requestedPerformanceModeLabel, engineSettings.isRawPcmEnabled)
                }
            }
            warmNativeAAudio = null
            warmStreamKey = null
            try { existing?.release() } catch (_: Exception) {}

            val candidate = NativeAAudioEngine()
            val opened = candidate.openStream(
                sampleRate = key.sampleRate,
                channelCount = key.channelCount,
                androidEncoding = key.androidEncoding,
                preferExclusive = key.preferExclusive,
                forceMmap = key.preferExclusive,
                performanceMode = key.perfMode,
                burstMultiplier = dmaPlan.aaudioBurstMultiplier,
                preferredDeviceId = key.preferredDeviceId,
                isRawPcmEnabled = key.isRawPcmEnabled,
                halNativeRate = key.halNativeRate,
                bypassProcessing = !engineSettings.isAurisSoundEnabled,
                dsdSilenceMode = NativeAAudioEngine.DSD_SILENCE_PCM
            )
            if (!opened) {
                try { candidate.release() } catch (_: Exception) {}
                return null
            }
            val snap = candidate.getTelemetry()
            if (snap == null || !snap.isStreamOpen || snap.isDisconnected) {
                try { candidate.release() } catch (_: Exception) {}
                return null
            }
            warmNativeAAudio = candidate
            warmStreamKey = key
            return buildWarmTelemetry(snap, curTargetDevice, dmaPlan.requestedPerformanceModeLabel, engineSettings.isRawPcmEnabled)
        }
    }

    private fun buildWarmTelemetry(
        snap: com.example.audio.nativeengine.NativeAAudioTelemetry,
        routed: AudioDeviceInfo?,
        requestedPerfStr: String,
        rawRequested: Boolean
    ): StreamRuntimeTelemetry {
        val routedIsUsb = isUsbDevice(routed)
        val routedIsBt = isBluetoothAudioDevice(routed)
        val isLinearInt = DirectHalManager.isLinearIntegerEncoding(snap.androidAudioEncoding)
        val isRaw = rawRequested && !routedIsBt && isLinearInt &&
            (snap.actualSharingLabel == "EXCLUSIVE" || snap.actualPerfLabel == "LOW_LATENCY")
        return StreamRuntimeTelemetry(
            audioApi = "AAudio",
            requestedSharingMode = snap.requestedSharingLabel,
            actualSharingMode = snap.actualSharingLabel,
            isMmapUsed = snap.isMMapUsed,
            requestedPerformanceMode = requestedPerfStr,
            actualPerformanceMode = snap.actualPerfLabel,
            routedDeviceId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.id ?: snap.deviceId) else snap.deviceId,
            routedDeviceName = resolveDeviceLabel(routed),
            routedDeviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.type ?: 0) else 0,
            requestedSampleRate = snap.sampleRate,
            actualSampleRate = snap.sampleRate,
            requestedChannelCount = 2,
            actualChannelCount = snap.channelCount,
            requestedEncoding = snap.androidAudioEncoding,
            actualEncoding = snap.androidAudioEncoding,
            framesPerBurst = snap.framesPerBurst,
            bufferSizeInFrames = snap.bufferSizeInFrames,
            bufferCapacityInFrames = snap.bufferCapacityInFrames,
            underrunCount = snap.underrunCount,
            streamState = "WARM_OPEN (${snap.streamStateLabel})",
            lastErrorCode = snap.lastErrorCode,
            recoveryEvents = 0,
            isStreamActive = false,
            mmapVerificationMode = snap.mmapVerificationMode,
            nativeLoaded = true,
            isUsbRouted = routedIsUsb,
            hardwareSampleRate = snap.hardwareSampleRate,
            hardwareChannelCount = snap.hardwareChannelCount,
            hardwareFormat = snap.hardwareFormat,
            decoderOutputEncoding = snap.androidAudioEncoding,
            decoderChannelCount = 2,
            isSampleRateConverted = false,
            isDitherActive = false,
            isRawPcmRequested = rawRequested,
            isRawPcmActive = isRaw,
            rawPcmAuditReason = if (isRaw) "Warm Pre-Claimed: Linear Int PCM on ${snap.actualSharingLabel} path" else "Warm Pre-Claimed: AAudio ${snap.actualSharingLabel} ready",
            outputLatencyMs = snap.outputLatencyMs
        )
    }

    fun releaseWarmStream() {
        val stale = synchronized(warmNativeLock) {
            warmStreamKey = null
            warmNativeAAudio.also { warmNativeAAudio = null }
        }
        try { stale?.release() } catch (_: Exception) {}
    }

    private fun claimWarmAAudioIfMatches(key: WarmStreamKey, burstMultiplier: Int): NativeAAudioEngine? {
        val candidate: NativeAAudioEngine?
        val matched: Boolean
        synchronized(warmNativeLock) {
            candidate = warmNativeAAudio
            matched = candidate != null && warmStreamKey == key
            warmNativeAAudio = null
            warmStreamKey = null
        }
        if (candidate == null) return null
        if (matched && candidate.prepareForReuse(burstMultiplier)) {
            return candidate
        }
        try { candidate.release() } catch (_: Exception) {}
        return null
    }

    private fun parkWarmAAudioIfEligible(
        engine: NativeAAudioEngine,
        key: WarmStreamKey?,
        burstMultiplier: Int
    ): Boolean {
        if (key == null) return false
        val snap = engine.getTelemetry() ?: return false
        if (!snap.isStreamOpen || snap.isDisconnected) return false
        if (!engine.prepareForReuse(burstMultiplier)) return false
        synchronized(warmNativeLock) {
            val prev = warmNativeAAudio
            if (prev != null && prev !== engine) {
                try { prev.release() } catch (_: Exception) {}
            }
            warmNativeAAudio = engine
            warmStreamKey = key
        }
        return true
    }

    private fun applySoftwareFadeInInPlace(floats: FloatArray, sampleCount: Int, state: PlaybackPipelineState) {
        if (state.isDsdPassthroughActive) {
            state.pendingSoftwareFadeFrames = 0
            return
        }
        var rem = state.pendingSoftwareFadeFrames
        val tot = state.softwareFadeTotalFrames
        if (rem <= 0 || tot <= 0 || sampleCount <= 0) return
        val ch = state.actualSinkChannels.coerceIn(1, 2)
        val totalFrames = (sampleCount / ch).coerceAtLeast(1)
        val framesToFade = minOf(rem, totalFrames)
        for (f in 0 until framesToFade) {
            val progress = ((tot - rem + 1).toFloat() / tot.toFloat()).coerceIn(0f, 1f)
            val ramp = (0.5f * (1.0f - kotlin.math.cos(kotlin.math.PI * progress))).toFloat()
            val base = f * ch
            for (c in 0 until ch) {
                val idx = base + c
                if (idx < sampleCount && idx < floats.size) {
                    floats[idx] *= ramp
                }
            }
            rem--
        }
        state.pendingSoftwareFadeFrames = rem.coerceAtLeast(0)
    }

    @Volatile
    private var isPlaying = false

    @Volatile
    private var isPaused = false

    private val isPausedFlow = MutableStateFlow(false)

    @Volatile
    private var pendingSeekUs: Long? = null

    @Volatile
    private var currentDuckGain: Float = 1.0f

    @Volatile
    private var currentPositionUs = 0L

    @Volatile
    private var activePlaybackSpeed: Float = 1.0f

    @Volatile
    private var activePitchLock: Boolean = true

    private var totalDurationUs = 0L

    val stemProcessor = StemIsolationProcessor()

    /**
     * Start playing a track with guaranteed single playback session:
     * invalidates previous session ID, joins previous coroutine cleanup on IO thread,
     * and never fires stale completion/error callbacks when superseded or cancelled.
     */
    fun play(
        track: Track,
        dspProcessor: DspProcessor,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings = { StemSettings() },
        loopConfig: () -> LoopConfig? = { null },
        speedConfig: () -> SpeedConfig = { SpeedConfig() },
        latencyProfile: () -> LatencyProfile = { LatencyProfile.ULTRA_LOW },
        audiophileSettings: () -> AudiophileSettings = { AudiophileSettings() },
        isUnityVolume: () -> Boolean = { true },
        onLifecycleStateChanged: (PlaybackLifecycleState) -> Unit = {},
        onTelemetry: (StreamRuntimeTelemetry) -> Unit = {},
        onExternalSinkRemoved: () -> Unit = {},
        onError: (reason: String) -> Unit = {},
        onProgress: (positionMs: Long, durationMs: Long) -> Unit,
        onCompletion: () -> Unit,
        startPositionMs: Long = 0L,
        spectralObservatory: SpectralObservatoryEngine? = null,
        onProvideGaplessNextTrack: (() -> Track?)? = null,
        onGaplessTrackTransition: ((nextTrack: Track, durationMs: Long) -> Unit)? = null
    ) {
        val mySessionId = activeSessionId.incrementAndGet()
        val previousJob = playbackJob
        val initialSpeedSnap = speedConfig()
        activePlaybackSpeed = initialSpeedSnap.speed.coerceIn(0.5f, 2.0f)
        activePitchLock = initialSpeedSnap.pitchLock
        val safeStartUs = startPositionMs.coerceAtLeast(0L) * 1000L
        isPaused = false
        isPausedFlow.value = false
        isPlaying = false
        pendingSeekUs = if (safeStartUs > 0L) safeStartUs else null
        currentPositionUs = safeStartUs
        abortCurrentPlaybackWrites()
        onLifecycleStateChanged(PlaybackLifecycleState.SELECTED)

        playbackJob = decoderScope.launch {
            try {
                // Abort any blocking sink writes, then join previous cleanup BEFORE opening next hardware stream
                previousJob?.cancelAndJoin()
            } catch (_: CancellationException) {
            } catch (_: Exception) {}
            releaseCurrentAudioTrack()

            if (!isActive || activeSessionId.get() != mySessionId) {
                return@launch
            }

            emitLifecycleForSession(mySessionId, PlaybackLifecycleState.PREPARING, onLifecycleStateChanged)

            val sessionTelemetry = SessionTelemetryState(
                trackBitDepth = track.bitDepth,
                dspSettings = dspSettings,
                stemSettings = stemSettings,
                audiophileSettings = audiophileSettings,
                aurisSoundActive = { dspProcessor.isAurisSoundActiveOrRamping() },
                onTelemetry = onTelemetry
            )
            val resources = PlaybackSessionResources(sessionTelemetry)

            val decoderWakeLock = try {
                powerManager?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Auris:DecoderPlayback")?.apply {
                    setReferenceCounted(false)
                    acquire(6 * 3600 * 1000L)
                }
            } catch (_: Throwable) {
                null
            }
            val prevPriority = try {
                Process.getThreadPriority(Process.myTid())
            } catch (_: Throwable) {
                Process.THREAD_PRIORITY_DEFAULT
            }
            try {
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                } catch (_: Throwable) {}
                executePlaybackSession(
                    mySessionId = mySessionId,
                    track = track,
                    startPositionMs = startPositionMs,
                    dspProcessor = dspProcessor,
                    dspSettings = dspSettings,
                    stemSettings = stemSettings,
                    loopConfig = loopConfig,
                    speedConfig = speedConfig,
                    latencyProfile = latencyProfile,
                    audiophileSettings = audiophileSettings,
                    isUnityVolume = isUnityVolume,
                    onLifecycleStateChanged = onLifecycleStateChanged,
                    onTelemetry = onTelemetry,
                    onExternalSinkRemoved = onExternalSinkRemoved,
                    onError = onError,
                    onProgress = onProgress,
                    onCompletion = onCompletion,
                    spectralObservatory = spectralObservatory,
                    onProvideGaplessNextTrack = onProvideGaplessNextTrack,
                    onGaplessTrackTransition = onGaplessTrackTransition,
                    resources = resources,
                    sessionTelemetry = sessionTelemetry
                )
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                Log.e("AurisMediaDecoder", "Decoding error on track: ${track.title}", e)
                isPlaying = false
                if (activeSessionId.get() == mySessionId && isActive) {
                    emitLifecycleForSession(mySessionId, PlaybackLifecycleState.ERROR, onLifecycleStateChanged)
                    onTelemetry(StreamRuntimeTelemetry(streamState = "ERROR_EXCEPTION", lastErrorCode = -99))
                    onError(e.message ?: "Unable to decode ${track.format} stream")
                }
            } finally {
                try {
                    Process.setThreadPriority(prevPriority)
                } catch (_: Throwable) {}
                try {
                    if (decoderWakeLock?.isHeld == true) {
                        decoderWakeLock.release()
                    }
                } catch (_: Throwable) {}
                cleanupSessionResources(resources, dspProcessor)
            }
        }
    }

    private class PlaybackPipelineState(
        var track: Track,
        var totalDurationUs: Long,
        var sampleRate: Int,
        var channelCount: Int,
        var pcmEncoding: Int,
        var trueSourceBitDepth: Int,
        var requestHiResCodecOut: Boolean,
        var isSpeedCustom: Boolean
    ) {
        var actualSinkSampleRate: Int = sampleRate
        var actualSinkChannels: Int = 2
        var targetOutputEncoding: Int = pcmEncoding
        var burstFrames: Int = 0
        var activeTrack: AudioTrack? = null
        var activeNativeAAudio: NativeAAudioEngine? = null
        var activeUsbDacEngine: NativeUsbDacEngine? = null
        var usbKeepAliveTrack: UsbAudioFlingerKeepAlive? = null
        var usedAAudio: Boolean = false
        var usedUsbGeneric: Boolean = false
        var localRoutingListener: AudioRouting.OnRoutingChangedListener? = null
        var localDeviceCallback: AudioDeviceCallback? = null
        var localMixerListener: Any? = null

        var pcmTransferBuffer = ShortArray(32768)
        var floatTransferBuffer = FloatArray(32768)
        var rawByteTransferBuffer = ByteArray(65536)
        val resamplerState = FloatStereoSincResampler()
        val wsolaStretcher = WsolaTimeStretcher()
        val ditherRng = TpdfDitherRng()
        val preRolledFrames = ArrayDeque<PreRolledPcmFrame>()
        val primedBackupFrames = ArrayDeque<PreRolledPcmFrame>()

        var isEos: Boolean = false
        var inputEosSent: Boolean = false
        var pendingPreRollEos: Boolean = false
        var needsStreamRecovery: Boolean = false
        var prevUnderruns: Int = 0
        var lastTelemetryEmitMs: Long = System.currentTimeMillis()
        var curPreferredEncoding: Int = pcmEncoding
        var curRequestedSinkRate: Int = sampleRate
        var warmSignature: WarmStreamKey? = null
        var lastBurstMultiplier: Int = 2
        var softwareFadeTotalFrames: Int = 0
        var pendingSoftwareFadeFrames: Int = 0
        var andeSource: AndeTrackSource? = null
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        val andeReadBuffer = ByteArray(com.example.audio.nativeengine.NativeDecodeEngine.MAX_PACKET_BYTES)
        var decoderEngineLabel: String = "Android MediaCodec"
        var neonSimdActive: Boolean = false
        var isDsdSource: Boolean = false
        var isDsdPassthroughActive: Boolean = false
        var isDopActive: Boolean = false
        var isNativeDsdActive: Boolean = false
        var dsdSampleRateHz: Int = 0
        var dsdMultiplier: Int = 0
        var aaudioDsdSilenceMode: Int = NativeAAudioEngine.DSD_SILENCE_PCM
        var usbDsdStreamMode: Int = NativeUsbDacEngine.USB_STREAM_PCM
        var dsdSignalLabel: String = ""
        var dsdPlanReason: String = ""
        var lastDsdMode: DsdPlaybackMode = DsdPlaybackMode.AUTO
        val noiseShaper = AdaptiveNoiseShaper()
        var lastNoiseShapingMode: AdaptiveNoiseShapingMode = AdaptiveNoiseShapingMode.OFF
        var audioTrackFramesWritten: Long = 0L
        var lastSinkDelayPollMs: Long = 0L
        var cachedSinkQueueDelayMs: Long = 0L
        var lastReportedHeardPosMs: Long = 0L
        var pendingTransitionTrack: Track? = null
        var pendingTransitionDurMs: Long = 0L
        var pendingTransitionOutgoingDurMs: Long = 0L
        var pendingTransitionRemainingMs: Long = 0L
        var pendingTransitionLastElapsedMs: Long = 0L

        fun armSoftwareFadeIn(sampleRateHz: Int) {
            if (isDsdPassthroughActive) {
                softwareFadeTotalFrames = 0
                pendingSoftwareFadeFrames = 0
                return
            }
            val ramp = (sampleRateHz.coerceIn(8000, 768000) / 400).coerceIn(48, 512)
            softwareFadeTotalFrames = ramp
            pendingSoftwareFadeFrames = ramp
        }
    }

    private class PreloadedTrackPipeline(
        val trackId: Long,
        val uri: String,
        val filePath: String,
        val extractor: MediaExtractor?,
        val codec: MediaCodec?,
        val andeSource: AndeTrackSource?,
        val state: PlaybackPipelineState,
        val durationUs: Long
    )

    private fun disposePreloadedPipeline(p: PreloadedTrackPipeline?) {
        if (p == null) return
        try { p.andeSource?.close() } catch (_: Exception) {}
        try { p.codec?.stop() } catch (_: Exception) {}
        try { p.codec?.release() } catch (_: Exception) {}
        try { p.extractor?.release() } catch (_: Exception) {}
    }

    fun clearPreloadedTrack() {
        preloadJob?.cancel()
        preloadJob = null
        val stale = synchronized(preloadLock) {
            preloadedPipeline.also { preloadedPipeline = null }
        }
        disposePreloadedPipeline(stale)
    }

    private fun consumePreloadedPipelineIfReady(track: Track): PreloadedTrackPipeline? {
        synchronized(preloadLock) {
            val cur = preloadedPipeline ?: return null
            if (cur.trackId == track.id && cur.uri == track.uri && cur.filePath == track.filePath) {
                preloadedPipeline = null
                return cur
            }
            return null
        }
    }

    /**
     * Opens, configures MediaCodec, and pre-rolls the next track's initial PCM frames on IO
     * while the current track plays, eliminating transition stalls without allocating an audio sink.
     */
    fun preloadNextTrack(
        track: Track,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        speedConfig: () -> SpeedConfig,
        audiophileSettings: () -> AudiophileSettings,
        onPreloadReady: (Boolean) -> Unit = {}
    ) {
        if ((track.filePath.isBlank() && track.uri.isBlank()) ||
            track.filePath.startsWith("demo://") ||
            track.uri.startsWith("demo://")
        ) {
            clearPreloadedTrack()
            onPreloadReady(false)
            return
        }
        synchronized(preloadLock) {
            val existing = preloadedPipeline
            if (existing != null &&
                existing.trackId == track.id &&
                existing.uri == track.uri &&
                existing.filePath == track.filePath
            ) {
                onPreloadReady(true)
                return
            }
        }
        clearPreloadedTrack()
        preloadJob = decoderScope.launch {
            var ext: MediaExtractor? = null
            var cod: MediaCodec? = null
            var andeSrc: AndeTrackSource? = null
            try {
                val curDsp = dspSettings()
                val curStems = stemSettings()
                val curSettings = audiophileSettings()
                val isBypass = !curDsp.isMasterDspEnabled &&
                    !(curStems.isEnabled && curStems.modifiesPcm) &&
                    !curSettings.isAurisSoundEnabled
                val isWavTrack = track.format.equals("WAV", ignoreCase = true) ||
                    track.filePath.endsWith(".wav", ignoreCase = true)
                val allowFloatHint = isBypass && !isWavTrack && track.bitDepth >= 24 &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

                val andeOpened = AndeTrackSource.tryOpen(context, track, allowFloatHint)
                if (andeOpened != null && isActive) {
                    andeSrc = andeOpened.source
                    val holder = PlaybackSessionResources(
                        SessionTelemetryState(
                            trackBitDepth = track.bitDepth,
                            dspSettings = dspSettings,
                            stemSettings = stemSettings,
                            aurisSoundActive = { audiophileSettings().isAurisSoundEnabled },
                            onTelemetry = {}
                        )
                    ).apply { andeSource = andeOpened.source }
                    var preDurationUs = andeOpened.durationUs
                    val preState = prepareAndeAndPreRoll(
                        scope = this,
                        isSessionCancelled = { !isActive },
                        applyPendingSeek = false,
                        track = track,
                        opened = andeOpened,
                        allowFloatHint = allowFloatHint,
                        dspSettings = dspSettings,
                        stemSettings = stemSettings,
                        speedConfig = speedConfig,
                        audiophileSettings = audiophileSettings,
                        isUnityVolume = { true },
                        onDurationKnown = { durUs -> preDurationUs = durUs }
                    )
                    val readyPipeline = PreloadedTrackPipeline(
                        trackId = track.id,
                        uri = track.uri,
                        filePath = track.filePath,
                        extractor = null,
                        codec = null,
                        andeSource = holder.andeSource,
                        state = preState,
                        durationUs = preDurationUs
                    )
                    synchronized(preloadLock) {
                        disposePreloadedPipeline(preloadedPipeline)
                        preloadedPipeline = readyPipeline
                    }
                    onPreloadReady(true)
                    return@launch
                }

                val extractor = MediaExtractor()
                ext = extractor
                if (!openDataSource(extractor, track)) {
                    try { extractor.release() } catch (_: Exception) {}
                    onPreloadReady(false)
                    return@launch
                }
                var audioIdx = -1
                var audioFmt: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.startsWith("audio/")) {
                        audioIdx = i
                        audioFmt = fmt
                        break
                    }
                }
                if (audioIdx < 0 || audioFmt == null || !isActive) {
                    try { extractor.release() } catch (_: Exception) {}
                    onPreloadReady(false)
                    return@launch
                }
                extractor.selectTrack(audioIdx)
                val holder = PlaybackSessionResources(
                    SessionTelemetryState(
                        trackBitDepth = track.bitDepth,
                        dspSettings = dspSettings,
                        stemSettings = stemSettings,
                        aurisSoundActive = { audiophileSettings().isAurisSoundEnabled },
                        onTelemetry = {}
                    )
                )
                var preDurationUs = track.durationMs * 1000L
                val preState = prepareCodecAndPreRoll(
                    scope = this,
                    isSessionCancelled = { !isActive },
                    applyPendingSeek = false,
                    track = track,
                    extractor = extractor,
                    format = audioFmt,
                    dspSettings = dspSettings,
                    stemSettings = stemSettings,
                    speedConfig = speedConfig,
                    audiophileSettings = audiophileSettings,
                    resources = holder,
                    onDurationKnown = { durUs -> preDurationUs = durUs }
                )
                cod = holder.codec
                if (!isActive || cod == null) {
                    try { cod?.stop() } catch (_: Exception) {}
                    try { cod?.release() } catch (_: Exception) {}
                    try { extractor.release() } catch (_: Exception) {}
                    onPreloadReady(false)
                    return@launch
                }
                val readyPipeline = PreloadedTrackPipeline(
                    trackId = track.id,
                    uri = track.uri,
                    filePath = track.filePath,
                    extractor = extractor,
                    codec = cod,
                    andeSource = null,
                    state = preState,
                    durationUs = preDurationUs
                )
                synchronized(preloadLock) {
                    disposePreloadedPipeline(preloadedPipeline)
                    preloadedPipeline = readyPipeline
                }
                onPreloadReady(true)
            } catch (_: CancellationException) {
                try { andeSrc?.close() } catch (_: Exception) {}
                try { cod?.stop() } catch (_: Exception) {}
                try { cod?.release() } catch (_: Exception) {}
                try { ext?.release() } catch (_: Exception) {}
                onPreloadReady(false)
            } catch (t: Throwable) {
                Log.d("AurisMediaDecoder", "Next-track preload skipped for ${track.title}: ${t.message}")
                try { andeSrc?.close() } catch (_: Exception) {}
                try { cod?.stop() } catch (_: Exception) {}
                try { cod?.release() } catch (_: Exception) {}
                try { ext?.release() } catch (_: Exception) {}
                onPreloadReady(false)
            }
        }
    }

    private suspend fun CoroutineScope.executePlaybackSession(
        mySessionId: Long,
        track: Track,
        startPositionMs: Long,
        dspProcessor: DspProcessor,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        loopConfig: () -> LoopConfig?,
        speedConfig: () -> SpeedConfig,
        latencyProfile: () -> LatencyProfile,
        audiophileSettings: () -> AudiophileSettings,
        isUnityVolume: () -> Boolean,
        onLifecycleStateChanged: (PlaybackLifecycleState) -> Unit,
        onTelemetry: (StreamRuntimeTelemetry) -> Unit,
        onExternalSinkRemoved: () -> Unit,
        onError: (reason: String) -> Unit,
        onProgress: (positionMs: Long, durationMs: Long) -> Unit,
        onCompletion: () -> Unit,
        spectralObservatory: SpectralObservatoryEngine?,
        onProvideGaplessNextTrack: (() -> Track?)?,
        onGaplessTrackTransition: ((nextTrack: Track, durationMs: Long) -> Unit)?,
        resources: PlaybackSessionResources,
        sessionTelemetry: SessionTelemetryState
    ) {
        val consumedPreload = if (startPositionMs == 0L) consumePreloadedPipelineIfReady(track) else null
        val state: PlaybackPipelineState

        if (consumedPreload != null) {
            state = consumedPreload.state
            state.extractor = consumedPreload.extractor
            state.codec = consumedPreload.codec
            state.andeSource = consumedPreload.andeSource
            totalDurationUs = consumedPreload.durationUs
            resources.extractor = consumedPreload.extractor
            resources.codec = consumedPreload.codec
            resources.andeSource = consumedPreload.andeSource
            sessionTelemetry.decoderEngine = state.decoderEngineLabel
            sessionTelemetry.neonSimdActive = state.neonSimdActive
            sessionTelemetry.isDsdSource = state.isDsdSource
            sessionTelemetry.isDsdPassthroughActive = state.isDsdPassthroughActive
            sessionTelemetry.isDopActive = state.isDopActive
            sessionTelemetry.isNativeDsdActive = state.isNativeDsdActive
            sessionTelemetry.dsdSampleRateHz = state.dsdSampleRateHz
            sessionTelemetry.dsdMultiplier = state.dsdMultiplier
            sessionTelemetry.dsdSignalLabel = state.dsdSignalLabel
            sessionTelemetry.dsdPlanReason = state.dsdPlanReason
            val preSpeed = speedConfig()
            state.isSpeedCustom = abs(preSpeed.speed - 1.0f) > 0.005f || !preSpeed.pitchLock
            sessionTelemetry.preferredEncoding = state.curPreferredEncoding
            pendingSeekUs = null
        } else {
            val curDsp = dspSettings()
            val curStems = stemSettings()
            val curSettings = audiophileSettings()
            val isBypass = !curDsp.isMasterDspEnabled &&
                !(curStems.isEnabled && curStems.modifiesPcm) &&
                !dspProcessor.isAurisSoundActiveOrRamping() &&
                !curSettings.isAurisSoundEnabled
            val isWavTrack = track.format.equals("WAV", ignoreCase = true) ||
                track.filePath.endsWith(".wav", ignoreCase = true)
            val allowFloatHint = isBypass && !isWavTrack && track.bitDepth >= 24 &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

            val andeOpened = AndeTrackSource.tryOpen(context, track, allowFloatHint)
            if (andeOpened != null) {
                resources.andeSource = andeOpened.source
                state = prepareAndeAndPreRoll(
                    scope = this,
                    isSessionCancelled = { activeSessionId.get() != mySessionId },
                    applyPendingSeek = true,
                    track = track,
                    opened = andeOpened,
                    allowFloatHint = allowFloatHint,
                    dspSettings = dspSettings,
                    stemSettings = stemSettings,
                    speedConfig = speedConfig,
                    audiophileSettings = audiophileSettings,
                    isUnityVolume = isUnityVolume,
                    onDurationKnown = { durUs -> totalDurationUs = durUs }
                )
                sessionTelemetry.decoderEngine = state.decoderEngineLabel
                sessionTelemetry.neonSimdActive = state.neonSimdActive
                sessionTelemetry.preferredEncoding = state.curPreferredEncoding
                sessionTelemetry.isDsdSource = state.isDsdSource
                sessionTelemetry.isDsdPassthroughActive = state.isDsdPassthroughActive
                sessionTelemetry.isDopActive = state.isDopActive
                sessionTelemetry.isNativeDsdActive = state.isNativeDsdActive
                sessionTelemetry.dsdSampleRateHz = state.dsdSampleRateHz
                sessionTelemetry.dsdMultiplier = state.dsdMultiplier
                sessionTelemetry.dsdSignalLabel = state.dsdSignalLabel
                sessionTelemetry.dsdPlanReason = state.dsdPlanReason
            } else {
                val fallbackExtractor = MediaExtractor()
                resources.extractor = fallbackExtractor
                if (!openDataSource(fallbackExtractor, track)) {
                    Log.e("AurisMediaDecoder", "Cannot open audio data source: path=${track.filePath}, uri=${track.uri}")
                    if (activeSessionId.get() == mySessionId) {
                        emitLifecycleForSession(mySessionId, PlaybackLifecycleState.ERROR, onLifecycleStateChanged)
                        onTelemetry(StreamRuntimeTelemetry(streamState = "ERROR_INVALID_FILE", lastErrorCode = -1))
                        onError("Audio file unreadable or unavailable")
                    }
                    return
                }

                val selected = findAndSelectAudioTrack(
                    extractor = fallbackExtractor,
                    track = track,
                    mySessionId = mySessionId,
                    onLifecycleStateChanged = onLifecycleStateChanged,
                    onTelemetry = onTelemetry,
                    onError = onError
                ) ?: return
                val format = selected.second

                state = prepareCodecAndPreRoll(
                    scope = this,
                    isSessionCancelled = { activeSessionId.get() != mySessionId },
                    applyPendingSeek = true,
                    track = track,
                    extractor = fallbackExtractor,
                    format = format,
                    dspSettings = dspSettings,
                    stemSettings = stemSettings,
                    speedConfig = speedConfig,
                    audiophileSettings = audiophileSettings,
                    resources = resources,
                    onDurationKnown = { durUs -> totalDurationUs = durUs }
                )
                sessionTelemetry.decoderEngine = state.decoderEngineLabel
                sessionTelemetry.neonSimdActive = state.neonSimdActive
                sessionTelemetry.preferredEncoding = state.curPreferredEncoding
                if (resources.codec == null) return
            }
        }
        val bufferInfo = MediaCodec.BufferInfo()
        val maxRecoveryAttempts = 2
        var recoveryAttempts = 0

        while (isActive && !state.isEos && activeSessionId.get() == mySessionId) {
            emitLifecycleForSession(
                mySessionId,
                if (recoveryAttempts == 0) PlaybackLifecycleState.OPENING else PlaybackLifecycleState.RECOVERING,
                onLifecycleStateChanged
            )

            val activeProfile = latencyProfile()
            val openOk = openAndConfigureAttemptSink(
                mySessionId = mySessionId,
                activeProfile = activeProfile,
                state = state,
                dspProcessor = dspProcessor,
                dspSettings = dspSettings,
                stemSettings = stemSettings,
                audiophileSettings = audiophileSettings,
                isUnityVolume = isUnityVolume,
                onLifecycleStateChanged = onLifecycleStateChanged,
                onExternalSinkRemoved = onExternalSinkRemoved,
                onError = onError,
                resources = resources,
                sessionTelemetry = sessionTelemetry
            )
            if (!openOk) return

            emitLifecycleForSession(mySessionId, PlaybackLifecycleState.CONFIGURED, onLifecycleStateChanged)
            emitSessionTelemetry(mySessionId, sessionTelemetry, "CONFIGURED")

            primeSinkFromPreRoll(
                mySessionId = mySessionId,
                state = state,
                dspProcessor = dspProcessor,
                dspSettings = dspSettings,
                stemSettings = stemSettings,
                loopConfig = loopConfig,
                speedConfig = speedConfig,
                audiophileSettings = audiophileSettings
            )

            var sinkStartedVerified = false
            var startupRecoveryNeeded = false
            if (!isPaused && isActive && activeSessionId.get() == mySessionId) {
                emitLifecycleForSession(mySessionId, PlaybackLifecycleState.STARTING, onLifecycleStateChanged)
                emitSessionTelemetry(mySessionId, sessionTelemetry, "STARTING")

                if (state.usedUsbGeneric && state.activeUsbDacEngine != null) {
                    state.primedBackupFrames.clear()
                    val resumedOk = state.activeUsbDacEngine?.resume() == true
                    val uSnap = state.activeUsbDacEngine?.getTelemetry()
                    sinkStartedVerified = resumedOk && uSnap != null && uSnap.isDeviceOpen && uSnap.isStreaming && !uSnap.isDisconnected
                    if (!sinkStartedVerified) {
                        sessionTelemetry.lastErrorCode = uSnap?.lastLibusbError ?: -11
                        startupRecoveryNeeded = true
                    }
                } else if (state.usedAAudio && state.activeNativeAAudio != null) {
                    val natRef = state.activeNativeAAudio
                    val startedOk = natRef?.start() == true
                    if (!startedOk) {
                        val fallbackOutcome = handleAAudioStartFailureFallback(
                            scope = this,
                            mySessionId = mySessionId,
                            natRef = natRef,
                            activeProfile = activeProfile,
                            state = state,
                            dspProcessor = dspProcessor,
                            dspSettings = dspSettings,
                            stemSettings = stemSettings,
                            loopConfig = loopConfig,
                            speedConfig = speedConfig,
                            audiophileSettings = audiophileSettings,
                            isUnityVolume = isUnityVolume,
                            onExternalSinkRemoved = onExternalSinkRemoved,
                            resources = resources,
                            sessionTelemetry = sessionTelemetry
                        )
                        if (!fallbackOutcome.first) return
                        sinkStartedVerified = fallbackOutcome.second
                    } else {
                        state.primedBackupFrames.clear()
                        for (poll in 0 until 15) {
                            if (!isActive || activeSessionId.get() != mySessionId || isPaused) break
                            val natSnap = natRef?.getTelemetry()
                            if (natSnap != null) {
                                if (natSnap.isDisconnected || natSnap.streamStateCode == 13 || natSnap.lastErrorCode < 0) {
                                    sessionTelemetry.lastErrorCode = natSnap.lastErrorCode
                                    startupRecoveryNeeded = true
                                    break
                                }
                                if (natSnap.isStreamStarted && (natSnap.streamStateCode == 4 || natSnap.framesRead > 0L)) {
                                    sinkStartedVerified = true
                                    break
                                }
                            }
                            delay(10)
                        }
                        if (!sinkStartedVerified && !startupRecoveryNeeded) {
                            val natSnap = natRef?.getTelemetry()
                            sinkStartedVerified = natSnap != null &&
                                natSnap.isStreamOpen &&
                                !natSnap.isDisconnected &&
                                (natSnap.isStreamStarted || natSnap.streamStateCode == 3 || natSnap.streamStateCode == 4)
                        }
                    }
                } else if (state.activeTrack != null) {
                    state.primedBackupFrames.clear()
                    val atRef = state.activeTrack
                    try {
                        atRef?.play()
                        sinkStartedVerified = atRef?.state == AudioTrack.STATE_INITIALIZED &&
                            atRef.playState == AudioTrack.PLAYSTATE_PLAYING
                    } catch (_: Exception) {
                        sessionTelemetry.lastErrorCode = -10
                        startupRecoveryNeeded = true
                    }
                }
            }

            if (!isPaused && (startupRecoveryNeeded || !sinkStartedVerified)) {
                sessionTelemetry.recoveryEvents++
                Log.w("AurisMediaDecoder", "Sink verification failed before PLAYING; initiating recovery attempt=$recoveryAttempts")
                abortAttemptSinkResources(state, resources, sessionTelemetry)
                if (recoveryAttempts < maxRecoveryAttempts) {
                    recoveryAttempts++
                    emitLifecycleForSession(mySessionId, PlaybackLifecycleState.RECOVERING, onLifecycleStateChanged)
                    resetExtractorAndPipelineForRecovery(
                        dspProcessor = dspProcessor,
                        state = state,
                        clearPendingSeek = false,
                        dspSettings = dspSettings,
                        stemSettings = stemSettings,
                        speedConfig = speedConfig,
                        audiophileSettings = audiophileSettings,
                        isUnityVolume = isUnityVolume,
                        sessionTelemetry = sessionTelemetry
                    )
                    delay(80)
                    continue
                } else {
                    isPlaying = false
                    emitLifecycleForSession(mySessionId, PlaybackLifecycleState.ERROR, onLifecycleStateChanged)
                    onTelemetry(
                        StreamRuntimeTelemetry(
                            streamState = "ERROR_STARTUP_FAILED",
                            lastErrorCode = sessionTelemetry.lastErrorCode,
                            recoveryEvents = sessionTelemetry.recoveryEvents
                        )
                    )
                    onError("Audio hardware stream failed to enter PLAYING state")
                    return
                }
            }

            if (isPaused) {
                isPlaying = false
                emitLifecycleForSession(mySessionId, PlaybackLifecycleState.PAUSED, onLifecycleStateChanged)
                emitSessionTelemetry(mySessionId, sessionTelemetry, "PAUSED")
            } else {
                isPlaying = true
                emitLifecycleForSession(mySessionId, PlaybackLifecycleState.PLAYING, onLifecycleStateChanged)
                emitSessionTelemetry(mySessionId, sessionTelemetry, "STARTED")
            }

            state.prevUnderruns = when {
                state.usedUsbGeneric -> state.activeUsbDacEngine?.getTelemetry()?.underrunEvents?.toInt() ?: 0
                !state.usedAAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N ->
                    state.activeTrack?.underrunCount ?: 0
                else -> state.activeNativeAAudio?.getTelemetry()?.underrunCount ?: 0
            }
            state.lastTelemetryEmitMs = System.currentTimeMillis()
            state.needsStreamRecovery = false
            var wasPausedInLoop = isPaused

            val transportLabel = when {
                state.usedUsbGeneric -> "libusb Generic Driver"
                state.usedAAudio -> "AAudio"
                else -> "AudioTrack"
            }
            Log.i(
                "AurisMediaDecoder",
                "Playback verified & active ($transportLabel): ${track.title} (src=${state.sampleRate}Hz/${state.channelCount}ch/enc=${state.pcmEncoding} -> sink=${state.actualSinkSampleRate}Hz/${state.actualSinkChannels}ch/enc=${state.targetOutputEncoding})"
            )

            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            } catch (_: Throwable) {}

            while (isActive && !state.isEos && !state.needsStreamRecovery && activeSessionId.get() == mySessionId) {
                if (isPaused) {
                    if (!wasPausedInLoop) {
                        wasPausedInLoop = true
                        isPlaying = false
                        state.usbKeepAliveTrack?.pause()
                        emitLifecycleForSession(mySessionId, PlaybackLifecycleState.PAUSED, onLifecycleStateChanged)
                        emitSessionTelemetry(mySessionId, sessionTelemetry, "PAUSED")
                    }
                    isPausedFlow.first { !it || activeSessionId.get() != mySessionId || !isActive }
                    continue
                } else if (wasPausedInLoop) {
                    wasPausedInLoop = false
                    isPlaying = true
                    if (state.pendingTransitionTrack != null) {
                        state.pendingTransitionLastElapsedMs = android.os.SystemClock.elapsedRealtime()
                    }
                    state.usbKeepAliveTrack?.resume()
                    try {
                        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                    } catch (_: Throwable) {}
                    if (!state.usedAAudio && !state.usedUsbGeneric) {
                        state.armSoftwareFadeIn(state.actualSinkSampleRate)
                    }
                    emitLifecycleForSession(mySessionId, PlaybackLifecycleState.PLAYING, onLifecycleStateChanged)
                    emitSessionTelemetry(mySessionId, sessionTelemetry, "STARTED")
                }

                stepLivePlaybackIteration(
                    scope = this,
                    mySessionId = mySessionId,
                    bufferInfo = bufferInfo,
                    activeProfile = activeProfile,
                    state = state,
                    dspProcessor = dspProcessor,
                    dspSettings = dspSettings,
                    stemSettings = stemSettings,
                    loopConfig = loopConfig,
                    speedConfig = speedConfig,
                    audiophileSettings = audiophileSettings,
                    isUnityVolume = isUnityVolume,
                    onProgress = onProgress,
                    spectralObservatory = spectralObservatory,
                    resources = resources,
                    sessionTelemetry = sessionTelemetry,
                    onProvideGaplessNextTrack = onProvideGaplessNextTrack,
                    onGaplessTrackTransition = onGaplessTrackTransition,
                    onExternalSinkRemoved = onExternalSinkRemoved
                )
            }

            val isNaturalEosDrain = state.isEos && !state.needsStreamRecovery && activeSessionId.get() == mySessionId && isActive
            if (isNaturalEosDrain) {
                if (state.usedUsbGeneric && state.activeUsbDacEngine != null) {
                    try { state.activeUsbDacEngine?.drain(2500) } catch (_: Exception) {}
                } else if (state.usedAAudio && state.activeNativeAAudio != null) {
                    try { state.activeNativeAAudio?.drain(4500) } catch (_: Exception) {}
                    try { state.activeNativeAAudio?.stop() } catch (_: Exception) {}
                }
                drainAudioTrackAtEos(this, mySessionId, state)
            }

            teardownAttemptSink(state, resources, sessionTelemetry, isNaturalEosDrain)

            if (state.needsStreamRecovery && !state.isEos && activeSessionId.get() == mySessionId && isActive) {
                if (recoveryAttempts < maxRecoveryAttempts) {
                    recoveryAttempts++
                    emitLifecycleForSession(mySessionId, PlaybackLifecycleState.RECOVERING, onLifecycleStateChanged)
                    resetExtractorAndPipelineForRecovery(
                        dspProcessor = dspProcessor,
                        state = state,
                        clearPendingSeek = true,
                        dspSettings = dspSettings,
                        stemSettings = stemSettings,
                        speedConfig = speedConfig,
                        audiophileSettings = audiophileSettings,
                        isUnityVolume = isUnityVolume,
                        sessionTelemetry = sessionTelemetry
                    )
                    delay(80)
                    continue
                } else {
                    isPlaying = false
                    emitLifecycleForSession(mySessionId, PlaybackLifecycleState.ERROR, onLifecycleStateChanged)
                    onTelemetry(
                        StreamRuntimeTelemetry(
                            streamState = "ERROR_RECOVERY_EXHAUSTED",
                            lastErrorCode = sessionTelemetry.lastErrorCode,
                            recoveryEvents = sessionTelemetry.recoveryEvents
                        )
                    )
                    onError("Audio output stream interrupted (code ${sessionTelemetry.lastErrorCode})")
                    return
                }
            } else {
                break
            }
        }

        isPlaying = false
        if (activeSessionId.get() == mySessionId) {
            emitSessionTelemetry(mySessionId, sessionTelemetry, "STOPPED")
            if (isActive && state.isEos) {
                onCompletion()
            }
        }
    }

    private fun attachNativeAAudioSink(
        mySessionId: Long,
        nat: NativeAAudioEngine,
        deviceCallback: AudioDeviceCallback?
    ): Boolean {
        synchronized(trackLock) {
            if (activeSessionId.get() != mySessionId) return false
            nat.setDuckGain(currentDuckGain)
            nativeAAudio = nat
            aaudioDeviceCallback = deviceCallback
            return true
        }
    }

    private fun attachAudioTrackSink(
        mySessionId: Long,
        trackSink: AudioTrack,
        rListener: AudioRouting.OnRoutingChangedListener?
    ): Boolean {
        synchronized(trackLock) {
            if (activeSessionId.get() != mySessionId) return false
            trackSink.setVolume(currentDuckGain)
            audioTrack = trackSink
            routingListener = rListener
            return true
        }
    }

    private fun detachNativeAAudioRef(natRef: NativeAAudioEngine?) {
        synchronized(trackLock) {
            if (nativeAAudio === natRef) {
                nativeAAudio = null
            }
        }
    }

    private fun attachUsbDacSink(
        mySessionId: Long,
        usbEngine: NativeUsbDacEngine,
        keepAliveTrack: UsbAudioFlingerKeepAlive?
    ): Boolean {
        synchronized(trackLock) {
            if (activeSessionId.get() != mySessionId) return false
            usbEngine.setDuckGain(currentDuckGain)
            activeUsbDacEngineRef = usbEngine
            usbKeepAliveTrack = keepAliveTrack
            return true
        }
    }

    private fun detachSinkRefsFromLock(
        expectedTrack: AudioTrack?,
        expectedNative: NativeAAudioEngine?,
        expectedUsbGeneric: NativeUsbDacEngine? = null,
        expectedUsbKeepAlive: UsbAudioFlingerKeepAlive? = null
    ) {
        synchronized(trackLock) {
            if (audioTrack === expectedTrack) {
                audioTrack = null
                routingListener = null
            }
            if (nativeAAudio === expectedNative) {
                nativeAAudio = null
                aaudioDeviceCallback = null
            }
            if (expectedUsbGeneric != null && activeUsbDacEngineRef === expectedUsbGeneric) {
                activeUsbDacEngineRef = null
            }
            if (expectedUsbKeepAlive != null && usbKeepAliveTrack === expectedUsbKeepAlive) {
                usbKeepAliveTrack = null
            }
        }
    }

    private fun findAndSelectAudioTrack(
        extractor: MediaExtractor,
        track: Track,
        mySessionId: Long,
        onLifecycleStateChanged: (PlaybackLifecycleState) -> Unit,
        onTelemetry: (StreamRuntimeTelemetry) -> Unit,
        onError: (reason: String) -> Unit
    ): Pair<Int, MediaFormat>? {
        var audioTrackIndex = -1
        var format: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val trackFormat = extractor.getTrackFormat(i)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: ""
            if (mime.startsWith("audio/")) {
                audioTrackIndex = i
                format = trackFormat
                break
            }
        }
        if (audioTrackIndex < 0 || format == null) {
            Log.e("AurisMediaDecoder", "No valid audio track found in: ${track.title}")
            if (activeSessionId.get() == mySessionId) {
                emitLifecycleForSession(mySessionId, PlaybackLifecycleState.ERROR, onLifecycleStateChanged)
                onTelemetry(StreamRuntimeTelemetry(streamState = "ERROR_NO_AUDIO_TRACK", lastErrorCode = -2))
                onError("No decodable audio stream found")
            }
            return null
        }
        extractor.selectTrack(audioTrackIndex)
        return audioTrackIndex to format
    }

    private fun prepareAndeAndPreRoll(
        scope: CoroutineScope,
        isSessionCancelled: () -> Boolean,
        applyPendingSeek: Boolean,
        track: Track,
        opened: AndeOpenedSource,
        allowFloatHint: Boolean,
        dspSettings: () -> DspSettings = { DspSettings() },
        stemSettings: () -> StemSettings = { StemSettings() },
        speedConfig: () -> SpeedConfig,
        audiophileSettings: () -> AudiophileSettings,
        isUnityVolume: () -> Boolean = { true },
        initialDopOddMarker: Boolean = false,
        onDurationKnown: (Long) -> Unit = {}
    ): PlaybackPipelineState {
        val source = opened.source
        onDurationKnown(opened.durationUs)

        val engineSettings = audiophileSettings()
        val curDsp = dspSettings()
        val curStems = stemSettings()
        val initialSpeed = speedConfig()
        val isSpeedCustom = abs(initialSpeed.speed - 1.0f) > 0.0005f ||
            !initialSpeed.pitchLock ||
            engineSettings.isAurisSoundEnabled
        val targetDevice = resolvePreferredTargetDevice(engineSettings.routingPreference, engineSettings.outputEngine)
        val halNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val isUsbTarget = isUsbDevice(targetDevice)
        val isBtTarget = isBluetoothAudioDevice(targetDevice)
        val deviceRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            targetDevice?.sampleRates ?: intArrayOf()
        } else intArrayOf()
        val deviceEncs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            targetDevice?.encodings ?: intArrayOf()
        } else intArrayOf()

        var dsdPlan: DirectHalManager.DsdOutputPlan? = null
        if (source.isDsdSource) {
            val usbCaps = if (engineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB) {
                usbGenericDriverManager?.inspectCapabilitiesForConnectedDac()
            } else null
            val processingActive = curDsp.isMasterDspEnabled ||
                (curStems.isEnabled && curStems.modifiesPcm) ||
                engineSettings.isAurisSoundEnabled ||
                isSpeedCustom
            val softVolUnity = engineSettings.bypassAndroidVolume || isUnityVolume() ||
                (engineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB && engineSettings.isGenericUsbHardwareVolumeEnabled)
            val planned = DirectHalManager.planDsdOutput(
                dsdSampleRateHz = opened.dsdSampleRateHz,
                dsdMultiplier = opened.dsdMultiplier,
                preferredMode = engineSettings.dsdPlaybackMode,
                outputEngine = engineSettings.outputEngine,
                isProcessingActive = processingActive,
                isSoftwareVolumeUnity = softVolUnity,
                usbSupportsRawDsd = usbCaps?.supportsDsdOrRawData == true,
                usbRawDsdRatesHz = usbCaps?.rawDsdRatesHz?.toIntArray() ?: intArrayOf(),
                usbPcmRatesHz = usbCaps?.sampleRatesHz?.toIntArray() ?: intArrayOf(),
                usbMaxPcmBitDepth = usbCaps?.bitDepths?.maxOrNull() ?: 32,
                deviceEncodings = deviceEncs,
                deviceSampleRatesHz = deviceRates,
                isBluetoothRoute = isBtTarget,
                isUsbRoute = isUsbTarget || (engineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB),
                halNativeRateHz = halNativeRate,
                apiLevel = Build.VERSION.SDK_INT
            )
            dsdPlan = planned
            source.configureDsdOutput(
                dsdOutputMode = planned.andeDsdMode,
                targetPcmSampleRateHz = planned.targetSampleRateHz,
                initialDopOddMarker = initialDopOddMarker
            )
            source.setDsdNoiseShapingMode(noiseShapingModeToInt(engineSettings.adaptiveNoiseShapingMode))
        }

        if (applyPendingSeek) {
            pendingSeekUs?.let { seekUs ->
                currentPositionUs = source.seekUs(seekUs)
                pendingSeekUs = null
            }
        }

        var sampleRate = if (dsdPlan != null) source.currentSampleRate else opened.sampleRate
        var channelCount = opened.channelCount
        var pcmEncoding = if (dsdPlan != null) source.currentEncoding else opened.androidEncoding
        val preRolledFrames = ArrayDeque<PreRolledPcmFrame>()
        var preRollEos = false
        var preRollBytesAccum = 0L
        val preBuf = ByteArray(NativeDecodeEngine.MAX_PACKET_BYTES)

        for (attempt in 0 until 160) {
            if (!scope.isActive || isSessionCancelled()) break
            val n = source.readPacket(preBuf, waitMs = if (preRolledFrames.isEmpty()) 25 else 5)
            if (n == -1) {
                preRollEos = true
                break
            } else if (n == -2) {
                break
            } else if (n > 0) {
                sampleRate = source.currentSampleRate
                channelCount = source.currentChannelCount
                pcmEncoding = source.currentEncoding
                val copy = preBuf.copyOf(n)
                preRolledFrames.addLast(
                    PreRolledPcmFrame(
                        bytes = copy,
                        ptsUs = source.currentPtsUs,
                        flags = 0
                    )
                )
                preRollBytesAccum += n.toLong()
                val bps = if (pcmEncoding == NativeDecodeEngine.ENCODING_DSD) 4 else (encodingBitDepth(pcmEncoding) / 8).coerceIn(2, 4)
                val targetPreRollBytes = ((sampleRate.coerceIn(8000, 768000).toLong() *
                    channelCount.coerceIn(1, 8) * bps * 140L) / 1000L).coerceIn(8192L, 262144L)
                if (preRolledFrames.size >= 24 || (preRolledFrames.size >= 3 && preRollBytesAccum >= targetPreRollBytes)) {
                    break
                }
            }
        }

        if (opened.pathLabel == "ANDE NDK MediaCodec") {
            pcmEncoding = verifyDecodedPcmEncoding(
                reportedEncoding = pcmEncoding,
                sampleRate = sampleRate,
                channelCount = channelCount,
                frames = preRolledFrames.toList(),
                apiLevel = Build.VERSION.SDK_INT
            )
        }

        val trueSourceBitDepth = when {
            dsdPlan?.isPassthrough == true -> 1
            track.bitDepth > 0 -> track.bitDepth
            else -> encodingBitDepth(pcmEncoding)
        }

        val outputPlan = if (dsdPlan == null) {
            planOutputForEngine(
                engineSettings = engineSettings,
                targetDevice = targetDevice,
                sourceSampleRate = sampleRate,
                sourceBitDepth = trueSourceBitDepth,
                decodedEncoding = pcmEncoding,
                halNativeRate = halNativeRate
            )
        } else null

        val chosenEncoding = dsdPlan?.targetAndroidEncoding ?: outputPlan!!.androidEncoding
        val chosenRate = dsdPlan?.targetSampleRateHz ?: outputPlan!!.sampleRateHz

        return PlaybackPipelineState(
            track = track,
            totalDurationUs = opened.durationUs,
            sampleRate = sampleRate,
            channelCount = channelCount,
            pcmEncoding = pcmEncoding,
            trueSourceBitDepth = trueSourceBitDepth,
            requestHiResCodecOut = allowFloatHint,
            isSpeedCustom = isSpeedCustom
        ).apply {
            andeSource = source
            isDsdSource = source.isDsdSource
            dsdSampleRateHz = opened.dsdSampleRateHz
            dsdMultiplier = opened.dsdMultiplier
            lastDsdMode = engineSettings.dsdPlaybackMode
            lastNoiseShapingMode = engineSettings.adaptiveNoiseShapingMode
            if (dsdPlan != null) {
                isDsdPassthroughActive = dsdPlan.isPassthrough
                isDopActive = dsdPlan.isDop
                isNativeDsdActive = dsdPlan.isNativeDsd
                aaudioDsdSilenceMode = dsdPlan.aaudioSilenceMode
                usbDsdStreamMode = dsdPlan.usbStreamMode
                dsdSignalLabel = dsdPlan.signalLabel
                dsdPlanReason = dsdPlan.reason
                decoderEngineLabel = "${opened.pathLabel} (${dsdPlan.signalLabel})"
            } else {
                decoderEngineLabel = opened.pathLabel
            }
            neonSimdActive = opened.neonActive
            curPreferredEncoding = chosenEncoding
            curRequestedSinkRate = chosenRate
            targetOutputEncoding = chosenEncoding
            actualSinkSampleRate = chosenRate
            inputEosSent = preRollEos
            pendingPreRollEos = preRollEos
            this.preRolledFrames.addAll(preRolledFrames)
        }
    }

    private fun prepareCodecAndPreRoll(
        scope: CoroutineScope,
        isSessionCancelled: () -> Boolean,
        applyPendingSeek: Boolean,
        track: Track,
        extractor: MediaExtractor,
        format: MediaFormat,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        speedConfig: () -> SpeedConfig,
        audiophileSettings: () -> AudiophileSettings,
        resources: PlaybackSessionResources,
        onDurationKnown: (Long) -> Unit = {}
    ): PlaybackPipelineState {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: "audio/mp4a-latm"
        var sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
            format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        } else 44100
        var channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        } else 2
        val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) {
            format.getLong(MediaFormat.KEY_DURATION)
        } else (track.durationMs * 1000L)
        onDurationKnown(duration)

        val currentDsp = dspSettings()
        val currentStems = stemSettings()
        val engineSettings = audiophileSettings()
        val isProcessingBypassed = !currentDsp.isMasterDspEnabled &&
            !(currentStems.isEnabled && currentStems.modifiesPcm) &&
            !engineSettings.isAurisSoundEnabled
        val extractorPcmEncoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        val isAlreadyHiResPcm = extractorPcmEncoding == AudioFormat.ENCODING_PCM_FLOAT ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                (extractorPcmEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                    extractorPcmEncoding == AudioFormat.ENCODING_PCM_32BIT))

        val targetDevice = resolvePreferredTargetDevice(engineSettings.routingPreference, engineSettings.outputEngine)
        val isRawPcmMime = mime.equals("audio/raw", ignoreCase = true) ||
            mime.equals("audio/x-wav", ignoreCase = true)
        val requestHiResCodecOut = isProcessingBypassed &&
            !isRawPcmMime &&
            !isAlreadyHiResPcm &&
            track.bitDepth >= 24 &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

        val codec = openConfiguredAudioCodec(
            mime = mime,
            format = format,
            requestFloatOutput = requestHiResCodecOut,
            originalHasPcmKey = format.containsKey(MediaFormat.KEY_PCM_ENCODING),
            originalPcmEncoding = extractorPcmEncoding
        ).also { resources.codec = it }

        var pcmEncoding = try {
            val outFmt = codec.outputFormat
            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            }
            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            }
            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else extractorPcmEncoding
        } catch (_: Exception) {
            extractorPcmEncoding
        }

        if (applyPendingSeek) {
            pendingSeekUs?.let { seekUs ->
                extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                val realTimeUs = extractor.sampleTime
                currentPositionUs = if (realTimeUs >= 0L) realTimeUs else seekUs
                pendingSeekUs = null
            }
        }

        val bufferInfo = MediaCodec.BufferInfo()
        val preRolledFrames = ArrayDeque<PreRolledPcmFrame>()
        var preRollInputEos = false
        var preRollOutputEos = false
        var preRollBytesAccum = 0L
        for (attempt in 0 until 160) {
            if (!scope.isActive || isSessionCancelled()) break
            var didWork = false
            var fedCount = 0
            while (!preRollInputEos && fedCount < 4) {
                val waitUs = if (fedCount == 0 && preRolledFrames.isEmpty()) 2000L else 0L
                val inIdx = codec.dequeueInputBuffer(waitUs)
                if (inIdx < 0) break
                val inBuf = codec.getInputBuffer(inIdx) ?: break
                val readSz = extractor.readSampleData(inBuf, 0)
                if (readSz < 0) {
                    codec.queueInputBuffer(inIdx, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                    preRollInputEos = true
                } else {
                    codec.queueInputBuffer(inIdx, 0, readSz, extractor.sampleTime, 0)
                    extractor.advance()
                }
                fedCount++
                didWork = true
            }
            val outIdx = codec.dequeueOutputBuffer(bufferInfo, if (didWork) 500L else 2000L)
            if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val newFmt = codec.outputFormat
                if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    sampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                }
                if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    channelCount = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                if (newFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    pcmEncoding = newFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                }
            } else if (outIdx >= 0) {
                val outFmt = codec.outputFormat
                if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    sampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                }
                if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    channelCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                }
                val outBuf = codec.getOutputBuffer(outIdx)
                if (outBuf != null && bufferInfo.size > 0) {
                    outBuf.position(bufferInfo.offset)
                    outBuf.limit(bufferInfo.offset + bufferInfo.size)
                    val copy = ByteArray(bufferInfo.size)
                    outBuf.get(copy)
                    preRolledFrames.addLast(
                        PreRolledPcmFrame(
                            bytes = copy,
                            ptsUs = bufferInfo.presentationTimeUs,
                            flags = bufferInfo.flags
                        )
                    )
                    preRollBytesAccum += copy.size.toLong()
                }
                codec.releaseOutputBuffer(outIdx, false)
                if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    preRollOutputEos = true
                    break
                }
                val bps = (encodingBitDepth(pcmEncoding) / 8).coerceIn(2, 4)
                val targetPreRollBytes = ((sampleRate.coerceIn(8000, 768000).toLong() * channelCount.coerceIn(1, 8) * bps * 140L) / 1000L)
                    .coerceIn(8192L, 262144L)
                if (preRolledFrames.size >= 24 || (preRolledFrames.size >= 3 && preRollBytesAccum >= targetPreRollBytes)) {
                    break
                }
            }
        }

        pcmEncoding = verifyDecodedPcmEncoding(
            reportedEncoding = pcmEncoding,
            sampleRate = sampleRate,
            channelCount = channelCount,
            frames = preRolledFrames.toList(),
            apiLevel = Build.VERSION.SDK_INT
        )

        val halNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val isUsbTarget = isUsbDevice(targetDevice)
        val isBtTarget = isBluetoothAudioDevice(targetDevice)
        val trueSourceBitDepth = if (track.bitDepth > 0) track.bitDepth else encodingBitDepth(pcmEncoding)
        val deviceRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            targetDevice?.sampleRates ?: intArrayOf()
        } else intArrayOf()
        val deviceEncs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            targetDevice?.encodings ?: intArrayOf()
        } else intArrayOf()

        val outputPlan = planOutputForEngine(
            engineSettings = engineSettings,
            targetDevice = targetDevice,
            sourceSampleRate = sampleRate,
            sourceBitDepth = trueSourceBitDepth,
            decodedEncoding = pcmEncoding,
            halNativeRate = halNativeRate
        )

        val initialSpeed = speedConfig()
        val isSpeedCustom = abs(initialSpeed.speed - 1.0f) > 0.0005f ||
            !initialSpeed.pitchLock ||
            engineSettings.isAurisSoundEnabled

        return PlaybackPipelineState(
            track = track,
            totalDurationUs = duration,
            sampleRate = sampleRate,
            channelCount = channelCount,
            pcmEncoding = pcmEncoding,
            trueSourceBitDepth = trueSourceBitDepth,
            requestHiResCodecOut = requestHiResCodecOut,
            isSpeedCustom = isSpeedCustom
        ).apply {
            this.extractor = extractor
            this.codec = codec
            curPreferredEncoding = outputPlan.androidEncoding
            curRequestedSinkRate = outputPlan.sampleRateHz
            targetOutputEncoding = outputPlan.androidEncoding
            actualSinkSampleRate = outputPlan.sampleRateHz
            inputEosSent = preRollInputEos
            pendingPreRollEos = preRollOutputEos
            this.preRolledFrames.addAll(preRolledFrames)
        }
    }

    private fun openAndConfigureAttemptSink(
        mySessionId: Long,
        activeProfile: LatencyProfile,
        state: PlaybackPipelineState,
        dspProcessor: DspProcessor,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        audiophileSettings: () -> AudiophileSettings,
        isUnityVolume: () -> Boolean,
        onLifecycleStateChanged: (PlaybackLifecycleState) -> Unit,
        onExternalSinkRemoved: () -> Unit,
        onError: (reason: String) -> Unit,
        resources: PlaybackSessionResources,
        sessionTelemetry: SessionTelemetryState
    ): Boolean {
        val currentEngineSettings = audiophileSettings()

        state.activeTrack = null
        state.activeNativeAAudio = null
        state.activeUsbDacEngine = null
        state.usedAAudio = false
        state.usedUsbGeneric = false

        if (currentEngineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB) {
            val mgr = usbGenericDriverManager
            if (mgr == null) {
                emitLifecycleForSession(mySessionId, PlaybackLifecycleState.ERROR, onLifecycleStateChanged)
                onError("Generic USB driver manager unavailable.")
                return false
            }
            val usbStreamMode = state.usbDsdStreamMode
            val reqRate = if (state.isDsdPassthroughActive && state.isNativeDsdActive) {
                (state.dsdSampleRateHz / 32).coerceIn(8000, 768000)
            } else {
                state.curRequestedSinkRate.coerceIn(8000, 768000)
            }
            val srcBits = if (state.isDsdPassthroughActive) {
                if (state.isNativeDsdActive) 32 else encodingBitDepth(state.curPreferredEncoding).coerceIn(24, 32)
            } else {
                maxOf(
                    state.trueSourceBitDepth,
                    if (state.pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) maxOf(state.trueSourceBitDepth, 24)
                    else encodingBitDepth(state.pcmEncoding)
                ).coerceIn(16, 32)
            }
            val outcome = mgr.openAndStartSession(
                requestedSampleRate = reqRate,
                requestedChannels = state.channelCount.coerceIn(1, 2),
                requestedBits = srcBits,
                hardwareVolumeMode = currentEngineSettings.isGenericUsbHardwareVolumeEnabled,
                initialVolumeFraction = genericUsbHwVolumeFraction,
                streamMode = usbStreamMode,
                startPaused = true
            )
            when (outcome) {
                is UsbGenericDriverManager.OpenOutcome.PermissionNeeded -> {
                    mgr.requestUsbPermission(outcome.device)
                    emitLifecycleForSession(mySessionId, PlaybackLifecycleState.ERROR, onLifecycleStateChanged)
                    onError("Allow USB permission on the system prompt for ${outcome.device.productName ?: "USB DAC"}, then tap Play.")
                    return false
                }
                is UsbGenericDriverManager.OpenOutcome.Failed -> {
                    emitLifecycleForSession(mySessionId, PlaybackLifecycleState.ERROR, onLifecycleStateChanged)
                    onError(outcome.reason)
                    return false
                }
                is UsbGenericDriverManager.OpenOutcome.Success -> {
                    val session = outcome.session
                    val uTelemetry = session.telemetry
                    val subslotMatchOk = when {
                        state.isNativeDsdActive -> uTelemetry?.isRawDsdActive == true
                        state.isDopActive -> session.actualSampleRate == state.curRequestedSinkRate && session.actualSubslotBytes >= 3
                        else -> true
                    }
                    if (state.isDsdPassthroughActive && !subslotMatchOk) {
                        // Hardware endpoint declined requested DSD passthrough parameters -> safely reconfigure to +6 dB PCM Decimation
                        mgr.closeSessionIfMatches(session.engine)
                        reconfigureDsdStateToCalibratedPcm(
                            state = state,
                            sessionTelemetry = sessionTelemetry,
                            preferredMode = DsdPlaybackMode.PCM_DECIMATION,
                            noiseShapingMode = currentEngineSettings.adaptiveNoiseShapingMode,
                            reason = "USB DAC declined bit-exact ${state.dsdSignalLabel}; fell back to calibrated +6 dB PCM"
                        )
                        return openAndConfigureAttemptSink(
                            mySessionId = mySessionId,
                            activeProfile = activeProfile,
                            state = state,
                            dspProcessor = dspProcessor,
                            dspSettings = dspSettings,
                            stemSettings = stemSettings,
                            audiophileSettings = audiophileSettings,
                            isUnityVolume = isUnityVolume,
                            onLifecycleStateChanged = onLifecycleStateChanged,
                            onExternalSinkRemoved = onExternalSinkRemoved,
                            onError = onError,
                            resources = resources,
                            sessionTelemetry = sessionTelemetry
                        )
                    }

                    state.usedUsbGeneric = true
                    state.activeUsbDacEngine = session.engine
                    state.actualSinkSampleRate = session.actualSampleRate
                    state.actualSinkChannels = session.actualChannels.coerceIn(1, 2)
                    state.targetOutputEncoding = when {
                        state.isNativeDsdActive -> AudioFormat.ENCODING_PCM_32BIT
                        session.actualSubslotBytes == 4 -> 22
                        session.actualSubslotBytes == 3 -> 21
                        else -> AudioFormat.ENCODING_PCM_16BIT
                    }
                    state.burstFrames = (session.actualSampleRate / 1000).coerceAtLeast(48) * 4
                    state.curRequestedSinkRate = state.actualSinkSampleRate
                    state.curPreferredEncoding = state.targetOutputEncoding
                    state.warmSignature = null

                    sessionTelemetry.usedAAudio = false
                    sessionTelemetry.usedUsbGeneric = true
                    sessionTelemetry.activeNativeAAudio = null
                    sessionTelemetry.activeTrack = null
                    sessionTelemetry.activeUsbDacEngine = session.engine
                    sessionTelemetry.activeUsbGenericDeviceName =
                        session.device.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC"
                    resources.activeNativeAAudio = null
                    resources.activeTrack = null
                    resources.activeUsbDacEngine = session.engine
                    sessionTelemetry.sampleRate = state.sampleRate
                    sessionTelemetry.channelCount = state.channelCount
                    sessionTelemetry.pcmEncoding = state.pcmEncoding
                    sessionTelemetry.actualSinkSampleRate = state.actualSinkSampleRate
                    sessionTelemetry.actualSinkChannels = state.actualSinkChannels
                    sessionTelemetry.targetOutputEncoding = state.targetOutputEncoding
                    sessionTelemetry.burstFrames = state.burstFrames
                    sessionTelemetry.curPreferredEncoding = state.curPreferredEncoding
                    sessionTelemetry.preferredEncoding = state.targetOutputEncoding
                    sessionTelemetry.requestedSharingStr = "LIBUSB BIT-PERFECT"
                    sessionTelemetry.requestedPerfStr = "ISOCHRONOUS"
                    sessionTelemetry.isRawPcmRequested = currentEngineSettings.isRawPcmEnabled
                    sessionTelemetry.startedOnExternalSink = true

                    val keepAlive = createAndStartUsbAudioFlingerKeepAlive()
                    state.usbKeepAliveTrack = keepAlive
                    resources.usbKeepAliveTrack = keepAlive
                    state.resamplerState.reset()
                    state.wsolaStretcher.reset()
                    dspProcessor.updateFilters(dspSettings(), state.actualSinkSampleRate)
                    stemProcessor.reset()

                    val attached = attachUsbDacSink(mySessionId, session.engine, keepAlive)
                    if (!attached) {
                        releaseUsbKeepAliveTrack(keepAlive)
                        state.usbKeepAliveTrack = null
                        resources.usbKeepAliveTrack = null
                    }
                    return attached
                }
            }
        }

        val curTargetDevice = resolvePreferredTargetDevice(
            routingPref = currentEngineSettings.routingPreference,
            outputEngine = currentEngineSettings.outputEngine
        )
        val curIsUsbTarget = isUsbDevice(curTargetDevice)
        val curIsBtTarget = isBluetoothAudioDevice(curTargetDevice)
        val curIsWiredTarget = isWiredAnalogDevice(curTargetDevice)
        val curHalNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val curDeviceRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            curTargetDevice?.sampleRates ?: intArrayOf()
        } else intArrayOf()
        val curDeviceEncs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            curTargetDevice?.encodings ?: intArrayOf()
        } else intArrayOf()

        val curOutputPlan = if (state.isDsdSource) null else planOutputForEngine(
            engineSettings = currentEngineSettings,
            targetDevice = curTargetDevice,
            sourceSampleRate = state.sampleRate,
            sourceBitDepth = state.trueSourceBitDepth,
            decodedEncoding = state.pcmEncoding,
            halNativeRate = curHalNativeRate
        )
        if (curOutputPlan != null) {
            state.curPreferredEncoding = curOutputPlan.androidEncoding
            state.curRequestedSinkRate = curOutputPlan.sampleRateHz
        }

        val curCurDsp = dspSettings()
        val curCurStems = stemSettings()
        val nativeBurst = audioManager
            .getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
            ?.toIntOrNull()
            ?.takeIf { it > 0 } ?: activeProfile.frames
        val heavyDspActive = (curCurDsp.isMasterDspEnabled && (curCurDsp.convolution.isEnabled || curCurDsp.spatial.safEnabled)) ||
            (curCurStems.isEnabled && curCurStems.modifiesPcm) ||
            dspProcessor.isAurisSoundActiveOrRamping() ||
            currentEngineSettings.isAurisSoundEnabled
        val dmaPlan = DirectHalManager.computeAdaptiveDmaPlan(
            baseProfile = activeProfile,
            isAdaptiveEnabled = currentEngineSettings.isAdaptiveDmaBufferEnabled,
            outputEngine = currentEngineSettings.outputEngine,
            transferEngineMode = currentEngineSettings.transferEngineMode,
            isMmapExclusiveEnabled = currentEngineSettings.isMmapExclusiveEnabled,
            isUsbDevice = curIsUsbTarget,
            isBluetoothDevice = curIsBtTarget,
            isWiredAnalog = curIsWiredTarget,
            sampleRateHz = state.curRequestedSinkRate,
            bitDepth = curOutputPlan?.bitDepth ?: encodingBitDepth(state.curPreferredEncoding),
            isHeavyDspActive = heavyDspActive,
            nativeBurstFrames = nativeBurst,
            recentUnderruns = state.prevUnderruns
        )
        val requestedPerfStr = dmaPlan.requestedPerformanceModeLabel
        val aaudioMultiplier = dmaPlan.aaudioBurstMultiplier
        val audioTrackMultiplier = dmaPlan.audioTrackMultiplier

        val allowRawLowLatency = DirectHalManager.shouldRequestRawLowLatencyTrack(
            isRawPcmEnabled = currentEngineSettings.isRawPcmEnabled,
            isBluetoothDevice = curIsBtTarget,
            isUsbDevice = curIsUsbTarget,
            targetSampleRateHz = state.curRequestedSinkRate,
            halNativeRateHz = curHalNativeRate
        )
        val effectiveRequestedPerfStr = if (allowRawLowLatency) "LOW_LATENCY" else requestedPerfStr

        val curSupportedUsbBpAttrs = if (curIsUsbTarget &&
            curTargetDevice != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            try {
                audioManager.getSupportedMixerAttributes(curTargetDevice)
                    .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }
        val curHasBpConfigs = curSupportedUsbBpAttrs.isNotEmpty()
        val curAurisSoundActive = dspProcessor.isAurisSoundActiveOrRamping() || currentEngineSettings.isAurisSoundEnabled
        val curBypass = !curCurDsp.isMasterDspEnabled &&
            !(curCurStems.isEnabled && curCurStems.modifiesPcm) &&
            !curAurisSoundActive
        val curSoftVol = !currentEngineSettings.bypassAndroidVolume && !isUnityVolume()
        val curUsbBpEligible = curIsUsbTarget &&
            curTargetDevice != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            curHasBpConfigs &&
            currentEngineSettings.isBitPerfectEnabled &&
            curBypass &&
            !state.isSpeedCustom &&
            !curSoftVol

        val curUsbBpAttr = if (curUsbBpEligible && curTargetDevice != null) {
            findUsbBitPerfectMixerAttributes(audioManager, curTargetDevice, state.curRequestedSinkRate, state.curPreferredEncoding).also { found ->
                if (found == null) {
                    sessionTelemetry.usbMixerState.fallbackReason = "USB DAC BIT_PERFECT configs do not expose a stereo ${state.curRequestedSinkRate} Hz format; falling back to standard USB HAL."
                }
            }
        } else {
            if (curIsUsbTarget && Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && curHasBpConfigs) {
                sessionTelemetry.usbMixerState.fallbackReason = when {
                    !currentEngineSettings.isBitPerfectEnabled -> "Direct PCM / USB Bit-Perfect disabled in Settings."
                    curAurisSoundActive -> "Auris Sound modifies PCM; BIT_PERFECT bypassed."
                    curCurStems.isEnabled && curCurStems.modifiesPcm -> "4-Stem Source Separation modifies PCM; BIT_PERFECT bypassed."
                    curCurDsp.isMasterDspEnabled -> "In-app DSP / EQ modifies PCM; BIT_PERFECT bypassed."
                    state.isSpeedCustom -> "Playback speed / pitch processing active; BIT_PERFECT bypassed."
                    curSoftVol -> "Software volume attenuation active; set volume to 100% (0.0 dBFS) or enable Unity Bypass."
                    else -> null
                }
            }
            null
        }

        if (curIsUsbTarget && curTargetDevice != null && state.localMixerListener == null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            try {
                val mainHandler = Handler(Looper.getMainLooper())
                val listener = AudioManager.OnPreferredMixerAttributesChangedListener { _, device, mixerAttributes ->
                    if (activeSessionId.get() != mySessionId) return@OnPreferredMixerAttributesChangedListener
                    if (device.id == curTargetDevice.id) {
                        val isBp = mixerAttributes?.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                        val mixerState = sessionTelemetry.usbMixerState
                        mixerState.listenerBehavior = if (mixerAttributes == null) "DEFAULT" else if (isBp) "BIT_PERFECT" else "DEFAULT"
                        mixerState.listenerConfirmedBitPerfect = isBp
                        if (isBp) {
                            mixerState.frameworkPreferredBitPerfect = true
                            mixerState.fallbackReason = null
                        } else if (mixerState.requestedMixerBehavior == "BIT_PERFECT") {
                            mixerState.frameworkPreferredBitPerfect = false
                            mixerState.fallbackReason = "Android AudioPolicyManager switched mixer behavior back to DEFAULT."
                        }
                        emitSessionTelemetry(mySessionId, sessionTelemetry, if (isPaused) "PAUSED" else "STARTED")
                    }
                }
                audioManager.addOnPreferredMixerAttributesChangedListener({ r -> mainHandler.post(r) }, listener)
                state.localMixerListener = listener
                resources.localMixerListener = listener
            } catch (t: Throwable) {
                Log.w("AurisMediaDecoder", "Could not register OnPreferredMixerAttributesChangedListener: ${t.message}")
            }
        }

        // Sink fields already reset above before Generic Driver check

        val useDirectTransfer = currentEngineSettings.isTransferEngineEnabled &&
            currentEngineSettings.transferEngineMode == TransferEngineMode.DIRECT_HAL
        val tryNativeAAudio = currentEngineSettings.isTransferEngineEnabled &&
            currentEngineSettings.transferEngineMode != TransferEngineMode.STANDARD_PCM &&
            currentEngineSettings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE &&
            NativeAAudioEngine.isNativeLoaded() &&
            !(curIsUsbTarget && curUsbBpAttr != null)

        if (tryNativeAAudio) {
            val aaudioPerfMode = if (allowRawLowLatency) {
                NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY
            } else {
                dmaPlan.aaudioPerformanceModeInt
            }
            val targetDeviceId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                (curIsUsbTarget || currentEngineSettings.routingPreference != AudioRoutingPreference.AUTO)
            ) {
                curTargetDevice?.id ?: 0
            } else 0

            val wantMmapExclusive = currentEngineSettings.isMmapExclusiveEnabled && useDirectTransfer
            val rawPcmFlag = currentEngineSettings.isRawPcmEnabled && !curIsBtTarget
            val desiredWarmKey = WarmStreamKey(
                sampleRate = state.curRequestedSinkRate,
                channelCount = 2,
                androidEncoding = state.curPreferredEncoding,
                preferExclusive = wantMmapExclusive,
                perfMode = aaudioPerfMode,
                preferredDeviceId = targetDeviceId,
                isRawPcmEnabled = rawPcmFlag,
                halNativeRate = curHalNativeRate,
                dsdSilenceMode = state.aaudioDsdSilenceMode
            )

            val preClaimed = if (state.isDsdSource) null else claimWarmAAudioIfMatches(desiredWarmKey, aaudioMultiplier)
            val candidateNative = preClaimed ?: NativeAAudioEngine()
            val opened = if (preClaimed != null) {
                true
            } else {
                candidateNative.openStream(
                    sampleRate = desiredWarmKey.sampleRate,
                    channelCount = desiredWarmKey.channelCount,
                    androidEncoding = desiredWarmKey.androidEncoding,
                    preferExclusive = desiredWarmKey.preferExclusive,
                    forceMmap = desiredWarmKey.preferExclusive,
                    performanceMode = desiredWarmKey.perfMode,
                    burstMultiplier = aaudioMultiplier,
                    preferredDeviceId = desiredWarmKey.preferredDeviceId,
                    isRawPcmEnabled = desiredWarmKey.isRawPcmEnabled,
                    halNativeRate = desiredWarmKey.halNativeRate,
                    bypassProcessing = state.isDsdPassthroughActive || curBypass,
                    dsdSilenceMode = state.aaudioDsdSilenceMode
                )
            }
            if (opened) {
                val natSnap = candidateNative.getTelemetry()
                val wantsUsbHiResInt = curIsUsbTarget &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (state.curPreferredEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                        state.curPreferredEncoding == AudioFormat.ENCODING_PCM_32BIT)
                val downgradedSharedToFloat = wantsUsbHiResInt &&
                    natSnap != null &&
                    natSnap.actualSharingMode != NativeAAudioEngine.SHARING_MODE_EXCLUSIVE &&
                    natSnap.androidAudioEncoding == AudioFormat.ENCODING_PCM_FLOAT
                if (downgradedSharedToFloat) {
                    candidateNative.release()
                } else {
                    state.activeNativeAAudio = candidateNative
                    state.usedAAudio = true
                    state.warmSignature = desiredWarmKey
                    state.lastBurstMultiplier = aaudioMultiplier
                }
            } else {
                candidateNative.release()
            }
        }

        val requestedSharingStr = if (curIsUsbTarget && curUsbBpAttr != null) {
            "USB BIT-PERFECT (Requested via AudioMixerAttributes)"
        } else if (
            currentEngineSettings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE &&
            currentEngineSettings.isMmapExclusiveEnabled
        ) {
            if (state.usedAAudio) "EXCLUSIVE" else "EXCLUSIVE (Requested -> AudioTrack Backend)"
        } else {
            "SHARED"
        }

        if (state.usedAAudio && state.activeNativeAAudio != null) {
            val natSnap = state.activeNativeAAudio?.getTelemetry()
            state.actualSinkSampleRate = natSnap?.sampleRate?.takeIf { it > 0 } ?: state.curRequestedSinkRate
            state.actualSinkChannels = natSnap?.channelCount?.takeIf { it in 1..2 } ?: 2
            state.targetOutputEncoding = natSnap?.androidAudioEncoding ?: state.curPreferredEncoding
            state.burstFrames = natSnap?.framesPerBurst?.takeIf { it > 0 } ?: activeProfile.frames
        } else {
            val builtTrackResult = configureAudioTrackFallback(
                activeProfile = activeProfile,
                audioTrackMultiplier = audioTrackMultiplier,
                targetBufferFrames = dmaPlan.effectiveTargetFrames,
                requestedPerfModeOverride = dmaPlan.audioTrackPerformanceModeInt,
                curRequestedSinkRate = state.curRequestedSinkRate,
                curPreferredEncoding = state.curPreferredEncoding,
                curIsUsbTarget = curIsUsbTarget,
                curIsBtTarget = curIsBtTarget,
                curHalNativeRate = curHalNativeRate,
                isRawPcmEnabled = currentEngineSettings.isRawPcmEnabled,
                curHasBpConfigs = curHasBpConfigs,
                curUsbBpAttr = curUsbBpAttr,
                curTargetDevice = curTargetDevice,
                routingPreference = currentEngineSettings.routingPreference,
                sessionTelemetry = sessionTelemetry
            )
            state.activeTrack = builtTrackResult.audioTrack
            state.actualSinkSampleRate = builtTrackResult.sampleRate
            state.actualSinkChannels = builtTrackResult.audioTrack.channelCount.takeIf { it in 1..2 } ?: 2
            state.targetOutputEncoding = builtTrackResult.encoding
            state.burstFrames = audioManager
                .getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
                ?.toIntOrNull()
                ?.takeIf { it > 0 } ?: activeProfile.frames
            state.warmSignature = null
            state.audioTrackFramesWritten = 0L
            state.lastSinkDelayPollMs = 0L
            state.armSoftwareFadeIn(state.actualSinkSampleRate)
        }

        if (state.isDsdPassthroughActive) {
            val isDopEncValid = state.targetOutputEncoding == 21 ||
                state.targetOutputEncoding == 22 ||
                state.targetOutputEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                state.targetOutputEncoding == AudioFormat.ENCODING_PCM_32BIT
            val dsdSinkVerified = when {
                state.isNativeDsdActive -> state.targetOutputEncoding == NativeDecodeEngine.ENCODING_DSD &&
                    state.actualSinkSampleRate == state.curRequestedSinkRate
                state.isDopActive -> isDopEncValid &&
                    state.actualSinkSampleRate == state.curRequestedSinkRate &&
                    (!curIsUsbTarget || sessionTelemetry.appliedUsbMixerAttr != null ||
                        (state.usedAAudio && state.activeNativeAAudio?.getTelemetry()?.actualSharingMode == NativeAAudioEngine.SHARING_MODE_EXCLUSIVE))
                else -> true
            }
            if (!dsdSinkVerified) {
                Log.w("AurisMediaDecoder", "HAL/Mixer altered DoP or Native DSD stream parameters (sr=${state.actualSinkSampleRate}, enc=${state.targetOutputEncoding}); falling back to calibrated +6dB PCM")
                abortAttemptSinkResources(state, resources, sessionTelemetry)
                state.usedAAudio = false
                reconfigureDsdStateToCalibratedPcm(
                    state = state,
                    sessionTelemetry = sessionTelemetry,
                    preferredMode = DsdPlaybackMode.PCM_DECIMATION,
                    noiseShapingMode = currentEngineSettings.adaptiveNoiseShapingMode,
                    reason = "Android audio sink altered DoP/DSD bit-exact format; routed to calibrated +6 dB PCM"
                )
                return openAndConfigureAttemptSink(
                    mySessionId = mySessionId,
                    activeProfile = activeProfile,
                    state = state,
                    dspProcessor = dspProcessor,
                    dspSettings = dspSettings,
                    stemSettings = stemSettings,
                    audiophileSettings = audiophileSettings,
                    isUnityVolume = isUnityVolume,
                    onLifecycleStateChanged = onLifecycleStateChanged,
                    onExternalSinkRemoved = onExternalSinkRemoved,
                    onError = onError,
                    resources = resources,
                    sessionTelemetry = sessionTelemetry
                )
            }
        }

        sessionTelemetry.usedAAudio = state.usedAAudio
        sessionTelemetry.activeNativeAAudio = state.activeNativeAAudio
        sessionTelemetry.activeTrack = state.activeTrack
        resources.activeNativeAAudio = state.activeNativeAAudio
        resources.activeTrack = state.activeTrack
        sessionTelemetry.sampleRate = state.sampleRate
        sessionTelemetry.channelCount = state.channelCount
        sessionTelemetry.pcmEncoding = state.pcmEncoding
        sessionTelemetry.actualSinkSampleRate = state.actualSinkSampleRate
        sessionTelemetry.actualSinkChannels = state.actualSinkChannels
        sessionTelemetry.targetOutputEncoding = state.targetOutputEncoding
        sessionTelemetry.burstFrames = state.burstFrames
        sessionTelemetry.curPreferredEncoding = state.curPreferredEncoding
        sessionTelemetry.requestedSharingStr = requestedSharingStr
        sessionTelemetry.requestedPerfStr = effectiveRequestedPerfStr
        sessionTelemetry.isRawPcmRequested = currentEngineSettings.isRawPcmEnabled
        sessionTelemetry.startedOnExternalSink = isExternalAudioDevice(
            findCurrentSinkDevice(state.usedAAudio, state.activeNativeAAudio, state.activeTrack)
        )

        state.resamplerState.reset()
        state.wsolaStretcher.reset()
        dspProcessor.updateFilters(dspSettings(), state.actualSinkSampleRate)
        stemProcessor.reset()

        val curNat = state.activeNativeAAudio
        val curAt = state.activeTrack
        if (state.usedAAudio && curNat != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && state.localDeviceCallback == null) {
                val devCb = object : AudioDeviceCallback() {
                    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                        if (activeSessionId.get() != mySessionId) return
                        if (addedDevices.any { isExternalAudioDevice(it) }) {
                            sessionTelemetry.startedOnExternalSink = true
                        }
                        emitSessionTelemetry(mySessionId, sessionTelemetry, if (isPaused) "PAUSED" else "STARTED")
                    }

                    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                        if (activeSessionId.get() != mySessionId) return
                        val stillExternal = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                            .any { isExternalAudioDevice(it) }
                        if (sessionTelemetry.startedOnExternalSink && !stillExternal && removedDevices.any { isExternalAudioDevice(it) }) {
                            Log.w("AurisMediaDecoder", "External sink removed during AAudio session -> safety pause")
                            sessionTelemetry.recoveryEvents++
                            onExternalSinkRemoved()
                        }
                        emitSessionTelemetry(mySessionId, sessionTelemetry, if (isPaused) "PAUSED" else "STARTED")
                    }
                }
                state.localDeviceCallback = devCb
                resources.localDeviceCallback = devCb
                audioManager.registerAudioDeviceCallback(devCb, Handler(Looper.getMainLooper()))
            }
            if (!attachNativeAAudioSink(mySessionId, curNat, state.localDeviceCallback)) return false
        } else if (curAt != null) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                val rListener = AudioRouting.OnRoutingChangedListener { routing ->
                    if (activeSessionId.get() != mySessionId) return@OnRoutingChangedListener
                    val newDev = routing.routedDevice
                    val nowExternal = isExternalAudioDevice(newDev)
                    if (sessionTelemetry.startedOnExternalSink && !nowExternal && newDev?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                        Log.w("AurisMediaDecoder", "External sink removed -> routed to speaker; triggering safety pause")
                        sessionTelemetry.recoveryEvents++
                        onExternalSinkRemoved()
                    } else if (nowExternal) {
                        sessionTelemetry.startedOnExternalSink = true
                    }
                    emitSessionTelemetry(mySessionId, sessionTelemetry, if (isPaused) "PAUSED" else "STARTED")
                }
                state.localRoutingListener = rListener
                resources.localRoutingListener = rListener
                curAt.addOnRoutingChangedListener(rListener, Handler(Looper.getMainLooper()))
            }
            if (!attachAudioTrackSink(mySessionId, curAt, state.localRoutingListener)) return false
        }

        return true
    }

    private fun primeSinkFromPreRoll(
        mySessionId: Long,
        state: PlaybackPipelineState,
        dspProcessor: DspProcessor,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        loopConfig: () -> LoopConfig?,
        speedConfig: () -> SpeedConfig,
        audiophileSettings: () -> AudiophileSettings
    ) {
        var preRollPrimedBytes = 0
        val sinkPrimeBps = if (state.targetOutputEncoding == NativeDecodeEngine.ENCODING_DSD) {
            4
        } else {
            (encodingBitDepth(state.targetOutputEncoding) / 8).coerceIn(2, 4)
        }
        val sinkTargetPrimeBytes = ((state.actualSinkSampleRate.coerceIn(8000, 768000).toLong() * state.actualSinkChannels.coerceIn(1, 2) * sinkPrimeBps * 160L) / 1000L)
            .toInt()
            .coerceIn(8192, 131072)
        while (state.preRolledFrames.isNotEmpty() && preRollPrimedBytes < sinkTargetPrimeBytes && activeSessionId.get() == mySessionId) {
            val pre = state.preRolledFrames.removeFirst()
            state.primedBackupFrames.addLast(pre)
            val frameBuffer = java.nio.ByteBuffer.wrap(pre.bytes)
            val frameSize = pre.bytes.size
            if (frameSize > 0) {
                processAndWritePcmBuffer(
                    frameBuffer = frameBuffer,
                    frameOffset = 0,
                    frameSize = frameSize,
                    state = state,
                    dspProcessor = dspProcessor,
                    dspLive = dspSettings(),
                    stemsLive = stemSettings(),
                    liveSettings = audiophileSettings(),
                    curSpeed = speedConfig(),
                    activeLoop = loopConfig(),
                    allowDirectBypass = true,
                    spectralObservatory = null
                )
                preRollPrimedBytes += frameSize
                currentPositionUs = pre.ptsUs.coerceAtLeast(currentPositionUs)
            }
            if ((pre.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                state.pendingPreRollEos = true
            }
        }
    }

    private fun handleAAudioStartFailureFallback(
        scope: CoroutineScope,
        mySessionId: Long,
        natRef: NativeAAudioEngine?,
        activeProfile: LatencyProfile,
        state: PlaybackPipelineState,
        dspProcessor: DspProcessor,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        loopConfig: () -> LoopConfig?,
        speedConfig: () -> SpeedConfig,
        audiophileSettings: () -> AudiophileSettings,
        isUnityVolume: () -> Boolean,
        onExternalSinkRemoved: () -> Unit,
        resources: PlaybackSessionResources,
        sessionTelemetry: SessionTelemetryState
    ): Pair<Boolean, Boolean> {
        Log.w("AurisMediaDecoder", "AAudio start() failed; falling back to AudioTrack with primed replay")
        detachNativeAAudioRef(natRef)
        try { natRef?.release() } catch (_: Exception) {}
        state.activeNativeAAudio = null
        state.usedAAudio = false

        val currentEngineSettings = audiophileSettings()
        val curTargetDevice = resolvePreferredTargetDevice(currentEngineSettings.routingPreference, currentEngineSettings.outputEngine)
        val curIsUsbTarget = isUsbDevice(curTargetDevice)
        val curIsBtTarget = isBluetoothAudioDevice(curTargetDevice)
        val curIsWiredTarget = isWiredAnalogDevice(curTargetDevice)
        val curHalNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val curCurDsp = dspSettings()
        val curCurStems = stemSettings()
        val nativeBurst = audioManager
            .getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
            ?.toIntOrNull()
            ?.takeIf { it > 0 } ?: activeProfile.frames
        val heavyDspActive = (curCurDsp.isMasterDspEnabled && (curCurDsp.convolution.isEnabled || curCurDsp.spatial.safEnabled)) ||
            (curCurStems.isEnabled && curCurStems.modifiesPcm) ||
            dspProcessor.isAurisSoundActiveOrRamping() ||
            currentEngineSettings.isAurisSoundEnabled
        val fallbackDmaPlan = DirectHalManager.computeAdaptiveDmaPlan(
            baseProfile = activeProfile,
            isAdaptiveEnabled = currentEngineSettings.isAdaptiveDmaBufferEnabled,
            outputEngine = currentEngineSettings.outputEngine,
            transferEngineMode = currentEngineSettings.transferEngineMode,
            isMmapExclusiveEnabled = currentEngineSettings.isMmapExclusiveEnabled,
            isUsbDevice = curIsUsbTarget,
            isBluetoothDevice = curIsBtTarget,
            isWiredAnalog = curIsWiredTarget,
            sampleRateHz = state.curRequestedSinkRate,
            bitDepth = encodingBitDepth(state.curPreferredEncoding),
            isHeavyDspActive = heavyDspActive,
            nativeBurstFrames = nativeBurst,
            recentUnderruns = state.prevUnderruns
        )
        val curSupportedUsbBpAttrs = if (curIsUsbTarget &&
            curTargetDevice != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {
            try {
                audioManager.getSupportedMixerAttributes(curTargetDevice)
                    .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            } catch (_: Throwable) {
                emptyList()
            }
        } else {
            emptyList()
        }
        val curHasBpConfigs = curSupportedUsbBpAttrs.isNotEmpty()
        val curAurisSoundActive = dspProcessor.isAurisSoundActiveOrRamping() || currentEngineSettings.isAurisSoundEnabled
        val curBypass = !curCurDsp.isMasterDspEnabled &&
            !(curCurStems.isEnabled && curCurStems.modifiesPcm) &&
            !curAurisSoundActive
        val curSoftVol = !currentEngineSettings.bypassAndroidVolume && !isUnityVolume()
        val curUsbBpEligible = curIsUsbTarget &&
            curTargetDevice != null &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            curHasBpConfigs &&
            currentEngineSettings.isBitPerfectEnabled &&
            curBypass &&
            !state.isSpeedCustom &&
            !curSoftVol
        val curUsbBpAttr = if (curUsbBpEligible && curTargetDevice != null) {
            findUsbBitPerfectMixerAttributes(audioManager, curTargetDevice, state.curRequestedSinkRate, state.curPreferredEncoding)
        } else null

        val fallbackBuilt = configureAudioTrackFallback(
            activeProfile = activeProfile,
            audioTrackMultiplier = fallbackDmaPlan.audioTrackMultiplier,
            targetBufferFrames = fallbackDmaPlan.effectiveTargetFrames,
            requestedPerfModeOverride = fallbackDmaPlan.audioTrackPerformanceModeInt,
            curRequestedSinkRate = state.curRequestedSinkRate,
            curPreferredEncoding = state.curPreferredEncoding,
            curIsUsbTarget = curIsUsbTarget,
            curIsBtTarget = curIsBtTarget,
            curHalNativeRate = curHalNativeRate,
            isRawPcmEnabled = currentEngineSettings.isRawPcmEnabled,
            curHasBpConfigs = curHasBpConfigs,
            curUsbBpAttr = curUsbBpAttr,
            curTargetDevice = curTargetDevice,
            routingPreference = currentEngineSettings.routingPreference,
            sessionTelemetry = sessionTelemetry
        )
        val atFallback = fallbackBuilt.audioTrack
        state.activeTrack = atFallback
        state.actualSinkSampleRate = fallbackBuilt.sampleRate
        state.actualSinkChannels = atFallback.channelCount.takeIf { it in 1..2 } ?: 2
        state.targetOutputEncoding = fallbackBuilt.encoding
        state.warmSignature = null
        state.audioTrackFramesWritten = 0L
        state.lastSinkDelayPollMs = 0L
        state.armSoftwareFadeIn(state.actualSinkSampleRate)
        sessionTelemetry.usedAAudio = false
        sessionTelemetry.activeNativeAAudio = null
        sessionTelemetry.activeTrack = atFallback
        resources.activeNativeAAudio = null
        resources.activeTrack = atFallback
        sessionTelemetry.actualSinkSampleRate = state.actualSinkSampleRate
        sessionTelemetry.actualSinkChannels = state.actualSinkChannels
        sessionTelemetry.targetOutputEncoding = state.targetOutputEncoding
        state.resamplerState.reset()
        state.wsolaStretcher.reset()
        dspProcessor.updateFilters(dspSettings(), state.actualSinkSampleRate)
        stemProcessor.reset()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            val rListener = AudioRouting.OnRoutingChangedListener { routing ->
                if (activeSessionId.get() != mySessionId) return@OnRoutingChangedListener
                val newDev = routing.routedDevice
                val nowExternal = isExternalAudioDevice(newDev)
                if (sessionTelemetry.startedOnExternalSink && !nowExternal && newDev?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                    sessionTelemetry.recoveryEvents++
                    onExternalSinkRemoved()
                } else if (nowExternal) {
                    sessionTelemetry.startedOnExternalSink = true
                }
                emitSessionTelemetry(mySessionId, sessionTelemetry, if (isPaused) "PAUSED" else "STARTED")
            }
            state.localRoutingListener = rListener
            resources.localRoutingListener = rListener
            atFallback.addOnRoutingChangedListener(rListener, Handler(Looper.getMainLooper()))
        }
        if (!attachAudioTrackSink(mySessionId, atFallback, state.localRoutingListener)) {
            return false to false
        }

        val replayDsp = dspSettings()
        val replayStems = stemSettings()
        val replaySpeed = speedConfig()
        val replayLoop = loopConfig()
        val replaySettings = audiophileSettings()
        for (bk in state.primedBackupFrames) {
            if (!scope.isActive || activeSessionId.get() != mySessionId) break
            if (bk.bytes.isEmpty()) continue
            processAndWritePcmBuffer(
                frameBuffer = java.nio.ByteBuffer.wrap(bk.bytes),
                frameOffset = 0,
                frameSize = bk.bytes.size,
                state = state,
                dspProcessor = dspProcessor,
                dspLive = replayDsp,
                stemsLive = replayStems,
                liveSettings = replaySettings,
                curSpeed = replaySpeed,
                activeLoop = replayLoop,
                allowDirectBypass = false,
                spectralObservatory = null
            )
        }
        state.primedBackupFrames.clear()
        atFallback.play()
        val verified = atFallback.state == AudioTrack.STATE_INITIALIZED &&
            atFallback.playState == AudioTrack.PLAYSTATE_PLAYING
        return true to verified
    }

    private fun processAndWritePcmBuffer(
        frameBuffer: java.nio.ByteBuffer,
        frameOffset: Int,
        frameSize: Int,
        state: PlaybackPipelineState,
        dspProcessor: DspProcessor,
        dspLive: DspSettings,
        stemsLive: StemSettings,
        liveSettings: AudiophileSettings,
        curSpeed: SpeedConfig,
        activeLoop: LoopConfig?,
        allowDirectBypass: Boolean,
        spectralObservatory: SpectralObservatoryEngine?
    ): Int {
        frameBuffer.position(frameOffset)
        frameBuffer.limit(frameOffset + frameSize)

        if (state.isDsdPassthroughActive) {
            // Bit-exact DSD / DoP passthrough: strictly zero volume scaling, zero fade-in, zero float conversion, zero DSP/dither/resampling
            state.pendingSoftwareFadeFrames = 0
            val outBytes: ByteArray
            val outByteCount: Int
            if (state.pcmEncoding == state.targetOutputEncoding) {
                var scratch = state.rawByteTransferBuffer
                if (scratch.size < frameSize) {
                    scratch = ByteArray(frameSize * 2)
                    state.rawByteTransferBuffer = scratch
                }
                frameBuffer.get(scratch, 0, frameSize)
                outBytes = scratch
                outByteCount = frameSize
            } else if (state.isDopActive &&
                (state.pcmEncoding == 22 || state.pcmEncoding == AudioFormat.ENCODING_PCM_32BIT) &&
                (state.targetOutputEncoding == 21 || state.targetOutputEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED)
            ) {
                var scratch = state.rawByteTransferBuffer
                if (scratch.size < frameSize) {
                    scratch = ByteArray(frameSize * 2)
                    state.rawByteTransferBuffer = scratch
                }
                frameBuffer.get(scratch, 0, frameSize)
                val samples = frameSize / 4
                val packedLen = samples * 3
                for (i in 0 until samples) {
                    val s = i * 4
                    val d = i * 3
                    scratch[d] = scratch[s + 1]
                    scratch[d + 1] = scratch[s + 2]
                    scratch[d + 2] = scratch[s + 3]
                }
                outBytes = scratch
                outByteCount = packedLen
            } else if (state.isDopActive &&
                (state.pcmEncoding == 21 || state.pcmEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) &&
                (state.targetOutputEncoding == 22 || state.targetOutputEncoding == AudioFormat.ENCODING_PCM_32BIT)
            ) {
                var scratch = state.rawByteTransferBuffer
                if (scratch.size < frameSize) {
                    scratch = ByteArray(frameSize * 2)
                    state.rawByteTransferBuffer = scratch
                }
                frameBuffer.get(scratch, 0, frameSize)
                val widened = widenLinearIntegerPcmLe(scratch, frameSize, 24, 32)
                outBytes = widened
                outByteCount = widened.size
            } else {
                var scratch = state.rawByteTransferBuffer
                if (scratch.size < frameSize) {
                    scratch = ByteArray(frameSize * 2)
                    state.rawByteTransferBuffer = scratch
                }
                frameBuffer.get(scratch, 0, frameSize)
                outBytes = scratch
                outByteCount = frameSize
            }
            return when {
                state.usedUsbGeneric && state.activeUsbDacEngine != null ->
                    state.activeUsbDacEngine?.writeBytes(outBytes, 0, outByteCount) ?: -1
                state.usedAAudio && state.activeNativeAAudio != null ->
                    state.activeNativeAAudio?.writeBytes(outBytes, 0, outByteCount) ?: -1
                else -> {
                    val res = state.activeTrack?.write(outBytes, 0, outByteCount, AudioTrack.WRITE_BLOCKING) ?: -1
                    if (res > 0) {
                        val fb = (state.actualSinkChannels.coerceAtLeast(1) * bytesPerSampleForEncoding(state.targetOutputEncoding)).coerceAtLeast(1)
                        state.audioTrackFramesWritten += (res / fb).toLong()
                    }
                    res
                }
            }
        }

        val aurisSoundActive = dspProcessor.isAurisSoundActiveOrRamping() || liveSettings.isAurisSoundEnabled
        val bypassLive = !dspLive.isMasterDspEnabled &&
            !(stemsLive.isEnabled && stemsLive.modifiesPcm) &&
            !aurisSoundActive
        val pitchScale = if (aurisSoundActive) WsolaTimeStretcher.AURIS_SOUND_A432_PITCH_RATIO else 1.0f
        val speedActive = abs(curSpeed.speed - 1.0f) > 0.0005f ||
            !curSpeed.pitchLock ||
            abs(pitchScale - 1.0f) > 0.0005f
        val loopPreampActive = activeLoop != null && activeLoop.isActive && abs(activeLoop.preampDb) > 0.01f
        val rawOrDirectRequested = liveSettings.isBitPerfectEnabled || liveSettings.isRawPcmEnabled
        val needsSoftwareFadeIn = !state.usedAAudio && !state.usedUsbGeneric && state.pendingSoftwareFadeFrames > 0
        val effectiveAllowDirectBypass = allowDirectBypass && !needsSoftwareFadeIn

        val isExactUnmodifiedMatch = effectiveAllowDirectBypass &&
            bypassLive &&
            !speedActive &&
            !loopPreampActive &&
            rawOrDirectRequested &&
            state.actualSinkSampleRate == state.sampleRate &&
            state.pcmEncoding == state.targetOutputEncoding &&
            state.channelCount == state.actualSinkChannels &&
            state.targetOutputEncoding != AudioFormat.ENCODING_PCM_FLOAT

        val isRawIntZeroExtendMatch = effectiveAllowDirectBypass &&
            liveSettings.isRawPcmEnabled &&
            bypassLive &&
            !speedActive &&
            !loopPreampActive &&
            state.actualSinkSampleRate == state.sampleRate &&
            state.channelCount == state.actualSinkChannels &&
            isLinearPcmOrGenericInt(state.pcmEncoding, state.usedUsbGeneric) &&
            isLinearPcmOrGenericInt(state.targetOutputEncoding, state.usedUsbGeneric) &&
            encodingBitDepth(state.pcmEncoding) < encodingBitDepth(state.targetOutputEncoding)

        val isHighResBypassMatch = effectiveAllowDirectBypass &&
            bypassLive &&
            !speedActive &&
            !loopPreampActive &&
            rawOrDirectRequested &&
            state.actualSinkSampleRate == state.sampleRate &&
            (state.pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT ||
                state.pcmEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                state.pcmEncoding == 21 ||
                ((state.usedUsbGeneric || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) &&
                    (state.pcmEncoding == AudioFormat.ENCODING_PCM_32BIT || state.pcmEncoding == 22))) &&
            state.targetOutputEncoding != AudioFormat.ENCODING_PCM_16BIT &&
            encodingBitDepth(state.pcmEncoding) <= encodingBitDepth(state.targetOutputEncoding)

        val allowSpectralPush = state.pcmEncoding != NativeDecodeEngine.ENCODING_DSD && !state.isDsdPassthroughActive
        if (isExactUnmodifiedMatch || isRawIntZeroExtendMatch || isHighResBypassMatch) {
            if (allowSpectralPush) {
                spectralObservatory?.pushRawByteBuffer(
                    point = SpectralSourcePoint.PRE_DSP,
                    buffer = frameBuffer,
                    offsetBytes = frameOffset,
                    byteCount = frameSize,
                    encoding = state.pcmEncoding,
                    sampleRateHz = state.sampleRate,
                    channels = state.channelCount
                )
                spectralObservatory?.pushRawByteBuffer(
                    point = SpectralSourcePoint.POST_DSP,
                    buffer = frameBuffer,
                    offsetBytes = frameOffset,
                    byteCount = frameSize,
                    encoding = state.pcmEncoding,
                    sampleRateHz = state.sampleRate,
                    channels = state.channelCount
                )
            }
            return writeHighResBypassBuffer(
                outputBuffer = frameBuffer,
                byteCount = frameSize,
                srcEncoding = state.pcmEncoding,
                dstEncoding = state.targetOutputEncoding,
                srcChannels = state.channelCount,
                dstChannels = state.actualSinkChannels,
                sinkSampleRate = state.actualSinkSampleRate,
                usedAAudio = state.usedAAudio,
                nativeEngine = state.activeNativeAAudio,
                audioTrack = state.activeTrack,
                usedUsbGeneric = state.usedUsbGeneric,
                usbDacEngine = state.activeUsbDacEngine,
                floatScratch = state.floatTransferBuffer,
                byteScratch = state.rawByteTransferBuffer,
                onGrowFloatScratch = { state.floatTransferBuffer = it },
                onGrowByteScratch = { state.rawByteTransferBuffer = it },
                spectralObservatory = if (allowSpectralPush) spectralObservatory else null,
                onAudioTrackFramesWritten = { frames -> state.audioTrackFramesWritten += frames }
            )
        }

        val decodedFloatsCount = decodeBufferToNormalizedFloats(
            frameBuffer = frameBuffer,
            frameSize = frameSize,
            pcmEncoding = state.pcmEncoding,
            floatScratch = state.floatTransferBuffer,
            byteScratch = state.rawByteTransferBuffer,
            onGrowFloatScratch = { state.floatTransferBuffer = it },
            onGrowByteScratch = { state.rawByteTransferBuffer = it }
        )

        val stereoFloatsRaw: FloatArray
        val stereoFloatCountRaw: Int
        if (state.channelCount == 2) {
            stereoFloatsRaw = state.floatTransferBuffer
            stereoFloatCountRaw = decodedFloatsCount
        } else {
            val downmixed = downmixFloatToStereo(state.floatTransferBuffer, decodedFloatsCount, state.channelCount)
            stereoFloatsRaw = downmixed
            stereoFloatCountRaw = downmixed.size
        }

        val (stereoFloats, stereoFloatCount) = if (state.actualSinkSampleRate != state.sampleRate && state.sampleRate > 0) {
            val resampled = state.resamplerState.resampleStereoFloats(
                input = stereoFloatsRaw,
                inputSize = stereoFloatCountRaw,
                srcRate = state.sampleRate,
                dstRate = state.actualSinkSampleRate
            )
            resampled to resampled.size
        } else {
            stereoFloatsRaw to stereoFloatCountRaw
        }

        val (timedFloats, timedFloatCount) = if (speedActive) {
            val stretched = state.wsolaStretcher.processStereoFloats(
                input = stereoFloats,
                sampleCount = stereoFloatCount,
                sampleRateHz = state.actualSinkSampleRate,
                speed = curSpeed.speed,
                pitchLock = curSpeed.pitchLock,
                pitchScale = pitchScale
            )
            stretched to stretched.size
        } else {
            if (allowDirectBypass) state.wsolaStretcher.reset()
            stereoFloats to stereoFloatCount
        }

        if (timedFloatCount < 2) return 0

        spectralObservatory?.pushInterleavedFloats(
            point = SpectralSourcePoint.PRE_DSP,
            interleaved = timedFloats,
            sampleCount = timedFloatCount,
            sampleRateHz = state.actualSinkSampleRate,
            bitDepth = encodingBitDepth(state.pcmEncoding),
            channels = 2
        )

        if (loopPreampActive && activeLoop != null) {
            val gainLin = 10.0.pow(activeLoop.preampDb.toDouble() / 20.0).toFloat()
            applyLinearGainInPlace(timedFloats, timedFloatCount, gainLin)
        }

        if (stemsLive.isEnabled && stemsLive.modifiesPcm) {
            stemProcessor.processStereoFloats(timedFloats, timedFloatCount, stemsLive, state.actualSinkSampleRate)
        }

        dspProcessor.processStereoFloats(timedFloats, timedFloatCount, dspLive)
        if (!dspLive.isMasterDspEnabled && loopPreampActive) {
            dspProcessor.applyStandAloneAntiClipping(timedFloats, timedFloatCount, state.actualSinkSampleRate)
        }

        spectralObservatory?.pushInterleavedFloats(
            point = SpectralSourcePoint.POST_DSP,
            interleaved = timedFloats,
            sampleCount = timedFloatCount,
            sampleRateHz = state.actualSinkSampleRate,
            bitDepth = if (dspLive.isMasterDspEnabled || dspProcessor.isAurisSoundActiveOrRamping()) 32 else encodingBitDepth(state.pcmEncoding),
            channels = 2
        )

        val (sinkFloats, sinkFloatCount) = if (state.actualSinkChannels == 1) {
            val mono = downmixFloatToMono(timedFloats, timedFloatCount, 2)
            mono to mono.size
        } else {
            timedFloats to timedFloatCount
        }

        if (needsSoftwareFadeIn) {
            applySoftwareFadeInInPlace(sinkFloats, sinkFloatCount, state)
        }

        val needsTpdfDither = (state.actualSinkSampleRate != state.sampleRate) ||
            !bypassLive ||
            speedActive ||
            loopPreampActive ||
            maxOf(state.track.bitDepth, encodingBitDepth(state.pcmEncoding)) > encodingBitDepth(state.targetOutputEncoding)

        return writeFloatsToSink(
            floats = sinkFloats,
            sampleCount = sinkFloatCount,
            dstEncoding = state.targetOutputEncoding,
            applyTpdfDither = needsTpdfDither,
            noiseShapingMode = liveSettings.adaptiveNoiseShapingMode,
            noiseShaper = state.noiseShaper,
            ditherRng = state.ditherRng,
            usedAAudio = state.usedAAudio,
            nativeEngine = state.activeNativeAAudio,
            audioTrack = state.activeTrack,
            usedUsbGeneric = state.usedUsbGeneric,
            usbDacEngine = state.activeUsbDacEngine,
            shortScratch = state.pcmTransferBuffer,
            byteScratch = state.rawByteTransferBuffer,
            onGrowShortScratch = { state.pcmTransferBuffer = it },
            onGrowByteScratch = { state.rawByteTransferBuffer = it },
            spectralObservatory = spectralObservatory,
            sinkSampleRate = state.actualSinkSampleRate,
            sinkChannels = state.actualSinkChannels,
            onAudioTrackFramesWritten = { frames -> state.audioTrackFramesWritten += frames }
        )
    }

    private fun stepLivePlaybackIteration(
        scope: CoroutineScope,
        mySessionId: Long,
        bufferInfo: MediaCodec.BufferInfo,
        activeProfile: LatencyProfile,
        state: PlaybackPipelineState,
        dspProcessor: DspProcessor,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        loopConfig: () -> LoopConfig?,
        speedConfig: () -> SpeedConfig,
        audiophileSettings: () -> AudiophileSettings,
        isUnityVolume: () -> Boolean,
        onProgress: (positionMs: Long, durationMs: Long) -> Unit,
        spectralObservatory: SpectralObservatoryEngine?,
        resources: PlaybackSessionResources,
        sessionTelemetry: SessionTelemetryState,
        onProvideGaplessNextTrack: (() -> Track?)?,
        onGaplessTrackTransition: ((nextTrack: Track, durationMs: Long) -> Unit)?,
        onExternalSinkRemoved: () -> Unit = {}
    ) {
        if (state.usedUsbGeneric) {
            val uHealth = state.activeUsbDacEngine?.getTelemetry()
            if (uHealth == null || uHealth.isDisconnected || !uHealth.isDeviceOpen) {
                Log.w("AurisMediaDecoder", "USB Generic Driver DAC disconnected or closed during playback -> stopping safely")
                usbGenericDriverManager?.closeSessionIfMatches(state.activeUsbDacEngine)
                val keepAliveRef = state.usbKeepAliveTrack
                detachSinkRefsFromLock(null, null, state.activeUsbDacEngine, keepAliveRef)
                releaseUsbKeepAliveTrack(keepAliveRef)
                state.usedUsbGeneric = false
                state.activeUsbDacEngine = null
                state.usbKeepAliveTrack = null
                sessionTelemetry.activeUsbDacEngine = null
                resources.activeUsbDacEngine = null
                resources.usbKeepAliveTrack = null
                onExternalSinkRemoved()
                return
            }
        } else if (state.usedAAudio) {
            val natHealth = state.activeNativeAAudio?.getTelemetry()
            if (natHealth != null && (natHealth.isDisconnected || natHealth.streamStateCode == 13 || natHealth.lastErrorCode < 0)) {
                sessionTelemetry.lastErrorCode = natHealth.lastErrorCode
                sessionTelemetry.recoveryEvents++
                state.needsStreamRecovery = true
                return
            }
        }

        val liveSettingsSync = audiophileSettings()
        if (liveSettingsSync.adaptiveNoiseShapingMode != state.lastNoiseShapingMode) {
            state.lastNoiseShapingMode = liveSettingsSync.adaptiveNoiseShapingMode
            state.noiseShaper.reset()
            if (state.isDsdSource) {
                state.andeSource?.setDsdNoiseShapingMode(noiseShapingModeToInt(liveSettingsSync.adaptiveNoiseShapingMode))
            }
            emitSessionTelemetry(mySessionId, sessionTelemetry, if (isPaused) "PAUSED" else "STARTED")
        }

        if (state.isDsdSource) {
            val andeSrcNow = state.andeSource
            val liveSettingsNow = liveSettingsSync
            val liveDspNow = dspSettings()
            val liveStemsNow = stemSettings()
            val liveSpeedNow = speedConfig()
            val liveProcessingActive = liveDspNow.isMasterDspEnabled ||
                (liveStemsNow.isEnabled && liveStemsNow.modifiesPcm) ||
                dspProcessor.isAurisSoundActiveOrRamping() ||
                liveSettingsNow.isAurisSoundEnabled ||
                abs(liveSpeedNow.speed - 1.0f) > 0.005f ||
                !liveSpeedNow.pitchLock
            val liveSoftVolUnity = liveSettingsNow.bypassAndroidVolume || isUnityVolume() ||
                (liveSettingsNow.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB && liveSettingsNow.isGenericUsbHardwareVolumeEnabled)
            val modeChanged = liveSettingsNow.dsdPlaybackMode != state.lastDsdMode
            val shouldPassthroughBreak = state.isDsdPassthroughActive &&
                (liveProcessingActive || !liveSoftVolUnity || liveSettingsNow.dsdPlaybackMode == DsdPlaybackMode.PCM_DECIMATION)
            val canUpgradeBackToPassthrough = !state.isDsdPassthroughActive &&
                !liveProcessingActive &&
                liveSoftVolUnity &&
                liveSettingsNow.dsdPlaybackMode != DsdPlaybackMode.PCM_DECIMATION &&
                (modeChanged || state.lastDsdMode != DsdPlaybackMode.PCM_DECIMATION)
            if (andeSrcNow != null && (modeChanged || shouldPassthroughBreak || canUpgradeBackToPassthrough)) {
                state.needsStreamRecovery = true
                return
            }
        }

        val andeSrc = state.andeSource
        val extractor = state.extractor
        val codec = state.codec

        pendingSeekUs?.let { seekUs ->
            state.pendingTransitionTrack = null
            if (andeSrc != null) {
                currentPositionUs = andeSrc.seekUs(seekUs)
            } else {
                extractor?.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec?.flush()
                val realTimeUs = extractor?.sampleTime ?: -1L
                currentPositionUs = if (realTimeUs >= 0L) realTimeUs else seekUs
            }
            state.resamplerState.reset()
            state.wsolaStretcher.reset()
            state.noiseShaper.reset()
            dspProcessor.reset()
            stemProcessor.reset()
            state.preRolledFrames.clear()
            state.pendingPreRollEos = false
            state.lastReportedHeardPosMs = 0L
            state.lastSinkDelayPollMs = 0L
            if (state.usedUsbGeneric) {
                state.activeUsbDacEngine?.flush()
            } else if (state.usedAAudio) {
                state.activeNativeAAudio?.flush()
            } else {
                try {
                    state.activeTrack?.let { at ->
                        at.pause()
                        at.flush()
                        state.audioTrackFramesWritten = if (at.state == AudioTrack.STATE_INITIALIZED) {
                            (at.playbackHeadPosition.toLong() and 0xFFFFFFFFL)
                        } else 0L
                        state.armSoftwareFadeIn(state.actualSinkSampleRate)
                        if (!isPaused) at.play()
                    }
                } catch (_: Exception) {}
            }
            state.inputEosSent = false
            pendingSeekUs = null
            onProgress(currentPositionUs / 1000L, totalDurationUs / 1000L)
        }

        val activeLoop = loopConfig()
        if (activeLoop != null && activeLoop.isActive && activeLoop.wrapLoop && activeLoop.endMs > activeLoop.startMs) {
            val endUs = activeLoop.endMs * 1000L
            val sourcePtsNow = andeSrc?.currentPtsUs ?: (extractor?.sampleTime ?: currentPositionUs)
            if (sourcePtsNow >= endUs || currentPositionUs >= endUs) {
                val loopStartUs = activeLoop.startMs * 1000L
                if (andeSrc != null) {
                    currentPositionUs = andeSrc.seekUs(loopStartUs)
                } else {
                    extractor?.seekTo(loopStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec?.flush()
                    currentPositionUs = loopStartUs
                }
                state.resamplerState.reset()
                state.wsolaStretcher.reset()
                state.noiseShaper.reset()
                dspProcessor.reset()
                stemProcessor.reset()
                state.preRolledFrames.clear()
                state.pendingPreRollEos = false
                state.lastReportedHeardPosMs = 0L
                state.lastSinkDelayPollMs = 0L
                if (state.usedUsbGeneric) {
                    state.activeUsbDacEngine?.flush()
                } else if (state.usedAAudio) {
                    state.activeNativeAAudio?.flush()
                }
                state.inputEosSent = false
                state.isEos = false
            }
        }

        if (andeSrc == null && extractor != null && codec != null) {
            var fedBuffers = 0
            while (state.preRolledFrames.isEmpty() && !state.inputEosSent && fedBuffers < 4) {
                val waitUs = if (fedBuffers == 0) 1500L else 0L
                val inIndex = codec.dequeueInputBuffer(waitUs)
                if (inIndex < 0) break
                val inputBuffer = codec.getInputBuffer(inIndex) ?: break
                val sampleSize = extractor.readSampleData(inputBuffer, 0)
                if (sampleSize < 0) {
                    if (activeLoop != null && activeLoop.isActive && activeLoop.wrapLoop && activeLoop.endMs > activeLoop.startMs) {
                        val loopStartUs = activeLoop.startMs * 1000L
                        extractor.seekTo(loopStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        codec.flush()
                        state.resamplerState.reset()
                        state.wsolaStretcher.reset()
                        state.inputEosSent = false
                        currentPositionUs = loopStartUs
                    } else {
                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        state.inputEosSent = true
                    }
                } else {
                    val presentationTime = extractor.sampleTime
                    codec.queueInputBuffer(inIndex, 0, sampleSize, presentationTime, 0)
                    extractor.advance()
                }
                fedBuffers++
            }
        }

        val preRolled = state.preRolledFrames.removeFirstOrNull()
        val outIndex: Int
        val frameBuffer: java.nio.ByteBuffer?
        val frameOffset: Int
        val frameSize: Int
        val framePtsUs: Long
        var frameFlags: Int

        if (preRolled != null) {
            outIndex = -999
            frameBuffer = java.nio.ByteBuffer.wrap(preRolled.bytes)
            frameOffset = 0
            frameSize = preRolled.bytes.size
            framePtsUs = preRolled.ptsUs
            frameFlags = preRolled.flags
        } else if (state.pendingPreRollEos) {
            state.pendingPreRollEos = false
            handleEndOfStreamTail(
                scope = scope,
                mySessionId = mySessionId,
                activeLoop = activeLoop,
                state = state,
                dspProcessor = dspProcessor,
                dspSettings = dspSettings,
                stemSettings = stemSettings,
                speedConfig = speedConfig,
                audiophileSettings = audiophileSettings,
                isUnityVolume = isUnityVolume,
                onProgress = onProgress,
                spectralObservatory = spectralObservatory,
                resources = resources,
                sessionTelemetry = sessionTelemetry,
                onProvideGaplessNextTrack = onProvideGaplessNextTrack,
                onGaplessTrackTransition = onGaplessTrackTransition
            )
            return
        } else if (andeSrc != null) {
            outIndex = -998
            val n = andeSrc.readPacket(state.andeReadBuffer, waitMs = 8)
            when {
                n == -1 -> {
                    frameBuffer = null
                    frameOffset = 0
                    frameSize = 0
                    framePtsUs = andeSrc.currentPtsUs
                    frameFlags = MediaCodec.BUFFER_FLAG_END_OF_STREAM
                }
                n == -2 -> {
                    sessionTelemetry.lastErrorCode = -12
                    sessionTelemetry.recoveryEvents++
                    state.needsStreamRecovery = true
                    return
                }
                n == 0 -> return
                else -> {
                    val oldSr = state.sampleRate
                    val oldCh = state.channelCount
                    val oldEnc = state.pcmEncoding
                    if (andeSrc.currentSampleRate != oldSr ||
                        andeSrc.currentChannelCount != oldCh ||
                        andeSrc.currentEncoding != oldEnc
                    ) {
                        state.sampleRate = andeSrc.currentSampleRate
                        state.channelCount = andeSrc.currentChannelCount
                        state.pcmEncoding = andeSrc.currentEncoding
                        sessionTelemetry.sampleRate = state.sampleRate
                        sessionTelemetry.channelCount = state.channelCount
                        sessionTelemetry.pcmEncoding = state.pcmEncoding
                        state.resamplerState.reset()
                        state.wsolaStretcher.reset()
                        dspProcessor.updateFilters(dspSettings(), state.actualSinkSampleRate)
                        stemProcessor.reset()
                    }
                    frameBuffer = java.nio.ByteBuffer.wrap(state.andeReadBuffer, 0, n)
                    frameOffset = 0
                    frameSize = n
                    framePtsUs = andeSrc.currentPtsUs
                    frameFlags = 0
                }
            }
        } else {
            val activeCodec = codec ?: return
            outIndex = activeCodec.dequeueOutputBuffer(bufferInfo, 1500L)
            if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                val newFormat = activeCodec.outputFormat
                val oldSampleRate = state.sampleRate
                val oldChannels = state.channelCount
                val oldEnc = state.pcmEncoding
                if (newFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    state.sampleRate = newFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                }
                if (newFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    state.channelCount = newFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                }
                if (newFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    val reported = newFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                    if (!(state.requestHiResCodecOut && reported == AudioFormat.ENCODING_PCM_FLOAT && state.pcmEncoding != AudioFormat.ENCODING_PCM_FLOAT)) {
                        state.pcmEncoding = reported
                    }
                }
                if (state.sampleRate != oldSampleRate || state.channelCount != oldChannels || state.pcmEncoding != oldEnc) {
                    sessionTelemetry.sampleRate = state.sampleRate
                    sessionTelemetry.channelCount = state.channelCount
                    sessionTelemetry.pcmEncoding = state.pcmEncoding
                    state.resamplerState.reset()
                    state.wsolaStretcher.reset()
                    dspProcessor.updateFilters(dspSettings(), state.actualSinkSampleRate)
                    stemProcessor.reset()
                }
                return
            } else if (outIndex < 0) {
                return
            }
            frameBuffer = activeCodec.getOutputBuffer(outIndex)
            frameOffset = bufferInfo.offset
            frameSize = bufferInfo.size
            framePtsUs = bufferInfo.presentationTimeUs
            frameFlags = bufferInfo.flags
        }

        if (frameBuffer != null && frameSize > 0 && pendingSeekUs == null && activeSessionId.get() == mySessionId) {
            currentPositionUs = framePtsUs
            val nowPollMs = android.os.SystemClock.elapsedRealtime()
            val shouldPollSinkDelay = state.lastSinkDelayPollMs == 0L || (nowPollMs - state.lastSinkDelayPollMs) >= 60L
            if (shouldPollSinkDelay) {
                state.lastSinkDelayPollMs = nowPollMs
                state.cachedSinkQueueDelayMs = computeSinkQueueDelayMs(state)
            }
            val totalDurMs = (totalDurationUs / 1000L).coerceAtLeast(0L)
            val pendingNextTrack = state.pendingTransitionTrack
            if (pendingNextTrack != null) {
                val deltaMs = if (!isPaused && state.pendingTransitionLastElapsedMs > 0L) {
                    (nowPollMs - state.pendingTransitionLastElapsedMs).coerceIn(0L, 250L)
                } else 0L
                state.pendingTransitionLastElapsedMs = nowPollMs
                state.pendingTransitionRemainingMs = (state.pendingTransitionRemainingMs - deltaMs).coerceAtLeast(0L)
                if (state.pendingTransitionRemainingMs <= 0L) {
                    val nextDurMs = state.pendingTransitionDurMs
                    state.pendingTransitionTrack = null
                    state.lastReportedHeardPosMs = 0L
                    onGaplessTrackTransition?.invoke(pendingNextTrack, nextDurMs)
                    val heardNextMs = (currentPositionUs / 1000L - state.cachedSinkQueueDelayMs).coerceIn(0L, nextDurMs.coerceAtLeast(0L))
                    state.lastReportedHeardPosMs = heardNextMs
                    onProgress(heardNextMs, nextDurMs)
                } else {
                    val outDurMs = state.pendingTransitionOutgoingDurMs.coerceAtLeast(1L)
                    val outHeardMs = (outDurMs - state.pendingTransitionRemainingMs).coerceIn(0L, outDurMs)
                    onProgress(outHeardMs, outDurMs)
                }
            } else {
                val rawHeardMs = (currentPositionUs / 1000L - state.cachedSinkQueueDelayMs).coerceAtLeast(0L)
                val monotonicHeardMs = if (totalDurMs > 0L) {
                    maxOf(state.lastReportedHeardPosMs, rawHeardMs).coerceAtMost(totalDurMs)
                } else {
                    maxOf(state.lastReportedHeardPosMs, rawHeardMs)
                }
                state.lastReportedHeardPosMs = monotonicHeardMs
                onProgress(monotonicHeardMs, totalDurMs)
            }

            if (activeLoop != null && activeLoop.isActive && activeLoop.wrapLoop && activeLoop.endMs > activeLoop.startMs) {
                if (currentPositionUs >= activeLoop.endMs * 1000L) {
                    val targetSeekUs = activeLoop.startMs * 1000L
                    if (andeSrc != null) {
                        currentPositionUs = andeSrc.seekUs(targetSeekUs)
                    } else {
                        extractor?.seekTo(targetSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        codec?.flush()
                        currentPositionUs = targetSeekUs
                    }
                    state.resamplerState.reset()
                    state.wsolaStretcher.reset()
                    state.noiseShaper.reset()
                    dspProcessor.reset()
                    stemProcessor.reset()
                    state.preRolledFrames.clear()
                    state.pendingPreRollEos = false
                    state.lastReportedHeardPosMs = 0L
                    state.lastSinkDelayPollMs = 0L
                    if (state.usedUsbGeneric) {
                        state.activeUsbDacEngine?.flush()
                    } else if (state.usedAAudio) {
                        state.activeNativeAAudio?.flush()
                    }
                    if (outIndex >= 0) codec?.releaseOutputBuffer(outIndex, false)
                    return
                }
            }

            val dspLive = dspSettings()
            val stemsLive = stemSettings()
            val liveSettings = audiophileSettings()
            val aurisSoundNow = dspProcessor.isAurisSoundActiveOrRamping() || liveSettings.isAurisSoundEnabled
            val bypassLive = !dspLive.isMasterDspEnabled &&
                !(stemsLive.isEnabled && stemsLive.modifiesPcm) &&
                !aurisSoundNow
            val liveSoftwareAttenuating = !liveSettings.bypassAndroidVolume && !isUnityVolume()

            if (sessionTelemetry.appliedUsbMixerAttr != null &&
                (!bypassLive || liveSoftwareAttenuating || !liveSettings.isBitPerfectEnabled)
            ) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    sessionTelemetry.appliedUsbMixerAttr?.let { (attrs, dev) ->
                        try { audioManager.clearPreferredMixerAttributes(attrs, dev) } catch (_: Exception) {}
                    }
                }
                sessionTelemetry.appliedUsbMixerAttr = null
                sessionTelemetry.usbMixerState.frameworkPreferredBitPerfect = false
                sessionTelemetry.usbMixerState.listenerConfirmedBitPerfect = false
                sessionTelemetry.usbMixerState.listenerBehavior = "DEFAULT"
                sessionTelemetry.usbMixerState.fallbackReason = when {
                    !liveSettings.isBitPerfectEnabled -> "Direct PCM / USB Bit-Perfect disabled in Settings."
                    aurisSoundNow -> "Auris Sound active; USB BIT_PERFECT cleared to DEFAULT."
                    stemsLive.isEnabled && stemsLive.modifiesPcm -> "4-Stem Source Separation enabled; USB BIT_PERFECT cleared to DEFAULT."
                    dspLive.isMasterDspEnabled -> "In-app DSP / EQ enabled; USB BIT_PERFECT cleared to DEFAULT."
                    else -> "Software volume attenuation enabled; USB BIT_PERFECT cleared to DEFAULT."
                }
                emitSessionTelemetry(mySessionId, sessionTelemetry, "STARTED")
            }

            val written = processAndWritePcmBuffer(
                frameBuffer = frameBuffer,
                frameOffset = frameOffset,
                frameSize = frameSize,
                state = state,
                dspProcessor = dspProcessor,
                dspLive = dspLive,
                stemsLive = stemsLive,
                liveSettings = liveSettings,
                curSpeed = speedConfig(),
                activeLoop = activeLoop,
                allowDirectBypass = true,
                spectralObservatory = spectralObservatory
            )
            if (written < 0) {
                if (written == -110 && isPaused) {
                    if (outIndex >= 0) codec?.releaseOutputBuffer(outIndex, false)
                    return
                }
                sessionTelemetry.lastErrorCode = written
                sessionTelemetry.recoveryEvents++
                Log.w("AurisMediaDecoder", "Audio sink write error code: $written")
                if (written == AudioTrack.ERROR_DEAD_OBJECT || written == -32 || written == -899 || state.usedAAudio || state.usedUsbGeneric) {
                    state.needsStreamRecovery = true
                    if (outIndex >= 0) codec?.releaseOutputBuffer(outIndex, false)
                    return
                }
            }

            val curAtForXrun = state.activeTrack
            val nowXrunPollMs = android.os.SystemClock.elapsedRealtime()
            val pollNativeXruns = (nowXrunPollMs - state.lastTelemetryEmitMs) >= 150L
            if (state.usedUsbGeneric && state.activeUsbDacEngine != null && pollNativeXruns) {
                val uSnap = state.activeUsbDacEngine?.getTelemetry()
                val uXruns = uSnap?.underrunEvents?.toInt() ?: state.prevUnderruns
                if (uXruns > state.prevUnderruns) {
                    state.prevUnderruns = uXruns
                    sessionTelemetry.recoveryEvents++
                    emitSessionTelemetry(mySessionId, sessionTelemetry, "STARTED")
                }
            } else if (state.usedAAudio && state.activeNativeAAudio != null && pollNativeXruns) {
                val snap = state.activeNativeAAudio?.getTelemetry()
                if (snap != null && snap.underrunCount > state.prevUnderruns) {
                    state.prevUnderruns = snap.underrunCount
                    sessionTelemetry.recoveryEvents++
                    emitSessionTelemetry(mySessionId, sessionTelemetry, "STARTED")
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && curAtForXrun != null) {
                val currentUnderruns = curAtForXrun.underrunCount
                if (currentUnderruns > state.prevUnderruns) {
                    state.prevUnderruns = currentUnderruns
                    val curBuf = curAtForXrun.bufferSizeInFrames
                    val cap = curAtForXrun.bufferCapacityInFrames
                    if (curBuf < cap) {
                        val expanded = (curBuf + state.burstFrames).coerceAtMost(cap)
                        curAtForXrun.setBufferSizeInFrames(expanded)
                        sessionTelemetry.recoveryEvents++
                    }
                    emitSessionTelemetry(mySessionId, sessionTelemetry, "STARTED")
                }
            }

            val now = System.currentTimeMillis()
            if (now - state.lastTelemetryEmitMs > 1000L) {
                state.lastTelemetryEmitMs = now
                emitSessionTelemetry(mySessionId, sessionTelemetry, "STARTED")
            }
        }

        if (outIndex >= 0) {
            codec?.releaseOutputBuffer(outIndex, false)
        }

        if ((frameFlags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
            handleEndOfStreamTail(
                scope = scope,
                mySessionId = mySessionId,
                activeLoop = activeLoop,
                state = state,
                dspProcessor = dspProcessor,
                dspSettings = dspSettings,
                stemSettings = stemSettings,
                speedConfig = speedConfig,
                audiophileSettings = audiophileSettings,
                isUnityVolume = isUnityVolume,
                onProgress = onProgress,
                spectralObservatory = spectralObservatory,
                resources = resources,
                sessionTelemetry = sessionTelemetry,
                onProvideGaplessNextTrack = onProvideGaplessNextTrack,
                onGaplessTrackTransition = onGaplessTrackTransition
            )
        }
    }

    private fun tryGaplessStitchNextTrack(
        scope: CoroutineScope,
        mySessionId: Long,
        state: PlaybackPipelineState,
        dspProcessor: DspProcessor,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        speedConfig: () -> SpeedConfig,
        audiophileSettings: () -> AudiophileSettings,
        isUnityVolume: () -> Boolean,
        onProgress: (positionMs: Long, durationMs: Long) -> Unit,
        spectralObservatory: SpectralObservatoryEngine?,
        resources: PlaybackSessionResources,
        sessionTelemetry: SessionTelemetryState,
        onProvideGaplessNextTrack: (() -> Track?)?,
        onGaplessTrackTransition: ((nextTrack: Track, durationMs: Long) -> Unit)?
    ): Boolean {
        val liveSettings = audiophileSettings()
        if (!liveSettings.isGaplessEnabled || onProvideGaplessNextTrack == null) return false
        if (state.needsStreamRecovery || activeSessionId.get() != mySessionId || !scope.isActive) return false
        if ((state.usedUsbGeneric && state.activeUsbDacEngine == null) ||
            (state.usedAAudio && state.activeNativeAAudio == null) ||
            (!state.usedUsbGeneric && !state.usedAAudio && state.activeTrack == null)
        ) {
            return false
        }

        val nextTrack = onProvideGaplessNextTrack.invoke() ?: return false
        if ((nextTrack.filePath.isBlank() && nextTrack.uri.isBlank()) ||
            nextTrack.filePath.startsWith("demo://") ||
            nextTrack.uri.startsWith("demo://")
        ) {
            return false
        }

        val curDsp = dspSettings()
        val curStems = stemSettings()
        val aurisSoundActive = dspProcessor.isAurisSoundActiveOrRamping() || liveSettings.isAurisSoundEnabled
        val isBypass = !curDsp.isMasterDspEnabled &&
            !(curStems.isEnabled && curStems.modifiesPcm) &&
            !aurisSoundActive

        var nextPipeline = consumePreloadedPipelineIfReady(nextTrack)
        if (nextPipeline == null) {
            var openedExt: MediaExtractor? = null
            var openedAnde: AndeTrackSource? = null
            val savedPendingSeek = pendingSeekUs
            pendingSeekUs = null
            try {
                val isWavTrack = nextTrack.format.equals("WAV", ignoreCase = true) ||
                    nextTrack.filePath.endsWith(".wav", ignoreCase = true)
                val allowFloatHint = isBypass && !isWavTrack && nextTrack.bitDepth >= 24 &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                val andeOpened = AndeTrackSource.tryOpen(context, nextTrack, allowFloatHint)
                if (andeOpened != null && activeSessionId.get() == mySessionId) {
                    openedAnde = andeOpened.source
                    var nextDurUs = andeOpened.durationUs
                    val initialNextDopOdd = if (state.isDopActive) {
                        state.andeSource?.getNextDopMarker() ?: false
                    } else false
                    val nextState = prepareAndeAndPreRoll(
                        scope = scope,
                        isSessionCancelled = { activeSessionId.get() != mySessionId || !scope.isActive },
                        applyPendingSeek = false,
                        track = nextTrack,
                        opened = andeOpened,
                        allowFloatHint = allowFloatHint,
                        dspSettings = dspSettings,
                        stemSettings = stemSettings,
                        speedConfig = speedConfig,
                        audiophileSettings = audiophileSettings,
                        isUnityVolume = isUnityVolume,
                        initialDopOddMarker = initialNextDopOdd,
                        onDurationKnown = { durUs -> nextDurUs = durUs }
                    )
                    nextPipeline = PreloadedTrackPipeline(
                        trackId = nextTrack.id,
                        uri = nextTrack.uri,
                        filePath = nextTrack.filePath,
                        extractor = null,
                        codec = null,
                        andeSource = openedAnde,
                        state = nextState,
                        durationUs = nextDurUs
                    )
                } else {
                    val extractor = MediaExtractor()
                    openedExt = extractor
                    if (openDataSource(extractor, nextTrack)) {
                        var audioIdx = -1
                        var audioFmt: MediaFormat? = null
                        for (i in 0 until extractor.trackCount) {
                            val fmt = extractor.getTrackFormat(i)
                            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                            if (mime.startsWith("audio/")) {
                                audioIdx = i
                                audioFmt = fmt
                                break
                            }
                        }
                        if (audioIdx >= 0 && audioFmt != null && activeSessionId.get() == mySessionId) {
                            extractor.selectTrack(audioIdx)
                            val tempResources = PlaybackSessionResources(sessionTelemetry)
                            var nextDurUs = nextTrack.durationMs * 1000L
                            val nextState = prepareCodecAndPreRoll(
                                scope = scope,
                                isSessionCancelled = { activeSessionId.get() != mySessionId || !scope.isActive },
                                applyPendingSeek = false,
                                track = nextTrack,
                                extractor = extractor,
                                format = audioFmt,
                                dspSettings = dspSettings,
                                stemSettings = stemSettings,
                                speedConfig = speedConfig,
                                audiophileSettings = audiophileSettings,
                                resources = tempResources,
                                onDurationKnown = { durUs -> nextDurUs = durUs }
                            )
                            val openedCod = tempResources.codec
                            if (openedCod != null && activeSessionId.get() == mySessionId) {
                                nextPipeline = PreloadedTrackPipeline(
                                    trackId = nextTrack.id,
                                    uri = nextTrack.uri,
                                    filePath = nextTrack.filePath,
                                    extractor = extractor,
                                    codec = openedCod,
                                    andeSource = null,
                                    state = nextState,
                                    durationUs = nextDurUs
                                )
                            } else {
                                try { openedCod?.stop() } catch (_: Exception) {}
                                try { openedCod?.release() } catch (_: Exception) {}
                                try { extractor.release() } catch (_: Exception) {}
                            }
                        } else {
                            try { extractor.release() } catch (_: Exception) {}
                        }
                    } else {
                        try { extractor.release() } catch (_: Exception) {}
                    }
                }
            } catch (_: Throwable) {
                try { openedAnde?.close() } catch (_: Exception) {}
                try { openedExt?.release() } catch (_: Exception) {}
                nextPipeline = null
            } finally {
                if (pendingSeekUs == null) {
                    pendingSeekUs = savedPendingSeek
                }
            }
        }

        val ready = nextPipeline ?: return false
        val nextState = ready.state
        val curTargetDevice = resolvePreferredTargetDevice(liveSettings.routingPreference, liveSettings.outputEngine)
        val curIsUsbTarget = isUsbDevice(curTargetDevice)
        val curIsBtTarget = isBluetoothAudioDevice(curTargetDevice)
        val curHalNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val curDeviceRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            curTargetDevice?.sampleRates ?: intArrayOf()
        } else intArrayOf()
        val curDeviceEncs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            curTargetDevice?.encodings ?: intArrayOf()
        } else intArrayOf()
        val nextOutputPlan = if (nextState.isDsdSource) null else DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = nextState.sampleRate,
            sourceBitDepth = nextState.trueSourceBitDepth,
            decodedEncoding = nextState.pcmEncoding,
            deviceSampleRates = curDeviceRates,
            deviceEncodings = curDeviceEncs,
            halNativeRate = curHalNativeRate,
            isUsbDevice = curIsUsbTarget,
            isBluetoothDevice = curIsBtTarget,
            apiLevel = Build.VERSION.SDK_INT,
            preferRawPcm = liveSettings.isRawPcmEnabled
        )

        val curSoftVol = !liveSettings.bypassAndroidVolume && !isUnityVolume()
        val nextSpeed = speedConfig()
        val nextSpeedActive = abs(nextSpeed.speed - 1.0f) > 0.005f || !nextSpeed.pitchLock
        val nextTargetEnc = nextOutputPlan?.androidEncoding ?: nextState.curPreferredEncoding
        val nextTargetRate = nextOutputPlan?.sampleRateHz ?: nextState.curRequestedSinkRate
        val sameDsdTopology = state.isDsdPassthroughActive == nextState.isDsdPassthroughActive &&
            state.isNativeDsdActive == nextState.isNativeDsdActive &&
            state.isDopActive == nextState.isDopActive &&
            state.usbDsdStreamMode == nextState.usbDsdStreamMode
        val sameSinkParams = if (state.usedUsbGeneric) {
            liveSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB &&
                sameDsdTopology &&
                nextState.curRequestedSinkRate == state.actualSinkSampleRate &&
                encodingBitDepth(nextState.pcmEncoding) == encodingBitDepth(state.targetOutputEncoding)
        } else {
            sameDsdTopology &&
                nextTargetRate == state.actualSinkSampleRate &&
                nextTargetEnc == state.targetOutputEncoding
        }
        val usbBpChangeConflict = sessionTelemetry.appliedUsbMixerAttr != null &&
            (!isBypass || curSoftVol || nextSpeedActive || !liveSettings.isBitPerfectEnabled || !sameSinkParams)

        if (!sameSinkParams || usbBpChangeConflict || activeSessionId.get() != mySessionId) {
            synchronized(preloadLock) {
                if (preloadedPipeline == null && activeSessionId.get() == mySessionId) {
                    preloadedPipeline = ready
                } else {
                    disposePreloadedPipeline(ready)
                }
            }
            return false
        }

        val prevSampleRate = state.sampleRate
        if (!state.isDsdPassthroughActive &&
            prevSampleRate != nextState.sampleRate &&
            state.actualSinkSampleRate != prevSampleRate &&
            prevSampleRate > 0
        ) {
            val resampTail = state.resamplerState.flush(prevSampleRate, state.actualSinkSampleRate)
            if (resampTail.size >= 2) {
                val (tailFloats, tailCount) = if (state.actualSinkChannels == 1) {
                    val mono = downmixFloatToMono(resampTail, resampTail.size, 2)
                    mono to mono.size
                } else {
                    resampTail to resampTail.size
                }
                writeFloatsToSink(
                    floats = tailFloats,
                    sampleCount = tailCount,
                    dstEncoding = state.targetOutputEncoding,
                    applyTpdfDither = !isBypass || state.actualSinkSampleRate != prevSampleRate || nextSpeedActive,
                    noiseShapingMode = liveSettings.adaptiveNoiseShapingMode,
                    noiseShaper = state.noiseShaper,
                    ditherRng = state.ditherRng,
                    usedAAudio = state.usedAAudio,
                    nativeEngine = state.activeNativeAAudio,
                    audioTrack = state.activeTrack,
                    usedUsbGeneric = state.usedUsbGeneric,
                    usbDacEngine = state.activeUsbDacEngine,
                    shortScratch = state.pcmTransferBuffer,
                    byteScratch = state.rawByteTransferBuffer,
                    onGrowShortScratch = { state.pcmTransferBuffer = it },
                    onGrowByteScratch = { state.rawByteTransferBuffer = it },
                    spectralObservatory = spectralObservatory,
                    sinkSampleRate = state.actualSinkSampleRate,
                    sinkChannels = state.actualSinkChannels,
                    onAudioTrackFramesWritten = { frames -> state.audioTrackFramesWritten += frames }
                )
            }
            state.resamplerState.reset()
        } else if (state.isDsdPassthroughActive) {
            state.resamplerState.reset()
        }

        state.pendingTransitionTrack?.let { prevPending ->
            onGaplessTrackTransition?.invoke(prevPending, state.pendingTransitionDurMs)
            state.pendingTransitionTrack = null
        }
        val prevTotalDurMs = (state.totalDurationUs / 1000L).takeIf { it > 0L } ?: state.track.durationMs

        try { state.andeSource?.close() } catch (_: Exception) {}
        try { state.codec?.stop() } catch (_: Exception) {}
        try { state.codec?.release() } catch (_: Exception) {}
        try { state.extractor?.release() } catch (_: Exception) {}

        resources.andeSource = ready.andeSource
        resources.extractor = ready.extractor
        resources.codec = ready.codec
        state.andeSource = ready.andeSource
        state.extractor = ready.extractor
        state.codec = ready.codec
        state.track = nextTrack
        state.totalDurationUs = ready.durationUs
        totalDurationUs = ready.durationUs
        state.sampleRate = nextState.sampleRate
        state.channelCount = nextState.channelCount
        state.pcmEncoding = nextState.pcmEncoding
        state.trueSourceBitDepth = nextState.trueSourceBitDepth
        state.requestHiResCodecOut = nextState.requestHiResCodecOut
        state.isSpeedCustom = nextSpeedActive
        state.curPreferredEncoding = nextTargetEnc
        state.curRequestedSinkRate = nextTargetRate
        state.isDsdSource = nextState.isDsdSource
        state.isDsdPassthroughActive = nextState.isDsdPassthroughActive
        state.isDopActive = nextState.isDopActive
        state.isNativeDsdActive = nextState.isNativeDsdActive
        state.dsdSampleRateHz = nextState.dsdSampleRateHz
        state.dsdMultiplier = nextState.dsdMultiplier
        state.aaudioDsdSilenceMode = nextState.aaudioDsdSilenceMode
        state.usbDsdStreamMode = nextState.usbDsdStreamMode
        state.dsdSignalLabel = nextState.dsdSignalLabel
        state.dsdPlanReason = nextState.dsdPlanReason
        state.lastDsdMode = nextState.lastDsdMode
        state.decoderEngineLabel = nextState.decoderEngineLabel
        state.neonSimdActive = nextState.neonSimdActive
        state.inputEosSent = nextState.inputEosSent
        state.pendingPreRollEos = nextState.pendingPreRollEos
        state.isEos = false
        state.preRolledFrames.clear()
        state.preRolledFrames.addAll(nextState.preRolledFrames)
        state.primedBackupFrames.clear()
        state.noiseShaper.reset()
        if (state.isDsdSource) {
            state.andeSource?.setDsdNoiseShapingMode(noiseShapingModeToInt(liveSettings.adaptiveNoiseShapingMode))
        }
        state.lastNoiseShapingMode = liveSettings.adaptiveNoiseShapingMode
        state.lastReportedHeardPosMs = 0L
        currentPositionUs = 0L
        pendingSeekUs = null

        sessionTelemetry.trackBitDepth = nextTrack.bitDepth
        sessionTelemetry.sampleRate = state.sampleRate
        sessionTelemetry.channelCount = state.channelCount
        sessionTelemetry.pcmEncoding = state.pcmEncoding
        sessionTelemetry.curPreferredEncoding = state.curPreferredEncoding
        sessionTelemetry.decoderEngine = state.decoderEngineLabel
        sessionTelemetry.neonSimdActive = state.neonSimdActive
        sessionTelemetry.isDsdSource = state.isDsdSource
        sessionTelemetry.isDsdPassthroughActive = state.isDsdPassthroughActive
        sessionTelemetry.isDopActive = state.isDopActive
        sessionTelemetry.isNativeDsdActive = state.isNativeDsdActive
        sessionTelemetry.dsdSampleRateHz = state.dsdSampleRateHz
        sessionTelemetry.dsdMultiplier = state.dsdMultiplier
        sessionTelemetry.dsdSignalLabel = state.dsdSignalLabel
        sessionTelemetry.dsdPlanReason = state.dsdPlanReason
        emitSessionTelemetry(mySessionId, sessionTelemetry, if (isPaused) "PAUSED" else "STARTED")

        val nextDurMs = (ready.durationUs / 1000L).takeIf { it > 0L } ?: nextTrack.durationMs
        val tailDelayMs = computeSinkQueueDelayMs(state)
        state.cachedSinkQueueDelayMs = tailDelayMs
        state.lastSinkDelayPollMs = android.os.SystemClock.elapsedRealtime()
        if (tailDelayMs > 30L && onGaplessTrackTransition != null) {
            state.pendingTransitionTrack = nextTrack
            state.pendingTransitionDurMs = nextDurMs
            state.pendingTransitionOutgoingDurMs = prevTotalDurMs.coerceAtLeast(1L)
            state.pendingTransitionRemainingMs = tailDelayMs
            state.pendingTransitionLastElapsedMs = android.os.SystemClock.elapsedRealtime()
        } else {
            onGaplessTrackTransition?.invoke(nextTrack, nextDurMs)
            onProgress(0L, nextDurMs)
        }

        Log.i(
            "AurisMediaDecoder",
            "0ms Gapless sink stitch -> ${nextTrack.title} (${state.sampleRate}Hz/${state.channelCount}ch/enc=${state.pcmEncoding}, engine=${state.decoderEngineLabel}, tailHoldMs=$tailDelayMs)"
        )
        return true
    }

    private fun handleEndOfStreamTail(
        scope: CoroutineScope,
        mySessionId: Long,
        activeLoop: LoopConfig?,
        state: PlaybackPipelineState,
        dspProcessor: DspProcessor,
        dspSettings: () -> DspSettings,
        stemSettings: () -> StemSettings,
        speedConfig: () -> SpeedConfig,
        audiophileSettings: () -> AudiophileSettings,
        isUnityVolume: () -> Boolean,
        onProgress: (positionMs: Long, durationMs: Long) -> Unit,
        spectralObservatory: SpectralObservatoryEngine?,
        resources: PlaybackSessionResources,
        sessionTelemetry: SessionTelemetryState,
        onProvideGaplessNextTrack: (() -> Track?)?,
        onGaplessTrackTransition: ((nextTrack: Track, durationMs: Long) -> Unit)?
    ) {
        val extractor = state.extractor
        val codec = state.codec
        if (activeLoop != null && activeLoop.isActive && activeLoop.wrapLoop && activeLoop.endMs > activeLoop.startMs) {
            val targetSeekUs = activeLoop.startMs * 1000L
            val andeSrc = state.andeSource
            if (andeSrc != null) {
                currentPositionUs = andeSrc.seekUs(targetSeekUs)
            } else {
                extractor?.seekTo(targetSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec?.flush()
                currentPositionUs = targetSeekUs
            }
            state.resamplerState.reset()
            state.wsolaStretcher.reset()
            state.noiseShaper.reset()
            dspProcessor.reset()
            stemProcessor.reset()
            state.preRolledFrames.clear()
            state.pendingPreRollEos = false
            state.lastReportedHeardPosMs = 0L
            return
        }

        if (tryGaplessStitchNextTrack(
                scope = scope,
                mySessionId = mySessionId,
                state = state,
                dspProcessor = dspProcessor,
                dspSettings = dspSettings,
                stemSettings = stemSettings,
                speedConfig = speedConfig,
                audiophileSettings = audiophileSettings,
                isUnityVolume = isUnityVolume,
                onProgress = onProgress,
                spectralObservatory = spectralObservatory,
                resources = resources,
                sessionTelemetry = sessionTelemetry,
                onProvideGaplessNextTrack = onProvideGaplessNextTrack,
                onGaplessTrackTransition = onGaplessTrackTransition
            )
        ) {
            return
        }

        if (state.isDsdPassthroughActive) {
            state.isEos = true
            return
        }

        val eosSettings = audiophileSettings()
        val eosAurisSoundActive = dspProcessor.isAurisSoundActiveOrRamping() || eosSettings.isAurisSoundEnabled
        val eosPitchScale = if (eosAurisSoundActive) WsolaTimeStretcher.AURIS_SOUND_A432_PITCH_RATIO else 1.0f
        val eosSpeed = speedConfig()
        val eosSpeedActive = abs(eosSpeed.speed - 1.0f) > 0.0005f ||
            !eosSpeed.pitchLock ||
            abs(eosPitchScale - 1.0f) > 0.0005f
        val eosLoopPreamp = activeLoop != null && activeLoop.isActive && abs(activeLoop.preampDb) > 0.01f
        val resampTail = if (state.actualSinkSampleRate != state.sampleRate && state.sampleRate > 0) {
            state.resamplerState.flush(state.sampleRate, state.actualSinkSampleRate)
        } else FloatArray(0)
        val postSrc = if (eosSpeedActive && resampTail.size >= 2) {
            state.wsolaStretcher.processStereoFloats(
                input = resampTail,
                sampleCount = resampTail.size,
                sampleRateHz = state.actualSinkSampleRate,
                speed = eosSpeed.speed,
                pitchLock = eosSpeed.pitchLock,
                pitchScale = eosPitchScale
            )
        } else resampTail
        val wsolaTail = if (eosSpeedActive) {
            state.wsolaStretcher.flush(
                sampleRateHz = state.actualSinkSampleRate,
                speed = eosSpeed.speed,
                pitchLock = eosSpeed.pitchLock,
                pitchScale = eosPitchScale
            )
        } else FloatArray(0)
        val combinedTail = when {
            postSrc.isNotEmpty() && wsolaTail.isNotEmpty() -> postSrc + wsolaTail
            postSrc.isNotEmpty() -> postSrc
            else -> wsolaTail
        }
        val dspEos = dspSettings()
        val stemsEos = stemSettings()
        val bypassEos = !dspEos.isMasterDspEnabled &&
            !(stemsEos.isEnabled && stemsEos.modifiesPcm) &&
            !eosAurisSoundActive
        val applyEosDither = !bypassEos || state.actualSinkSampleRate != state.sampleRate || eosSpeedActive || eosLoopPreamp ||
            maxOf(state.track.bitDepth, encodingBitDepth(state.pcmEncoding)) > encodingBitDepth(state.targetOutputEncoding)
        if (combinedTail.size >= 2) {
            if (eosLoopPreamp && activeLoop != null) {
                applyLinearGainInPlace(combinedTail, combinedTail.size, 10.0.pow(activeLoop.preampDb.toDouble() / 20.0).toFloat())
            }
            if (stemsEos.isEnabled && stemsEos.modifiesPcm) {
                stemProcessor.processStereoFloats(combinedTail, combinedTail.size, stemsEos, state.actualSinkSampleRate)
            }
            dspProcessor.processStereoFloats(combinedTail, combinedTail.size, dspEos)
            if (!dspEos.isMasterDspEnabled && eosLoopPreamp) {
                dspProcessor.applyStandAloneAntiClipping(combinedTail, combinedTail.size, state.actualSinkSampleRate)
            }
            val (sinkTail, sinkTailCount) = if (state.actualSinkChannels == 1) {
                val mono = downmixFloatToMono(combinedTail, combinedTail.size, 2)
                mono to mono.size
            } else {
                combinedTail to combinedTail.size
            }
            writeFloatsToSink(
                floats = sinkTail,
                sampleCount = sinkTailCount,
                dstEncoding = state.targetOutputEncoding,
                applyTpdfDither = applyEosDither,
                noiseShapingMode = eosSettings.adaptiveNoiseShapingMode,
                noiseShaper = state.noiseShaper,
                ditherRng = state.ditherRng,
                usedAAudio = state.usedAAudio,
                nativeEngine = state.activeNativeAAudio,
                audioTrack = state.activeTrack,
                usedUsbGeneric = state.usedUsbGeneric,
                usbDacEngine = state.activeUsbDacEngine,
                shortScratch = state.pcmTransferBuffer,
                byteScratch = state.rawByteTransferBuffer,
                onGrowShortScratch = { state.pcmTransferBuffer = it },
                onGrowByteScratch = { state.rawByteTransferBuffer = it },
                spectralObservatory = spectralObservatory,
                sinkSampleRate = state.actualSinkSampleRate,
                sinkChannels = state.actualSinkChannels,
                onAudioTrackFramesWritten = { frames -> state.audioTrackFramesWritten += frames }
            )
        }
        // Flush any remaining FIR convolution latency/impulse tail so track decay never cuts short
        val dspTail = dspProcessor.flushTail(dspEos)
        if (dspTail.size >= 2) {
            if (!dspEos.isMasterDspEnabled && eosLoopPreamp) {
                dspProcessor.applyStandAloneAntiClipping(dspTail, dspTail.size, state.actualSinkSampleRate)
            }
            val (sinkDspTail, sinkDspTailCount) = if (state.actualSinkChannels == 1) {
                val mono = downmixFloatToMono(dspTail, dspTail.size, 2)
                mono to mono.size
            } else {
                dspTail to dspTail.size
            }
            writeFloatsToSink(
                floats = sinkDspTail,
                sampleCount = sinkDspTailCount,
                dstEncoding = state.targetOutputEncoding,
                applyTpdfDither = applyEosDither,
                noiseShapingMode = eosSettings.adaptiveNoiseShapingMode,
                noiseShaper = state.noiseShaper,
                ditherRng = state.ditherRng,
                usedAAudio = state.usedAAudio,
                nativeEngine = state.activeNativeAAudio,
                audioTrack = state.activeTrack,
                usedUsbGeneric = state.usedUsbGeneric,
                usbDacEngine = state.activeUsbDacEngine,
                shortScratch = state.pcmTransferBuffer,
                byteScratch = state.rawByteTransferBuffer,
                onGrowShortScratch = { state.pcmTransferBuffer = it },
                onGrowByteScratch = { state.rawByteTransferBuffer = it },
                spectralObservatory = spectralObservatory,
                sinkSampleRate = state.actualSinkSampleRate,
                sinkChannels = state.actualSinkChannels,
                onAudioTrackFramesWritten = { frames -> state.audioTrackFramesWritten += frames }
            )
        }
        state.pendingTransitionTrack?.let { pendingTrack ->
            onGaplessTrackTransition?.invoke(pendingTrack, state.pendingTransitionDurMs)
            state.pendingTransitionTrack = null
        }
        state.isEos = true
    }

    private suspend fun drainAudioTrackAtEos(
        scope: CoroutineScope,
        mySessionId: Long,
        state: PlaybackPipelineState
    ) {
        try {
            state.activeTrack?.let { at ->
                if (at.state == AudioTrack.STATE_INITIALIZED) {
                    at.stop()
                    val drainStart = System.currentTimeMillis()
                    val estQueueMs = ((at.bufferSizeInFrames.toLong() * 1000L) / state.actualSinkSampleRate.coerceAtLeast(8000))
                        .coerceIn(180L, 4500L)
                    var lastHead = at.playbackHeadPosition
                    var stagnantMs = 0L
                    while (scope.isActive &&
                        activeSessionId.get() == mySessionId &&
                        (System.currentTimeMillis() - drainStart) < estQueueMs.coerceAtMost(4500L)
                    ) {
                        val elapsed = System.currentTimeMillis() - drainStart
                        val head = at.playbackHeadPosition
                        val stillPlaying = at.playState == AudioTrack.PLAYSTATE_PLAYING
                        if (head == lastHead) {
                            stagnantMs += 20L
                        } else {
                            lastHead = head
                            stagnantMs = 0L
                        }
                        if (!stillPlaying && stagnantMs >= 160L && elapsed >= 120L) {
                            break
                        }
                        delay(20)
                    }
                }
            }
        } catch (_: Exception) {}
    }

    /**
     * Maintains an active, non-silent AudioFlinger session routed away from USB while the userspace
     * libusb Generic Driver owns the USB DAC interface. Using MODE_STREAM with +/-1 LSB alternating
     * dither (~ -156 dBFS) prevents AudioFlinger's zero-PCM / zero-volume silence detector and OEM
     * cgroup_freezer from suspending the audio process or USB bus when the screen turns off.
     */
    private class UsbAudioFlingerKeepAlive(
        private val track: AudioTrack,
        initialPaused: Boolean
    ) {
        private val keepAliveLock = Object()
        @Volatile
        private var paused: Boolean = initialPaused
        @Volatile
        private var stopped: Boolean = false
        private val worker: Thread

        init {
            if (!paused) {
                try {
                    track.play()
                } catch (_: Throwable) {}
            }
            worker = Thread({
                try {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                } catch (_: Throwable) {}
                val frameSamples = 3840 // 80ms @ 48kHz mono
                val ditherPcm = ShortArray(frameSamples) { i ->
                    if ((i and 1) == 0) 1.toShort() else (-1).toShort()
                }
                while (!stopped) {
                    if (paused) {
                        synchronized(keepAliveLock) {
                            if (paused && !stopped) {
                                try {
                                    keepAliveLock.wait(250L)
                                } catch (_: InterruptedException) {
                                } catch (_: Throwable) {}
                            }
                        }
                        continue
                    }
                    val wrote = try {
                        if (track.state == AudioTrack.STATE_INITIALIZED) {
                            track.write(ditherPcm, 0, ditherPcm.size, AudioTrack.WRITE_BLOCKING)
                        } else {
                            -1
                        }
                    } catch (_: Throwable) {
                        -1
                    }
                    if (wrote < 0 && !stopped) {
                        try { Thread.sleep(40L) } catch (_: Throwable) {}
                    }
                }
            }, "auris_usb_keepalive").apply {
                isDaemon = true
                start()
            }
        }

        fun pause() {
            paused = true
            try {
                if (track.state == AudioTrack.STATE_INITIALIZED && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    track.pause()
                }
            } catch (_: Throwable) {}
            synchronized(keepAliveLock) {
                keepAliveLock.notifyAll()
            }
        }

        fun resume() {
            paused = false
            try {
                if (track.state == AudioTrack.STATE_INITIALIZED && track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    track.play()
                }
            } catch (_: Throwable) {}
            synchronized(keepAliveLock) {
                keepAliveLock.notifyAll()
            }
        }

        fun release() {
            stopped = true
            paused = true
            try {
                if (track.state == AudioTrack.STATE_INITIALIZED) {
                    track.pause()
                    track.flush()
                    track.stop()
                }
            } catch (_: Throwable) {}
            synchronized(keepAliveLock) {
                keepAliveLock.notifyAll()
            }
            try {
                worker.join(250L)
            } catch (_: Throwable) {}
            try {
                track.release()
            } catch (_: Throwable) {}
        }
    }

    private fun createAndStartUsbAudioFlingerKeepAlive(): UsbAudioFlingerKeepAlive? {
        return try {
            val sampleRate = 48000
            val frames = 9600 // 200ms stream ring
            val byteSize = frames * 2
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(byteSize)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val fmt = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
            val track = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(byteSize.coerceAtLeast(minBuf))
                    .build()
            } else {
                @Suppress("DEPRECATION")
                AudioTrack(
                    attrs,
                    fmt,
                    byteSize.coerceAtLeast(minBuf),
                    AudioTrack.MODE_STREAM,
                    AudioManager.AUDIO_SESSION_ID_GENERATE
                )
            }
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                try { track.release() } catch (_: Throwable) {}
                return null
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                val internalOut = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
                    ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE }
                if (internalOut != null) {
                    track.setPreferredDevice(internalOut)
                }
            }
            // Minimal non-zero volume prevents AudioFlinger zero-gain silence standby while keeping +/-1 LSB (-156 dBFS) inaudible
            track.setVolume(0.0005f)
            UsbAudioFlingerKeepAlive(track, initialPaused = isPaused)
        } catch (_: Throwable) {
            null
        }
    }

    private fun releaseUsbKeepAliveTrack(track: UsbAudioFlingerKeepAlive?) {
        track?.release()
    }

    private fun abortAttemptSinkResources(
        state: PlaybackPipelineState,
        resources: PlaybackSessionResources,
        sessionTelemetry: SessionTelemetryState
    ) {
        try { state.activeNativeAAudio?.abortWrites() } catch (_: Exception) {}
        try { state.activeUsbDacEngine?.abortWrites() } catch (_: Exception) {}
        val usbRef = state.activeUsbDacEngine
        val keepAliveRef = state.usbKeepAliveTrack
        detachSinkRefsFromLock(state.activeTrack, state.activeNativeAAudio, usbRef, keepAliveRef)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sessionTelemetry.appliedUsbMixerAttr?.let { (attrs, dev) ->
                try { audioManager.clearPreferredMixerAttributes(attrs, dev) } catch (_: Exception) {}
            }
            sessionTelemetry.appliedUsbMixerAttr = null
        }
        try { state.activeNativeAAudio?.release() } catch (_: Exception) {}
        try { usbGenericDriverManager?.closeSessionIfMatches(usbRef) } catch (_: Exception) {}
        releaseUsbKeepAliveTrack(keepAliveRef)
        try { state.activeTrack?.pause(); state.activeTrack?.flush(); state.activeTrack?.stop(); state.activeTrack?.release() } catch (_: Exception) {}
        state.activeNativeAAudio = null
        state.activeTrack = null
        state.activeUsbDacEngine = null
        state.usbKeepAliveTrack = null
        sessionTelemetry.activeNativeAAudio = null
        sessionTelemetry.activeTrack = null
        sessionTelemetry.activeUsbDacEngine = null
        resources.activeNativeAAudio = null
        resources.activeTrack = null
        resources.activeUsbDacEngine = null
        resources.usbKeepAliveTrack = null
    }

    private fun teardownAttemptSink(
        state: PlaybackPipelineState,
        resources: PlaybackSessionResources,
        sessionTelemetry: SessionTelemetryState,
        isNaturalEosDrain: Boolean
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sessionTelemetry.appliedUsbMixerAttr?.let { (attrs, dev) ->
                try { audioManager.clearPreferredMixerAttributes(attrs, dev) } catch (_: Exception) {}
            }
            sessionTelemetry.appliedUsbMixerAttr = null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            state.localDeviceCallback?.let { cb ->
                try { audioManager.unregisterAudioDeviceCallback(cb) } catch (_: Exception) {}
            }
            state.localDeviceCallback = null
            resources.localDeviceCallback = null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            state.localRoutingListener?.let { listener ->
                try { state.activeTrack?.removeOnRoutingChangedListener(listener) } catch (_: Exception) {}
            }
            state.localRoutingListener = null
            resources.localRoutingListener = null
        }
        val usbRef = state.activeUsbDacEngine
        val keepAliveRef = state.usbKeepAliveTrack
        detachSinkRefsFromLock(state.activeTrack, state.activeNativeAAudio, usbRef, keepAliveRef)
        val natToHandle = state.activeNativeAAudio
        val parkedWarm = if (isNaturalEosDrain && !state.isDsdSource && state.usedAAudio && natToHandle != null) {
            parkWarmAAudioIfEligible(natToHandle, state.warmSignature, state.lastBurstMultiplier)
        } else {
            false
        }
        if (!parkedWarm) {
            if (!isNaturalEosDrain) {
                try { natToHandle?.abortWrites() } catch (_: Exception) {}
            }
            try { natToHandle?.release() } catch (_: Exception) {}
        }
        if (usbRef != null) {
            if (!isNaturalEosDrain) {
                try { usbRef.abortWrites() } catch (_: Exception) {}
            }
            try { usbGenericDriverManager?.closeSessionIfMatches(usbRef) } catch (_: Exception) {}
        }
        releaseUsbKeepAliveTrack(keepAliveRef)
        try {
            state.activeTrack?.let { at ->
                if (!isNaturalEosDrain && at.state == AudioTrack.STATE_INITIALIZED) {
                    at.pause()
                    at.flush()
                    at.stop()
                }
                at.release()
            }
        } catch (_: Exception) {}
        state.activeNativeAAudio = null
        state.activeTrack = null
        state.activeUsbDacEngine = null
        state.usbKeepAliveTrack = null
        sessionTelemetry.activeNativeAAudio = null
        sessionTelemetry.activeTrack = null
        sessionTelemetry.activeUsbDacEngine = null
        resources.activeNativeAAudio = null
        resources.activeTrack = null
        resources.activeUsbDacEngine = null
        resources.usbKeepAliveTrack = null
    }

    private fun reconfigureDsdStateToCalibratedPcm(
        state: PlaybackPipelineState,
        sessionTelemetry: SessionTelemetryState,
        preferredMode: DsdPlaybackMode,
        noiseShapingMode: AdaptiveNoiseShapingMode = AdaptiveNoiseShapingMode.MODERATE,
        reason: String? = null
    ) {
        val andeSrc = state.andeSource ?: return
        val engineSettings = AudiophileSettings(
            dsdPlaybackMode = preferredMode,
            adaptiveNoiseShapingMode = noiseShapingMode
        )
        val targetDevice = resolvePreferredTargetDevice(engineSettings.routingPreference, engineSettings.outputEngine)
        val halNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
        val isUsbTarget = isUsbDevice(targetDevice)
        val isBtTarget = isBluetoothAudioDevice(targetDevice)
        val deviceRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            targetDevice?.sampleRates ?: intArrayOf()
        } else intArrayOf()
        val deviceEncs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            targetDevice?.encodings ?: intArrayOf()
        } else intArrayOf()
        val planned = DirectHalManager.planDsdOutput(
            dsdSampleRateHz = state.dsdSampleRateHz,
            dsdMultiplier = state.dsdMultiplier,
            preferredMode = preferredMode,
            outputEngine = engineSettings.outputEngine,
            isProcessingActive = true,
            isSoftwareVolumeUnity = false,
            usbSupportsRawDsd = false,
            usbRawDsdRatesHz = intArrayOf(),
            usbPcmRatesHz = intArrayOf(),
            usbMaxPcmBitDepth = 32,
            deviceEncodings = deviceEncs,
            deviceSampleRatesHz = deviceRates,
            isBluetoothRoute = isBtTarget,
            isUsbRoute = isUsbTarget,
            halNativeRateHz = halNativeRate,
            apiLevel = Build.VERSION.SDK_INT
        )
        andeSrc.configureDsdOutput(planned.andeDsdMode, planned.targetSampleRateHz, false)
        andeSrc.setDsdNoiseShapingMode(noiseShapingModeToInt(noiseShapingMode))
        andeSrc.seekUs(currentPositionUs.coerceAtLeast(0L))
        state.sampleRate = andeSrc.currentSampleRate
        state.pcmEncoding = andeSrc.currentEncoding
        state.curPreferredEncoding = planned.targetAndroidEncoding
        state.curRequestedSinkRate = planned.targetSampleRateHz
        state.targetOutputEncoding = planned.targetAndroidEncoding
        state.actualSinkSampleRate = planned.targetSampleRateHz
        state.trueSourceBitDepth = 32
        state.isDsdPassthroughActive = false
        state.isDopActive = false
        state.isNativeDsdActive = false
        state.aaudioDsdSilenceMode = planned.aaudioSilenceMode
        state.usbDsdStreamMode = planned.usbStreamMode
        state.dsdSignalLabel = planned.signalLabel
        state.dsdPlanReason = reason ?: planned.reason
        state.decoderEngineLabel = "ANDE Native DSD (${planned.signalLabel})"
        state.preRolledFrames.clear()
        val refillBuf = ByteArray(NativeDecodeEngine.MAX_PACKET_BYTES)
        var accum = 0L
        for (i in 0 until 24) {
            val n = andeSrc.readPacket(refillBuf, waitMs = if (i == 0) 25 else 5)
            if (n <= 0) {
                if (n == -1) state.pendingPreRollEos = true
                break
            }
            state.preRolledFrames.addLast(PreRolledPcmFrame(refillBuf.copyOf(n), andeSrc.currentPtsUs, 0))
            accum += n.toLong()
            if (accum >= 65536L) break
        }
        sessionTelemetry.sampleRate = state.sampleRate
        sessionTelemetry.pcmEncoding = state.pcmEncoding
        sessionTelemetry.curPreferredEncoding = state.curPreferredEncoding
        sessionTelemetry.targetOutputEncoding = state.targetOutputEncoding
        sessionTelemetry.actualSinkSampleRate = state.actualSinkSampleRate
        sessionTelemetry.isDsdPassthroughActive = false
        sessionTelemetry.isDopActive = false
        sessionTelemetry.isNativeDsdActive = false
        sessionTelemetry.dsdSignalLabel = state.dsdSignalLabel
        sessionTelemetry.dsdPlanReason = state.dsdPlanReason
        sessionTelemetry.decoderEngine = state.decoderEngineLabel
    }

    private fun resetExtractorAndPipelineForRecovery(
        dspProcessor: DspProcessor,
        state: PlaybackPipelineState,
        clearPendingSeek: Boolean,
        dspSettings: () -> DspSettings = { DspSettings() },
        stemSettings: () -> StemSettings = { StemSettings() },
        speedConfig: () -> SpeedConfig = { SpeedConfig() },
        audiophileSettings: () -> AudiophileSettings = { AudiophileSettings() },
        isUnityVolume: () -> Boolean = { true },
        sessionTelemetry: SessionTelemetryState? = null
    ) {
        val andeSrc = state.andeSource
        if (andeSrc != null) {
            if (state.isDsdSource) {
                val engineSettings = audiophileSettings()
                val curDsp = dspSettings()
                val curStems = stemSettings()
                val curSpeed = speedConfig()
                val isSpeedCustom = abs(curSpeed.speed - 1.0f) > 0.005f || !curSpeed.pitchLock
                val targetDevice = resolvePreferredTargetDevice(engineSettings.routingPreference, engineSettings.outputEngine)
                val halNativeRate = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48000
                val isUsbTarget = isUsbDevice(targetDevice)
                val isBtTarget = isBluetoothAudioDevice(targetDevice)
                val deviceRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) targetDevice?.sampleRates ?: intArrayOf() else intArrayOf()
                val deviceEncs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) targetDevice?.encodings ?: intArrayOf() else intArrayOf()
                val usbCaps = if (engineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB) {
                    usbGenericDriverManager?.inspectCapabilitiesForConnectedDac()
                } else null
                val processingActive = curDsp.isMasterDspEnabled ||
                    (curStems.isEnabled && curStems.modifiesPcm) ||
                    dspProcessor.isAurisSoundActiveOrRamping() ||
                    engineSettings.isAurisSoundEnabled ||
                    isSpeedCustom
                val softVolUnity = engineSettings.bypassAndroidVolume || isUnityVolume() ||
                    (engineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB && engineSettings.isGenericUsbHardwareVolumeEnabled)
                val planned = DirectHalManager.planDsdOutput(
                    dsdSampleRateHz = state.dsdSampleRateHz,
                    dsdMultiplier = state.dsdMultiplier,
                    preferredMode = engineSettings.dsdPlaybackMode,
                    outputEngine = engineSettings.outputEngine,
                    isProcessingActive = processingActive,
                    isSoftwareVolumeUnity = softVolUnity,
                    usbSupportsRawDsd = usbCaps?.supportsDsdOrRawData == true,
                    usbRawDsdRatesHz = usbCaps?.rawDsdRatesHz?.toIntArray() ?: intArrayOf(),
                    usbPcmRatesHz = usbCaps?.sampleRatesHz?.toIntArray() ?: intArrayOf(),
                    usbMaxPcmBitDepth = usbCaps?.bitDepths?.maxOrNull() ?: 32,
                    deviceEncodings = deviceEncs,
                    deviceSampleRatesHz = deviceRates,
                    isBluetoothRoute = isBtTarget,
                    isUsbRoute = isUsbTarget || (engineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB),
                    halNativeRateHz = halNativeRate,
                    apiLevel = Build.VERSION.SDK_INT
                )
                andeSrc.configureDsdOutput(planned.andeDsdMode, planned.targetSampleRateHz, false)
                andeSrc.setDsdNoiseShapingMode(noiseShapingModeToInt(engineSettings.adaptiveNoiseShapingMode))
                andeSrc.seekUs(currentPositionUs.coerceAtLeast(0L))
                state.sampleRate = andeSrc.currentSampleRate
                state.pcmEncoding = andeSrc.currentEncoding
                state.curPreferredEncoding = planned.targetAndroidEncoding
                state.curRequestedSinkRate = planned.targetSampleRateHz
                state.targetOutputEncoding = planned.targetAndroidEncoding
                state.actualSinkSampleRate = planned.targetSampleRateHz
                state.trueSourceBitDepth = if (planned.isPassthrough) 1 else 32
                state.isSpeedCustom = isSpeedCustom
                state.isDsdPassthroughActive = planned.isPassthrough
                state.isDopActive = planned.isDop
                state.isNativeDsdActive = planned.isNativeDsd
                state.aaudioDsdSilenceMode = planned.aaudioSilenceMode
                state.usbDsdStreamMode = planned.usbStreamMode
                state.dsdSignalLabel = planned.signalLabel
                state.dsdPlanReason = planned.reason
                state.lastDsdMode = engineSettings.dsdPlaybackMode
                state.lastNoiseShapingMode = engineSettings.adaptiveNoiseShapingMode
                state.decoderEngineLabel = "ANDE Native DSD (${planned.signalLabel})"
                sessionTelemetry?.let { tel ->
                    tel.sampleRate = state.sampleRate
                    tel.pcmEncoding = state.pcmEncoding
                    tel.curPreferredEncoding = state.curPreferredEncoding
                    tel.isDsdPassthroughActive = state.isDsdPassthroughActive
                    tel.isDopActive = state.isDopActive
                    tel.isNativeDsdActive = state.isNativeDsdActive
                    tel.dsdSignalLabel = state.dsdSignalLabel
                    tel.dsdPlanReason = state.dsdPlanReason
                    tel.decoderEngine = state.decoderEngineLabel
                }
            } else {
                andeSrc.seekUs(currentPositionUs.coerceAtLeast(0L))
            }
        } else {
            state.extractor?.seekTo(currentPositionUs.coerceAtLeast(0L), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            state.codec?.flush()
        }
        state.resamplerState.reset()
        state.wsolaStretcher.reset()
        state.noiseShaper.reset()
        state.lastReportedHeardPosMs = 0L
        dspProcessor.reset()
        stemProcessor.reset()
        state.preRolledFrames.clear()
        state.inputEosSent = false
        state.pendingPreRollEos = false
        if (andeSrc != null && state.isDsdSource) {
            val refillBuf = ByteArray(NativeDecodeEngine.MAX_PACKET_BYTES)
            var accum = 0L
            for (i in 0 until 24) {
                val n = andeSrc.readPacket(refillBuf, waitMs = if (i == 0) 25 else 5)
                if (n <= 0) {
                    if (n == -1) state.pendingPreRollEos = true
                    break
                }
                state.preRolledFrames.addLast(PreRolledPcmFrame(refillBuf.copyOf(n), andeSrc.currentPtsUs, 0))
                accum += n.toLong()
                if (accum >= 65536L) break
            }
        }
        if (clearPendingSeek) {
            pendingSeekUs = null
        }
    }

    private fun cleanupSessionResources(
        res: PlaybackSessionResources,
        dspProcessor: DspProcessor
    ) {
        val sessionTelemetry = res.sessionTelemetry
        val activeTrack = res.activeTrack
        val activeNativeAAudio = res.activeNativeAAudio
        val activeUsbGeneric = res.activeUsbDacEngine
        val usbKeepAlive = res.usbKeepAliveTrack
        val localRoutingListener = res.localRoutingListener
        val localDeviceCallback = res.localDeviceCallback
        val localMixerListener = res.localMixerListener
        val codec = res.codec
        val extractor = res.extractor
        val andeSource = res.andeSource

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            sessionTelemetry.appliedUsbMixerAttr?.let { (attrs, dev) ->
                try { audioManager.clearPreferredMixerAttributes(attrs, dev) } catch (_: Exception) {}
            }
            (localMixerListener as? AudioManager.OnPreferredMixerAttributesChangedListener)?.let { listener ->
                try { audioManager.removeOnPreferredMixerAttributesChangedListener(listener) } catch (_: Exception) {}
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            localDeviceCallback?.let { cb ->
                try { audioManager.unregisterAudioDeviceCallback(cb) } catch (_: Exception) {}
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            localRoutingListener?.let { listener ->
                try { activeTrack?.removeOnRoutingChangedListener(listener) } catch (_: Exception) {}
            }
        }
        synchronized(trackLock) {
            if (audioTrack === activeTrack) {
                audioTrack = null
                routingListener = null
            }
            if (nativeAAudio === activeNativeAAudio) {
                nativeAAudio = null
                aaudioDeviceCallback = null
            }
            if (activeUsbGeneric != null && activeUsbDacEngineRef === activeUsbGeneric) {
                activeUsbDacEngineRef = null
            }
            if (usbKeepAlive != null && usbKeepAliveTrack === usbKeepAlive) {
                usbKeepAliveTrack = null
            }
        }
        dspProcessor.resetAnalysis()
        val isParkedWarm = synchronized(warmNativeLock) {
            activeNativeAAudio != null && activeNativeAAudio === warmNativeAAudio
        }
        if (!isParkedWarm) {
            try { activeNativeAAudio?.abortWrites() } catch (_: Exception) {}
            try { activeNativeAAudio?.release() } catch (_: Exception) {}
        }
        if (activeUsbGeneric != null) {
            try { activeUsbGeneric.abortWrites() } catch (_: Exception) {}
            try { usbGenericDriverManager?.closeSessionIfMatches(activeUsbGeneric) } catch (_: Exception) {}
        }
        releaseUsbKeepAliveTrack(usbKeepAlive)
        try {
            activeTrack?.let { at ->
                if (at.state == AudioTrack.STATE_INITIALIZED) {
                    at.pause()
                    at.flush()
                    at.stop()
                }
                at.release()
            }
        } catch (_: Exception) {}
        try { andeSource?.close() } catch (_: Exception) {}
        try { codec?.stop() } catch (_: Exception) {}
        try { codec?.release() } catch (_: Exception) {}
        try { extractor?.release() } catch (_: Exception) {}
    }

    private class PlaybackSessionResources(
        val sessionTelemetry: SessionTelemetryState
    ) {
        @Volatile var andeSource: AndeTrackSource? = null
        @Volatile var extractor: MediaExtractor? = null
        @Volatile var codec: MediaCodec? = null
        @Volatile var activeTrack: AudioTrack? = null
        @Volatile var activeNativeAAudio: NativeAAudioEngine? = null
        @Volatile var activeUsbDacEngine: NativeUsbDacEngine? = null
        @Volatile var usbKeepAliveTrack: UsbAudioFlingerKeepAlive? = null
        @Volatile var localRoutingListener: AudioRouting.OnRoutingChangedListener? = null
        @Volatile var localDeviceCallback: AudioDeviceCallback? = null
        @Volatile var localMixerListener: Any? = null
    }

    private fun openDataSource(extractor: MediaExtractor, track: Track): Boolean {
        val filePath = track.filePath
        val uriStr = track.uri

        if (filePath.isNotEmpty()) {
            try {
                if (filePath.startsWith("content://")) {
                    extractor.setDataSource(context, Uri.parse(filePath), null)
                    return true
                }
                val file = File(filePath)
                if (file.exists() && file.canRead()) {
                    extractor.setDataSource(filePath)
                    return true
                }
            } catch (e: Exception) {
                Log.w("AurisMediaDecoder", "Direct filePath open failed, trying URI fallback: $filePath", e)
            }
        }

        if (uriStr.isNotEmpty() && (uriStr.startsWith("content://") || uriStr.startsWith("file://"))) {
            return try {
                extractor.setDataSource(context, Uri.parse(uriStr), null)
                true
            } catch (e: Exception) {
                Log.e("AurisMediaDecoder", "URI fallback failed: $uriStr", e)
                false
            }
        }
        return false
    }

    private fun openConfiguredAudioCodec(
        mime: String,
        format: MediaFormat,
        requestFloatOutput: Boolean,
        originalHasPcmKey: Boolean,
        originalPcmEncoding: Int
    ): MediaCodec {
        if (requestFloatOutput) {
            var hiResCodec: MediaCodec? = null
            try {
                format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
                hiResCodec = MediaCodec.createDecoderByType(mime)
                hiResCodec.configure(format, null, null, 0)
                hiResCodec.start()
                return hiResCodec
            } catch (t: Throwable) {
                Log.d("AurisMediaDecoder", "Codec float output request rejected for $mime, using default PCM: ${t.message}")
                try { hiResCodec?.release() } catch (_: Exception) {}
                if (originalHasPcmKey) {
                    format.setInteger(MediaFormat.KEY_PCM_ENCODING, originalPcmEncoding)
                } else {
                    format.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                }
            }
        }
        return MediaCodec.createDecoderByType(mime).apply {
            configure(format, null, null, 0)
            start()
        }
    }

    private fun isLinearPcmOrGenericInt(encoding: Int, usedUsbGeneric: Boolean): Boolean {
        if (usedUsbGeneric) {
            return encoding == AudioFormat.ENCODING_PCM_16BIT ||
                encoding == 21 ||
                encoding == 22 ||
                encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED
        }
        return DirectHalManager.isLinearIntegerEncoding(encoding)
    }

    private fun encodingBitDepth(encoding: Int): Int {
        return when {
            encoding == NativeDecodeEngine.ENCODING_DSD -> 1
            encoding == AudioFormat.ENCODING_PCM_FLOAT -> 32
            encoding == 22 -> 32
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_32BIT -> 32
            encoding == 21 -> 24
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
            else -> 16
        }
    }

    private fun planOutputForEngine(
        engineSettings: AudiophileSettings,
        targetDevice: AudioDeviceInfo?,
        sourceSampleRate: Int,
        sourceBitDepth: Int,
        decodedEncoding: Int,
        halNativeRate: Int
    ): DirectHalManager.Companion.DeviceOutputTargetPlan {
        val deviceRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            targetDevice?.sampleRates ?: intArrayOf()
        } else intArrayOf()
        val deviceEncs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            targetDevice?.encodings ?: intArrayOf()
        } else intArrayOf()

        val isGenericUsb = engineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB
        val usbCaps = if (isGenericUsb) {
            usbGenericDriverManager?.inspectCapabilitiesForConnectedDac()
        } else null

        val effectiveRates = if (isGenericUsb && usbCaps != null) {
            val stdInRange = if (usbCaps.hasContinuousSampleRateRange && usbCaps.continuousMaxHz > usbCaps.continuousMinHz) {
                listOf(44100, 48000, 88200, 96000, 176400, 192000, 352800, 384000, 705600, 768000)
                    .filter { it in usbCaps.continuousMinHz..usbCaps.continuousMaxHz }
            } else emptyList()
            val merged = (usbCaps.sampleRatesHz + stdInRange + deviceRates.toList())
                .filter { it > 0 }
                .distinct()
                .sorted()
            if (merged.isNotEmpty()) merged.toIntArray() else deviceRates
        } else {
            deviceRates
        }

        val effectiveEncs = if (isGenericUsb && usbCaps != null && usbCaps.bitDepths.isNotEmpty()) {
            val mapped = buildList {
                if (usbCaps.bitDepths.any { it >= 32 }) {
                    add(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) AudioFormat.ENCODING_PCM_32BIT else 22)
                }
                if (usbCaps.bitDepths.any { it == 24 }) {
                    add(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) AudioFormat.ENCODING_PCM_24BIT_PACKED else 21)
                }
                if (usbCaps.bitDepths.any { it == 16 }) {
                    add(AudioFormat.ENCODING_PCM_16BIT)
                }
                addAll(deviceEncs.toList())
            }.filter { it != 0 }.distinct()
            if (mapped.isNotEmpty()) mapped.toIntArray() else deviceEncs
        } else {
            deviceEncs
        }

        val isUsbTarget = isGenericUsb || isUsbDevice(targetDevice)
        val isBtTarget = !isGenericUsb && isBluetoothAudioDevice(targetDevice)

        return DirectHalManager.planDeviceCapabilityDrivenOutput(
            sourceSampleRate = sourceSampleRate,
            sourceBitDepth = sourceBitDepth,
            decodedEncoding = decodedEncoding,
            deviceSampleRates = effectiveRates,
            deviceEncodings = effectiveEncs,
            halNativeRate = halNativeRate,
            isUsbDevice = isUsbTarget,
            isBluetoothDevice = isBtTarget,
            apiLevel = Build.VERSION.SDK_INT,
            preferRawPcm = engineSettings.isRawPcmEnabled
        )
    }

    private fun resolvePreferredTargetDevice(
        routingPref: AudioRoutingPreference = AudioRoutingPreference.AUTO,
        outputEngine: OutputEngineType = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE
    ): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val wiredAnalog = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                it.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
                it.type == AudioDeviceInfo.TYPE_AUX_LINE
        }
        val usbOut = outputs.firstOrNull { isUsbDevice(it) }
        val btOut = outputs.firstOrNull { isBluetoothAudioDevice(it) }
        val internalSpeaker = outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }

        when (outputEngine) {
            OutputEngineType.USB_DAC_NATIVE,
            OutputEngineType.USB_GENERIC_LIBUSB -> usbOut?.let { return it }
            OutputEngineType.BLUETOOTH_A2DP -> btOut?.let { return it }
            OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
            OutputEngineType.AUDIOTRACK_DIRECT -> Unit
        }

        when (routingPref) {
            AudioRoutingPreference.PREFER_USB_DAC -> usbOut?.let { return it }
            AudioRoutingPreference.PREFER_WIRED_ANALOG -> wiredAnalog?.let { return it }
            AudioRoutingPreference.PREFER_INTERNAL_SPEAKER -> internalSpeaker?.let { return it }
            AudioRoutingPreference.AUTO -> Unit
        }

        @Suppress("DEPRECATION")
        if (audioManager.isBluetoothA2dpOn) {
            btOut?.let { return it }
        }
        return usbOut
            ?: wiredAnalog
            ?: internalSpeaker
            ?: outputs.firstOrNull()
    }

    private fun isUsbDevice(dev: AudioDeviceInfo?): Boolean {
        if (dev == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return dev.type == AudioDeviceInfo.TYPE_USB_DEVICE ||
            dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
            dev.type == AudioDeviceInfo.TYPE_USB_ACCESSORY
    }

    private fun isWiredAnalogDevice(dev: AudioDeviceInfo?): Boolean {
        if (dev == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            dev.type == AudioDeviceInfo.TYPE_LINE_ANALOG ||
            dev.type == AudioDeviceInfo.TYPE_AUX_LINE
    }

    private fun isBluetoothAudioDevice(dev: AudioDeviceInfo?): Boolean {
        if (dev == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            dev.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
            dev.type == AudioDeviceInfo.TYPE_HEARING_AID
    }

    private fun decodeBufferToNormalizedFloats(
        frameBuffer: java.nio.ByteBuffer,
        frameSize: Int,
        pcmEncoding: Int,
        floatScratch: FloatArray,
        byteScratch: ByteArray,
        onGrowFloatScratch: (FloatArray) -> Unit,
        onGrowByteScratch: (ByteArray) -> Unit
    ): Int {
        var fBuf = floatScratch
        return when {
            pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT -> {
                val count = frameSize / 4
                if (fBuf.size < count) {
                    fBuf = FloatArray(count * 2)
                    onGrowFloatScratch(fBuf)
                }
                frameBuffer.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(fBuf, 0, count)
                count
            }
            pcmEncoding == 22 || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && pcmEncoding == AudioFormat.ENCODING_PCM_32BIT) -> {
                val count = frameSize / 4
                if (fBuf.size < count) {
                    fBuf = FloatArray(count * 2)
                    onGrowFloatScratch(fBuf)
                }
                val intBuf = frameBuffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
                for (i in 0 until count) {
                    fBuf[i] = (intBuf.get().toDouble() / 2147483648.0).toFloat()
                }
                count
            }
            pcmEncoding == 21 || pcmEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED || (frameSize % 3 == 0 && frameSize % 2 != 0) -> {
                val count = frameSize / 3
                if (fBuf.size < count) {
                    fBuf = FloatArray(count * 2)
                    onGrowFloatScratch(fBuf)
                }
                var bBuf = byteScratch
                if (bBuf.size < frameSize) {
                    bBuf = ByteArray(frameSize * 2)
                    onGrowByteScratch(bBuf)
                }
                frameBuffer.get(bBuf, 0, frameSize)
                for (i in 0 until count) {
                    val bIdx = i * 3
                    val s24 = (bBuf[bIdx + 2].toInt() shl 16) or
                        ((bBuf[bIdx + 1].toInt() and 0xFF) shl 8) or
                        (bBuf[bIdx].toInt() and 0xFF)
                    fBuf[i] = s24 / 8388608.0f
                }
                count
            }
            else -> {
                val count = frameSize / 2
                if (fBuf.size < count) {
                    fBuf = FloatArray(count * 2)
                    onGrowFloatScratch(fBuf)
                }
                val shortBuf = frameBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                for (i in 0 until count) {
                    fBuf[i] = shortBuf.get() / 32768.0f
                }
                count
            }
        }
    }

    private fun noiseShapingModeToInt(mode: AdaptiveNoiseShapingMode): Int = when (mode) {
        AdaptiveNoiseShapingMode.OFF -> 0
        AdaptiveNoiseShapingMode.MODERATE -> 1
        AdaptiveNoiseShapingMode.PSYCHOACOUSTIC -> 2
    }

    private fun bytesPerSampleForEncoding(encoding: Int): Int = when {
        encoding == AudioFormat.ENCODING_PCM_FLOAT || encoding == 22 -> 4
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_32BIT -> 4
        encoding == 21 || encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> 3
        else -> 2
    }

    private fun computeSinkQueueDelayMs(state: PlaybackPipelineState): Long {
        val sr = state.actualSinkSampleRate.coerceAtLeast(8000).toLong()
        return when {
            state.usedUsbGeneric -> {
                val uSnap = state.activeUsbDacEngine?.getTelemetry()
                uSnap?.estimatedLatencyMs?.toLong()?.coerceIn(0L, 2500L) ?: state.cachedSinkQueueDelayMs
            }
            state.usedAAudio -> {
                val natSnap = state.activeNativeAAudio?.getTelemetry()
                natSnap?.outputLatencyMs?.toLong()?.coerceIn(0L, 2500L) ?: state.cachedSinkQueueDelayMs
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && state.activeTrack != null -> {
                val at = state.activeTrack!!
                val headFrames = try {
                    if (at.state == AudioTrack.STATE_INITIALIZED) (at.playbackHeadPosition.toLong() and 0xFFFFFFFFL) else 0L
                } catch (_: Throwable) {
                    0L
                }
                val written = state.audioTrackFramesWritten
                val maxCapFrames = at.bufferSizeInFrames.toLong().coerceAtLeast(512L) * 2L
                val unreadFrames = if (written >= headFrames) {
                    (written - headFrames).coerceIn(0L, maxCapFrames)
                } else {
                    (at.bufferSizeInFrames.toLong() / 2L).coerceAtLeast(0L)
                }
                val bufferMs = (unreadFrames * 1000L) / sr
                val routed = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) at.routedDevice else null
                } catch (_: Throwable) {
                    null
                }
                val btExtraMs = if (isBluetoothAudioDevice(routed)) 150L else 0L
                (bufferMs + btExtraMs).coerceIn(0L, 2500L)
            }
            else -> 0L
        }
    }

    private fun writeFloatsToSink(
        floats: FloatArray,
        sampleCount: Int,
        dstEncoding: Int,
        applyTpdfDither: Boolean,
        noiseShapingMode: AdaptiveNoiseShapingMode,
        noiseShaper: AdaptiveNoiseShaper,
        ditherRng: TpdfDitherRng,
        usedAAudio: Boolean,
        nativeEngine: NativeAAudioEngine?,
        audioTrack: AudioTrack?,
        usedUsbGeneric: Boolean = false,
        usbDacEngine: NativeUsbDacEngine? = null,
        shortScratch: ShortArray,
        byteScratch: ByteArray,
        onGrowShortScratch: (ShortArray) -> Unit,
        onGrowByteScratch: (ByteArray) -> Unit,
        spectralObservatory: SpectralObservatoryEngine? = null,
        sinkSampleRate: Int = 48000,
        sinkChannels: Int = 2,
        onAudioTrackFramesWritten: (Long) -> Unit = {}
    ): Int {
        if (sampleCount <= 0) return 0
        val chCount = sinkChannels.coerceIn(1, 8)
        val frameCount = sampleCount / chCount
        when {
            dstEncoding == AudioFormat.ENCODING_PCM_FLOAT -> {
                spectralObservatory?.pushInterleavedFloats(
                    point = SpectralSourcePoint.OUTPUT_STREAM,
                    interleaved = floats,
                    sampleCount = sampleCount,
                    sampleRateHz = sinkSampleRate,
                    bitDepth = 32,
                    channels = sinkChannels
                )
                return if (usedUsbGeneric && usbDacEngine != null) {
                    val outBytes = sampleCount * 4
                    var bBuf = byteScratch
                    if (bBuf.size < outBytes) {
                        bBuf = ByteArray(outBytes * 2)
                        onGrowByteScratch(bBuf)
                    }
                    packFloatsToPcm32Le(floats, sampleCount, bBuf)
                    usbDacEngine.writeBytes(bBuf, 0, outBytes)
                } else if (usedAAudio && nativeEngine != null) {
                    nativeEngine.writeFloats(floats, 0, sampleCount)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioTrack != null) {
                    val res = audioTrack.write(floats, 0, sampleCount, AudioTrack.WRITE_BLOCKING)
                    if (res > 0) onAudioTrackFramesWritten((res / chCount).toLong())
                    res
                } else 0
            }
            (usedUsbGeneric || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) &&
                (dstEncoding == 22 || dstEncoding == AudioFormat.ENCODING_PCM_32BIT) -> {
                val outBytes = sampleCount * 4
                var bBuf = byteScratch
                if (bBuf.size < outBytes) {
                    bBuf = ByteArray(outBytes * 2)
                    onGrowByteScratch(bBuf)
                }
                if (applyTpdfDither && noiseShapingMode != AdaptiveNoiseShapingMode.OFF) {
                    noiseShaper.quantizeToPcm32From24BitShapedLe(
                        floatSamples = floats,
                        frameCount = frameCount,
                        channels = chCount,
                        sampleRateHz = sinkSampleRate,
                        mode = noiseShapingMode,
                        applyQuantizationDither = true,
                        ditherNextUnit = { ditherRng.nextUniformHalf().toDouble() },
                        outBytes = bBuf
                    )
                } else {
                    packFloatsToPcm32Le(floats, sampleCount, bBuf)
                }
                spectralObservatory?.pushPackedBytes(
                    point = SpectralSourcePoint.OUTPUT_STREAM,
                    bytes = bBuf,
                    offsetBytes = 0,
                    byteCount = outBytes,
                    encoding = dstEncoding,
                    sampleRateHz = sinkSampleRate,
                    channels = sinkChannels
                )
                return if (usedUsbGeneric && usbDacEngine != null) {
                    usbDacEngine.writeBytes(bBuf, 0, outBytes)
                } else if (usedAAudio && nativeEngine != null) {
                    nativeEngine.writeBytes(bBuf, 0, outBytes)
                } else {
                    val res = audioTrack?.write(bBuf, 0, outBytes, AudioTrack.WRITE_BLOCKING) ?: 0
                    if (res > 0) onAudioTrackFramesWritten((res / (chCount * 4)).toLong())
                    res
                }
            }
            (usedUsbGeneric || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) &&
                (dstEncoding == 21 || dstEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) -> {
                val outBytes = sampleCount * 3
                var bBuf = byteScratch
                if (bBuf.size < outBytes) {
                    bBuf = ByteArray(outBytes * 2)
                    onGrowByteScratch(bBuf)
                }
                if (applyTpdfDither) {
                    noiseShaper.quantizeToPcm24PackedLe(
                        floatSamples = floats,
                        frameCount = frameCount,
                        channels = chCount,
                        sampleRateHz = sinkSampleRate,
                        mode = noiseShapingMode,
                        applyQuantizationDither = true,
                        ditherNextUnit = { ditherRng.nextUniformHalf().toDouble() },
                        outBytes = bBuf
                    )
                } else {
                    packFloatsToPcm24PackedLe(floats, sampleCount, bBuf)
                }
                spectralObservatory?.pushPackedBytes(
                    point = SpectralSourcePoint.OUTPUT_STREAM,
                    bytes = bBuf,
                    offsetBytes = 0,
                    byteCount = outBytes,
                    encoding = dstEncoding,
                    sampleRateHz = sinkSampleRate,
                    channels = sinkChannels
                )
                return if (usedUsbGeneric && usbDacEngine != null) {
                    usbDacEngine.writeBytes(bBuf, 0, outBytes)
                } else if (usedAAudio && nativeEngine != null) {
                    nativeEngine.writeBytes(bBuf, 0, outBytes)
                } else {
                    val res = audioTrack?.write(bBuf, 0, outBytes, AudioTrack.WRITE_BLOCKING) ?: 0
                    if (res > 0) onAudioTrackFramesWritten((res / (chCount * 3)).toLong())
                    res
                }
            }
            else -> {
                var sBuf = shortScratch
                if (sBuf.size < sampleCount) {
                    sBuf = ShortArray(sampleCount * 2)
                    onGrowShortScratch(sBuf)
                }
                noiseShaper.quantizeToPcm16Shorts(
                    floatSamples = floats,
                    frameCount = frameCount,
                    channels = chCount,
                    sampleRateHz = sinkSampleRate,
                    mode = noiseShapingMode,
                    applyQuantizationDither = applyTpdfDither,
                    ditherNextUnit = { ditherRng.nextUniformHalf().toDouble() },
                    outShorts = sBuf
                )
                spectralObservatory?.pushShorts(
                    point = SpectralSourcePoint.OUTPUT_STREAM,
                    shorts = sBuf,
                    sampleCount = sampleCount,
                    sampleRateHz = sinkSampleRate,
                    bitDepth = 16,
                    channels = sinkChannels
                )
                return if (usedUsbGeneric && usbDacEngine != null) {
                    val outBytes = sampleCount * 2
                    var bBuf = byteScratch
                    if (bBuf.size < outBytes) {
                        bBuf = ByteArray(outBytes * 2)
                        onGrowByteScratch(bBuf)
                    }
                    for (i in 0 until sampleCount) {
                        val v = sBuf[i].toInt()
                        bBuf[i * 2] = (v and 0xFF).toByte()
                        bBuf[i * 2 + 1] = ((v ushr 8) and 0xFF).toByte()
                    }
                    usbDacEngine.writeBytes(bBuf, 0, outBytes)
                } else if (usedAAudio && nativeEngine != null) {
                    nativeEngine.writeShorts(sBuf, 0, sampleCount)
                } else {
                    val res = audioTrack?.write(sBuf, 0, sampleCount) ?: 0
                    if (res > 0) onAudioTrackFramesWritten((res / chCount).toLong())
                    res
                }
            }
        }
    }

    private fun writeHighResBypassBuffer(
        outputBuffer: java.nio.ByteBuffer,
        byteCount: Int,
        srcEncoding: Int,
        dstEncoding: Int,
        srcChannels: Int,
        dstChannels: Int = 2,
        sinkSampleRate: Int = 48000,
        usedAAudio: Boolean,
        nativeEngine: NativeAAudioEngine?,
        audioTrack: AudioTrack?,
        usedUsbGeneric: Boolean = false,
        usbDacEngine: NativeUsbDacEngine? = null,
        floatScratch: FloatArray,
        byteScratch: ByteArray,
        onGrowFloatScratch: (FloatArray) -> Unit,
        onGrowByteScratch: (ByteArray) -> Unit,
        spectralObservatory: SpectralObservatoryEngine? = null,
        onAudioTrackFramesWritten: (Long) -> Unit = {}
    ): Int {
        // Direct raw passthrough if source & destination encodings and channels match cleanly
        if (srcEncoding == dstEncoding &&
            srcChannels == dstChannels &&
            dstEncoding != AudioFormat.ENCODING_PCM_FLOAT
        ) {
            var bytesBuf = byteScratch
            if (bytesBuf.size < byteCount) {
                bytesBuf = ByteArray(byteCount * 2)
                onGrowByteScratch(bytesBuf)
            }
            outputBuffer.get(bytesBuf, 0, byteCount)
            spectralObservatory?.pushPackedBytes(
                point = SpectralSourcePoint.OUTPUT_STREAM,
                bytes = bytesBuf,
                offsetBytes = 0,
                byteCount = byteCount,
                encoding = dstEncoding,
                sampleRateHz = sinkSampleRate,
                channels = dstChannels
            )
            return when {
                usedUsbGeneric && usbDacEngine != null ->
                    usbDacEngine.writeBytes(bytesBuf, 0, byteCount)
                usedAAudio && nativeEngine != null ->
                    nativeEngine.writeBytes(bytesBuf, 0, byteCount)
                else -> {
                    val res = audioTrack?.write(bytesBuf, 0, byteCount, AudioTrack.WRITE_BLOCKING) ?: 0
                    if (res > 0) {
                        val fb = (dstChannels.coerceAtLeast(1) * bytesPerSampleForEncoding(dstEncoding)).coerceAtLeast(1)
                        onAudioTrackFramesWritten((res / fb).toLong())
                    }
                    res
                }
            }
        }

        // Lossless MSB-aligned integer bit-depth widening (16->24, 16->32, 24->32) without float conversion or dither
        if (srcChannels == dstChannels &&
            isLinearPcmOrGenericInt(srcEncoding, usedUsbGeneric) &&
            isLinearPcmOrGenericInt(dstEncoding, usedUsbGeneric) &&
            encodingBitDepth(srcEncoding) < encodingBitDepth(dstEncoding)
        ) {
            var srcBuf = byteScratch
            if (srcBuf.size < byteCount) {
                srcBuf = ByteArray(byteCount * 2)
                onGrowByteScratch(srcBuf)
            }
            outputBuffer.get(srcBuf, 0, byteCount)
            val widenedBytes = widenLinearIntegerPcmLe(
                srcBytes = srcBuf,
                srcByteCount = byteCount,
                srcBits = encodingBitDepth(srcEncoding),
                dstBits = encodingBitDepth(dstEncoding)
            )
            spectralObservatory?.pushPackedBytes(
                point = SpectralSourcePoint.OUTPUT_STREAM,
                bytes = widenedBytes,
                offsetBytes = 0,
                byteCount = widenedBytes.size,
                encoding = dstEncoding,
                sampleRateHz = sinkSampleRate,
                channels = dstChannels
            )
            return when {
                usedUsbGeneric && usbDacEngine != null ->
                    usbDacEngine.writeBytes(widenedBytes, 0, widenedBytes.size)
                usedAAudio && nativeEngine != null ->
                    nativeEngine.writeBytes(widenedBytes, 0, widenedBytes.size)
                else -> {
                    val res = audioTrack?.write(widenedBytes, 0, widenedBytes.size, AudioTrack.WRITE_BLOCKING) ?: 0
                    if (res > 0) {
                        val fb = (dstChannels.coerceAtLeast(1) * bytesPerSampleForEncoding(dstEncoding)).coerceAtLeast(1)
                        onAudioTrackFramesWritten((res / fb).toLong())
                    }
                    res
                }
            }
        }

        // Convert incoming high-res PCM into canonical normalized float array (exact 24-bit mantissa)
        val totalSrcSamples: Int
        var floatsBuf = floatScratch
        when {
            srcEncoding == AudioFormat.ENCODING_PCM_FLOAT -> {
                totalSrcSamples = byteCount / 4
                if (floatsBuf.size < totalSrcSamples) {
                    floatsBuf = FloatArray(totalSrcSamples * 2)
                    onGrowFloatScratch(floatsBuf)
                }
                outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floatsBuf, 0, totalSrcSamples)
            }
            srcEncoding == 22 || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && srcEncoding == AudioFormat.ENCODING_PCM_32BIT) -> {
                totalSrcSamples = byteCount / 4
                if (floatsBuf.size < totalSrcSamples) {
                    floatsBuf = FloatArray(totalSrcSamples * 2)
                    onGrowFloatScratch(floatsBuf)
                }
                val intBuf = outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
                for (i in 0 until totalSrcSamples) {
                    floatsBuf[i] = (intBuf.get().toDouble() / 2147483648.0).toFloat()
                }
            }
            else -> {
                // 24-bit packed (3 bytes LE)
                totalSrcSamples = byteCount / 3
                if (floatsBuf.size < totalSrcSamples) {
                    floatsBuf = FloatArray(totalSrcSamples * 2)
                    onGrowFloatScratch(floatsBuf)
                }
                var bytesBuf = byteScratch
                if (bytesBuf.size < byteCount) {
                    bytesBuf = ByteArray(byteCount * 2)
                    onGrowByteScratch(bytesBuf)
                }
                outputBuffer.get(bytesBuf, 0, byteCount)
                for (i in 0 until totalSrcSamples) {
                    val b = i * 3
                    val s24 = (bytesBuf[b + 2].toInt() shl 16) or
                        ((bytesBuf[b + 1].toInt() and 0xFF) shl 8) or
                        (bytesBuf[b].toInt() and 0xFF)
                    floatsBuf[i] = s24 / 8388608.0f
                }
            }
        }

        val stereoFloats: FloatArray
        val stereoLen: Int
        if (srcChannels == 2 && dstChannels == 2) {
            stereoFloats = floatsBuf
            stereoLen = totalSrcSamples
        } else if (dstChannels == 1) {
            stereoFloats = downmixFloatToMono(floatsBuf, totalSrcSamples, srcChannels)
            stereoLen = stereoFloats.size
        } else {
            stereoFloats = downmixFloatToStereo(floatsBuf, totalSrcSamples, srcChannels)
            stereoLen = stereoFloats.size
        }

        if (dstEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            spectralObservatory?.pushInterleavedFloats(
                point = SpectralSourcePoint.OUTPUT_STREAM,
                interleaved = stereoFloats,
                sampleCount = stereoLen,
                sampleRateHz = sinkSampleRate,
                bitDepth = 32,
                channels = dstChannels
            )
            return if (usedUsbGeneric && usbDacEngine != null) {
                val outBytes = stereoLen * 4
                var bytesBuf = byteScratch
                if (bytesBuf.size < outBytes) {
                    bytesBuf = ByteArray(outBytes * 2)
                    onGrowByteScratch(bytesBuf)
                }
                packFloatsToPcm32Le(stereoFloats, stereoLen, bytesBuf)
                usbDacEngine.writeBytes(bytesBuf, 0, outBytes)
            } else if (usedAAudio && nativeEngine != null) {
                nativeEngine.writeFloats(stereoFloats, 0, stereoLen)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioTrack != null) {
                val res = audioTrack.write(stereoFloats, 0, stereoLen, AudioTrack.WRITE_BLOCKING)
                if (res > 0) onAudioTrackFramesWritten((res / dstChannels.coerceAtLeast(1)).toLong())
                res
            } else 0
        }

        if ((usedUsbGeneric || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) &&
            (dstEncoding == 22 || dstEncoding == AudioFormat.ENCODING_PCM_32BIT)
        ) {
            val outBytes = stereoLen * 4
            var bytesBuf = byteScratch
            if (bytesBuf.size < outBytes) {
                bytesBuf = ByteArray(outBytes * 2)
                onGrowByteScratch(bytesBuf)
            }
            packFloatsToPcm32Le(stereoFloats, stereoLen, bytesBuf)
            spectralObservatory?.pushPackedBytes(
                point = SpectralSourcePoint.OUTPUT_STREAM,
                bytes = bytesBuf,
                offsetBytes = 0,
                byteCount = outBytes,
                encoding = dstEncoding,
                sampleRateHz = sinkSampleRate,
                channels = dstChannels
            )
            return if (usedUsbGeneric && usbDacEngine != null) {
                usbDacEngine.writeBytes(bytesBuf, 0, outBytes)
            } else if (usedAAudio && nativeEngine != null) {
                nativeEngine.writeBytes(bytesBuf, 0, outBytes)
            } else {
                val res = audioTrack?.write(bytesBuf, 0, outBytes, AudioTrack.WRITE_BLOCKING) ?: 0
                if (res > 0) onAudioTrackFramesWritten((res / (dstChannels.coerceAtLeast(1) * 4)).toLong())
                res
            }
        }

        // Destination ENCODING_PCM_24BIT_PACKED
        val outBytes = stereoLen * 3
        var bytesBuf = byteScratch
        if (bytesBuf.size < outBytes) {
            bytesBuf = ByteArray(outBytes * 2)
            onGrowByteScratch(bytesBuf)
        }
        packFloatsToPcm24PackedLe(stereoFloats, stereoLen, bytesBuf)
        spectralObservatory?.pushPackedBytes(
            point = SpectralSourcePoint.OUTPUT_STREAM,
            bytes = bytesBuf,
            offsetBytes = 0,
            byteCount = outBytes,
            encoding = dstEncoding,
            sampleRateHz = sinkSampleRate,
            channels = dstChannels
        )
        return if (usedUsbGeneric && usbDacEngine != null) {
            usbDacEngine.writeBytes(bytesBuf, 0, outBytes)
        } else if (usedAAudio && nativeEngine != null) {
            nativeEngine.writeBytes(bytesBuf, 0, outBytes)
        } else {
            val res = audioTrack?.write(bytesBuf, 0, outBytes, AudioTrack.WRITE_BLOCKING) ?: 0
            if (res > 0) onAudioTrackFramesWritten((res / (dstChannels.coerceAtLeast(1) * 3)).toLong())
            res
        }
    }

    private fun writeStereoShortsToSink(
        stereoPcm: ShortArray,
        stereoSize: Int,
        dstEncoding: Int,
        usedAAudio: Boolean,
        nativeEngine: NativeAAudioEngine?,
        audioTrack: AudioTrack?,
        floatScratch: FloatArray,
        byteScratch: ByteArray,
        onGrowFloatScratch: (FloatArray) -> Unit,
        onGrowByteScratch: (ByteArray) -> Unit
    ): Int {
        if (stereoSize <= 0) return 0
        when {
            dstEncoding == AudioFormat.ENCODING_PCM_FLOAT -> {
                var floatsBuf = floatScratch
                if (floatsBuf.size < stereoSize) {
                    floatsBuf = FloatArray(stereoSize * 2)
                    onGrowFloatScratch(floatsBuf)
                }
                for (i in 0 until stereoSize) {
                    floatsBuf[i] = stereoPcm[i] / 32768f
                }
                return if (usedAAudio && nativeEngine != null) {
                    nativeEngine.writeFloats(floatsBuf, 0, stereoSize)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && audioTrack != null) {
                    audioTrack.write(floatsBuf, 0, stereoSize, AudioTrack.WRITE_BLOCKING)
                } else 0
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                dstEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                val neededBytes = stereoSize * 3
                var bytesBuf = byteScratch
                if (bytesBuf.size < neededBytes) {
                    bytesBuf = ByteArray(neededBytes * 2)
                    onGrowByteScratch(bytesBuf)
                }
                for (i in 0 until stereoSize) {
                    val s = stereoPcm[i].toInt() shl 8
                    val b = i * 3
                    bytesBuf[b] = (s and 0xFF).toByte()
                    bytesBuf[b + 1] = ((s shr 8) and 0xFF).toByte()
                    bytesBuf[b + 2] = ((s shr 16) and 0xFF).toByte()
                }
                return if (usedAAudio && nativeEngine != null) {
                    nativeEngine.writeBytes(bytesBuf, 0, neededBytes)
                } else {
                    audioTrack?.write(bytesBuf, 0, neededBytes, AudioTrack.WRITE_BLOCKING) ?: 0
                }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                dstEncoding == AudioFormat.ENCODING_PCM_32BIT -> {
                val neededBytes = stereoSize * 4
                var bytesBuf = byteScratch
                if (bytesBuf.size < neededBytes) {
                    bytesBuf = ByteArray(neededBytes * 2)
                    onGrowByteScratch(bytesBuf)
                }
                for (i in 0 until stereoSize) {
                    val s = stereoPcm[i].toInt() shl 16
                    val b = i * 4
                    bytesBuf[b] = (s and 0xFF).toByte()
                    bytesBuf[b + 1] = ((s shr 8) and 0xFF).toByte()
                    bytesBuf[b + 2] = ((s shr 16) and 0xFF).toByte()
                    bytesBuf[b + 3] = ((s shr 24) and 0xFF).toByte()
                }
                return if (usedAAudio && nativeEngine != null) {
                    nativeEngine.writeBytes(bytesBuf, 0, neededBytes)
                } else {
                    audioTrack?.write(bytesBuf, 0, neededBytes, AudioTrack.WRITE_BLOCKING) ?: 0
                }
            }
            else -> {
                return if (usedAAudio && nativeEngine != null) {
                    nativeEngine.writeShorts(stereoPcm, 0, stereoSize)
                } else {
                    audioTrack?.write(stereoPcm, 0, stereoSize) ?: 0
                }
            }
        }
    }

    private data class BuiltAudioTrack(
        val audioTrack: AudioTrack,
        val sampleRate: Int,
        val encoding: Int
    )

    private fun findUsbBitPerfectMixerAttributes(
        audioManager: AudioManager,
        usbDevice: AudioDeviceInfo,
        targetRate: Int,
        preferredEncoding: Int
    ): AudioMixerAttributes? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        return try {
            val attrs = audioManager.getSupportedMixerAttributes(usbDevice)
                .filter { it.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT }
            // Match exact source sampleRate and stereo channel mask first
            val rateMatched = attrs.filter {
                it.format.sampleRate == targetRate &&
                    (it.format.channelMask == AudioFormat.CHANNEL_OUT_STEREO || it.format.channelCount == 2)
            }
            rateMatched.firstOrNull { it.format.encoding == preferredEncoding }
                ?: rateMatched.firstOrNull { it.format.encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED }
                ?: rateMatched.firstOrNull { it.format.encoding == AudioFormat.ENCODING_PCM_32BIT }
                ?: rateMatched.firstOrNull { it.format.encoding == AudioFormat.ENCODING_PCM_FLOAT }
                ?: rateMatched.firstOrNull { it.format.encoding == AudioFormat.ENCODING_PCM_16BIT }
        } catch (t: Throwable) {
            Log.d("AurisMediaDecoder", "getSupportedMixerAttributes unavailable: ${t.message}")
            null
        }
    }

    private fun bytesPerStereoFrame(encoding: Int): Int {
        return when {
            encoding == AudioFormat.ENCODING_PCM_FLOAT -> 8
            encoding == 22 -> 8
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_32BIT -> 8
            encoding == 21 -> 6
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> 6
            encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> 6
            else -> 4
        }
    }

    private fun buildAudioTrackWithFallback(
        requestedRate: Int,
        preferredEncoding: Int,
        preferredDevice: AudioDeviceInfo?,
        multiplier: Int,
        targetBufferFrames: Int = 512,
        requestedPerfModeInt: Int,
        isRawPcmEnabled: Boolean = true,
        isBluetoothTarget: Boolean = false,
        isUsbTarget: Boolean = false,
        halNativeRate: Int = 48000,
        usbBitPerfectMixerAttr: AudioMixerAttributes? = null,
        onAppliedMixerAttr: (AudioAttributes, AudioDeviceInfo, AudioMixerAttributes) -> Unit = { _, _, _ -> },
        onBitPerfectRejected: (String) -> Unit = {}
    ): BuiltAudioTrack {
        val attrBuilder = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        if (isRawPcmEnabled && !isBluetoothTarget) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                attrBuilder.setHapticChannelsMuted(true)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
                attrBuilder.setSpatializationBehavior(AudioAttributes.SPATIALIZATION_BEHAVIOR_NEVER)
                attrBuilder.setIsContentSpatialized(false)
            }
        }
        val attributes = attrBuilder.build()

        // Android 14+ official Bit-Perfect USB DAC AudioMixerAttributes path
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            usbBitPerfectMixerAttr != null &&
            preferredDevice != null
        ) {
            try {
                val applied = audioManager.setPreferredMixerAttributes(
                    attributes,
                    preferredDevice,
                    usbBitPerfectMixerAttr
                )
                if (applied) {
                    val bpFmt = usbBitPerfectMixerAttr.format
                    val minBuf = AudioTrack.getMinBufferSize(
                        bpFmt.sampleRate,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        bpFmt.encoding
                    ).coerceAtLeast(8192)
                    val bpFrameBytes = bytesPerStereoFrame(bpFmt.encoding)
                    val targetFrameBytes = targetBufferFrames.coerceAtLeast(64) * bpFrameBytes
                    val rawBufBytes = maxOf(minBuf * multiplier, targetFrameBytes).coerceAtLeast(8192)
                    val bufBytes = ((rawBufBytes + bpFrameBytes - 1) / bpFrameBytes) * bpFrameBytes
                    val track = AudioTrack.Builder()
                        .setAudioAttributes(attributes)
                        .setAudioFormat(bpFmt)
                        .setBufferSizeInBytes(bufBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                        .build()
                    if (track.state == AudioTrack.STATE_INITIALIZED) {
                        track.setPreferredDevice(preferredDevice)
                        onAppliedMixerAttr(attributes, preferredDevice, usbBitPerfectMixerAttr)
                        return BuiltAudioTrack(track, bpFmt.sampleRate, bpFmt.encoding)
                    } else {
                        track.release()
                        throw IllegalStateException("AudioTrack BIT_PERFECT entered uninitialized state")
                    }
                } else {
                    onBitPerfectRejected("AudioManager.setPreferredMixerAttributes() returned false for ${usbBitPerfectMixerAttr.format.sampleRate} Hz.")
                }
            } catch (t: Throwable) {
                try {
                    audioManager.clearPreferredMixerAttributes(attributes, preferredDevice)
                } catch (_: Throwable) {}
                onBitPerfectRejected("USB BIT_PERFECT AudioTrack setup failed: ${t.message ?: "rejected by HAL"}")
                Log.w("AurisMediaDecoder", "USB BIT_PERFECT AudioTrack setup failed, falling back cleanly: ${t.message}")
            }
        }

        val clampedRate = requestedRate.coerceIn(8000, 768000)
        // For RAW PCM on HAL-native-rate non-Bluetooth paths, request LOW_LATENCY to select Android's
        // AudioFlinger FAST / RAW thread; keep PERFORMANCE_MODE_NONE for hi-res (>48 kHz) or non-native-rate USB.
        val allowRawLowLatency = DirectHalManager.shouldRequestRawLowLatencyTrack(
            isRawPcmEnabled = isRawPcmEnabled,
            isBluetoothDevice = isBluetoothTarget,
            isUsbDevice = isUsbTarget,
            targetSampleRateHz = clampedRate,
            halNativeRateHz = halNativeRate
        )
        val primaryPerfModeInt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            if (allowRawLowLatency) {
                AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
            } else if (requestedPerfModeInt == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY &&
                (clampedRate > 48000 || preferredDevice != null)
            ) {
                AudioTrack.PERFORMANCE_MODE_NONE
            } else {
                requestedPerfModeInt
            }
        } else {
            requestedPerfModeInt
        }

        val preferIntCandidatesFirst = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            (preferredEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED ||
                preferredEncoding == AudioFormat.ENCODING_PCM_32BIT)

        fun MutableList<Pair<Int, Int>>.addRateEncodingCandidates(rate: Int) {
            add(rate to preferredEncoding)
            if (preferredEncoding != AudioFormat.ENCODING_PCM_16BIT) {
                if (preferIntCandidatesFirst) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        add(rate to AudioFormat.ENCODING_PCM_24BIT_PACKED)
                        add(rate to AudioFormat.ENCODING_PCM_32BIT)
                    }
                    add(rate to AudioFormat.ENCODING_PCM_FLOAT)
                } else {
                    add(rate to AudioFormat.ENCODING_PCM_FLOAT)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        add(rate to AudioFormat.ENCODING_PCM_32BIT)
                        add(rate to AudioFormat.ENCODING_PCM_24BIT_PACKED)
                    }
                }
            }
            add(rate to AudioFormat.ENCODING_PCM_16BIT)
        }

        // Source-Match first: when targeting an integer hi-res DAC encoding, try integer formats (24-bit Packed / 32-bit Int)
        // before PCM_FLOAT, and step down cleanly through 384k -> 192k -> 96k -> 48k -> 44.1k.
        val candidates = buildList {
            addRateEncodingCandidates(clampedRate)
            for (fallbackRate in intArrayOf(768000, 705600, 384000, 192000, 96000)) {
                if (clampedRate > fallbackRate) {
                    addRateEncodingCandidates(fallbackRate)
                }
            }
            if (preferredEncoding != AudioFormat.ENCODING_PCM_16BIT) {
                add(48000 to AudioFormat.ENCODING_PCM_FLOAT)
            }
            add(48000 to AudioFormat.ENCODING_PCM_16BIT)
            add(44100 to AudioFormat.ENCODING_PCM_16BIT)
        }.distinct()

        var lastException: Exception? = null
        for ((rate, enc) in candidates) {
            val perfCandidates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val basePerf = if (rate == clampedRate) {
                    primaryPerfModeInt
                } else if (rate > 48000 && primaryPerfModeInt == AudioTrack.PERFORMANCE_MODE_LOW_LATENCY) {
                    AudioTrack.PERFORMANCE_MODE_NONE
                } else {
                    primaryPerfModeInt
                }
                if (basePerf != AudioTrack.PERFORMANCE_MODE_NONE) {
                    listOf(basePerf, AudioTrack.PERFORMANCE_MODE_NONE)
                } else {
                    listOf(basePerf)
                }
            } else {
                listOf(primaryPerfModeInt)
            }

            for (perfModeCandidate in perfCandidates) {
                try {
                    val minBuf = AudioTrack.getMinBufferSize(
                        rate,
                        AudioFormat.CHANNEL_OUT_STEREO,
                        enc
                    ).coerceAtLeast(8192)
                    val frameBytes = bytesPerStereoFrame(enc)
                    val targetFrameBytes = targetBufferFrames.coerceAtLeast(64) * frameBytes
                    val rawBufBytes = maxOf(minBuf * multiplier, targetFrameBytes).coerceAtLeast(8192)
                    val bufBytes = ((rawBufBytes + frameBytes - 1) / frameBytes) * frameBytes

                    val fmt = AudioFormat.Builder()
                        .setEncoding(enc)
                        .setSampleRate(rate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()

                    val b = AudioTrack.Builder()
                        .setAudioAttributes(attributes)
                        .setAudioFormat(fmt)
                        .setBufferSizeInBytes(bufBytes)
                        .setTransferMode(AudioTrack.MODE_STREAM)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        b.setPerformanceMode(perfModeCandidate)
                    }
                    val track = b.build()
                    if (track.state != AudioTrack.STATE_INITIALIZED) {
                        track.release()
                        continue
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && preferredDevice != null) {
                        track.setPreferredDevice(preferredDevice)
                    }
                    return BuiltAudioTrack(track, rate, enc)
                } catch (e: Exception) {
                    lastException = e
                    Log.w("AurisMediaDecoder", "AudioTrack open failed at $rate Hz / enc=$enc / perf=$perfModeCandidate, trying fallback", e)
                }
            }
        }
        throw lastException ?: IllegalStateException("Unable to configure AudioTrack for output")
    }

    class TpdfDitherRng(seed: Int = 0x5A17C3E9) {
        private var state: Int = if (seed == 0) 0x6D2B79F5 else seed

        /**
         * Returns a fast uniform float in [-0.5f, +0.5f).
         */
        fun nextUniformHalf(): Float {
            var x = state
            x = x xor (x shl 13)
            x = x xor (x ushr 17)
            x = x xor (x shl 5)
            state = x
            // Use top 24 bits -> [0, 1) - 0.5
            val norm = ((x ushr 8) and 0xFFFFFF) / 16777216.0f
            return norm - 0.5f
        }

        /**
         * Triangular Probability Density Function dither sample in [-1.0f, +1.0f) LSB.
         */
        fun nextTpdfLsb(): Float = nextUniformHalf() + nextUniformHalf()
    }

    /**
     * Stateful anti-aliased Windowed-Sinc (Lanczos-3) 1024-phase polyphase LUT stereo float resampler.
     * - Eliminates per-sample trigonometric sin() calls and kernel/history truncation (radius up to 128).
     * - Pre-normalizes each phase row to exact unity DC gain and interpolates adjacent phases linearly.
     * - Maintains sub-sample phase continuity and full filter history across arbitrary chunk boundaries
     *   for buzz-free conversions up to 768 kHz -> 48/44.1/16 kHz.
     */
    class FloatStereoSincResampler {
        private var phase: Double = 0.0
        private var tailFrames: Int = 0
        private var tailL = FloatArray(DEFAULT_HISTORY_CAPACITY)
        private var tailR = FloatArray(DEFAULT_HISTORY_CAPACITY)
        private var scratchL = FloatArray(4096)
        private var scratchR = FloatArray(4096)

        private var cachedSrcRate: Int = 0
        private var cachedDstRate: Int = 0
        private var cachedRadius: Int = LANCZOS_A
        private var cachedTapsPerPhase: Int = LANCZOS_A * 2
        private var cachedLut: FloatArray = FloatArray(0)

        fun reset() {
            phase = 0.0
            tailFrames = 0
        }

        private fun ensurePolyphaseLut(srcRate: Int, dstRate: Int) {
            if (cachedSrcRate == srcRate && cachedDstRate == dstRate && cachedLut.isNotEmpty()) {
                return
            }
            val step = srcRate.toDouble() / dstRate.toDouble()
            val cutoffScale = if (step > 1.0) (0.94 / step) else 1.0
            val radius = kotlin.math.ceil(LANCZOS_A / cutoffScale).toInt().coerceIn(LANCZOS_A, MAX_KERNEL_RADIUS)
            val tapsPerPhase = radius * 2
            val table = FloatArray((PHASE_STEPS + 1) * tapsPerPhase)

            for (p in 0..PHASE_STEPS) {
                val frac = p.toDouble() / PHASE_STEPS.toDouble()
                val rowBase = p * tapsPerPhase
                var weightSum = 0.0
                for (t in 0 until tapsPerPhase) {
                    val kOffset = t - (radius - 1)
                    val x = (frac - kOffset.toDouble()) * cutoffScale
                    val w = lanczosKernel(x)
                    table[rowBase + t] = w.toFloat()
                    weightSum += w
                }
                if (weightSum > 1e-12) {
                    val invSum = (1.0 / weightSum).toFloat()
                    for (t in 0 until tapsPerPhase) {
                        table[rowBase + t] *= invSum
                    }
                }
            }

            cachedSrcRate = srcRate
            cachedDstRate = dstRate
            cachedRadius = radius
            cachedTapsPerPhase = tapsPerPhase
            cachedLut = table
        }

        fun resampleStereoFloats(
            input: FloatArray,
            inputSize: Int,
            srcRate: Int,
            dstRate: Int
        ): FloatArray {
            val srcFrames = inputSize / 2
            if (srcFrames <= 0 || srcRate <= 0 || dstRate <= 0 || srcRate == dstRate) {
                if (srcRate == dstRate) {
                    return input.copyOf(inputSize)
                }
                return FloatArray(0)
            }

            ensurePolyphaseLut(srcRate, dstRate)
            val step = srcRate.toDouble() / dstRate.toDouble()
            val radius = cachedRadius
            val tapsPerPhase = cachedTapsPerPhase
            val lut = cachedLut
            val leftOffset = radius - 1

            val combinedFrames = tailFrames + srcFrames
            if (scratchL.size < combinedFrames) {
                val newCap = maxOf(combinedFrames * 2, 4096)
                scratchL = FloatArray(newCap)
                scratchR = FloatArray(newCap)
            }
            for (i in 0 until tailFrames) {
                scratchL[i] = tailL[i]
                scratchR[i] = tailR[i]
            }
            for (i in 0 until srcFrames) {
                scratchL[tailFrames + i] = input[i * 2]
                scratchR[tailFrames + i] = input[i * 2 + 1]
            }

            val limitPos = (combinedFrames - radius).toDouble()
            if (limitPos <= phase) {
                if (tailL.size < combinedFrames) {
                    val cap = maxOf(combinedFrames * 2, DEFAULT_HISTORY_CAPACITY)
                    tailL = FloatArray(cap)
                    tailR = FloatArray(cap)
                }
                for (i in 0 until combinedFrames) {
                    tailL[i] = scratchL[i]
                    tailR[i] = scratchR[i]
                }
                tailFrames = combinedFrames
                return FloatArray(0)
            }

            val estOutFrames = (((limitPos - phase) / step).toInt() + 8).coerceAtLeast(16)
            var out = FloatArray(estOutFrames * 2)
            var outIdx = 0
            var pos = phase

            while (pos < limitPos) {
                val center = kotlin.math.floor(pos).toInt()
                val frac = pos - center.toDouble()
                val phaseScaled = frac * PHASE_STEPS
                val p0 = phaseScaled.toInt().coerceIn(0, PHASE_STEPS - 1)
                val alpha = (phaseScaled - p0).toFloat()
                val oneMinusAlpha = 1.0f - alpha
                val row0 = p0 * tapsPerPhase
                val row1 = (p0 + 1) * tapsPerPhase
                val kBase = center - leftOffset

                var sumL = 0.0f
                var sumR = 0.0f
                if (kBase >= 0 && kBase + tapsPerPhase <= combinedFrames) {
                    for (t in 0 until tapsPerPhase) {
                        val w = lut[row0 + t] * oneMinusAlpha + lut[row1 + t] * alpha
                        val k = kBase + t
                        sumL += scratchL[k] * w
                        sumR += scratchR[k] * w
                    }
                } else {
                    for (t in 0 until tapsPerPhase) {
                        val k = kBase + t
                        if (k in 0 until combinedFrames) {
                            val w = lut[row0 + t] * oneMinusAlpha + lut[row1 + t] * alpha
                            sumL += scratchL[k] * w
                            sumR += scratchR[k] * w
                        }
                    }
                }

                if (outIdx + 1 >= out.size) {
                    out = out.copyOf(out.size * 2)
                }
                out[outIdx++] = sumL.coerceIn(-1.0f, 1.0f)
                out[outIdx++] = sumR.coerceIn(-1.0f, 1.0f)
                pos += step
            }

            val baseConsume = (kotlin.math.floor(pos).toInt() - leftOffset).coerceAtLeast(0)
            val newTailCount = (combinedFrames - baseConsume).coerceAtLeast(0)
            if (tailL.size < newTailCount) {
                val newCap = maxOf(newTailCount * 2, DEFAULT_HISTORY_CAPACITY)
                tailL = FloatArray(newCap)
                tailR = FloatArray(newCap)
            }
            for (i in 0 until newTailCount) {
                tailL[i] = scratchL[baseConsume + i]
                tailR[i] = scratchR[baseConsume + i]
            }
            tailFrames = newTailCount
            phase = pos - baseConsume.toDouble()

            return if (outIdx == out.size) out else out.copyOf(outIdx)
        }

        fun flush(srcRate: Int, dstRate: Int): FloatArray {
            if (tailFrames <= 0 || srcRate <= 0 || dstRate <= 0 || srcRate == dstRate) {
                reset()
                return FloatArray(0)
            }
            ensurePolyphaseLut(srcRate, dstRate)
            val step = srcRate.toDouble() / dstRate.toDouble()
            val radius = cachedRadius
            val tapsPerPhase = cachedTapsPerPhase
            val lut = cachedLut
            val leftOffset = radius - 1

            var out = FloatArray((((tailFrames / step).toInt() + 16).coerceAtLeast(8)) * 2)
            var outIdx = 0
            var pos = phase
            while (pos < tailFrames.toDouble()) {
                val center = kotlin.math.floor(pos).toInt()
                val frac = pos - center.toDouble()
                val phaseScaled = frac * PHASE_STEPS
                val p0 = phaseScaled.toInt().coerceIn(0, PHASE_STEPS - 1)
                val alpha = (phaseScaled - p0).toFloat()
                val oneMinusAlpha = 1.0f - alpha
                val row0 = p0 * tapsPerPhase
                val row1 = (p0 + 1) * tapsPerPhase
                val kBase = center - leftOffset

                var sumL = 0.0f
                var sumR = 0.0f
                for (t in 0 until tapsPerPhase) {
                    val k = kBase + t
                    if (k in 0 until tailFrames) {
                        val w = lut[row0 + t] * oneMinusAlpha + lut[row1 + t] * alpha
                        sumL += tailL[k] * w
                        sumR += tailR[k] * w
                    }
                }
                if (outIdx + 1 >= out.size) {
                    out = out.copyOf(out.size * 2)
                }
                out[outIdx++] = sumL.coerceIn(-1.0f, 1.0f)
                out[outIdx++] = sumR.coerceIn(-1.0f, 1.0f)
                pos += step
            }
            reset()
            return if (outIdx == out.size) out else out.copyOf(outIdx)
        }

        private fun lanczosKernel(x: Double): Double {
            val ax = kotlin.math.abs(x)
            if (ax < 1e-9) return 1.0
            if (ax >= LANCZOS_A) return 0.0
            val piX = kotlin.math.PI * x
            val piXOverA = piX / LANCZOS_A
            return (kotlin.math.sin(piX) / piX) * (kotlin.math.sin(piXOverA) / piXOverA)
        }

        companion object {
            private const val LANCZOS_A = 3
            private const val PHASE_STEPS = 1024
            private const val MAX_KERNEL_RADIUS = 128
            private const val DEFAULT_HISTORY_CAPACITY = 512
        }
    }

    private fun isExternalAudioDevice(dev: AudioDeviceInfo?): Boolean {
        if (dev == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return false
        return when (dev.type) {
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG,
            AudioDeviceInfo.TYPE_AUX_LINE,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> true
            else -> false
        }
    }

    private fun resolveDeviceLabel(dev: AudioDeviceInfo?): String {
        if (dev == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return "Internal Speaker"
        val prod = dev.productName?.toString()?.takeIf { it.isNotBlank() }
        return when (dev.type) {
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_ACCESSORY -> prod ?: "External USB-C DAC"
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_LINE_ANALOG -> prod ?: "3.5mm Wired Output"
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> prod ?: "Bluetooth A2DP Sink"
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Internal Speaker"
            else -> prod ?: "Audio Sink (type ${dev.type})"
        }
    }

    private fun downmixToStereo(input: ShortArray, inputSize: Int, channels: Int): ShortArray {
        if (channels < 1) return input
        val frames = inputSize / channels
        val output = ShortArray(frames * 2)
        for (i in 0 until frames) {
            val inIdx = i * channels
            val outIdx = i * 2
            if (channels >= 6) {
                val l = input[inIdx].toFloat()
                val r = input[inIdx + 1].toFloat()
                val c = input[inIdx + 2].toFloat() * 0.707f
                val ls = input[inIdx + 4].toFloat() * 0.707f
                val rs = input[inIdx + 5].toFloat() * 0.707f

                output[outIdx] = (l + c + ls).coerceIn(-32767f, 32767f).toInt().toShort()
                output[outIdx + 1] = (r + c + rs).coerceIn(-32767f, 32767f).toInt().toShort()
            } else if (channels == 1) {
                output[outIdx] = input[inIdx]
                output[outIdx + 1] = input[inIdx]
            } else {
                output[outIdx] = input[inIdx]
                output[outIdx + 1] = input[inIdx + 1]
            }
        }
        return output
    }

    private fun downmixFloatToStereo(input: FloatArray, inputSize: Int, channels: Int): FloatArray {
        if (channels < 1) return input
        val frames = inputSize / channels
        val output = FloatArray(frames * 2)
        for (i in 0 until frames) {
            val inIdx = i * channels
            val outIdx = i * 2
            if (channels >= 6) {
                val l = input[inIdx]
                val r = input[inIdx + 1]
                val c = input[inIdx + 2] * 0.707f
                val ls = input[inIdx + 4] * 0.707f
                val rs = input[inIdx + 5] * 0.707f
                output[outIdx] = (l + c + ls).coerceIn(-1.0f, 1.0f)
                output[outIdx + 1] = (r + c + rs).coerceIn(-1.0f, 1.0f)
            } else if (channels == 1) {
                output[outIdx] = input[inIdx]
                output[outIdx + 1] = input[inIdx]
            } else {
                output[outIdx] = input[inIdx]
                output[outIdx + 1] = input[inIdx + 1]
            }
        }
        return output
    }

    fun setDuckGain(gain: Float) {
        currentDuckGain = gain.coerceIn(0f, 1f)
        synchronized(trackLock) {
            try {
                audioTrack?.setVolume(currentDuckGain)
            } catch (_: Exception) {}
            try {
                nativeAAudio?.setDuckGain(currentDuckGain)
            } catch (_: Exception) {}
            try {
                activeUsbDacEngineRef?.setDuckGain(currentDuckGain)
            } catch (_: Exception) {}
        }
    }

    fun seekTo(positionMs: Long) {
        val targetUs = positionMs * 1000L
        currentPositionUs = targetUs
        pendingSeekUs = targetUs
    }

    fun pause() {
        isPaused = true
        isPausedFlow.value = true
        synchronized(trackLock) {
            try {
                audioTrack?.pause()
            } catch (_: Exception) {}
            try {
                nativeAAudio?.pause()
            } catch (_: Exception) {}
            try {
                activeUsbDacEngineRef?.pause()
            } catch (_: Exception) {}
            try {
                usbKeepAliveTrack?.pause()
            } catch (_: Exception) {}
        }
    }

    fun resume() {
        isPaused = false
        synchronized(trackLock) {
            try {
                audioTrack?.play()
            } catch (_: Exception) {}
            try {
                nativeAAudio?.start()
            } catch (_: Exception) {}
            try {
                activeUsbDacEngineRef?.resume()
            } catch (_: Exception) {}
            try {
                usbKeepAliveTrack?.resume()
            } catch (_: Exception) {}
        }
        isPausedFlow.value = false
    }

    fun isNativeAAudioActive(): Boolean = synchronized(trackLock) {
        nativeAAudio != null
    }

    private fun applyLinearGainInPlace(buffer: FloatArray, count: Int, gainLinear: Float) {
        if (abs(gainLinear - 1.0f) <= 0.0005f || count <= 0) return
        val limit = minOf(count, buffer.size)
        for (i in 0 until limit) {
            val s = buffer[i]
            buffer[i] = if (s.isFinite()) (s * gainLinear).coerceIn(-16f, 16f) else 0f
        }
    }

    fun updatePlaybackSpeed(speed: Float, pitchLock: Boolean) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        activePlaybackSpeed = safeSpeed
        activePitchLock = pitchLock
    }

    private fun abortCurrentPlaybackWrites() {
        synchronized(trackLock) {
            try { nativeAAudio?.abortWrites() } catch (_: Exception) {}
            try { activeUsbDacEngineRef?.abortWrites() } catch (_: Exception) {}
            try {
                audioTrack?.let { at ->
                    if (at.state == AudioTrack.STATE_INITIALIZED) {
                        at.pause()
                        at.flush()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private fun releaseCurrentAudioTrack() {
        val usbToClose: NativeUsbDacEngine?
        val keepAliveToRelease: UsbAudioFlingerKeepAlive?
        synchronized(trackLock) {
            val at = audioTrack
            val nat = nativeAAudio
            usbToClose = activeUsbDacEngineRef
            keepAliveToRelease = usbKeepAliveTrack
            audioTrack = null
            nativeAAudio = null
            activeUsbDacEngineRef = null
            usbKeepAliveTrack = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                aaudioDeviceCallback?.let { cb ->
                    try { audioManager.unregisterAudioDeviceCallback(cb) } catch (_: Exception) {}
                }
            }
            aaudioDeviceCallback = null
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                routingListener?.let { listener ->
                    try { at?.removeOnRoutingChangedListener(listener) } catch (_: Exception) {}
                }
            }
            routingListener = null
            try { nat?.abortWrites() } catch (_: Exception) {}
            try { nat?.release() } catch (_: Exception) {}
            try { usbToClose?.abortWrites() } catch (_: Exception) {}
            try {
                if (at != null && at.state == AudioTrack.STATE_INITIALIZED) {
                    at.pause()
                    at.flush()
                    at.stop()
                }
                at?.release()
            } catch (_: Exception) {}
        }
        releaseUsbKeepAliveTrack(keepAliveToRelease)
        if (usbToClose != null) {
            try { usbGenericDriverManager?.closeSessionIfMatches(usbToClose) } catch (_: Exception) {}
        }
    }

    private fun downmixStereoShortsToMono(input: ShortArray, inputSize: Int): ShortArray {
        val frames = inputSize / 2
        val output = ShortArray(frames)
        for (i in 0 until frames) {
            val l = input[i * 2].toInt()
            val r = input[i * 2 + 1].toInt()
            output[i] = ((l + r) / 2).toShort()
        }
        return output
    }

    private fun downmixFloatToMono(input: FloatArray, inputSize: Int, channels: Int): FloatArray {
        val ch = channels.coerceAtLeast(1)
        val frames = inputSize / ch
        val output = FloatArray(frames)
        for (i in 0 until frames) {
            var sum = 0.0f
            val base = i * ch
            for (c in 0 until ch) {
                sum += input[base + c]
            }
            output[i] = (sum / ch.toFloat()).coerceIn(-1.0f, 1.0f)
        }
        return output
    }

    fun stop() {
        activeSessionId.incrementAndGet()
        isPaused = false
        isPausedFlow.value = false
        isPlaying = false
        pendingSeekUs = null
        clearPreloadedTrack()
        abortCurrentPlaybackWrites()
        playbackJob?.cancel()
        playbackJob = null
        releaseCurrentAudioTrack()
    }

    private fun emitLifecycleForSession(
        sessionId: Long,
        state: PlaybackLifecycleState,
        onLifecycleStateChanged: (PlaybackLifecycleState) -> Unit
    ) {
        if (activeSessionId.get() == sessionId) {
            onLifecycleStateChanged(state)
        }
    }

    private fun configureAudioTrackFallback(
        activeProfile: LatencyProfile,
        audioTrackMultiplier: Int,
        targetBufferFrames: Int = activeProfile.frames,
        requestedPerfModeOverride: Int? = null,
        curRequestedSinkRate: Int,
        curPreferredEncoding: Int,
        curIsUsbTarget: Boolean,
        curIsBtTarget: Boolean,
        curHalNativeRate: Int,
        isRawPcmEnabled: Boolean,
        curHasBpConfigs: Boolean,
        curUsbBpAttr: AudioMixerAttributes?,
        curTargetDevice: AudioDeviceInfo?,
        routingPreference: AudioRoutingPreference,
        sessionTelemetry: SessionTelemetryState
    ): BuiltAudioTrack {
        val requestedPerfModeInt = requestedPerfModeOverride ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            when (activeProfile) {
                LatencyProfile.ULTRA_LOW, LatencyProfile.LOW -> AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
                LatencyProfile.AUDIOPHILE_SAFE,
                LatencyProfile.EXCLUSIVE_HIGH,
                LatencyProfile.EXTENDED_BUFFER,
                LatencyProfile.STUDIO_4K,
                LatencyProfile.DEEP_8K,
                LatencyProfile.ULTRA_16K,
                LatencyProfile.MAX_32K -> AudioTrack.PERFORMANCE_MODE_NONE
                LatencyProfile.STABLE -> AudioTrack.PERFORMANCE_MODE_POWER_SAVING
            }
        } else 0

        val mixerState = sessionTelemetry.usbMixerState
        if (curIsUsbTarget) {
            mixerState.requestedMixerBehavior = if (curUsbBpAttr != null) {
                "BIT_PERFECT"
            } else if (!curHasBpConfigs) {
                "DEFAULT"
            } else {
                "BIT_PERFECT (Bypassed)"
            }
        }

        return buildAudioTrackWithFallback(
            requestedRate = curRequestedSinkRate,
            preferredEncoding = curPreferredEncoding,
            preferredDevice = if (curIsUsbTarget || routingPreference != AudioRoutingPreference.AUTO) curTargetDevice else null,
            multiplier = audioTrackMultiplier,
            targetBufferFrames = targetBufferFrames,
            requestedPerfModeInt = requestedPerfModeInt,
            isRawPcmEnabled = isRawPcmEnabled,
            isBluetoothTarget = curIsBtTarget,
            isUsbTarget = curIsUsbTarget,
            halNativeRate = curHalNativeRate,
            usbBitPerfectMixerAttr = curUsbBpAttr,
            onAppliedMixerAttr = { attr, dev, actualAttr ->
                sessionTelemetry.appliedUsbMixerAttr = attr to dev
                mixerState.channelMask = actualAttr.format.channelMask
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    try {
                        val verifiedPref = audioManager.getPreferredMixerAttributes(attr, dev)
                        val isPrefBp = verifiedPref?.mixerBehavior == AudioMixerAttributes.MIXER_BEHAVIOR_BIT_PERFECT
                        mixerState.frameworkPreferredBitPerfect = isPrefBp
                        if (isPrefBp && mixerState.listenerBehavior == "NONE") {
                            mixerState.listenerBehavior = "BIT_PERFECT"
                        }
                    } catch (_: Throwable) {}
                }
            },
            onBitPerfectRejected = { errMsg ->
                mixerState.fallbackReason = errMsg
                mixerState.frameworkPreferredBitPerfect = false
                mixerState.listenerConfirmedBitPerfect = false
                mixerState.listenerBehavior = "DEFAULT"
            }
        )
    }

    private fun findCurrentSinkDevice(
        usedAAudio: Boolean,
        activeNativeAAudio: NativeAAudioEngine?,
        activeTrack: AudioTrack?
    ): AudioDeviceInfo? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        if (usedAAudio && activeNativeAAudio != null) {
            val devId = activeNativeAAudio.getTelemetry()?.deviceId ?: 0
            if (devId > 0) {
                outputs.firstOrNull { it.id == devId }?.let { return it }
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            activeTrack?.routedDevice?.let { return it }
        }
        return outputs.firstOrNull { isExternalAudioDevice(it) }
            ?: outputs.firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER }
    }

    private fun emitSessionTelemetry(
        sessionId: Long,
        session: SessionTelemetryState,
        stateStr: String
    ) {
        if (activeSessionId.get() != sessionId) return
        val usedUsbGeneric = session.usedUsbGeneric
        val usbRef = session.activeUsbDacEngine
        val usedAAudio = session.usedAAudio
        val activeNatRef = session.activeNativeAAudio
        val atRef = session.activeTrack
        val routed = findCurrentSinkDevice(usedAAudio, activeNatRef, atRef)
        val routedIsUsb = usedUsbGeneric || isUsbDevice(routed)
        val routedIsBt = !usedUsbGeneric && isBluetoothAudioDevice(routed)

        val liveDsp = session.dspSettings()
        val liveStems = session.stemSettings()
        val bypassNow = !liveDsp.isMasterDspEnabled &&
            !(liveStems.isEnabled && liveStems.modifiesPcm) &&
            !session.aurisSoundActive()
        val activeOutRate = when {
            usedUsbGeneric && usbRef != null ->
                usbRef.getTelemetry()?.sampleRate?.takeIf { it > 0 } ?: session.actualSinkSampleRate
            usedAAudio && activeNatRef != null ->
                activeNatRef.getTelemetry()?.sampleRate?.takeIf { it > 0 } ?: session.actualSinkSampleRate
            else -> atRef?.sampleRate?.takeIf { it > 0 } ?: session.actualSinkSampleRate
        }
        val activeOutEnc = when {
            usedUsbGeneric && usbRef != null -> {
                val uSnap = usbRef.getTelemetry()
                when {
                    uSnap?.isRawDsdActive == true -> NativeDecodeEngine.ENCODING_DSD
                    uSnap?.subslotBytes == 4 -> 22
                    uSnap?.subslotBytes == 3 -> 21
                    uSnap?.subslotBytes == 2 -> AudioFormat.ENCODING_PCM_16BIT
                    else -> session.targetOutputEncoding
                }
            }
            usedAAudio && activeNatRef != null ->
                activeNatRef.getTelemetry()?.androidAudioEncoding ?: session.targetOutputEncoding
            else -> atRef?.audioFormat ?: session.targetOutputEncoding
        }
        val sampleRate = session.sampleRate
        val pcmEncoding = session.pcmEncoding
        val liveSettingsTel = session.audiophileSettings()
        val isDsdPassthroughNow = session.isDsdPassthroughActive
        val isSrcNow = !isDsdPassthroughNow && activeOutRate > 0 && sampleRate > 0 && activeOutRate != sampleRate
        val isDepthReducedNow = !isDsdPassthroughNow && maxOf(session.trackBitDepth, encodingBitDepth(pcmEncoding)) > encodingBitDepth(activeOutEnc)
        val isDspQuantizedNow = !isDsdPassthroughNow && (!bypassNow || isSrcNow) && activeOutEnc != AudioFormat.ENCODING_PCM_FLOAT
        val isExactNativePcmBypassNow = !session.isDsdSource && bypassNow && !isSrcNow && !isDepthReducedNow
        val shapingDecision = evaluateNoiseShapingDecision(
            mode = liveSettingsTel.adaptiveNoiseShapingMode,
            isDsdPassthrough = isDsdPassthroughNow,
            isDsdToPcmConversion = session.isDsdSource && !isDsdPassthroughNow,
            isExactNativePcmBypass = isExactNativePcmBypassNow,
            isBitDepthReduction = isDepthReducedNow,
            isDspQuantizationRequired = isDspQuantizedNow,
            sampleRateHz = activeOutRate.takeIf { it > 0 } ?: sampleRate.coerceAtLeast(44100)
        )
        val isDitherNow = shapingDecision.isDitherApplied || shapingDecision.isShapingApplied

        val mixerState = session.usbMixerState
        val streamActiveNow = (activeSessionId.get() == sessionId) && isPlaying && !isPaused
        val isLinearIntOut = isLinearPcmOrGenericInt(activeOutEnc, usedUsbGeneric)
        val rawRequested = session.isRawPcmRequested

        if (usedUsbGeneric && usbRef != null) {
            usbGenericDriverManager?.updateRuntimeTelemetry(bypassNow)
            val uSnap = usbRef.getTelemetry()
            if (uSnap != null) {
                session.onTelemetry(
                    StreamRuntimeTelemetry(
                        audioApi = "libusb (${uSnap.uacLabel})",
                        requestedSharingMode = "BIT_PERFECT",
                        actualSharingMode = if (bypassNow) "BIT_PERFECT" else "SHARED_DSP",
                        isMmapUsed = false,
                        requestedPerformanceMode = "ISOCHRONOUS",
                        actualPerformanceMode = if (uSnap.isAsyncMode) "ASYNC_FB" else "ADAPTIVE_ISO",
                        routedDeviceId = 0,
                        routedDeviceName = session.activeUsbGenericDeviceName,
                        routedDeviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) AudioDeviceInfo.TYPE_USB_DEVICE else 0,
                        requestedSampleRate = sampleRate,
                        actualSampleRate = uSnap.sampleRate.takeIf { it > 0 } ?: session.actualSinkSampleRate,
                        requestedChannelCount = 2,
                        actualChannelCount = uSnap.channels.coerceIn(1, 2),
                        requestedEncoding = session.curPreferredEncoding,
                        actualEncoding = activeOutEnc,
                        framesPerBurst = (uSnap.sampleRate.coerceAtLeast(8000) / uSnap.packetsPerSecond.coerceAtLeast(1)).coerceAtLeast(1),
                        bufferSizeInFrames = uSnap.ringFilledFrames,
                        bufferCapacityInFrames = (uSnap.sampleRate.coerceAtLeast(48000) / 8),
                        underrunCount = uSnap.underrunEvents.toInt(),
                        streamState = if (stateStr == "STARTED" && uSnap.isStreaming) "LIBUSB_STREAMING" else stateStr,
                        lastErrorCode = if (uSnap.lastLibusbError != 0) uSnap.lastLibusbError else session.lastErrorCode,
                        recoveryEvents = session.recoveryEvents,
                        isStreamActive = streamActiveNow,
                        mmapVerificationMode = 0,
                        nativeLoaded = NativeAAudioEngine.isNativeLoaded(),
                        isUsbRouted = true,
                        requestedMixerBehavior = "LIBUSB_UAC_DIRECT",
                        actualMixerBehavior = "LIBUSB_KERNEL_BYPASS",
                        mixerBehaviorVerifiedByListener = bypassNow,
                        frameworkPreferredConfirmedBitPerfect = bypassNow,
                        usbMixerChannelMask = AudioFormat.CHANNEL_OUT_STEREO,
                        usbFallbackReason = if (bypassNow) null else "Auris DSP active on userspace libusb stream.",
                        hardwareSampleRate = uSnap.sampleRate,
                        hardwareChannelCount = uSnap.channels,
                        hardwareFormat = activeOutEnc,
                        decoderOutputEncoding = pcmEncoding,
                        decoderChannelCount = session.channelCount,
                        isSampleRateConverted = isSrcNow,
                        isDitherActive = isDitherNow,
                        isRawPcmRequested = rawRequested,
                        isRawPcmActive = bypassNow && !isSrcNow,
                        rawPcmAuditReason = if (bypassNow && !isSrcNow) {
                            "Active: Userspace ${uSnap.uacLabel} isochronous PCM (${uSnap.pcmEncodingLabel}) bypassing Android AudioFlinger"
                        } else {
                            "Active: Userspace ${uSnap.uacLabel} libusb stream with Auris DSP/SRC"
                        },
                        outputLatencyMs = uSnap.estimatedLatencyMs,
                        decoderEngine = session.decoderEngine,
                        neonSimdActive = session.neonSimdActive,
                        isUsbGenericActive = true,
                        usbGenericSampleRate = uSnap.sampleRate,
                        usbGenericBitResolution = if (uSnap.isRawDsdActive) 1 else uSnap.bitResolution,
                        usbGenericSubslotBytes = uSnap.subslotBytes,
                        usbGenericUacLabel = uSnap.uacLabel,
                        usbGenericIsKtMicro = uSnap.isKtMicroQuirkApplied,
                        usbGenericIsoCompleted = uSnap.isoTransfersCompleted,
                        usbGenericIsoErrors = uSnap.isoTransferErrors,
                        isDsdPassthroughActive = session.isDsdPassthroughActive,
                        isDopActive = session.isDopActive || uSnap.isDopActive,
                        isNativeDsdActive = session.isNativeDsdActive || uSnap.isRawDsdActive,
                        dsdSampleRateHz = session.dsdSampleRateHz,
                        dsdMultiplier = session.dsdMultiplier,
                        dsdSignalLabel = session.dsdSignalLabel,
                        dsdPlanReason = session.dsdPlanReason,
                        noiseShapingModeLabel = shapingDecision.statusLabel,
                        isNoiseShapingApplied = shapingDecision.isShapingApplied
                    )
                )
                return
            }
        }

        if (usedAAudio && activeNatRef != null) {
            val snap = activeNatRef.getTelemetry()
            if (snap != null) {
                val aaudioExclusive = snap.actualSharingLabel == "EXCLUSIVE"
                val aaudioRawPath = rawRequested && !routedIsBt && bypassNow && isLinearIntOut && !isSrcNow &&
                    (aaudioExclusive || snap.actualPerfLabel == "LOW_LATENCY" || (routedIsUsb && snap.sampleRate > 48000))
                val aaudioRawReason = when {
                    routedIsBt -> "False: Bluetooth A2DP wireless codec path cannot carry uncompressed RAW PCM."
                    !rawRequested -> "Off: RAW PCM toggle disabled in Engine Settings."
                    !bypassNow -> "Bypassed: In-app DSP or 4-Stem Separation modifies PCM."
                    !isLinearIntOut -> "Inactive: Sink opened in 32-bit Float instead of linear integer PCM."
                    isSrcNow -> "Inactive: Sinc SRC converting ${sampleRate} Hz -> ${snap.sampleRate} Hz."
                    aaudioExclusive -> "Active: Linear Int PCM over AAudio EXCLUSIVE + OS Spatializer muted."
                    snap.actualPerfLabel == "LOW_LATENCY" -> "Active: Linear Int PCM on AAudio FAST/RAW thread (LOW_LATENCY, Spatializer muted)."
                    routedIsUsb && snap.sampleRate > 48000 -> "Active: High-res ${snap.sampleRate} Hz Linear Int PCM direct USB path."
                    else -> "Partial: Linear Int PCM on AAudio SHARED (${snap.actualPerfLabel}); FAST/RAW not granted by HAL."
                }
                val measuredOutputLatencyMs = snap.outputLatencyMs.takeIf { it > 0 }
                    ?: (((snap.bufferSizeInFrames.coerceAtLeast(snap.framesPerBurst) * 1000f) / snap.sampleRate.coerceAtLeast(8000)).roundToInt())
                session.onTelemetry(
                    StreamRuntimeTelemetry(
                        audioApi = "AAudio",
                        requestedSharingMode = snap.requestedSharingLabel,
                        actualSharingMode = snap.actualSharingLabel,
                        isMmapUsed = snap.isMMapUsed,
                        requestedPerformanceMode = session.requestedPerfStr,
                        actualPerformanceMode = snap.actualPerfLabel,
                        routedDeviceId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.id ?: snap.deviceId) else snap.deviceId,
                        routedDeviceName = resolveDeviceLabel(routed),
                        routedDeviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.type ?: 0) else 0,
                        requestedSampleRate = sampleRate,
                        actualSampleRate = snap.sampleRate,
                        requestedChannelCount = 2,
                        actualChannelCount = snap.channelCount,
                        requestedEncoding = session.curPreferredEncoding,
                        actualEncoding = snap.androidAudioEncoding,
                        framesPerBurst = snap.framesPerBurst.takeIf { it > 0 } ?: session.burstFrames,
                        bufferSizeInFrames = snap.bufferSizeInFrames,
                        bufferCapacityInFrames = snap.bufferCapacityInFrames,
                        underrunCount = snap.underrunCount,
                        streamState = if (stateStr == "STARTED") snap.streamStateLabel else stateStr,
                        lastErrorCode = if (snap.lastErrorCode != 0) snap.lastErrorCode else session.lastErrorCode,
                        recoveryEvents = session.recoveryEvents,
                        isStreamActive = streamActiveNow,
                        mmapVerificationMode = snap.mmapVerificationMode,
                        nativeLoaded = NativeAAudioEngine.isNativeLoaded(),
                        isUsbRouted = routedIsUsb,
                        requestedMixerBehavior = if (routedIsUsb) mixerState.requestedMixerBehavior else "NONE",
                        actualMixerBehavior = if (routedIsUsb) "DEFAULT" else "NONE",
                        mixerBehaviorVerifiedByListener = false,
                        frameworkPreferredConfirmedBitPerfect = false,
                        usbMixerChannelMask = mixerState.channelMask,
                        usbFallbackReason = if (routedIsUsb) mixerState.fallbackReason else null,
                        hardwareSampleRate = snap.hardwareSampleRate,
                        hardwareChannelCount = snap.hardwareChannelCount,
                        hardwareFormat = snap.hardwareFormat,
                        decoderOutputEncoding = pcmEncoding,
                        decoderChannelCount = session.channelCount,
                        isSampleRateConverted = isSrcNow,
                        isDitherActive = isDitherNow,
                        isRawPcmRequested = rawRequested,
                        isRawPcmActive = aaudioRawPath,
                        rawPcmAuditReason = aaudioRawReason,
                        outputLatencyMs = measuredOutputLatencyMs,
                        decoderEngine = session.decoderEngine,
                        neonSimdActive = session.neonSimdActive,
                        isDsdPassthroughActive = session.isDsdPassthroughActive,
                        isDopActive = session.isDopActive,
                        isNativeDsdActive = session.isNativeDsdActive,
                        dsdSampleRateHz = session.dsdSampleRateHz,
                        dsdMultiplier = session.dsdMultiplier,
                        dsdSignalLabel = session.dsdSignalLabel,
                        dsdPlanReason = session.dsdPlanReason,
                        noiseShapingModeLabel = shapingDecision.statusLabel,
                        isNoiseShapingApplied = shapingDecision.isShapingApplied
                    )
                )
                return
            }
        }

        val at = atRef ?: return
        val actualPerfStr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            when (at.performanceMode) {
                AudioTrack.PERFORMANCE_MODE_LOW_LATENCY -> "LOW_LATENCY"
                AudioTrack.PERFORMANCE_MODE_POWER_SAVING -> "POWER_SAVING"
                else -> "NONE"
            }
        } else {
            "NONE"
        }
        val actualBufFrames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) at.bufferSizeInFrames else 0
        val actualCapFrames = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) at.bufferCapacityInFrames else actualBufFrames
        val xruns = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) at.underrunCount else 0
        val effectiveActualBehavior = if (routedIsUsb) {
            if (session.appliedUsbMixerAttr != null && (mixerState.listenerConfirmedBitPerfect || mixerState.frameworkPreferredBitPerfect)) {
                "BIT_PERFECT"
            } else if (mixerState.listenerBehavior != "NONE") {
                mixerState.listenerBehavior
            } else {
                "DEFAULT"
            }
        } else {
            "NONE"
        }
        val atUsbBp = routedIsUsb && effectiveActualBehavior == "BIT_PERFECT"
        val atRawPath = rawRequested && !routedIsBt && bypassNow && isLinearIntOut && !isSrcNow &&
            (atUsbBp || actualPerfStr == "LOW_LATENCY" || (routedIsUsb && at.sampleRate > 48000))
        val atRawReason = when {
            routedIsBt -> "False: Bluetooth A2DP wireless codec path cannot carry uncompressed RAW PCM."
            !rawRequested -> "Off: RAW PCM toggle disabled in Engine Settings."
            !bypassNow -> "Bypassed: In-app DSP or 4-Stem Separation modifies PCM."
            !isLinearIntOut -> "Inactive: Sink opened in 32-bit Float instead of linear integer PCM."
            isSrcNow -> "Inactive: Sinc SRC converting ${sampleRate} Hz -> ${at.sampleRate} Hz."
            atUsbBp -> "Active: Linear Int PCM via USB BIT_PERFECT + OS Spatializer & Haptics muted."
            actualPerfStr == "LOW_LATENCY" -> "Active: Linear Int PCM on AudioTrack FAST/RAW thread (LOW_LATENCY, Spatializer & Haptics muted)."
            routedIsUsb && at.sampleRate > 48000 -> "Active: High-res ${at.sampleRate} Hz Linear Int PCM direct USB path (Spatializer & Haptics muted)."
            else -> "Partial: Linear Int PCM on AudioTrack (${actualPerfStr}); FAST/RAW thread not active at ${at.sampleRate} Hz."
        }

        val atBufLatencyMs = (((actualBufFrames.coerceAtLeast(session.burstFrames) * 1000f) / at.sampleRate.coerceAtLeast(8000)).roundToInt())
        val atTotalLatencyMs = if (routedIsBt) (atBufLatencyMs + 150) else atBufLatencyMs
        session.onTelemetry(
            StreamRuntimeTelemetry(
                audioApi = "AudioTrack",
                requestedSharingMode = session.requestedSharingStr,
                actualSharingMode = if (routedIsUsb && effectiveActualBehavior == "BIT_PERFECT") "BIT_PERFECT" else "SHARED",
                isMmapUsed = false,
                requestedPerformanceMode = session.requestedPerfStr,
                actualPerformanceMode = actualPerfStr,
                routedDeviceId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.id ?: 0) else 0,
                routedDeviceName = resolveDeviceLabel(routed),
                routedDeviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.type ?: 0) else 0,
                requestedSampleRate = sampleRate,
                actualSampleRate = at.sampleRate,
                requestedChannelCount = 2,
                actualChannelCount = at.channelCount,
                requestedEncoding = session.preferredEncoding,
                actualEncoding = at.audioFormat,
                framesPerBurst = session.burstFrames,
                bufferSizeInFrames = actualBufFrames,
                bufferCapacityInFrames = actualCapFrames,
                underrunCount = xruns,
                streamState = stateStr,
                lastErrorCode = session.lastErrorCode,
                recoveryEvents = session.recoveryEvents,
                isStreamActive = streamActiveNow,
                mmapVerificationMode = 0,
                nativeLoaded = NativeAAudioEngine.isNativeLoaded(),
                isUsbRouted = routedIsUsb,
                requestedMixerBehavior = if (routedIsUsb) mixerState.requestedMixerBehavior else "NONE",
                actualMixerBehavior = effectiveActualBehavior,
                mixerBehaviorVerifiedByListener = mixerState.listenerConfirmedBitPerfect,
                frameworkPreferredConfirmedBitPerfect = mixerState.frameworkPreferredBitPerfect,
                usbMixerChannelMask = mixerState.channelMask,
                usbFallbackReason = if (routedIsUsb) mixerState.fallbackReason else null,
                hardwareSampleRate = 0,
                hardwareChannelCount = 0,
                hardwareFormat = 0,
                decoderOutputEncoding = pcmEncoding,
                decoderChannelCount = session.channelCount,
                isSampleRateConverted = isSrcNow,
                isDitherActive = isDitherNow,
                isRawPcmRequested = rawRequested,
                isRawPcmActive = atRawPath,
                rawPcmAuditReason = atRawReason,
                outputLatencyMs = atTotalLatencyMs,
                decoderEngine = session.decoderEngine,
                neonSimdActive = session.neonSimdActive,
                isDsdPassthroughActive = session.isDsdPassthroughActive,
                isDopActive = session.isDopActive,
                isNativeDsdActive = session.isNativeDsdActive,
                dsdSampleRateHz = session.dsdSampleRateHz,
                dsdMultiplier = session.dsdMultiplier,
                dsdSignalLabel = session.dsdSignalLabel,
                dsdPlanReason = session.dsdPlanReason,
                noiseShapingModeLabel = shapingDecision.statusLabel,
                isNoiseShapingApplied = shapingDecision.isShapingApplied
            )
        )
    }

    private class SessionTelemetryState(
        @Volatile var trackBitDepth: Int,
        val dspSettings: () -> DspSettings,
        val stemSettings: () -> StemSettings,
        val audiophileSettings: () -> AudiophileSettings = { AudiophileSettings() },
        val aurisSoundActive: () -> Boolean = { false },
        val onTelemetry: (StreamRuntimeTelemetry) -> Unit
    ) {
        val usbMixerState = UsbMixerRuntimeState()
        @Volatile var appliedUsbMixerAttr: Pair<AudioAttributes, AudioDeviceInfo>? = null
        @Volatile var usedAAudio: Boolean = false
        @Volatile var usedUsbGeneric: Boolean = false
        @Volatile var activeNativeAAudio: NativeAAudioEngine? = null
        @Volatile var activeUsbDacEngine: NativeUsbDacEngine? = null
        @Volatile var activeUsbGenericDeviceName: String = "USB Audio DAC"
        @Volatile var activeTrack: AudioTrack? = null
        @Volatile var sampleRate: Int = 48000
        @Volatile var channelCount: Int = 2
        @Volatile var pcmEncoding: Int = AudioFormat.ENCODING_PCM_16BIT
        @Volatile var actualSinkSampleRate: Int = 48000
        @Volatile var actualSinkChannels: Int = 2
        @Volatile var targetOutputEncoding: Int = AudioFormat.ENCODING_PCM_16BIT
        @Volatile var burstFrames: Int = 512
        @Volatile var curPreferredEncoding: Int = AudioFormat.ENCODING_PCM_16BIT
        @Volatile var preferredEncoding: Int = AudioFormat.ENCODING_PCM_16BIT
        @Volatile var requestedSharingStr: String = "SHARED"
        @Volatile var requestedPerfStr: String = "LOW_LATENCY"
        @Volatile var lastErrorCode: Int = 0
        @Volatile var recoveryEvents: Int = 0
        @Volatile var startedOnExternalSink: Boolean = false
        @Volatile var isRawPcmRequested: Boolean = true
        @Volatile var decoderEngine: String = "ANDE"
        @Volatile var neonSimdActive: Boolean = false
        @Volatile var isDsdSource: Boolean = false
        @Volatile var isDsdPassthroughActive: Boolean = false
        @Volatile var isDopActive: Boolean = false
        @Volatile var isNativeDsdActive: Boolean = false
        @Volatile var dsdSampleRateHz: Int = 0
        @Volatile var dsdMultiplier: Int = 0
        @Volatile var dsdSignalLabel: String = ""
        @Volatile var dsdPlanReason: String = ""
    }

    private class UsbMixerRuntimeState {
        @Volatile var listenerBehavior: String = "NONE"
        @Volatile var listenerConfirmedBitPerfect: Boolean = false
        @Volatile var frameworkPreferredBitPerfect: Boolean = false
        @Volatile var requestedMixerBehavior: String = "NONE"
        @Volatile var fallbackReason: String? = null
        @Volatile var channelMask: Int = AudioFormat.CHANNEL_OUT_STEREO
    }

    data class PreRolledPcmFrame(
        val bytes: ByteArray,
        val ptsUs: Long,
        val flags: Int
    )

    companion object {
        /**
         * Verifies whether decoded MediaCodec PCM bytes match the reported encoding (catching vendor
         * codecs that echo KEY_PCM_ENCODING = PCM_FLOAT back in outputFormat while actually emitting
         * 16-bit or 24-bit integer bytes, which causes 2x fast chipmunk playback and static hissing).
         */
        @JvmStatic
        fun verifyDecodedPcmEncoding(
            reportedEncoding: Int,
            sampleRate: Int,
            channelCount: Int,
            frames: List<PreRolledPcmFrame>,
            apiLevel: Int = Build.VERSION.SDK_INT
        ): Int {
            if (frames.isEmpty()) return reportedEncoding
            val b0 = frames[0]
            if (b0.bytes.isEmpty()) return reportedEncoding

            var inferredBps: Int? = null
            if (frames.size >= 2 && sampleRate > 0 && channelCount > 0) {
                val b1 = frames[1]
                val deltaPtsUs = b1.ptsUs - b0.ptsUs
                if (deltaPtsUs in 1000L..2_000_000L) {
                    val expectedSamples = (deltaPtsUs.toDouble() / 1_000_000.0) * sampleRate.toDouble() * channelCount.toDouble()
                    if (expectedSamples > 8.0) {
                        val ratio = b0.bytes.size.toDouble() / expectedSamples
                        inferredBps = when {
                            ratio in 1.75..2.25 -> 2
                            ratio in 2.75..3.25 -> 3
                            ratio in 3.75..4.25 -> 4
                            else -> null
                        }
                    }
                }
            }

            if (inferredBps == 2) {
                return AudioFormat.ENCODING_PCM_16BIT
            }
            if (inferredBps == 3) {
                return AudioFormat.ENCODING_PCM_24BIT_PACKED
            }
            if (inferredBps == 4) {
                if (reportedEncoding == AudioFormat.ENCODING_PCM_FLOAT ||
                    reportedEncoding == AudioFormat.ENCODING_PCM_16BIT
                ) {
                    return if (looksLikeValidPcmFloat(b0.bytes)) {
                        AudioFormat.ENCODING_PCM_FLOAT
                    } else if (apiLevel >= Build.VERSION_CODES.S) {
                        AudioFormat.ENCODING_PCM_32BIT
                    } else {
                        AudioFormat.ENCODING_PCM_FLOAT
                    }
                }
                return reportedEncoding
            }

            // Single-buffer fallback: if outputFormat claims PCM_FLOAT, verify IEEE-754 float range/validity
            if (reportedEncoding == AudioFormat.ENCODING_PCM_FLOAT && !looksLikeValidPcmFloat(b0.bytes)) {
                Log.w("AurisMediaDecoder", "MediaCodec reported PCM_FLOAT but payload failed IEEE-754 float check; treating as PCM_16BIT")
                return AudioFormat.ENCODING_PCM_16BIT
            }

            return reportedEncoding
        }

        @JvmStatic
        fun looksLikeValidPcmFloat(bytes: ByteArray): Boolean {
            val words = minOf(bytes.size / 4, 256)
            if (words <= 0) return true
            var nonZero = 0
            var subnormalOrTiny = 0
            for (i in 0 until words) {
                val base = i * 4
                val bits = (bytes[base].toInt() and 0xFF) or
                    ((bytes[base + 1].toInt() and 0xFF) shl 8) or
                    ((bytes[base + 2].toInt() and 0xFF) shl 16) or
                    ((bytes[base + 3].toInt() and 0xFF) shl 24)
                if (bits == 0 || bits == Int.MIN_VALUE) continue
                nonZero++
                val f = Float.fromBits(bits)
                if (!f.isFinite() || kotlin.math.abs(f) > 8.0f) {
                    return false
                }
                if (kotlin.math.abs(f) < 1e-10f) {
                    subnormalOrTiny++
                }
            }
            if (nonZero >= 4 && subnormalOrTiny * 2 >= nonZero) {
                return false
            }
            return true
        }

        /**
         * Packs normalized IEEE-754 float samples [-1.0, +1.0] into signed 24-bit packed
         * little-endian PCM bytes (3 bytes/sample), preserving exact 1:1 sample & frame timing.
         */
        @JvmStatic
        fun packFloatsToPcm24PackedLe(
            floats: FloatArray,
            sampleCount: Int,
            outBytes: ByteArray
        ): Int {
            val count = sampleCount.coerceIn(0, minOf(floats.size, outBytes.size / 3))
            for (i in 0 until count) {
                val f = floats[i]
                val clamped = if (f.isFinite()) f.coerceIn(-1.0f, 1.0f).toDouble() else 0.0
                val v = kotlin.math.round(clamped * 8388607.0).toInt().coerceIn(-8388608, 8388607)
                val b = i * 3
                outBytes[b] = (v and 0xFF).toByte()
                outBytes[b + 1] = ((v shr 8) and 0xFF).toByte()
                outBytes[b + 2] = ((v shr 16) and 0xFF).toByte()
            }
            return count * 3
        }

        /**
         * Packs normalized IEEE-754 float samples [-1.0, +1.0] into signed 32-bit integer
         * little-endian PCM bytes (4 bytes/sample), preserving exact 1:1 sample & frame timing.
         */
        @JvmStatic
        fun packFloatsToPcm32Le(
            floats: FloatArray,
            sampleCount: Int,
            outBytes: ByteArray
        ): Int {
            val count = sampleCount.coerceIn(0, minOf(floats.size, outBytes.size / 4))
            for (i in 0 until count) {
                val f = floats[i]
                val clamped = if (f.isFinite()) f.coerceIn(-1.0f, 1.0f).toDouble() else 0.0
                val v = kotlin.math.round(clamped * 2147483647.0)
                    .toLong()
                    .coerceIn(Int.MIN_VALUE.toLong(), Int.MAX_VALUE.toLong())
                    .toInt()
                val b = i * 4
                outBytes[b] = (v and 0xFF).toByte()
                outBytes[b + 1] = ((v shr 8) and 0xFF).toByte()
                outBytes[b + 2] = ((v shr 16) and 0xFF).toByte()
                outBytes[b + 3] = ((v shr 24) and 0xFF).toByte()
            }
            return count * 4
        }

        /**
         * Packs normalized float samples [-1.0, +1.0] to signed 16-bit PCM with TPDF dithering
         * (+/- 1 LSB triangular noise) to eliminate quantization distortion when reducing bit depth.
         */
        @JvmStatic
        fun packFloatsToPcm16WithTpdfDither(
            floats: FloatArray,
            sampleCount: Int,
            outShorts: ShortArray,
            rng: TpdfDitherRng = TpdfDitherRng()
        ): Int {
            val count = sampleCount.coerceIn(0, minOf(floats.size, outShorts.size))
            for (i in 0 until count) {
                val f = floats[i]
                val clamped = if (f.isFinite()) f.coerceIn(-1.0f, 1.0f).toDouble() else 0.0
                val dithered = clamped * 32767.0 + rng.nextTpdfLsb().toDouble()
                outShorts[i] = kotlin.math.round(dithered).toInt().coerceIn(-32768, 32767).toShort()
            }
            return count
        }

        /**
         * Packs normalized float samples [-1.0, +1.0] to signed 24-bit packed LE PCM with TPDF dithering
         * (+/- 1 LSB at 24-bit) when reducing from 32-bit/float DSP or 32-bit files to 24-bit hardware.
         */
        @JvmStatic
        fun packFloatsToPcm24PackedWithTpdfDither(
            floats: FloatArray,
            sampleCount: Int,
            outBytes: ByteArray,
            rng: TpdfDitherRng = TpdfDitherRng()
        ): Int {
            val count = sampleCount.coerceIn(0, minOf(floats.size, outBytes.size / 3))
            for (i in 0 until count) {
                val f = floats[i]
                val clamped = if (f.isFinite()) f.coerceIn(-1.0f, 1.0f).toDouble() else 0.0
                val dithered = clamped * 8388607.0 + rng.nextTpdfLsb().toDouble()
                val v = kotlin.math.round(dithered).toInt().coerceIn(-8388608, 8388607)
                val b = i * 3
                outBytes[b] = (v and 0xFF).toByte()
                outBytes[b + 1] = ((v shr 8) and 0xFF).toByte()
                outBytes[b + 2] = ((v shr 16) and 0xFF).toByte()
            }
            return count * 3
        }

        /**
         * Losslessly widens signed little-endian linear integer PCM samples to a higher
         * container bit depth (16->24, 16->32, or 24->32) using MSB alignment and zero padding,
         * avoiding float conversions and dithering on RAW PCM output paths.
         */
        @JvmStatic
        fun widenLinearIntegerPcmLe(
            srcBytes: ByteArray,
            srcByteCount: Int,
            srcBits: Int,
            dstBits: Int
        ): ByteArray {
            if (srcByteCount <= 0) return ByteArray(0)
            return when {
                srcBits == 16 && dstBits == 24 -> {
                    val samples = srcByteCount / 2
                    val out = ByteArray(samples * 3)
                    for (i in 0 until samples) {
                        val s = i * 2
                        val d = i * 3
                        out[d] = 0
                        out[d + 1] = srcBytes[s]
                        out[d + 2] = srcBytes[s + 1]
                    }
                    out
                }
                srcBits == 16 && dstBits == 32 -> {
                    val samples = srcByteCount / 2
                    val out = ByteArray(samples * 4)
                    for (i in 0 until samples) {
                        val s = i * 2
                        val d = i * 4
                        out[d] = 0
                        out[d + 1] = 0
                        out[d + 2] = srcBytes[s]
                        out[d + 3] = srcBytes[s + 1]
                    }
                    out
                }
                srcBits == 24 && dstBits == 32 -> {
                    val samples = srcByteCount / 3
                    val out = ByteArray(samples * 4)
                    for (i in 0 until samples) {
                        val s = i * 3
                        val d = i * 4
                        out[d] = 0
                        out[d + 1] = srcBytes[s]
                        out[d + 2] = srcBytes[s + 1]
                        out[d + 3] = srcBytes[s + 2]
                    }
                    out
                }
                else -> srcBytes.copyOf(srcByteCount)
            }
        }
    }
}
