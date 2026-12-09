package com.example.audio.analysis

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import com.example.audio.decoder.DirectAiffPcmReader
import com.example.data.model.DynamicRangeSource
import com.example.data.model.Track
import java.io.File
import java.io.FileInputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.ceil
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class DynamicRangeMeasurement(
    val score: Int?,
    val source: DynamicRangeSource
) {
    val statusCode: Int
        get() = if (score != null && source != DynamicRangeSource.UNAVAILABLE) {
            Track.DR_RESOLVED
        } else {
            Track.DR_UNAVAILABLE
        }
}

/**
 * Accurate Dynamic Range (DR) detector and offline audio signal analyzer.
 *
 * Resolution hierarchy (never inferred from bit depth, sample rate, codec, or file size):
 * 1. Embedded metadata tags: `DYNAMIC RANGE`, `DYNAMIC_RANGE`, `DR`, `TT_DYNAMIC_RANGE`,
 *    `ALBUM DYNAMIC RANGE`, and `ALBUM_DYNAMIC_RANGE` across FLAC/Ogg/Opus Vorbis Comments,
 *    ID3v2 (`TXXX` / RIFF `id3 ` chunks), and MP4/M4A freeform `----` atoms -> [DynamicRangeSource.EMBEDDED].
 * 2. Offline audio signal analysis (TT Dynamic Range / Pleusoft crest-factor method):
 *    Decodes PCM off the real-time playback thread into 3-second contiguous blocks per channel,
 *    computes RMS energy across the loudest 20% blocks, compares against the 2nd-highest block peak
 *    (or the single block peak if only 1 full/partial block exists >= 0.5s), converts `20 * log10(peak / rms)`
 *    per channel, and averages valid channels -> [DynamicRangeSource.ANALYZED].
 * 3. Unavailable: Returns `(null, UNAVAILABLE)` when no recognized embedded tag is present and
 *    offline signal analysis fails, is unreadable, or contains < 0.5s / digital silence.
 *
 * Limitations:
 * - Streaming/offline MediaCodec decoding relies on device codecs; unsupported or DRM-protected URIs
 *   will yield [DynamicRangeSource.UNAVAILABLE].
 * - Files > 45 minutes of decoded audio are safely bounded during offline analysis to protect thermal
 *   and battery budgets, still capturing representative dynamic blocks across the track.
 */
object DynamicRangeAnalyzer {

    private val TRACK_DR_KEYS = setOf(
        "DYNAMIC RANGE",
        "DYNAMIC_RANGE",
        "DR",
        "TT_DYNAMIC_RANGE"
    )
    private val ALBUM_DR_KEYS = setOf(
        "ALBUM DYNAMIC RANGE",
        "ALBUM_DYNAMIC_RANGE"
    )
    private const val MAX_TAG_SCAN_BYTES = 8 * 1024 * 1024
    private const val MIN_ANALYSIS_DURATION_SEC = 0.5
    private const val MAX_ANALYSIS_DURATION_SEC = 45 * 60.0 // 45-minute safety bound

    /**
     * Parses a textual DR tag value such as `"14"`, `"DR14"`, `"14 dB"`, or `"11.6"`.
     * Valid DR scale range is bounded to 1..40 to guard against unrelated numeric tags.
     */
    fun parseDynamicRangeTagValue(raw: String): Int? {
        val cleaned = raw.trim()
            .removePrefix("\uFEFF")
            .replace(',', '.')
        if (cleaned.isEmpty()) return null
        val match = Regex("""(?:^|\b)(?:DR\s*[:=]?\s*)?(\d{1,2}(?:\.\d{1,2})?)\s*(?:dB)?(?:\b|$)""", RegexOption.IGNORE_CASE)
            .find(cleaned) ?: return null
        val numeric = match.groupValues[1].toDoubleOrNull() ?: return null
        if (!numeric.isFinite()) return null
        val rounded = numeric.roundToInt()
        return rounded.takeIf { it in 1..40 }
    }

    /**
     * Synchronous Priority 1 check: reads recognized embedded DR tags without decoding audio.
     */
    fun extractEmbeddedDynamicRange(context: Context, track: Track): DynamicRangeMeasurement {
        val filePath = track.filePath
        val contentUri = track.uri
        val hasLocalFile = filePath.isNotBlank() &&
            !filePath.startsWith("content://") &&
            !filePath.startsWith("demo://") &&
            File(filePath).let { it.exists() && it.canRead() && it.length() >= 16L }

        if (hasLocalFile) {
            val score = extractEmbeddedDrFromFile(File(filePath))
            if (score != null) {
                return DynamicRangeMeasurement(score, DynamicRangeSource.EMBEDDED)
            }
        }
        if (contentUri.startsWith("content://")) {
            val score = extractEmbeddedDrFromContentUri(context, contentUri, filePath)
            if (score != null) {
                return DynamicRangeMeasurement(score, DynamicRangeSource.EMBEDDED)
            }
        }
        return DynamicRangeMeasurement(null, DynamicRangeSource.UNAVAILABLE)
    }

    /**
     * Full resolution: tries recognized embedded tags first, then runs offline PCM TT-DR analysis.
     * Call only on a background dispatcher (never on main thread or real-time audio callback thread).
     */
    fun analyzeTrack(context: Context, track: Track): DynamicRangeMeasurement {
        val embedded = extractEmbeddedDynamicRange(context, track)
        if (embedded.score != null) return embedded

        val analyzed = analyzeTrackAudioSignal(context, track)
        return if (analyzed != null) {
            DynamicRangeMeasurement(analyzed, DynamicRangeSource.ANALYZED)
        } else {
            DynamicRangeMeasurement(null, DynamicRangeSource.UNAVAILABLE)
        }
    }

