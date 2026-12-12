package com.example.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class DynamicRangeSource(val label: String) {
    EMBEDDED("Embedded Tag"),
    ANALYZED("Analyzed"),
    UNAVAILABLE("Unavailable")
}

data class LyricLine(
    val timeMs: Long,
    val text: String
)

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["signatureHash"], unique = true),
        Index(value = ["uri"]),
        Index(value = ["filePath"]),
        Index(value = ["mediaStoreId"]),
        Index(value = ["metadataStatus"]),
        Index(value = ["artworkStatus"]),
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
    val dynamicRangeScore: Int? = null,
    val dynamicRangeSource: String = DynamicRangeSource.UNAVAILABLE.name,
    val dynamicRangeStatus: Int = DR_PENDING,
    val artworkDrawable: String? = null,
    val artworkUri: String? = null,
    val isHiRes: Boolean = true,
    val trackNumber: Int = 1,
    val discNumber: Int = 1,
    val year: String? = null,
    val genre: String? = null,
    val lyricsRaw: String? = null,
    val dateAdded: Long = System.currentTimeMillis(),
    val composer: String? = null,
    val mediaStoreId: Long? = null,
    val lastModifiedMs: Long = 0L,
    val metadataStatus: Int = METADATA_EXTRACTED,
    val artworkStatus: Int = ARTWORK_PROCESSED,
    val replayGainTrackDb: Float? = null,
    val replayGainTrackPeak: Float? = null
) {
    companion object {
        const val METADATA_PENDING = 0
        const val METADATA_EXTRACTED = 1
        const val METADATA_FAILED = 2

        const val ARTWORK_PENDING = 0
        const val ARTWORK_PROCESSED = 1
        const val ARTWORK_NONE = 2

        const val DR_PENDING = 0
        const val DR_RESOLVED = 1
        const val DR_UNAVAILABLE = 2
    }

    val resolvedDynamicRangeSource: DynamicRangeSource
        get() = if (dynamicRangeScore == null) {
            DynamicRangeSource.UNAVAILABLE
        } else {
            runCatching { DynamicRangeSource.valueOf(dynamicRangeSource) }
                .getOrDefault(DynamicRangeSource.UNAVAILABLE)
        }

    val dynamicRangeBadgeText: String?
        get() = dynamicRangeScore?.takeIf { it in 1..40 }?.let { "DR$it" }

    val isDsdFormat: Boolean
        get() = format.contains("DSD", ignoreCase = true) ||
            format.equals("DSF", ignoreCase = true) ||
            format.equals("DFF", ignoreCase = true) ||
            filePath.endsWith(".dsf", ignoreCase = true) ||
            filePath.endsWith(".dff", ignoreCase = true) ||
            uri.endsWith(".dsf", ignoreCase = true) ||
            uri.endsWith(".dff", ignoreCase = true) ||
            sampleRate >= 2_000_000

    val dsdMultiplier: Int
        get() = if (sampleRate >= 2_000_000) (sampleRate / 44_100).coerceAtLeast(64) else 0

    val sampleRateFormatted: String
        get() = when {
            sampleRate >= 2_000_000 -> String.format(java.util.Locale.US, "%.2f MHz", sampleRate / 1_000_000.0)
            sampleRate >= 1000 -> "${sampleRate / 1000.0} kHz".replace(".0", "")
            else -> "$sampleRate Hz"
        }

    val bitDepthFormatted: String
        get() = if (isDsdFormat || bitDepth == 1) "1-bit" else "$bitDepth-bit"

    val audioBadgeLabel: String
        get() = when {
            isDsdFormat && dsdMultiplier > 0 -> "DSD$dsdMultiplier"
            isDsdFormat -> "DSD"
            sampleRate >= 705600 -> "DXD $bitDepth/768"
            sampleRate >= 352800 -> "HI-RES $bitDepth/384"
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
        val normalized = lyricsRaw.removePrefix("\uFEFF")
        val timedLines = mutableListOf<LyricLine>()
        val unsyncedLines = mutableListOf<LyricLine>()
        val timestampRegex = Regex("""\[\s*(?:(\d{1,2}):)?(\d{1,3}):(\d{2})(?:[.:,](\d{1,3}))?\s*]""")
        val metadataTagRegex = Regex("""^\[[a-zA-Z]{1,12}:.*]$""")

        normalized.lineSequence().forEach { rawLine ->
            val cleanLine = rawLine.removePrefix("\uFEFF").trimEnd('\r')
            val trimmed = cleanLine.trim()
            if (trimmed.isEmpty()) return@forEach

            val matches = timestampRegex.findAll(trimmed).toList()
            if (matches.isNotEmpty()) {
                val text = timestampRegex.replace(trimmed, "").trim()
                if (text.isNotEmpty()) {
                    matches.forEach { match ->
                        val hours = match.groupValues[1].toLongOrNull() ?: 0L
                        val min = match.groupValues[2].toLongOrNull() ?: 0L
                        val sec = match.groupValues[3].toLongOrNull() ?: 0L
                        val frac = match.groupValues[4]
                        val millis = if (frac.isEmpty()) {
                            0L
                        } else {
                            frac.padEnd(3, '0').take(3).toLongOrNull() ?: 0L
                        }
                        val timeMs = hours * 3_600_000L + min * 60_000L + sec * 1_000L + millis
                        timedLines.add(LyricLine(timeMs, text))
                    }
                }
            } else if (!metadataTagRegex.matches(trimmed)) {
                unsyncedLines.add(LyricLine(-1L, trimmed))
            }
        }

        if (timedLines.isNotEmpty()) {
            return timedLines.sortedBy { it.timeMs }
        }
        return unsyncedLines
    }
}
