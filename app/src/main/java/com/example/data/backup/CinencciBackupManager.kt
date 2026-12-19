package com.example.data.backup

import android.content.Context
import android.net.Uri
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.EnginePreferencesStore
import com.example.audio.radio.RadioCacheStore
import com.example.data.db.DspPresetDao
import com.example.data.db.PlaylistDao
import com.example.data.db.TrackDao
import com.example.data.model.Playlist
import com.example.data.model.PlaylistTrack
import com.example.data.model.Track
import org.json.JSONArray
import org.json.JSONObject

data class BackupSummary(
    val exportedAtEpochMs: Long,
    val includesEngineSettings: Boolean,
    val customPresetsCount: Int,
    val playlistsCount: Int,
    val radioFavoritesCount: Int
)

data class RestoreSummary(
    val restoredEngineSettings: Boolean,
    val presetsAdded: Int,
    val presetsSkippedDuplicates: Int,
    val playlistsRestored: Int,
    val playlistTracksMatched: Int,
    val playlistTracksMissing: Int,
    val radioFavoritesAdded: Int
)

sealed class BackupOperationResult<out T> {
    data class Success<T>(val data: T) : BackupOperationResult<T>()
    data class Error(val message: String) : BackupOperationResult<Nothing>()
}

/**
 * Local JSON backup and restore manager using zero-permission Android Storage Access Framework URIs.
 * Exports and restores Engine preferences, custom Studio DSP presets, playlists (matched safely by
 * signatureHash/filePath/title+artist), and Internet Radio favorites without wiping existing data
 * on malformed or incompatible backup files.
 */
