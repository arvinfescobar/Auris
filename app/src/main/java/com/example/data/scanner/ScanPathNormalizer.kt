package com.example.data.scanner

import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import com.example.data.model.AudioFormatType
import java.io.File
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap

object ScanPathNormalizer {

    private val SUPPORTED_EXTENSIONS = setOf(
        "flac", "wav", "mp3", "aac", "ogg", "opus", "m4a"
    )

    private val EXCLUDED_APPLE_EXTENSIONS = setOf(
        "aiff", "aif", "alac"
    )

    private val SUPPORTED_MIME_PREFIXES = setOf(
        "audio/flac", "audio/x-flac",
        "audio/wav", "audio/x-wav", "audio/wave",
        "audio/mpeg", "audio/mp3",
        "audio/aac", "audio/aac-adts",
        "audio/mp4", "audio/m4a",
        "audio/ogg", "application/ogg", "audio/vorbis",
        "audio/opus"
    )

    private val canonicalDirCache = ConcurrentHashMap<String, String>()

    fun hasAudioStoragePermission(context: Context): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            android.Manifest.permission.READ_MEDIA_AUDIO
        } else {
            android.Manifest.permission.READ_EXTERNAL_STORAGE
        }
        return ContextCompat.checkSelfPermission(context, perm) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * Pure in-memory path normalization for fast 10k–20k file deduplication without
     * firing per-file canonicalPath filesystem syscalls.
     */
    fun normalizePathFast(rawPath: String): String {
        if (rawPath.isBlank()) return ""
        var p = rawPath.trim()
        if (p.startsWith("file://")) {
            p = p.removePrefix("file://")
        }
        p = p.replace('\\', '/').replace(Regex("/+"), "/")
        val lower = p.lowercase()
        val normalized = when {
            lower == "/sdcard" -> "/storage/emulated/0"
            lower.startsWith("/sdcard/") -> "/storage/emulated/0/" + lower.removePrefix("/sdcard/")
            lower == "/mnt/sdcard" -> "/storage/emulated/0"
            lower.startsWith("/mnt/sdcard/") -> "/storage/emulated/0/" + lower.removePrefix("/mnt/sdcard/")
            else -> lower
        }
        return if (normalized.length > 1 && normalized.endsWith("/")) normalized.dropLast(1) else normalized
    }

    fun canonicalizeDirectoryCached(dir: File): String {
        val raw = normalizePathFast(dir.absolutePath)
        return canonicalDirCache.getOrPut(raw) {
            try {
                normalizePathFast(dir.canonicalPath)
            } catch (_: Exception) {
                raw
            }
        }
    }

    fun isExplicitExcludedExtension(pathOrName: String): Boolean {
        val clean = pathOrName.substringBefore('?').trim().lowercase()
        val ext = clean.substringAfterLast('.', "")
        return ext in EXCLUDED_APPLE_EXTENSIONS
    }

    fun isSupportedAudioCandidate(
        filePathOrName: String,
        mimeType: String?
    ): Boolean {
        if (isExplicitExcludedExtension(filePathOrName)) return false
        val clean = filePathOrName.substringBefore('?').trim().lowercase()
        val ext = clean.substringAfterLast('.', "")
        if (ext in SUPPORTED_EXTENSIONS) return true
        if (AudioFormatType.fromFileName(clean) != AudioFormatType.UNKNOWN) return true

        val mime = mimeType?.trim()?.lowercase() ?: return false
        if (mime.contains("alac") || mime.contains("aiff")) return false
        if (mime in SUPPORTED_MIME_PREFIXES) return true
        return mime.startsWith("audio/") && ext.isEmpty()
    }

    /**
     * Checks whether an `.m4a` file actually wraps an Apple Lossless (ALAC) stream.
     * Uses a fast 8 KB container box scan first to avoid heavy MediaExtractor initialization.
     */
    fun isAlacContainerFile(
        filePath: String,
        contentUri: String,
        contentResolver: ContentResolver
    ): Boolean {
        val target = (filePath.ifBlank { contentUri }).lowercase()
        if (!target.endsWith(".m4a")) return false

        // Fast 16 KB container header check before falling back to MediaExtractor
        try {
            val header = if (filePath.isNotBlank() && File(filePath).let { it.exists() && it.canRead() }) {
                FileInputStream(filePath).use { fis ->
                    val buf = ByteArray(16384)
                    val read = fis.read(buf)
                    if (read > 0) String(buf, 0, read, Charsets.ISO_8859_1) else ""
                }
            } else if (contentUri.startsWith("content://")) {
                contentResolver.openInputStream(Uri.parse(contentUri))?.use { stream ->
                    val buf = ByteArray(16384)
                    val read = stream.read(buf)
                    if (read > 0) String(buf, 0, read, Charsets.ISO_8859_1) else ""
                } ?: ""
            } else ""

            if (header.contains("alac")) return true
            if (header.contains("mp4a") && !header.contains("alac")) return false
        } catch (_: Exception) {}

        // Fallback to MediaExtractor if container header was larger/ambiguous
        val extractor = MediaExtractor()
        return try {
            var opened = false
            if (filePath.isNotBlank() && File(filePath).exists()) {
                try {
                    extractor.setDataSource(filePath)
                    opened = true
                } catch (_: Exception) {}
            }
            if (!opened && contentUri.startsWith("content://")) {
                contentResolver.openFileDescriptor(Uri.parse(contentUri), "r")?.use { pfd ->
                    extractor.setDataSource(pfd.fileDescriptor)
                    opened = true
                }
            }
            if (!opened) return false
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.contains("alac", ignoreCase = true)) {
                    return true
                }
            }
            false
        } catch (_: Exception) {
            false
        } finally {
            try { extractor.release() } catch (_: Exception) {}
        }
    }

    /**
     * Metadata signature used ONLY when tracks have real non-placeholder tags & duration
     * so untagged files during fast discovery are never falsely treated as duplicates.
     */
    fun buildMetadataSignature(
        title: String,
        artist: String,
        album: String,
        durationMs: Long
    ): String {
        return "${title.trim().lowercase()}:::${artist.trim().lowercase()}:::${album.trim().lowercase()}:::${durationMs / 1000L}"
    }

    fun isMeaningfulMetadataForDedup(
        title: String,
        artist: String,
        album: String,
        durationMs: Long
    ): Boolean {
        if (durationMs <= 0L) return false
        val t = title.trim().lowercase()
        val ar = artist.trim().lowercase()
        val al = album.trim().lowercase()
        if (t.isEmpty() || t == "unknown track") return false
        if ((ar == "unknown artist" || ar.isEmpty()) && (al == "unknown album" || al.isEmpty())) return false
        return true
    }

    fun buildCandidateSignatureHash(
        normalizedPath: String,
        mediaStoreId: Long?,
        sizeBytes: Long,
        lastModifiedMs: Long
    ): String {
        return if (mediaStoreId != null && mediaStoreId > 0L) {
            "ms_${mediaStoreId}_${sizeBytes}_${lastModifiedMs}"
        } else {
            val pathHash = normalizedPath.hashCode().toUInt().toString(16)
            "fs_${pathHash}_${sizeBytes}_${lastModifiedMs}"
        }
    }

    /**
     * Checks whether the storage volume containing [path] is currently mounted & readable.
     * Prevents wiping SD card playlists/tracks if the card was temporarily ejected during a scan.
     */
    fun isStorageVolumeAvailable(path: String): Boolean {
        if (path.isBlank() || path.startsWith("demo://")) return true
        val norm = normalizePathFast(path)
        if (norm.startsWith("/storage/emulated/0")) {
            return Environment.getExternalStorageState() == Environment.MEDIA_MOUNTED ||
                File("/storage/emulated/0").exists()
        }
        if (norm.startsWith("/storage/")) {
            val parts = norm.removePrefix("/storage/").split('/')
            val volName = parts.firstOrNull() ?: return true
            val volRoot = File("/storage/$volName")
            return volRoot.exists() && volRoot.canRead()
        }
        return true
    }

    fun discoverMountedStorageRoots(context: Context): List<File> {
        val roots = linkedMapOf<String, File>()
        fun addIfReadable(dir: File?) {
            if (dir != null && dir.exists() && dir.isDirectory && dir.canRead()) {
                val canon = canonicalizeDirectoryCached(dir)
                roots.putIfAbsent(canon, dir)
            }
        }

        addIfReadable(File("/storage/emulated/0"))
        addIfReadable(Environment.getExternalStorageDirectory())

        // Derive removable SD / USB OTG volume roots from Context.getExternalFilesDirs(null)
        try {
            context.getExternalFilesDirs(null).forEach { appDir ->
                val p = appDir?.absolutePath ?: return@forEach
                val idx = p.indexOf("/Android/data")
                if (idx > 0) {
                    addIfReadable(File(p.substring(0, idx)))
                }
            }
        } catch (_: Exception) {}

        // Also check /storage directly for mounted UUID SD cards
        try {
            val storageDir = File("/storage")
            if (storageDir.exists() && storageDir.canRead()) {
                storageDir.listFiles()?.forEach { sub ->
                    val name = sub.name.lowercase()
                    if (name != "emulated" && name != "self" && sub.isDirectory && sub.canRead()) {
                        addIfReadable(sub)
                    }
                }
            }
        } catch (_: Exception) {}

        return roots.values.toList()
    }
}
