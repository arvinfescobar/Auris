package com.example.audio.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.util.LruCache
import com.example.audio.decoder.DirectAiffPcmReader
import com.example.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Extracts a normalized static waveform amplitude envelope ([barCount] bars in [0.08f, 1.0f])
 * for Cinencci's frosted glass seekbar without loading full tracks into memory.
 *
 * Strategy:
 * - Uncompressed PCM (WAV/RF64, AIFF/AIFC) and 1-bit DSD (DSF/DFF): strided FileChannel random-access
 *   sampling across [barCount] evenly spaced windows (<25ms even on multi-GB Hi-Res files).
 * - Compressed codecs (FLAC, ALAC, MP3, AAC, Opus, Ogg): sparse MediaExtractor + single flushed
 *   MediaCodec seek sampling across representative points interpolated to [barCount] bars.
 * - Synthetic / Demo / Robolectric-safe fallback: deterministic multi-harmonic musical envelope.
 */
object WaveformEnvelopeExtractor {

    const val DEFAULT_BAR_COUNT = 96
    private const val MIN_FLOOR = 0.08f
    private const val MAX_CACHE_ENTRIES = 48

    private val cache = LruCache<String, FloatArray>(MAX_CACHE_ENTRIES)

    suspend fun extractEnvelope(
        context: Context,
        track: Track?,
        barCount: Int = DEFAULT_BAR_COUNT
    ): FloatArray {
        val count = barCount.coerceIn(24, 160)
        if (track == null) return FloatArray(count) { MIN_FLOOR }
        val key = cacheKey(track, count)
        synchronized(cache) {
            cache.get(key)?.let { return it }
        }
        val computed = withContext(Dispatchers.IO) {
            extractBlocking(context, track, count)
        }
        synchronized(cache) {
            cache.put(key, computed)
        }
        return computed
    }

    fun getCachedOrNull(track: Track?, barCount: Int = DEFAULT_BAR_COUNT): FloatArray? {
        if (track == null) return null
        val key = cacheKey(track, barCount.coerceIn(24, 160))
        synchronized(cache) {
            return cache.get(key)
        }
    }

    internal fun clearCache() {
        synchronized(cache) {
            cache.evictAll()
        }
    }

    private fun cacheKey(track: Track, barCount: Int): String {
        return "${track.uri}|${track.filePath}|${track.lastModifiedMs}|$barCount"
    }

    internal fun extractBlocking(
        context: Context,
        track: Track,
        barCount: Int = DEFAULT_BAR_COUNT
    ): FloatArray {
        val count = barCount.coerceIn(24, 160)
        val filePath = track.filePath
        val uriStr = track.uri

        if (filePath.startsWith("demo://") || uriStr.startsWith("demo://")) {
            return buildFallbackWaveform(track, count)
        }

        val localFile = filePath.takeIf {
            it.isNotBlank() && !it.startsWith("content://")
        }?.let { File(it) }?.takeIf { it.exists() && it.canRead() && it.length() >= 32L }

        if (localFile != null) {
            extractFromLocalFile(localFile, count)?.let { return it }
        }

        if (uriStr.startsWith("content://")) {
            extractFromContentUri(context, uriStr, count)?.let { return it }
        }

        // Compressed codec sparse decode fallback
        if (localFile != null || uriStr.startsWith("content://")) {
            extractViaSparseMediaCodec(context, localFile, uriStr, track.durationMs, count)
                ?.let { return it }
        }

        return buildFallbackWaveform(track, count)
    }

