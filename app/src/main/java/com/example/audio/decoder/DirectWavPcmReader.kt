package com.example.audio.decoder

import android.media.AudioFormat
import android.os.Build
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.min

data class DirectWavHeader(
    val sampleRate: Int,
    val channelCount: Int,
    val bitsPerSample: Int,
    val isFloat: Boolean,
    val blockAlign: Int,
    val dataOffsetBytes: Long,
    val dataByteLength: Long,
    val totalFrames: Long,
    val durationUs: Long,
    val androidEncoding: Int
)

/**
 * Direct RIFF/RF64 WAVE uncompressed PCM reader.
 * Bypasses codec instantiation completely and preserves native sample rate & bit depth.
 * Works directly via FileChannel positional pread on Android files and JVM unit tests.
 */
class DirectWavPcmReader private constructor(
    private val channel: FileChannel,
    private val streamToClose: Closeable,
    private val baseOffset: Long,
    val header: DirectWavHeader
) : Closeable {

    private var cursorBytes: Long = 0L

    fun seekUs(targetUs: Long): Long {
        val clampedUs = targetUs.coerceIn(0L, header.durationUs)
        val targetFrame = ((clampedUs * header.sampleRate) / 1_000_000L).coerceIn(0L, header.totalFrames)
        cursorBytes = targetFrame * header.blockAlign
        return (targetFrame * 1_000_000L) / header.sampleRate.coerceAtLeast(1)
    }

    fun currentPositionUs(): Long {
        if (header.blockAlign <= 0 || header.sampleRate <= 0) return 0L
        val curFrame = cursorBytes / header.blockAlign
        return (curFrame * 1_000_000L) / header.sampleRate
    }

    /**
     * Reads up to [dst.size] bytes aligned to frame boundary into preallocated [dst].
     * ReturnsPair(bytesRead, ptsUs) where bytesRead == -1 signals EOS.
     */
    fun readFrames(dst: ByteArray, maxBytes: Int = dst.size): Pair<Int, Long> {
        if (cursorBytes >= header.dataByteLength || header.blockAlign <= 0) {
            return -1 to header.durationUs
        }
        val ptsUs = currentPositionUs()
        val remaining = header.dataByteLength - cursorBytes
        var want = min(remaining, min(maxBytes, dst.size).toLong()).toInt()
        want -= (want % header.blockAlign)
        if (want <= 0) return -1 to header.durationUs

        val bb = ByteBuffer.wrap(dst, 0, want)
        var pos = baseOffset + header.dataOffsetBytes + cursorBytes
        var totalRead = 0
        while (totalRead < want) {
            val n = channel.read(bb, pos + totalRead)
            if (n <= 0) break
            totalRead += n
        }
        totalRead -= (totalRead % header.blockAlign)
        cursorBytes += totalRead.toLong()
        return if (totalRead <= 0) (-1 to header.durationUs) else (totalRead to ptsUs)
    }

    override fun close() {
        try { streamToClose.close() } catch (_: Throwable) {}
    }

    companion object {
        private const val WAVE_FORMAT_PCM = 0x0001
        private const val WAVE_FORMAT_IEEE_FLOAT = 0x0003
        private const val WAVE_FORMAT_EXTENSIBLE = 0xFFFE

        private val SUBFORMAT_TAIL = byteArrayOf(
            0x00, 0x00, 0x10, 0x00,
            0x80.toByte(), 0x00, 0x00, 0xAA.toByte(),
            0x00, 0x38, 0x9B.toByte(), 0x71
        )

        fun openFile(file: File): DirectWavPcmReader? {
            if (!file.exists() || !file.canRead() || file.length() < 44L) return null
            val fis = FileInputStream(file)
            val channel = fis.channel
            return try {
                val hdr = parseHeader(channel, 0L, file.length())
                if (hdr == null) {
                    fis.close()
                    null
                } else {
                    DirectWavPcmReader(channel, fis, 0L, hdr)
                }
            } catch (_: Throwable) {
                try { fis.close() } catch (_: Throwable) {}
                null
            }
        }

        fun openFromStreamAndChannel(
            streamToClose: Closeable,
            channel: FileChannel,
            baseOffset: Long = 0L,
            declaredLength: Long = -1L
        ): DirectWavPcmReader? {
            return try {
                val physicalAvail = (channel.size() - baseOffset).coerceAtLeast(0L)
                val safeLen = if (declaredLength > 0L) min(declaredLength, physicalAvail) else physicalAvail
                val hdr = parseHeader(channel, baseOffset, safeLen) ?: return null
                DirectWavPcmReader(channel, streamToClose, baseOffset, hdr)
            } catch (_: Throwable) {
                null
            }
        }

        fun parseHeaderFromBytes(bytes: ByteArray): DirectWavHeader? {
            if (bytes.size < 44) return null
            return parseHeaderFromReader(bytes.size.toLong()) { offset, dst ->
                if (offset < 0L || offset + dst.size > bytes.size) {
                    false
                } else {
                    System.arraycopy(bytes, offset.toInt(), dst, 0, dst.size)
                    true
                }
            }
        }

        fun parseHeader(channel: FileChannel, baseOffset: Long, totalLength: Long): DirectWavHeader? {
            return parseHeaderFromReader(totalLength) { relOffset, dst ->
                if (relOffset < 0L || relOffset + dst.size > totalLength) {
                    false
                } else {
                    val bb = ByteBuffer.wrap(dst)
                    var read = 0
                    while (read < dst.size) {
                        val n = channel.read(bb, baseOffset + relOffset + read)
                        if (n <= 0) return@parseHeaderFromReader false
                        read += n
                    }
                    true
                }
            }
        }

        private inline fun parseHeaderFromReader(
            totalBytes: Long,
            crossinline readAt: (offset: Long, dst: ByteArray) -> Boolean
        ): DirectWavHeader? {
            if (totalBytes < 44L) return null
            val riff = ByteArray(12)
            if (!readAt(0L, riff)) return null

            val isRiff = riff[0] == 'R'.code.toByte() && riff[1] == 'I'.code.toByte() &&
                riff[2] == 'F'.code.toByte() && riff[3] == 'F'.code.toByte()
            val isRf64 = riff[0] == 'R'.code.toByte() && riff[1] == 'F'.code.toByte() &&
                riff[2] == '6'.code.toByte() && riff[3] == '4'.code.toByte()
            val isWave = riff[8] == 'W'.code.toByte() && riff[9] == 'A'.code.toByte() &&
                riff[10] == 'V'.code.toByte() && riff[11] == 'E'.code.toByte()
            if ((!isRiff && !isRf64) || !isWave) return null

            var offset = 12L
            val chunkHdr = ByteArray(8)
            var foundFmt = false
            var foundData = false
            var sampleRate = 0
            var channels = 0
            var bitsPerSample = 0
            var isFloat = false
            var blockAlign = 0
            var dataOffset = 0L
            var dataBytes = 0L
            var rf64DataSize = -1L

            while (offset + 8L <= totalBytes) {
                if (!readAt(offset, chunkHdr)) break
                val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                val chunkSize = leU32(chunkHdr, 4)
                val payloadOffset = offset + 8L

                when (id) {
                    "ds64" -> {
                        if (isRf64 && chunkSize >= 24L && payloadOffset + 24L <= totalBytes) {
                            val ds64 = ByteArray(24)
                            if (readAt(payloadOffset, ds64)) {
                                rf64DataSize = le64(ds64, 8)
                            }
                        }
                    }
                    "fmt " -> {
                        if (chunkSize < 16L || payloadOffset + 16L > totalBytes) return null
                        val fmtLen = min(chunkSize, 64L).toInt()
                        val fmt = ByteArray(fmtLen)
                        if (!readAt(payloadOffset, fmt)) return null
                        var audioFormat = le16(fmt, 0)
                        channels = le16(fmt, 2)
                        sampleRate = leU32(fmt, 4).toInt()
                        blockAlign = le16(fmt, 12)
                        bitsPerSample = le16(fmt, 14)

                        if (audioFormat == WAVE_FORMAT_EXTENSIBLE && fmtLen >= 40) {
                            val subTagDword = leU32(fmt, 24)
                            var tailOk = true
                            for (k in SUBFORMAT_TAIL.indices) {
                                if (fmt[28 + k] != SUBFORMAT_TAIL[k]) {
                                    tailOk = false
                                    break
                                }
                            }
                            if (!tailOk) return null
                            audioFormat = when (subTagDword) {
                                1L -> WAVE_FORMAT_PCM
                                3L -> WAVE_FORMAT_IEEE_FLOAT
                                else -> return null
                            }
                            val validBits = le16(fmt, 18)
                            if (bitsPerSample != 16 && bitsPerSample != 24 && bitsPerSample != 32 &&
                                (validBits == 16 || validBits == 24 || validBits == 32)
                            ) {
                                bitsPerSample = validBits
                            }
                        }

                        if (channels !in 1..8 || sampleRate !in 8000..768000) return null
                        when (audioFormat) {
                            WAVE_FORMAT_PCM -> {
                                if (bitsPerSample != 16 && bitsPerSample != 24 && bitsPerSample != 32) return null
                                isFloat = false
                            }
                            WAVE_FORMAT_IEEE_FLOAT -> {
                                if (bitsPerSample != 32) return null
                                isFloat = true
                            }
                            else -> return null
                        }
                        val minAlign = channels * (bitsPerSample / 8)
                        if (blockAlign < minAlign) blockAlign = minAlign
                        foundFmt = true
                    }
                    "data" -> {
                        val declaredData = if (isRf64 && chunkSize == 0xFFFFFFFFL && rf64DataSize > 0L) {
                            rf64DataSize
                        } else {
                            chunkSize
                        }
                        val remaining = (totalBytes - payloadOffset).coerceAtLeast(0L)
                        dataOffset = payloadOffset
                        dataBytes = min(declaredData, remaining)
                        foundData = true
                        break
                    }
                }

                val padded = chunkSize + (chunkSize and 1L)
                val next = payloadOffset + padded
                if (next <= offset) break
                offset = next
            }

            if (!foundFmt || !foundData || blockAlign <= 0 || dataBytes < blockAlign) return null
            val frames = dataBytes / blockAlign
            if (frames <= 0L) return null
            val alignedBytes = frames * blockAlign
            val durationUs = (frames * 1_000_000L) / sampleRate.toLong()
            val encoding = when {
                isFloat -> AudioFormat.ENCODING_PCM_FLOAT
                bitsPerSample == 24 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AudioFormat.ENCODING_PCM_24BIT_PACKED
                } else {
                    21 // preserved source encoding id; pipeline converts cleanly for pre-S sinks
                }
                bitsPerSample == 32 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AudioFormat.ENCODING_PCM_32BIT
                } else {
                    22
                }
                else -> AudioFormat.ENCODING_PCM_16BIT
            }

            return DirectWavHeader(
                sampleRate = sampleRate,
                channelCount = channels,
                bitsPerSample = bitsPerSample,
                isFloat = isFloat,
                blockAlign = blockAlign,
                dataOffsetBytes = dataOffset,
                dataByteLength = alignedBytes,
                totalFrames = frames,
                durationUs = durationUs,
                androidEncoding = encoding
            )
        }

        private fun le16(b: ByteArray, off: Int): Int {
            return (b[off].toInt() and 0xFF) or ((b[off + 1].toInt() and 0xFF) shl 8)
        }

        private fun leU32(b: ByteArray, off: Int): Long {
            return (b[off].toLong() and 0xFFL) or
                ((b[off + 1].toLong() and 0xFFL) shl 8) or
                ((b[off + 2].toLong() and 0xFFL) shl 16) or
                ((b[off + 3].toLong() and 0xFFL) shl 24)
        }

        private fun le64(b: ByteArray, off: Int): Long {
            var v = 0L
            for (i in 0..7) {
                v = v or ((b[off + i].toLong() and 0xFFL) shl (i * 8))
            }
            return v
        }
    }
}
