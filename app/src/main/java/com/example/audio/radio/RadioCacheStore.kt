package com.example.audio.radio

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * App-private persistent cache for Internet Radio directory stations, compatibility validation cache,
 * user favorites, and recently played history so offline browsing stays responsive without losing curation.
 */
class RadioCacheStore(context: Context) {

    private val appContext = context.applicationContext
    private val cacheFile = File(appContext.filesDir, "cinencci_radio_directory_cache.json").also { target ->
        val legacyFile = File(appContext.filesDir, "auris_radio_directory_cache.json")
        if (!target.exists() && legacyFile.exists()) {
            runCatching { legacyFile.copyTo(target, overwrite = false) }
        }
    }
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).also { target ->
        migrateLegacyPrefsIfNeeded(target)
    }

    private fun migrateLegacyPrefsIfNeeded(target: android.content.SharedPreferences) {
        if (target.contains(KEY_MIGRATED) || target.contains(KEY_FAVORITE_IDS)) return
        val legacy = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
        if (legacy.all.isNotEmpty()) {
            val editor = target.edit()
            for ((k, v) in legacy.all) {
                if (k == "radio_last_fm_khz") continue
                when (v) {
                    is Boolean -> editor.putBoolean(k, v)
                    is Int -> editor.putInt(k, v)
                    is Long -> editor.putLong(k, v)
                    is Float -> editor.putFloat(k, v)
                    is String -> editor.putString(k, v)
                    is Set<*> -> @Suppress("UNCHECKED_CAST") editor.putStringSet(k, v as Set<String>)
                }
            }
            editor.putBoolean(KEY_MIGRATED, true).apply()
        } else {
            target.edit().putBoolean(KEY_MIGRATED, true).apply()
        }
    }

    @Synchronized
    fun loadCachedStations(): CachedRadioPayload {
        if (!cacheFile.exists()) return CachedRadioPayload()
        return try {
            val raw = cacheFile.readText()
            val root = JSONObject(raw)
            val syncedMs = root.optLong("syncedEpochMs", 0L)
            val arr = root.optJSONArray("stations") ?: JSONArray()
            val favs = loadFavoriteIds()
            val recents = loadRecentTimestamps()
            val list = ArrayList<RadioStation>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val station = decodeStation(obj, favs, recents)
                if (station != null) list.add(station)
            }
            CachedRadioPayload(stations = list, lastSyncEpochMs = syncedMs)
        } catch (_: Throwable) {
            CachedRadioPayload()
        }
    }

    @Synchronized
    fun saveCachedStations(stations: List<RadioStation>, syncedEpochMs: Long = System.currentTimeMillis()) {
        try {
            val root = JSONObject()
            root.put("syncedEpochMs", syncedEpochMs)
            val arr = JSONArray()
            for (st in stations) {
                arr.put(encodeStation(st))
            }
            root.put("stations", arr)
            val tmp = File(cacheFile.parentFile, "${cacheFile.name}.tmp")
            tmp.writeText(root.toString())
            if (cacheFile.exists()) cacheFile.delete()
            tmp.renameTo(cacheFile)
        } catch (_: Throwable) {
        }
    }

    @Synchronized
    fun loadFavoriteIds(): Set<String> {
        return prefs.getStringSet(KEY_FAVORITE_IDS, emptySet())?.toSet() ?: emptySet()
    }

    @Synchronized
    fun loadFavoriteStations(): List<RadioStation> {
        val raw = prefs.getString(KEY_FAVORITE_STATIONS_JSON, null) ?: return emptyList()
        return parseStationArray(raw, loadFavoriteIds(), loadRecentTimestamps())
    }

    @Synchronized
    fun toggleFavorite(station: RadioStation): Boolean {
        val ids = loadFavoriteIds().toMutableSet()
        val favStations = loadFavoriteStations().toMutableList()
        val nowFav = if (ids.contains(station.stationUuid)) {
            ids.remove(station.stationUuid)
            favStations.removeAll { it.stationUuid == station.stationUuid }
            false
        } else {
            ids.add(station.stationUuid)
            favStations.removeAll { it.stationUuid == station.stationUuid }
            favStations.add(0, station.copy(isFavorite = true))
            true
        }
        prefs.edit()
            .putStringSet(KEY_FAVORITE_IDS, ids)
            .putString(KEY_FAVORITE_STATIONS_JSON, encodeStationArray(favStations))
            .apply()
        return nowFav
    }

    @Synchronized
    fun exportFavoritesJsonArray(): JSONArray {
        val raw = prefs.getString(KEY_FAVORITE_STATIONS_JSON, null) ?: return JSONArray()
        return runCatching { JSONArray(raw) }.getOrDefault(JSONArray())
    }

    @Synchronized
    fun mergeFavoriteStationsFromJson(array: JSONArray): Int {
        val existingIds = loadFavoriteIds().toMutableSet()
        val existingStations = loadFavoriteStations().toMutableList()
        val recents = loadRecentTimestamps()
        var added = 0
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val decoded = decodeStation(obj, existingIds, recents) ?: continue
            if (existingIds.add(decoded.stationUuid)) {
                existingStations.add(decoded.copy(isFavorite = true))
                added++
            }
        }
        if (added > 0) {
            prefs.edit()
                .putStringSet(KEY_FAVORITE_IDS, existingIds)
                .putString(KEY_FAVORITE_STATIONS_JSON, encodeStationArray(existingStations))
                .apply()
        }
        return added
    }

    @Synchronized
    fun loadRecentTimestamps(): Map<String, Long> {
        val raw = prefs.getString(KEY_RECENT_STATIONS_JSON, null) ?: return emptyMap()
        return try {
            val arr = JSONArray(raw)
            val map = LinkedHashMap<String, Long>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val id = obj.optString("stationUuid")
                val ts = obj.optLong("lastPlayedEpochMs", 0L)
                if (id.isNotBlank() && ts > 0L) map[id] = ts
            }
            map
        } catch (_: Throwable) {
            emptyMap()
        }
    }

    @Synchronized
    fun loadRecentStations(): List<RadioStation> {
        val raw = prefs.getString(KEY_RECENT_STATIONS_JSON, null) ?: return emptyList()
        return parseStationArray(raw, loadFavoriteIds(), loadRecentTimestamps())
            .sortedByDescending { it.lastPlayedEpochMs }
    }

    @Synchronized
    fun recordRecentlyPlayed(station: RadioStation, timestampMs: Long = System.currentTimeMillis()) {
        val favs = loadFavoriteIds()
        val recents = loadRecentStations().toMutableList()
        recents.removeAll { it.stationUuid == station.stationUuid }
        recents.add(
            0,
            station.copy(
                isFavorite = favs.contains(station.stationUuid),
                lastPlayedEpochMs = timestampMs
            )
        )
        val trimmed = recents.take(MAX_RECENT_STATIONS)
        prefs.edit()
            .putString(KEY_RECENT_STATIONS_JSON, encodeStationArray(trimmed))
            .apply()
    }

    private fun parseStationArray(
        raw: String,
        favs: Set<String>,
        recents: Map<String, Long>
    ): List<RadioStation> {
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    decodeStation(obj, favs, recents)?.let { add(it) }
                }
            }
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun encodeStationArray(list: List<RadioStation>): String {
        val arr = JSONArray()
        for (st in list) arr.put(encodeStation(st))
        return arr.toString()
    }

    private fun encodeStation(st: RadioStation): JSONObject {
        return JSONObject().apply {
            put("stationUuid", st.stationUuid)
            put("name", st.name)
            put("streamUrl", st.streamUrl)
            put("resolvedUrl", st.resolvedUrl)
            put("homepage", st.homepage)
            put("faviconUrl", st.faviconUrl)
            put("country", st.country)
            put("countryCode", st.countryCode)
            put("stateOrRegion", st.stateOrRegion)
            put("language", st.language)
            put("tags", st.tags)
            put("codec", st.codec)
            put("bitrateKbps", st.bitrateKbps)
            put("votes", st.votes)
            put("lastCheckOk", st.lastCheckOk)
            put("lastPlayedEpochMs", st.lastPlayedEpochMs)
            put("availability", st.availability.name)
            put("compatibilityReason", st.compatibilityReason)
            put("lastValidatedEpochMs", st.lastValidatedEpochMs)
        }
    }

    private fun decodeStation(
        obj: JSONObject,
        favs: Set<String>,
        recents: Map<String, Long>
    ): RadioStation? {
        val uuid = obj.optString("stationUuid")
        val name = obj.optString("name")
        val streamUrl = obj.optString("streamUrl")
        if (uuid.isBlank() || name.isBlank() || streamUrl.isBlank()) return null
        val recentTs = recents[uuid] ?: obj.optLong("lastPlayedEpochMs", 0L)
        val availName = obj.optString("availability", RadioStationAvailability.AVAILABLE.name)
        val avail = runCatching { RadioStationAvailability.valueOf(availName) }
            .getOrDefault(RadioStationAvailability.AVAILABLE)
        return RadioStation(
            stationUuid = uuid,
            name = name,
            streamUrl = streamUrl,
            resolvedUrl = obj.optString("resolvedUrl").ifBlank { streamUrl },
            homepage = obj.optString("homepage"),
            faviconUrl = obj.optString("faviconUrl"),
            country = obj.optString("country"),
            countryCode = obj.optString("countryCode"),
            stateOrRegion = obj.optString("stateOrRegion"),
            language = obj.optString("language"),
            tags = obj.optString("tags"),
            codec = obj.optString("codec"),
            bitrateKbps = obj.optInt("bitrateKbps", 0),
            votes = obj.optInt("votes", 0),
            lastCheckOk = obj.optBoolean("lastCheckOk", true),
            isFavorite = favs.contains(uuid),
            lastPlayedEpochMs = recentTs,
            availability = avail,
            compatibilityReason = obj.optString("compatibilityReason"),
            lastValidatedEpochMs = obj.optLong("lastValidatedEpochMs", 0L)
        )
    }

    data class CachedRadioPayload(
        val stations: List<RadioStation> = emptyList(),
        val lastSyncEpochMs: Long = 0L
    )

    companion object {
        private const val PREFS_NAME = "cinencci_radio_prefs"
        private const val LEGACY_PREFS_NAME = "auris_radio_prefs"
        private const val KEY_MIGRATED = "radio_store_legacy_migrated_v1"
        private const val KEY_FAVORITE_IDS = "radio_favorite_ids"
        private const val KEY_FAVORITE_STATIONS_JSON = "radio_favorite_stations_json"
        private const val KEY_RECENT_STATIONS_JSON = "radio_recent_stations_json"
        private const val MAX_RECENT_STATIONS = 40
    }
}
