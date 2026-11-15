package com.example.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "track_bookmarks",
    indices = [Index("signatureHash"), Index("trackId")]
)
data class TrackBookmark(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val trackId: Long,
    val signatureHash: String,
    val name: String,
    val timestampMs: Long,
    val createdAt: Long = System.currentTimeMillis()
) {
    val timestampFormatted: String
        get() {
            val totalSeconds = timestampMs / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            val millis = (timestampMs % 1000) / 100
            return "%d:%02d.%d".format(minutes, seconds, millis)
        }
}
