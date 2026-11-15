package com.example.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.example.data.model.TrackBookmark
import kotlinx.coroutines.flow.Flow

@Dao
interface TrackBookmarkDao {

    @Query("SELECT * FROM track_bookmarks WHERE signatureHash = :signatureHash ORDER BY timestampMs ASC")
    fun getBookmarksForTrack(signatureHash: String): Flow<List<TrackBookmark>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBookmark(bookmark: TrackBookmark): Long

    @Update
    suspend fun updateBookmark(bookmark: TrackBookmark)

    @Query("DELETE FROM track_bookmarks WHERE id = :id")
    suspend fun deleteBookmark(id: Long)

    @Query("DELETE FROM track_bookmarks WHERE signatureHash = :signatureHash")
    suspend fun clearBookmarksForTrack(signatureHash: String)
}
