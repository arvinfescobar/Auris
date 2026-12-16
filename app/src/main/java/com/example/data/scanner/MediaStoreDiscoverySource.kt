package com.example.data.scanner

import android.content.ContentResolver
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/**
 * High-speed MediaStore discovery engine (Stage A primary source).
 * Uses cursor-only reads (zero file opens, zero MediaMetadataRetriever calls) and
 * tracks MediaStore version + generation_modified for incremental delta scans.
 */
class MediaStoreDiscoverySource(private val context: Context) {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also { current ->
        if (!current.contains(KEY_MS_VERSION) && !current.contains(KEY_LAST_SCAN_MS)) {
            val legacy = context.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            val legVer = legacy.getString(KEY_MS_VERSION, null)
            val legGen = legacy.getLong(KEY_MS_MAX_GEN, 0L)
            val legCnt = legacy.getInt(KEY_LAST_TRACK_COUNT, 0)
            val legMs = legacy.getLong(KEY_LAST_SCAN_MS, 0L)
            if (legVer != null || legGen > 0L || legMs > 0L) {
                current.edit()
                    .putString(KEY_MS_VERSION, legVer)
                    .putLong(KEY_MS_MAX_GEN, legGen)
                    .putInt(KEY_LAST_TRACK_COUNT, legCnt)
                    .putLong(KEY_LAST_SCAN_MS, legMs)
                    .apply()
            }
        }
    }
    private val contentResolver: ContentResolver = context.contentResolver

    fun getCurrentMediaStoreVersion(): String? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                MediaStore.getVersion(context)
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun getSavedVersion(): String? = prefs.getString(KEY_MS_VERSION, null)
    fun getSavedMaxGeneration(): Long = prefs.getLong(KEY_MS_MAX_GEN, 0L)

    fun saveCheckpoint(version: String?, maxGeneration: Long, trackCount: Int) {
        prefs.edit()
            .putString(KEY_MS_VERSION, version)
            .putLong(KEY_MS_MAX_GEN, maxGeneration)
            .putInt(KEY_LAST_TRACK_COUNT, trackCount)
            .putLong(KEY_LAST_SCAN_MS, System.currentTimeMillis())
            .apply()
    }

    fun invalidateCheckpoint() {
        prefs.edit()
            .remove(KEY_MS_VERSION)
            .putLong(KEY_MS_MAX_GEN, 0L)
            .apply()
    }