    /**
     * Analyzes decoded PCM audio directly using the TT Dynamic Range 3-second block crest-factor algorithm.
     * Exposed for deterministic testing with synthetic/recorded PCM fixtures regardless of container bit depth.
     */
    fun computeTtDynamicRangeFromPcm(
        interleavedSamples: DoubleArray,
        sampleRate: Int,
        channels: Int
    ): Int? {
        if (sampleRate <= 0 || channels <= 0 || interleavedSamples.isEmpty()) return null
        val acc = TtDynamicRangeAccumulator(sampleRate, channels)
        val totalFrames = interleavedSamples.size / channels
        acc.feedInterleavedDouble(interleavedSamples, totalFrames)
        return acc.finishAndCompute()
    }

    /**
     * Streaming TT Dynamic Range accumulator keeping memory tiny (scalar block stats per 3s window).
     */
    class TtDynamicRangeAccumulator(
        val sampleRate: Int,
        val channels: Int
    ) {
        private val chCount = channels.coerceIn(1, 8)
        private val blockFramesTarget = (sampleRate * 3L).coerceAtLeast(1L)
        private val maxTotalFrames = (sampleRate * MAX_ANALYSIS_DURATION_SEC).toLong().coerceAtLeast(blockFramesTarget)

        private var totalFramesProcessed = 0L
        private var currentBlockFrames = 0L
        private val curPeak = DoubleArray(chCount)
        private val curSumSq = DoubleArray(chCount)

        private val blockPeaksByChannel = Array(chCount) { ArrayList<Double>() }
        private val blockRmsByChannel = Array(chCount) { ArrayList<Double>() }

        fun canAcceptMoreFrames(): Boolean = totalFramesProcessed < maxTotalFrames

        fun feedInterleavedDouble(samples: DoubleArray, numFrames: Int) {
            if (numFrames <= 0 || !canAcceptMoreFrames()) return
            var idx = 0
            val usableFrames = minOf(numFrames, samples.size / chCount)
            for (f in 0 until usableFrames) {
                if (totalFramesProcessed >= maxTotalFrames) break
                for (c in 0 until chCount) {
                    val v = samples[idx + c]
                    val s = if (v.isFinite()) v else 0.0
                    val a = kotlin.math.abs(s)
                    if (a > curPeak[c]) curPeak[c] = a
                    curSumSq[c] += s * s
                }
                idx += chCount
                totalFramesProcessed++
                currentBlockFrames++
                if (currentBlockFrames >= blockFramesTarget) {
                    flushCurrentBlock()
                }
            }
        }

        fun feedInterleavedPcm16(shorts: ShortArray, numShorts: Int) {
            val frames = numShorts / chCount
            if (frames <= 0 || !canAcceptMoreFrames()) return
            val scale = 1.0 / 32768.0
            var idx = 0
            for (f in 0 until frames) {
                if (totalFramesProcessed >= maxTotalFrames) break
                for (c in 0 until chCount) {
                    val s = shorts[idx + c] * scale
                    val a = kotlin.math.abs(s)
                    if (a > curPeak[c]) curPeak[c] = a
                    curSumSq[c] += s * s
                }
                idx += chCount
                totalFramesProcessed++
                currentBlockFrames++
                if (currentBlockFrames >= blockFramesTarget) {
                    flushCurrentBlock()
                }
            }
        }

        fun feedInterleavedFloat(floats: FloatArray, numFloats: Int) {
            val frames = numFloats / chCount
            if (frames <= 0 || !canAcceptMoreFrames()) return
            var idx = 0
            for (f in 0 until frames) {
                if (totalFramesProcessed >= maxTotalFrames) break
                for (c in 0 until chCount) {
                    val v = floats[idx + c].toDouble()
                    val s = if (v.isFinite()) v else 0.0
                    val a = kotlin.math.abs(s)
                    if (a > curPeak[c]) curPeak[c] = a
                    curSumSq[c] += s * s
                }
                idx += chCount
                totalFramesProcessed++
                currentBlockFrames++
                if (currentBlockFrames >= blockFramesTarget) {
                    flushCurrentBlock()
                }
            }
        }

        private fun flushCurrentBlock() {
            if (currentBlockFrames <= 0L) return
            val invN = 1.0 / currentBlockFrames.toDouble()
            for (c in 0 until chCount) {
                val rms = sqrt(curSumSq[c] * invN)
                if (rms > 1e-7 && curPeak[c] > 1e-7) {
                    blockPeaksByChannel[c].add(curPeak[c])
                    blockRmsByChannel[c].add(rms)
                }
                curPeak[c] = 0.0
                curSumSq[c] = 0.0
            }
            currentBlockFrames = 0L
        }

        fun finishAndCompute(): Int? {
            val minFrames = (sampleRate * MIN_ANALYSIS_DURATION_SEC).toLong().coerceAtLeast(64L)
            if (totalFramesProcessed < minFrames) return null

            // Include partial trailing block when >= 1.5s, or when total stream < 3s
            val minTrailingFrames = (sampleRate * 1.5).toLong()
            if (currentBlockFrames >= minTrailingFrames ||
                (blockRmsByChannel[0].isEmpty() && currentBlockFrames >= minFrames)
            ) {
                flushCurrentBlock()
            }

            var drSum = 0.0
            var validChannels = 0
            for (c in 0 until chCount) {
                val rmsList = blockRmsByChannel[c]
                val peakList = blockPeaksByChannel[c]
                if (rmsList.isEmpty() || peakList.isEmpty()) continue

                val sortedRms = rmsList.sortedDescending()
                val topCount = max(1, ceil(sortedRms.size * 0.20).toInt())
                var meanSqTop = 0.0
                for (i in 0 until topCount) {
                    meanSqTop += sortedRms[i] * sortedRms[i]
                }
                val top20Rms = sqrt(meanSqTop / topCount)
                if (top20Rms <= 1e-7) continue

                val sortedPeaks = peakList.sortedDescending()
                val refPeak = if (sortedPeaks.size >= 2) sortedPeaks[1] else sortedPeaks[0]
                if (refPeak <= 1e-7) continue

                val rawChDr = 20.0 * log10(refPeak / top20Rms)
                if (rawChDr.isFinite() && rawChDr >= -1e-6) {
                    drSum += rawChDr.coerceAtLeast(0.0)
                    validChannels++
                }
            }
            if (validChannels == 0) return null
            val avgDr = drSum / validChannels
            if (!avgDr.isFinite()) return null
            return avgDr.roundToInt().coerceIn(1, 40)
        }
    }

