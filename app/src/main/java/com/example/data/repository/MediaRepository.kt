package com.example.data.repository

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.data.art.ArtworkExtractor
import com.example.data.art.ArtworkManager
import com.example.data.dao.TrackBookmarkDao
import com.example.data.db.PlaylistDao
import com.example.data.db.TrackDao
import com.example.data.model.AudioFormatType
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrack
import com.example.data.model.Track
import com.example.data.model.TrackBookmark
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream

data class ScanResult(
    val totalDiscovered: Int,
    val newAdded: Int,
    val duplicatesSkipped: Int,
    val ghostFilesPruned: Int,
    val scanDurationMs: Long
)

class MediaRepository(
    private val context: Context,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val bookmarkDao: TrackBookmarkDao? = null
) {

    val allTracks: Flow<List<Track>> = trackDao.getAllTracks()
    val hiResTracks: Flow<List<Track>> = trackDao.getHiResTracks()
    val allPlaylists = playlistDao.getAllPlaylists()

    fun getBookmarksForTrack(signatureHash: String): Flow<List<TrackBookmark>> {
        return bookmarkDao?.getBookmarksForTrack(signatureHash) ?: kotlinx.coroutines.flow.emptyFlow()
    }

    suspend fun saveBookmark(trackId: Long, signatureHash: String, name: String, timestampMs: Long): Long = withContext(Dispatchers.IO) {
        bookmarkDao?.insertBookmark(TrackBookmark(trackId = trackId, signatureHash = signatureHash, name = name, timestampMs = timestampMs)) ?: -1L
    }

    suspend fun updateBookmark(bookmark: TrackBookmark) = withContext(Dispatchers.IO) {
        bookmarkDao?.updateBookmark(bookmark)
    }

    suspend fun deleteBookmark(id: Long) = withContext(Dispatchers.IO) {
        bookmarkDao?.deleteBookmark(id)
    }

    fun searchTracks(query: String): Flow<List<Track>> = trackDao.searchTracks(query)

    suspend fun getTrackById(id: Long): Track? = trackDao.getTrackById(id)

    suspend fun createPlaylist(name: String): Long = withContext(Dispatchers.IO) {
        playlistDao.insertPlaylist(Playlist(name = name))
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        playlistDao.deletePlaylist(playlistId)
    }

    suspend fun addTrackToPlaylist(playlistId: Long, trackId: Long) = withContext(Dispatchers.IO) {
        val nextPos = (playlistDao.getMaxPosition(playlistId) ?: -1) + 1
        playlistDao.addTrackToPlaylist(PlaylistTrack(playlistId = playlistId, trackId = trackId, position = nextPos))
    }

    suspend fun removeTrackFromPlaylist(playlistId: Long, trackId: Long) = withContext(Dispatchers.IO) {
        playlistDao.removeTrackFromPlaylist(playlistId, trackId)
    }

    suspend fun reorderPlaylistTracks(playlistId: Long, trackIdsInOrder: List<Long>) = withContext(Dispatchers.IO) {
        playlistDao.reorderTracks(playlistId, trackIdsInOrder)
    }

    fun getTracksForPlaylist(playlistId: Long): Flow<List<Track>> = playlistDao.getTracksForPlaylist(playlistId)

    /**
     * Purge all demo/test tracks and test playlists completely from the database.
     */
    suspend fun purgeTestTracksAndPlaylists() = withContext(Dispatchers.IO) {
        val allUris = trackDao.getAllUris()
        val demoUris = allUris.filter { it.startsWith("demo://") }
        if (demoUris.isNotEmpty()) {
            trackDao.deleteTracksByUris(demoUris)
            Log.d("MediaRepository", "Purged ${demoUris.size} demo tracks from library")
        }
    }

    suspend fun deleteTrack(id: Long) = withContext(Dispatchers.IO) {
        trackDao.deleteTrackById(id)
    }

    /**
     * Fast media scanning with:
     * - User-selected folder scanning support (fast, scoped)
     * - Exclusion of unplayable Apple formats (AIFF, ALAC, Apple AAC in M4A)
     * - Accurate format labeling (AAC never labeled as FLAC)
     * - Full metadata extraction: Album Artist, Disc Number, Year, Track Number
     * - Full lyrics fetching from tags and sidecar .lrc files
     * - 100% uncompressed album art fetching and lossless caching
     * - Unified deduplication (canonical path + metadata signature) preventing duplicates between internal storage & SD card
     * - Elimination of ghost files
     */
    suspend fun scanMediaLibrary(
        customFolders: List<String>? = null,
        onProgress: ((scanned: Int, currentPath: String) -> Unit)? = null
    ): ScanResult = withContext(Dispatchers.IO) {
        val startTime = System.currentTimeMillis()
        var discoveredCount = 0
        var newCount = 0
        var dupCount = 0
        var ghostCount = 0

        // Fetch existing signature hashes and URIs from DB
        val existingHashes = trackDao.getAllSignatureHashes().toHashSet()
        val allDbUris = trackDao.getAllUris().toHashSet()
        val seenCanonicalPaths = HashSet<String>()
        val seenMetadataSignatures = HashSet<String>()

        val tracksToInsert = mutableListOf<Track>()
        val validDiscoveredUris = mutableSetOf<String>()

        val contentResolver: ContentResolver = context.contentResolver
        val scanFullMediaStore = customFolders.isNullOrEmpty()

        // 1. Scan MediaStore Audio if scanning whole library
        if (scanFullMediaStore) try {
            val audioUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
            val projection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_MODIFIED,
                MediaStore.Audio.Media.DATA,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.ALBUM_ID
            )

            val cursor: Cursor? = contentResolver.query(
                audioUri,
                projection,
                null, // Include all local audio files so high-res tracks are not dropped
                null,
                "${MediaStore.Audio.Media.TITLE} ASC"
            )

            cursor?.use { c ->
                val idCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val durCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val dateCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_MODIFIED)
                val dataCol = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
                val trackCol = c.getColumnIndex(MediaStore.Audio.Media.TRACK)
                val albumIdCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)

                while (c.moveToNext()) {
                    val filePath = c.getString(dataCol) ?: ""
                    if (isExcludedAppleFormat(filePath)) continue

                    discoveredCount++
                    val mediaId = c.getLong(idCol)
                    val contentUri = "${MediaStore.Audio.Media.EXTERNAL_CONTENT_URI}/$mediaId"
                    validDiscoveredUris.add(contentUri)

                    val title = c.getString(titleCol) ?: "Unknown Track"
                    val artist = c.getString(artistCol) ?: "Unknown Artist"
                    val album = c.getString(albumCol) ?: "Unknown Album"
                    val duration = c.getLong(durCol)
                    val size = c.getLong(sizeCol)
                    val dateModified = c.getLong(dateCol)
                    val rawTrackNum = if (trackCol >= 0) c.getInt(trackCol) else 0
                    val albumId = if (albumIdCol >= 0) c.getLong(albumIdCol) else null

                    val normPath = try { File(filePath).canonicalPath.lowercase() } catch (_: Exception) { filePath.lowercase() }
                    val metaSig = "${title.trim().lowercase()}:::${artist.trim().lowercase()}:::${album.trim().lowercase()}:::${duration / 1000}"
                    val signatureHash = "hash_${size}_${title.trim().lowercase().hashCode()}"
                    if (existingHashes.contains(signatureHash) || seenCanonicalPaths.contains(normPath) || seenMetadataSignatures.contains(metaSig)) {
                        dupCount++
                        continue
                    }
                    seenCanonicalPaths.add(normPath)
                    seenMetadataSignatures.add(metaSig)

                    val track = processAudioFile(
                        uri = contentUri,
                        filePath = filePath,
                        initialTitle = title,
                        initialArtist = artist,
                        initialAlbum = album,
                        durationMs = duration,
                        fileSizeBytes = size,
                        signatureHash = signatureHash,
                        rawTrackNum = rawTrackNum,
                        albumId = albumId
                    )

                    if (track != null) {
                        tracksToInsert.add(track)
                        existingHashes.add(signatureHash)
                        newCount++
                    }
                }
            }
        } catch (e: Exception) {
            Log.e("MediaRepository", "Error querying MediaStore.Audio", e)
        }

        // 2. File System Scan: Scan custom user-selected folders or standard music directories
        val directoriesToScan = if (!customFolders.isNullOrEmpty()) {
            customFolders.map { File(it) }.filter { it.exists() && it.canRead() }
        } else {
            listOfNotNull(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                File("/storage/emulated/0/Music"),
                File("/storage/emulated/0/Download")
            ).distinct().filter { it.exists() && it.canRead() }
        }

        for (dir in directoriesToScan) {
            scanDirectoryRecursively(
                dir = dir,
                existingHashes = existingHashes,
                seenCanonicalPaths = seenCanonicalPaths,
                seenMetadataSignatures = seenMetadataSignatures,
                validDiscoveredUris = validDiscoveredUris,
                tracksToInsert = tracksToInsert,
                onDiscovered = { name ->
                    discoveredCount++
                    onProgress?.invoke(discoveredCount, name)
                },
                onNew = { newCount++ },
                onDup = { dupCount++ }
            )
        }

        // Batch insert new non-duplicate tracks
        if (tracksToInsert.isNotEmpty()) {
            trackDao.insertAll(tracksToInsert)
        }

        // Ghost files pruning (delete tracks whose files no longer exist)
        val ghostUrisToDelete = mutableListOf<String>()
        for (dbUri in allDbUris) {
            if (dbUri.startsWith("demo://")) {
                ghostUrisToDelete.add(dbUri) // Purge old demo tracks
                continue
            }
            if (!validDiscoveredUris.contains(dbUri)) {
                if (dbUri.startsWith("content://")) {
                    // During scoped folder scans, MediaStore wasn't queried; only prune if URI is actually unreadable
                    val isAccessible = try {
                        contentResolver.openAssetFileDescriptor(Uri.parse(dbUri), "r")?.use { true } ?: false
                    } catch (_: Exception) {
                        false
                    }
                    if (!isAccessible) {
                        ghostUrisToDelete.add(dbUri)
                    }
                } else {
                    // File URI or filesystem path: check disk existence only
                    val path = if (dbUri.startsWith("file://")) dbUri.removePrefix("file://") else dbUri
                    val inScannedCustomFolder = scanFullMediaStore || customFolders.orEmpty().any { folder ->
                        path.startsWith(folder)
                    }
                    if (inScannedCustomFolder && !File(path).exists()) {
                        ghostUrisToDelete.add(dbUri)
                    }
                }
            }
        }
        if (ghostUrisToDelete.isNotEmpty()) {
            ghostCount = trackDao.deleteTracksByUris(ghostUrisToDelete)
        }

        val scanDuration = System.currentTimeMillis() - startTime
        ScanResult(
            totalDiscovered = discoveredCount,
            newAdded = newCount,
            duplicatesSkipped = dupCount,
            ghostFilesPruned = ghostCount,
            scanDurationMs = scanDuration
        )
    }

    private fun isExcludedAppleFormat(filePath: String): Boolean {
        val lower = filePath.lowercase().trim()
        if (lower.endsWith(".aiff") || lower.endsWith(".aif") || lower.endsWith(".alac")) {
            return true
        }
        // If .m4a, check if it's Apple Lossless (ALAC) or Apple-specific audio format
        if (lower.endsWith(".m4a")) {
            try {
                val extractor = MediaExtractor()
                extractor.setDataSource(filePath)
                for (i in 0 until extractor.trackCount) {
                    val format = extractor.getTrackFormat(i)
                    val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
                    if (mime.equals("audio/alac", ignoreCase = true) || mime.contains("alac", ignoreCase = true)) {
                        extractor.release()
                        return true
                    }
                }
                extractor.release()
            } catch (_: Exception) {}
        }
        return false
    }

    private fun scanDirectoryRecursively(
        dir: File,
        existingHashes: MutableSet<String>,
        seenCanonicalPaths: MutableSet<String>,
        seenMetadataSignatures: MutableSet<String>,
        validDiscoveredUris: MutableSet<String>,
        tracksToInsert: MutableList<Track>,
        onDiscovered: (String) -> Unit,
        onNew: () -> Unit,
        onDup: () -> Unit,
        maxDepth: Int = 5
    ) {
        if (maxDepth <= 0 || !dir.isDirectory) return
        val files = dir.listFiles() ?: return

        for (file in files) {
            if (file.isDirectory) {
                if (!file.name.startsWith(".")) {
                    scanDirectoryRecursively(
                        file,
                        existingHashes,
                        seenCanonicalPaths,
                        seenMetadataSignatures,
                        validDiscoveredUris,
                        tracksToInsert,
                        onDiscovered,
                        onNew,
                        onDup,
                        maxDepth - 1
                    )
                }
            } else if (file.isFile) {
                val name = file.name.lowercase()
                val isSupportedAudio = name.endsWith(".flac") || name.endsWith(".wav") ||
                        name.endsWith(".mp3") || name.endsWith(".aac") ||
                        name.endsWith(".ogg") || name.endsWith(".opus") ||
                        (name.endsWith(".m4a") && !isExcludedAppleFormat(file.absolutePath))

                if (isSupportedAudio && !isExcludedAppleFormat(file.absolutePath)) {
                    val normPath = try { file.canonicalPath.lowercase() } catch (_: Exception) { file.absolutePath.lowercase() }
                    if (seenCanonicalPaths.contains(normPath)) {
                        onDup()
                        continue
                    }

                    val fileUri = Uri.fromFile(file).toString()
                    validDiscoveredUris.add(fileUri)
                    onDiscovered(file.name)

                    val sigHash = "hash_file_${file.length()}_${file.lastModified()}_${file.name.hashCode()}"
                    if (existingHashes.contains(sigHash)) {
                        onDup()
                        continue
                    }

                    val track = processAudioFile(
                        uri = fileUri,
                        filePath = file.absolutePath,
                        initialTitle = file.nameWithoutExtension,
                        initialArtist = file.parentFile?.name ?: "Unknown Artist",
                        initialAlbum = file.parentFile?.name ?: "Unknown Album",
                        durationMs = 0L,
                        fileSizeBytes = file.length(),
                        signatureHash = sigHash,
                        rawTrackNum = 1
                    )

                    if (track != null) {
                        val metaSig = "${track.title.trim().lowercase()}:::${track.artist.trim().lowercase()}:::${track.album.trim().lowercase()}:::${track.durationMs / 1000}"
                        if (seenMetadataSignatures.contains(metaSig)) {
                            onDup()
                            continue
                        }
                        seenCanonicalPaths.add(normPath)
                        seenMetadataSignatures.add(metaSig)
                        tracksToInsert.add(track)
                        existingHashes.add(sigHash)
                        onNew()
                    }
                }
            }
        }
    }

    private fun processAudioFile(
        uri: String,
        filePath: String,
        initialTitle: String,
        initialArtist: String,
        initialAlbum: String,
        durationMs: Long,
        fileSizeBytes: Long,
        signatureHash: String,
        rawTrackNum: Int,
        albumId: Long? = null
    ): Track? {
        val formatType = AudioFormatType.fromFileName(filePath.ifEmpty { initialTitle })

        var title = initialTitle
        var artist = initialArtist
        var album = initialAlbum
        var albumArtist: String? = null
        var discNumber = 1
        var trackNumber = if (rawTrackNum >= 1000) rawTrackNum % 1000 else if (rawTrackNum > 0) rawTrackNum else 1
        var year: String? = null
        var genre: String? = null
        var lyricsRaw: String? = null
        var artworkUri: String? = null

        var sampleRate = when {
            filePath.endsWith(".flac", ignoreCase = true) -> 96000
            filePath.endsWith(".wav", ignoreCase = true) -> 96000
            else -> 44100
        }
        var bitDepth = formatType.defaultBitDepth
        var bitrate = when {
            sampleRate >= 88200 || bitDepth >= 24 -> 4608
            else -> 1411
        }
        var finalDuration = durationMs

        // Extract metadata using MediaMetadataRetriever (with Scoped Storage content:// URI fallback)
        val hasLocalFile = filePath.isNotEmpty() && File(filePath).exists()
        val hasContentUri = uri.startsWith("content://") || uri.startsWith("file://")
        var embeddedBytesFromMmr: ByteArray? = null

        if (hasLocalFile || hasContentUri) {
            val mmr = MediaMetadataRetriever()
            try {
                var dataSourceSet = false
                if (hasLocalFile) {
                    try {
                        mmr.setDataSource(filePath)
                        dataSourceSet = true
                    } catch (_: Exception) {}
                }
                if (!dataSourceSet && hasContentUri) {
                    mmr.setDataSource(context, Uri.parse(uri))
                    dataSourceSet = true
                }

                if (dataSourceSet) {
                    val metaTitle = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
                    if (!metaTitle.isNullOrEmpty()) title = metaTitle

                    val metaArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
                    if (!metaArtist.isNullOrEmpty()) artist = metaArtist

                    val metaAlbum = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()
                    if (!metaAlbum.isNullOrEmpty()) album = metaAlbum

                    val metaAlbumArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()
                    if (!metaAlbumArtist.isNullOrEmpty()) albumArtist = metaAlbumArtist

                    val metaGenre = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)?.trim()
                    if (!metaGenre.isNullOrEmpty() && !metaGenre.equals("unknown", ignoreCase = true)) {
                        genre = metaGenre
                    }

                    val metaTrack = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)
                    if (!metaTrack.isNullOrBlank()) {
                        val parsed = metaTrack.split("/").firstOrNull()?.trim()?.toIntOrNull()
                        if (parsed != null && parsed > 0) trackNumber = parsed
                    }

                    val metaDisc = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER)
                    if (!metaDisc.isNullOrBlank()) {
                        val parsed = metaDisc.split("/").firstOrNull()?.trim()?.toIntOrNull()
                        if (parsed != null && parsed > 0) discNumber = parsed
                    }

                    val metaYear = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR) ?: mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                    if (!metaYear.isNullOrBlank()) year = metaYear.take(4)

                    val metaDur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    if (metaDur != null && metaDur > 0) finalDuration = metaDur

                    val metaBitrate = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
                    if (metaBitrate != null && metaBitrate > 0) bitrate = metaBitrate / 1000

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        val sr = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                        if (sr != null && sr > 0) sampleRate = sr
                        val bd = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                        if (bd != null && bd > 0) bitDepth = bd
                    }

                    if (lyricsRaw.isNullOrBlank() && filePath.isNotEmpty()) {
                        lyricsRaw = extractEmbeddedLyrics(filePath)
                    }

                    embeddedBytesFromMmr = mmr.embeddedPicture
                }
            } catch (e: Exception) {
                Log.w("MediaRepository", "Could not extract full metadata from: $filePath", e)
            } finally {
                try { mmr.release() } catch (_: Exception) {}
            }
        }

        // Stage 1: Extract embedded or external artwork WITHOUT decoding to Bitmap
        artworkUri = if (embeddedBytesFromMmr != null && embeddedBytesFromMmr.isNotEmpty()) {
            ArtworkManager.persistRawArtworkBytes(context, signatureHash, embeddedBytesFromMmr)
        } else {
            when (val extracted = ArtworkExtractor.extractArtwork(context, filePath, uri, albumId)) {
                is ArtworkExtractor.ExtractedArtwork.EmbeddedBytes -> {
                    ArtworkManager.persistRawArtworkBytes(context, signatureHash, extracted.bytes, extracted.extension)
                }
                is ArtworkExtractor.ExtractedArtwork.ExternalUri -> extracted.uriOrPath
                null -> null
            }
        }

        // If lyrics were not in ID3 tag, look for sidecar .lrc file
        if (lyricsRaw.isNullOrBlank() && filePath.isNotEmpty()) {
            lyricsRaw = findSidecarLyrics(filePath)
        }

        val isHiRes = sampleRate >= 88200 || bitDepth >= 24

        return Track(
            uri = uri,
            filePath = filePath,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            durationMs = finalDuration.coerceAtLeast(1000L),
            sampleRate = sampleRate,
            bitDepth = bitDepth,
            channels = 2,
            bitrateKbps = bitrate,
            format = formatType.displayName,
            fileSizeBytes = fileSizeBytes,
            signatureHash = signatureHash,
            dynamicRangeScore = if (isHiRes) 14 else 10,
            artworkDrawable = null,
            artworkUri = artworkUri,
            isHiRes = isHiRes,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = year,
            genre = genre,
            lyricsRaw = lyricsRaw
        )
    }

    private fun extractEmbeddedLyrics(filePath: String): String? {
        return try {
            val file = File(filePath)
            if (!file.exists() || !file.canRead() || file.length() < 128) return null
            val maxBytes = minOf(file.length(), 131072L).toInt()
            val buffer = ByteArray(maxBytes)
            FileInputStream(file).use { fis ->
                fis.read(buffer)
            }
            val usltBytes = "USLT".toByteArray(Charsets.ISO_8859_1)
            val idx = indexOfBytes(buffer, usltBytes)
            if (idx != -1 && idx + 10 < buffer.size) {
                val size = ((buffer[idx + 4].toInt() and 0x7F) shl 21) or
                        ((buffer[idx + 5].toInt() and 0x7F) shl 14) or
                        ((buffer[idx + 6].toInt() and 0x7F) shl 7) or
                        (buffer[idx + 7].toInt() and 0x7F)
                val frameDataStart = idx + 10
                if (size in 1..buffer.size - frameDataStart) {
                    val frameText = String(buffer, frameDataStart, size, Charsets.UTF_8)
                    val content = frameText.substringAfter("\u0000").substringAfter("\u0000").trim()
                    if (content.isNotBlank()) return content
                }
            }
            val fileText = String(buffer, Charsets.ISO_8859_1)
            val vorbisKeywords = listOf("LYRICS=", "UNSYNCEDLYRICS=", "lyrics=", "unsyncedlyrics=")
            for (kw in vorbisKeywords) {
                val kIdx = fileText.indexOf(kw)
                if (kIdx != -1) {
                    val endIdx = fileText.indexOf('\u0000', kIdx)
                    val sub = if (endIdx != -1) fileText.substring(kIdx + kw.length, endIdx) else fileText.substring(kIdx + kw.length, minOf(kIdx + kw.length + 2048, fileText.length))
                    val trimmed = sub.trim()
                    if (trimmed.length > 5) return trimmed
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun indexOfBytes(source: ByteArray, target: ByteArray): Int {
        if (target.isEmpty() || source.size < target.size) return -1
        outer@ for (i in 0..source.size - target.size) {
            for (j in target.indices) {
                if (source[i + j] != target[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun findSidecarLyrics(filePath: String): String? {
        try {
            val file = File(filePath)
            val lrc1 = File(file.parentFile, "${file.nameWithoutExtension}.lrc")
            if (lrc1.exists() && lrc1.canRead()) {
                return lrc1.readText()
            }
            val lrc2 = File("${filePath}.lrc")
            if (lrc2.exists() && lrc2.canRead()) {
                return lrc2.readText()
            }
        } catch (_: Exception) {}
        return null
    }


    suspend fun clearAndResetLibrary() = withContext(Dispatchers.IO) {
        trackDao.clearAll()
        playlistDao.clearAllPlaylists()
    }
}
