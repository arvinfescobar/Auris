package com.example.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

data class LyricLine(
    val timeMs: Long,
    val text: String
)

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["signatureHash"], unique = true),
        Index(value = ["isHiRes"]),
        Index(value = ["album"]),
        Index(value = ["artist"])
    ]
)
data class Track(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val uri: String,
    val filePath: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String? = null,
    val durationMs: Long,
    val sampleRate: Int, // e.g. 44100, 48000, 96000, 192000
    val bitDepth: Int,   // 16, 24, 32
    val channels: Int = 2,
    val bitrateKbps: Int,
    val format: String,
    val fileSizeBytes: Long,
    val signatureHash: String,
    val dynamicRangeScore: Int = 14,
    val artworkDrawable: String? = null,
    val artworkUri: String? = null,
    val isHiRes: Boolean = true,
    val trackNumber: Int = 1,
    val discNumber: Int = 1,
    val year: String? = null,
    val genre: String? = null,
    val lyricsRaw: String? = null,
    val dateAdded: Long = System.currentTimeMillis()
) {
    val sampleRateFormatted: String
        get() = when {
            sampleRate >= 1000 -> "${sampleRate / 1000.0} kHz".replace(".0", "")
            else -> "$sampleRate Hz"
        }

    val bitDepthFormatted: String
        get() = "$bitDepth-bit"

    val audioBadgeLabel: String
        get() = when {
            sampleRate >= 192000 -> "HI-RES 24/192"
            sampleRate >= 96000 -> "HI-RES 24/96"
            isHiRes -> "HI-RES"
            else -> "CD 16/44.1"
        }

    val durationFormatted: String
        get() {
            val totalSeconds = durationMs / 1000
            val minutes = totalSeconds / 60
            val seconds = totalSeconds % 60
            return "%d:%02d".format(minutes, seconds)
        }

    val hasLyrics: Boolean
        get() = !lyricsRaw.isNullOrBlank()

    fun parseLyrics(): List<LyricLine> {
        if (lyricsRaw.isNullOrBlank()) return emptyList()
        val lines = mutableListOf<LyricLine>()
        val regex = Regex("""\[(\d{2}):(\d{2})\.(\d{2,3})\](.*)""")
        lyricsRaw.lines().forEach { line ->
            val match = regex.find(line.trim())
            if (match != null) {
                val min = match.groupValues[1].toLong()
                val sec = match.groupValues[2].toLong()
                val msStr = match.groupValues[3].padEnd(3, '0').take(3)
                val millis = msStr.toLong()
                val time = min * 60000 + sec * 1000 + millis
                val text = match.groupValues[4].trim()
                if (text.isNotEmpty()) {
                    lines.add(LyricLine(time, text))
                }
            } else if (line.isNotBlank() && !line.startsWith("[")) {
                lines.add(LyricLine(-1L, line.trim()))
            }
        }
        return lines
    }
}