    internal fun analyzeTrackAudioSignal(context: Context, track: Track): Int? {
        val filePath = track.filePath
        val contentUri = track.uri
        if (filePath.startsWith("demo://") || contentUri.startsWith("demo://")) return null

        val localFile = filePath.takeIf {
            it.isNotBlank() && !it.startsWith("content://")
        }?.let { File(it) }?.takeIf { it.exists() && it.canRead() && it.length() >= 44L }

        // 1. Direct RIFF/WAV fast path (works both on Android devices and JVM Robolectric tests)
        if (localFile != null) {
            analyzeWavFile(localFile)?.let { return it }
            analyzeAiffFile(localFile)?.let { return it }
        }
        if (contentUri.startsWith("content://")) {
            analyzeWavContentUri(context, contentUri)?.let { return it }
            analyzeAiffContentUri(context, contentUri)?.let { return it }
        }

        // 2. Android MediaExtractor + MediaCodec offline PCM decoder for compressed/lossless formats
        return analyzeViaMediaCodec(context, localFile, contentUri)
    }

    internal fun analyzeAiffFile(file: File): Int? {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                analyzeAiffChannel(raf.channel, raf.length())
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun analyzeAiffContentUri(context: Context, contentUri: String): Int? {
        return try {
            val uri = Uri.parse(contentUri)
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    val len = try { ch.size() } catch (_: Throwable) { -1L }
                    if (len >= 32L) return analyzeAiffChannel(ch, len)
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    internal fun analyzeAiffChannel(channel: FileChannel, fileLength: Long): Int? {
        if (fileLength < 32L) return null
        val hdrScan = readChannelBytesAt(channel, 0L, minOf(fileLength, (512 * 1024).toLong()).toInt())
        val hdr = DirectAiffPcmReader.parseHeaderFromBytes(hdrScan) ?: return null
        val frameBytes = hdr.blockAlign
        if (frameBytes <= 0 || hdr.dataSize <= 0L || hdr.dataOffset < 0L || hdr.dataOffset >= fileLength) return null

        val availableDataBytes = minOf(hdr.dataSize, fileLength - hdr.dataOffset)
        val totalFrames = availableDataBytes / frameBytes
        if (totalFrames <= 0L) return null

        val acc = TtDynamicRangeAccumulator(hdr.sampleRate, hdr.channelCount)
        val chunkFrames = 8192
        val rawBuf = ByteArray(chunkFrames * frameBytes)
        val bb = ByteBuffer.wrap(rawBuf)
        val doubleScratch = DoubleArray(chunkFrames * hdr.channelCount)
        channel.position(hdr.dataOffset)
        var remaining = availableDataBytes

        while (remaining >= frameBytes && acc.canAcceptMoreFrames()) {
            bb.clear()
            val toRead = minOf(remaining, rawBuf.size.toLong()).toInt()
            val alignedToRead = (toRead / frameBytes) * frameBytes
            if (alignedToRead <= 0) break
            bb.limit(alignedToRead)
            val n = readFull(channel, bb)
            if (n < frameBytes) break
            val alignedN = (n / frameBytes) * frameBytes
            remaining -= alignedN
            val framesRead = alignedN / frameBytes
            val totalSamples = framesRead * hdr.channelCount

            when {
                hdr.isFloat && hdr.bitsPerSample == 32 -> {
                    val fBuf = ByteBuffer.wrap(rawBuf, 0, alignedN)
                        .order(if (hdr.isLittleEndianPcm) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
                    for (i in 0 until totalSamples) {
                        doubleScratch[i] = fBuf.float.toDouble()
                    }
                }
                hdr.isFloat && hdr.bitsPerSample == 64 -> {
                    val dBuf = ByteBuffer.wrap(rawBuf, 0, alignedN)
                        .order(if (hdr.isLittleEndianPcm) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
                    for (i in 0 until totalSamples) {
                        doubleScratch[i] = dBuf.double
                    }
                }
                hdr.bitsPerSample == 8 -> {
                    for (i in 0 until totalSamples) {
                        doubleScratch[i] = rawBuf[i].toInt() / 128.0
                    }
                }
                hdr.bitsPerSample == 16 && !hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val off = i * 2
                        val s = ((rawBuf[off].toInt() shl 8) or (rawBuf[off + 1].toInt() and 0xFF)).toShort()
                        doubleScratch[i] = s / 32768.0
                    }
                }
                hdr.bitsPerSample == 16 && hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val off = i * 2
                        val s = ((rawBuf[off + 1].toInt() shl 8) or (rawBuf[off].toInt() and 0xFF)).toShort()
                        doubleScratch[i] = s / 32768.0
                    }
                }
                hdr.bitsPerSample == 24 && !hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val off = i * 3
                        val signed24 = (rawBuf[off].toInt() shl 16) or
                            ((rawBuf[off + 1].toInt() and 0xFF) shl 8) or
                            (rawBuf[off + 2].toInt() and 0xFF)
                        doubleScratch[i] = signed24 / 8388608.0
                    }
                }
                hdr.bitsPerSample == 24 && hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val off = i * 3
                        val signed24 = (rawBuf[off + 2].toInt() shl 16) or
                            ((rawBuf[off + 1].toInt() and 0xFF) shl 8) or
                            (rawBuf[off].toInt() and 0xFF)
                        doubleScratch[i] = signed24 / 8388608.0
                    }
                }
                hdr.bitsPerSample == 32 && !hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val off = i * 4
                        val s = (rawBuf[off].toInt() shl 24) or
                            ((rawBuf[off + 1].toInt() and 0xFF) shl 16) or
                            ((rawBuf[off + 2].toInt() and 0xFF) shl 8) or
                            (rawBuf[off + 3].toInt() and 0xFF)
                        doubleScratch[i] = s / 2147483648.0
                    }
                }
                hdr.bitsPerSample == 32 && hdr.isLittleEndianPcm -> {
                    for (i in 0 until totalSamples) {
                        val off = i * 4
                        val s = (rawBuf[off + 3].toInt() shl 24) or
                            ((rawBuf[off + 2].toInt() and 0xFF) shl 16) or
                            ((rawBuf[off + 1].toInt() and 0xFF) shl 8) or
                            (rawBuf[off].toInt() and 0xFF)
                        doubleScratch[i] = s / 2147483648.0
                    }
                }
                else -> return null
            }
            acc.feedInterleavedDouble(doubleScratch, framesRead)
        }
        return acc.finishAndCompute()
    }

    private fun readChannelBytesAt(channel: FileChannel, offset: Long, count: Int): ByteArray {
        channel.position(offset)
        return readChannelBytes(channel, count)
    }

    internal fun analyzeWavFile(file: File): Int? {
        return try {
            RandomAccessFile(file, "r").use { raf ->
                analyzeWavChannel(raf.channel, raf.length())
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun analyzeWavContentUri(context: Context, contentUri: String): Int? {
        return try {
            val uri = Uri.parse(contentUri)
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    val len = try { ch.size() } catch (_: Throwable) { -1L }
                    if (len >= 44L) return analyzeWavChannel(ch, len)
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    private fun analyzeWavChannel(channel: FileChannel, fileLength: Long): Int? {
        if (fileLength < 44L) return null
        channel.position(0L)
        val riffHdr = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN)
        if (readFull(channel, riffHdr) < 12) return null
        riffHdr.flip()
        val riffBytes = ByteArray(4)
        riffHdr.get(riffBytes)
        val riffId = String(riffBytes, Charsets.ISO_8859_1)
        if (riffId != "RIFF" && riffId != "RF64") return null
        riffHdr.int // size
        val waveBytes = ByteArray(4)
        riffHdr.get(waveBytes)
        if (String(waveBytes, Charsets.ISO_8859_1) != "WAVE") return null

        var audioFormat = 0
        var channels = 0
        var sampleRate = 0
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
                    sampleRate = fmtBuf.int
                    fmtBuf.int // byteRate
                    fmtBuf.short // blockAlign
                    bitsPerSample = fmtBuf.short.toInt() and 0xFFFF
                    if (audioFormat == 0xFFFE && fmtBuf.remaining() >= 10) {
                        fmtBuf.short // cbSize
                        fmtBuf.short // validBitsPerSample
                        fmtBuf.int // channelMask
                        audioFormat = fmtBuf.short.toInt() and 0xFFFF
                    }
                }
                "data" -> {
                    dataOffset = chunkStart
                    dataSize = minOf(chunkLen, fileLength - chunkStart)
                    if (channels > 0 && sampleRate > 0) break
                }
            }
            val paddedLen = chunkLen + (chunkLen and 1L)
            pos = chunkStart + paddedLen
        }

        if (dataOffset < 0 || dataSize <= 0 || channels !in 1..8 || sampleRate !in 8000..768000) {
            return null
        }
        val bytesPerSample = bitsPerSample / 8
        val isPcmInt = audioFormat == 1 && (bytesPerSample in 1..4)
        val isFloat = audioFormat == 3 && (bitsPerSample == 32 || bitsPerSample == 64)
        if (!isPcmInt && !isFloat) return null

        val frameBytes = bytesPerSample * channels
        val totalFramesAvailable = dataSize / frameBytes
        if (totalFramesAvailable <= 0) return null

        val acc = TtDynamicRangeAccumulator(sampleRate, channels)
        val chunkFrames = 8192
        val byteBuf = ByteBuffer.allocate(chunkFrames * frameBytes).order(ByteOrder.LITTLE_ENDIAN)
        val doubleScratch = DoubleArray(chunkFrames * channels)
        channel.position(dataOffset)
        var remainingBytes = dataSize

        while (remainingBytes >= frameBytes && acc.canAcceptMoreFrames()) {
            byteBuf.clear()
            val toRead = minOf(remainingBytes, byteBuf.capacity().toLong()).toInt()
            val alignedToRead = (toRead / frameBytes) * frameBytes
            if (alignedToRead <= 0) break
            byteBuf.limit(alignedToRead)
            val n = readFull(channel, byteBuf)
            if (n < frameBytes) break
            val alignedN = (n / frameBytes) * frameBytes
            remainingBytes -= alignedN
            byteBuf.flip()

            val framesRead = alignedN / frameBytes
            val totalSamples = framesRead * channels
            when {
                audioFormat == 1 && bitsPerSample == 16 -> {
                    for (i in 0 until totalSamples) {
                        doubleScratch[i] = byteBuf.short / 32768.0
                    }
                }
                audioFormat == 1 && bitsPerSample == 24 -> {
                    for (i in 0 until totalSamples) {
                        val b0 = byteBuf.get().toInt() and 0xFF
                        val b1 = byteBuf.get().toInt() and 0xFF
                        val b2 = byteBuf.get().toInt()
                        val signed24 = (b2 shl 16) or (b1 shl 8) or b0
                        doubleScratch[i] = signed24 / 8388608.0
                    }
                }
                audioFormat == 1 && bitsPerSample == 32 -> {
                    for (i in 0 until totalSamples) {
                        doubleScratch[i] = byteBuf.int / 2147483648.0
                    }
                }
                audioFormat == 1 && bitsPerSample == 8 -> {
                    for (i in 0 until totalSamples) {
                        val u = (byteBuf.get().toInt() and 0xFF) - 128
                        doubleScratch[i] = u / 128.0
                    }
                }
                audioFormat == 3 && bitsPerSample == 32 -> {
                    for (i in 0 until totalSamples) {
                        doubleScratch[i] = byteBuf.float.toDouble()
                    }
                }
                audioFormat == 3 && bitsPerSample == 64 -> {
                    for (i in 0 until totalSamples) {
                        doubleScratch[i] = byteBuf.double
                    }
                }
                else -> return null
            }
            acc.feedInterleavedDouble(doubleScratch, framesRead)
        }
        return acc.finishAndCompute()
    }

    private fun analyzeViaMediaCodec(
        context: Context,
        localFile: File?,
        contentUri: String
    ): Int? {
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
            if (audioTrackIdx < 0 || trackFormat == null) return null

            extractor.selectTrack(audioTrackIdx)
            val mime = trackFormat.getString(MediaFormat.KEY_MIME) ?: return null
            var sampleRate = trackFormat.getIntegerSafe(MediaFormat.KEY_SAMPLE_RATE, 44100)
            var channels = trackFormat.getIntegerSafe(MediaFormat.KEY_CHANNEL_COUNT, 2).coerceIn(1, 8)
            var pcmEncoding = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            } else {
                AudioFormat.ENCODING_PCM_16BIT
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(trackFormat, null, null, 0)
            codec.start()

            var acc = TtDynamicRangeAccumulator(sampleRate, channels)
            val bufInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var shortScratch = ShortArray(4096)
            var floatScratch = FloatArray(4096)

            while (!outputDone && acc.canAcceptMoreFrames()) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val size = extractor.readSampleData(inBuf, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(
                                    inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(
                                    inIdx, 0, size, extractor.sampleTime, 0
                                )
                                extractor.advance()
                            }
                        }
                    }
                }

                when (val outIdx = codec.dequeueOutputBuffer(bufInfo, 10_000L)) {
                    MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        sampleRate = outFmt.getIntegerSafe(MediaFormat.KEY_SAMPLE_RATE, sampleRate)
                        channels = outFmt.getIntegerSafe(MediaFormat.KEY_CHANNEL_COUNT, channels).coerceIn(1, 8)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                            outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                        ) {
                            pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                        }
                        acc = TtDynamicRangeAccumulator(sampleRate, channels)
                    }
                    MediaCodec.INFO_TRY_AGAIN_LATER -> { /* retry loop */ }
                    else -> if (outIdx >= 0) {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufInfo.size > 0) {
                            outBuf.position(bufInfo.offset)
                            outBuf.limit(bufInfo.offset + bufInfo.size)
                            when (pcmEncoding) {
                                AudioFormat.ENCODING_PCM_FLOAT -> {
                                    val floatBuf = outBuf.order(ByteOrder.nativeOrder()).asFloatBuffer()
                                    val count = floatBuf.remaining()
                                    if (floatScratch.size < count) floatScratch = FloatArray(count)
                                    floatBuf.get(floatScratch, 0, count)
                                    acc.feedInterleavedFloat(floatScratch, count)
                                }
                                else -> {
                                    val shortBuf = outBuf.order(ByteOrder.nativeOrder()).asShortBuffer()
                                    val count = shortBuf.remaining()
                                    if (shortScratch.size < count) shortScratch = ShortArray(count)
                                    shortBuf.get(shortScratch, 0, count)
                                    acc.feedInterleavedPcm16(shortScratch, count)
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            acc.finishAndCompute()
        } catch (_: Throwable) {
            null
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor.release() } catch (_: Throwable) {}
        }
    }

    // ---------------------------------------------------------------------------------------------
    // Embedded Dynamic Range Tag Parsers (FLAC / Ogg / Opus / ID3v2 / WAV id3 / MP4 ilst)
    // ---------------------------------------------------------------------------------------------

    internal fun extractEmbeddedDrFromFile(file: File): Int? {
        if (!file.exists() || !file.canRead() || file.length() < 16L) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                extractEmbeddedDrFromChannel(raf.channel, raf.length(), file.name.lowercase())
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun extractEmbeddedDrFromContentUri(
        context: Context,
        contentUri: String,
        filePathHint: String
    ): Int? {
        return try {
            val uri = Uri.parse(contentUri)
            val lower = (filePathHint.ifBlank { contentUri }).lowercase()
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                FileInputStream(pfd.fileDescriptor).use { fis ->
                    val ch = fis.channel
                    val size = try { ch.size() } catch (_: Throwable) { -1L }
                    if (size >= 16L) {
                        return extractEmbeddedDrFromChannel(ch, size, lower)
                    }
                }
            }
            null
        } catch (_: Throwable) {
            null
        }
    }

    internal fun extractEmbeddedDrFromChannel(
        channel: FileChannel,
        fileLength: Long,
        lowerName: String
    ): Int? {
        if (fileLength < 16L) return null
        channel.position(0L)
        val magic = ByteArray(12)
        val magicBuf = ByteBuffer.wrap(magic)
        val magicRead = readFull(channel, magicBuf)
        if (magicRead < 4) return null
        val magic4 = String(magic, 0, 4, Charsets.ISO_8859_1)
        val isMp4 = (magicRead >= 8 && String(magic, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
            lowerName.endsWith(".m4a") || lowerName.endsWith(".mp4") || lowerName.endsWith(".aac") ||
            lowerName.endsWith(".alac")

        channel.position(0L)
        return when {
            magic4.startsWith("ID3") -> parseId3v2HeaderAndBody(channel, fileLength)
            magic4 == "fLaC" -> extractFlacDrFromChannel(channel, fileLength)
            isMp4 -> extractMp4DrFromChannel(channel, 0L, fileLength)
            magic4 == "OggS" || lowerName.endsWith(".ogg") || lowerName.endsWith(".opus") -> {
                val cap = minOf(fileLength, (2 * 1024 * 1024).toLong()).toInt()
                extractVorbisCommentDrFromBytes(readChannelBytes(channel, cap))
            }
            magic4 == "RIFF" || magic4 == "RF64" -> extractWavId3DrFromChannel(channel, fileLength)
            magic4 == "FORM" -> extractAiffId3DrFromChannel(channel, fileLength)
            else -> null
        }
    }

    private fun parseId3v2HeaderAndBody(channel: FileChannel, fileLength: Long): Int? {
        val header = readChannelBytes(channel, 10)
        if (header.size < 10) return null
        val majorVer = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
            ((header[7].toInt() and 0x7F) shl 14) or
            ((header[8].toInt() and 0x7F) shl 7) or
            (header[9].toInt() and 0x7F)
        val toRead = minOf(tagSize.toLong(), minOf(fileLength - 10L, MAX_TAG_SCAN_BYTES.toLong())).toInt()
        if (toRead <= 0) return null
        val body = readChannelBytes(channel, toRead)
        return extractId3v2DrFromTagBody(
            rawBody = body,
            majorVer = majorVer,
            unsync = (flags and 0x80) != 0,
            hasExtendedHeader = (flags and 0x40) != 0
        )
    }

    private fun extractWavId3DrFromChannel(channel: FileChannel, fileLength: Long): Int? {
        var pos = 12L
        val chunkHdr = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN)
        while (pos + 8L <= fileLength) {
            channel.position(pos)
            chunkHdr.clear()
            if (readFull(channel, chunkHdr) < 8) break
            chunkHdr.flip()
            val idBytes = ByteArray(4)
            chunkHdr.get(idBytes)
            val id = String(idBytes, Charsets.ISO_8859_1)
            val chunkLen = chunkHdr.int.toLong() and 0xFFFFFFFFL
            val chunkStart = pos + 8L
            if (id.equals("id3 ", ignoreCase = true) && chunkLen in 10L..MAX_TAG_SCAN_BYTES.toLong()) {
                channel.position(chunkStart)
                return parseId3v2HeaderAndBody(channel, minOf(fileLength, chunkStart + chunkLen))
            }
            val padded = chunkLen + (chunkLen and 1L)
            pos = chunkStart + padded
        }
        return null
    }

    private fun extractAiffId3DrFromChannel(channel: FileChannel, fileLength: Long): Int? {
        if (fileLength < 12L) return null
        channel.position(0L)
        val formHdr = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        if (readFull(channel, formHdr) < 12) return null
        formHdr.flip()
        val formBytes = ByteArray(4)
        formHdr.get(formBytes)
        if (String(formBytes, Charsets.ISO_8859_1) != "FORM") return null
        formHdr.int
        val typeBytes = ByteArray(4)
        formHdr.get(typeBytes)
        val formType = String(typeBytes, Charsets.ISO_8859_1)
        if (formType != "AIFF" && formType != "AIFC") return null

        var pos = 12L
        val chunkHdr = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        while (pos + 8L <= fileLength) {
            channel.position(pos)
            chunkHdr.clear()
            if (readFull(channel, chunkHdr) < 8) break
            chunkHdr.flip()
            val idBytes = ByteArray(4)
            chunkHdr.get(idBytes)
            val id = String(idBytes, Charsets.ISO_8859_1)
            val chunkLen = chunkHdr.int.toLong() and 0xFFFFFFFFL
            val chunkStart = pos + 8L
            if (id.equals("ID3 ", ignoreCase = true) && chunkLen in 10L..MAX_TAG_SCAN_BYTES.toLong()) {
                channel.position(chunkStart)
                return parseId3v2HeaderAndBody(channel, minOf(fileLength, chunkStart + chunkLen))
            }
            val padded = chunkLen + (chunkLen and 1L)
            pos = chunkStart + padded
        }
        return null
    }

    internal fun extractId3v2DrFromTagBody(
        rawBody: ByteArray,
        majorVer: Int,
        unsync: Boolean,
        hasExtendedHeader: Boolean
    ): Int? {
        if (majorVer < 3) return null
        val body = if (unsync) removeId3Unsync(rawBody) else rawBody
        var pos = 0
        if (hasExtendedHeader && body.size >= 4) {
            val extSize = if (majorVer >= 4) {
                ((body[0].toInt() and 0x7F) shl 21) or
                    ((body[1].toInt() and 0x7F) shl 14) or
                    ((body[2].toInt() and 0x7F) shl 7) or
                    (body[3].toInt() and 0x7F)
            } else {
                4 + (((body[0].toInt() and 0xFF) shl 24) or
                    ((body[1].toInt() and 0xFF) shl 16) or
                    ((body[2].toInt() and 0xFF) shl 8) or
                    (body[3].toInt() and 0xFF))
            }
            if (extSize in 4..body.size) pos = extSize
        }

        var albumDrFallback: Int? = null
        while (pos + 10 <= body.size) {
            val frameId = String(body, pos, 4, Charsets.ISO_8859_1)
            if (frameId[0] == '\u0000') break
            val size = if (majorVer >= 4) {
                ((body[pos + 4].toInt() and 0x7F) shl 21) or
                    ((body[pos + 5].toInt() and 0x7F) shl 14) or
                    ((body[pos + 6].toInt() and 0x7F) shl 7) or
                    (body[pos + 7].toInt() and 0x7F)
            } else {
                ((body[pos + 4].toInt() and 0xFF) shl 24) or
                    ((body[pos + 5].toInt() and 0xFF) shl 16) or
                    ((body[pos + 6].toInt() and 0xFF) shl 8) or
                    (body[pos + 7].toInt() and 0xFF)
            }
            val frameFlagsLow = body[pos + 9].toInt() and 0xFF
            pos += 10
            if (size <= 0 || pos + size > body.size) break

            var payloadStart = pos
            val payloadEnd = pos + size
            if (majorVer >= 4 && (frameFlagsLow and 0x01) != 0 && payloadStart + 4 <= payloadEnd) {
                payloadStart += 4
            }
            val frameBytes = if (majorVer >= 4 && (frameFlagsLow and 0x02) != 0) {
                removeId3Unsync(body.copyOfRange(payloadStart, payloadEnd))
            } else {
                body.copyOfRange(payloadStart, payloadEnd)
            }

            if (frameId == "TXXX" && frameBytes.size >= 3) {
                val enc = frameBytes[0].toInt() and 0xFF
                val descEnd = skipNullTerminatedString(frameBytes, 1, frameBytes.size, enc)
                val descBytesEnd = if (enc == 1 || enc == 2) (descEnd - 2).coerceAtLeast(1) else (descEnd - 1).coerceAtLeast(1)
                val desc = decodeId3Text(frameBytes, 1, descBytesEnd, enc).trim().uppercase()
                val value = if (descEnd < frameBytes.size) {
                    decodeId3Text(frameBytes, descEnd, frameBytes.size, enc).trim()
                } else ""
                if (value.isNotEmpty()) {
                    if (desc in TRACK_DR_KEYS) {
                        parseDynamicRangeTagValue(value)?.let { return it }
                    } else if (desc in ALBUM_DR_KEYS && albumDrFallback == null) {
                        albumDrFallback = parseDynamicRangeTagValue(value)
                    }
                }
            }
            pos += size
        }
        return albumDrFallback
    }

    private fun extractFlacDrFromChannel(channel: FileChannel, fileLength: Long): Int? {
        channel.position(4L)
        val hdr = ByteArray(4)
        val hdrBuf = ByteBuffer.wrap(hdr)
        while (channel.position() + 4L <= fileLength) {
            hdrBuf.clear()
            if (readFull(channel, hdrBuf) < 4) return null
            val b0 = hdr[0].toInt() and 0xFF
            val isLast = (b0 and 0x80) != 0
            val blockType = b0 and 0x7F
            val length = ((hdr[1].toInt() and 0xFF) shl 16) or
                ((hdr[2].toInt() and 0xFF) shl 8) or
                (hdr[3].toInt() and 0xFF)
            val nextPos = channel.position() + length.toLong()
            if (length < 0 || nextPos > fileLength) break
            if (blockType == 4 && length in 8..4 * 1024 * 1024) {
                val block = readChannelBytes(channel, length)
                return parseVorbisCommentDrBlock(block)
            } else {
                channel.position(nextPos)
            }
            if (isLast) break
        }
        return null
    }

    internal fun parseVorbisCommentDrBlock(block: ByteArray): Int? {
        if (block.size < 8) return null
        val buf = ByteBuffer.wrap(block).order(ByteOrder.LITTLE_ENDIAN)
        val vendorLen = buf.int
        if (vendorLen < 0 || vendorLen > buf.remaining()) return null
        buf.position(buf.position() + vendorLen)
        if (buf.remaining() < 4) return null
        val count = buf.int.coerceAtMost(4096)
        var albumDrFallback: Int? = null
        for (i in 0 until count) {
            if (buf.remaining() < 4) break
            val itemLen = buf.int
            if (itemLen <= 0 || itemLen > buf.remaining()) break
            val itemBytes = ByteArray(itemLen)
            buf.get(itemBytes)
            val entry = String(itemBytes, Charsets.UTF_8)
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).trim().uppercase()
                val value = entry.substring(eq + 1).removePrefix("\uFEFF").trim()
                if (value.isNotEmpty()) {
                    if (key in TRACK_DR_KEYS) {
                        parseDynamicRangeTagValue(value)?.let { return it }
                    } else if (key in ALBUM_DR_KEYS && albumDrFallback == null) {
                        albumDrFallback = parseDynamicRangeTagValue(value)
                    }
                }
            }
        }
        return albumDrFallback
    }

    private fun extractVorbisCommentDrFromBytes(bytes: ByteArray): Int? {
        val keys = listOf(
            "DYNAMIC RANGE=",
            "DYNAMIC_RANGE=",
            "TT_DYNAMIC_RANGE=",
            "DR=",
            "ALBUM DYNAMIC RANGE=",
            "ALBUM_DYNAMIC_RANGE="
        )
        for (kw in keys) {
            val target = kw.toByteArray(Charsets.ISO_8859_1)
            var searchFrom = 4
            while (true) {
                val idx = indexOfBytesIgnoreCaseAscii(bytes, target, searchFrom)
                if (idx < 4) break
                val leLen = (bytes[idx - 4].toInt() and 0xFF) or
                    ((bytes[idx - 3].toInt() and 0xFF) shl 8) or
                    ((bytes[idx - 2].toInt() and 0xFF) shl 16) or
                    ((bytes[idx - 1].toInt() and 0xFF) shl 24)
                val valueStart = idx + target.size
                if (leLen in target.size..(bytes.size - idx) && leLen < 4096) {
                    val str = String(bytes, valueStart, leLen - target.size, Charsets.UTF_8)
                        .removePrefix("\uFEFF")
                        .trim()
                    parseDynamicRangeTagValue(str)?.let { return it }
                }
                searchFrom = idx + target.size
            }
        }
        return null
    }

    private fun extractMp4DrFromChannel(
        channel: FileChannel,
        start: Long,
        end: Long,
        depth: Int = 0
    ): Int? {
        if (depth > 8 || start >= end) return null
        var offset = start
        val hdr = ByteBuffer.allocate(8)
        while (offset + 8L <= end) {
            hdr.clear()
            channel.position(offset)
            if (readFull(channel, hdr) < 8) return null
            hdr.flip()
            val rawSize = hdr.int.toLong() and 0xFFFFFFFFL
            val typeBytes = ByteArray(4)
            hdr.get(typeBytes)
            var headerSize = 8L
            var boxSize = rawSize
            if (rawSize == 1L) {
                if (offset + 16L > end) break
                val ext = ByteBuffer.allocate(8)
                if (readFull(channel, ext) < 8) break
                ext.flip()
                boxSize = ext.long
                headerSize = 16L
            } else if (rawSize == 0L) {
                boxSize = end - offset
            }
            if (boxSize < headerSize || offset + boxSize > end) break
            val payloadStart = offset + headerSize
            val payloadEnd = offset + boxSize
            val boxType = String(typeBytes, Charsets.ISO_8859_1)

            when (boxType) {
                "moov", "udta", "ilst" -> {
                    extractMp4DrFromChannel(channel, payloadStart, payloadEnd, depth + 1)?.let { return it }
                }
                "meta" -> {
                    extractMp4DrFromChannel(channel, payloadStart + 4L, payloadEnd, depth + 1)?.let { return it }
                    extractMp4DrFromChannel(channel, payloadStart, payloadEnd, depth + 1)?.let { return it }
                }
                "----" -> {
                    parseMp4FreeformDrAtom(channel, payloadStart, payloadEnd)?.let { return it }
                }
            }
            offset = payloadEnd
        }
        return null
    }

    private fun parseMp4FreeformDrAtom(channel: FileChannel, start: Long, end: Long): Int? {
        var nameUpper = ""
        var dataValue = ""
        var offset = start
        val hdr = ByteBuffer.allocate(8)
        while (offset + 8L <= end) {
            hdr.clear()
            channel.position(offset)
            if (readFull(channel, hdr) < 8) return null
            hdr.flip()
            val rawSize = hdr.int.toLong() and 0xFFFFFFFFL
            val typeBytes = ByteArray(4)
            hdr.get(typeBytes)
            if (rawSize < 8L || offset + rawSize > end) break
            val boxType = String(typeBytes, Charsets.ISO_8859_1)
            val payloadStart = offset + 8L
            val payloadEnd = offset + rawSize
            if (boxType == "name" && payloadStart + 4L < payloadEnd) {
                val len = (payloadEnd - payloadStart - 4L).toInt().coerceIn(0, 256)
                channel.position(payloadStart + 4L)
                nameUpper = String(readChannelBytes(channel, len), Charsets.UTF_8).trim().uppercase()
            } else if (boxType == "data" && payloadStart + 8L < payloadEnd) {
                val len = (payloadEnd - payloadStart - 8L).toInt().coerceIn(0, 256)
                channel.position(payloadStart + 8L)
                dataValue = String(readChannelBytes(channel, len), Charsets.UTF_8).trim()
            }
            offset = payloadEnd
        }
        return if (nameUpper in TRACK_DR_KEYS || nameUpper in ALBUM_DR_KEYS) {
            parseDynamicRangeTagValue(dataValue)
        } else null
    }

    // ---------------------------------------------------------------------------------------------
    // Low-level Binary & ID3 Text Helpers
    // ---------------------------------------------------------------------------------------------

    private fun readFull(channel: FileChannel, buffer: ByteBuffer): Int {
        var total = 0
        while (buffer.hasRemaining()) {
            val n = channel.read(buffer)
            if (n <= 0) break
            total += n
        }
        return total
    }

    private fun readChannelBytes(channel: FileChannel, count: Int): ByteArray {
        val buf = ByteArray(count)
        val bb = ByteBuffer.wrap(buf)
        val read = readFull(channel, bb)
        return if (read == count) buf else buf.copyOf(read)
    }

    private fun removeId3Unsync(input: ByteArray): ByteArray {
        val out = ByteArray(input.size)
        var outIdx = 0
        var i = 0
        while (i < input.size) {
            val b = input[i]
            out[outIdx++] = b
            if (b == 0xFF.toByte() && i + 1 < input.size && input[i + 1] == 0x00.toByte()) {
                i += 2
            } else {
                i++
            }
        }
        return out.copyOf(outIdx)
    }

    private fun skipNullTerminatedString(data: ByteArray, start: Int, limit: Int, textEncoding: Int): Int {
        var cursor = start
        val isUtf16 = textEncoding == 1 || textEncoding == 2
        if (isUtf16) {
            while (cursor + 1 < limit) {
                if (data[cursor] == 0.toByte() && data[cursor + 1] == 0.toByte()) return cursor + 2
                cursor += 2
            }
            return limit
        } else {
            while (cursor < limit) {
                if (data[cursor] == 0.toByte()) return cursor + 1
                cursor++
            }
            return limit
        }
    }

    private fun decodeId3Text(data: ByteArray, start: Int, end: Int, encoding: Int): String {
        if (end <= start) return ""
        val len = end - start
        val raw = when (encoding) {
            0 -> String(data, start, len, Charsets.ISO_8859_1)
            1 -> {
                if (len >= 2 && data[start] == 0xFF.toByte() && data[start + 1] == 0xFE.toByte()) {
                    String(data, start + 2, len - 2, Charsets.UTF_16LE)
                } else if (len >= 2 && data[start] == 0xFE.toByte() && data[start + 1] == 0xFF.toByte()) {
                    String(data, start + 2, len - 2, Charsets.UTF_16BE)
                } else {
                    String(data, start, len, Charsets.UTF_16)
                }
            }
            2 -> String(data, start, len, Charsets.UTF_16BE)
            3 -> String(data, start, len, Charsets.UTF_8)
            else -> String(data, start, len, Charsets.UTF_8)
        }
        return raw.removePrefix("\uFEFF").trimEnd('\u0000')
    }

    private fun indexOfBytesIgnoreCaseAscii(source: ByteArray, targetUpperAscii: ByteArray, fromIndex: Int): Int {
        if (targetUpperAscii.isEmpty() || source.size < targetUpperAscii.size) return -1
        outer@ for (i in fromIndex.coerceAtLeast(0)..source.size - targetUpperAscii.size) {
            for (j in targetUpperAscii.indices) {
                val b = source[i + j].toInt() and 0xFF
                val upperB = if (b in 'a'.code..'z'.code) b - 32 else b
                if (upperB != (targetUpperAscii[j].toInt() and 0xFF)) continue@outer
            }
            return i
        }
        return -1
    }

    private fun MediaFormat.getIntegerSafe(key: String, defaultValue: Int): Int {
        return if (containsKey(key)) getInteger(key) else defaultValue
    }
}
