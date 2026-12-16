package com.example.data.art

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Base64
import android.util.Log
import android.util.Size
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Inspected metadata for an artwork image before pixel decoding.
 */
data class ArtworkMetadata(
    val width: Int,
    val height: Int,
    val mimeType: String,
    val encoding: String,
    val bitDepth: Int,
    val isAnimated: Boolean,
    val hasAlpha: Boolean,
    val colorProfile: String,
    val byteSize: Long
)

/**
 * Stage 1 & Stage 2 of the Cinencci Artwork Pipeline:
 * - Stage 1: Extracts embedded or external cover art WITHOUT decoding it to a Bitmap.
 * - Stage 2: Inspects dimensions, MIME type, encoding, bit depth, animation, and color profile.
 */
object ArtworkExtractor {

    private const val TAG = "ArtworkExtractor"
    private const val MAX_SCAN_HEADER_BYTES = 8 * 1024 * 1024 // 8 MB cap for non-seekable container tag scanning
    private const val MAX_ARTWORK_BYTES = 16 * 1024 * 1024 // 16 MB safety cap

    private val EXTERNAL_COVER_NAMES = listOf(
        "cover", "folder", "front", "album", "artwork", "albumart", "jacket", "thumb"
    )
    private val IMAGE_EXTENSIONS = setOf(
        "jpg", "jpeg", "png", "webp", "bmp", "gif", "heic", "heif", "avif"
    )

    sealed class ExtractedArtwork {
        data class EmbeddedBytes(val bytes: ByteArray, val mimeType: String, val extension: String) : ExtractedArtwork()
        data class ExternalUri(val uriOrPath: String) : ExtractedArtwork()
    }