    internal fun extractFromLocalFile(file: File, barCount: Int = DEFAULT_BAR_COUNT): FloatArray? {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                extractFromFileChannel(raf.channel, raf.length(), barCount)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractFromContentUri(
        context: Context,
        contentUri: String,
        barCount: Int
    ): FloatArray? {
        return try {
            val uri = Uri.parse(contentUri)
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    val len = try { ch.size() } catch (_: Throwable) { -1L }
                    if (len >= 32L) return extractFromFileChannel(ch, len, barCount)
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    internal fun extractFromFileChannel(
        channel: FileChannel,
        fileLength: Long,
        barCount: Int = DEFAULT_BAR_COUNT
    ): FloatArray? {
        if (fileLength < 32L) return null
        val count = barCount.coerceIn(24, 160)
        val header = ByteArray(12)
        channel.position(0L)
        if (readFull(channel, ByteBuffer.wrap(header)) < 12) return null
        val id4 = String(header, 0, 4, Charsets.ISO_8859_1)

        return when (id4) {
            "RIFF", "RF64" -> extractWavChannel(channel, fileLength, count)
            "FORM" -> extractAiffChannel(channel, fileLength, count)
            "DSD " -> extractDsfChannel(channel, fileLength, count)
            "FRM8" -> extractDffChannel(channel, fileLength, count)
            else -> null
        }
    }

    private fun extractWavChannel(
        channel: FileChannel,
        fileLength: Long,
        barCount: Int
    ): FloatArray? {
        channel.position(0L)
        val riffHdr = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        if (readFull(channel, riffHdr) < 12) return null
        riffHdr.flip()
        val riffBytes = ByteArray(4)
        riffHdr.get(riffBytes)
        val riffId = String(riffBytes, Charsets.ISO_8859_1)
        if (riffId != "RIFF" && riffId != "RF64") return null
        riffHdr.int
        val waveBytes = ByteArray(4)
        riffHdr.get(waveBytes)
        if (String(waveBytes, Charsets.ISO_8859_1) != "WAVE") return null

        var audioFormat = 0
        var channels = 0
        var bitsPerSample = 0
        var dataOffset = -1L
        var dataSize = -1L

        val chunkHdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        var pos = 12L
        while (pos + 8L <= fileLength) {
            channel.position(pos)
            chunkHdr.clear()
            if (readFull(channel, chunkHdr) < 8) break
            chunkHdr.flip()
            val idBytes = ByteArray(4)
            chunkHdr.get(idBytes)
            val chunkId = String(idBytes, Charsets.ISO_8859_1)
            val chunkLen = chunkHdr.int.toLong() and 0xFFFFFFFFL
            val chunkStart = pos + 8L
            val safeEnd = minOf(fileLength, chunkStart + chunkLen)

            when (chunkId) {
                "fmt " -> if (chunkLen >= 16L && safeEnd <= fileLength) {
                    val fmtBuf = ByteBuffer.allocate(minOf(40, chunkLen.toInt())).order(ByteOrder.LITTLE_ENDIAN)
                    readFull(channel, fmtBuf)
                    fmtBuf.flip()
                    audioFormat = fmtBuf.short.toInt() and 0xFFFF
                    channels = fmtBuf.short.toInt() and 0xFFFF
                    fmtBuf.int // sampleRate
                    fmtBuf.int // byteRate
                    fmtBuf.short // blockAlign
                    bitsPerSample = fmtBuf.short.toInt() and 0xFFFF
                    if (audioFormat == 0xFFFE && fmtBuf.remaining() >= 10) {
                        fmtBuf.short
                        fmtBuf.short
                        fmtBuf.int
                        audioFormat = fmtBuf.short.toInt() and 0xFFFF
                    }
                }
                "data" -> {
                    dataOffset = chunkStart
                    dataSize = minOf(chunkLen, fileLength - chunkStart)
                    if (channels > 0 && bitsPerSample > 0) break
                }
            }
            val paddedLen = chunkLen + (chunkLen and 1L)
            pos = chunkStart + paddedLen
        }

        if (dataOffset < 0 || dataSize <= 0 || channels !in 1..8) return null
        val bytesPerSample = bitsPerSample / 8
        val isPcmInt = audioFormat == 1 && bytesPerSample in 1..4
        val isFloat = audioFormat == 3 && (bitsPerSample == 32 || bitsPerSample == 64)
        if (!isPcmInt && !isFloat) return null

        val frameBytes = bytesPerSample * channels
        val totalFrames = dataSize / frameBytes
        if (totalFrames <= 0L) return null

        val rawEnergies = FloatArray(barCount)
        val framesPerWindow = max(1, min(384, (totalFrames / barCount).toInt().coerceAtLeast(1)))
        val bufBytes = framesPerWindow * frameBytes
        val byteBuf = ByteBuffer.allocate(bufBytes).order(ByteOrder.LITTLE_ENDIAN)

        for (bar in 0 until barCount) {
            val startFrame = ((bar.toDouble() / barCount) * totalFrames).toLong()
                .coerceIn(0L, (totalFrames - framesPerWindow).coerceAtLeast(0L))
            val offset = dataOffset + startFrame * frameBytes
            val maxRead = min(bufBytes.toLong(), (dataOffset + dataSize) - offset).toInt()
            val alignedRead = (maxRead / frameBytes) * frameBytes
            if (alignedRead < frameBytes) continue

            channel.position(offset)
            byteBuf.clear()
            byteBuf.limit(alignedRead)
            val n = readFull(channel, byteBuf)
            val alignedN = (n / frameBytes) * frameBytes
            if (alignedN < frameBytes) continue
            byteBuf.flip()

            val sampleCount = alignedN / bytesPerSample
            var peak = 0.0
            var sumSq = 0.0
            for (s in 0 until sampleCount) {
                val sample = when {
                    audioFormat == 1 && bitsPerSample == 16 -> byteBuf.short / 32768.0
                    audioFormat == 1 && bitsPerSample == 24 -> {
                        val b0 = byteBuf.get().toInt() and 0xFF
                        val b1 = byteBuf.get().toInt() and 0xFF
                        val b2 = byteBuf.get().toInt()
                        ((b2 shl 16) or (b1 shl 8) or b0) / 8388608.0
                    }
                    audioFormat == 1 && bitsPerSample == 32 -> byteBuf.int / 2147483648.0
                    audioFormat == 1 && bitsPerSample == 8 -> ((byteBuf.get().toInt() and 0xFF) - 128) / 128.0
                    audioFormat == 3 && bitsPerSample == 32 -> byteBuf.float.toDouble().let { if (it.isFinite()) it else 0.0 }
                    audioFormat == 3 && bitsPerSample == 64 -> byteBuf.double.let { if (it.isFinite()) it else 0.0 }
                    else -> 0.0
                }
                val a = abs(sample)
                if (a > peak) peak = a
                sumSq += sample * sample
            }
            val rms = sqrt(sumSq / sampleCount.coerceAtLeast(1))
            rawEnergies[bar] = (0.62 * peak + 0.38 * rms).toFloat()
        }

        return normalizeEnergies(rawEnergies)
    }

    private fun extractAiffChannel(
        channel: FileChannel,
        fileLength: Long,
        barCount: Int
    ): FloatArray? {
        channel.position(0L)
        val hdrScan = ByteArray(minOf(fileLength, 512L * 1024L).toInt())
        val nHdr = readFull(channel, ByteBuffer.wrap(hdrScan))
        if (nHdr < 32) return null
        val hdr = DirectAiffPcmReader.parseHeaderFromBytes(hdrScan) ?: return null
        val frameBytes = hdr.blockAlign
        if (frameBytes <= 0 || hdr.dataSize <= 0L || hdr.dataOffset < 0L || hdr.dataOffset >= fileLength) return null

        val availBytes = minOf(hdr.dataSize, fileLength - hdr.dataOffset)
        val totalFrames = availBytes / frameBytes
        if (totalFrames <= 0L) return null

        val bytesPerSample = frameBytes / hdr.channelCount.coerceAtLeast(1)
        val rawEnergies = FloatArray(barCount)
        val framesPerWindow = max(1, min(384, (totalFrames / barCount).toInt().coerceAtLeast(1)))
        val rawBuf = ByteArray(framesPerWindow * frameBytes)
        val bb = ByteBuffer.wrap(rawBuf)

        for (bar in 0 until barCount) {
            val startFrame = ((bar.toDouble() / barCount) * totalFrames).toLong()
                .coerceIn(0L, (totalFrames - framesPerWindow).coerceAtLeast(0L))
            val offset = hdr.dataOffset + startFrame * frameBytes
            val maxRead = min(rawBuf.size.toLong(), (hdr.dataOffset + availBytes) - offset).toInt()
            val alignedRead = (maxRead / frameBytes) * frameBytes
            if (alignedRead < frameBytes) continue

            channel.position(offset)
            bb.clear()
            bb.limit(alignedRead)
            val n = readFull(channel, bb)
            val alignedN = (n / frameBytes) * frameBytes
            if (alignedN < frameBytes) continue

            val totalSamples = alignedN / bytesPerSample.coerceAtLeast(1)
            var peak = 0.0
            var sumSq = 0.0
            when {
                hdr.isFloat && hdr.bitsPerSample == 32 -> {
                    val fb = ByteBuffer.wrap(rawBuf, 0, alignedN)
                        .order(if (hdr.isLittleEndianPcm) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
                    for (i in 0 until totalSamples) {
                        val s = fb.float.toDouble().let { if (it.isFinite()) it else 0.0 }
                        val a = abs(s)
                        if (a > peak) peak = a
                        sumSq += s * s
                    }
                }
                hdr.bitsPerSample == 16 && !hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val o = i * 2
                        val s = ((rawBuf[o].toInt() shl 8) or (rawBuf[o + 1].toInt() and 0xFF)).toShort() / 32768.0
                        val a = abs(s)
                        if (a > peak) peak = a
                        sumSq += s * s
                    }
                }
                hdr.bitsPerSample == 16 && hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val o = i * 2
                        val s = ((rawBuf[o + 1].toInt() shl 8) or (rawBuf[o].toInt() and 0xFF)).toShort() / 32768.0
                        val a = abs(s)
                        if (a > peak) peak = a
                        sumSq += s * s
                    }
                }
                hdr.bitsPerSample == 24 && !hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val o = i * 3
                        val s = ((rawBuf[o].toInt() shl 16) or ((rawBuf[o + 1].toInt() and 0xFF) shl 8) or (rawBuf[o + 2].toInt() and 0xFF)) / 8388608.0
                        val a = abs(s)
                        if (a > peak) peak = a
                        sumSq += s * s
                    }
                }
                hdr.bitsPerSample == 24 && hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val o = i * 3
                        val s = ((rawBuf[o + 2].toInt() shl 16) or ((rawBuf[o + 1].toInt() and 0xFF) shl 8) or (rawBuf[o].toInt() and 0xFF)) / 8388608.0
                        val a = abs(s)
                        if (a > peak) peak = a
                        sumSq += s * s
                    }
                }
                hdr.bitsPerSample == 32 && !hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val o = i * 4
                        val s = ((rawBuf[o].toInt() shl 24) or ((rawBuf[o + 1].toInt() and 0xFF) shl 16) or ((rawBuf[o + 2].toInt() and 0xFF) shl 8) or (rawBuf[o + 3].toInt() and 0xFF)) / 2147483648.0
                        val a = abs(s)
                        if (a > peak) peak = a
                        sumSq += s * s
                    }
                }
                else -> return null
            }
            val rms = sqrt(sumSq / totalSamples.coerceAtLeast(1))
            rawEnergies[bar] = (0.62 * peak + 0.38 * rms).toFloat()
        }
        return normalizeEnergies(rawEnergies)
    }

    /**
     * DSF (`DSD ` -> `fmt ` -> `data`) 1-bit PDM envelope estimation by measuring bit-density
     * excursion from 50% (silence PDM idle pattern = 50% ones).
     */
    private fun extractDsfChannel(
        channel: FileChannel,
        fileLength: Long,
        barCount: Int
    ): FloatArray? {
        if (fileLength < 92L) return null
        channel.position(0L)
        val hdr = ByteBuffer.allocate(92).order(ByteOrder.LITTLE_ENDIAN)
        if (readFull(channel, hdr) < 92) return null
        hdr.flip()
        val dsdId = ByteArray(4)
        hdr.get(dsdId)
        if (String(dsdId, Charsets.ISO_8859_1) != "DSD ") return null
        val dsdChunkSize = hdr.long
        if (dsdChunkSize < 28L) return null
        channel.position(dsdChunkSize)

        val fmtHdr = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        if (readFull(channel, fmtHdr) < 12) return null
        fmtHdr.flip()
        val fmtId = ByteArray(4)
        fmtHdr.get(fmtId)
        if (String(fmtId, Charsets.ISO_8859_1) != "fmt ") return null
        val fmtSize = fmtHdr.long
        if (fmtSize < 52L) return null

        val dataHdrPos = dsdChunkSize + fmtSize
        if (dataHdrPos + 12L >= fileLength) return null
        channel.position(dataHdrPos)
        val dataHdr = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        if (readFull(channel, dataHdr) < 12) return null
        dataHdr.flip()
        val dataId = ByteArray(4)
        dataHdr.get(dataId)
        if (String(dataId, Charsets.ISO_8859_1) != "data") return null
        val dataChunkSize = dataHdr.long
        val audioStart = dataHdrPos + 12L
        val audioBytes = minOf((dataChunkSize - 12L).coerceAtLeast(0L), fileLength - audioStart)
        if (audioBytes < 64L) return null

        return sampleDsdPdmDensity(channel, audioStart, audioBytes, barCount)
    }

    /**
     * DSDIFF (`FRM8` -> `DSD `) 1-bit PDM envelope estimation.
     */
    private fun extractDffChannel(
        channel: FileChannel,
        fileLength: Long,
        barCount: Int
    ): FloatArray? {
        if (fileLength < 32L) return null
        channel.position(16L)
        val hdr = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        var pos = 16L
        while (pos + 12L <= fileLength) {
            channel.position(pos)
            hdr.clear()
            if (readFull(channel, hdr) < 12) break
            hdr.flip()
            val id = ByteArray(4)
            hdr.get(id)
            val idStr = String(id, Charsets.ISO_8859_1)
            val size = hdr.long
            val payloadStart = pos + 12L
            if (idStr == "DSD " && size > 64L) {
                val avail = minOf(size, fileLength - payloadStart)
                return sampleDsdPdmDensity(channel, payloadStart, avail, barCount)
            }
            if (idStr == "DST ") {
                // Compressed DST cannot be parsed raw as PDM density without full DST decoder
                return null
            }
            if (size < 0L) break
            val padded = size + (size and 1L)
            pos = payloadStart + padded
        }
        return null
    }

    private fun sampleDsdPdmDensity(
        channel: FileChannel,
        audioStart: Long,
        audioBytes: Long,
        barCount: Int
    ): FloatArray {
        val rawEnergies = FloatArray(barCount)
        val windowBytes = 2048
        val buf = ByteArray(windowBytes)
        val bb = ByteBuffer.wrap(buf)

        for (bar in 0 until barCount) {
            val offset = audioStart + ((bar.toDouble() / barCount) * audioBytes).toLong()
                .coerceIn(0L, (audioBytes - windowBytes).coerceAtLeast(0L))
            val maxRead = min(windowBytes.toLong(), (audioStart + audioBytes) - offset).toInt()
            if (maxRead <= 0) continue
            channel.position(offset)
            bb.clear()
            bb.limit(maxRead)
            val n = readFull(channel, bb)
            if (n <= 0) continue

            // Measure sub-block PDM modulation excursion (16-byte slices capture audio-band swings)
            var peakExcursion = 0.0
            var sumSq = 0.0
            var blocks = 0
            var idx = 0
            while (idx + 16 <= n) {
                var ones = 0
                for (j in 0 until 16) {
                    ones += Integer.bitCount(buf[idx + j].toInt() and 0xFF)
                }
                val excursion = abs((ones / 128.0) - 0.5) * 2.0
                if (excursion > peakExcursion) peakExcursion = excursion
                sumSq += excursion * excursion
                blocks++
                idx += 16
            }
            if (blocks > 0) {
                val rms = sqrt(sumSq / blocks)
                rawEnergies[bar] = (0.60 * peakExcursion + 0.40 * rms).toFloat()
            }
        }
        return normalizeEnergies(rawEnergies)
    }

    private fun extractViaSparseMediaCodec(
        context: Context,
        localFile: File?,
        contentUri: String,
        trackDurationHintMs: Long,
        barCount: Int
    ): FloatArray? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            if (localFile != null) {
                extractor.setDataSource(localFile.absolutePath)
            } else if (contentUri.startsWith("content://")) {
                extractor.setDataSource(context, Uri.parse(contentUri), null)
            } else {
                return null
            }

            var audioIdx = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioIdx = i
                    format = f
                    break
                }
            }
            if (audioIdx < 0 || format == null) return null
            extractor.selectTrack(audioIdx)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                trackDurationHintMs.coerceAtLeast(1000L) * 1000L
            }
            if (durationUs <= 0L) return null

            var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                format.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                format.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val samplePoints = min(barCount, 48)
            val coarse = FloatArray(samplePoints)
            val info = MediaCodec.BufferInfo()
            val deadlineNs = System.nanoTime() + 2_200_000_000L // 2.2s hard budget
            var shortScratch = ShortArray(4096)
            var floatScratch = FloatArray(4096)

            for (pt in 0 until samplePoints) {
                if (System.nanoTime() > deadlineNs) break
                val seekUs = ((pt + 0.35) / samplePoints) * durationUs
                extractor.seekTo(seekUs.toLong(), MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                codec.flush()

                var capturedEnergy = 0f
                var decodedBuffers = 0
                var attempts = 0
                while (decodedBuffers < 2 && attempts < 10) {
                    attempts++
                    val inIdx = codec.dequeueInputBuffer(5_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sz = extractor.readSampleData(inBuf, 0)
                            if (sz > 0) {
                                codec.queueInputBuffer(inIdx, 0, sz, extractor.sampleTime, 0)
                                extractor.advance()
                            } else {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 8_000L)
                    if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                        val outFmt = codec.outputFormat
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                    } else if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val e = computeBufferEnergy(
                                outBuf,
                                pcmEncoding,
                                shortScratch,
                                floatScratch
                            ) { nextShort, nextFloat ->
                                shortScratch = nextShort
                                floatScratch = nextFloat
                            }
                            if (e > capturedEnergy) capturedEnergy = e
                            decodedBuffers++
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                    }
                }
                coarse[pt] = capturedEnergy
            }

            // Interpolate 48 sparse points smoothly onto [barCount]
            val dense = FloatArray(barCount)
            for (i in 0 until barCount) {
                val pos = (i.toFloat() / (barCount - 1).coerceAtLeast(1)) * (samplePoints - 1)
                val lo = pos.toInt().coerceIn(0, samplePoints - 1)
                val hi = (lo + 1).coerceIn(0, samplePoints - 1)
                val frac = pos - lo
                dense[i] = coarse[lo] * (1f - frac) + coarse[hi] * frac
            }
            normalizeEnergies(dense)
        } catch (_: Throwable) {
            null
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    private inline fun computeBufferEnergy(
        outBuf: ByteBuffer,
        pcmEncoding: Int,
        shortScratch: ShortArray,
        floatScratch: FloatArray,
        onGrow: (ShortArray, FloatArray) -> Unit
    ): Float {
        var peak = 0.0
        var sumSq = 0.0
        val count: Int
        if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val fb = outBuf.order(ByteOrder.nativeOrder()).asFloatBuffer()
            count = fb.remaining()
            if (count <= 0) return 0f
            val arr = if (floatScratch.size < count) FloatArray(count).also { onGrow(shortScratch, it) } else floatScratch
            fb.get(arr, 0, count)
            for (i in 0 until count) {
                val s = arr[i].toDouble().let { if (it.isFinite()) it else 0.0 }
                val a = abs(s)
                if (a > peak) peak = a
                sumSq += s * s
            }
        } else {
            val sb = outBuf.order(ByteOrder.nativeOrder()).asShortBuffer()
            count = sb.remaining()
            if (count <= 0) return 0f
            val arr = if (shortScratch.size < count) ShortArray(count).also { onGrow(it, floatScratch) } else shortScratch
            sb.get(arr, 0, count)
            for (i in 0 until count) {
                val s = arr[i] / 32768.0
                val a = abs(s)
                if (a > peak) peak = a
                sumSq += s * s
            }
        }
        val rms = sqrt(sumSq / count)
        return (0.62 * peak + 0.38 * rms).toFloat()
    }

    internal fun normalizeEnergies(raw: FloatArray): FloatArray {
        val count = raw.size
        if (count == 0) return raw
        val maxVal = raw.maxOrNull() ?: 0f
        if (maxVal <= 1e-5f) {
            return FloatArray(count) { MIN_FLOOR }
        }
        // Use 95th-percentile reference to avoid one stray click flattening the whole track
        val sorted = raw.copyOf().apply { sort() }
        val p95 = sorted[((count - 1) * 0.95f).toInt().coerceIn(0, count - 1)]
        val ref = max(p95, maxVal * 0.65f).coerceAtLeast(1e-5f)

        val scaled = FloatArray(count)
        for (i in 0 until count) {
            val norm = (raw[i] / ref).coerceIn(0f, 1.15f)
            val shaped = norm.coerceAtMost(1f).pow(0.72f)
            scaled[i] = (MIN_FLOOR + (1f - MIN_FLOOR) * shaped).coerceIn(MIN_FLOOR, 1f)
        }
        return scaled
    }

    internal fun buildFallbackWaveform(track: Track, barCount: Int = DEFAULT_BAR_COUNT): FloatArray {
        val count = barCount.coerceIn(24, 160)
        val seedBase = ((track.title.hashCode() * 31L) xor track.signatureHash.hashCode().toLong() xor track.id)
        val p1 = ((seedBase and 0xFF) / 255f) * 6.28f
        val p2 = (((seedBase ushr 8) and 0xFF) / 255f) * 6.28f
        val p3 = (((seedBase ushr 16) and 0xFF) / 255f) * 6.28f
        val out = FloatArray(count)
        for (i in 0 until count) {
            val t = i.toFloat() / (count - 1).coerceAtLeast(1)
            // Musical intro -> chorus -> bridge -> outro macro contour + fine rhythmic transient ripple
            val edgeFade = sin(t * Math.PI).toFloat().pow(0.35f)
            val macro = 0.55f + 0.30f * sin(t * 7.2f + p1) + 0.15f * sin(t * 14.5f + p2)
            val transient = 0.5f + 0.5f * abs(sin(i * 0.78f + p3) * sin(i * 0.31f + p1))
            val energy = (0.16f + 0.84f * edgeFade * (0.62f * macro.coerceIn(0.15f, 1f) + 0.38f * transient))
            out[i] = energy.coerceIn(0.12f, 0.96f)
        }
        return out
    }

    private fun readFull(channel: FileChannel, buffer: ByteBuffer): Int {
        var total = 0
        while (buffer.hasRemaining()) {
            val n = channel.read(buffer)
            if (n <= 0) break
            total += n
        }
        return total
    }
}