class CinencciBackupManager(
    private val context: Context,
    private val prefsStore: EnginePreferencesStore,
    private val dspPresetDao: DspPresetDao,
    private val playlistDao: PlaylistDao,
    private val trackDao: TrackDao,
    private val radioCacheStore: RadioCacheStore
) {

    suspend fun buildBackupJson(currentSettings: AudiophileSettings): Pair<String, BackupSummary> {
        val now = System.currentTimeMillis()
        val customPresets = dspPresetDao.getAllPresetsOnce().filter { !it.isBuiltIn }
        val playlists = playlistDao.getAllPlaylistsOnce()
        val radioFavs = radioCacheStore.exportFavoritesJsonArray()

        val root = JSONObject().apply {
            put("format", BACKUP_FORMAT)
            put("version", BACKUP_VERSION)
            put("exportedAtEpochMs", now)
            put("engineSettings", JSONObject(EnginePreferencesStore.serialize(currentSettings)))
            put("customPresets", encodePresets(customPresets))
            put("playlists", encodePlaylists(playlists))
            put("radioFavorites", radioFavs)
        }

        val summary = BackupSummary(
            exportedAtEpochMs = now,
            includesEngineSettings = true,
            customPresetsCount = customPresets.size,
            playlistsCount = playlists.size,
            radioFavoritesCount = radioFavs.length()
        )
        return root.toString(2) to summary
    }

    suspend fun exportToUri(uri: Uri, currentSettings: AudiophileSettings): BackupOperationResult<BackupSummary> {
        return try {
            val (json, summary) = buildBackupJson(currentSettings)
            val stream = context.contentResolver.openOutputStream(uri, "wt")
                ?: return BackupOperationResult.Error("Unable to open destination file for writing.")
            stream.use { out ->
                out.write(json.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            BackupOperationResult.Success(summary)
        } catch (e: Exception) {
            BackupOperationResult.Error("Backup export failed: ${e.message ?: "unknown error"}")
        }
    }

    suspend fun importFromUri(
        uri: Uri,
        onSettingsRestored: (AudiophileSettings) -> Unit
    ): BackupOperationResult<RestoreSummary> {
        return try {
            val raw = context.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                if (bytes.size > MAX_BACKUP_SIZE_BYTES) {
                    return BackupOperationResult.Error("Backup file is too large (max 10 MB).")
                }
                String(bytes, Charsets.UTF_8)
            } ?: return BackupOperationResult.Error("Unable to read selected backup file.")

            restoreFromJson(raw, onSettingsRestored)
        } catch (e: Exception) {
            BackupOperationResult.Error("Backup import failed: ${e.message ?: "invalid file"}")
        }
    }

    suspend fun restoreFromJson(
        rawJson: String,
        onSettingsRestored: (AudiophileSettings) -> Unit
    ): BackupOperationResult<RestoreSummary> {
        val root = try {
            JSONObject(rawJson)
        } catch (_: Exception) {
            return BackupOperationResult.Error("The selected file is not valid JSON.")
        }

        val format = root.optString("format", "")
        if (format != BACKUP_FORMAT) {
            return BackupOperationResult.Error("Unrecognized backup file format. Please choose a Cinencci JSON backup.")
        }
        val version = root.optInt("version", -1)
        if (version !in 1..BACKUP_VERSION) {
            return BackupOperationResult.Error("Unsupported backup version ($version).")
        }

        var restoredEngine = false
        root.optJSONObject("engineSettings")?.let { engObj ->
            val settings = EnginePreferencesStore.deserialize(engObj.toString())
            prefsStore.saveSettings(settings)
            onSettingsRestored(settings)
            restoredEngine = true
        }

        var presetsAdded = 0
        var presetsSkipped = 0
        val existingPresetNames = dspPresetDao.getAllPresetsOnce()
            .filter { !it.isBuiltIn }
            .map { it.name.trim().lowercase() }
            .toMutableSet()
        root.optJSONArray("customPresets")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val entity = decodePreset(obj) ?: continue
                val key = entity.name.trim().lowercase()
                if (existingPresetNames.contains(key)) {
                    presetsSkipped++
                } else {
                    dspPresetDao.insertPreset(entity)
                    existingPresetNames.add(key)
                    presetsAdded++
                }
            }
        }

        var playlistsRestored = 0
        var tracksMatched = 0
        var tracksMissing = 0
        root.optJSONArray("playlists")?.let { arr ->
            val allTracks = trackDao.getAllTracksSnapshot()
            val byHash = allTracks.associateBy { it.signatureHash }
            val byPath = allTracks.associateBy { it.filePath }
            val byTitleArtist = allTracks.associateBy { "${it.title.trim().lowercase()}|${it.artist.trim().lowercase()}" }
            val existingPlaylistNames = playlistDao.getAllPlaylistsOnce()
                .map { it.name.trim().lowercase() }
                .toMutableSet()

            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val baseName = obj.optString("name").trim().ifBlank { continue }
                val finalName = resolveUniquePlaylistName(baseName, existingPlaylistNames)
                existingPlaylistNames.add(finalName.lowercase())
                val playlistId = playlistDao.insertPlaylist(
                    Playlist(
                        name = finalName,
                        createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                    )
                )
                val refs = obj.optJSONArray("tracks") ?: JSONArray()
                var pos = 0
                val addedTrackIds = mutableSetOf<Long>()
                for (j in 0 until refs.length()) {
                    val ref = refs.optJSONObject(j) ?: continue
                    val match = matchTrack(ref, byHash, byPath, byTitleArtist)
                    if (match != null) {
                        if (addedTrackIds.add(match.id)) {
                            playlistDao.addTrackToPlaylist(
                                PlaylistTrack(
                                    playlistId = playlistId,
                                    trackId = match.id,
                                    position = pos++
                                )
                            )
                            tracksMatched++
                        }
                    } else {
                        tracksMissing++
                    }
                }
                playlistsRestored++
            }
        }

        val radioFavoritesAdded = root.optJSONArray("radioFavorites")?.let { arr ->
            radioCacheStore.mergeFavoriteStationsFromJson(arr)
        } ?: 0

        return BackupOperationResult.Success(
            RestoreSummary(
                restoredEngineSettings = restoredEngine,
                presetsAdded = presetsAdded,
                presetsSkippedDuplicates = presetsSkipped,
                playlistsRestored = playlistsRestored,
                playlistTracksMatched = tracksMatched,
                playlistTracksMissing = tracksMissing,
                radioFavoritesAdded = radioFavoritesAdded
            )
        )
    }

    private suspend fun encodePlaylists(playlists: List<Playlist>): JSONArray {
        val arr = JSONArray()
        for (playlist in playlists) {
            val tracks = playlistDao.getTracksForPlaylistOnce(playlist.id)
            val trackArr = JSONArray()
            for (t in tracks) {
                trackArr.put(
                    JSONObject().apply {
                        put("signatureHash", t.signatureHash)
                        put("filePath", t.filePath)
                        put("title", t.title)
                        put("artist", t.artist)
                    }
                )
            }
            arr.put(
                JSONObject().apply {
                    put("name", playlist.name)
                    put("createdAt", playlist.createdAt)
                    put("tracks", trackArr)
                }
            )
        }
        return arr
    }

    private fun matchTrack(
        ref: JSONObject,
        byHash: Map<String, Track>,
        byPath: Map<String, Track>,
        byTitleArtist: Map<String, Track>
    ): Track? {
        val hash = ref.optString("signatureHash")
        if (hash.isNotBlank()) byHash[hash]?.let { return it }
        val path = ref.optString("filePath")
        if (path.isNotBlank()) byPath[path]?.let { return it }
        val title = ref.optString("title").trim().lowercase()
        val artist = ref.optString("artist").trim().lowercase()
        if (title.isNotBlank()) {
            byTitleArtist["$title|$artist"]?.let { return it }
        }
        return null
    }

    private fun resolveUniquePlaylistName(baseName: String, existingLower: Set<String>): String {
        if (!existingLower.contains(baseName.lowercase())) return baseName
        var idx = 2
        while (existingLower.contains("$baseName ($idx)".lowercase())) {
            idx++
        }
        return "$baseName ($idx)"
    }

    private fun encodePresets(presets: List<DspPresetEntity>): JSONArray {
        val arr = JSONArray()
        for (p in presets) {
            arr.put(
                JSONObject().apply {
                    put("name", p.name)
                    put("category", p.category)
                    put("is64Bit", p.is64Bit)
                    put("peqGainsCsv", p.peqGainsCsv)
                    put("peqFreqsCsv", p.peqFreqsCsv)
                    put("peqQsCsv", p.peqQsCsv)
                    put("peqTypesCsv", p.peqTypesCsv)
                    put("peqSlopesCsv", p.peqSlopesCsv)
                    put("peqEnabledCsv", p.peqEnabledCsv)
                    put("convolutionProfile", p.convolutionProfile)
                    put("convolutionWetDry", p.convolutionWetDry.toDouble())
                    put("crossfeedEnabled", p.crossfeedEnabled)
                    put("crossfeedCutoffHz", p.crossfeedCutoffHz)
                    put("crossfeedLevelDb", p.crossfeedLevelDb.toDouble())
                    put("balanceTrimDb", p.balanceTrimDb.toDouble())
                    put("replayGainEnabled", p.replayGainEnabled)
                    put("replayGainPreampDb", p.replayGainPreampDb.toDouble())
                    put("replayGainPreventClipping", p.replayGainPreventClipping)
                    put("dynamicsEnabled", p.dynamicsEnabled)
                    put("dynamicsThresholdDb", p.dynamicsThresholdDb.toDouble())
                    put("dynamicsRatio", p.dynamicsRatio.toDouble())
                    put("dynamicsAttackMs", p.dynamicsAttackMs.toDouble())
                    put("dynamicsReleaseMs", p.dynamicsReleaseMs.toDouble())
                    put("dynamicsMakeupDb", p.dynamicsMakeupDb.toDouble())
                    put("dynamicsLimiterEnabled", p.dynamicsLimiterEnabled)
                    put("dynamicsLimiterCeilingDb", p.dynamicsLimiterCeilingDb.toDouble())
                    put("spatialWidth", p.spatialWidth.toDouble())
                    put("spatialMidSideDb", p.spatialMidSideDb.toDouble())
                    put("spatialMonoFold", p.spatialMonoFold)
                    put("spatialInvertRight", p.spatialInvertRight)
                    put("harmonicEnabled", p.harmonicEnabled)
                    put("harmonicDrive", p.harmonicDrive.toDouble())
                    put("harmonicEvenBias", p.harmonicEvenBias.toDouble())
                    put("harmonicWetDry", p.harmonicWetDry.toDouble())
                    put("userNotes", p.userNotes)
                    put("spatialSafEnabled", p.spatialSafEnabled)
                    put("spatialSafMode", p.spatialSafMode)
                    put("spatialVirtualLayout", p.spatialVirtualLayout)
                    put("spatialSpeakerAngleDeg", p.spatialSpeakerAngleDeg.toDouble())
                    put("spatialSpeakerSeparation", p.spatialSpeakerSeparation.toDouble())
                    put("spatialSurroundLayout", p.spatialSurroundLayout)
                    put("spatialAmbiOrder", p.spatialAmbiOrder)
                    put("spatialAmbiChannelOrder", p.spatialAmbiChannelOrder)
                    put("spatialAmbiNorm", p.spatialAmbiNorm)
                    put("spatialAzimuthDeg", p.spatialAzimuthDeg.toDouble())
                    put("spatialElevationDeg", p.spatialElevationDeg.toDouble())
                    put("spatialDistanceMeters", p.spatialDistanceMeters.toDouble())
                    put("spatialRoomEnabled", p.spatialRoomEnabled)
                    put("spatialRoomSize", p.spatialRoomSize.toDouble())
                    put("spatialRoomAbsorption", p.spatialRoomAbsorption.toDouble())
                    put("spatialRoomReverbTimeSec", p.spatialRoomReverbTimeSec.toDouble())
                    put("spatialRoomWetDry", p.spatialRoomWetDry.toDouble())
                    put("spatialHrtfInterp", p.spatialHrtfInterp)
                    put("spatialHeadTracking", p.spatialHeadTracking)
                    put("spatialSofaName", p.spatialSofaName)
                }
            )
        }
        return arr
    }

    private fun decodePreset(obj: JSONObject): DspPresetEntity? {
        val name = obj.optString("name").trim()
        val gains = obj.optString("peqGainsCsv")
        val freqs = obj.optString("peqFreqsCsv")
        val qs = obj.optString("peqQsCsv")
        if (name.isBlank() || gains.isBlank() || freqs.isBlank() || qs.isBlank()) return null
        return DspPresetEntity(
            id = 0,
            name = name,
            category = obj.optString("category", "Custom").ifBlank { "Custom" },
            isBuiltIn = false,
            is64Bit = obj.optBoolean("is64Bit", true),
            peqGainsCsv = gains,
            peqFreqsCsv = freqs,
            peqQsCsv = qs,
            peqTypesCsv = obj.optString("peqTypesCsv"),
            peqSlopesCsv = obj.optString("peqSlopesCsv"),
            peqEnabledCsv = obj.optString("peqEnabledCsv"),
            convolutionProfile = obj.optString("convolutionProfile"),
            convolutionWetDry = obj.optDouble("convolutionWetDry", 1.0).toFloat(),
            crossfeedEnabled = obj.optBoolean("crossfeedEnabled", false),
            crossfeedCutoffHz = obj.optInt("crossfeedCutoffHz", 700),
            crossfeedLevelDb = obj.optDouble("crossfeedLevelDb", -6.0).toFloat(),
            balanceTrimDb = obj.optDouble("balanceTrimDb", 0.0).toFloat(),
            replayGainEnabled = obj.optBoolean("replayGainEnabled", false),
            replayGainPreampDb = obj.optDouble("replayGainPreampDb", 0.0).toFloat(),
            replayGainPreventClipping = obj.optBoolean("replayGainPreventClipping", false),
            dynamicsEnabled = obj.optBoolean("dynamicsEnabled", false),
            dynamicsThresholdDb = obj.optDouble("dynamicsThresholdDb", -18.0).toFloat(),
            dynamicsRatio = obj.optDouble("dynamicsRatio", 2.2).toFloat(),
            dynamicsAttackMs = obj.optDouble("dynamicsAttackMs", 12.0).toFloat(),
            dynamicsReleaseMs = obj.optDouble("dynamicsReleaseMs", 140.0).toFloat(),
            dynamicsMakeupDb = obj.optDouble("dynamicsMakeupDb", 0.0).toFloat(),
            dynamicsLimiterEnabled = obj.optBoolean("dynamicsLimiterEnabled", false),
            dynamicsLimiterCeilingDb = obj.optDouble("dynamicsLimiterCeilingDb", -0.3).toFloat(),
            spatialWidth = obj.optDouble("spatialWidth", 1.0).toFloat(),
            spatialMidSideDb = obj.optDouble("spatialMidSideDb", 0.0).toFloat(),
            spatialMonoFold = obj.optBoolean("spatialMonoFold", false),
            spatialInvertRight = obj.optBoolean("spatialInvertRight", false),
            harmonicEnabled = obj.optBoolean("harmonicEnabled", false),
            harmonicDrive = obj.optDouble("harmonicDrive", 0.25).toFloat(),
            harmonicEvenBias = obj.optDouble("harmonicEvenBias", 0.65).toFloat(),
            harmonicWetDry = obj.optDouble("harmonicWetDry", 0.45).toFloat(),
            userNotes = obj.optString("userNotes"),
            spatialSafEnabled = obj.optBoolean("spatialSafEnabled", false),
            spatialSafMode = obj.optInt("spatialSafMode", 0),
            spatialVirtualLayout = obj.optInt("spatialVirtualLayout", 0),
            spatialSpeakerAngleDeg = obj.optDouble("spatialSpeakerAngleDeg", 30.0).toFloat(),
            spatialSpeakerSeparation = obj.optDouble("spatialSpeakerSeparation", 1.0).toFloat(),
            spatialSurroundLayout = obj.optInt("spatialSurroundLayout", 0),
            spatialAmbiOrder = obj.optInt("spatialAmbiOrder", 1),
            spatialAmbiChannelOrder = obj.optInt("spatialAmbiChannelOrder", 0),
            spatialAmbiNorm = obj.optInt("spatialAmbiNorm", 1),
            spatialAzimuthDeg = obj.optDouble("spatialAzimuthDeg", 0.0).toFloat(),
            spatialElevationDeg = obj.optDouble("spatialElevationDeg", 0.0).toFloat(),
            spatialDistanceMeters = obj.optDouble("spatialDistanceMeters", 1.5).toFloat(),
            spatialRoomEnabled = obj.optBoolean("spatialRoomEnabled", false),
            spatialRoomSize = obj.optDouble("spatialRoomSize", 0.45).toFloat(),
            spatialRoomAbsorption = obj.optDouble("spatialRoomAbsorption", 0.40).toFloat(),
            spatialRoomReverbTimeSec = obj.optDouble("spatialRoomReverbTimeSec", 0.65).toFloat(),
            spatialRoomWetDry = obj.optDouble("spatialRoomWetDry", 0.25).toFloat(),
            spatialHrtfInterp = obj.optBoolean("spatialHrtfInterp", true),
            spatialHeadTracking = obj.optBoolean("spatialHeadTracking", false),
            spatialSofaName = obj.optString("spatialSofaName")
        )
    }

    companion object {
        const val BACKUP_FORMAT = "cinencci_backup"
        const val BACKUP_VERSION = 1
        const val DEFAULT_BACKUP_FILENAME = "cinencci-backup.json"
        private const val MAX_BACKUP_SIZE_BYTES = 10 * 1024 * 1024
    }
}
