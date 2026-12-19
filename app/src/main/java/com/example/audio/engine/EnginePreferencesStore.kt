package com.example.audio.engine

import android.content.Context
import org.json.JSONObject

/**
 * Versioned local configuration store for Cinencci Engine settings.
 * Preserves user-selected preferences atomically across app restarts, route switches,
 * track changes, USB DAC connect/disconnect cycles, and hardware fallback events.
 */
class EnginePreferencesStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): AudiophileSettings {
        var raw = prefs.getString(KEY_SETTINGS_JSON, null)
        if (raw == null) {
            val legacyPrefs = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            raw = legacyPrefs.getString(KEY_SETTINGS_JSON, null)
            if (raw != null) {
                val migrated = deserialize(raw)
                saveSettings(migrated)
                return migrated
            }
            return AudiophileSettings()
        }
        return deserialize(raw)
    }

    fun saveSettings(settings: AudiophileSettings) {
        val json = serialize(settings)
        prefs.edit()
            .putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
            .putString(KEY_SETTINGS_JSON, json)
            .putLong(KEY_LAST_UPDATED_MS, System.currentTimeMillis())
            .apply()
    }

    fun getSchemaVersion(): Int = prefs.getInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)

    fun resetBufferConfiguration(current: AudiophileSettings): AudiophileSettings {
        val defaults = AudiophileSettings()
        return current.copy(
            latencyProfile = defaults.latencyProfile,
            isAdaptiveDmaBufferEnabled = defaults.isAdaptiveDmaBufferEnabled,
            preBufferDurationSec = defaults.preBufferDurationSec,
            sampleRateLock = defaults.sampleRateLock,
            isGaplessEnabled = defaults.isGaplessEnabled
        ).also { saveSettings(it) }
    }

    fun resetAudioRoutingPreferences(current: AudiophileSettings): AudiophileSettings {
        val defaults = AudiophileSettings()
        return current.copy(
            routingPreference = defaults.routingPreference
        ).also { saveSettings(it) }
    }

    fun resetTransferEngineConfiguration(current: AudiophileSettings): AudiophileSettings {
        val defaults = AudiophileSettings()
        return current.copy(
            outputEngine = defaults.outputEngine,
            isTransferEngineEnabled = defaults.isTransferEngineEnabled,
            transferEngineMode = defaults.transferEngineMode
        ).also { saveSettings(it) }
    }

    fun resetAndroidBypassRequests(current: AudiophileSettings): AudiophileSettings {
        val defaults = AudiophileSettings()
        return current.copy(
            isBitPerfectEnabled = defaults.isBitPerfectEnabled,
            isRawPcmEnabled = defaults.isRawPcmEnabled,
            isMmapExclusiveEnabled = defaults.isMmapExclusiveEnabled,
            bypassDeviceDsp = defaults.bypassDeviceDsp,
            bypassAndroidVolume = defaults.bypassAndroidVolume,
            isGenericUsbHardwareVolumeEnabled = defaults.isGenericUsbHardwareVolumeEnabled,
            isStreamLockdownEnabled = defaults.isStreamLockdownEnabled,
            isLockdownMuteAlarms = defaults.isLockdownMuteAlarms
        ).also { saveSettings(it) }
    }

    fun resetAllToDefaults(): AudiophileSettings {
        return AudiophileSettings().also { saveSettings(it) }
    }

    companion object {
        const val PREFS_NAME = "cinencci_engine_config_v1"
        private const val LEGACY_PREFS_NAME = "auris_engine_config_v1"
        const val KEY_SCHEMA_VERSION = "schema_version"
        const val KEY_SETTINGS_JSON = "engine_settings_json"
        const val KEY_LAST_UPDATED_MS = "last_updated_ms"
        const val CURRENT_SCHEMA_VERSION = 4

        fun serialize(settings: AudiophileSettings): String {
            return JSONObject().apply {
                put("schemaVersion", CURRENT_SCHEMA_VERSION)
                put("outputEngine", settings.outputEngine.name)
                put("isTransferEngineEnabled", settings.isTransferEngineEnabled)
                put("transferEngineMode", settings.transferEngineMode.name)
                put("routingPreference", settings.routingPreference.name)
                put("isBitPerfectEnabled", settings.isBitPerfectEnabled)
                put("isRawPcmEnabled", settings.isRawPcmEnabled)
                put("isMmapExclusiveEnabled", settings.isMmapExclusiveEnabled)
                put("bypassDeviceDsp", settings.bypassDeviceDsp)
                put("isGaplessEnabled", settings.isGaplessEnabled)
                put("dsdPlaybackMode", settings.dsdPlaybackMode.name)
                put("adaptiveNoiseShapingMode", settings.adaptiveNoiseShapingMode.name)
                put("latencyProfile", settings.latencyProfile.name)
                put("isAdaptiveDmaBufferEnabled", settings.isAdaptiveDmaBufferEnabled)
                put("preBufferDurationSec", settings.preBufferDurationSec.toDouble())
                put("sampleRateLock", settings.sampleRateLock)
                put("bypassAndroidVolume", settings.bypassAndroidVolume)
                put("isGenericUsbHardwareVolumeEnabled", settings.isGenericUsbHardwareVolumeEnabled)
                put("themeMode", settings.themeMode.name)
                put("isRawCoverArtEnabled", settings.isRawCoverArtEnabled)
                put("isStreamLockdownEnabled", settings.isStreamLockdownEnabled)
                put("isLockdownMuteAlarms", settings.isLockdownMuteAlarms)
                put("lyricsAutoMmapSyncEnabled", settings.lyricsAutoMmapSyncEnabled)
                put("lyricsManualOffsetMs", settings.lyricsManualOffsetMs)
                put("lyricsFontSizeSp", settings.lyricsFontSizeSp.toDouble())
                put("lyricsFontWeight", settings.lyricsFontWeight)
                put("lyricsTextAlign", settings.lyricsTextAlign)
                put("lyricsLineSpacing", settings.lyricsLineSpacing.toDouble())
                if (settings.lyricsTrackOffsetsMs.isNotEmpty()) {
                    val offsetsObj = JSONObject()
                    settings.lyricsTrackOffsetsMs.entries.take(200).forEach { (id, ms) ->
                        offsetsObj.put(id.toString(), ms.coerceIn(-10_000L, 10_000L))
                    }
                    put("lyricsTrackOffsetsMs", offsetsObj)
                }
                put("abLoopPreampDb", settings.abLoopPreampDb.toDouble())
                put("isVolumeAntiClippingGuardEnabled", settings.isVolumeAntiClippingGuardEnabled)
                put("isNowPlayingSpectrumEnabled", settings.isNowPlayingSpectrumEnabled)
                put("spectrumVisualizerStyle", settings.spectrumVisualizerStyle.name)
                put("spectrumVisualizerDamping", settings.spectrumVisualizerDamping.name)
                put("spectrumVisualizerShowPeaks", settings.spectrumVisualizerShowPeaks)
                put("isSpectrumColorEnabled", settings.isSpectrumColorEnabled)
                put("spectrumPresentationMode", settings.spectrumPresentationMode.name)
                put("isNowPlayingArtworkDimEnabled", settings.isNowPlayingArtworkDimEnabled)
                put("artworkVisibilityMode", settings.artworkVisibilityMode.name)
                put("artworkDarknessLevel", settings.artworkDarknessLevel.coerceIn(0f, 1f).toDouble())
                put("isCinencciSoundEnabled", settings.isCinencciSoundEnabled)
                put("isShakeToShuffleEnabled", settings.isShakeToShuffleEnabled)
                put("shakeSensitivity", settings.shakeSensitivity.name)
                put("isSimpleModeEnabled", settings.isSimpleModeEnabled)
            }.toString()
        }

        fun deserialize(jsonString: String): AudiophileSettings {
            return try {
                val obj = JSONObject(jsonString)
                val defaults = AudiophileSettings()
                AudiophileSettings(
                    outputEngine = parseEnum(obj.optString("outputEngine", defaults.outputEngine.name), defaults.outputEngine),
                    isTransferEngineEnabled = obj.optBoolean("isTransferEngineEnabled", defaults.isTransferEngineEnabled),
                    transferEngineMode = parseEnum(obj.optString("transferEngineMode", defaults.transferEngineMode.name), defaults.transferEngineMode),
                    routingPreference = parseEnum(obj.optString("routingPreference", defaults.routingPreference.name), defaults.routingPreference),
                    isBitPerfectEnabled = obj.optBoolean("isBitPerfectEnabled", defaults.isBitPerfectEnabled),
                    isRawPcmEnabled = obj.optBoolean("isRawPcmEnabled", defaults.isRawPcmEnabled),
                    isMmapExclusiveEnabled = obj.optBoolean("isMmapExclusiveEnabled", defaults.isMmapExclusiveEnabled),
                    bypassDeviceDsp = obj.optBoolean("bypassDeviceDsp", defaults.bypassDeviceDsp),
                    isGaplessEnabled = obj.optBoolean("isGaplessEnabled", defaults.isGaplessEnabled),
                    dsdPlaybackMode = parseEnum(obj.optString("dsdPlaybackMode", defaults.dsdPlaybackMode.name), defaults.dsdPlaybackMode),
                    adaptiveNoiseShapingMode = parseEnum(obj.optString("adaptiveNoiseShapingMode", defaults.adaptiveNoiseShapingMode.name), defaults.adaptiveNoiseShapingMode),
                    latencyProfile = parseEnum(obj.optString("latencyProfile", defaults.latencyProfile.name), defaults.latencyProfile),
                    isAdaptiveDmaBufferEnabled = obj.optBoolean("isAdaptiveDmaBufferEnabled", defaults.isAdaptiveDmaBufferEnabled),
                    preBufferDurationSec = obj.optDouble("preBufferDurationSec", defaults.preBufferDurationSec.toDouble()).toFloat().coerceIn(0.5f, 10.0f),
                    sampleRateLock = obj.optBoolean("sampleRateLock", defaults.sampleRateLock),
                    bypassAndroidVolume = obj.optBoolean("bypassAndroidVolume", defaults.bypassAndroidVolume),
                    isGenericUsbHardwareVolumeEnabled = obj.optBoolean("isGenericUsbHardwareVolumeEnabled", defaults.isGenericUsbHardwareVolumeEnabled),
                    themeMode = parseEnum(obj.optString("themeMode", defaults.themeMode.name), defaults.themeMode),
                    isRawCoverArtEnabled = obj.optBoolean("isRawCoverArtEnabled", defaults.isRawCoverArtEnabled),
                    isStreamLockdownEnabled = obj.optBoolean("isStreamLockdownEnabled", defaults.isStreamLockdownEnabled),
                    isLockdownMuteAlarms = obj.optBoolean("isLockdownMuteAlarms", defaults.isLockdownMuteAlarms),
                    lyricsAutoMmapSyncEnabled = obj.optBoolean("lyricsAutoMmapSyncEnabled", defaults.lyricsAutoMmapSyncEnabled),
                    lyricsManualOffsetMs = obj.optLong("lyricsManualOffsetMs", defaults.lyricsManualOffsetMs).coerceIn(-10000L, 10000L),
                    lyricsFontSizeSp = obj.optDouble("lyricsFontSizeSp", defaults.lyricsFontSizeSp.toDouble()).toFloat().coerceIn(12f, 28f),
                    lyricsFontWeight = obj.optInt("lyricsFontWeight", defaults.lyricsFontWeight).let { w ->
                        when {
                            w <= 425 -> 400
                            w >= 650 -> 700
                            else -> 500
                        }
                    },
                    lyricsTextAlign = obj.optString("lyricsTextAlign", defaults.lyricsTextAlign)
                        .uppercase()
                        .takeIf { it == "LEFT" || it == "CENTER" || it == "RIGHT" }
                        ?: "CENTER",
                    lyricsLineSpacing = obj.optDouble("lyricsLineSpacing", defaults.lyricsLineSpacing.toDouble()).toFloat().coerceIn(1.2f, 1.9f),
                    lyricsTrackOffsetsMs = obj.optJSONObject("lyricsTrackOffsetsMs")?.let { mapObj ->
                        buildMap {
                            val keys = mapObj.keys()
                            while (keys.hasNext()) {
                                val k = keys.next()
                                val id = k.toLongOrNull() ?: continue
                                put(id, mapObj.optLong(k, 0L).coerceIn(-10_000L, 10_000L))
                            }
                        }
                    } ?: emptyMap(),
                    abLoopPreampDb = obj.optDouble("abLoopPreampDb", defaults.abLoopPreampDb.toDouble()).toFloat().coerceIn(-24f, 12f),
                    isVolumeAntiClippingGuardEnabled = obj.optBoolean("isVolumeAntiClippingGuardEnabled", defaults.isVolumeAntiClippingGuardEnabled),
                    isNowPlayingSpectrumEnabled = obj.optBoolean("isNowPlayingSpectrumEnabled", defaults.isNowPlayingSpectrumEnabled),
                    spectrumVisualizerStyle = parseEnum(obj.optString("spectrumVisualizerStyle", defaults.spectrumVisualizerStyle.name), defaults.spectrumVisualizerStyle),
                    spectrumVisualizerDamping = parseEnum(obj.optString("spectrumVisualizerDamping", defaults.spectrumVisualizerDamping.name), defaults.spectrumVisualizerDamping),
                    spectrumVisualizerShowPeaks = obj.optBoolean("spectrumVisualizerShowPeaks", defaults.spectrumVisualizerShowPeaks),
                    isSpectrumColorEnabled = obj.optBoolean("isSpectrumColorEnabled", defaults.isSpectrumColorEnabled),
                    spectrumPresentationMode = parseEnum(
                        obj.optString("spectrumPresentationMode", defaults.spectrumPresentationMode.name),
                        defaults.spectrumPresentationMode
                    ),
                    isNowPlayingArtworkDimEnabled = obj.optBoolean(
                        "isNowPlayingArtworkDimEnabled",
                        defaults.isNowPlayingArtworkDimEnabled
                    ),
                    artworkVisibilityMode = if (obj.has("artworkVisibilityMode")) {
                        parseEnum(obj.optString("artworkVisibilityMode", defaults.artworkVisibilityMode.name), defaults.artworkVisibilityMode)
                    } else {
                        val legacyDim = obj.optBoolean("isNowPlayingArtworkDimEnabled", defaults.isNowPlayingArtworkDimEnabled)
                        if (legacyDim) ArtworkVisibilityMode.DIMMED else ArtworkVisibilityMode.NORMAL
                    },
                    artworkDarknessLevel = obj.optDouble(
                        "artworkDarknessLevel",
                        defaults.artworkDarknessLevel.toDouble()
                    ).toFloat().coerceIn(0f, 1f),
                    isCinencciSoundEnabled = obj.optBoolean(
                        "isCinencciSoundEnabled",
                        obj.optBoolean("isAurisSoundEnabled", defaults.isCinencciSoundEnabled)
                    ),
                    isShakeToShuffleEnabled = obj.optBoolean("isShakeToShuffleEnabled", defaults.isShakeToShuffleEnabled),
                    shakeSensitivity = parseEnum(obj.optString("shakeSensitivity", defaults.shakeSensitivity.name), defaults.shakeSensitivity),
                    isSimpleModeEnabled = obj.optBoolean("isSimpleModeEnabled", defaults.isSimpleModeEnabled)
                )
            } catch (_: Exception) {
                AudiophileSettings()
            }
        }

        private inline fun <reified T : Enum<T>> parseEnum(raw: String, fallback: T): T {
            return try {
                enumValueOf<T>(raw)
            } catch (_: Exception) {
                fallback
            }
        }
    }
}
