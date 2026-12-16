package com.example.audio.dsp

import android.content.Context
import com.example.audio.spatial.SafSpatialConfig
import org.json.JSONArray
import org.json.JSONObject

/**
 * Versioned local persistence store for Studio DSP configuration.
 * Preserves all DSP settings across restarts and when Global DSP is disabled.
 * Guarantees 64-bit Processing defaults to OFF on fresh install.
 */
class DspPreferencesStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): DspSettings {
        var raw = prefs.getString(KEY_DSP_JSON, null)
        if (raw == null) {
            val legacy = appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE)
            raw = legacy.getString(KEY_DSP_JSON, null)
            if (raw != null) {
                val migrated = deserialize(raw)
                saveSettings(migrated)
                val legacyNotes = legacy.getString(KEY_PRESET_NOTES_JSON, null)
                if (legacyNotes != null && !prefs.contains(KEY_PRESET_NOTES_JSON)) {
                    prefs.edit().putString(KEY_PRESET_NOTES_JSON, legacyNotes).apply()
                }
                return migrated
            }
            return DspSettings()
        }
        return deserialize(raw)
    }

    fun saveSettings(settings: DspSettings) {
        val json = serialize(settings)
        prefs.edit()
            .putInt(KEY_SCHEMA_VERSION, CURRENT_SCHEMA_VERSION)
            .putString(KEY_DSP_JSON, json)
            .putLong(KEY_LAST_UPDATED_MS, System.currentTimeMillis())
            .apply()
    }

    fun loadPresetNote(presetKey: String): String {
        if (presetKey.isBlank()) return ""
        val notesJson = prefs.getString(KEY_PRESET_NOTES_JSON, null)
            ?: appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_PRESET_NOTES_JSON, null)
            ?: return ""
        return try {
            JSONObject(notesJson).optString(presetKey, "")
        } catch (_: Exception) {
            ""
        }
    }

    fun loadAllPresetNotes(): Map<String, String> {
        val notesJson = prefs.getString(KEY_PRESET_NOTES_JSON, null)
            ?: appContext.getSharedPreferences(LEGACY_PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_PRESET_NOTES_JSON, null)
            ?: return emptyMap()
        return try {
            val obj = JSONObject(notesJson)
            buildMap {
                obj.keys().forEach { key ->
                    put(key, obj.optString(key, ""))
                }
            }
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun savePresetNote(presetKey: String, note: String) {
        if (presetKey.isBlank()) return
        val existing = try {
            val raw = prefs.getString(KEY_PRESET_NOTES_JSON, null)
            if (raw != null) JSONObject(raw) else JSONObject()
        } catch (_: Exception) {
            JSONObject()
        }
        if (note.isBlank()) {
            existing.remove(presetKey)
        } else {
            existing.put(presetKey, note)
        }
        prefs.edit().putString(KEY_PRESET_NOTES_JSON, existing.toString()).apply()
    }

    fun resetEqBands(current: DspSettings): DspSettings {
        return current.copy(
            isPeqEnabled = true,
            peqBands = defaultPeqBands(),
            activePresetName = "Custom"
        ).also { saveSettings(it) }
    }

    fun resetFirConfiguration(current: DspSettings): DspSettings {
        return current.copy(
            convolution = FirConvolutionConfig(),
            activePresetName = "Custom"
        ).also { saveSettings(it) }
    }

    fun resetDynamicsSettings(current: DspSettings): DspSettings {
        return current.copy(
            dynamics = DynamicsConfig(),
            activePresetName = "Custom"
        ).also { saveSettings(it) }
    }

    fun resetSpatialSettings(current: DspSettings): DspSettings {
        return current.copy(
            crossfeed = CrossfeedConfig(),
            balance = ChannelBalanceConfig(),
            spatial = SpatialConfig(),
            activePresetName = "Custom"
        ).also { saveSettings(it) }
    }

    fun resetHarmonicSettings(current: DspSettings): DspSettings {
        return current.copy(
            harmonic = HarmonicConfig(),
            activePresetName = "Custom"
        ).also { saveSettings(it) }
    }

    fun resetMasteringSettings(current: DspSettings): DspSettings {
        return current.copy(
            replayGain = ReplayGainConfig(),
            dither = DitherConfig(),
            activePresetName = "Custom"
        ).also { saveSettings(it) }
    }

    fun resetSelectedProcessor(current: DspSettings, stage: DspProcessorStage): DspSettings {
        return when (stage) {
            DspProcessorStage.PARAMETRIC_EQ -> resetEqBands(current)
            DspProcessorStage.FIR_CONVOLUTION -> resetFirConfiguration(current)
            DspProcessorStage.DYNAMICS -> resetDynamicsSettings(current)
            DspProcessorStage.SPATIAL -> resetSpatialSettings(current)
            DspProcessorStage.HARMONIC -> resetHarmonicSettings(current)
            DspProcessorStage.MASTERING -> resetMasteringSettings(current)
            DspProcessorStage.ANALYSIS -> current
        }
    }

    fun resetAllToDefaults(): DspSettings {
        return DspSettings().also { saveSettings(it) }
    }

    companion object {
        const val PREFS_NAME = "cinencci_studio_dsp_config_v1"
        private const val LEGACY_PREFS_NAME = "auris_studio_dsp_config_v1"
        const val KEY_SCHEMA_VERSION = "schema_version"
        const val KEY_DSP_JSON = "dsp_settings_json"
        const val KEY_PRESET_NOTES_JSON = "dsp_preset_notes_json"
        const val KEY_LAST_UPDATED_MS = "last_updated_ms"
        const val CURRENT_SCHEMA_VERSION = 1

        fun serialize(settings: DspSettings): String {
            return JSONObject().apply {
                put("schemaVersion", CURRENT_SCHEMA_VERSION)
                put("isMasterDspEnabled", settings.isMasterDspEnabled)
                put("is64BitProcessingEnabled", settings.is64BitProcessingEnabled)
                put("isPeqEnabled", settings.isPeqEnabled)
                put("activePresetId", settings.activePresetId)
                put("activePresetName", settings.activePresetName)

                val bandsArray = JSONArray()
                settings.peqBands.forEach { b ->
                    bandsArray.put(
                        JSONObject().apply {
                            put("bandIndex", b.bandIndex)
                            put("freqHz", b.freqHz.toDouble())
                            put("gainDb", b.gainDb.toDouble())
                            put("qFactor", b.qFactor.toDouble())
                            put("filterType", b.filterType.name)
                            put("isEnabled", b.isEnabled)
                            put("slopeDbPerOct", b.slopeDbPerOct)
                        }
                    )
                }
                put("peqBands", bandsArray)

                put("convolution", JSONObject().apply {
                    put("isEnabled", settings.convolution.isEnabled)
                    put("profileName", settings.convolution.profileName)
                    put("impulseLengthMs", settings.convolution.impulseLengthMs)
                    put("wetDryMix", settings.convolution.wetDryMix.toDouble())
                    if (settings.convolution.customIrUri != null) put("customIrUri", settings.convolution.customIrUri)
                    if (settings.convolution.customIrName != null) put("customIrName", settings.convolution.customIrName)
                    put("preGainDb", settings.convolution.preGainDb.toDouble())
                })

                put("crossfeed", JSONObject().apply {
                    put("isEnabled", settings.crossfeed.isEnabled)
                    put("modelName", settings.crossfeed.modelName)
                    put("cutoffFreqHz", settings.crossfeed.cutoffFreqHz)
                    put("crossfeedLevelDb", settings.crossfeed.crossfeedLevelDb.toDouble())
                })

                put("balance", JSONObject().apply {
                    put("balanceTrimDb", settings.balance.balanceTrimDb.toDouble())
                })

                put("replayGain", JSONObject().apply {
                    put("isEnabled", settings.replayGain.isEnabled)
                    put("mode", settings.replayGain.mode)
                    put("preampGainDb", settings.replayGain.preampGainDb.toDouble())
                    put("preventClipping", settings.replayGain.preventClipping)
                })

                put("dynamics", JSONObject().apply {
                    put("isEnabled", settings.dynamics.isEnabled)
                    put("thresholdDb", settings.dynamics.thresholdDb.toDouble())
                    put("ratio", settings.dynamics.ratio.toDouble())
                    put("attackMs", settings.dynamics.attackMs.toDouble())
                    put("releaseMs", settings.dynamics.releaseMs.toDouble())
                    put("makeupGainDb", settings.dynamics.makeupGainDb.toDouble())
                    put("limiterEnabled", settings.dynamics.limiterEnabled)
                    put("limiterCeilingDb", settings.dynamics.limiterCeilingDb.toDouble())
                })

                put("spatial", JSONObject().apply {
                    put("stereoWidth", settings.spatial.stereoWidth.toDouble())
                    put("midSideBalanceDb", settings.spatial.midSideBalanceDb.toDouble())
                    put("isMonoFold", settings.spatial.isMonoFold)
                    put("invertRightPolarity", settings.spatial.invertRightPolarity)
                    put("safEnabled", settings.spatial.safEnabled)
                    val saf = settings.spatial.safConfig
                    put("safConfig", JSONObject().apply {
                        put("modeCode", saf.modeCode)
                        put("hrtfInterpolationEnabled", saf.hrtfInterpolationEnabled)
                        put("virtualLayoutCode", saf.virtualLayoutCode)
                        put("virtualSpeakerBinauralOut", saf.virtualSpeakerBinauralOut)
                        put("speakerAngleDeg", saf.speakerAngleDeg.toDouble())
                        put("speakerSeparation", saf.speakerSeparation.toDouble())
                        put("phantomCenterGain", saf.phantomCenterGain.toDouble())
                        put("surroundLayoutCode", saf.surroundLayoutCode)
                        put("surroundUseBinauralForStereoOut", saf.surroundUseBinauralForStereoOut)
                        put("surroundAllowPhysicalMultichannel", saf.surroundAllowPhysicalMultichannel)
                        put("ambisonicsOrder", saf.ambisonicsOrder)
                        put("ambisonicsChannelOrderCode", saf.ambisonicsChannelOrderCode)
                        put("ambisonicsNormCode", saf.ambisonicsNormCode)
                        put("ambisonicsDecodeToBinaural", saf.ambisonicsDecodeToBinaural)
                        put("sceneYawDeg", saf.sceneYawDeg.toDouble())
                        put("scenePitchDeg", saf.scenePitchDeg.toDouble())
                        put("sceneRollDeg", saf.sceneRollDeg.toDouble())
                        put("azimuthOffsetDeg", saf.azimuthOffsetDeg.toDouble())
                        put("elevationOffsetDeg", saf.elevationOffsetDeg.toDouble())
                        put("sourceDistanceMeters", saf.sourceDistanceMeters.toDouble())
                        put("stereoSpread", saf.stereoSpread.toDouble())
                        put("roomEnabled", saf.roomEnabled)
                        put("roomSize", saf.roomSize.toDouble())
                        put("roomAbsorption", saf.roomAbsorption.toDouble())
                        put("roomReverbTimeSec", saf.roomReverbTimeSec.toDouble())
                        put("roomWetDryMix", saf.roomWetDryMix.toDouble())
                        put("headTrackingEnabled", saf.headTrackingEnabled)
                        put("customSofaDisplayName", saf.customSofaDisplayName)
                    })
                })

                put("harmonic", JSONObject().apply {
                    put("isEnabled", settings.harmonic.isEnabled)
                    put("drive", settings.harmonic.drive.toDouble())
                    put("evenHarmonicBias", settings.harmonic.evenHarmonicBias.toDouble())
                    put("wetDryMix", settings.harmonic.wetDryMix.toDouble())
                })

                put("dither", JSONObject().apply {
                    put("mode", settings.dither.mode)
                })
            }.toString()
        }

        fun deserialize(jsonString: String): DspSettings {
            return try {
                val obj = JSONObject(jsonString)
                val defaults = DspSettings()

                val bandsJson = obj.optJSONArray("peqBands")
                val bands = if (bandsJson != null && bandsJson.length() > 0) {
                    (0 until bandsJson.length()).mapNotNull { idx ->
                        val bObj = bandsJson.optJSONObject(idx) ?: return@mapNotNull null
                        val typeStr = bObj.optString("filterType", PeqFilterType.PEAKING.name)
                        val filterType = try {
                            enumValueOf<PeqFilterType>(typeStr)
                        } catch (_: Exception) {
                            PeqFilterType.PEAKING
                        }
                        PeqBand(
                            bandIndex = bObj.optInt("bandIndex", idx),
                            freqHz = bObj.optDouble("freqHz", 1000.0).toFloat().coerceIn(20f, 22500f),
                            gainDb = bObj.optDouble("gainDb", 0.0).toFloat().coerceIn(-60f, 60f),
                            qFactor = bObj.optDouble("qFactor", 1.41).toFloat().coerceIn(0.1f, 12f),
                            filterType = filterType,
                            isEnabled = bObj.optBoolean("isEnabled", true),
                            slopeDbPerOct = if (bObj.optInt("slopeDbPerOct", 12) == 24) 24 else 12
                        )
                    }.ifEmpty { defaults.peqBands }
                } else {
                    defaults.peqBands
                }

                val convObj = obj.optJSONObject("convolution")
                val convolution = if (convObj != null) {
                    FirConvolutionConfig(
                        isEnabled = convObj.optBoolean("isEnabled", false),
                        profileName = convObj.optString("profileName", defaults.convolution.profileName),
                        impulseLengthMs = convObj.optInt("impulseLengthMs", 120),
                        wetDryMix = convObj.optDouble("wetDryMix", 1.0).toFloat().coerceIn(0f, 1f),
                        customIrUri = convObj.optString("customIrUri", "").takeIf { it.isNotBlank() },
                        customIrName = convObj.optString("customIrName", "").takeIf { it.isNotBlank() },
                        preGainDb = convObj.optDouble("preGainDb", 0.0).toFloat().coerceIn(-60f, 60f)
                    )
                } else defaults.convolution

                val cfObj = obj.optJSONObject("crossfeed")
                val crossfeed = if (cfObj != null) {
                    CrossfeedConfig(
                        isEnabled = cfObj.optBoolean("isEnabled", false),
                        modelName = cfObj.optString("modelName", defaults.crossfeed.modelName),
                        cutoffFreqHz = cfObj.optInt("cutoffFreqHz", 700).coerceIn(250, 2000),
                        crossfeedLevelDb = cfObj.optDouble("crossfeedLevelDb", -6.0).toFloat().coerceIn(-12f, -1f)
                    )
                } else defaults.crossfeed

                val balObj = obj.optJSONObject("balance")
                val balance = if (balObj != null) {
                    ChannelBalanceConfig(
                        balanceTrimDb = balObj.optDouble("balanceTrimDb", 0.0).toFloat().coerceIn(-6f, 6f)
                    )
                } else defaults.balance

                val rgObj = obj.optJSONObject("replayGain")
                val replayGain = if (rgObj != null) {
                    ReplayGainConfig(
                        isEnabled = rgObj.optBoolean("isEnabled", false),
                        mode = rgObj.optString("mode", "Track Mode"),
                        preampGainDb = rgObj.optDouble("preampGainDb", 0.0).toFloat().coerceIn(-60f, 12f),
                        preventClipping = rgObj.optBoolean("preventClipping", false)
                    )
                } else defaults.replayGain

                val dynObj = obj.optJSONObject("dynamics")
                val dynamics = if (dynObj != null) {
                    DynamicsConfig(
                        isEnabled = dynObj.optBoolean("isEnabled", false),
                        thresholdDb = dynObj.optDouble("thresholdDb", -18.0).toFloat().coerceIn(-48f, 0f),
                        ratio = dynObj.optDouble("ratio", 2.2).toFloat().coerceIn(1f, 20f),
                        attackMs = dynObj.optDouble("attackMs", 12.0).toFloat().coerceIn(1f, 150f),
                        releaseMs = dynObj.optDouble("releaseMs", 140.0).toFloat().coerceIn(10f, 1000f),
                        makeupGainDb = dynObj.optDouble("makeupGainDb", 0.0).toFloat().coerceIn(0f, 12f),
                        limiterEnabled = dynObj.optBoolean("limiterEnabled", false),
                        limiterCeilingDb = dynObj.optDouble("limiterCeilingDb", -0.3).toFloat().coerceIn(-6f, 0f)
                    )
                } else defaults.dynamics

                val spaObj = obj.optJSONObject("spatial")
                val spatial = if (spaObj != null) {
                    val safObj = spaObj.optJSONObject("safConfig")
                    val safCfg = if (safObj != null) {
                        SafSpatialConfig(
                            modeCode = safObj.optInt("modeCode", 0).coerceIn(0, 6),
                            hrtfInterpolationEnabled = safObj.optBoolean("hrtfInterpolationEnabled", true),
                            virtualLayoutCode = safObj.optInt("virtualLayoutCode", 0).coerceIn(0, 1),
                            virtualSpeakerBinauralOut = safObj.optBoolean("virtualSpeakerBinauralOut", true),
                            speakerAngleDeg = safObj.optDouble("speakerAngleDeg", 30.0).toFloat().coerceIn(10f, 60f),
                            speakerSeparation = safObj.optDouble("speakerSeparation", 1.0).toFloat().coerceIn(0.5f, 2f),
                            phantomCenterGain = safObj.optDouble("phantomCenterGain", 1.0).toFloat().coerceIn(0f, 2f),
                            surroundLayoutCode = safObj.optInt("surroundLayoutCode", 0).coerceIn(0, 1),
                            surroundUseBinauralForStereoOut = safObj.optBoolean("surroundUseBinauralForStereoOut", true),
                            surroundAllowPhysicalMultichannel = safObj.optBoolean("surroundAllowPhysicalMultichannel", false),
                            ambisonicsOrder = safObj.optInt("ambisonicsOrder", 1).coerceIn(1, 3),
                            ambisonicsChannelOrderCode = safObj.optInt("ambisonicsChannelOrderCode", 0).coerceIn(0, 1),
                            ambisonicsNormCode = safObj.optInt("ambisonicsNormCode", 1).coerceIn(0, 2),
                            ambisonicsDecodeToBinaural = safObj.optBoolean("ambisonicsDecodeToBinaural", true),
                            sceneYawDeg = safObj.optDouble("sceneYawDeg", 0.0).toFloat().coerceIn(-180f, 180f),
                            scenePitchDeg = safObj.optDouble("scenePitchDeg", 0.0).toFloat().coerceIn(-90f, 90f),
                            sceneRollDeg = safObj.optDouble("sceneRollDeg", 0.0).toFloat().coerceIn(-180f, 180f),
                            azimuthOffsetDeg = safObj.optDouble("azimuthOffsetDeg", 0.0).toFloat().coerceIn(-180f, 180f),
                            elevationOffsetDeg = safObj.optDouble("elevationOffsetDeg", 0.0).toFloat().coerceIn(-90f, 90f),
                            sourceDistanceMeters = safObj.optDouble("sourceDistanceMeters", 1.5).toFloat().coerceIn(0.3f, 8f),
                            stereoSpread = safObj.optDouble("stereoSpread", 1.0).toFloat().coerceIn(0f, 2f),
                            roomEnabled = safObj.optBoolean("roomEnabled", false),
                            roomSize = safObj.optDouble("roomSize", 0.45).toFloat().coerceIn(0f, 1f),
                            roomAbsorption = safObj.optDouble("roomAbsorption", 0.40).toFloat().coerceIn(0.05f, 0.95f),
                            roomReverbTimeSec = safObj.optDouble("roomReverbTimeSec", 0.65).toFloat().coerceIn(0.1f, 3f),
                            roomWetDryMix = safObj.optDouble("roomWetDryMix", 0.25).toFloat().coerceIn(0f, 1f),
                            headTrackingEnabled = safObj.optBoolean("headTrackingEnabled", false),
                            customSofaDisplayName = safObj.optString("customSofaDisplayName", "")
                        )
                    } else SafSpatialConfig()
                    SpatialConfig(
                        stereoWidth = spaObj.optDouble("stereoWidth", 1.0).toFloat().coerceIn(0f, 2f),
                        midSideBalanceDb = spaObj.optDouble("midSideBalanceDb", 0.0).toFloat().coerceIn(-6f, 6f),
                        isMonoFold = spaObj.optBoolean("isMonoFold", false),
                        invertRightPolarity = spaObj.optBoolean("invertRightPolarity", false),
                        safEnabled = spaObj.optBoolean("safEnabled", false),
                        safConfig = safCfg
                    )
                } else defaults.spatial

                val harmObj = obj.optJSONObject("harmonic")
                val harmonic = if (harmObj != null) {
                    HarmonicConfig(
                        isEnabled = harmObj.optBoolean("isEnabled", false),
                        drive = harmObj.optDouble("drive", 0.25).toFloat().coerceIn(0f, 1f),
                        evenHarmonicBias = harmObj.optDouble("evenHarmonicBias", 0.65).toFloat().coerceIn(0f, 1f),
                        wetDryMix = harmObj.optDouble("wetDryMix", 0.45).toFloat().coerceIn(0f, 1f)
                    )
                } else defaults.harmonic

                val ditherObj = obj.optJSONObject("dither")
                val dither = if (ditherObj != null) {
                    DitherConfig(mode = ditherObj.optString("mode", "TPDF"))
                } else defaults.dither

                DspSettings(
                    isMasterDspEnabled = obj.optBoolean("isMasterDspEnabled", false),
                    is64BitProcessingEnabled = obj.optBoolean("is64BitProcessingEnabled", false),
                    isPeqEnabled = obj.optBoolean("isPeqEnabled", true),
                    peqBands = bands,
                    convolution = convolution,
                    crossfeed = crossfeed,
                    balance = balance,
                    replayGain = replayGain,
                    dynamics = dynamics,
                    spatial = spatial,
                    harmonic = harmonic,
                    dither = dither,
                    activePresetId = obj.optLong("activePresetId", 0L),
                    activePresetName = obj.optString("activePresetName", defaults.activePresetName)
                )
            } catch (_: Exception) {
                DspSettings()
            }
        }
    }
}
