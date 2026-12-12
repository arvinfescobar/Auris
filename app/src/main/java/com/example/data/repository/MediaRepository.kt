package com.example.data.repository

import android.content.Context
import android.util.Log
import com.example.data.dao.TrackBookmarkDao
import com.example.data.db.PlaylistDao
import com.example.data.db.TrackDao
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrack
import com.example.data.model.Track
import com.example.data.model.TrackBookmark
import com.example.data.scanner.BackgroundEnrichmentEngine
import com.example.data.scanner.HybridLibraryScanner
import com.example.data.scanner.HybridScanProgress
import com.example.data.scanner.ScanBenchmarkReport
import com.example.data.scanner.ScanStage
import com.example.data.scanner.StageStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.withContext

typealias ScanResult = com.example.data.scanner.ScanResult

class MediaRepository(
    private val context: Context,
    private val trackDao: TrackDao,
    private val playlistDao: PlaylistDao,
    private val bookmarkDao: TrackBookmarkDao? = null,
    isPlaybackActive: () -> Boolean = { false }
) {

    private val hybridScanner = HybridLibraryScanner(
        context = context,
        trackDao = trackDao,
        isPlaybackActive = isPlaybackActive
    )

    val allTracks: Flow<List<Track>> = trackDao.getAllTracks()
    val hiResTracks: Flow<List<Track>> = trackDao.getHiResTracks()
    val allPlaylists = playlistDao.getAllPlaylists()

    fun getBookmarksForTrack(signatureHash: String): Flow<List<TrackBookmark>> {
        return bookmarkDao?.getBookmarksForTrack(signatureHash) ?: emptyFlow()
    }

    suspend fun saveBookmark(
        trackId: Long,
        signatureHash: String,
        name: String,
        timestampMs: Long,
        endTimestampMs: Long? = null
    ): Long =
        withContext(Dispatchers.IO) {
            bookmarkDao?.insertBookmark(
                TrackBookmark(
                    trackId = trackId,
                    signatureHash = signatureHash,
                    name = name,
                    timestampMs = timestampMs,
                    endTimestampMs = endTimestampMs?.takeIf { it > timestampMs }
                )
            ) ?: -1L
        }

    suspend fun updateBookmark(bookmark: TrackBookmark) = withContext(Dispatchers.IO) {
        bookmarkDao?.updateBookmark(bookmark)
    }

    suspend fun deleteBookmark(id: Long) = withContext(Dispatchers.IO) {
        bookmarkDao?.deleteBookmark(id)
    }

    suspend fun updateTrackLyrics(trackId: Long, lyricsRaw: String) = withContext(Dispatchers.IO) {
        trackDao.updateTrackLyrics(trackId, lyricsRaw)
    }

    suspend fun updateTrackArtwork(trackId: Long, artworkUri: String) = withContext(Dispatchers.IO) {
        trackDao.updateTrackArtwork(trackId, artworkUri, Track.ARTWORK_PROCESSED)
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
     * Purge all demo/test tracks from the database.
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
     * Stage A + Stage B fast discovery & bulk Room indexing.
     * Returns immediately once library records are committed so the user can browse/play right away.
     */
    suspend fun discoverAndIndexLibrary(
        customFolders: List<String>? = null,
        safTreeUris: List<String> = emptyList(),
        persistedSafTreeUrisForFullScan: List<String> = emptyList(),
        requireStoragePermissionCheck: Boolean = false,
        onHybridProgress: ((HybridScanProgress) -> Unit)? = null
    ): HybridLibraryScanner.DiscoveryIndexResult {
        return hybridScanner.runDiscoveryAndIndexing(
            customFolders = customFolders,
            safTreeUris = safTreeUris,
            persistedSafTreeUrisForFullScan = persistedSafTreeUrisForFullScan,
            requireStoragePermissionCheck = requireStoragePermissionCheck,
            onHybridProgress = onHybridProgress
        )
    }

    suspend fun importDocumentUris(
        documentUris: List<String>,
        onHybridProgress: ((HybridScanProgress) -> Unit)? = null
    ): HybridLibraryScanner.DiscoveryIndexResult {
        return hybridScanner.importDocumentUris(
            documentUris = documentUris,
            onHybridProgress = onHybridProgress
        )
    }

    /**
     * Stage C + Stage D asynchronous tag extraction & artwork thumbnail generation.
     */
    suspend fun runPendingEnrichment(
        initialProgress: HybridScanProgress = HybridScanProgress(
            isBackgroundEnriching = true,
            activeStage = ScanStage.METADATA,
            discoveryStatus = StageStatus.DONE,
            indexingStatus = StageStatus.DONE
        ),
        albumIdHintsByUri: Map<String, Long> = emptyMap(),
        onHybridProgress: (HybridScanProgress) -> Unit
    ): BackgroundEnrichmentEngine.EnrichmentTimings {
        return hybridScanner.runBackgroundEnrichment(
            initialProgress = initialProgress,
            albumIdHintsByUri = albumIdHintsByUri,
            onProgress = onHybridProgress
        )
    }

    suspend fun hasPendingEnrichment(): Boolean = withContext(Dispatchers.IO) {
        trackDao.getPendingMetadataCount() > 0 || trackDao.getPendingArtworkCount() > 0
    }

    suspend fun getTracksPendingDynamicRange(limit: Int = 24): List<Track> = withContext(Dispatchers.IO) {
        trackDao.getTracksPendingDynamicRange(limit)
    }

    suspend fun updateTrackDynamicRange(
        trackId: Long,
        score: Int?,
        source: com.example.data.model.DynamicRangeSource,
        status: Int
    ) = withContext(Dispatchers.IO) {
        trackDao.updateTrackDynamicRange(trackId, score, source.name, status)
    }

    /**
     * Complete 4-stage scan returning unified ScanResult (also includes stage timing benchmarks).
     */
    suspend fun scanMediaLibrary(
        customFolders: List<String>? = null,
        safTreeUris: List<String> = emptyList(),
        persistedSafTreeUrisForFullScan: List<String> = emptyList(),
        requireStoragePermissionCheck: Boolean = false,
        onProgress: ((scanned: Int, currentPath: String) -> Unit)? = null
    ): ScanResult = withContext(Dispatchers.IO) {
        val totalStartMs = System.currentTimeMillis()
        val discIdx = hybridScanner.runDiscoveryAndIndexing(
            customFolders = customFolders,
            safTreeUris = safTreeUris,
            persistedSafTreeUrisForFullScan = persistedSafTreeUrisForFullScan,
            requireStoragePermissionCheck = requireStoragePermissionCheck,
            onLegacyProgress = onProgress
        )
        if (discIdx.permissionMissing) {
            return@withContext ScanResult(
                totalDiscovered = 0,
                newAdded = 0,
                duplicatesSkipped = 0,
                ghostFilesPruned = 0,
                scanDurationMs = System.currentTimeMillis() - totalStartMs,
                alreadyIndexedSkipped = 0,
                updatedCount = 0,
                permissionMissing = true
            )
        }

        val timings = hybridScanner.runBackgroundEnrichment(
            initialProgress = HybridScanProgress(
                isBackgroundEnriching = true,
                activeStage = ScanStage.METADATA,
                discoveryStatus = StageStatus.DONE,
                discoveredCount = discIdx.discoveredCount,
                indexingStatus = StageStatus.DONE,
                indexedCount = discIdx.newAdded + discIdx.updatedCount + discIdx.ghostFilesPruned,
                indexingTotal = discIdx.newAdded + discIdx.updatedCount + discIdx.ghostFilesPruned
            ),
            albumIdHintsByUri = discIdx.albumIdHintsByUri,
            onProgress = { p ->
                onProgress?.invoke(p.discoveredCount, p.currentDetail)
            }
        )

        val totalWallMs = System.currentTimeMillis() - totalStartMs
        val remainingCount = (discIdx.newAdded - timings.duplicatesRemoved).coerceAtLeast(0)
        ScanResult(
            totalDiscovered = discIdx.discoveredCount,
            newAdded = remainingCount,
            duplicatesSkipped = discIdx.duplicatesSkipped + timings.duplicatesRemoved,
            ghostFilesPruned = discIdx.ghostFilesPruned,
            scanDurationMs = totalWallMs,
            alreadyIndexedSkipped = discIdx.alreadyIndexedSkipped,
            updatedCount = discIdx.updatedCount,
            permissionMissing = false,
            benchmark = ScanBenchmarkReport(
                discoveryMs = discIdx.discoveryMs,
                indexingMs = discIdx.indexingMs,
                metadataMs = timings.metadataMs,
                artworkMs = timings.artworkMs,
                totalWallMs = totalWallMs,
                usedIncrementalFastPath = discIdx.usedIncrementalFastPath,
                mediaStoreCandidates = discIdx.mediaStoreCandidates,
                filesystemCandidates = discIdx.filesystemCandidates
            )
        )
    }

    suspend fun clearAndResetLibrary() = withContext(Dispatchers.IO) {
        trackDao.clearAll()
        playlistDao.clearAllPlaylists()
    }
}
