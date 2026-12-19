package com.example.data.model

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class SmartPlaylistSort(val label: String) {
    TITLE("Title A–Z"),
    RECENTLY_ADDED("Recently Added"),
    SAMPLE_RATE_DESC("Highest Sample Rate"),
    DURATION_DESC("Longest First"),
    DYNAMIC_RANGE_DESC("Highest DR")
}

data class SmartPlaylistRule(
    val id: String,
    val name: String,
    val description: String,
    val isBuiltIn: Boolean = false,
    val minSampleRateHz: Int = 0,
    val minBitDepth: Int = 0,
    val hiResOnly: Boolean = false,
    val dsdOnly: Boolean = false,
    val requireLyrics: Boolean = false,
    val minDurationSec: Int = 0,
    val minDynamicRange: Int = 0,
    val addedWithinDays: Int = 0,
    val formatContains: String = "",
    val sort: SmartPlaylistSort = SmartPlaylistSort.TITLE
) {
    fun evaluate(tracks: List<Track>, nowEpochMs: Long = System.currentTimeMillis()): List<Track> {
        val cutoffMs = if (addedWithinDays > 0) {
            nowEpochMs - (addedWithinDays.toLong() * 86_400_000L)
        } else 0L
        val fmtFilter = formatContains.trim()

        val filtered = tracks.filter { track ->
            if (hiResOnly && !(track.isHiRes || track.sampleRate > 48_000 || track.bitDepth >= 24)) return@filter false
            if (dsdOnly && !track.isDsdFormat) return@filter false
            if (minSampleRateHz > 0 && track.sampleRate < minSampleRateHz) return@filter false
            if (minBitDepth > 0 && !track.isDsdFormat && track.bitDepth < minBitDepth) return@filter false
            if (requireLyrics && !track.hasLyrics) return@filter false
            if (minDurationSec > 0 && track.durationMs < minDurationSec * 1000L) return@filter false
            if (minDynamicRange > 0 && (track.dynamicRangeScore ?: 0) < minDynamicRange) return@filter false
            if (cutoffMs > 0L && track.dateAdded < cutoffMs) return@filter false
            if (fmtFilter.isNotEmpty() && !track.format.contains(fmtFilter, ignoreCase = true)) return@filter false
            true
        }

        return when (sort) {
            SmartPlaylistSort.TITLE -> filtered.sortedBy { it.title.lowercase() }
            SmartPlaylistSort.RECENTLY_ADDED -> filtered.sortedByDescending { it.dateAdded }
            SmartPlaylistSort.SAMPLE_RATE_DESC -> filtered.sortedWith(
                compareByDescending<Track> { it.sampleRate }.thenByDescending { it.bitDepth }
            )
            SmartPlaylistSort.DURATION_DESC -> filtered.sortedByDescending { it.durationMs }
            SmartPlaylistSort.DYNAMIC_RANGE_DESC -> filtered.sortedByDescending { it.dynamicRangeScore ?: -1 }
        }
    }
}

object SmartPlaylistsDefaults {
    fun builtInRules(): List<SmartPlaylistRule> = listOf(
        SmartPlaylistRule(
            id = "smart_hi_res",
            name = "Hi-Res Lossless",
            description = "24-bit or >48 kHz studio masters",
            isBuiltIn = true,
            hiResOnly = true,
            sort = SmartPlaylistSort.SAMPLE_RATE_DESC
        ),
        SmartPlaylistRule(
            id = "smart_recently_added",
            name = "Recently Added",
            description = "Added in the last 30 days",
            isBuiltIn = true,
            addedWithinDays = 30,
            sort = SmartPlaylistSort.RECENTLY_ADDED
        ),
        SmartPlaylistRule(
            id = "smart_dsd",
            name = "DSD Masters",
            description = "1-bit DSF / DFF recordings",
            isBuiltIn = true,
            dsdOnly = true,
            sort = SmartPlaylistSort.SAMPLE_RATE_DESC
        ),
        SmartPlaylistRule(
            id = "smart_lyrics",
            name = "With Lyrics",
            description = "Tracks with embedded or synced lyrics",
            isBuiltIn = true,
            requireLyrics = true,
            sort = SmartPlaylistSort.TITLE
        ),
        SmartPlaylistRule(
            id = "smart_long_sessions",
            name = "Extended Listening",
            description = "Tracks 6 minutes or longer",
            isBuiltIn = true,
            minDurationSec = 360,
            sort = SmartPlaylistSort.DURATION_DESC
        ),
        SmartPlaylistRule(
            id = "smart_high_dr",
            name = "High Dynamic Range",
            description = "DR10+ uncompressed recordings",
            isBuiltIn = true,
            minDynamicRange = 10,
            sort = SmartPlaylistSort.DYNAMIC_RANGE_DESC
        )
    )
}

