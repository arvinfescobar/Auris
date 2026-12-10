package com.example.audio.decoder

import android.media.AudioFormat
import android.os.Build
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.min
import kotlin.math.roundToInt

data class DirectAiffHeader(
    val sampleRate: Int,
    val channelCount: Int,
    val sourceBitsPerSample: Int,
    val outputBitsPerSample: Int,
    val isFloat: Boolean,
    val isLittleEndian: Boolean,
    val isAifc: Boolean,
    val sourceBlockAlign: Int,
    val outputBlockAlign: Int,
    val dataOffsetBytes: Long,
    val totalFrames: Long,
    val durationUs: Long,
    val androidEncoding: Int,
    val isUnsigned8Bit: Boolean = false
) {
    val bitsPerSample: Int get() = sourceBitsPerSample
    val blockAlign: Int get() = sourceBlockAlign
    val dataOffset: Long get() = dataOffsetBytes
    val dataSize: Long get() = totalFrames * sourceBlockAlign.toLong()
    val isLittleEndianPcm: Boolean get() = isLittleEndian
}

/**
 * Direct IFF FORM/AIFF & FORM/AIFC uncompressed PCM reader.
 * Bypasses Android MediaExtractor (which typically lacks AIFF demuxing) and preserves
 * native sample rates and bit depths cleanly across devices and JVM unit tests.
 */
