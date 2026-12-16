package com.example.data.scanner

import android.content.Context
import android.net.Uri
import com.example.data.db.TrackDao
import com.example.data.db.TrackIndexEntry
import com.example.data.model.AudioFormatType
import com.example.data.model.Track
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Orchestrates Cinencci's 4-Stage High-Performance Hybrid Music Library Scanner:
 *   Stage A — MediaStore-first + complementary filesystem/SAF discovery (zero file tag I/O)
 *   Stage B — Chunked bulk Room indexing (library immediately usable)
 *   Stage C — Bounded concurrent metadata tag extraction
 *   Stage D — Bounded concurrent downsampled artwork thumbnail generation
 */
class HybridLibraryScanner(
    private val context: Context,
    private val trackDao: TrackDao,
    private val isPlaybackActive: () -> Boolean = { false }
) {
    private val mediaStoreSource = MediaStoreDiscoverySource(context)
    private val filesystemSource = FilesystemDiscoverySource(context)
    private val enrichmentEngine = BackgroundEnrichmentEngine(context, trackDao, isPlaybackActive)

    data class DiscoveryIndexResult(
        val discoveredCount: Int,
        val newAdded: Int,
        val updatedCount: Int,
        val alreadyIndexedSkipped: Int,
        val duplicatesSkipped: Int,
        val ghostFilesPruned: Int,
        val discoveryMs: Long,
        val indexingMs: Long,
        val usedIncrementalFastPath: Boolean,
        val mediaStoreCandidates: Int,
        val filesystemCandidates: Int,
        val permissionMissing: Boolean,
        val albumIdHintsByUri: Map<String, Long>
    )

    suspend fun runDiscoveryAndIndexing(
        customFolders: List<String>? = null,
        safTreeUris: List<String> = emptyList(),
        persistedSafTreeUrisForFullScan: List<String> = emptyList(),
        requireStoragePermissionCheck: Boolean = false,
        onLegacyProgress: ((scanned: Int, currentPath: String) -> Unit)? = null,
        onHybridProgress: ((HybridScanProgress) -> Unit)? = null
    ): DiscoveryIndexResult = withContext(Dispatchers.IO) {
        val discoveryStartMs = System.currentTimeMillis()
        val isScopedFolderScan = !customFolders.isNullOrEmpty() || safTreeUris.isNotEmpty()

        // Guard against missing/revoked storage permissions before scanning Full Storage
        if (!isScopedFolderScan && requireStoragePermissionCheck && !ScanPathNormalizer.hasAudioStoragePermission(context)) {
            onHybridProgress?.invoke(
                HybridScanProgress(
                    isScanning = false,
                    activeStage = ScanStage.ERROR,
                    discoveryStatus = StageStatus.ERROR,
                    errorMessage = "Audio storage permission not granted"
                )
            )
            return@withContext DiscoveryIndexResult(
                discoveredCount = 0,
                newAdded = 0,
                updatedCount = 0,
                alreadyIndexedSkipped = 0,
                duplicatesSkipped = 0,
                ghostFilesPruned = 0,
                discoveryMs = System.currentTimeMillis() - discoveryStartMs,
                indexingMs = 0L,
                usedIncrementalFastPath = false,
                mediaStoreCandidates = 0,
                filesystemCandidates = 0,
                permissionMissing = true,
                albumIdHintsByUri = emptyMap()
            )
        }

        var progress = HybridScanProgress(
            isScanning = true,
            activeStage = ScanStage.DISCOVERY,
            discoveryStatus = StageStatus.RUNNING,
            discoveredCount = 0,
            currentDetail = if (isScopedFolderScan) "Scanning selected folder(s)..." else "Querying MediaStore audio index..."
        )
        onHybridProgress?.invoke(progress)

        // Load lightweight persistent index snapshot (omits heavy lyrics blobs)
        val dbEntries = trackDao.getTrackIndexEntries()
        val existingByUri = HashMap<String, TrackIndexEntry>(dbEntries.size * 2)
        val existingByNormPath = HashMap<String, TrackIndexEntry>(dbEntries.size * 2)
        val existingByMediaStoreId = HashMap<Long, TrackIndexEntry>(dbEntries.size * 2)
        val existingHashes = HashSet<String>(dbEntries.size * 2)
        val existingMeaningfulMetaSigs = HashSet<String>(dbEntries.size * 2)
        val demoUris = ArrayList<String>()

        for (entry in dbEntries) {
            if (entry.uri.startsWith("demo://")) {
                demoUris.add(entry.uri)
                continue
            }
            existingByUri[entry.uri] = entry
            existingHashes.add(entry.signatureHash)
            entry.mediaStoreId?.let { existingByMediaStoreId[it] = entry }

            val normFile = ScanPathNormalizer.normalizePathFast(entry.filePath)
            if (normFile.isNotEmpty()) existingByNormPath[normFile] = entry
            if (entry.uri.startsWith("file://")) {
                val normUriPath = ScanPathNormalizer.normalizePathFast(entry.uri)
                if (normUriPath.isNotEmpty()) existingByNormPath[normUriPath] = entry
            }
            if (entry.metadataStatus == Track.METADATA_EXTRACTED &&
                ScanPathNormalizer.isMeaningfulMetadataForDedup(
                    entry.title, entry.artist, entry.album, entry.durationMs
                )
            ) {
                existingMeaningfulMetaSigs.add(
                    ScanPathNormalizer.buildMetadataSignature(
                        entry.title, entry.artist, entry.album, entry.durationMs
                    )
                )
            }
        }

        val knownMediaStoreIds = existingByMediaStoreId.keys

        // ---- STAGE A1: MediaStore Discovery ----
        val localCustomFolders = customFolders.orEmpty().filter { !it.startsWith("content://") }
        val msBatch = if (!isScopedFolderScan) {
            mediaStoreSource.discoverFullLibrary(
                hasExistingIndex = dbEntries.isNotEmpty(),
                knownMediaStoreIds = knownMediaStoreIds,
                onDiscoveredProgress = { count, label ->
                    progress = progress.copy(discoveredCount = count, currentDetail = label)
                    onHybridProgress?.invoke(progress)
                    onLegacyProgress?.invoke(count, label)
                }
            )
        } else if (localCustomFolders.isNotEmpty()) {
            mediaStoreSource.discoverScopedFolders(
                folderPaths = localCustomFolders,
                onDiscoveredProgress = { count, label ->
                    progress = progress.copy(discoveredCount = count, currentDetail = label)
                    onHybridProgress?.invoke(progress)
                    onLegacyProgress?.invoke(count, label)
                }
            )
        } else {
            MediaStoreDiscoveryBatch(
                candidates = emptyList(),
                aliveMediaStoreIds = emptySet(),
                aliveContentUris = emptySet(),
                usedIncrementalDelta = false,
                currentVersion = mediaStoreSource.getCurrentMediaStoreVersion(),
                highestGenerationSeen = mediaStoreSource.getSavedMaxGeneration()
            )
        }

        // Track normalized paths covered by MediaStore so filesystem scan never duplicates them
        val coveredNormPaths = HashSet<String>(msBatch.candidates.size + dbEntries.size)
        for (c in msBatch.candidates) {
            if (c.normalizedPath.isNotEmpty()) coveredNormPaths.add(c.normalizedPath)
        }
        // When MediaStore used its incremental delta fast path, already-alive MediaStore rows stay covered
        if (msBatch.usedIncrementalDelta) {
            for ((normPath, entry) in existingByNormPath) {
                val msId = entry.mediaStoreId
                if (msId != null && msBatch.aliveMediaStoreIds.contains(msId)) {
                    coveredNormPaths.add(normPath)
                }
            }
        }

        // ---- STAGE A2: Complementary Filesystem / SAF Discovery ----
        val fsCandidates = if (isScopedFolderScan) {
            filesystemSource.discoverSelectedLocations(
                localFolderPaths = localCustomFolders,
                safTreeUris = safTreeUris,
                alreadyCoveredNormalizedPaths = coveredNormPaths,
                onDiscoveredProgress = { added, label ->
                    val totalNow = msBatch.candidates.size + added
                    progress = progress.copy(discoveredCount = totalNow, currentDetail = label)
                    onHybridProgress?.invoke(progress)
                    onLegacyProgress?.invoke(totalNow, label)
                }
            )
        } else {
            val compFs = filesystemSource.discoverComplementaryUnindexed(
                alreadyCoveredNormalizedPaths = coveredNormPaths,
                onDiscoveredProgress = { added, label ->
                    val totalNow = msBatch.candidates.size + added
                    progress = progress.copy(discoveredCount = totalNow, currentDetail = label)
                    onHybridProgress?.invoke(progress)
                    onLegacyProgress?.invoke(totalNow, label)
                }
            )
            if (persistedSafTreeUrisForFullScan.isNotEmpty()) {
                for (c in compFs) {
                    if (c.normalizedPath.isNotEmpty()) coveredNormPaths.add(c.normalizedPath)
                }
                val safExtra = filesystemSource.discoverSelectedLocations(
                    localFolderPaths = emptyList(),
                    safTreeUris = persistedSafTreeUrisForFullScan,
                    alreadyCoveredNormalizedPaths = coveredNormPaths,
                    onDiscoveredProgress = { added, label ->
                        val totalNow = msBatch.candidates.size + compFs.size + added
                        progress = progress.copy(discoveredCount = totalNow, currentDetail = label)
                        onHybridProgress?.invoke(progress)
                        onLegacyProgress?.invoke(totalNow, label)
                    }
                )
                compFs + safExtra
            } else {
                compFs
            }
        }

        val allCandidates = ArrayList<DiscoveredAudioCandidate>(msBatch.candidates.size + fsCandidates.size)
        allCandidates.addAll(msBatch.candidates)
        allCandidates.addAll(fsCandidates)

        val discoveryDurationMs = System.currentTimeMillis() - discoveryStartMs

        // ---- Reconcile Incremental Plan ----
        val plan = reconcileCandidates(
            candidates = allCandidates,
            dbEntries = dbEntries,
            existingByUri = existingByUri,
            existingByNormPath = existingByNormPath,
            existingByMediaStoreId = existingByMediaStoreId,
            existingHashes = existingHashes,
            existingMeaningfulMetaSigs = existingMeaningfulMetaSigs,
            demoUris = demoUris,
            isScopedFolderScan = isScopedFolderScan,
            scopedFolders = localCustomFolders,
            scopedSafUris = safTreeUris,
            msBatch = msBatch
        )

        val totalDiscoveredReported = if (msBatch.usedIncrementalDelta && !isScopedFolderScan) {
            maxOf(allCandidates.size, msBatch.aliveMediaStoreIds.size + fsCandidates.size)
        } else {
            allCandidates.size
        }

        // ---- STAGE B: Bulk Database Indexing ----
        val indexStartMs = System.currentTimeMillis()
        val totalIndexOps = plan.tracksToInsert.size + plan.tracksToUpdate.size + plan.urisToDelete.size
        progress = progress.copy(
            activeStage = ScanStage.INDEXING,
            discoveryStatus = StageStatus.DONE,
            discoveredCount = totalDiscoveredReported,
            indexingStatus = StageStatus.RUNNING,
            indexedCount = 0,
            indexingTotal = totalIndexOps,
            currentDetail = if (totalIndexOps > 0) "Writing library index..." else "Library index up to date"
        )
        onHybridProgress?.invoke(progress)

        if (plan.tracksToInsert.isNotEmpty() || plan.tracksToUpdate.isNotEmpty()) {
            trackDao.upsertTracksChunked(
                inserts = plan.tracksToInsert,
                updates = plan.tracksToUpdate,
                chunkSize = 400
            )
        }
        if (plan.urisToDelete.isNotEmpty()) {
            trackDao.deleteTracksByUris(plan.urisToDelete)
        }

        val indexingDurationMs = System.currentTimeMillis() - indexStartMs

        if (!isScopedFolderScan) {
            val totalDbAfter = (dbEntries.size - demoUris.size - plan.urisToDelete.size + plan.newCount).coerceAtLeast(0)
            mediaStoreSource.saveCheckpoint(
                version = msBatch.currentVersion,
                maxGeneration = maxOf(msBatch.highestGenerationSeen, mediaStoreSource.getSavedMaxGeneration()),
                trackCount = totalDbAfter
            )
        }

        val albumIdHints = HashMap<String, Long>()
        for (c in msBatch.candidates) {
            if (c.albumId != null && c.albumId > 0L) {
                albumIdHints[c.uri] = c.albumId
            }
        }

        progress = progress.copy(
            indexingStatus = StageStatus.DONE,
            indexedCount = totalIndexOps,
            indexingTotal = totalIndexOps
        )
        onHybridProgress?.invoke(progress)

        DiscoveryIndexResult(
            discoveredCount = totalDiscoveredReported,
            newAdded = plan.newCount,
            updatedCount = plan.updatedCount,
            alreadyIndexedSkipped = plan.alreadyIndexedCount,
            duplicatesSkipped = plan.duplicateCount,
            ghostFilesPruned = plan.urisToDelete.size,
            discoveryMs = discoveryDurationMs,
            indexingMs = indexingDurationMs,
            usedIncrementalFastPath = msBatch.usedIncrementalDelta,
            mediaStoreCandidates = msBatch.candidates.size,
            filesystemCandidates = fsCandidates.size,
            permissionMissing = false,
            albumIdHintsByUri = albumIdHints
        )
    }

    suspend fun importDocumentUris(
        documentUris: List<String>,
        onHybridProgress: ((HybridScanProgress) -> Unit)? = null
    ): DiscoveryIndexResult = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val picked = filesystemSource.buildCandidatesFromDocumentUris(documentUris)
        val dbEntries = trackDao.getTrackIndexEntries()
        val existingByUri = HashMap<String, TrackIndexEntry>(dbEntries.size * 2)
        val existingByNormPath = HashMap<String, TrackIndexEntry>(dbEntries.size * 2)
        val existingByMediaStoreId = HashMap<Long, TrackIndexEntry>(dbEntries.size * 2)
        val existingHashes = HashSet<String>(dbEntries.size * 2)
        val existingMeaningfulMetaSigs = HashSet<String>(dbEntries.size * 2)

        for (entry in dbEntries) {
            if (entry.uri.startsWith("demo://")) continue
            existingByUri[entry.uri] = entry
            existingHashes.add(entry.signatureHash)
            entry.mediaStoreId?.let { existingByMediaStoreId[it] = entry }
            val normFile = ScanPathNormalizer.normalizePathFast(entry.filePath)
            if (normFile.isNotEmpty()) existingByNormPath[normFile] = entry
            if (entry.metadataStatus == Track.METADATA_EXTRACTED &&
                ScanPathNormalizer.isMeaningfulMetadataForDedup(entry.title, entry.artist, entry.album, entry.durationMs)
            ) {
                existingMeaningfulMetaSigs.add(
                    ScanPathNormalizer.buildMetadataSignature(entry.title, entry.artist, entry.album, entry.durationMs)
                )
            }
        }

        val inserts = ArrayList<Track>()
        var dupCount = 0
        var existingCount = 0
        for (cand in picked) {
            currentCoroutineContext().ensureActive()
            val already = existingByUri[cand.uri]
                ?: cand.normalizedPath.takeIf { it.isNotEmpty() }?.let { existingByNormPath[it] }
            if (already != null) {
                existingCount++
                continue
            }
            if (!existingHashes.add(cand.signatureHash)) {
                dupCount++
                continue
            }
            val formatType = AudioFormatType.fromFileName(cand.filePath.ifBlank { cand.displayName })
            val estSampleRate = when (formatType) {
                AudioFormatType.DSF, AudioFormatType.DFF -> 2822400
                AudioFormatType.FLAC, AudioFormatType.WAV, AudioFormatType.AIFF, AudioFormatType.ALAC -> 48000
                else -> 44100
            }
            val estBitDepth = formatType.defaultBitDepth
            val estHiRes = estBitDepth >= 24 || formatType == AudioFormatType.DSF || formatType == AudioFormatType.DFF
            inserts.add(
                Track(
                    uri = cand.uri,
                    filePath = cand.filePath.ifBlank { cand.uri },
                    title = cand.title,
                    artist = cand.artist,
                    album = cand.album,
                    albumArtist = cand.albumArtist,
                    durationMs = 1000L,
                    sampleRate = estSampleRate,
                    bitDepth = estBitDepth,
                    channels = 2,
                    bitrateKbps = if (formatType == AudioFormatType.DSF || formatType == AudioFormatType.DFF) 5644 else if (estHiRes) 4608 else 1411,
                    format = formatType.displayName,
                    fileSizeBytes = cand.sizeBytes,
                    signatureHash = cand.signatureHash,
                    dynamicRangeScore = null,
                    dynamicRangeSource = com.example.data.model.DynamicRangeSource.UNAVAILABLE.name,
                    dynamicRangeStatus = Track.DR_PENDING,
                    artworkDrawable = null,
                    artworkUri = null,
                    isHiRes = estHiRes,
                    trackNumber = cand.trackNumber,
                    discNumber = cand.discNumber,
                    year = cand.year,
                    genre = cand.genre,
                    lyricsRaw = null,
                    composer = cand.composer,
                    mediaStoreId = null,
                    lastModifiedMs = cand.lastModifiedMs,
                    metadataStatus = Track.METADATA_PENDING,
                    artworkStatus = Track.ARTWORK_PENDING
                )
            )
        }
        val idxStart = System.currentTimeMillis()
        if (inserts.isNotEmpty()) {
            trackDao.upsertTracksChunked(inserts = inserts, updates = emptyList(), chunkSize = 400)
        }
        val idxMs = System.currentTimeMillis() - idxStart
        onHybridProgress?.invoke(
            HybridScanProgress(
                isScanning = false,
                isBackgroundEnriching = true,
                activeStage = ScanStage.METADATA,
                discoveryStatus = StageStatus.DONE,
                discoveredCount = picked.size,
                indexingStatus = StageStatus.DONE,
                indexedCount = inserts.size,
                indexingTotal = inserts.size,
                currentDetail = "Imported ${inserts.size} audio file(s)"
            )
        )
        DiscoveryIndexResult(
            discoveredCount = picked.size,
            newAdded = inserts.size,
            updatedCount = 0,
            alreadyIndexedSkipped = existingCount,
            duplicatesSkipped = dupCount,
            ghostFilesPruned = 0,
            discoveryMs = idxStart - startMs,
            indexingMs = idxMs,
            usedIncrementalFastPath = false,
            mediaStoreCandidates = 0,
            filesystemCandidates = picked.size,
            permissionMissing = false,
            albumIdHintsByUri = emptyMap()
        )
    }

    suspend fun runBackgroundEnrichment(
        initialProgress: HybridScanProgress,
        albumIdHintsByUri: Map<String, Long> = emptyMap(),
        onProgress: (HybridScanProgress) -> Unit
    ): BackgroundEnrichmentEngine.EnrichmentTimings = withContext(Dispatchers.IO) {
        try {
            enrichmentEngine.runStagesCAndD(
                initialProgress = initialProgress.copy(
                    isScanning = false,
                    isBackgroundEnriching = true,
                    isFullyComplete = false
                ),
                onProgress = onProgress,
                albumIdHintsByUri = albumIdHintsByUri
            )
        } catch (ce: CancellationException) {
            onProgress(
                initialProgress.copy(
                    isScanning = false,
                    isBackgroundEnriching = false,
                    isFullyComplete = false,
                    activeStage = ScanStage.CANCELLED,
                    currentDetail = "Paused — will resume remaining tags/artwork"
                )
            )
            throw ce
        }
    }

    private suspend fun reconcileCandidates(
        candidates: List<DiscoveredAudioCandidate>,
        dbEntries: List<TrackIndexEntry>,
        existingByUri: Map<String, TrackIndexEntry>,
        existingByNormPath: Map<String, TrackIndexEntry>,
        existingByMediaStoreId: Map<Long, TrackIndexEntry>,
        existingHashes: MutableSet<String>,
        existingMeaningfulMetaSigs: MutableSet<String>,
        demoUris: List<String>,
        isScopedFolderScan: Boolean,
        scopedFolders: List<String>,
        scopedSafUris: List<String>,
        msBatch: MediaStoreDiscoveryBatch
    ): ReconciliationPlan {
        val inserts = ArrayList<Track>()
        val updates = ArrayList<Track>()
        val seenNormPathsInPass = HashSet<String>(candidates.size * 2)
        val seenUrisInPass = HashSet<String>(candidates.size * 2)
        val matchedEntries = HashMap<String, TrackIndexEntry>()

        // Cache existing Track objects only when we need to modify an existing track (rare!)
        var fullExistingById: Map<Long, Track>? = null
        suspend fun loadExistingTrack(id: Long): Track? {
            if (fullExistingById == null) {
                fullExistingById = trackDao.getAllTracksSnapshot().associateBy { it.id }
            }
            return fullExistingById?.get(id)
        }

        var newCount = 0
        var updatedCount = 0
        var alreadyIndexedCount = 0
        var duplicateCount = 0

        // Count unchanged tracks skipped silently when incremental delta mode only returned changed MediaStore items
        if (msBatch.usedIncrementalDelta && !isScopedFolderScan) {
            val deltaIds = msBatch.candidates.mapNotNull { it.mediaStoreId }.toSet()
            for (entry in dbEntries) {
                val msId = entry.mediaStoreId
                if (msId != null && msBatch.aliveMediaStoreIds.contains(msId) && !deltaIds.contains(msId)) {
                    seenUrisInPass.add(entry.uri)
                    val norm = ScanPathNormalizer.normalizePathFast(entry.filePath)
                    if (norm.isNotEmpty()) seenNormPathsInPass.add(norm)
                    alreadyIndexedCount++
                }
            }
        }

        for (cand in candidates) {
            currentCoroutineContext().ensureActive()

            // Find matching existing index entry by multi-signal identity
            val existing = existingByUri[cand.uri]
                ?: cand.mediaStoreId?.let { existingByMediaStoreId[it] }
                ?: cand.normalizedPath.takeIf { it.isNotEmpty() }?.let { existingByNormPath[it] }

            if (existing != null) {
                seenUrisInPass.add(existing.uri)
                seenUrisInPass.add(cand.uri)
                if (cand.normalizedPath.isNotEmpty()) seenNormPathsInPass.add(cand.normalizedPath)
                matchedEntries[existing.uri] = existing

                val sizeChanged = cand.sizeBytes > 0L && existing.fileSizeBytes > 0L && cand.sizeBytes != existing.fileSizeBytes
                val mtimeChanged = cand.lastModifiedMs > 0L && existing.lastModifiedMs > 0L && cand.lastModifiedMs != existing.lastModifiedMs
                val backfilledIdentity = (existing.mediaStoreId == null && cand.mediaStoreId != null) ||
                    (existing.lastModifiedMs == 0L && cand.lastModifiedMs > 0L)

                if (sizeChanged || mtimeChanged) {
                    val fullTrack = loadExistingTrack(existing.id)
                    if (fullTrack != null) {
                        updates.add(
                            fullTrack.copy(
                                uri = cand.uri,
                                filePath = cand.filePath.ifBlank { fullTrack.filePath },
                                fileSizeBytes = if (cand.sizeBytes > 0L) cand.sizeBytes else fullTrack.fileSizeBytes,
                                mediaStoreId = cand.mediaStoreId ?: fullTrack.mediaStoreId,
                                lastModifiedMs = cand.lastModifiedMs,
                                metadataStatus = Track.METADATA_PENDING,
                                artworkStatus = Track.ARTWORK_PENDING
                            )
                        )
                        updatedCount++
                    } else {
                        alreadyIndexedCount++
                    }
                } else if (backfilledIdentity) {
                    val fullTrack = loadExistingTrack(existing.id)
                    if (fullTrack != null) {
                        updates.add(
                            fullTrack.copy(
                                mediaStoreId = cand.mediaStoreId ?: fullTrack.mediaStoreId,
                                lastModifiedMs = if (cand.lastModifiedMs > 0L) cand.lastModifiedMs else fullTrack.lastModifiedMs
                            )
                        )
                    }
                    alreadyIndexedCount++
                } else {
                    alreadyIndexedCount++
                }
                continue
            }

            // Deduplicate identical physical files discovered across overlapping roots in the same scan pass
            if ((cand.normalizedPath.isNotEmpty() && !seenNormPathsInPass.add(cand.normalizedPath)) ||
                !seenUrisInPass.add(cand.uri) ||
                existingHashes.contains(cand.signatureHash)
            ) {
                duplicateCount++
                continue
            }

            // Metadata duplicate guard for meaningful pre-indexed MediaStore records
            if (ScanPathNormalizer.isMeaningfulMetadataForDedup(
                    cand.title, cand.artist, cand.album, cand.durationMs
                )
            ) {
                val metaSig = ScanPathNormalizer.buildMetadataSignature(
                    cand.title, cand.artist, cand.album, cand.durationMs
                )
                if (!existingMeaningfulMetaSigs.add(metaSig)) {
                    duplicateCount++
                    continue
                }
            }

            existingHashes.add(cand.signatureHash)
            val formatType = AudioFormatType.fromFileName(cand.filePath.ifBlank { cand.displayName })
            val estSampleRate = when (formatType) {
                AudioFormatType.DSF, AudioFormatType.DFF -> 2822400
                AudioFormatType.FLAC, AudioFormatType.WAV, AudioFormatType.AIFF, AudioFormatType.ALAC -> 48000
                else -> 44100
            }
            val estBitDepth = formatType.defaultBitDepth
            val estHiRes = estBitDepth >= 24 || formatType == AudioFormatType.DSF || formatType == AudioFormatType.DFF

            inserts.add(
                Track(
                    uri = cand.uri,
                    filePath = cand.filePath.ifBlank { cand.uri },
                    title = cand.title,
                    artist = cand.artist,
                    album = cand.album,
                    albumArtist = cand.albumArtist,
                    durationMs = cand.durationMs.coerceAtLeast(1000L),
                    sampleRate = estSampleRate,
                    bitDepth = estBitDepth,
                    channels = 2,
                    bitrateKbps = if (estHiRes) 4608 else 1411,
                    format = formatType.displayName,
                    fileSizeBytes = cand.sizeBytes,
                    signatureHash = cand.signatureHash,
                    dynamicRangeScore = null,
                    dynamicRangeSource = com.example.data.model.DynamicRangeSource.UNAVAILABLE.name,
                    dynamicRangeStatus = Track.DR_PENDING,
                    artworkDrawable = null,
                    artworkUri = null,
                    isHiRes = estHiRes,
                    trackNumber = cand.trackNumber,
                    discNumber = cand.discNumber,
                    year = cand.year,
                    genre = cand.genre,
                    lyricsRaw = null,
                    composer = cand.composer,
                    mediaStoreId = cand.mediaStoreId,
                    lastModifiedMs = cand.lastModifiedMs,
                    metadataStatus = Track.METADATA_PENDING,
                    artworkStatus = Track.ARTWORK_PENDING
                )
            )
            newCount++
        }

        // ---- Safe Ghost Pruning (DB records ONLY — NEVER deletes physical files!) ----
        val urisToDelete = ArrayList<String>(demoUris)
        val normScopedFolders = scopedFolders.map { ScanPathNormalizer.normalizePathFast(it) }
        val hasExistingNonDemoTracks = dbEntries.any { !it.uri.startsWith("demo://") }
        val anomalousEmptyFullScan = !isScopedFolderScan &&
            hasExistingNonDemoTracks &&
            candidates.isEmpty() &&
            msBatch.aliveMediaStoreIds.isEmpty()

        for (entry in dbEntries) {
            if (anomalousEmptyFullScan) break
            if (entry.uri.startsWith("demo://")) continue
            if (seenUrisInPass.contains(entry.uri)) continue
            if (entry.mediaStoreId != null && msBatch.aliveMediaStoreIds.contains(entry.mediaStoreId)) continue
            if (msBatch.aliveContentUris.contains(entry.uri)) continue

            val normPath = ScanPathNormalizer.normalizePathFast(entry.filePath)
            if (normPath.isNotEmpty() && seenNormPathsInPass.contains(normPath)) continue

            // Storage disconnection guard: never delete tracks belonging to an unmounted SD card
            if (entry.filePath.isNotBlank() &&
                !entry.filePath.startsWith("content://") &&
                !ScanPathNormalizer.isStorageVolumeAvailable(entry.filePath)
            ) {
                continue
            }

            if (isScopedFolderScan) {
                // In scoped folder scans, only prune DB entries that belong inside the scanned folder(s)/SAF tree
                val inScopedLocal = normPath.isNotEmpty() && normScopedFolders.any { f ->
                    normPath == f || normPath.startsWith("$f/")
                }
                val inScopedSaf = scopedSafUris.any { tree ->
                    entry.uri.startsWith(tree)
                }
                if (inScopedLocal) {
                    val cleanPath = if (entry.filePath.startsWith("file://")) entry.filePath.removePrefix("file://") else entry.filePath
                    if (!File(cleanPath).exists()) {
                        urisToDelete.add(entry.uri)
                    }
                } else if (inScopedSaf) {
                    val readable = try {
                        context.contentResolver.openAssetFileDescriptor(Uri.parse(entry.uri), "r")?.use { true } ?: false
                    } catch (_: Exception) {
                        false
                    }
                    if (!readable) {
                        urisToDelete.add(entry.uri)
                    }
                }
            } else {
                // Full Storage scan: prune missing files (while protecting tracks on disconnected volumes above)
                if (entry.uri.startsWith("content://")) {
                    // Check local path fallback if known, else verify URI accessibility
                    val cleanPath = entry.filePath.takeIf { it.isNotBlank() && !it.startsWith("content://") }
                    val stillExistsOnDisk = cleanPath != null && File(cleanPath).exists()
                    if (!stillExistsOnDisk) {
                        val uriReadable = try {
                            context.contentResolver.openAssetFileDescriptor(Uri.parse(entry.uri), "r")?.use { true } ?: false
                        } catch (_: Exception) {
                            false
                        }
                        if (!uriReadable) {
                            urisToDelete.add(entry.uri)
                        }
                    }
                } else {
                    val cleanPath = if (entry.filePath.startsWith("file://")) entry.filePath.removePrefix("file://") else entry.filePath
                    if (!File(cleanPath).exists()) {
                        urisToDelete.add(entry.uri)
                    }
                }
            }
        }

        return ReconciliationPlan(
            tracksToInsert = inserts,
            tracksToUpdate = updates,
            urisToDelete = urisToDelete.distinct(),
            newCount = newCount,
            updatedCount = updatedCount,
            alreadyIndexedCount = alreadyIndexedCount,
            duplicateCount = duplicateCount,
            matchedExistingEntries = matchedEntries
        )
    }
}