    /**
     * Stage 1: Extract embedded or external artwork source WITHOUT decoding pixels.
     */
    fun extractArtwork(
        context: Context,
        filePath: String?,
        contentUri: String?,
        albumId: Long? = null
    ): ExtractedArtwork? {
        // 1. Try container-specific embedded artwork parsers first when local file is readable
        //    (avoids platform MMR quirks on hi-res FLAC/MP3/M4A/Ogg/Opus) OR try MMR then container.
        val mmrBytes = extractViaMediaMetadataRetriever(context, filePath, contentUri)
        if (mmrBytes != null && mmrBytes.isNotEmpty() && mmrBytes.size <= MAX_ARTWORK_BYTES) {
            val (mime, ext) = inferMimeAndExtension(mmrBytes)
            return ExtractedArtwork.EmbeddedBytes(mmrBytes, mime, ext)
        }

        // 2. Try container-specific embedded artwork parsers (FLAC, Ogg/Opus, ID3v2 APIC, MP4 covr anywhere in file)
        val containerBytes = extractViaContainerParsers(context, filePath, contentUri)
        if (containerBytes != null && containerBytes.isNotEmpty() && containerBytes.size <= MAX_ARTWORK_BYTES) {
            val (mime, ext) = inferMimeAndExtension(containerBytes)
            return ExtractedArtwork.EmbeddedBytes(containerBytes, mime, ext)
        }

        // 3. Try external folder cover art (cover.jpg, folder.png, front.webp, etc.)
        val externalFile = findExternalCoverArtPath(filePath)
        if (externalFile != null) {
            return ExtractedArtwork.ExternalUri(externalFile)
        }

        // 4. Try MediaStore album art URI (resolve albumId on demand if caller omitted it)
        val resolvedAlbumId = albumId?.takeIf { it > 0L }
            ?: lookupMediaStoreAlbumId(context, filePath, contentUri)
        if (resolvedAlbumId != null && resolvedAlbumId > 0L) {
            val albumArtUri = "content://media/external/audio/albumart/$resolvedAlbumId"
            if (isContentUriReadable(context, albumArtUri)) {
                return ExtractedArtwork.ExternalUri(albumArtUri)
            }
            val legacyPath = lookupLegacyAlbumArtPath(context, resolvedAlbumId)
            if (legacyPath != null) {
                return ExtractedArtwork.ExternalUri(legacyPath)
            }
        }

        // 5. Try content:// MediaStore track URI itself (can yield thumbnails on API 29+)
        if (!contentUri.isNullOrBlank() && contentUri.startsWith("content://")) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && isContentUriReadable(context, contentUri)) {
                return ExtractedArtwork.ExternalUri(contentUri)
            }
        }

        return null
    }

    private fun extractViaMediaMetadataRetriever(
        context: Context,
        filePath: String?,
        contentUri: String?
    ): ByteArray? {
        val mmr = MediaMetadataRetriever()
        return try {
            var set = false
            if (!filePath.isNullOrBlank() && !filePath.startsWith("content://") && !filePath.startsWith("demo://")) {
                val f = File(filePath)
                if (f.exists() && f.canRead()) {
                    try {
                        mmr.setDataSource(filePath)
                        set = true
                    } catch (_: Exception) {}
                }
            }
            if (!set && !contentUri.isNullOrBlank() && (contentUri.startsWith("content://") || contentUri.startsWith("file://"))) {
                mmr.setDataSource(context, Uri.parse(contentUri))
                set = true
            }
            if (set) mmr.embeddedPicture else null
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }

    private fun extractViaContainerParsers(
        context: Context,
        filePath: String?,
        contentUri: String?
    ): ByteArray? {
        try {
            val lower = (filePath ?: contentUri ?: "").lowercase()
            if (!filePath.isNullOrBlank() && !filePath.startsWith("content://") && !filePath.startsWith("demo://")) {
                val f = File(filePath)
                if (f.exists() && f.canRead()) {
                    return parseContainerFile(f, lower)
                }
            }
            if (!contentUri.isNullOrBlank() && contentUri.startsWith("content://")) {
                val uri = Uri.parse(contentUri)
                // Prefer seekable FileDescriptor when available so MP4 moov-at-EOF & large ID3v2/FLAC headers succeed
                try {
                    context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        java.io.FileInputStream(pfd.fileDescriptor).use { fis ->
                            val channel = fis.channel
                            val totalLen = try { channel.size() } catch (_: Exception) { -1L }
                            if (totalLen > 16L) {
                                val parsed = parseSeekableChannel(channel, totalLen, lower)
                                if (parsed != null) return parsed
                            }
                        }
                    }
                } catch (_: Exception) {}

                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val header = readUpToBytes(stream, MAX_SCAN_HEADER_BYTES)
                    return parseContainerHeaderBytes(header)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Container artwork parse failed: ${e.message}")
        }
        return null
    }

    private fun parseSeekableChannel(
        channel: java.nio.channels.FileChannel,
        length: Long,
        lowerName: String
    ): ByteArray? {
        return try {
            channel.position(0L)
            val magic = ByteBuffer.allocate(12)
            var read = 0
            while (read < 12) {
                val r = channel.read(magic)
                if (r <= 0) break
                read += r
            }
            if (read < 4) return null
            val magicBytes = magic.array()
            val magicStr = String(magicBytes, 0, 4, Charsets.ISO_8859_1)
            val isMp4 = (read >= 8 && String(magicBytes, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
                lowerName.endsWith(".m4a") || lowerName.endsWith(".mp4") || lowerName.endsWith(".aac") ||
                lowerName.endsWith(".alac")
            channel.position(0L)
            when {
                isMp4 -> parseMp4CovrFromChannel(channel, 0L, length)
                magicStr == "fLaC" || lowerName.endsWith(".flac") -> {
                    val buf = readChannelUpTo(channel, minOf(length, MAX_ARTWORK_BYTES.toLong()).toInt())
                    parseFlacPictureFromBuffer(buf)
                }
                magicStr.startsWith("ID3") || lowerName.endsWith(".mp3") -> {
                    val buf = readChannelUpTo(channel, minOf(length, MAX_ARTWORK_BYTES.toLong()).toInt())
                    parseId3v2FromBuffer(buf)
                }
                magicStr == "FORM" || lowerName.endsWith(".aiff") || lowerName.endsWith(".aif") || lowerName.endsWith(".aifc") -> {
                    parseAiffId3ApicFromChannel(channel, length)
                }
                magicStr == "DSD " || lowerName.endsWith(".dsf") -> {
                    parseDsfId3ApicFromChannel(channel, length)
                }
                (magicStr == "FRM8" && read >= 12 && String(magicBytes, 8, 4, Charsets.ISO_8859_1) == "DSD ") ||
                    lowerName.endsWith(".dff") -> {
                    parseDffId3ApicFromChannel(channel, length)
                }
                else -> {
                    val buf = readChannelUpTo(channel, minOf(length, MAX_SCAN_HEADER_BYTES.toLong()).toInt())
                    parseContainerHeaderBytes(buf)
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun readChannelUpTo(channel: java.nio.channels.FileChannel, maxBytes: Int): ByteArray {
        val buf = ByteArray(maxBytes)
        val bb = ByteBuffer.wrap(buf)
        while (bb.hasRemaining()) {
            val r = channel.read(bb)
            if (r <= 0) break
        }
        val total = bb.position()
        return if (total == maxBytes) buf else buf.copyOf(total)
    }

    internal fun parseContainerFile(file: File, lowerName: String = file.name.lowercase()): ByteArray? {
        if (!file.exists() || !file.canRead() || file.length() < 16) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(12)
                val magicRead = raf.read(magic)
                raf.seek(0L)
                if (magicRead < 4) return null
                val magicStr = String(magic, 0, 4, Charsets.ISO_8859_1)
                val isMp4 = (magicRead >= 8 && String(magic, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
                    lowerName.endsWith(".m4a") || lowerName.endsWith(".mp4") || lowerName.endsWith(".alac")
                when {
                    magicStr == "fLaC" || lowerName.endsWith(".flac") -> parseFlacPictureBlock(raf)
                    magicStr.startsWith("ID3") || lowerName.endsWith(".mp3") -> parseId3v2Apic(raf)
                    magicStr == "FORM" || lowerName.endsWith(".aiff") || lowerName.endsWith(".aif") || lowerName.endsWith(".aifc") ->
                        parseAiffId3ApicFromChannel(raf.channel, raf.length())
                    magicStr == "DSD " || lowerName.endsWith(".dsf") ->
                        parseDsfId3ApicFromChannel(raf.channel, raf.length())
                    (magicStr == "FRM8" && magicRead >= 12 && String(magic, 8, 4, Charsets.ISO_8859_1) == "DSD ") ||
                        lowerName.endsWith(".dff") ->
                        parseDffId3ApicFromChannel(raf.channel, raf.length())
                    magicStr == "OggS" || lowerName.endsWith(".ogg") || lowerName.endsWith(".opus") -> {
                        val header = ByteArray(minOf(file.length(), MAX_SCAN_HEADER_BYTES.toLong()).toInt())
                        raf.readFully(header)
                        parseOggMetadataBlockPicture(header)
                    }
                    isMp4 -> parseMp4CovrFromChannel(raf.channel, 0L, raf.length())
                    else -> {
                        val header = ByteArray(minOf(file.length(), MAX_SCAN_HEADER_BYTES.toLong()).toInt())
                        raf.readFully(header)
                        parseContainerHeaderBytes(header)
                    }
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseContainerHeaderBytes(bytes: ByteArray): ByteArray? {
        if (bytes.size < 16) return null
        val magicStr = String(bytes, 0, 4, Charsets.ISO_8859_1)
        return when {
            magicStr == "fLaC" -> parseFlacPictureFromBuffer(bytes)
            magicStr.startsWith("ID3") -> parseId3v2FromBuffer(bytes)
            magicStr == "FORM" -> parseAiffId3ApicFromBuffer(bytes)
            magicStr == "OggS" -> parseOggMetadataBlockPicture(bytes)
            else -> parseMp4CovrAtom(bytes) ?: parseId3v2FromBuffer(bytes)
        }
    }

    private fun parseAiffId3ApicFromChannel(channel: java.nio.channels.FileChannel, fileLength: Long): ByteArray? {
        if (fileLength < 12L) return null
        channel.position(0L)
        val formHdr = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        var r = 0
        while (r < 12) {
            val n = channel.read(formHdr)
            if (n <= 0) return null
            r += n
        }
        formHdr.flip()
        val idBytes = ByteArray(4)
        formHdr.get(idBytes)
        if (String(idBytes, Charsets.ISO_8859_1) != "FORM") return null
        formHdr.int // size
        val formTypeBytes = ByteArray(4)
        formHdr.get(formTypeBytes)
        val formType = String(formTypeBytes, Charsets.ISO_8859_1)
        if (formType != "AIFF" && formType != "AIFC") return null

        var pos = 12L
        val chunkHdr = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
        while (pos + 8L <= fileLength) {
            channel.position(pos)
            chunkHdr.clear()
            var cr = 0
            while (cr < 8) {
                val n = channel.read(chunkHdr)
                if (n <= 0) return null
                cr += n
            }
            chunkHdr.flip()
            val cIdBytes = ByteArray(4)
            chunkHdr.get(cIdBytes)
            val chunkId = String(cIdBytes, Charsets.ISO_8859_1)
            val chunkLen = chunkHdr.int.toLong() and 0xFFFFFFFFL
            val chunkStart = pos + 8L
            if (chunkId.equals("ID3 ", ignoreCase = true) && chunkLen in 10L..MAX_ARTWORK_BYTES.toLong() && chunkStart + chunkLen <= fileLength) {
                channel.position(chunkStart)
                val id3Bytes = readChannelUpTo(channel, chunkLen.toInt())
                return parseId3v2FromBuffer(id3Bytes)
            }
            val padded = chunkLen + (chunkLen and 1L)
            pos = chunkStart + padded
        }
        return null
    }

    private fun parseAiffId3ApicFromBuffer(bytes: ByteArray): ByteArray? {
        if (bytes.size < 12) return null
        val formId = String(bytes, 0, 4, Charsets.ISO_8859_1)
        val formType = String(bytes, 8, 4, Charsets.ISO_8859_1)
        if (formId != "FORM" || (formType != "AIFF" && formType != "AIFC")) return null
        var pos = 12
        while (pos + 8 <= bytes.size) {
            val chunkId = String(bytes, pos, 4, Charsets.ISO_8859_1)
            val chunkLen = ByteBuffer.wrap(bytes, pos + 4, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
            val chunkStart = pos + 8
            if (chunkId.equals("ID3 ", ignoreCase = true) && chunkLen >= 10L && chunkStart + chunkLen <= bytes.size) {
                return parseId3v2FromBuffer(bytes.copyOfRange(chunkStart, (chunkStart + chunkLen).toInt()))
            }
            val next = chunkStart + (chunkLen + (chunkLen and 1L))
            if (next <= pos || next > Int.MAX_VALUE.toLong()) break
            pos = next.toInt()
        }
        return null
    }

    private fun parseDsfId3ApicFromChannel(channel: java.nio.channels.FileChannel, fileLength: Long): ByteArray? {
        if (fileLength < 28L) return null
        channel.position(0L)
        val hdr = ByteBuffer.allocate(28).order(ByteOrder.LITTLE_ENDIAN)
        var r = 0
        while (r < 28) {
            val n = channel.read(hdr)
            if (n <= 0) return null
            r += n
        }
        hdr.flip()
        val id = ByteArray(4)
        hdr.get(id)
        if (String(id, Charsets.ISO_8859_1) != "DSD ") return null
        hdr.long // chunkSize (28)
        hdr.long // totalFileSize
        val metadataOffset = hdr.long
        if (metadataOffset <= 28L || metadataOffset + 10L > fileLength) return null
        val avail = minOf(fileLength - metadataOffset, MAX_ARTWORK_BYTES.toLong()).toInt()
        channel.position(metadataOffset)
        val id3Bytes = readChannelUpTo(channel, avail)
        return parseId3v2FromBuffer(id3Bytes)
    }

    private fun parseDffId3ApicFromChannel(channel: java.nio.channels.FileChannel, fileLength: Long): ByteArray? {
        if (fileLength < 16L) return null
        channel.position(0L)
        val hdr = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
        var r = 0
        while (r < 16) {
            val n = channel.read(hdr)
            if (n <= 0) return null
            r += n
        }
        hdr.flip()
        val formId = ByteArray(4)
        hdr.get(formId)
        if (String(formId, Charsets.ISO_8859_1) != "FRM8") return null
        hdr.long // formDataSize
        val formType = ByteArray(4)
        hdr.get(formType)
        if (String(formType, Charsets.ISO_8859_1) != "DSD ") return null

        var pos = 16L
        val chunkHdr = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN)
        while (pos + 12L <= fileLength) {
            channel.position(pos)
            chunkHdr.clear()
            var cr = 0
            while (cr < 12) {
                val n = channel.read(chunkHdr)
                if (n <= 0) return null
                cr += n
            }
            chunkHdr.flip()
            val cIdBytes = ByteArray(4)
            chunkHdr.get(cIdBytes)
            val chunkId = String(cIdBytes, Charsets.ISO_8859_1)
            val chunkLen = chunkHdr.long
            val chunkStart = pos + 12L
            if (chunkLen < 0L || chunkStart + chunkLen > fileLength) break
            if (chunkId.equals("ID3 ", ignoreCase = true) && chunkLen in 10L..MAX_ARTWORK_BYTES.toLong()) {
                channel.position(chunkStart)
                val id3Bytes = readChannelUpTo(channel, chunkLen.toInt())
                return parseId3v2FromBuffer(id3Bytes)
            }
            val padded = chunkLen + (chunkLen and 1L)
            pos = chunkStart + padded
        }
        return null
    }

    private fun parseFlacPictureBlock(raf: RandomAccessFile): ByteArray? {
        val header = ByteArray(4)
        if (raf.read(header) != 4 || String(header, Charsets.ISO_8859_1) != "fLaC") return null
        while (raf.filePointer + 4 <= raf.length()) {
            val b0 = raf.readUnsignedByte()
            val isLast = (b0 and 0x80) != 0
            val blockType = b0 and 0x7F
            val length = (raf.readUnsignedByte() shl 16) or
                (raf.readUnsignedByte() shl 8) or
                raf.readUnsignedByte()
            if (length <= 0 || raf.filePointer + length > raf.length()) break
            if (blockType == 6 && length <= MAX_ARTWORK_BYTES) { // METADATA_BLOCK_PICTURE
                val block = ByteArray(length)
                raf.readFully(block)
                return extractImageFromFlacPicturePayload(block)
            } else {
                raf.seek(raf.filePointer + length)
            }
            if (isLast) break
        }
        return null
    }

    private fun parseFlacPictureFromBuffer(bytes: ByteArray): ByteArray? {
        if (bytes.size < 8 || String(bytes, 0, 4, Charsets.ISO_8859_1) != "fLaC") return null
        var pos = 4
        while (pos + 4 <= bytes.size) {
            val b0 = bytes[pos].toInt() and 0xFF
            val isLast = (b0 and 0x80) != 0
            val blockType = b0 and 0x7F
            val length = ((bytes[pos + 1].toInt() and 0xFF) shl 16) or
                ((bytes[pos + 2].toInt() and 0xFF) shl 8) or
                (bytes[pos + 3].toInt() and 0xFF)
            pos += 4
            if (length <= 0 || pos + length > bytes.size) break
            if (blockType == 6) {
                return extractImageFromFlacPicturePayload(bytes.copyOfRange(pos, pos + length))
            }
            pos += length
            if (isLast) break
        }
        return null
    }

    internal fun extractImageFromFlacPicturePayload(block: ByteArray): ByteArray? {
        if (block.size < 32) return null
        val buf = ByteBuffer.wrap(block).order(ByteOrder.BIG_ENDIAN)
        buf.int // pictureType
        val mimeLen = buf.int
        if (mimeLen < 0 || mimeLen > buf.remaining()) return null
        buf.position(buf.position() + mimeLen)
        if (buf.remaining() < 4) return null
        val descLen = buf.int
        if (descLen < 0 || descLen > buf.remaining()) return null
        buf.position(buf.position() + descLen)
        if (buf.remaining() < 20) return null
        buf.int // width
        buf.int // height
        buf.int // colorDepth
        buf.int // indexedColors
        val dataLen = buf.int
        if (dataLen <= 0 || dataLen > buf.remaining()) return null
        val img = ByteArray(dataLen)
        buf.get(img)
        return img
    }

    private fun parseOggMetadataBlockPicture(bytes: ByteArray): ByteArray? {
        val marker = "METADATA_BLOCK_PICTURE=".toByteArray(Charsets.ISO_8859_1)
        val idx = indexOfBytes(bytes, marker)
        if (idx < 0) return null
        val start = idx + marker.size
        var end = start
        while (end < bytes.size) {
            val c = bytes[end].toInt() and 0xFF
            val isBase64Char = (c in 'A'.code..'Z'.code) ||
                (c in 'a'.code..'z'.code) ||
                (c in '0'.code..'9'.code) ||
                c == '+'.code || c == '/'.code || c == '='.code
            if (!isBase64Char) break
            end++
        }
        if (end <= start) return null
        return try {
            val decoded = Base64.decode(bytes, start, end - start, Base64.DEFAULT)
            extractImageFromFlacPicturePayload(decoded)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseId3v2Apic(raf: RandomAccessFile): ByteArray? {
        val header = ByteArray(10)
        if (raf.read(header) != 10 || String(header, 0, 3, Charsets.ISO_8859_1) != "ID3") return null
        val majorVer = header[3].toInt() and 0xFF
        val flags = header[5].toInt() and 0xFF
        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
            ((header[7].toInt() and 0x7F) shl 14) or
            ((header[8].toInt() and 0x7F) shl 7) or
            (header[9].toInt() and 0x7F)
        if (tagSize <= 0 || tagSize > MAX_ARTWORK_BYTES) return null
        val toRead = minOf(tagSize.toLong(), raf.length() - 10L).toInt()
        if (toRead <= 0) return null
        val tagData = ByteArray(toRead)
        raf.readFully(tagData)
        val hasExtHeader = (flags and 0x40) != 0
        return parseId3v2TagBody(tagData, majorVer, (flags and 0x80) != 0, hasExtHeader)
    }

    private fun parseId3v2FromBuffer(bytes: ByteArray): ByteArray? {
        if (bytes.size < 10 || String(bytes, 0, 3, Charsets.ISO_8859_1) != "ID3") return null
        val majorVer = bytes[3].toInt() and 0xFF
        val flags = bytes[5].toInt() and 0xFF
        val tagSize = ((bytes[6].toInt() and 0x7F) shl 21) or
            ((bytes[7].toInt() and 0x7F) shl 14) or
            ((bytes[8].toInt() and 0x7F) shl 7) or
            (bytes[9].toInt() and 0x7F)
        val avail = minOf(tagSize, bytes.size - 10)
        if (avail <= 0) return null
        val hasExtHeader = (flags and 0x40) != 0
        return parseId3v2TagBody(bytes.copyOfRange(10, 10 + avail), majorVer, (flags and 0x80) != 0, hasExtHeader)
    }

    private fun parseId3v2TagBody(
        rawBody: ByteArray,
        majorVer: Int,
        unsync: Boolean,
        hasExtendedHeader: Boolean = false
    ): ByteArray? {
        val body = if (unsync) removeId3Unsync(rawBody) else rawBody
        var pos = 0
        if (hasExtendedHeader && majorVer >= 3 && body.size >= 4) {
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
            if (extSize in 4..body.size) {
                pos = extSize
            }
        }
        if (majorVer == 2) {
            while (pos + 6 <= body.size) {
                val frameId = String(body, pos, 3, Charsets.ISO_8859_1)
                if (frameId[0] == '\u0000') break
                val size = ((body[pos + 3].toInt() and 0xFF) shl 16) or
                    ((body[pos + 4].toInt() and 0xFF) shl 8) or
                    (body[pos + 5].toInt() and 0xFF)
                pos += 6
                if (size <= 0 || pos + size > body.size) break
                if (frameId == "PIC" && size > 6) {
                    // encoding (1), format (3), pictureType (1), desc (null-terminated)
                    val enc = body[pos].toInt() and 0xFF
                    var cursor = pos + 5
                    cursor = skipNullTerminatedString(body, cursor, pos + size, enc)
                    if (cursor < pos + size) return body.copyOfRange(cursor, pos + size)
                }
                pos += size
            }
            return null
        }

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
            pos += 10
            if (size <= 0 || pos + size > body.size) break
            if (frameId == "APIC" && size > 4) {
                val enc = body[pos].toInt() and 0xFF
                var cursor = pos + 1
                // MIME type (null-terminated ASCII)
                while (cursor < pos + size && body[cursor] != 0.toByte()) cursor++
                cursor++ // skip null
                if (cursor < pos + size) {
                    cursor++ // pictureType byte
                    cursor = skipNullTerminatedString(body, cursor, pos + size, enc)
                    if (cursor < pos + size) {
                        val candidate = body.copyOfRange(cursor, pos + size)
                        if (candidate.size >= 8) return candidate
                    }
                }
            }
            pos += size
        }
        return null
    }

    private fun skipNullTerminatedString(data: ByteArray, start: Int, limit: Int, textEncoding: Int): Int {
        var cursor = start
        val isUtf16 = textEncoding == 1 || textEncoding == 2
        if (isUtf16) {
            while (cursor + 1 < limit) {
                if (data[cursor] == 0.toByte() && data[cursor + 1] == 0.toByte()) {
                    return cursor + 2
                }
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

    private fun parseMp4CovrFromChannel(
        channel: java.nio.channels.FileChannel,
        start: Long,
        end: Long,
        depth: Int = 0
    ): ByteArray? {
        if (depth > 8 || start >= end) return null
        var offset = start
        val hdr = ByteBuffer.allocate(8)
        while (offset + 8L <= end) {
            hdr.clear()
            channel.position(offset)
            var r = 0
            while (r < 8) {
                val n = channel.read(hdr)
                if (n <= 0) return null
                r += n
            }
            hdr.flip()
            val rawSize = hdr.int.toLong() and 0xFFFFFFFFL
            val typeBytes = ByteArray(4)
            hdr.get(typeBytes)
            val boxType = String(typeBytes, Charsets.ISO_8859_1)
            var headerSize = 8L
            var boxSize = rawSize
            if (rawSize == 1L) {
                if (offset + 16L > end) break
                val ext = ByteBuffer.allocate(8)
                channel.read(ext)
                ext.flip()
                boxSize = ext.long
                headerSize = 16L
            } else if (rawSize == 0L) {
                boxSize = end - offset
            }
            if (boxSize < headerSize || offset + boxSize > end) break
            val payloadStart = offset + headerSize
            val payloadEnd = offset + boxSize

            when (boxType) {
                "moov", "udta", "ilst" -> {
                    val found = parseMp4CovrFromChannel(channel, payloadStart, payloadEnd, depth + 1)
                    if (found != null) return found
                }
                "meta" -> {
                    // FullBox header has 4 bytes version/flags before child boxes; fall back if direct children start immediately
                    val foundFull = parseMp4CovrFromChannel(channel, payloadStart + 4L, payloadEnd, depth + 1)
                    if (foundFull != null) return foundFull
                    val foundDirect = parseMp4CovrFromChannel(channel, payloadStart, payloadEnd, depth + 1)
                    if (foundDirect != null) return foundDirect
                }
                "covr" -> {
                    val found = parseMp4CovrFromChannel(channel, payloadStart, payloadEnd, depth + 1)
                    if (found != null) return found
                }
                "data" -> {
                    val imageStart = payloadStart + 8L // type indicator (4) + locale (4)
                    val imgLen = (payloadEnd - imageStart).toInt()
                    if (imageStart < payloadEnd && imgLen in 8..MAX_ARTWORK_BYTES) {
                        channel.position(imageStart)
                        return readChannelUpTo(channel, imgLen)
                    }
                }
            }
            offset = payloadEnd
        }
        return null
    }

    private fun parseMp4CovrAtom(bytes: ByteArray): ByteArray? {
        val covrTag = "covr".toByteArray(Charsets.ISO_8859_1)
        val covrIdx = indexOfBytes(bytes, covrTag)
        if (covrIdx < 4 || covrIdx + 16 >= bytes.size) return null
        val dataTag = "data".toByteArray(Charsets.ISO_8859_1)
        val dataIdx = indexOfBytes(bytes, dataTag, covrIdx)
        if (dataIdx < 4 || dataIdx + 12 >= bytes.size) return null
        val atomSize = ByteBuffer.wrap(bytes, dataIdx - 4, 4).order(ByteOrder.BIG_ENDIAN).int
        val payloadStart = dataIdx + 12
        val payloadEnd = minOf(bytes.size, (dataIdx - 4) + atomSize)
        if (payloadStart >= payloadEnd || payloadEnd - payloadStart < 8) return null
        return bytes.copyOfRange(payloadStart, payloadEnd)
    }

    /**
     * Find external album cover art inside the audio track's parent directory.
     */
    fun findExternalCoverArtPath(filePath: String?): String? {
        if (filePath.isNullOrBlank() || filePath.startsWith("content://") || filePath.startsWith("demo://")) return null
        return try {
            val parent = File(filePath).parentFile ?: return null
            if (!parent.exists() || !parent.isDirectory) return null
            val imageFiles = parent.listFiles()?.filter { f ->
                f.isFile && f.canRead() && f.length() in 128..MAX_ARTWORK_BYTES &&
                    f.extension.lowercase() in IMAGE_EXTENSIONS
            }.orEmpty()
            if (imageFiles.isEmpty()) return null

            for (preferred in EXTERNAL_COVER_NAMES) {
                val match = imageFiles.firstOrNull { it.nameWithoutExtension.equals(preferred, ignoreCase = true) }
                if (match != null) return match.absolutePath
            }
            for (preferred in EXTERNAL_COVER_NAMES) {
                val match = imageFiles.firstOrNull { it.nameWithoutExtension.lowercase().contains(preferred) }
                if (match != null) return match.absolutePath
            }
            // If folder has a single cover image (or small album art), use the largest valid one
            imageFiles.maxByOrNull { it.length() }?.absolutePath
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Stage 2: Inspect dimensions, MIME type, encoding, bit depth, animation, and color profile
     * from raw encoded bytes without full pixel allocation.
     */
    fun inspectImageMetadataFromBytes(bytes: ByteArray): ArtworkMetadata? {
        if (bytes.isEmpty()) return null
        val boundsOpts = BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, boundsOpts)
        val (inferredMime, _) = inferMimeAndExtension(bytes)
        val mime = boundsOpts.outMimeType?.takeIf { it.isNotBlank() } ?: inferredMime
        val w = boundsOpts.outWidth
        val h = boundsOpts.outHeight
        if (w <= 0 || h <= 0) return null

        val headerSlice = if (bytes.size > 4096) bytes.copyOf(4096) else bytes
        return buildMetadata(
            width = w,
            height = h,
            mimeType = mime,
            headerBytes = headerSlice,
            fullBytesForScan = if (bytes.size <= 262144) bytes else headerSlice,
            boundsOpts = boundsOpts,
            byteSize = bytes.size.toLong()
        )
    }

    /**
     * Stage 2: Inspect image metadata from a file path or content:// URI without pixel decoding.
     */
    fun inspectImageMetadataFromSource(context: Context, source: String): ArtworkMetadata? {
        return try {
            val isContent = source.startsWith("content://") || source.startsWith("file://")
            val boundsOpts = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            val headerBytes: ByteArray
            val byteSize: Long

            if (isContent) {
                val uri = Uri.parse(source)
                byteSize = try {
                    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
                } catch (_: Exception) { -1L }
                headerBytes = context.contentResolver.openInputStream(uri)?.use { readUpToBytes(it, 8192) } ?: ByteArray(0)
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, boundsOpts)
                }
            } else {
                val f = File(source)
                if (!f.exists() || !f.canRead() || f.length() == 0L) return null
                byteSize = f.length()
                headerBytes = f.inputStream().use { readUpToBytes(it, 8192) }
                BitmapFactory.decodeFile(source, boundsOpts)
            }

            if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
            val (inferredMime, _) = inferMimeAndExtension(headerBytes)
            val mime = boundsOpts.outMimeType?.takeIf { it.isNotBlank() } ?: inferredMime
            buildMetadata(
                width = boundsOpts.outWidth,
                height = boundsOpts.outHeight,
                mimeType = mime,
                headerBytes = headerBytes,
                fullBytesForScan = headerBytes,
                boundsOpts = boundsOpts,
                byteSize = byteSize
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun buildMetadata(
        width: Int,
        height: Int,
        mimeType: String,
        headerBytes: ByteArray,
        fullBytesForScan: ByteArray,
        boundsOpts: BitmapFactory.Options,
        byteSize: Long
    ): ArtworkMetadata {
        val encoding = detectEncoding(mimeType, headerBytes)
        val (bitDepth, hasAlpha) = detectBitDepthAndAlpha(mimeType, headerBytes, boundsOpts)
        val isAnimated = detectAnimation(mimeType, fullBytesForScan)
        val colorProfile = detectColorProfile(headerBytes, boundsOpts)
        return ArtworkMetadata(
            width = width,
            height = height,
            mimeType = mimeType,
            encoding = encoding,
            bitDepth = bitDepth,
            isAnimated = isAnimated,
            hasAlpha = hasAlpha,
            colorProfile = colorProfile,
            byteSize = byteSize
        )
    }

    fun inferMimeAndExtension(bytes: ByteArray): Pair<String, String> {
        if (bytes.size >= 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()) {
            return "image/jpeg" to "jpg"
        }
        if (bytes.size >= 8 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        ) {
            return "image/png" to "png"
        }
        if (bytes.size >= 12 &&
            String(bytes, 0, 4, Charsets.ISO_8859_1) == "RIFF" &&
            String(bytes, 8, 4, Charsets.ISO_8859_1) == "WEBP"
        ) {
            return "image/webp" to "webp"
        }
        if (bytes.size >= 6 &&
            (String(bytes, 0, 6, Charsets.ISO_8859_1) == "GIF89a" ||
                String(bytes, 0, 6, Charsets.ISO_8859_1) == "GIF87a")
        ) {
            return "image/gif" to "gif"
        }
        if (bytes.size >= 2 && bytes[0] == 0x42.toByte() && bytes[1] == 0x4D.toByte()) {
            return "image/bmp" to "bmp"
        }
        if (bytes.size >= 12 && String(bytes, 4, 4, Charsets.ISO_8859_1) == "ftyp") {
            val brand = String(bytes, 8, 4, Charsets.ISO_8859_1).lowercase()
            if (brand.contains("avif") || brand.contains("avis")) return "image/avif" to "avif"
            if (brand.contains("heic") || brand.contains("heix") || brand.contains("mif1")) return "image/heif" to "heic"
        }
        return "image/jpeg" to "bin"
    }

    private fun detectEncoding(mime: String, header: ByteArray): String {
        return when (mime.lowercase()) {
            "image/jpeg" -> {
                val sof2 = byteArrayOf(0xFF.toByte(), 0xC2.toByte())
                if (indexOfBytes(header, sof2) >= 0) "JPEG Progressive DCT" else "JPEG Baseline DCT"
            }
            "image/png" -> "PNG Deflate"
            "image/webp" -> {
                if (header.size >= 16) {
                    val fourCc = String(header, 12, 4, Charsets.ISO_8859_1)
                    when (fourCc) {
                        "VP8L" -> "WebP VP8L (Lossless)"
                        "VP8X" -> "WebP VP8X (Extended)"
                        else -> "WebP VP8 (Lossy)"
                    }
                } else "WebP"
            }
            "image/gif" -> if (header.size >= 6) String(header, 0, 6, Charsets.ISO_8859_1) else "GIF"
            "image/heif", "image/heic" -> "HEIF (HEVC)"
            "image/avif" -> "AVIF (AV1)"
            "image/bmp" -> "BMP Uncompressed DIB"
            else -> mime
        }
    }

    private fun detectBitDepthAndAlpha(
        mime: String,
        header: ByteArray,
        opts: BitmapFactory.Options
    ): Pair<Int, Boolean> {
        if (mime == "image/png" && header.size >= 26) {
            val sampleDepth = header[24].toInt() and 0xFF
            val colorType = header[25].toInt() and 0xFF
            val channels = when (colorType) {
                0 -> 1 // Grayscale
                2 -> 3 // RGB
                3 -> 1 // Indexed
                4 -> 2 // Gray + Alpha
                6 -> 4 // RGBA
                else -> 4
            }
            val totalBpp = (sampleDepth * channels).coerceAtLeast(8)
            val hasAlpha = colorType == 4 || colorType == 6 ||
                indexOfBytes(header, "tRNS".toByteArray(Charsets.ISO_8859_1)) >= 0
            return totalBpp to hasAlpha
        }
        if (mime == "image/webp" && header.size >= 21) {
            val chunk = String(header, 12, 4, Charsets.ISO_8859_1)
            val hasAlpha = when (chunk) {
                "VP8X" -> ((header[20].toInt() and 0x10) != 0)
                "VP8L" -> true
                else -> false
            }
            return (if (hasAlpha) 32 else 24) to hasAlpha
        }
        if (mime == "image/gif") return 8 to true
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && opts.outConfig != null) {
            return when (opts.outConfig) {
                Bitmap.Config.RGBA_F16 -> 64 to true
                Bitmap.Config.RGB_565 -> 16 to false
                Bitmap.Config.ALPHA_8 -> 8 to true
                else -> 32 to (mime != "image/jpeg")
            }
        }
        return (if (mime == "image/jpeg") 24 to false else 32 to true)
    }

    private fun detectAnimation(mime: String, bytes: ByteArray): Boolean {
        if (mime == "image/webp" && bytes.size >= 21) {
            val chunk = String(bytes, 12, 4, Charsets.ISO_8859_1)
            if (chunk == "VP8X" && ((bytes[20].toInt() and 0x02) != 0)) return true
            if (indexOfBytes(bytes, "ANIM".toByteArray(Charsets.ISO_8859_1)) >= 0) return true
        }
        if (mime == "image/gif") {
            if (indexOfBytes(bytes, "NETSCAPE2.0".toByteArray(Charsets.ISO_8859_1)) >= 0) return true
            var descriptors = 0
            for (i in 0 until bytes.size - 1) {
                if (bytes[i] == 0x21.toByte() && bytes[i + 1] == 0xF9.toByte()) {
                    descriptors++
                    if (descriptors > 1) return true
                }
            }
        }
        if (mime == "image/png") {
            if (indexOfBytes(bytes, "acTL".toByteArray(Charsets.ISO_8859_1)) >= 0) return true
        }
        return false
    }

    private fun detectColorProfile(header: ByteArray, opts: BitmapFactory.Options): String {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val cs = opts.outColorSpace
            if (cs != null) return cs.name
        }
        if (indexOfBytes(header, "ICC_PROFILE".toByteArray(Charsets.ISO_8859_1)) >= 0 ||
            indexOfBytes(header, "iCCP".toByteArray(Charsets.ISO_8859_1)) >= 0
        ) {
            return "Embedded ICC Profile"
        }
        if (indexOfBytes(header, "Display P3".toByteArray(Charsets.ISO_8859_1)) >= 0) {
            return "Display P3"
        }
        return "sRGB"
    }

    private fun lookupMediaStoreAlbumId(
        context: Context,
        filePath: String?,
        contentUri: String?
    ): Long? {
        return try {
            val cr = context.contentResolver
            val proj = arrayOf(android.provider.MediaStore.Audio.Media.ALBUM_ID)
            if (!contentUri.isNullOrBlank() && contentUri.startsWith("content://media/")) {
                cr.query(Uri.parse(contentUri), proj, null, null, null)?.use { c ->
                    if (c.moveToFirst()) {
                        val id = c.getLong(0)
                        if (id > 0L) return id
                    }
                }
            }
            if (!filePath.isNullOrBlank() && !filePath.startsWith("content://")) {
                cr.query(
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    proj,
                    "${android.provider.MediaStore.Audio.Media.DATA} = ?",
                    arrayOf(filePath),
                    null
                )?.use { c ->
                    if (c.moveToFirst()) {
                        val id = c.getLong(0)
                        if (id > 0L) return id
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun lookupLegacyAlbumArtPath(context: Context, albumId: Long): String? {
        return try {
            context.contentResolver.query(
                android.provider.MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI,
                arrayOf(android.provider.MediaStore.Audio.Albums.ALBUM_ART),
                "${android.provider.MediaStore.Audio.Albums._ID} = ?",
                arrayOf(albumId.toString()),
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val path = c.getString(0)
                    if (!path.isNullOrBlank() && File(path).let { it.exists() && it.canRead() && it.length() > 0L }) {
                        return path
                    }
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun isContentUriReadable(context: Context, uriStr: String): Boolean {
        return try {
            context.contentResolver.openAssetFileDescriptor(Uri.parse(uriStr), "r")?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun tryLoadPlatformThumbnail(context: Context, uriStr: String, width: Int, height: Int): Bitmap? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            context.contentResolver.loadThumbnail(Uri.parse(uriStr), Size(width.coerceAtLeast(64), height.coerceAtLeast(64)), null)
        } catch (_: Exception) {
            null
        }
    }

    private fun readUpToBytes(stream: InputStream, maxBytes: Int): ByteArray {
        val buf = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = stream.read(buf, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == maxBytes) buf else buf.copyOf(total)
    }

    private fun indexOfBytes(source: ByteArray, target: ByteArray, fromIndex: Int = 0): Int {
        if (target.isEmpty() || source.size < target.size || fromIndex < 0) return -1
        outer@ for (i in fromIndex..source.size - target.size) {
            for (j in target.indices) {
                if (source[i + j] != target[j]) continue@outer
            }
            return i
        }
        return -1
    }
}