/**
 * Persists user-created custom Smart Playlist rules without requiring a Room migration.
 */
class SmartPlaylistStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCustomRules(): List<SmartPlaylistRule> {
        val raw = prefs.getString(KEY_CUSTOM_RULES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val name = o.optString("name").trim()
                    if (name.isEmpty()) continue
                    add(
                        SmartPlaylistRule(
                            id = o.optString("id").ifBlank { "custom_${UUID.randomUUID()}" },
                            name = name,
                            description = o.optString("description").ifBlank { "Custom smart playlist" },
                            isBuiltIn = false,
                            minSampleRateHz = o.optInt("minSampleRateHz", 0),
                            minBitDepth = o.optInt("minBitDepth", 0),
                            hiResOnly = o.optBoolean("hiResOnly", false),
                            dsdOnly = o.optBoolean("dsdOnly", false),
                            requireLyrics = o.optBoolean("requireLyrics", false),
                            minDurationSec = o.optInt("minDurationSec", 0),
                            minDynamicRange = o.optInt("minDynamicRange", 0),
                            addedWithinDays = o.optInt("addedWithinDays", 0),
                            formatContains = o.optString("formatContains", ""),
                            sort = runCatching {
                                SmartPlaylistSort.valueOf(o.optString("sort", SmartPlaylistSort.TITLE.name))
                            }.getOrDefault(SmartPlaylistSort.TITLE)
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveCustomRule(rule: SmartPlaylistRule): List<SmartPlaylistRule> {
        val existing = loadCustomRules().filterNot { it.id == rule.id }
        val updated = existing + rule.copy(
            id = rule.id.ifBlank { "custom_${UUID.randomUUID()}" },
            isBuiltIn = false
        )
        persist(updated)
        return updated
    }

    fun deleteCustomRule(id: String): List<SmartPlaylistRule> {
        val updated = loadCustomRules().filterNot { it.id == id }
        persist(updated)
        return updated
    }

    private fun persist(rules: List<SmartPlaylistRule>) {
        val arr = JSONArray()
        rules.forEach { r ->
            arr.put(
                JSONObject().apply {
                    put("id", r.id)
                    put("name", r.name)
                    put("description", r.description)
                    put("minSampleRateHz", r.minSampleRateHz)
                    put("minBitDepth", r.minBitDepth)
                    put("hiResOnly", r.hiResOnly)
                    put("dsdOnly", r.dsdOnly)
                    put("requireLyrics", r.requireLyrics)
                    put("minDurationSec", r.minDurationSec)
                    put("minDynamicRange", r.minDynamicRange)
                    put("addedWithinDays", r.addedWithinDays)
                    put("formatContains", r.formatContains)
                    put("sort", r.sort.name)
                }
            )
        }
        prefs.edit().putString(KEY_CUSTOM_RULES, arr.toString()).apply()
    }

    companion object {
        const val PREFS_NAME = "cinencci_smart_playlists_v1"
        private const val KEY_CUSTOM_RULES = "custom_smart_playlist_rules_json"
    }
}
