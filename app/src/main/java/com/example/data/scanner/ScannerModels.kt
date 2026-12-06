package com.example.data.scanner

import com.example.data.db.TrackIndexEntry
import com.example.data.model.Track

enum class ScanStage {
    IDLE,
    DISCOVERY,
    INDEXING,
    METADATA,
    ARTWORK,
    COMPLETED,
    CANCELLED,
    ERROR
}

enum class StageStatus {
    PENDING,
    RUNNING,
    DONE,
    SKIPPED,
    ERROR
}

data class HybridScanProgress(
    val isScanning: Boolean = false,
    val isBackgroundEnriching: Boolean = false,
    val isFullyComplete: Boolean = false,
    val activeStage: ScanStage = ScanStage.IDLE,
    val discoveryStatus: StageStatus = StageStatus.PENDING,
    val discoveredCount: Int = 0,
    val currentDetail: String = "",
    val indexingStatus: StageStatus = StageStatus.PENDING,
    val indexedCount: Int = 0,
    val indexingTotal: Int = 0,
    val metadataStatus: StageStatus = StageStatus.PENDING,
    val metadataProcessed: Int = 0,
    val metadataTotal: Int = 0,
    val artworkStatus: StageStatus = StageStatus.PENDING,
    val artworkProcessed: Int = 0,
    val artworkTotal: Int = 0,
    val errorMessage: String? = null
)

data class DiscoveredAudioCandidate(
    val uri: String,
    val filePath: String,
    val displayName: String,
    val mediaStoreId: Long?,
    val albumId: Long?,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val generationModified: Long?,
    val mimeType: String?,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String?,
    val composer: String?,
    val genre: String?,
    val trackNumber: Int,
    val discNumber: Int,
    val year: String?,
    val durationMs: Long,
    val isFromMediaStore: Boolean,
    val normalizedPath: String,
    val signatureHash: String
)

data class MediaStoreDiscoveryBatch(
    val candidates: List<DiscoveredAudioCandidate>,
    val aliveMediaStoreIds: Set<Long>,
    val aliveContentUris: Set<String>,
    val usedIncrementalDelta: Boolean,
    val currentVersion: String?,
    val highestGenerationSeen: Long
)

data class ScanBenchmarkReport(
    val discoveryMs: Long = 0L,
    val indexingMs: Long = 0L,
    val metadataMs: Long = 0L,
    val artworkMs: Long = 0L,
    val totalWallMs: Long = 0L,
    val usedIncrementalFastPath: Boolean = false,
    val mediaStoreCandidates: Int = 0,
    val filesystemCandidates: Int = 0
)

data class ScanResult(
    val totalDiscovered: Int,
    val newAdded: Int,
    val duplicatesSkipped: Int,
    val ghostFilesPruned: Int,
    val scanDurationMs: Long,
    val alreadyIndexedSkipped: Int = 0,
    val updatedCount: Int = 0,
    val permissionMissing: Boolean = false,
    val benchmark: ScanBenchmarkReport? = null
)

internal data class ReconciliationPlan(
    val tracksToInsert: List<Track>,
    val tracksToUpdate: List<Track>,
    val urisToDelete: List<String>,
    val newCount: Int,
    val updatedCount: Int,
    val alreadyIndexedCount: Int,
    val duplicateCount: Int,
    val matchedExistingEntries: Map<String, TrackIndexEntry>
)
