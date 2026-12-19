package com.example.audio.radio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaCodec
import android.media.MediaDataSource
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import com.example.audio.analysis.SpectralObservatoryEngine
import com.example.audio.analysis.SpectralSourcePoint
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.OutputEngineType
import com.example.audio.usb.UsbGenericDriverManager
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.min

/**
 * Decodes live HTTP / ICY Internet Radio streams via OkHttp + MediaExtractor/MediaCodec into
 * stereo PCM float buffers, routes all audio through Cinencci's [DspProcessor] (including 64-bit
 * Cinencci Sound, EQ, FIR, Spatial, ReplayGain), meters actual received bytes via [RadioDataLimiter],
 * updates [SpectralObservatoryEngine], and writes to the active output sink (Generic USB DAC / AudioTrack).
 */
class InternetRadioPlayer(
    context: Context,
    private val dataLimiter: RadioDataLimiter? = null,
    private val okHttpClient: OkHttpClient = RadioBrowserClientFactory.createOkHttpClient()
) {
    interface Listener {
        fun onStreamBuffering(station: RadioStation)
        fun onStreamStarted(
            station: RadioStation,
            sampleRateHz: Int,
            channels: Int,
            codecLabel: String,
            dspVerified: Boolean
        )
        fun onIcyMetadata(title: String)
        fun onStreamPaused()
        fun onStreamStopped()
        fun onStreamError(message: String, availability: InternetRadioAvailability)
    }

    private val appContext = context.applicationContext
    private val isStopRequested = AtomicBoolean(false)
    private val isPauseRequested = AtomicBoolean(false)
    private val pauseLock = Object()
    private val activeSessionId = AtomicLong(0L)
    @Volatile
    private var activeThread: Thread? = null
    @Volatile
    private var activeCall: Call? = null
    @Volatile
    private var activeListener: Listener? = null
    @Volatile
    private var currentVolumeFraction: Float = 1.0f

    fun setVolumeFraction(fraction: Float) {
        currentVolumeFraction = fraction.coerceIn(0f, 1f)
    }

    fun startStream(
        station: RadioStation,
        dspProcessor: DspProcessor,
        dspSettingsProvider: () -> DspSettings,
        engineSettingsProvider: () -> AudiophileSettings,
        spectralObservatory: SpectralObservatoryEngine?,
        usbGenericDriverManager: UsbGenericDriverManager?,
        listener: Listener
    ) {
        stopStream()
        if (dataLimiter != null && !dataLimiter.canStartOrContinueStreaming()) {
            listener.onStreamError(
                "Data allowance exhausted. Streaming blocked until limit resets or increases.",
                InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
            )
            return
        }

        val sessionId = activeSessionId.incrementAndGet()
        activeListener = listener
        isStopRequested.set(false)
        isPauseRequested.set(false)

        listener.onStreamBuffering(station)

        val t = Thread({
            runStreamLoop(
                sessionId = sessionId,
                station = station,
                dspProcessor = dspProcessor,
                dspSettingsProvider = dspSettingsProvider,
                engineSettingsProvider = engineSettingsProvider,
                spectralObservatory = spectralObservatory,
                usbGenericDriverManager = usbGenericDriverManager,
                listener = listener
            )
        }, "CinencciRadioDecodeThread-$sessionId")
        t.priority = Thread.MAX_PRIORITY - 1
        activeThread = t
        t.start()
    }

    fun pauseStream(listener: Listener? = null) {
        isPauseRequested.set(true)
        synchronized(pauseLock) { pauseLock.notifyAll() }
        listener?.onStreamPaused()
    }

    fun resumeStream() {
        isPauseRequested.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }
    }

    fun stopStream(listener: Listener? = null) {
        activeSessionId.incrementAndGet()
        isStopRequested.set(true)
        isPauseRequested.set(false)
        synchronized(pauseLock) { pauseLock.notifyAll() }
        try {
            activeCall?.cancel()
        } catch (_: Throwable) {}
        activeCall = null
        val prev = activeThread
        activeThread = null
        if (prev != null && prev !== Thread.currentThread()) {
            try {
                prev.interrupt()
                prev.join(700L)
            } catch (_: Throwable) {}
        }
        listener?.onStreamStopped()
    }

    private fun isAlive(sessionId: Long): Boolean =
        !isStopRequested.get() && activeSessionId.get() == sessionId

    private fun runStreamLoop(
        sessionId: Long,
        station: RadioStation,
        dspProcessor: DspProcessor,
        dspSettingsProvider: () -> DspSettings,
        engineSettingsProvider: () -> AudiophileSettings,
        spectralObservatory: SpectralObservatoryEngine?,
        usbGenericDriverManager: UsbGenericDriverManager?,
        listener: Listener
    ) {
        var ringSource: SlidingStreamMediaDataSource? = null
        var readerThread: Thread? = null
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        var audioTrack: AudioTrack? = null
        var genericUsbEngine: com.example.audio.nativeengine.NativeUsbDacEngine? = null
        var dataLimitHit = false

        try {
            val candidateUrls = resolvePlayableUrls(station.resolvedUrl.ifBlank { station.streamUrl })
            if (dataLimiter != null && !dataLimiter.canStartOrContinueStreaming()) {
                if (isAlive(sessionId)) {
                    listener.onStreamError(
                        "Data allowance exhausted. Streaming stopped.",
                        InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
                    )
                }
                return
            }

            if (candidateUrls.isEmpty()) {
                if (isAlive(sessionId)) {
                    listener.onStreamError(
                        "No playable stream URL resolved for ${station.name}.",
                        InternetRadioAvailability.STREAM_UNAVAILABLE
                    )
                }
                return
            }

            var openedResponse: Response? = null
            var openedUrl = candidateUrls.first()
            var lastConnectErr: String? = null
            for (url in candidateUrls) {
                if (!isAlive(sessionId)) return
                if (dataLimiter != null && !dataLimiter.canStartOrContinueStreaming()) {
                    dataLimitHit = true
                    break
                }
                try {
                    val req = Request.Builder()
                        .url(url)
                        .header("User-Agent", USER_AGENT)
                        .header("Icy-MetaData", "1")
                        .build()
                    val call = okHttpClient.newCall(req)
                    activeCall = call
                    val resp = call.execute()
                    if (resp.isSuccessful && resp.body != null) {
                        val ct = resp.header("Content-Type")
                        if (RadioPlaylistResolver.looksLikePlaylistUrl(url, ct)) {
                            val playlistBytes = resp.body?.bytes() ?: ByteArray(0)
                            resp.close()
                            if (dataLimiter != null && playlistBytes.isNotEmpty() &&
                                !dataLimiter.recordNetworkBytes(playlistBytes.size.toLong())
                            ) {
                                dataLimitHit = true
                                break
                            }
                            val nested = RadioPlaylistResolver.extractStreamUrlsFromPlaylist(
                                String(playlistBytes, Charsets.UTF_8),
                                url
                            )
                            if (nested.isNotEmpty()) {
                                val nestedReq = Request.Builder()
                                    .url(nested.first())
                                    .header("User-Agent", USER_AGENT)
                                    .header("Icy-MetaData", "1")
                                    .build()
                                val nestedCall = okHttpClient.newCall(nestedReq)
                                activeCall = nestedCall
                                val nestedResp = nestedCall.execute()
                                if (nestedResp.isSuccessful && nestedResp.body != null) {
                                    openedResponse = nestedResp
                                    openedUrl = nested.first()
                                    break
                                } else {
                                    nestedResp.close()
                                }
                            }
                        } else {
                            openedResponse = resp
                            openedUrl = url
                            break
                        }
                    } else {
                        lastConnectErr = "HTTP ${resp.code} ${resp.message}"
                        resp.close()
                    }
                } catch (_: DataLimitExhaustedException) {
                    dataLimitHit = true
                    break
                } catch (t: Throwable) {
                    lastConnectErr = t.message ?: "Stream connection error"
                }
            }

            if (dataLimitHit || (dataLimiter != null && !dataLimiter.canStartOrContinueStreaming())) {
                openedResponse?.close()
                if (isAlive(sessionId)) {
                    listener.onStreamError(
                        "Data allowance exhausted. Streaming stopped.",
                        InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
                    )
                }
                return
            }

            val resp = openedResponse ?: run {
                if (isAlive(sessionId)) {
                    listener.onStreamError(
                        lastConnectErr ?: "Stream unreachable for ${station.name}.",
                        InternetRadioAvailability.STREAM_UNAVAILABLE
                    )
                }
                return
            }

            val icyMetaInt = resp.header("icy-metaint")?.toIntOrNull()?.coerceAtLeast(0) ?: 0
            val contentType = resp.header("Content-Type")?.lowercase().orEmpty()
            val rawStream = resp.body!!.byteStream()
            val bodyStream: InputStream = dataLimiter?.wrapMeteredStream(rawStream) ?: rawStream

            val dataSource = SlidingStreamMediaDataSource(capacityBytes = 1024 * 1024)
            ringSource = dataSource

            readerThread = Thread({
                pumpHttpIcyStream(
                    sessionId = sessionId,
                    input = bodyStream,
                    icyMetaInt = icyMetaInt,
                    dataSource = dataSource,
                    onIcyTitle = { title ->
                        if (isAlive(sessionId)) listener.onIcyMetadata(title)
                    },
                    onDataLimitExhausted = {
                        dataLimitHit = true
                        runCatching { activeCall?.cancel() }
                        isStopRequested.set(true)
                        listener.onStreamError(
                            "Data allowance exhausted. Streaming stopped.",
                            InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
                        )
                    }
                )
            }, "CinencciRadioHttpPump-$sessionId").apply {
                isDaemon = true
                start()
            }

            dataSource.awaitInitialPrefill(minBytes = 12 * 1024, timeoutMs = 6000L) {
                isAlive(sessionId)
            }
            if (!isAlive(sessionId)) return

            extractor = MediaExtractor()
            extractor.setDataSource(dataSource)

            var audioTrackIdx = -1
            var trackFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIdx = i
                    trackFormat = fmt
                    break
                }
            }
            if (audioTrackIdx < 0 || trackFormat == null) {
                if (isAlive(sessionId) && !dataLimitHit) {
                    listener.onStreamError(
                        "Unsupported or unreadable stream format ($contentType).",
                        InternetRadioAvailability.STREAM_UNAVAILABLE
                    )
                }
                return
            }

            extractor.selectTrack(audioTrackIdx)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: "audio/mpeg"
            var sampleRate = if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 384000)
            } else {
                44100
            }
            var channels = if (trackFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                trackFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
            } else {
                2
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                trackFormat.setInteger(MediaFormat.KEY_PCM_ENCODING, AudioFormat.ENCODING_PCM_FLOAT)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            dspProcessor.updateFilters(dspSettingsProvider(), sampleRate)

            val engineSettings = engineSettingsProvider()
            var usingGenericUsb = false
            if (engineSettings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB &&
                usbGenericDriverManager != null
            ) {
                val usbOutcome = usbGenericDriverManager.openAndStartSession(
                    requestedSampleRate = sampleRate,
                    requestedChannels = 2,
                    requestedBits = 24,
                    hardwareVolumeMode = engineSettings.isGenericUsbHardwareVolumeEnabled,
                    initialVolumeFraction = currentVolumeFraction,
                    startPaused = false
                )
                if (usbOutcome is UsbGenericDriverManager.OpenOutcome.Success) {
                    genericUsbEngine = usbOutcome.session.engine
                    usingGenericUsb = true
                    sampleRate = usbOutcome.session.actualSampleRate.coerceIn(8000, 384000)
                }
            }

            var trackEncoding = AudioFormat.ENCODING_PCM_FLOAT
            if (!usingGenericUsb) {
                audioTrack = createRadioAudioTrack(sampleRate).also { built ->
                    trackEncoding = built.second
                }.first
                audioTrack.play()
            }

            val codecLabel = when {
                mime.contains("aac") || mime.contains("mp4a") -> "AAC"
                mime.contains("mpeg") -> "MP3"
                mime.contains("opus") -> "Opus"
                mime.contains("vorbis") -> "Ogg Vorbis"
                mime.contains("flac") -> "FLAC"
                else -> station.codec.ifBlank { mime.substringAfter('/').uppercase() }
            }

            listener.onStreamStarted(
                station = station.copy(resolvedUrl = openedUrl),
                sampleRateHz = sampleRate,
                channels = channels,
                codecLabel = codecLabel,
                dspVerified = true
            )
            spectralObservatory?.markPlaybackActive(true)

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputPcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            var floatScratch = FloatArray(16384)
            var shortScratch = ShortArray(16384)
            var byteScratch = ByteArray(32768)

            while (isAlive(sessionId)) {
                if (dataLimitHit || (dataLimiter != null && !dataLimiter.canStartOrContinueStreaming())) {
                    dataLimitHit = true
                    listener.onStreamError(
                        "Data allowance exhausted. Streaming stopped.",
                        InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
                    )
                    break
                }

                if (isPauseRequested.get()) {
                    try {
                        if (audioTrack?.playState == AudioTrack.PLAYSTATE_PLAYING) {
                            audioTrack.pause()
                        }
                        spectralObservatory?.markPlaybackActive(false)
                        synchronized(pauseLock) {
                            if (isPauseRequested.get() && isAlive(sessionId)) {
                                pauseLock.wait()
                            }
                        }
                    } catch (_: InterruptedException) {
                        break
                    }
                    continue
                } else if (audioTrack != null && audioTrack.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    try {
                        audioTrack.play()
                        spectralObservatory?.markPlaybackActive(true)
                    } catch (_: Throwable) {}
                }

                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val readSize = extractor.readSampleData(inBuf, 0)
                            if (readSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val pts = extractor.sampleTime.coerceAtLeast(0L)
                                codec.queueInputBuffer(inIdx, 0, readSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 15_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            val newRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8000, 384000)
                            if (newRate != sampleRate && !usingGenericUsb) {
                                sampleRate = newRate
                                dspProcessor.updateFilters(dspSettingsProvider(), sampleRate)
                                runCatching {
                                    audioTrack?.stop()
                                    audioTrack?.release()
                                }
                                val rebuilt = createRadioAudioTrack(sampleRate)
                                audioTrack = rebuilt.first
                                trackEncoding = rebuilt.second
                                audioTrack?.play()
                            }
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 2)
                        }
                        outputPcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        } else {
                            AudioFormat.ENCODING_PCM_16BIT
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufferInfo.size > 0) {
                            outBuf.position(bufferInfo.offset)
                            outBuf.limit(bufferInfo.offset + bufferInfo.size)
                            val stereoSamples = convertDecodedToStereoFloats(
                                buffer = outBuf,
                                byteCount = bufferInfo.size,
                                pcmEncoding = outputPcmEncoding,
                                channels = channels,
                                scratch = floatScratch,
                                onGrow = { floatScratch = it }
                            )
                            if (stereoSamples > 0) {
                                val dspCfg = dspSettingsProvider()
                                dspProcessor.processStereoFloats(floatScratch, stereoSamples, dspCfg)
                                spectralObservatory?.pushInterleavedFloats(
                                    point = SpectralSourcePoint.OUTPUT_STREAM,
                                    interleaved = floatScratch,
                                    sampleCount = stereoSamples,
                                    sampleRateHz = sampleRate,
                                    bitDepth = 32,
                                    channels = 2
                                )

                                val engCfg = engineSettingsProvider()
                                val volScale = if (usingGenericUsb && engCfg.isGenericUsbHardwareVolumeEnabled) {
                                    1.0f
                                } else if (engCfg.bypassAndroidVolume) {
                                    1.0f
                                } else {
                                    currentVolumeFraction
                                }
                                if (volScale < 0.999f) {
                                    for (i in 0 until stereoSamples) {
                                        floatScratch[i] *= volScale
                                    }
                                }

                                if (usingGenericUsb && genericUsbEngine != null) {
                                    val neededBytes = stereoSamples * 3
                                    if (byteScratch.size < neededBytes) {
                                        byteScratch = ByteArray(neededBytes * 2)
                                    }
                                    packFloatsTo24Le(floatScratch, stereoSamples, byteScratch)
                                    genericUsbEngine.writeBytes(byteScratch, 0, neededBytes)
                                } else if (audioTrack != null) {
                                    if (trackEncoding == AudioFormat.ENCODING_PCM_FLOAT && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                        audioTrack.write(floatScratch, 0, stereoSamples, AudioTrack.WRITE_BLOCKING)
                                    } else {
                                        if (shortScratch.size < stereoSamples) {
                                            shortScratch = ShortArray(stereoSamples * 2)
                                        }
                                        for (i in 0 until stereoSamples) {
                                            val clamped = floatScratch[i].coerceIn(-1f, 1f)
                                            shortScratch[i] = (clamped * 32767f).toInt().toShort()
                                        }
                                        audioTrack.write(shortScratch, 0, stereoSamples)
                                    }
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            if (isAlive(sessionId) && !dataLimitHit) {
                                listener.onStreamError(
                                    "Radio stream ended unexpectedly.",
                                    InternetRadioAvailability.STREAM_UNAVAILABLE
                                )
                            }
                            break
                        }
                    }
                }
            }
        } catch (_: DataLimitExhaustedException) {
            if (isAlive(sessionId)) {
                listener.onStreamError(
                    "Data allowance exhausted. Streaming stopped.",
                    InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
                )
            }
        } catch (t: Throwable) {
            if (isAlive(sessionId) && !dataLimitHit) {
                Log.w(TAG, "Radio playback error for ${station.name}", t)
                listener.onStreamError(
                    t.message ?: "Radio stream interrupted.",
                    InternetRadioAvailability.STREAM_UNAVAILABLE
                )
            }
        } finally {
            spectralObservatory?.markPlaybackActive(false)
            ringSource?.markClosed()
            runCatching { readerThread?.interrupt() }
            runCatching { activeCall?.cancel() }
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor?.release() }
            runCatching { audioTrack?.pause() }
            runCatching { audioTrack?.flush() }
            runCatching { audioTrack?.release() }
            if (genericUsbEngine != null && usbGenericDriverManager != null) {
                usbGenericDriverManager.closeSessionIfMatches(genericUsbEngine)
            }
        }
    }

    private fun resolvePlayableUrls(url: String): List<String> {
        if (url.isBlank()) return emptyList()
        if (!RadioPlaylistResolver.looksLikePlaylistUrl(url)) {
            return listOf(url)
        }
        if (dataLimiter != null && !dataLimiter.canStartOrContinueStreaming()) {
            return emptyList()
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", USER_AGENT)
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return listOf(url)
                val bytes = resp.body?.bytes() ?: ByteArray(0)
                if (dataLimiter != null && bytes.isNotEmpty() && !dataLimiter.recordNetworkBytes(bytes.size.toLong())) {
                    return emptyList()
                }
                val body = String(bytes, Charsets.UTF_8)
                val extracted = RadioPlaylistResolver.extractStreamUrlsFromPlaylist(body, url)
                extracted.ifEmpty { listOf(url) }
            }
        } catch (_: Throwable) {
            listOf(url)
        }
    }

    private fun pumpHttpIcyStream(
        sessionId: Long,
        input: InputStream,
        icyMetaInt: Int,
        dataSource: SlidingStreamMediaDataSource,
        onIcyTitle: (String) -> Unit,
        onDataLimitExhausted: () -> Unit
    ) {
        val buf = ByteArray(16384)
        var bytesUntilMeta = icyMetaInt
        try {
            while (isAlive(sessionId)) {
                if (icyMetaInt <= 0) {
                    val read = input.read(buf)
                    if (read <= 0) break
                    dataSource.appendBytes(buf, 0, read)
                } else {
                    val toRead = min(buf.size, bytesUntilMeta.coerceAtLeast(1))
                    val read = input.read(buf, 0, toRead)
                    if (read <= 0) break
                    dataSource.appendBytes(buf, 0, read)
                    bytesUntilMeta -= read
                    if (bytesUntilMeta <= 0) {
                        val lenByte = input.read()
                        if (lenByte < 0) break
                        val metaBytes = lenByte * 16
                        if (metaBytes > 0) {
                            val metaBuf = ByteArray(metaBytes)
                            var offset = 0
                            while (offset < metaBytes && isAlive(sessionId)) {
                                val r = input.read(metaBuf, offset, metaBytes - offset)
                                if (r <= 0) break
                                offset += r
                            }
                            val rawMeta = String(metaBuf, 0, offset, Charsets.UTF_8)
                            parseIcyStreamTitle(rawMeta)?.let(onIcyTitle)
                        }
                        bytesUntilMeta = icyMetaInt
                    }
                }
            }
        } catch (_: DataLimitExhaustedException) {
            onDataLimitExhausted()
        } catch (_: Throwable) {
        } finally {
            dataSource.markClosed()
            runCatching { input.close() }
        }
    }

    private fun parseIcyStreamTitle(raw: String): String? {
        val marker = "StreamTitle='"
        val start = raw.indexOf(marker, ignoreCase = true)
        if (start < 0) return null
        val rest = raw.substring(start + marker.length)
        val end = rest.indexOf("';")
        val title = (if (end >= 0) rest.substring(0, end) else rest.substringBefore('\''))
            .trim()
        return title.takeIf { it.isNotBlank() }
    }

    private fun createRadioAudioTrack(sampleRateHz: Int): Pair<AudioTrack, Int> {
        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val enc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            AudioFormat.ENCODING_PCM_FLOAT
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
        val frameBytes = if (enc == AudioFormat.ENCODING_PCM_FLOAT) 8 else 4
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_OUT_STEREO,
            enc
        ).coerceAtLeast(16384)
        val targetBuf = ((minBuf * 3 + frameBytes - 1) / frameBytes) * frameBytes
        val fmt = AudioFormat.Builder()
            .setSampleRate(sampleRateHz)
            .setEncoding(enc)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        return AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(fmt)
            .setBufferSizeInBytes(targetBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build() to enc
    }

    private fun convertDecodedToStereoFloats(
        buffer: ByteBuffer,
        byteCount: Int,
        pcmEncoding: Int,
        channels: Int,
        scratch: FloatArray,
        onGrow: (FloatArray) -> Unit
    ): Int {
        val ch = channels.coerceIn(1, 2)
        val orderBuf = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        var outBuf = scratch
        if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val totalSamples = byteCount / 4
            val frames = totalSamples / ch
            val needed = frames * 2
            if (outBuf.size < needed) {
                outBuf = FloatArray(needed * 2)
                onGrow(outBuf)
            }
            val fb = orderBuf.asFloatBuffer()
            if (ch == 2) {
                fb.get(outBuf, 0, needed)
            } else {
                for (f in 0 until frames) {
                    val v = fb.get()
                    outBuf[f * 2] = v
                    outBuf[f * 2 + 1] = v
                }
            }
            return needed
        } else {
            val totalSamples = byteCount / 2
            val frames = totalSamples / ch
            val needed = frames * 2
            if (outBuf.size < needed) {
                outBuf = FloatArray(needed * 2)
                onGrow(outBuf)
            }
            val sb = orderBuf.asShortBuffer()
            if (ch == 2) {
                for (i in 0 until needed) {
                    outBuf[i] = sb.get() / 32768.0f
                }
            } else {
                for (f in 0 until frames) {
                    val v = sb.get() / 32768.0f
                    outBuf[f * 2] = v
                    outBuf[f * 2 + 1] = v
                }
            }
            return needed
        }
    }

    private fun packFloatsTo24Le(floats: FloatArray, count: Int, outBytes: ByteArray) {
        var base = 0
        for (i in 0 until count) {
            var s = floats[i]
            if (s > 1f) s = 1f else if (s < -1f) s = -1f
            var v = (s * 8388607.0f).toInt()
            if (v > 8388607) v = 8388607 else if (v < -8388608) v = -8388608
            outBytes[base] = (v and 0xFF).toByte()
            outBytes[base + 1] = ((v ushr 8) and 0xFF).toByte()
            outBytes[base + 2] = ((v ushr 16) and 0xFF).toByte()
            base += 3
        }
    }

    private class SlidingStreamMediaDataSource(
        private val capacityBytes: Int
    ) : MediaDataSource() {
        private val lock = Object()
        private val ring = ByteArray(capacityBytes)
        private var writeOffset: Long = 0L
        private var closed: Boolean = false

        fun appendBytes(src: ByteArray, offset: Int, len: Int) {
            if (len <= 0) return
            synchronized(lock) {
                var srcPos = offset
                var remaining = len
                while (remaining > 0) {
                    val ringPos = (writeOffset % capacityBytes).toInt()
                    val chunk = min(remaining, capacityBytes - ringPos)
                    System.arraycopy(src, srcPos, ring, ringPos, chunk)
                    writeOffset += chunk
                    srcPos += chunk
                    remaining -= chunk
                }
                lock.notifyAll()
            }
        }

        fun awaitInitialPrefill(minBytes: Int, timeoutMs: Long, keepWaiting: () -> Boolean) {
            val deadline = System.currentTimeMillis() + timeoutMs
            synchronized(lock) {
                while (!closed && writeOffset < minBytes && keepWaiting()) {
                    val left = deadline - System.currentTimeMillis()
                    if (left <= 0L) break
                    try {
                        lock.wait(min(left, 100L))
                    } catch (_: InterruptedException) {
                        break
                    }
                }
            }
        }

        fun markClosed() {
            synchronized(lock) {
                closed = true
                lock.notifyAll()
            }
        }

        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
            if (size == 0) return 0
            if (position < 0L) return -1
            synchronized(lock) {
                while (position >= writeOffset) {
                    if (closed) return -1
                    try {
                        lock.wait(100L)
                    } catch (_: InterruptedException) {
                        return -1
                    }
                }
                val oldestAvailable = (writeOffset - capacityBytes).coerceAtLeast(0L)
                if (position < oldestAvailable) {
                    return -1
                }
                val available = (writeOffset - position).toInt().coerceAtMost(size)
                var copied = 0
                var curPos = position
                while (copied < available) {
                    val ringIdx = (curPos % capacityBytes).toInt()
                    val chunk = min(available - copied, capacityBytes - ringIdx)
                    System.arraycopy(ring, ringIdx, buffer, offset + copied, chunk)
                    copied += chunk
                    curPos += chunk
                }
                return copied
            }
        }

        override fun getSize(): Long = -1L

        override fun close() {
            markClosed()
        }
    }

    companion object {
        private const val TAG = "InternetRadioPlayer"
        private const val USER_AGENT = "CinencciAudioPlayer/1.13.0"
    }
}