    /**
     * Discovers audio records from MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.
     * Supports an incremental delta path when MediaStore version matches and
     * GENERATION_MODIFIED > 0 is available.
     */
    suspend fun discoverFullLibrary(
        hasExistingIndex: Boolean,
        knownMediaStoreIds: Set<Long>,
        onDiscoveredProgress: ((count: Int, label: String) -> Unit)? = null
    ): MediaStoreDiscoveryBatch {
        val currentVersion = getCurrentMediaStoreVersion()
        val savedVersion = getSavedVersion()
        val savedGen = getSavedMaxGeneration()

        val canAttemptIncremental = hasExistingIndex &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            currentVersion != null &&
            currentVersion == savedVersion &&
            savedGen > 0L &&
            knownMediaStoreIds.isNotEmpty()

        if (canAttemptIncremental) {
            try {
                val delta = queryIncrementalDelta(
                    sinceGeneration = savedGen,
                    currentVersion = currentVersion,
                    onDiscoveredProgress = onDiscoveredProgress
                )
                if (delta != null) {
                    return delta
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Incremental MediaStore delta failed; falling back to full cursor scan", t)
            }
        }

        val fullBatch = queryAllAudioCursor(
            currentVersion = currentVersion,
            selection = null,
            selectionArgs = null,
            onDiscoveredProgress = onDiscoveredProgress
        )
        val nonStdFiles = queryMediaStoreFilesForNonStandardAudio(
            folderPathsFilter = null,
            alreadyCoveredUris = fullBatch.aliveContentUris,
            alreadyCoveredNormPaths = fullBatch.candidates.mapNotNull { it.normalizedPath.ifBlank { null } }.toSet()
        )
        return mergeDiscoveryBatches(fullBatch, nonStdFiles, usedIncremental = false)
    }

    /**
     * Scoped MediaStore query restricted ONLY to the specified local folder paths.
     */
    suspend fun discoverScopedFolders(
        folderPaths: List<String>,
        onDiscoveredProgress: ((count: Int, label: String) -> Unit)? = null
    ): MediaStoreDiscoveryBatch {
        val cleanFolders = folderPaths.map { ScanPathNormalizer.normalizePathFast(it) }.filter { it.isNotBlank() }
        if (cleanFolders.isEmpty()) {
            return MediaStoreDiscoveryBatch(
                candidates = emptyList(),
                aliveMediaStoreIds = emptySet(),
                aliveContentUris = emptySet(),
                usedIncrementalDelta = false,
                currentVersion = getCurrentMediaStoreVersion(),
                highestGenerationSeen = getSavedMaxGeneration()
            )
        }

        val escapedPatterns = cleanFolders.map { folder ->
            "$folder/%"
        }
        val selection = escapedPatterns.joinToString(" OR ") { "${MediaStore.Audio.Media.DATA} LIKE ?" }
        val selectionArgs = escapedPatterns.toTypedArray()

        val sqlMatchedBatch = queryAllAudioCursor(
            currentVersion = getCurrentMediaStoreVersion(),
            selection = selection,
            selectionArgs = selectionArgs,
            onDiscoveredProgress = null
        )

        val scopedAudioCandidates = sqlMatchedBatch.candidates.filter { candidate ->
            val p = candidate.normalizedPath
            if (p.isBlank()) return@filter false
            cleanFolders.any { folder ->
                p == folder || p.startsWith("$folder/")
            }
        }
        val coveredUris = scopedAudioCandidates.map { it.uri }.toSet()
        val coveredPaths = scopedAudioCandidates.mapNotNull { it.normalizedPath.ifBlank { null } }.toSet()
        val scopedNonStd = queryMediaStoreFilesForNonStandardAudio(
            folderPathsFilter = cleanFolders,
            alreadyCoveredUris = coveredUris,
            alreadyCoveredNormPaths = coveredPaths
        )

        val scopedCandidates = ArrayList<DiscoveredAudioCandidate>(scopedAudioCandidates.size + scopedNonStd.candidates.size).apply {
            addAll(scopedAudioCandidates)
            addAll(scopedNonStd.candidates)
        }
        scopedCandidates.forEachIndexed { idx, c ->
            if (idx % 64 == 0 || idx == scopedCandidates.lastIndex) {
                onDiscoveredProgress?.invoke(idx + 1, c.displayName)
            }
        }

        val scopedIds = scopedCandidates.mapNotNull { it.mediaStoreId }.toSet()
        val scopedUris = scopedCandidates.map { it.uri }.toSet()
        return MediaStoreDiscoveryBatch(
            candidates = scopedCandidates,
            aliveMediaStoreIds = scopedIds,
            aliveContentUris = scopedUris,
            usedIncrementalDelta = false,
            currentVersion = sqlMatchedBatch.currentVersion,
            highestGenerationSeen = maxOf(sqlMatchedBatch.highestGenerationSeen, scopedNonStd.highestGenerationSeen)
        )
    }

    private suspend fun queryIncrementalDelta(
        sinceGeneration: Long,
        currentVersion: String?,
        onDiscoveredProgress: ((count: Int, label: String) -> Unit)?
    ): MediaStoreDiscoveryBatch? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null

        val audioUri: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val aliveIds = HashSet<Long>(1024)
        val aliveUris = HashSet<String>(1024)

        // 1. Minimal presence sweep (_ID + pending/trashed flags if supported) in a single cursor
        val idProjection = arrayOf(MediaStore.Audio.Media._ID)
        contentResolver.query(audioUri, idProjection, null, null, null)?.use { c ->
            val idCol = c.getColumnIndex(MediaStore.Audio.Media._ID)
            if (idCol < 0) return null
            while (c.moveToNext()) {
                currentCoroutineContext().ensureActive()
                val id = c.getLong(idCol)
                if (id > 0L) {
                    aliveIds.add(id)
                    aliveUris.add("$audioUri/$id")
                }
            }
        } ?: return null

        // 2. Delta query for changed or newly added rows since saved generation
        val genColName = MediaStore.MediaColumns.GENERATION_MODIFIED
        val deltaBatch = queryAllAudioCursor(
            currentVersion = currentVersion,
            selection = "$genColName > ?",
            selectionArgs = arrayOf(sinceGeneration.toString()),
            onDiscoveredProgress = onDiscoveredProgress
        )

        // 3. Always include MediaStore.Files check for .dsf / .dff / .aiff / .alac (MediaProvider omits DSD from Audio.Media)
        val nonStdBatch = queryMediaStoreFilesForNonStandardAudio(
            folderPathsFilter = null,
            alreadyCoveredUris = aliveUris,
            alreadyCoveredNormPaths = emptySet()
        )
        aliveUris.addAll(nonStdBatch.aliveContentUris)
        val mergedCandidates = ArrayList<DiscoveredAudioCandidate>(deltaBatch.candidates.size + nonStdBatch.candidates.size).apply {
            addAll(deltaBatch.candidates)
            addAll(nonStdBatch.candidates)
        }

        val highestGen = maxOf(sinceGeneration, deltaBatch.highestGenerationSeen, nonStdBatch.highestGenerationSeen)
        return MediaStoreDiscoveryBatch(
            candidates = mergedCandidates,
            aliveMediaStoreIds = aliveIds,
            aliveContentUris = aliveUris,
            usedIncrementalDelta = true,
            currentVersion = currentVersion,
            highestGenerationSeen = highestGen
        )
    }

