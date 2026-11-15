package com.example.audio.decoder

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.nativeengine.NativeAAudioEngine
import com.example.audio.stems.StemIsolationProcessor
import com.example.audio.stems.StemSettings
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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class LoopConfig(val isActive: Boolean, val startMs: Long, val endMs: Long)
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
    val nativeLoaded: Boolean = false
)

class AurisMediaDecoder(private val context: Context) {

    private val decoderScope = CoroutineScope(Dispatchers.IO)
    private val trackLock = Any()
    private val activeSessionId = AtomicLong(0L)
    private var playbackJob: Job? = null
    private var audioTrack: AudioTrack? = null
    private var nativeAAudio: NativeAAudioEngine? = null
    private var routingListener: AudioRouting.OnRoutingChangedListener? = null
    private var aaudioDeviceCallback: AudioDeviceCallback? = null
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    @Volatile
    private var isPlaying = false

    @Volatile
    private var isPaused = false

    @Volatile
    private var pendingSeekUs: Long? = null

    @Volatile
    private var currentDuckGain: Float = 1.0f

    @Volatile
    private var currentPositionUs = 0L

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
        onTelemetry: (StreamRuntimeTelemetry) -> Unit = {},
        onExternalSinkRemoved: () -> Unit = {},
        onError: (reason: String) -> Unit = {},
        onProgress: (positionMs: Long, durationMs: Long) -> Unit,
        onCompletion: () -> Unit
    ) {
        val mySessionId = activeSessionId.incrementAndGet()
        val previousJob = playbackJob
        isPaused = false
        isPlaying = false
        pendingSeekUs = null
        currentPositionUs = 0L
        releaseCurrentAudioTrack()

        playbackJob = decoderScope.launch {
            try {
                // Wait for previous session's codec/AudioTrack cleanup before opening hardware
                previousJob?.cancelAndJoin()
            } catch (_: CancellationException) {
            } catch (_: Exception) {}

            if (!isActive || activeSessionId.get() != mySessionId) {
                return@launch
            }

            var extractor: MediaExtractor? = null
            var codec: MediaCodec? = null
            var activeTrack: AudioTrack? = null
            var activeNativeAAudio: NativeAAudioEngine? = null
            var localRoutingListener: AudioRouting.OnRoutingChangedListener? = null
            var localDeviceCallback: AudioDeviceCallback? = null

            try {
                extractor = MediaExtractor()
                if (!openDataSource(extractor, track)) {
                    Log.e("AurisMediaDecoder", "Cannot open audio data source: path=${track.filePath}, uri=${track.uri}")
                    if (activeSessionId.get() == mySessionId) {
                        onTelemetry(StreamRuntimeTelemetry(streamState = "ERROR_INVALID_FILE", lastErrorCode = -1))
                        onError("Audio file unreadable or unavailable")
                    }
                    return@launch
                }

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
                        onTelemetry(StreamRuntimeTelemetry(streamState = "ERROR_NO_AUDIO_TRACK", lastErrorCode = -2))
                        onError("No decodable audio stream found")
                    }
                    return@launch
                }

                extractor.selectTrack(audioTrackIndex)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: "audio/mp4a-latm"
                val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                } else 44100
                val channelCount = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                } else 2
                val duration = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION)
                } else (track.durationMs * 1000L)
                totalDurationUs = duration

                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(format, null, null, 0)
                    start()
                }

                val currentDsp = dspSettings()
                val currentStems = stemSettings()
                val isProcessingBypassed = !currentDsp.isMasterDspEnabled && !(currentStems.isEnabled && currentStems.modifiesPcm)
                var pcmEncoding = if (format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                } else AudioFormat.ENCODING_PCM_16BIT

                val preferredEncoding = if (isProcessingBypassed) {
                    when {
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                            pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT -> AudioFormat.ENCODING_PCM_FLOAT
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            pcmEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> AudioFormat.ENCODING_PCM_24BIT_PACKED
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                            pcmEncoding == AudioFormat.ENCODING_PCM_32BIT -> AudioFormat.ENCODING_PCM_32BIT
                        else -> AudioFormat.ENCODING_PCM_16BIT
                    }
                } else {
                    AudioFormat.ENCODING_PCM_16BIT
                }

                val profile = latencyProfile()
                val engineSettings = audiophileSettings()
                val initialSpeed = speedConfig()
                val isSpeedCustom = initialSpeed.speed != 1.0f || !initialSpeed.pitchLock

                val requestedPerfStr = when (profile) {
                    LatencyProfile.ULTRA_LOW, LatencyProfile.LOW -> "LOW_LATENCY"
                    LatencyProfile.AUDIOPHILE_SAFE -> "NONE"
                    LatencyProfile.STABLE -> "POWER_SAVING"
                }

                val multiplier = when (profile) {
                    LatencyProfile.ULTRA_LOW -> 2
                    LatencyProfile.LOW -> 2
                    LatencyProfile.AUDIOPHILE_SAFE -> 3
                    LatencyProfile.STABLE -> 4
                }

                val tryNativeAAudio = !isSpeedCustom &&
                    engineSettings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE &&
                    NativeAAudioEngine.isNativeLoaded()

                var usedAAudio = false
                if (tryNativeAAudio) {
                    val candidateNative = NativeAAudioEngine()
                    val aaudioPerfMode = when (profile) {
                        LatencyProfile.ULTRA_LOW, LatencyProfile.LOW -> NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY
                        LatencyProfile.AUDIOPHILE_SAFE -> NativeAAudioEngine.PERFORMANCE_MODE_NONE
                        LatencyProfile.STABLE -> NativeAAudioEngine.PERFORMANCE_MODE_POWER_SAVING
                    }
                    val opened = candidateNative.openStream(
                        sampleRate = sampleRate,
                        channelCount = 2,
                        androidEncoding = preferredEncoding,
                        preferExclusive = engineSettings.isMmapExclusiveEnabled,
                        forceMmap = engineSettings.isMmapExclusiveEnabled,
                        performanceMode = aaudioPerfMode,
                        burstMultiplier = multiplier,
                        preferredDeviceId = 0
                    )
                    if (opened && candidateNative.start()) {
                        activeNativeAAudio = candidateNative
                        usedAAudio = true
                    } else {
                        candidateNative.release()
                    }
                }

                val requestedSharingStr = if (
                    engineSettings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE &&
                    engineSettings.isMmapExclusiveEnabled
                ) {
                    if (usedAAudio) "EXCLUSIVE" else "EXCLUSIVE (Requested -> AudioTrack Shared Backend)"
                } else {
                    "SHARED"
                }

                val actualSinkSampleRate: Int
                val targetOutputEncoding: Int
                val burstFrames: Int

                if (usedAAudio && activeNativeAAudio != null) {
                    val natSnap = activeNativeAAudio.getTelemetry()
                    actualSinkSampleRate = natSnap?.sampleRate?.takeIf { it > 0 } ?: sampleRate
                    targetOutputEncoding = natSnap?.androidAudioEncoding ?: preferredEncoding
                    burstFrames = natSnap?.framesPerBurst?.takeIf { it > 0 } ?: profile.frames
                } else {
                    val requestedPerfModeInt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        when (profile) {
                            LatencyProfile.ULTRA_LOW, LatencyProfile.LOW -> AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
                            LatencyProfile.AUDIOPHILE_SAFE -> AudioTrack.PERFORMANCE_MODE_NONE
                            LatencyProfile.STABLE -> AudioTrack.PERFORMANCE_MODE_POWER_SAVING
                        }
                    } else 0

                    val builtTrackResult = buildAudioTrackWithFallback(
                        requestedRate = sampleRate,
                        preferredEncoding = preferredEncoding,
                        multiplier = multiplier,
                        requestedPerfModeInt = requestedPerfModeInt
                    )
                    activeTrack = builtTrackResult.audioTrack
                    actualSinkSampleRate = builtTrackResult.sampleRate
                    targetOutputEncoding = builtTrackResult.encoding

                    burstFrames = audioManager
                        .getProperty(AudioManager.PROPERTY_OUTPUT_FRAMES_PER_BUFFER)
                        ?.toIntOrNull()
                        ?.takeIf { it > 0 } ?: profile.frames
                }

                fun findCurrentSinkDevice(): AudioDeviceInfo? {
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

                var startedOnExternalSink = isExternalAudioDevice(findCurrentSinkDevice())
                var recoveryEvents = 0
                var lastErrorCode = 0

                fun emitTelemetry(stateStr: String) {
                    if (activeSessionId.get() != mySessionId) return
                    val routed = findCurrentSinkDevice()

                    if (usedAAudio && activeNativeAAudio != null) {
                        val snap = activeNativeAAudio.getTelemetry()
                        if (snap != null) {
                            onTelemetry(
                                StreamRuntimeTelemetry(
                                    audioApi = "AAudio",
                                    requestedSharingMode = snap.requestedSharingLabel,
                                    actualSharingMode = snap.actualSharingLabel,
                                    isMmapUsed = snap.isMMapUsed,
                                    requestedPerformanceMode = requestedPerfStr,
                                    actualPerformanceMode = snap.actualPerfLabel,
                                    routedDeviceId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.id ?: snap.deviceId) else snap.deviceId,
                                    routedDeviceName = resolveDeviceLabel(routed),
                                    routedDeviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.type ?: 0) else 0,
                                    requestedSampleRate = sampleRate,
                                    actualSampleRate = snap.sampleRate,
                                    requestedChannelCount = 2,
                                    actualChannelCount = snap.channelCount,
                                    requestedEncoding = preferredEncoding,
                                    actualEncoding = snap.androidAudioEncoding,
                                    framesPerBurst = snap.framesPerBurst.takeIf { it > 0 } ?: burstFrames,
                                    bufferSizeInFrames = snap.bufferSizeInFrames,
                                    bufferCapacityInFrames = snap.bufferCapacityInFrames,
                                    underrunCount = snap.underrunCount,
                                    streamState = if (stateStr == "STARTED") snap.streamStateLabel else stateStr,
                                    lastErrorCode = if (snap.lastErrorCode != 0) snap.lastErrorCode else lastErrorCode,
                                    recoveryEvents = recoveryEvents,
                                    isStreamActive = isActive && isPlaying && !isPaused,
                                    mmapVerificationMode = snap.mmapVerificationMode,
                                    nativeLoaded = NativeAAudioEngine.isNativeLoaded()
                                )
                            )
                            return
                        }
                    }

                    val at = activeTrack ?: return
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

                    onTelemetry(
                        StreamRuntimeTelemetry(
                            audioApi = "AudioTrack",
                            requestedSharingMode = requestedSharingStr,
                            actualSharingMode = "SHARED",
                            isMmapUsed = false,
                            requestedPerformanceMode = requestedPerfStr,
                            actualPerformanceMode = actualPerfStr,
                            routedDeviceId = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.id ?: 0) else 0,
                            routedDeviceName = resolveDeviceLabel(routed),
                            routedDeviceType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) (routed?.type ?: 0) else 0,
                            requestedSampleRate = sampleRate,
                            actualSampleRate = at.sampleRate,
                            requestedChannelCount = 2,
                            actualChannelCount = at.channelCount,
                            requestedEncoding = preferredEncoding,
                            actualEncoding = at.audioFormat,
                            framesPerBurst = burstFrames,
                            bufferSizeInFrames = actualBufFrames,
                            bufferCapacityInFrames = actualCapFrames,
                            underrunCount = xruns,
                            streamState = stateStr,
                            lastErrorCode = lastErrorCode,
                            recoveryEvents = recoveryEvents,
                            isStreamActive = isActive && isPlaying && !isPaused,
                            mmapVerificationMode = 0,
                            nativeLoaded = NativeAAudioEngine.isNativeLoaded()
                        )
                    )
                }

                if (usedAAudio && activeNativeAAudio != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        val devCb = object : AudioDeviceCallback() {
                            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) {
                                if (activeSessionId.get() != mySessionId) return
                                if (addedDevices.any { isExternalAudioDevice(it) }) {
                                    startedOnExternalSink = true
                                }
                                emitTelemetry(if (isPaused) "PAUSED" else "STARTED")
                            }

                            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) {
                                if (activeSessionId.get() != mySessionId) return
                                val stillExternal = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                                    .any { isExternalAudioDevice(it) }
                                if (startedOnExternalSink && !stillExternal && removedDevices.any { isExternalAudioDevice(it) }) {
                                    Log.w("AurisMediaDecoder", "External sink removed during AAudio session -> safety pause")
                                    recoveryEvents++
                                    onExternalSinkRemoved()
                                }
                                emitTelemetry(if (isPaused) "PAUSED" else "STARTED")
                            }
                        }
                        localDeviceCallback = devCb
                        audioManager.registerAudioDeviceCallback(devCb, Handler(Looper.getMainLooper()))
                    }

                    synchronized(trackLock) {
                        if (activeSessionId.get() != mySessionId) {
                            return@launch
                        }
                        activeNativeAAudio.setDuckGain(currentDuckGain)
                        nativeAAudio = activeNativeAAudio
                        aaudioDeviceCallback = localDeviceCallback
                    }
                } else if (activeTrack != null) {
                    val at = activeTrack
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                        val rListener = AudioRouting.OnRoutingChangedListener { routing ->
                            if (activeSessionId.get() != mySessionId) return@OnRoutingChangedListener
                            val newDev = routing.routedDevice
                            val nowExternal = isExternalAudioDevice(newDev)
                            if (startedOnExternalSink && !nowExternal && newDev?.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER) {
                                Log.w("AurisMediaDecoder", "External sink removed -> routed to speaker; triggering safety pause")
                                recoveryEvents++
                                onExternalSinkRemoved()
                            } else if (nowExternal) {
                                startedOnExternalSink = true
                            }
                            emitTelemetry(if (isPaused) "PAUSED" else "STARTED")
                        }
                        localRoutingListener = rListener
                        at.addOnRoutingChangedListener(rListener, Handler(Looper.getMainLooper()))
                    }

                    synchronized(trackLock) {
                        if (activeSessionId.get() != mySessionId) {
                            return@launch
                        }
                        at.setVolume(currentDuckGain)
                        at.play()
                        audioTrack = at
                        routingListener = localRoutingListener
                    }

                    if (initialSpeed.speed != 1.0f || !initialSpeed.pitchLock) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                            try {
                                val p = at.playbackParams
                                p.speed = initialSpeed.speed.coerceIn(0.5f, 2.0f)
                                p.pitch = if (initialSpeed.pitchLock) 1.0f else initialSpeed.speed.coerceIn(0.5f, 2.0f)
                                at.playbackParams = p
                            } catch (_: Exception) {}
                        }
                    }
                }

                isPlaying = true
                isPaused = false

                dspProcessor.updateFilters(dspSettings(), actualSinkSampleRate)
                stemProcessor.reset()
                emitTelemetry("STARTED")

                val bufferInfo = MediaCodec.BufferInfo()
                var isEos = false
                var inputEosSent = false
                var pcmTransferBuffer = ShortArray(32768)
                var floatTransferBuffer = FloatArray(32768)
                var rawByteTransferBuffer = ByteArray(65536)
                var prevUnderruns = if (!usedAAudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    activeTrack?.underrunCount ?: 0
                } else {
                    activeNativeAAudio?.getTelemetry()?.underrunCount ?: 0
                }
                var lastTelemetryEmitMs = System.currentTimeMillis()

                Log.i(
                    "AurisMediaDecoder",
                    "Playback started (${if (usedAAudio) "AAudio" else "AudioTrack"}): ${track.title} (src=${sampleRate}Hz -> actual=${actualSinkSampleRate}Hz, 2ch, enc=$targetOutputEncoding)"
                )

                while (isActive && !isEos && activeSessionId.get() == mySessionId) {
                    if (isPaused) {
                        delay(40)
                        continue
                    }

                    // Handle manual seek cleanly and discard stale frames
                    pendingSeekUs?.let { seekUs ->
                        extractor.seekTo(seekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                        codec.flush()
                        if (usedAAudio) activeNativeAAudio?.flush()
                        inputEosSent = false
                        val realTimeUs = extractor.sampleTime
                        currentPositionUs = if (realTimeUs >= 0L) realTimeUs else seekUs
                        pendingSeekUs = null
                        onProgress(currentPositionUs / 1000L, totalDurationUs / 1000L)
                    }

                    // Continuous A/B Playback Loop check before input feed
                    val activeLoop = loopConfig()
                    if (activeLoop != null && activeLoop.isActive && activeLoop.endMs > activeLoop.startMs) {
                        val endUs = activeLoop.endMs * 1000L
                        if (extractor.sampleTime >= endUs || currentPositionUs >= endUs) {
                            val loopStartUs = activeLoop.startMs * 1000L
                            extractor.seekTo(loopStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                            codec.flush()
                            if (usedAAudio) activeNativeAAudio?.flush()
                            inputEosSent = false
                            currentPositionUs = loopStartUs
                            isEos = false
                        }
                    }

                    // Feed input buffers to decoder (only queue EOS once per stream)
                    if (!inputEosSent) {
                        val inIndex = codec.dequeueInputBuffer(5000)
                        if (inIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inIndex)
                            if (inputBuffer != null) {
                                val sampleSize = extractor.readSampleData(inputBuffer, 0)
                                if (sampleSize < 0) {
                                    if (activeLoop != null && activeLoop.isActive && activeLoop.endMs > activeLoop.startMs) {
                                        val loopStartUs = activeLoop.startMs * 1000L
                                        extractor.seekTo(loopStartUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                                        codec.flush()
                                        inputEosSent = false
                                        currentPositionUs = loopStartUs
                                    } else {
                                        codec.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                        inputEosSent = true
                                    }
                                } else {
                                    val presentationTime = extractor.sampleTime
                                    codec.queueInputBuffer(inIndex, 0, sampleSize, presentationTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    // Drain output PCM buffers from decoder
                    val outIndex = codec.dequeueOutputBuffer(bufferInfo, 5000)
                    if (outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val newFormat = codec.outputFormat
                        if (newFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                            pcmEncoding = newFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    } else if (outIndex >= 0) {
                        val outputBuffer = codec.getOutputBuffer(outIndex)
                        if (outputBuffer != null && bufferInfo.size > 0 && pendingSeekUs == null && activeSessionId.get() == mySessionId) {
                            currentPositionUs = bufferInfo.presentationTimeUs
                            onProgress(currentPositionUs / 1000L, totalDurationUs / 1000L)

                            // Check A/B Loop threshold
                            if (activeLoop != null && activeLoop.isActive && activeLoop.endMs > activeLoop.startMs) {
                                if (currentPositionUs >= activeLoop.endMs * 1000L) {
                                    val targetSeekUs = activeLoop.startMs * 1000L
                                    extractor.seekTo(targetSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                                    codec.flush()
                                    currentPositionUs = targetSeekUs
                                    codec.releaseOutputBuffer(outIndex, false)
                                    continue
                                }
                            }

                            outputBuffer.position(bufferInfo.offset)
                            outputBuffer.limit(bufferInfo.offset + bufferInfo.size)

                            val dspLive = dspSettings()
                            val stemsLive = stemSettings()
                            val bypassLive = !dspLive.isMasterDspEnabled && !(stemsLive.isEnabled && stemsLive.modifiesPcm)

                            if (targetOutputEncoding == AudioFormat.ENCODING_PCM_FLOAT &&
                                pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT &&
                                actualSinkSampleRate == sampleRate &&
                                bypassLive
                            ) {
                                val floatsToRead = bufferInfo.size / 4
                                if (floatTransferBuffer.size < floatsToRead) floatTransferBuffer = FloatArray(floatsToRead * 2)
                                outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(floatTransferBuffer, 0, floatsToRead)
                                val writeBuf = if (channelCount == 2) {
                                    floatTransferBuffer
                                } else {
                                    downmixFloatToStereo(floatTransferBuffer, floatsToRead, channelCount)
                                }
                                val writeLen = if (channelCount == 2) floatsToRead else writeBuf.size
                                val written = if (usedAAudio && activeNativeAAudio != null) {
                                    activeNativeAAudio.writeFloats(writeBuf, 0, writeLen)
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && activeTrack != null) {
                                    activeTrack.write(writeBuf, 0, writeLen, AudioTrack.WRITE_BLOCKING)
                                } else 0
                                if (written < 0) {
                                    lastErrorCode = written
                                    recoveryEvents++
                                    Log.w("AurisMediaDecoder", "Audio float write error: $written")
                                    if (written == AudioTrack.ERROR_DEAD_OBJECT || written == -32) {
                                        codec.releaseOutputBuffer(outIndex, false)
                                        break
                                    }
                                }
                            } else if (usedAAudio && activeNativeAAudio != null &&
                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                ((targetOutputEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED && pcmEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED) ||
                                    (targetOutputEncoding == AudioFormat.ENCODING_PCM_32BIT && pcmEncoding == AudioFormat.ENCODING_PCM_32BIT)) &&
                                actualSinkSampleRate == sampleRate &&
                                channelCount == 2 &&
                                bypassLive
                            ) {
                                // Zero-truncation 24-bit packed / 32-bit int bit-perfect pass into AAudio MMAP
                                val byteCount = bufferInfo.size
                                if (rawByteTransferBuffer.size < byteCount) rawByteTransferBuffer = ByteArray(byteCount * 2)
                                outputBuffer.get(rawByteTransferBuffer, 0, byteCount)
                                val written = activeNativeAAudio.writeBytes(rawByteTransferBuffer, 0, byteCount)
                                if (written < 0) {
                                    lastErrorCode = written
                                    recoveryEvents++
                                    Log.w("AurisMediaDecoder", "AAudio raw PCM write error: $written")
                                    if (written == -32) {
                                        codec.releaseOutputBuffer(outIndex, false)
                                        break
                                    }
                                }
                            } else {
                                val shortsCount: Int
                                if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
                                    val floatsToRead = bufferInfo.size / 4
                                    shortsCount = floatsToRead
                                    if (pcmTransferBuffer.size < shortsCount) pcmTransferBuffer = ShortArray(shortsCount * 2)
                                    val floatBuf = outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                                    for (i in 0 until floatsToRead) {
                                        val f = floatBuf.get()
                                        pcmTransferBuffer[i] = (f * 32767f).coerceIn(-32768f, 32767f).toInt().toShort()
                                    }
                                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && pcmEncoding == AudioFormat.ENCODING_PCM_32BIT) {
                                    val intsToRead = bufferInfo.size / 4
                                    shortsCount = intsToRead
                                    if (pcmTransferBuffer.size < shortsCount) pcmTransferBuffer = ShortArray(shortsCount * 2)
                                    val intBuf = outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
                                    for (i in 0 until intsToRead) {
                                        pcmTransferBuffer[i] = (intBuf.get() shr 16).toShort()
                                    }
                                } else if (pcmEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED || (bufferInfo.size % 3 == 0 && bufferInfo.size % 2 != 0)) {
                                    val samplesToRead = bufferInfo.size / 3
                                    shortsCount = samplesToRead
                                    if (pcmTransferBuffer.size < shortsCount) pcmTransferBuffer = ShortArray(samplesToRead * 2)
                                    val bytes = ByteArray(bufferInfo.size)
                                    outputBuffer.get(bytes)
                                    for (i in 0 until samplesToRead) {
                                        val bIdx = i * 3
                                        val s = ((bytes[bIdx + 2].toInt() shl 8) or (bytes[bIdx + 1].toInt() and 0xFF)).toShort()
                                        pcmTransferBuffer[i] = s
                                    }
                                } else {
                                    val shortsToRead = bufferInfo.size / 2
                                    shortsCount = shortsToRead
                                    if (pcmTransferBuffer.size < shortsCount) pcmTransferBuffer = ShortArray(shortsCount * 2)
                                    outputBuffer.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(pcmTransferBuffer, 0, shortsToRead)
                                }

                                val (stereoPcmRaw, stereoSizeRaw) = if (channelCount == 2) {
                                    Pair(pcmTransferBuffer, shortsCount)
                                } else {
                                    val downmixed = downmixToStereo(pcmTransferBuffer, shortsCount, channelCount)
                                    Pair(downmixed, downmixed.size)
                                }

                                val (stereoPcm, stereoSize) = if (actualSinkSampleRate != sampleRate && sampleRate > 0) {
                                    val resampled = resampleStereoPcm16(stereoPcmRaw, stereoSizeRaw, sampleRate, actualSinkSampleRate)
                                    Pair(resampled, resampled.size)
                                } else {
                                    Pair(stereoPcmRaw, stereoSizeRaw)
                                }

                                // 1. 4-Stem Audio Source Separation (Vocals, Drums, Bass, Melodies/Instruments)
                                if (stemsLive.isEnabled && stemsLive.modifiesPcm) {
                                    stemProcessor.processStereoPcm16(stereoPcm, stereoSize, stemsLive, actualSinkSampleRate)
                                }

                                // 2. Pass through Audiophile DSP (Equalizer, Bass, Reverb)
                                dspProcessor.processPcm16(stereoPcm, stereoSize, dspLive)

                                // 3. Write PCM directly to active sink (AAudio MMAP Exclusive or AudioTrack)
                                val written = if (usedAAudio && activeNativeAAudio != null) {
                                    when {
                                        targetOutputEncoding == AudioFormat.ENCODING_PCM_FLOAT -> {
                                            if (floatTransferBuffer.size < stereoSize) floatTransferBuffer = FloatArray(stereoSize * 2)
                                            for (i in 0 until stereoSize) {
                                                floatTransferBuffer[i] = stereoPcm[i] / 32768f
                                            }
                                            activeNativeAAudio.writeFloats(floatTransferBuffer, 0, stereoSize)
                                        }
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                            targetOutputEncoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                                            val neededBytes = stereoSize * 3
                                            if (rawByteTransferBuffer.size < neededBytes) rawByteTransferBuffer = ByteArray(neededBytes * 2)
                                            for (i in 0 until stereoSize) {
                                                val s = stereoPcm[i].toInt() shl 8
                                                val b = i * 3
                                                rawByteTransferBuffer[b] = (s and 0xFF).toByte()
                                                rawByteTransferBuffer[b + 1] = ((s shr 8) and 0xFF).toByte()
                                                rawByteTransferBuffer[b + 2] = ((s shr 16) and 0xFF).toByte()
                                            }
                                            activeNativeAAudio.writeBytes(rawByteTransferBuffer, 0, neededBytes)
                                        }
                                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                            targetOutputEncoding == AudioFormat.ENCODING_PCM_32BIT -> {
                                            val neededBytes = stereoSize * 4
                                            if (rawByteTransferBuffer.size < neededBytes) rawByteTransferBuffer = ByteArray(neededBytes * 2)
                                            for (i in 0 until stereoSize) {
                                                val s = stereoPcm[i].toInt() shl 16
                                                val b = i * 4
                                                rawByteTransferBuffer[b] = (s and 0xFF).toByte()
                                                rawByteTransferBuffer[b + 1] = ((s shr 8) and 0xFF).toByte()
                                                rawByteTransferBuffer[b + 2] = ((s shr 16) and 0xFF).toByte()
                                                rawByteTransferBuffer[b + 3] = ((s shr 24) and 0xFF).toByte()
                                            }
                                            activeNativeAAudio.writeBytes(rawByteTransferBuffer, 0, neededBytes)
                                        }
                                        else -> activeNativeAAudio.writeShorts(stereoPcm, 0, stereoSize)
                                    }
                                } else {
                                    activeTrack?.write(stereoPcm, 0, stereoSize) ?: 0
                                }

                                if (written < 0) {
                                    lastErrorCode = written
                                    recoveryEvents++
                                    Log.w("AurisMediaDecoder", "Audio sink write error code: $written")
                                    if (written == AudioTrack.ERROR_DEAD_OBJECT || written == -32) {
                                        codec.releaseOutputBuffer(outIndex, false)
                                        break
                                    }
                                }
                            }

                            // Adaptive XRun buffer tuning for glitch avoidance
                            if (usedAAudio && activeNativeAAudio != null) {
                                val snap = activeNativeAAudio.getTelemetry()
                                if (snap != null && snap.underrunCount > prevUnderruns) {
                                    prevUnderruns = snap.underrunCount
                                    recoveryEvents++
                                    emitTelemetry("STARTED")
                                }
                            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && activeTrack != null) {
                                val currentUnderruns = activeTrack.underrunCount
                                if (currentUnderruns > prevUnderruns) {
                                    prevUnderruns = currentUnderruns
                                    val curBuf = activeTrack.bufferSizeInFrames
                                    val cap = activeTrack.bufferCapacityInFrames
                                    if (curBuf < cap) {
                                        val expanded = (curBuf + burstFrames).coerceAtMost(cap)
                                        activeTrack.setBufferSizeInFrames(expanded)
                                        recoveryEvents++
                                    }
                                    emitTelemetry("STARTED")
                                }
                            }

                            val now = System.currentTimeMillis()
                            if (now - lastTelemetryEmitMs > 1000L) {
                                lastTelemetryEmitMs = now
                                emitTelemetry("STARTED")
                            }
                        }

                        codec.releaseOutputBuffer(outIndex, false)

                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            if (activeLoop != null && activeLoop.isActive && activeLoop.endMs > activeLoop.startMs) {
                                val targetSeekUs = activeLoop.startMs * 1000L
                                extractor.seekTo(targetSeekUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                                codec.flush()
                                currentPositionUs = targetSeekUs
                            } else {
                                isEos = true
                            }
                        }
                    }
                }

                if (activeSessionId.get() == mySessionId) {
                    emitTelemetry("STOPPED")
                    if (isActive && isEos) {
                        onCompletion()
                    }
                }
            } catch (ce: CancellationException) {
                // Cancellation (from Next / Previous / Stop / track switch) must NEVER invoke onCompletion() or onError()
                throw ce
            } catch (e: Exception) {
                Log.e("AurisMediaDecoder", "Decoding error on track: ${track.title}", e)
                if (activeSessionId.get() == mySessionId && isActive) {
                    onTelemetry(StreamRuntimeTelemetry(streamState = "ERROR_EXCEPTION", lastErrorCode = -99))
                    onError(e.message ?: "Unable to decode ${track.format} stream")
                }
            } finally {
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
                }
                try { activeNativeAAudio?.release() } catch (_: Exception) {}
                try { activeTrack?.pause() } catch (_: Exception) {}
                try { activeTrack?.flush() } catch (_: Exception) {}
                try { activeTrack?.stop() } catch (_: Exception) {}
                try { activeTrack?.release() } catch (_: Exception) {}
                try { codec?.stop() } catch (_: Exception) {}
                try { codec?.release() } catch (_: Exception) {}
                try { extractor?.release() } catch (_: Exception) {}
            }
        }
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

    private data class BuiltAudioTrack(
        val audioTrack: AudioTrack,
        val sampleRate: Int,
        val encoding: Int
    )

    private fun buildAudioTrackWithFallback(
        requestedRate: Int,
        preferredEncoding: Int,
        multiplier: Int,
        requestedPerfModeInt: Int
    ): BuiltAudioTrack {
        val attributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()

        val candidates = listOf(
            requestedRate.coerceIn(8000, 192000) to preferredEncoding,
            requestedRate.coerceIn(8000, 192000) to AudioFormat.ENCODING_PCM_16BIT,
            48000 to AudioFormat.ENCODING_PCM_16BIT,
            44100 to AudioFormat.ENCODING_PCM_16BIT
        ).distinct()

        var lastException: Exception? = null
        for ((rate, enc) in candidates) {
            try {
                val minBuf = AudioTrack.getMinBufferSize(
                    rate,
                    AudioFormat.CHANNEL_OUT_STEREO,
                    enc
                ).coerceAtLeast(8192)
                val bufBytes = (minBuf * multiplier).coerceAtLeast(8192)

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
                    b.setPerformanceMode(requestedPerfModeInt)
                }
                return BuiltAudioTrack(b.build(), rate, enc)
            } catch (e: Exception) {
                lastException = e
                Log.w("AurisMediaDecoder", "AudioTrack open failed at $rate Hz / enc=$enc, trying fallback", e)
            }
        }
        throw lastException ?: IllegalStateException("Unable to configure AudioTrack for output")
    }

    private fun resampleStereoPcm16(
        input: ShortArray,
        inputSize: Int,
        srcRate: Int,
        dstRate: Int
    ): ShortArray {
        val srcFrames = inputSize / 2
        if (srcFrames <= 1 || srcRate <= 0 || dstRate <= 0) return input.copyOf(inputSize)
        val dstFrames = ((srcFrames.toLong() * dstRate) / srcRate).toInt().coerceAtLeast(1)
        val out = ShortArray(dstFrames * 2)
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        for (i in 0 until dstFrames) {
            val pos = i * ratio
            val idx = pos.toInt().coerceIn(0, srcFrames - 1)
            val nextIdx = (idx + 1).coerceAtMost(srcFrames - 1)
            val frac = (pos - idx).toFloat()
            val l = input[idx * 2] * (1f - frac) + input[nextIdx * 2] * frac
            val r = input[idx * 2 + 1] * (1f - frac) + input[nextIdx * 2 + 1] * frac
            out[i * 2] = l.toInt().coerceIn(-32768, 32767).toShort()
            out[i * 2 + 1] = r.toInt().coerceIn(-32768, 32767).toShort()
        }
        return out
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
        }
    }

    fun seekTo(positionMs: Long) {
        val targetUs = positionMs * 1000L
        currentPositionUs = targetUs
        pendingSeekUs = targetUs
    }

    fun pause() {
        isPaused = true
        synchronized(trackLock) {
            try {
                audioTrack?.pause()
            } catch (_: Exception) {}
            try {
                nativeAAudio?.pause()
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
        }
    }

    fun updatePlaybackSpeed(speed: Float, pitchLock: Boolean) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            synchronized(trackLock) {
                audioTrack?.let { at ->
                    try {
                        val p = at.playbackParams
                        p.speed = speed.coerceIn(0.5f, 2.0f)
                        p.pitch = if (pitchLock) 1.0f else speed.coerceIn(0.5f, 2.0f)
                        at.playbackParams = p
                    } catch (_: Exception) {}
                }
            }
        }
    }

    private fun releaseCurrentAudioTrack() {
        synchronized(trackLock) {
            val at = audioTrack
            val nat = nativeAAudio
            audioTrack = null
            nativeAAudio = null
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
            try { nat?.release() } catch (_: Exception) {}
            try {
                at?.pause()
                at?.flush()
                at?.stop()
                at?.release()
            } catch (_: Exception) {}
        }
    }

    fun stop() {
        activeSessionId.incrementAndGet()
        isPaused = false
        isPlaying = false
        pendingSeekUs = null
        playbackJob?.cancel()
        playbackJob = null
        releaseCurrentAudioTrack()
    }
}
