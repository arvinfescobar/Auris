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
    val endTimestampMs: Long? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    val isLoopRegion: Boolean
        get() = endTimestampMs != null && endTimestampMs > timestampMs

    val timestampFormatted: String
        get() = formatMsPrecision(timestampMs)

    val endTimestampFormatted: String?
        get() = endTimestampMs?.takeIf { it > timestampMs }?.let { formatMsPrecision(it) }

    val rangeFormatted: String
        get() {
            val end = endTimestampFormatted
            return if (end != null) "$timestampFormatted → $end" else timestampFormatted
        }

    companion object {
        fun formatMsPrecision(ms: Long): String {
            val safe = ms.coerceAtLeast(0L)
            val totalSeconds = safe / 1000L
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            val millis = safe % 1000L
            return "%d:%02d.%03d".format(minutes, seconds, millis)
        }
    }
}
