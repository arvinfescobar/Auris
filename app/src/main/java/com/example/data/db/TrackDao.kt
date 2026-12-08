package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.model.Track
import kotlinx.coroutines.flow.Flow

data class TrackIndexEntry(
    val id: Long,
    val uri: String,
    val filePath: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val fileSizeBytes: Long,
    val signatureHash: String,
    val mediaStoreId: Long?,
    val lastModifiedMs: Long,
    val metadataStatus: Int,
    val artworkStatus: Int,
    val artworkUri: String?
)

@Dao
interface TrackDao {

    @Query("SELECT * FROM tracks ORDER BY isHiRes DESC, title ASC")
    fun getAllTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE isHiRes = 1 ORDER BY sampleRate DESC, title ASC")
    fun getHiResTracks(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%' OR album LIKE '%' || :query || '%' ORDER BY title ASC")
    fun searchTracks(query: String): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE id = :id LIMIT 1")
    suspend fun getTrackById(id: Long): Track?

    @Query("SELECT * FROM tracks")
    suspend fun getAllTracksSnapshot(): List<Track>

    @Query(
        """
        SELECT id, uri, filePath, title, artist, album, durationMs, fileSizeBytes,
               signatureHash, mediaStoreId, lastModifiedMs, metadataStatus, artworkStatus, artworkUri
        FROM tracks
        """
    )
    suspend fun getTrackIndexEntries(): List<TrackIndexEntry>

    @Query("SELECT * FROM tracks WHERE metadataStatus = 0 ORDER BY id ASC LIMIT :limit")
    suspend fun getTracksPendingMetadata(limit: Int = 200): List<Track>

    @Query("SELECT * FROM tracks WHERE artworkStatus = 0 ORDER BY id ASC LIMIT :limit")
    suspend fun getTracksPendingArtwork(limit: Int = 200): List<Track>

    @Query("SELECT COUNT(*) FROM tracks WHERE metadataStatus = 0")
    suspend fun getPendingMetadataCount(): Int

    @Query("SELECT COUNT(*) FROM tracks WHERE artworkStatus = 0")
    suspend fun getPendingArtworkCount(): Int

    @Query("SELECT signatureHash FROM tracks")
    suspend fun getAllSignatureHashes(): List<String>

    @Query("SELECT uri FROM tracks")
    suspend fun getAllUris(): List<String>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTrack(track: Track): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(tracks: List<Track>): List<Long>

    @Update
    suspend fun updateTracks(tracks: List<Track>): Int

    @Transaction
    suspend fun upsertTracksChunked(inserts: List<Track>, updates: List<Track>, chunkSize: Int = 400): Int {
        var affected = 0
        if (inserts.isNotEmpty()) {
            for (chunk in inserts.chunked(chunkSize)) {
                val results = insertAll(chunk)
                affected += results.count { it > 0L }
            }
        }
        if (updates.isNotEmpty()) {
            for (chunk in updates.chunked(chunkSize)) {
                affected += updateTracks(chunk)
            }
        }
        return affected
    }

    @Transaction
    suspend fun updateTracksChunked(tracks: List<Track>, chunkSize: Int = 250): Int {
        if (tracks.isEmpty()) return 0
        var updated = 0
        for (chunk in tracks.chunked(chunkSize)) {
            updated += updateTracks(chunk)
        }
        return updated
    }

    @Query("DELETE FROM tracks WHERE id = :id")
    suspend fun deleteTrackById(id: Long)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteTracksByIdsBatch(ids: List<Long>): Int

    @Transaction
    suspend fun deleteTracksByIdsChunked(ids: List<Long>): Int {
        if (ids.isEmpty()) return 0
        var removed = 0
        for (chunk in ids.chunked(450)) {
            removed += deleteTracksByIdsBatch(chunk)
        }
        return removed
    }

    @Query("DELETE FROM tracks WHERE uri IN (:uris)")
    suspend fun deleteTracksByUrisBatch(uris: List<String>): Int

    @Transaction
    suspend fun deleteTracksByUris(uris: List<String>): Int {
        if (uris.isEmpty()) return 0
        var removed = 0
        for (chunk in uris.chunked(450)) {
            removed += deleteTracksByUrisBatch(chunk)
        }
        return removed
    }

    @Query("DELETE FROM tracks WHERE uri = :uri")
    suspend fun deleteTrackByUri(uri: String): Int

    @Query(
        """
        SELECT artworkUri FROM tracks
        WHERE LOWER(TRIM(album)) = LOWER(TRIM(:album))
          AND artworkUri IS NOT NULL
          AND artworkUri != ''
          AND artworkStatus = 1
          AND id != :excludeTrackId
        LIMIT 1
        """
    )
    suspend fun findSiblingAlbumArtworkUri(album: String, excludeTrackId: Long): String?

    @Query(
        """
        SELECT artworkUri FROM tracks
        WHERE filePath LIKE :folderPrefix || '%'
          AND artworkUri IS NOT NULL
          AND artworkUri != ''
          AND artworkStatus = 1
          AND id != :excludeTrackId
          AND (
            LOWER(TRIM(album)) = LOWER(TRIM(:album))
            OR LOWER(TRIM(album)) = 'unknown album'
            OR TRIM(album) = ''
          )
        LIMIT 1
        """
    )
    suspend fun findSiblingArtworkByFolderPrefix(folderPrefix: String, album: String, excludeTrackId: Long): String?

    @Query("UPDATE tracks SET lyricsRaw = :lyricsRaw WHERE id = :trackId")
    suspend fun updateTrackLyrics(trackId: Long, lyricsRaw: String)

    @Query("UPDATE tracks SET artworkUri = :artworkUri, artworkStatus = :artworkStatus WHERE id = :trackId")
    suspend fun updateTrackArtwork(trackId: Long, artworkUri: String?, artworkStatus: Int)

    @Query("SELECT * FROM tracks WHERE dynamicRangeStatus = 0 ORDER BY id ASC LIMIT :limit")
    suspend fun getTracksPendingDynamicRange(limit: Int = 24): List<Track>

    @Query(
        "UPDATE tracks SET dynamicRangeScore = :score, dynamicRangeSource = :source, dynamicRangeStatus = :status WHERE id = :trackId"
    )
    suspend fun updateTrackDynamicRange(trackId: Long, score: Int?, source: String, status: Int)

    @Query("SELECT COUNT(*) FROM tracks")
    suspend fun getCount(): Int

    @Query("DELETE FROM tracks")
    suspend fun clearAll()
}