class DirectAiffPcmReader private constructor(
    private val channel: FileChannel,
    private val streamToClose: Closeable,
    private val baseOffset: Long,
    val header: DirectAiffHeader
) : Closeable {

    private var cursorFrame: Long = 0L
    private var scratch: ByteArray = ByteArray(0)

    fun seekUs(targetUs: Long): Long {
        val clampedUs = targetUs.coerceIn(0L, header.durationUs)
        val targetFrame = ((clampedUs * header.sampleRate) / 1_000_000L).coerceIn(0L, header.totalFrames)
        cursorFrame = targetFrame
        return (targetFrame * 1_000_000L) / header.sampleRate.coerceAtLeast(1)
    }

    fun currentPositionUs(): Long {
        if (header.sampleRate <= 0) return 0L
        return (cursorFrame * 1_000_000L) / header.sampleRate
    }

    /**
     * Reads up to [dst.size] little-endian PCM bytes aligned to output frame boundaries.
     * Returns Pair(bytesWritten, ptsUs) where bytesWritten == -1 signals EOS.
     */
    fun readFrames(dst: ByteArray, maxBytes: Int = dst.size): Pair<Int, Long> {
        if (cursorFrame >= header.totalFrames || header.outputBlockAlign <= 0 || header.sourceBlockAlign <= 0) {
            return -1 to header.durationUs
        }
        val ptsUs = currentPositionUs()
        val maxFrames = (min(maxBytes, dst.size) / header.outputBlockAlign).toLong()
        val framesToRead = min(header.totalFrames - cursorFrame, maxFrames).toInt()
        if (framesToRead <= 0) return -1 to header.durationUs

        val srcBytesWanted = framesToRead * header.sourceBlockAlign
        val filePos = baseOffset + header.dataOffsetBytes + cursorFrame * header.sourceBlockAlign

        if (header.isLittleEndian && !header.isFloat) {
            val bb = ByteBuffer.wrap(dst, 0, srcBytesWanted)
            var readTotal = 0
            while (readTotal < srcBytesWanted) {
                val n = channel.read(bb, filePos + readTotal)
                if (n <= 0) break
                readTotal += n
            }
            val framesDone = readTotal / header.sourceBlockAlign
            if (framesDone <= 0) return -1 to header.durationUs
            cursorFrame += framesDone.toLong()
            return (framesDone * header.outputBlockAlign) to ptsUs
        }

        if (scratch.size < srcBytesWanted) {
            scratch = ByteArray(srcBytesWanted)
        }
        val bb = ByteBuffer.wrap(scratch, 0, srcBytesWanted)
        var readTotal = 0
        while (readTotal < srcBytesWanted) {
            val n = channel.read(bb, filePos + readTotal)
            if (n <= 0) break
            readTotal += n
        }
        val framesDone = readTotal / header.sourceBlockAlign
        if (framesDone <= 0) return -1 to header.durationUs

        val totalSamples = framesDone * header.channelCount
        if (header.isFloat) {
            if (header.sourceBitsPerSample == 32) {
                for (i in 0 until totalSamples) {
                    val s = i * 4
                    dst[s + 0] = scratch[s + 3]
                    dst[s + 1] = scratch[s + 2]
                    dst[s + 2] = scratch[s + 1]
                    dst[s + 3] = scratch[s + 0]
                }
            } else {
                for (i in 0 until totalSamples) {
                    val s = i * 8
                    val bits64 = be64(scratch, s)
                    val dbl = Double.fromBits(bits64)
                    val f32 = if (dbl.isFinite()) dbl.toFloat() else 0f
                    val fBits = f32.toBits()
                    val d = i * 4
                    dst[d + 0] = (fBits and 0xFF).toByte()
                    dst[d + 1] = ((fBits ushr 8) and 0xFF).toByte()
                    dst[d + 2] = ((fBits ushr 16) and 0xFF).toByte()
                    dst[d + 3] = ((fBits ushr 24) and 0xFF).toByte()
                }
            }
        } else {
            when (header.sourceBitsPerSample) {
                8 -> {
                    if (header.isUnsigned8Bit) {
                        for (i in 0 until totalSamples) {
                            val s16 = ((scratch[i].toInt() and 0xFF) - 128) * 256
                            val d = i * 2
                            dst[d + 0] = (s16 and 0xFF).toByte()
                            dst[d + 1] = ((s16 ushr 8) and 0xFF).toByte()
                        }
                    } else {
                        for (i in 0 until totalSamples) {
                            val s16 = scratch[i].toInt() * 256
                            val d = i * 2
                            dst[d + 0] = (s16 and 0xFF).toByte()
                            dst[d + 1] = ((s16 ushr 8) and 0xFF).toByte()
                        }
                    }
                }
                16 -> {
                    for (i in 0 until totalSamples) {
                        val s = i * 2
                        dst[s + 0] = scratch[s + 1]
                        dst[s + 1] = scratch[s + 0]
                    }
                }
                20, 24 -> {
                    for (i in 0 until totalSamples) {
                        val s = i * 3
                        dst[s + 0] = scratch[s + 2]
                        dst[s + 1] = scratch[s + 1]
                        dst[s + 2] = scratch[s + 0]
                    }
                }
                32 -> {
                    for (i in 0 until totalSamples) {
                        val s = i * 4
                        dst[s + 0] = scratch[s + 3]
                        dst[s + 1] = scratch[s + 2]
                        dst[s + 2] = scratch[s + 1]
                        dst[s + 3] = scratch[s + 0]
                    }
                }
                else -> return -1 to header.durationUs
            }
        }

        cursorFrame += framesDone.toLong()
        return (framesDone * header.outputBlockAlign) to ptsUs
    }

    override fun close() {
        try { streamToClose.close() } catch (_: Throwable) {}
    }

    companion object {
        fun decodeIeee80SampleRate(bytes: ByteArray, offset: Int = 0): Int {
            if (offset + 10 > bytes.size) return 0
            val expSign = be16(bytes, offset)
            val negative = (expSign and 0x8000) != 0
            val biasedExp = expSign and 0x7FFF
            val mantissaBits = be64(bytes, offset + 2)
            if (negative || (biasedExp == 0 && mantissaBits == 0L) || biasedExp == 0x7FFF) return 0
            // Convert unsigned 64-bit mantissa accurately via signed hi/lo double split
            val hi = (mantissaBits ushr 1).toDouble() * 2.0
            val lo = (mantissaBits and 1L).toDouble()
            val value = Math.scalb(hi + lo, (biasedExp - 16383) - 63)
            if (!value.isFinite() || value < 8000.0 || value > 768000.0) return 0
            return value.roundToInt()
        }

        fun openFile(file: File): DirectAiffPcmReader? {
            if (!file.exists() || !file.canRead() || file.length() < 46L) return null
            val fis = FileInputStream(file)
            val channel = fis.channel
            return try {
                val hdr = parseHeader(channel, 0L, file.length())
                if (hdr == null) {
                    fis.close()
                    null
                } else {
                    DirectAiffPcmReader(channel, fis, 0L, hdr)
                }
            } catch (_: Throwable) {
                try { fis.close() } catch (_: Throwable) {}
                null
            }
        }

        fun openFileDescriptor(
            fd: java.io.FileDescriptor,
            baseOffset: Long = 0L,
            declaredLength: Long = -1L
        ): DirectAiffPcmReader? {
            val fis = FileInputStream(fd)
            val channel = fis.channel
            return try {
                val fileSize = channel.size()
                val safeBase = baseOffset.coerceAtLeast(0L)
                val avail = (fileSize - safeBase).coerceAtLeast(0L)
                val safeLen = if (declaredLength > 0L && declaredLength <= avail) declaredLength else avail
                val hdr = parseHeader(channel, safeBase, safeLen)
                if (hdr == null) {
                    fis.close()
                    null
                } else {
                    DirectAiffPcmReader(channel, fis, safeBase, hdr)
                }
            } catch (_: Throwable) {
                try { fis.close() } catch (_: Throwable) {}
                null
            }
        }

        fun parseHeaderFromBytes(bytes: ByteArray): DirectAiffHeader? {
            if (bytes.size < 46) return null
            return parseHeaderFromReader(bytes.size.toLong()) { offset, dst ->
                if (offset < 0L || offset + dst.size > bytes.size) {
                    false
                } else {
                    System.arraycopy(bytes, offset.toInt(), dst, 0, dst.size)
                    true
                }
            }
        }

        fun parseHeader(channel: FileChannel, baseOffset: Long, totalLength: Long): DirectAiffHeader? {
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
        ): DirectAiffHeader? {
            if (totalBytes < 46L) return null
            val probe = ByteArray(12)
            if (!readAt(0L, probe)) return null

            var formOffset = 0L
            if (probe[0] == 'I'.code.toByte() && probe[1] == 'D'.code.toByte() && probe[2] == '3'.code.toByte() &&
                (probe[6].toInt() and 0x80) == 0 && (probe[7].toInt() and 0x80) == 0 &&
                (probe[8].toInt() and 0x80) == 0 && (probe[9].toInt() and 0x80) == 0
            ) {
                val id3Size = (((probe[6].toInt() and 0x7F) shl 21) or
                    ((probe[7].toInt() and 0x7F) shl 14) or
                    ((probe[8].toInt() and 0x7F) shl 7) or
                    (probe[9].toInt() and 0x7F)).toLong()
                val footer = if ((probe[5].toInt() and 0x10) != 0) 10L else 0L
                formOffset = 10L + id3Size + footer
                if (formOffset + 46L > totalBytes) return null
            }

            val form = ByteArray(12)
            if (!readAt(formOffset, form)) return null

            if (form[0] != 'F'.code.toByte() || form[1] != 'O'.code.toByte() ||
                form[2] != 'R'.code.toByte() || form[3] != 'M'.code.toByte()
            ) return null
            val formType = String(form, 8, 4, Charsets.US_ASCII)
            val isAiff = formType == "AIFF"
            val isAifc = formType == "AIFC"
            if (!isAiff && !isAifc) return null

            val chunkHdr = ByteArray(8)
            var foundComm = false
            var foundSsnd = false
            var channels = 0
            var commFrames = 0L
            var sampleSize = 0
            var sampleRate = 0
            var isFloat = false
            var isLe = false
            var isUnsigned8 = false
            var ssndDataOffset = 0L
            var ssndDataBytes = 0L

            for (padOdd in booleanArrayOf(true, false)) {
                var offset = formOffset + 12L
                foundComm = false
                foundSsnd = false
                channels = 0
                commFrames = 0L
                sampleSize = 0
                sampleRate = 0
                isFloat = false
                isLe = false
                isUnsigned8 = false
                ssndDataOffset = 0L
                ssndDataBytes = 0L

                while (offset + 8L <= totalBytes) {
                    if (!readAt(offset, chunkHdr)) break
                    val id = String(chunkHdr, 0, 4, Charsets.US_ASCII)
                    val chunkSize = beU32(chunkHdr, 4)
                    val payloadOffset = offset + 8L

                    when (id) {
                        "COMM" -> {
                            if (chunkSize < 18L || payloadOffset + 18L > totalBytes) {
                                foundComm = false
                                break
                            }
                            val commLen = min(chunkSize, 32L).toInt()
                            val comm = ByteArray(commLen)
                            if (!readAt(payloadOffset, comm)) return null
                            channels = be16Signed(comm, 0)
                            commFrames = beU32(comm, 2)
                            sampleSize = be16Signed(comm, 6)
                            sampleRate = decodeIeee80SampleRate(comm, 8)
                            if (channels !in 1..8 || sampleRate !in 8000..768000) return null

                            if (isAifc && commLen >= 22) {
                                when (String(comm, 18, 4, Charsets.US_ASCII)) {
                                    "NONE", "twos", "lpcm", "in16", "IN16", "in24", "IN24", "in32", "IN32" -> {
                                        isFloat = false
                                        isLe = false
                                    }
                                    "sowt" -> {
                                        isFloat = false
                                        isLe = true
                                    }
                                    "raw " -> {
                                        if (sampleSize != 8) return null
                                        isFloat = false
                                        isLe = false
                                        isUnsigned8 = true
                                    }
                                    "fl32", "FL32", "fl64", "FL64" -> {
                                        isFloat = true
                                        isLe = false
                                    }
                                    else -> return null
                                }
                            }
                            if (isFloat) {
                                if (sampleSize != 32 && sampleSize != 64) return null
                            } else {
                                if (sampleSize != 8 && sampleSize != 16 && sampleSize != 20 &&
                                    sampleSize != 24 && sampleSize != 32
                                ) return null
                            }
                            foundComm = true
                        }
                        "SSND" -> {
                            if (chunkSize < 8L || payloadOffset + 8L > totalBytes) {
                                foundSsnd = false
                                break
                            }
                            val ssndHdr = ByteArray(8)
                            if (!readAt(payloadOffset, ssndHdr)) return null
                            val ssndOffset = beU32(ssndHdr, 0)
                            val audioStart = payloadOffset + 8L + ssndOffset
                            if (audioStart <= totalBytes) {
                                val avail = totalBytes - audioStart
                                val declared = if (chunkSize > 8L + ssndOffset) (chunkSize - 8L - ssndOffset) else avail
                                ssndDataOffset = audioStart
                                ssndDataBytes = min(declared, avail)
                                foundSsnd = true
                            }
                        }
                    }

                    if (foundComm && foundSsnd) break
                    val padded = if (padOdd) (chunkSize + (chunkSize and 1L)) else chunkSize
                    val next = payloadOffset + padded
                    if (next <= offset) break
                    offset = next
                }

                if (foundComm && foundSsnd) break
            }

            if (!foundComm || !foundSsnd) return null
            val srcBytesPerSample = if (sampleSize == 20) 3 else (sampleSize / 8)
            val outBits = if (isFloat) 32 else if (sampleSize == 8) 16 else if (sampleSize == 20) 24 else sampleSize
            val srcAlign = channels * srcBytesPerSample
            val outAlign = channels * (outBits / 8)
            if (srcAlign <= 0 || outAlign <= 0 || ssndDataBytes < srcAlign) return null

            var frames = ssndDataBytes / srcAlign
            if (commFrames > 0L) {
                frames = min(frames, commFrames)
            }
            if (frames <= 0L) return null

            val durationUs = (frames * 1_000_000L) / sampleRate.toLong()
            val encoding = when {
                isFloat -> AudioFormat.ENCODING_PCM_FLOAT
                outBits == 24 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AudioFormat.ENCODING_PCM_24BIT_PACKED
                } else 21
                outBits == 32 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AudioFormat.ENCODING_PCM_32BIT
                } else 22
                else -> AudioFormat.ENCODING_PCM_16BIT
            }

            return DirectAiffHeader(
                sampleRate = sampleRate,
                channelCount = channels,
                sourceBitsPerSample = sampleSize,
                outputBitsPerSample = outBits,
                isFloat = isFloat,
                isLittleEndian = isLe,
                isAifc = isAifc,
                sourceBlockAlign = srcAlign,
                outputBlockAlign = outAlign,
                dataOffsetBytes = ssndDataOffset,
                totalFrames = frames,
                durationUs = durationUs,
                androidEncoding = encoding,
                isUnsigned8Bit = isUnsigned8
            )
        }

        private fun be16(b: ByteArray, off: Int): Int {
            return ((b[off].toInt() and 0xFF) shl 8) or (b[off + 1].toInt() and 0xFF)
        }

        private fun be16Signed(b: ByteArray, off: Int): Int {
            return (b[off].toInt() shl 8) or (b[off + 1].toInt() and 0xFF)
        }

        private fun beU32(b: ByteArray, off: Int): Long {
            return ((b[off].toLong() and 0xFFL) shl 24) or
                ((b[off + 1].toLong() and 0xFFL) shl 16) or
                ((b[off + 2].toLong() and 0xFFL) shl 8) or
                (b[off + 3].toLong() and 0xFFL)
        }

        private fun be64(b: ByteArray, off: Int): Long {
            var v = 0L
            for (i in 0..7) {
                v = (v shl 8) or (b[off + i].toLong() and 0xFFL)
            }
            return v
        }
    }
}