    /**
     * Queries MediaStore.Files.getContentUri("external") for audiophile containers like DSD (.dsf / .dff)
     * that Android's MediaProvider typically indexes as generic Files rather than MediaStore.Audio.
     */
    private suspend fun queryMediaStoreFilesForNonStandardAudio(
        folderPathsFilter: List<String>?,
        alreadyCoveredUris: Set<String>,
        alreadyCoveredNormPaths: Set<String>
    ): MediaStoreDiscoveryBatch {
        val filesUri: Uri = try {
            MediaStore.Files.getContentUri("external")
        } catch (_: Throwable) {
            return MediaStoreDiscoveryBatch(
                candidates = emptyList(),
                aliveMediaStoreIds = emptySet(),
                aliveContentUris = emptySet(),
                usedIncrementalDelta = false,
                currentVersion = null,
                highestGenerationSeen = 0L
            )
        }

        val candidates = ArrayList<DiscoveredAudioCandidate>(64)
        val aliveUris = HashSet<String>(64)
        val seenNorm = HashSet<String>(alreadyCoveredNormPaths)
        var highestGen = 0L

        val projection = buildList {
            add(MediaStore.Files.FileColumns._ID)
            add(MediaStore.MediaColumns.DISPLAY_NAME)
            add(MediaStore.MediaColumns.TITLE)
            add(MediaStore.MediaColumns.SIZE)
            add(MediaStore.MediaColumns.DATE_MODIFIED)
            add(MediaStore.MediaColumns.MIME_TYPE)
            add(MediaStore.MediaColumns.DATA)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
                add(MediaStore.MediaColumns.IS_PENDING)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.MediaColumns.GENERATION_MODIFIED)
                add(MediaStore.MediaColumns.IS_TRASHED)
            }
        }.toTypedArray()

        val extSelection = "(${MediaStore.MediaColumns.DATA} LIKE '%.dsf' OR " +
            "${MediaStore.MediaColumns.DATA} LIKE '%.dff' OR " +
            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE '%.dsf' OR " +
            "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE '%.dff' OR " +
            "${MediaStore.MediaColumns.DATA} LIKE '%.aiff' OR " +
            "${MediaStore.MediaColumns.DATA} LIKE '%.aif' OR " +
            "${MediaStore.MediaColumns.DATA} LIKE '%.aifc' OR " +
            "${MediaStore.MediaColumns.DATA} LIKE '%.alac')"

        val cursor: Cursor? = try {
            contentResolver.query(filesUri, projection, extSelection, null, null)
        } catch (_: Throwable) {
            null
        }

        cursor?.use { c ->
            val idCol = c.getColumnIndex(MediaStore.Files.FileColumns._ID)
            val nameCol = c.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
            val titleCol = c.getColumnIndex(MediaStore.MediaColumns.TITLE)
            val sizeCol = c.getColumnIndex(MediaStore.MediaColumns.SIZE)
            val modCol = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
            val mimeCol = c.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE)
            val dataCol = c.getColumnIndex(MediaStore.MediaColumns.DATA)
            val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
            val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.IS_PENDING) else -1
            val trashedCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) c.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED) else -1
            val genCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) c.getColumnIndex(MediaStore.MediaColumns.GENERATION_MODIFIED) else -1

            while (c.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (pendingCol >= 0 && c.getInt(pendingCol) != 0) continue
                if (trashedCol >= 0 && c.getInt(trashedCol) != 0) continue

                val fileId = if (idCol >= 0) c.getLong(idCol) else continue
                if (fileId <= 0L) continue
                val contentUri = "$filesUri/$fileId"

                val rawPath = if (dataCol >= 0) c.getString(dataCol) ?: "" else ""
                val displayName = (if (nameCol >= 0) c.getString(nameCol) else null)
                    ?.takeIf { it.isNotBlank() }
                    ?: rawPath.substringAfterLast('/').takeIf { it.isNotBlank() }
                    ?: "track_$fileId"
                val mimeType = if (mimeCol >= 0) c.getString(mimeCol) else null
                val relPath = if (relPathCol >= 0) c.getString(relPathCol) ?: "" else ""
                val effectivePath = when {
                    rawPath.isNotBlank() -> rawPath
                    relPath.isNotBlank() -> "/storage/emulated/0/${relPath.trimEnd('/')}/$displayName"
                    else -> ""
                }

                val ext = displayName.substringAfterLast('.', "").lowercase()
                if (ext !in setOf("dsf", "dff", "aiff", "aif", "aifc", "alac") &&
                    !ScanPathNormalizer.isSupportedAudioCandidate(effectivePath.ifBlank { displayName }, mimeType)
                ) {
                    continue
                }
                if (ext !in setOf("dsf", "dff", "aiff", "aif", "aifc", "alac")) {
                    continue
                }

                val normPath = ScanPathNormalizer.normalizePathFast(effectivePath)
                if (folderPathsFilter != null) {
                    if (normPath.isBlank()) continue
                    val inScope = folderPathsFilter.any { f -> normPath == f || normPath.startsWith("$f/") }
                    if (!inScope) continue
                }

                aliveUris.add(contentUri)
                if (alreadyCoveredUris.contains(contentUri)) continue
                if (normPath.isNotEmpty() && !seenNorm.add(normPath)) continue

                val sizeBytes = if (sizeCol >= 0) c.getLong(sizeCol).coerceAtLeast(0L) else 0L
                val dateModSec = if (modCol >= 0) c.getLong(modCol).coerceAtLeast(0L) else 0L
                val lastModMs = if (dateModSec > 10_000_000_000L) dateModSec else dateModSec * 1000L
                val gen = if (genCol >= 0) c.getLong(genCol) else 0L
                if (gen > highestGen) highestGen = gen

                val rawTitle = if (titleCol >= 0) c.getString(titleCol)?.trim() else null
                val title = rawTitle?.takeIf { it.isNotBlank() && !it.equals(displayName, ignoreCase = true) }
                    ?: displayName.substringBeforeLast('.').ifBlank { displayName }
                val parentFolder = effectivePath.substringBeforeLast('/', "").substringAfterLast('/', "")
                val sigHash = ScanPathNormalizer.buildCandidateSignatureHash(
                    normalizedPath = normPath.ifBlank { contentUri },
                    mediaStoreId = null,
                    sizeBytes = sizeBytes,
                    lastModifiedMs = lastModMs
                )

                candidates.add(
                    DiscoveredAudioCandidate(
                        uri = contentUri,
                        filePath = effectivePath,
                        displayName = displayName,
                        mediaStoreId = null,
                        albumId = null,
                        sizeBytes = sizeBytes,
                        lastModifiedMs = lastModMs,
                        generationModified = if (gen > 0L) gen else null,
                        mimeType = mimeType,
                        title = title,
                        artist = parentFolder.takeIf { it.isNotBlank() } ?: "Unknown Artist",
                        album = parentFolder.takeIf { it.isNotBlank() } ?: "Unknown Album",
                        albumArtist = null,
                        composer = null,
                        genre = null,
                        trackNumber = 1,
                        discNumber = 1,
                        year = null,
                        durationMs = 0L,
                        isFromMediaStore = true,
                        normalizedPath = normPath,
                        signatureHash = sigHash
                    )
                )
            }
        }

        return MediaStoreDiscoveryBatch(
            candidates = candidates,
            aliveMediaStoreIds = emptySet(),
            aliveContentUris = aliveUris,
            usedIncrementalDelta = false,
            currentVersion = null,
            highestGenerationSeen = highestGen
        )
    }

    private fun mergeDiscoveryBatches(
        primary: MediaStoreDiscoveryBatch,
        secondary: MediaStoreDiscoveryBatch,
        usedIncremental: Boolean
    ): MediaStoreDiscoveryBatch {
        if (secondary.candidates.isEmpty() && secondary.aliveContentUris.isEmpty()) return primary
        val mergedCandidates = ArrayList<DiscoveredAudioCandidate>(primary.candidates.size + secondary.candidates.size).apply {
            addAll(primary.candidates)
            addAll(secondary.candidates)
        }
        val mergedUris = HashSet<String>(primary.aliveContentUris.size + secondary.aliveContentUris.size).apply {
            addAll(primary.aliveContentUris)
            addAll(secondary.aliveContentUris)
        }
        return MediaStoreDiscoveryBatch(
            candidates = mergedCandidates,
            aliveMediaStoreIds = primary.aliveMediaStoreIds,
            aliveContentUris = mergedUris,
            usedIncrementalDelta = usedIncremental,
            currentVersion = primary.currentVersion,
            highestGenerationSeen = maxOf(primary.highestGenerationSeen, secondary.highestGenerationSeen)
        )
    }

    private suspend fun queryAllAudioCursor(
        currentVersion: String?,
        selection: String?,
        selectionArgs: Array<String>?,
        onDiscoveredProgress: ((count: Int, label: String) -> Unit)?
    ): MediaStoreDiscoveryBatch {
        val audioUri: Uri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val candidates = ArrayList<DiscoveredAudioCandidate>(512)
        val aliveIds = HashSet<Long>(512)
        val aliveUris = HashSet<String>(512)
        var highestGen = 0L

        // Query standard columns safely; use permissive fallback projection if OEM/test cursor omits optional columns
        val preferredProjection = buildList {
            add(MediaStore.Audio.Media._ID)
            add(MediaStore.Audio.Media.DISPLAY_NAME)
            add(MediaStore.Audio.Media.TITLE)
            add(MediaStore.Audio.Media.ARTIST)
            add(MediaStore.Audio.Media.ALBUM)
            add(MediaStore.Audio.Media.ALBUM_ID)
            add(MediaStore.Audio.Media.DURATION)
            add(MediaStore.Audio.Media.SIZE)
            add(MediaStore.Audio.Media.DATE_MODIFIED)
            add(MediaStore.Audio.Media.MIME_TYPE)
            add(MediaStore.Audio.Media.TRACK)
            add(MediaStore.Audio.Media.DATA)
            add(MediaStore.Audio.Media.COMPOSER)
            add(MediaStore.Audio.Media.YEAR)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                add(MediaStore.MediaColumns.RELATIVE_PATH)
                add(MediaStore.MediaColumns.IS_PENDING)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                add(MediaStore.MediaColumns.GENERATION_MODIFIED)
                add(MediaStore.Audio.AudioColumns.ALBUM_ARTIST)
                add(MediaStore.Audio.AudioColumns.GENRE)
                add(MediaStore.Audio.AudioColumns.DISC_NUMBER)
                add(MediaStore.MediaColumns.IS_TRASHED)
            }
        }.toTypedArray()

        val cursor: Cursor? = try {
            contentResolver.query(audioUri, preferredProjection, selection, selectionArgs, null)
        } catch (_: Throwable) {
            // Minimal safe projection fallback if any OEM provider or shadow rejects newer columns
            val minimalProjection = arrayOf(
                MediaStore.Audio.Media._ID,
                MediaStore.Audio.Media.DISPLAY_NAME,
                MediaStore.Audio.Media.TITLE,
                MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM,
                MediaStore.Audio.Media.ALBUM_ID,
                MediaStore.Audio.Media.DURATION,
                MediaStore.Audio.Media.SIZE,
                MediaStore.Audio.Media.DATE_MODIFIED,
                MediaStore.Audio.Media.MIME_TYPE,
                MediaStore.Audio.Media.TRACK,
                MediaStore.Audio.Media.DATA
            )
            try {
                contentResolver.query(audioUri, minimalProjection, null, null, null)
            } catch (t2: Throwable) {
                Log.w(TAG, "MediaStore query failed: ${t2.message}")
                null
            }
        }

        cursor?.use { c ->
            val idCol = c.getColumnIndex(MediaStore.Audio.Media._ID)
            val nameCol = c.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
            val titleCol = c.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val artistCol = c.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val albumCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM)
            val albumIdCol = c.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
            val durCol = c.getColumnIndex(MediaStore.Audio.Media.DURATION)
            val sizeCol = c.getColumnIndex(MediaStore.Audio.Media.SIZE)
            val modCol = c.getColumnIndex(MediaStore.Audio.Media.DATE_MODIFIED)
            val mimeCol = c.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
            val trackCol = c.getColumnIndex(MediaStore.Audio.Media.TRACK)
            val dataCol = c.getColumnIndex(MediaStore.Audio.Media.DATA)
            val composerCol = c.getColumnIndex(MediaStore.Audio.Media.COMPOSER)
            val yearCol = c.getColumnIndex(MediaStore.Audio.Media.YEAR)
            val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH) else -1
            val pendingCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getColumnIndex(MediaStore.MediaColumns.IS_PENDING) else -1
            val trashedCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) c.getColumnIndex(MediaStore.MediaColumns.IS_TRASHED) else -1
            val genCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) c.getColumnIndex(MediaStore.MediaColumns.GENERATION_MODIFIED) else -1
            val albumArtistCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) c.getColumnIndex(MediaStore.Audio.AudioColumns.ALBUM_ARTIST) else -1
            val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) c.getColumnIndex(MediaStore.Audio.AudioColumns.GENRE) else -1
            val discCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) c.getColumnIndex(MediaStore.Audio.AudioColumns.DISC_NUMBER) else -1

            var count = 0
            while (c.moveToNext()) {
                currentCoroutineContext().ensureActive()
                if (pendingCol >= 0 && c.getInt(pendingCol) != 0) continue
                if (trashedCol >= 0 && c.getInt(trashedCol) != 0) continue

                val mediaId = if (idCol >= 0) c.getLong(idCol) else continue
                if (mediaId <= 0L) continue
                val contentUri = "$audioUri/$mediaId"

                val rawPath = if (dataCol >= 0) c.getString(dataCol) ?: "" else ""
                val displayName = (if (nameCol >= 0) c.getString(nameCol) else null)
                    ?.takeIf { it.isNotBlank() }
                    ?: rawPath.substringAfterLast('/').takeIf { it.isNotBlank() }
                    ?: "track_$mediaId"
                val mimeType = if (mimeCol >= 0) c.getString(mimeCol) else null

                val relPath = if (relPathCol >= 0) c.getString(relPathCol) ?: "" else ""
                val effectivePath = when {
                    rawPath.isNotBlank() -> rawPath
                    relPath.isNotBlank() -> "/storage/emulated/0/${relPath.trimEnd('/')}/$displayName"
                    else -> ""
                }

                // Do not filter out Cinencci-supported formats (FLAC, OPUS, WAV, OGG, AAC, M4A, MP3)
                if (!ScanPathNormalizer.isSupportedAudioCandidate(
                        filePathOrName = effectivePath.ifBlank { displayName },
                        mimeType = mimeType
                    )
                ) {
                    continue
                }

                val normPath = ScanPathNormalizer.normalizePathFast(effectivePath)
                aliveIds.add(mediaId)
                aliveUris.add(contentUri)

                val sizeBytes = if (sizeCol >= 0) c.getLong(sizeCol).coerceAtLeast(0L) else 0L
                val dateModSec = if (modCol >= 0) c.getLong(modCol).coerceAtLeast(0L) else 0L
                val lastModMs = if (dateModSec > 10_000_000_000L) dateModSec else dateModSec * 1000L
                val gen = if (genCol >= 0) c.getLong(genCol) else 0L
                if (gen > highestGen) highestGen = gen

                val rawTitle = if (titleCol >= 0) c.getString(titleCol)?.trim() else null
                val title = rawTitle?.takeIf { it.isNotBlank() }
                    ?: displayName.substringBeforeLast('.')
                        .ifBlank { "Unknown Track" }

                val rawArtist = if (artistCol >= 0) c.getString(artistCol)?.trim() else null
                val artist = rawArtist?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    ?: "Unknown Artist"

                val rawAlbum = if (albumCol >= 0) c.getString(albumCol)?.trim() else null
                val album = rawAlbum?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                    ?: "Unknown Album"

                val albumArtist = if (albumArtistCol >= 0) {
                    c.getString(albumArtistCol)?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                } else null

                val composer = if (composerCol >= 0) {
                    c.getString(composerCol)?.trim()?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                } else null

                val genre = if (genreCol >= 0) {
                    c.getString(genreCol)?.trim()?.takeIf {
                        it.isNotBlank() && !it.equals("unknown", ignoreCase = true) && !it.equals("<unknown>", ignoreCase = true)
                    }
                } else null

                val durationMs = if (durCol >= 0) c.getLong(durCol).coerceAtLeast(0L) else 0L
                val rawTrack = if (trackCol >= 0) c.getInt(trackCol) else 0
                val trackNum = when {
                    rawTrack >= 1000 -> (rawTrack % 1000).coerceAtLeast(1)
                    rawTrack > 0 -> rawTrack
                    else -> 1
                }
                val discNum = if (discCol >= 0) {
                    c.getInt(discCol).takeIf { it > 0 } ?: 1
                } else {
                    if (rawTrack >= 1000) (rawTrack / 1000).coerceAtLeast(1) else 1
                }
                val year = if (yearCol >= 0) c.getString(yearCol)?.trim()?.take(4)?.takeIf { it.isNotBlank() && it != "0" } else null
                val albumId = if (albumIdCol >= 0) c.getLong(albumIdCol).takeIf { it > 0L } else null

                val sigHash = ScanPathNormalizer.buildCandidateSignatureHash(
                    normalizedPath = normPath.ifBlank { contentUri },
                    mediaStoreId = mediaId,
                    sizeBytes = sizeBytes,
                    lastModifiedMs = lastModMs
                )

                candidates.add(
                    DiscoveredAudioCandidate(
                        uri = contentUri,
                        filePath = effectivePath,
                        displayName = displayName,
                        mediaStoreId = mediaId,
                        albumId = albumId,
                        sizeBytes = sizeBytes,
                        lastModifiedMs = lastModMs,
                        generationModified = if (gen > 0L) gen else null,
                        mimeType = mimeType,
                        title = title,
                        artist = artist,
                        album = album,
                        albumArtist = albumArtist,
                        composer = composer,
                        genre = genre,
                        trackNumber = trackNum,
                        discNumber = discNum,
                        year = year,
                        durationMs = durationMs,
                        isFromMediaStore = true,
                        normalizedPath = normPath,
                        signatureHash = sigHash
                    )
                )

                count++
                if (onDiscoveredProgress != null && (count % 80 == 0 || count == 1)) {
                    onDiscoveredProgress(count, displayName)
                }
            }
            if (onDiscoveredProgress != null && count > 0) {
                onDiscoveredProgress(count, candidates.lastOrNull()?.displayName ?: "MediaStore")
            }
        }

        return MediaStoreDiscoveryBatch(
            candidates = candidates,
            aliveMediaStoreIds = aliveIds,
            aliveContentUris = aliveUris,
            usedIncrementalDelta = false,
            currentVersion = currentVersion,
            highestGenerationSeen = highestGen
        )
    }

    companion object {
        private const val TAG = "MediaStoreDiscovery"
        private const val PREFS_NAME = "cinencci_scanner_checkpoint"
        private const val LEGACY_PREFS_NAME = "auris_scanner_checkpoint"
        private const val KEY_MS_VERSION = "ms_version"
        private const val KEY_MS_MAX_GEN = "ms_max_generation"
        private const val KEY_LAST_TRACK_COUNT = "last_track_count"
        private const val KEY_LAST_SCAN_MS = "last_scan_ms"
    }
}
