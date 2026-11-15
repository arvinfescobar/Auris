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
 * Stage 1 & Stage 2 of the Auris Artwork Pipeline:
 * - Stage 1: Extracts embedded or external cover art WITHOUT decoding it to a Bitmap.
 * - Stage 2: Inspects dimensions, MIME type, encoding, bit depth, animation, and color profile.
 */
object ArtworkExtractor {

    private const val TAG = "ArtworkExtractor"
    private const val MAX_SCAN_HEADER_BYTES = 1024 * 1024 // 1 MB cap for container tag scanning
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
        // 1. Try platform MediaMetadataRetriever (filePath, then content:// URI)
        val mmrBytes = extractViaMediaMetadataRetriever(context, filePath, contentUri)
        if (mmrBytes != null && mmrBytes.isNotEmpty() && mmrBytes.size <= MAX_ARTWORK_BYTES) {
            val (mime, ext) = inferMimeAndExtension(mmrBytes)
            return ExtractedArtwork.EmbeddedBytes(mmrBytes, mime, ext)
        }

        // 2. Try container-specific embedded artwork parsers (FLAC, Ogg/Opus, ID3v2 APIC, MP4 covr)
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

        // 4. Try MediaStore album art URI if albumId is known
        if (albumId != null && albumId > 0L) {
            val albumArtUri = "content://media/external/audio/albumart/$albumId"
            if (isContentUriReadable(context, albumArtUri)) {
                return ExtractedArtwork.ExternalUri(albumArtUri)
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
                context.contentResolver.openInputStream(Uri.parse(contentUri))?.use { stream ->
                    val cap = minOf(MAX_SCAN_HEADER_BYTES, 1024 * 1024)
                    val header = readUpToBytes(stream, cap)
                    return parseContainerHeaderBytes(header)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Container artwork parse failed: ${e.message}")
        }
        return null
    }

    internal fun parseContainerFile(file: File, lowerName: String = file.name.lowercase()): ByteArray? {
        if (!file.exists() || !file.canRead() || file.length() < 16) return null
        return try {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                raf.seek(0L)
                val magicStr = String(magic, Charsets.ISO_8859_1)
                when {
                    magicStr == "fLaC" || lowerName.endsWith(".flac") -> parseFlacPictureBlock(raf)
                    magicStr.startsWith("ID3") || lowerName.endsWith(".mp3") -> parseId3v2Apic(raf)
                    magicStr == "OggS" || lowerName.endsWith(".ogg") || lowerName.endsWith(".opus") -> {
                        val header = ByteArray(minOf(file.length(), MAX_SCAN_HEADER_BYTES.toLong()).toInt())
                        raf.readFully(header)
                        parseOggMetadataBlockPicture(header)
                    }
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
            magicStr == "OggS" -> parseOggMetadataBlockPicture(bytes)
            else -> parseMp4CovrAtom(bytes) ?: parseId3v2FromBuffer(bytes)
        }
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
        return parseId3v2TagBody(tagData, majorVer, (flags and 0x80) != 0)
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
        return parseId3v2TagBody(bytes.copyOfRange(10, 10 + avail), majorVer, (flags and 0x80) != 0)
    }

    private fun parseId3v2TagBody(rawBody: ByteArray, majorVer: Int, unsync: Boolean): ByteArray? {
        val body = if (unsync) removeId3Unsync(rawBody) else rawBody
        var pos = 0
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
