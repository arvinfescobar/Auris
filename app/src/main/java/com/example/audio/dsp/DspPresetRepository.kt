package com.example.audio.dsp

import com.example.audio.spatial.SafSpatialConfig
import com.example.data.db.DspPresetDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlin.math.abs

class DspPresetRepository(private val dspPresetDao: DspPresetDao) {

    val allPresets: Flow<List<DspPresetEntity>> = dspPresetDao.getAllPresets()

    suspend fun seedBuiltInPresetsIfEmpty() = withContext(Dispatchers.IO) {
        if (dspPresetDao.getCount() == 0) {
            builtInPresets().forEach { dspPresetDao.insertPreset(it) }
        }
    }

    /**
     * Syncs updated built-in PEQ/FIR preset headroom compensations into Room without touching
     * user-saved custom presets (`isBuiltIn == false`), preserving userNotes and IDs.
     */
    suspend fun syncBuiltInPresets() = withContext(Dispatchers.IO) {
        val existing = dspPresetDao.getAllPresetsOnce()
        val existingBuiltInByName = existing.filter { it.isBuiltIn }.associateBy { it.name }
        builtInPresets().forEach { canonical ->
            val current = existingBuiltInByName[canonical.name]
            if (current == null) {
                dspPresetDao.insertPreset(canonical)
            } else {
                val updated = canonical.copy(
                    id = current.id,
                    userNotes = current.userNotes
                )
                if (updated != current) {
                    dspPresetDao.updatePreset(updated)
                }
            }
        }
    }

    suspend fun restoreFactoryPresets() = withContext(Dispatchers.IO) {
        dspPresetDao.deleteAllBuiltInPresets()
        builtInPresets().forEach { dspPresetDao.insertPreset(it) }
    }

    suspend fun saveCustomPreset(
        name: String,
        category: String = "Custom",
        settings: DspSettings,
        notes: String = ""
    ): Long = withContext(Dispatchers.IO) {
        val safeName = ensureNonBuiltInName(name.trim().ifEmpty { "Custom Preset" })
        val gains = settings.peqBands.joinToString(",") { "%.1f".format(it.gainDb) }
        val freqs = settings.peqBands.joinToString(",") { "%.0f".format(it.freqHz) }
        val qs = settings.peqBands.joinToString(",") { "%.2f".format(it.qFactor) }
        val types = settings.peqBands.joinToString(",") { it.filterType.name }
        val slopes = settings.peqBands.joinToString(",") { it.slopeDbPerOct.toString() }
        val enableds = settings.peqBands.joinToString(",") { it.isEnabled.toString() }

        val entity = DspPresetEntity(
            name = safeName,
            category = category,
            isBuiltIn = false,
            is64Bit = settings.is64BitProcessingEnabled,
            peqGainsCsv = gains,
            peqFreqsCsv = freqs,
            peqQsCsv = qs,
            peqTypesCsv = types,
            peqSlopesCsv = slopes,
            peqEnabledCsv = enableds,
            convolutionProfile = if (settings.convolution.isEnabled) settings.convolution.profileName else "Bypass",
            convolutionWetDry = settings.convolution.wetDryMix,
            crossfeedEnabled = settings.crossfeed.isEnabled,
            crossfeedCutoffHz = settings.crossfeed.cutoffFreqHz,
            crossfeedLevelDb = settings.crossfeed.crossfeedLevelDb,
            balanceTrimDb = settings.balance.balanceTrimDb,
            replayGainEnabled = settings.replayGain.isEnabled,
            replayGainPreampDb = settings.replayGain.preampGainDb,
            replayGainPreventClipping = settings.replayGain.preventClipping,
            dynamicsEnabled = settings.dynamics.isEnabled,
            dynamicsThresholdDb = settings.dynamics.thresholdDb,
            dynamicsRatio = settings.dynamics.ratio,
            dynamicsAttackMs = settings.dynamics.attackMs,
            dynamicsReleaseMs = settings.dynamics.releaseMs,
            dynamicsMakeupDb = settings.dynamics.makeupGainDb,
            dynamicsLimiterEnabled = settings.dynamics.limiterEnabled,
            dynamicsLimiterCeilingDb = settings.dynamics.limiterCeilingDb,
            spatialWidth = settings.spatial.stereoWidth,
            spatialMidSideDb = settings.spatial.midSideBalanceDb,
            spatialMonoFold = settings.spatial.isMonoFold,
            spatialInvertRight = settings.spatial.invertRightPolarity,
            harmonicEnabled = settings.harmonic.isEnabled,
            harmonicDrive = settings.harmonic.drive,
            harmonicEvenBias = settings.harmonic.evenHarmonicBias,
            harmonicWetDry = settings.harmonic.wetDryMix,
            userNotes = notes,
            spatialSafEnabled = settings.spatial.safEnabled,
            spatialSafMode = settings.spatial.safConfig.modeCode,
            spatialVirtualLayout = settings.spatial.safConfig.virtualLayoutCode,
            spatialSpeakerAngleDeg = settings.spatial.safConfig.speakerAngleDeg,
            spatialSpeakerSeparation = settings.spatial.safConfig.speakerSeparation,
            spatialSurroundLayout = settings.spatial.safConfig.surroundLayoutCode,
            spatialAmbiOrder = settings.spatial.safConfig.ambisonicsOrder,
            spatialAmbiChannelOrder = settings.spatial.safConfig.ambisonicsChannelOrderCode,
            spatialAmbiNorm = settings.spatial.safConfig.ambisonicsNormCode,
            spatialAzimuthDeg = settings.spatial.safConfig.azimuthOffsetDeg,
            spatialElevationDeg = settings.spatial.safConfig.elevationOffsetDeg,
            spatialDistanceMeters = settings.spatial.safConfig.sourceDistanceMeters,
            spatialRoomEnabled = settings.spatial.safConfig.roomEnabled,
            spatialRoomSize = settings.spatial.safConfig.roomSize,
            spatialRoomAbsorption = settings.spatial.safConfig.roomAbsorption,
            spatialRoomReverbTimeSec = settings.spatial.safConfig.roomReverbTimeSec,
            spatialRoomWetDry = settings.spatial.safConfig.roomWetDryMix,
            spatialHrtfInterp = settings.spatial.safConfig.hrtfInterpolationEnabled,
            spatialHeadTracking = settings.spatial.safConfig.headTrackingEnabled,
            spatialSofaName = settings.spatial.safConfig.customSofaDisplayName
        )
        dspPresetDao.insertPreset(entity)
    }

    suspend fun renameCustomPreset(id: Long, newName: String) = withContext(Dispatchers.IO) {
        val existing = dspPresetDao.getPresetById(id) ?: return@withContext
        if (existing.isBuiltIn) return@withContext
        val safeName = ensureNonBuiltInName(newName.trim().ifEmpty { return@withContext })
        dspPresetDao.renameCustomPreset(id, safeName)
    }

    suspend fun duplicatePreset(source: DspPresetEntity, newName: String): Long = withContext(Dispatchers.IO) {
        val safeName = ensureNonBuiltInName(newName.trim().ifEmpty { "${source.name} Copy" })
        val copy = source.copy(
            id = 0,
            name = safeName,
            category = if (source.isBuiltIn) "Custom" else source.category,
            isBuiltIn = false,
            is64Bit = false
        )
        dspPresetDao.insertPreset(copy)
    }

    suspend fun updatePresetNotes(id: Long, notes: String) = withContext(Dispatchers.IO) {
        dspPresetDao.updatePresetNotes(id, notes)
    }

    suspend fun deleteCustomPreset(id: Long) = withContext(Dispatchers.IO) {
        dspPresetDao.deletePreset(id)
    }

    /**
     * Applies a preset cleanly to current DSP settings.
     * IMPORTANT: Never alters `is64BitProcessingEnabled` (preserves user's explicit 64-bit choice).
     */
    fun applyPresetToSettings(entity: DspPresetEntity, currentSettings: DspSettings): DspSettings {
        return resolvePresetSettings(entity, currentSettings)
    }

    companion object {
        fun resolvePresetSettings(entity: DspPresetEntity, currentSettings: DspSettings): DspSettings {
            val gains = entity.peqGainsCsv.split(",").mapNotNull { it.trim().toFloatOrNull() }
            val freqs = entity.peqFreqsCsv.split(",").mapNotNull { it.trim().toFloatOrNull() }
            val qs = entity.peqQsCsv.split(",").mapNotNull { it.trim().toFloatOrNull() }
            val types = entity.peqTypesCsv.split(",").map { it.trim() }
            val slopes = entity.peqSlopesCsv.split(",").map { it.trim().toIntOrNull() }
            val enableds = entity.peqEnabledCsv.split(",").map { it.trim().toBooleanStrictOrNull() }

            val bandCount = maxOf(gains.size, freqs.size, qs.size).coerceAtLeast(1)
            val defaults = defaultPeqBands()
            val updatedBands = (0 until bandCount).map { idx ->
                val existing = defaults.getOrNull(idx) ?: currentSettings.peqBands.getOrNull(idx)
                val freq = freqs.getOrNull(idx) ?: existing?.freqHz ?: 1000f
                val gain = gains.getOrNull(idx) ?: 0f
                val q = qs.getOrNull(idx) ?: existing?.qFactor ?: 1.41f
                val parsedType = types.getOrNull(idx)?.takeIf { it.isNotBlank() }?.let { raw ->
                    try { enumValueOf<PeqFilterType>(raw) } catch (_: Exception) { null }
                }
                val filterType = parsedType ?: existing?.filterType ?: when {
                    idx == 0 && bandCount >= 3 -> PeqFilterType.LOW_SHELF
                    idx == bandCount - 1 && bandCount >= 3 -> PeqFilterType.HIGH_SHELF
                    else -> PeqFilterType.PEAKING
                }
                val slope = slopes.getOrNull(idx)?.let { if (it == 24) 24 else 12 } ?: 12
                val isEn = enableds.getOrNull(idx) ?: true
                PeqBand(
                    bandIndex = idx,
                    freqHz = freq.coerceIn(20f, 22500f),
                    gainDb = gain.coerceIn(-60f, 60f),
                    qFactor = q.coerceIn(0.1f, 12f),
                    filterType = filterType,
                    isEnabled = isEn,
                    slopeDbPerOct = slope
                )
            }

            val hasFir = entity.convolutionProfile.isNotBlank() && !entity.convolutionProfile.equals("Bypass", ignoreCase = true)
            return currentSettings.copy(
                isMasterDspEnabled = true,
                is64BitProcessingEnabled = currentSettings.is64BitProcessingEnabled,
                isPeqEnabled = true,
                peqBands = updatedBands,
                convolution = currentSettings.convolution.copy(
                    isEnabled = hasFir,
                    profileName = if (hasFir) entity.convolutionProfile else "Harman In-Ear 2019v2 Target",
                    wetDryMix = entity.convolutionWetDry.coerceIn(0f, 1f),
                    customIrUri = null,
                    customIrName = null
                ),
                crossfeed = currentSettings.crossfeed.copy(
                    isEnabled = entity.crossfeedEnabled,
                    cutoffFreqHz = entity.crossfeedCutoffHz.coerceIn(250, 2000),
                    crossfeedLevelDb = entity.crossfeedLevelDb.coerceIn(-12f, -1f)
                ),
                balance = currentSettings.balance.copy(
                    balanceTrimDb = entity.balanceTrimDb.coerceIn(-6f, 6f)
                ),
                replayGain = currentSettings.replayGain.copy(
                    isEnabled = entity.replayGainEnabled || abs(entity.replayGainPreampDb) > 0.01f,
                    preampGainDb = entity.replayGainPreampDb.coerceIn(-60f, 12f),
                    preventClipping = entity.replayGainPreventClipping
                ),
                dynamics = DynamicsConfig(
                    isEnabled = entity.dynamicsEnabled,
                    thresholdDb = entity.dynamicsThresholdDb,
                    ratio = entity.dynamicsRatio,
                    attackMs = entity.dynamicsAttackMs,
                    releaseMs = entity.dynamicsReleaseMs,
                    makeupGainDb = entity.dynamicsMakeupDb,
                    limiterEnabled = entity.dynamicsLimiterEnabled,
                    limiterCeilingDb = entity.dynamicsLimiterCeilingDb
                ),
                spatial = SpatialConfig(
                    stereoWidth = entity.spatialWidth,
                    midSideBalanceDb = entity.spatialMidSideDb,
                    isMonoFold = entity.spatialMonoFold,
                    invertRightPolarity = entity.spatialInvertRight,
                    safEnabled = entity.spatialSafEnabled,
                    safConfig = currentSettings.spatial.safConfig.copy(
                        modeCode = entity.spatialSafMode.coerceIn(0, 5),
                        hrtfInterpolationEnabled = entity.spatialHrtfInterp,
                        virtualLayoutCode = entity.spatialVirtualLayout.coerceIn(0, 1),
                        speakerAngleDeg = entity.spatialSpeakerAngleDeg.coerceIn(10f, 60f),
                        speakerSeparation = entity.spatialSpeakerSeparation.coerceIn(0.5f, 2f),
                        surroundLayoutCode = entity.spatialSurroundLayout.coerceIn(0, 1),
                        ambisonicsOrder = entity.spatialAmbiOrder.coerceIn(1, 3),
                        ambisonicsChannelOrderCode = entity.spatialAmbiChannelOrder.coerceIn(0, 1),
                        ambisonicsNormCode = entity.spatialAmbiNorm.coerceIn(0, 2),
                        azimuthOffsetDeg = entity.spatialAzimuthDeg.coerceIn(-180f, 180f),
                        elevationOffsetDeg = entity.spatialElevationDeg.coerceIn(-90f, 90f),
                        sourceDistanceMeters = entity.spatialDistanceMeters.coerceIn(0.3f, 8f),
                        roomEnabled = entity.spatialRoomEnabled,
                        roomSize = entity.spatialRoomSize.coerceIn(0f, 1f),
                        roomAbsorption = entity.spatialRoomAbsorption.coerceIn(0.05f, 0.95f),
                        roomReverbTimeSec = entity.spatialRoomReverbTimeSec.coerceIn(0.1f, 3f),
                        roomWetDryMix = entity.spatialRoomWetDry.coerceIn(0f, 1f),
                        headTrackingEnabled = entity.spatialHeadTracking,
                        customSofaDisplayName = entity.spatialSofaName
                    )
                ),
                harmonic = HarmonicConfig(
                    isEnabled = entity.harmonicEnabled,
                    drive = entity.harmonicDrive,
                    evenHarmonicBias = entity.harmonicEvenBias,
                    wetDryMix = entity.harmonicWetDry
                ),
                activePresetId = entity.id,
                activePresetName = entity.name
            )
        }

        private val builtInNames = setOf(
            "Flat / Reference Bypass",
            "Harman IE 2019v2 Target",
            "HD650 Acoustic Warmth",
            "Planar Magnetic Sub-Bass",
            "300B Triode Tube Saturation",
            "Late Night Intimacy"
        )

        private fun ensureNonBuiltInName(candidate: String): String {
            return if (builtInNames.any { it.equals(candidate, ignoreCase = true) }) {
                "$candidate (Custom)"
            } else {
                candidate
            }
        }

        fun builtInPresets(): List<DspPresetEntity> = listOf(
            DspPresetEntity(
                name = "Flat / Reference Bypass",
                category = "Reference",
                isBuiltIn = true,
                is64Bit = false,
                peqGainsCsv = "0.0,0.0,0.0,0.0,0.0,0.0,0.0",
                peqFreqsCsv = "20,125,500,1000,2000,6000,18000",
                peqQsCsv = "0.71,1.41,1.41,1.41,1.41,1.41,0.71",
                peqTypesCsv = "LOW_SHELF,PEAKING,PEAKING,PEAKING,PEAKING,PEAKING,HIGH_SHELF",
                convolutionProfile = "Bypass",
                crossfeedEnabled = false,
                crossfeedLevelDb = -6.0f,
                balanceTrimDb = 0.0f,
                replayGainEnabled = false,
                replayGainPreampDb = 0.0f
            ),
            DspPresetEntity(
                name = "Harman IE 2019v2 Target",
                category = "Tonal",
                isBuiltIn = true,
                is64Bit = false,
                peqGainsCsv = "4.8,-1.2,0.0,0.0,3.0,1.0,-1.2",
                peqFreqsCsv = "35,200,500,1000,3000,6500,16000",
                peqQsCsv = "0.71,0.90,1.41,1.41,1.35,1.41,0.71",
                peqTypesCsv = "LOW_SHELF,PEAKING,PEAKING,PEAKING,PEAKING,PEAKING,HIGH_SHELF",
                convolutionProfile = "Bypass",
                crossfeedEnabled = false,
                crossfeedLevelDb = -6.0f,
                balanceTrimDb = 0.0f,
                replayGainEnabled = true,
                replayGainPreampDb = -5.0f,
                replayGainPreventClipping = true
            ),
            DspPresetEntity(
                name = "HD650 Acoustic Warmth",
                category = "Headphone",
                isBuiltIn = true,
                is64Bit = false,
                peqGainsCsv = "4.8,-1.2,0.0,0.0,1.2,1.5,0.5",
                peqFreqsCsv = "60,180,500,1000,3200,6000,16000",
                peqQsCsv = "0.68,1.05,1.41,1.41,1.20,1.40,0.71",
                peqTypesCsv = "LOW_SHELF,PEAKING,PEAKING,PEAKING,PEAKING,PEAKING,HIGH_SHELF",
                convolutionProfile = "Bypass",
                crossfeedEnabled = true,
                crossfeedCutoffHz = 700,
                crossfeedLevelDb = -4.5f,
                balanceTrimDb = 0.0f,
                replayGainEnabled = true,
                replayGainPreampDb = -5.5f,
                replayGainPreventClipping = true
            ),
            DspPresetEntity(
                name = "Planar Magnetic Sub-Bass",
                category = "Headphone",
                isBuiltIn = true,
                is64Bit = false,
                peqGainsCsv = "5.0,1.2,0.0,-0.5,1.5,-1.8,1.2",
                peqFreqsCsv = "45,120,500,1000,2500,5500,16000",
                peqQsCsv = "0.71,0.95,1.41,1.41,1.41,2.20,0.71",
                peqTypesCsv = "LOW_SHELF,PEAKING,PEAKING,PEAKING,PEAKING,PEAKING,HIGH_SHELF",
                convolutionProfile = "Bypass",
                crossfeedEnabled = false,
                crossfeedLevelDb = -6.0f,
                balanceTrimDb = 0.0f,
                replayGainEnabled = true,
                replayGainPreampDb = -6.0f,
                replayGainPreventClipping = true
            ),
            DspPresetEntity(
                name = "300B Triode Tube Saturation",
                category = "Creative",
                isBuiltIn = true,
                is64Bit = false,
                peqGainsCsv = "1.8,0.8,0.0,0.0,0.6,-0.9,-1.8",
                peqFreqsCsv = "50,240,500,1000,2200,5000,16000",
                peqQsCsv = "0.71,1.15,1.41,1.41,1.30,1.20,0.71",
                peqTypesCsv = "LOW_SHELF,PEAKING,PEAKING,PEAKING,PEAKING,PEAKING,HIGH_SHELF",
                convolutionProfile = "Bypass",
                crossfeedEnabled = false,
                crossfeedLevelDb = -6.0f,
                balanceTrimDb = 0.0f,
                replayGainEnabled = true,
                replayGainPreampDb = -2.5f,
                replayGainPreventClipping = true,
                harmonicEnabled = false,
                harmonicDrive = 0.28f,
                harmonicEvenBias = 0.72f,
                harmonicWetDry = 0.45f
            ),
            DspPresetEntity(
                name = "Late Night Intimacy",
                category = "Spatial",
                isBuiltIn = true,
                is64Bit = false,
                peqGainsCsv = "4.0,1.4,0.0,0.5,1.2,-0.5,2.0",
                peqFreqsCsv = "40,120,500,1000,2500,6000,16000",
                peqQsCsv = "0.71,1.10,1.41,1.41,1.35,1.41,0.71",
                peqTypesCsv = "LOW_SHELF,PEAKING,PEAKING,PEAKING,PEAKING,PEAKING,HIGH_SHELF",
                convolutionProfile = "Bypass",
                crossfeedEnabled = true,
                crossfeedCutoffHz = 650,
                crossfeedLevelDb = -7.0f,
                balanceTrimDb = 0.0f,
                replayGainEnabled = true,
                replayGainPreampDb = -5.5f,
                replayGainPreventClipping = true,
                dynamicsEnabled = true,
                dynamicsThresholdDb = -18.0f,
                dynamicsRatio = 2.2f,
                dynamicsAttackMs = 15.0f,
                dynamicsReleaseMs = 160.0f,
                dynamicsMakeupDb = 0.0f,
                dynamicsLimiterEnabled = true,
                dynamicsLimiterCeilingDb = -0.5f
            )
        )

        fun getDocumentationForPreset(preset: DspPresetEntity): DspPresetDocumentation {
            return when (preset.name) {
                "Flat / Reference Bypass" -> DspPresetDocumentation(
                    presetName = preset.name,
                    category = "Reference",
                    basisClassification = "Unity Reference / Digital Identity",
                    purpose = "Zero-coloration unity reference baseline with all EQ bands at 0.0 dB across 20 Hz - 20 kHz, FIR bypassed, and 0.0 dB ReplayGain preamp.",
                    referenceTargetOrEquipment = "Digital unity transfer function (|H(f)| = 0.0 dB across 20 Hz - 20 kHz).",
                    sourceCitation = "IEC 61606 / AES17 digital audio unity transfer reference.",
                    referenceUrl = "https://www.aes.org/publications/standards/",
                    processingAlgorithm = "7-band RBJ biquad array at 0.0 dB gain (coefficient passthrough), zero crossfeed, zero dynamics compression.",
                    expectedBehavior = "Mathematically neutral frequency response and linear phase balance.",
                    knownLimitations = "Does not compensate for transducer or ear-canal resonances."
                )
                "Harman IE 2019v2 Target" -> DspPresetDocumentation(
                    presetName = preset.name,
                    category = "Tonal / Target Curve",
                    basisClassification = "Published Acoustic Target (Olive et al., AES 2019)",
                    purpose = "Applies a full-bandwidth 20 Hz - 20 kHz parametric approximation of the Harman In-Ear 2019v2 preference curve relative to a flat diffuse-field baseline.",
                    referenceTargetOrEquipment = "Harman International In-Ear Target Curve (IE 2019v2) — +4.8 dB sub-bass shelf, -1.2 dB 200 Hz clean-up, +3.0 dB 3 kHz ear-gain rise, smooth 16-20 kHz roll-off.",
                    sourceCitation = "S. E. Olive, T. Welti, O. Khonsaripour, 'A Statistical Model that Predicts Listeners' Preference Ratings of In-Ear Headphones' (AES 2019).",
                    referenceUrl = "https://www.aes.org/e-lib/browse.cfm?elib=20289",
                    processingAlgorithm = "RBJ Low Shelf (35 Hz, Q 0.71, +4.8 dB) + Peaking filters at 200 Hz (-1.2 dB), 3 kHz (+3.0 dB), 6.5 kHz (+1.0 dB) + High Shelf (-1.2 dB @ 16 kHz) with -5.0 dB headroom preamp.",
                    expectedBehavior = "Full 20 Hz sub-bass extension, reduced lower-mid mud, and accurate vocal/pinna articulation around 3 kHz with natural air.",
                    knownLimitations = "Designed relative to a neutral diffuse-field baseline; IEMs already tuned to Harman will sound overly bright/bassy unless individual ear-tip seal and driver FR are measured."
                )
                "HD650 Acoustic Warmth" -> DspPresetDocumentation(
                    presetName = preset.name,
                    category = "Headphone Voicing",
                    basisClassification = "Measured Open-Back Compensation (Oratory1990 / Harman AE-OE)",
                    purpose = "Compensates the Sennheiser HD 650 / HD 6XX low-bass roll-off down to 20 Hz and upper-mid presence dip while engaging gentle Jan Meier binaural crossfeed.",
                    referenceTargetOrEquipment = "Sennheiser HD 650 (300-ohm open-back dynamic driver) measured on GRAS 45BC-10 KEMAR.",
                    sourceCitation = "Oratory1990 Sennheiser HD 650 Parametric EQ database & AudioScienceReview GRAS measurements.",
                    referenceUrl = "https://github.com/jaakkopasanen/AutoEq",
                    processingAlgorithm = "+4.8 dB Low Shelf at 60 Hz (Q 0.68), -1.2 dB @ 180 Hz mid-bass trim, +1.2/+1.5 dB presence lift at 3.2/6 kHz, +0.5 dB air shelf @ 16 kHz, 700 Hz (-4.5 dB) crossfeed, -5.5 dB headroom preamp.",
                    expectedBehavior = "Extends tactile sub-bass weight cleanly down to 20 Hz, tightens 180 Hz warmth, restores upper-treble air, and centers stereo imaging.",
                    knownLimitations = "Unit-to-unit pad wear on HD 650 alters treble above 4 kHz by +-2 dB; tuned specifically for open-back dynamic drivers rather than sealed IEMs."
                )
                "Planar Magnetic Sub-Bass" -> DspPresetDocumentation(
                    presetName = preset.name,
                    category = "Headphone Voicing",
                    basisClassification = "Engineered from Measured Planar Magnetic Acoustic Behavior",
                    purpose = "Leverages the ultra-low bass THD of planar magnetic transducers for clean 20 Hz sub-bass extension while taming the typical 5.5 kHz planar resonance peak.",
                    referenceTargetOrEquipment = "Open-back Planar Magnetic headphones (e.g., HiFiMAN Sundara / Audeze LCD series toward Harman AE-OE 2018 bass shelf).",
                    sourceCitation = "Sean Olive et al. (Harman AE/OE 2018 Target) & InnerFidelity / ASR planar distortion studies.",
                    referenceUrl = "https://www.aes.org/e-lib/browse.cfm?elib=19436",
                    processingAlgorithm = "+5.0 dB Low Shelf (45 Hz, Q 0.71), +1.2 dB (120 Hz), -1.8 dB high-Q dip (5.5 kHz, Q 2.2), +1.2 dB air shelf (16 kHz), -6.0 dB headroom preamp.",
                    expectedBehavior = "Deep 20 Hz planar extension without upper-bass bloat, reduced sibilance around 5-6 kHz, and open 16-20 kHz air.",
                    knownLimitations = "5.5 kHz dip may not align with planar models whose membrane resonance sits at 4 kHz or 8 kHz."
                )
                "300B Triode Tube Saturation" -> DspPresetDocumentation(
                    presetName = preset.name,
                    category = "Creative / Analog Modeling",
                    basisClassification = "Digital Spectral & Nonlinear Approximation (Not a Physical Circuit Simulation)",
                    purpose = "Models the tonal warmth and gentle output-transformer treble roll-off across 20 Hz - 20 kHz associated with directly-heated 300B single-ended triode amplification.",
                    referenceTargetOrEquipment = "Approximation of Western Electric 300B SET spectral balance (mild mid-bass warmth + smooth upper-HF transformer rolloff; optional even-harmonic waveshaper).",
                    sourceCitation = "R. Langford-Smith 'Radiotron Designer's Handbook' (Class-A triode transfer characteristics) & digital tanh asymmetric waveshaping theory.",
                    referenceUrl = "https://ccrma.stanford.edu/~jos/pasp/Soft_Clipping.html",
                    processingAlgorithm = "Spectral PEQ tilt (+1.8 dB @ 50 Hz shelf, +0.8 dB @ 240 Hz, +0.6 dB @ 2.2 kHz, -0.9 dB @ 5 kHz, -1.8 dB @ 16 kHz shelf) with -2.5 dB headroom preamp. Harmonic waveshaper remains OFF by default unless enabled.",
                    expectedBehavior = "Subtle low-mid fullness and relaxed upper treble glare down to 20 Hz - 20 kHz; optionally adds 2nd-order even harmonics when Harmonic stage is engaged.",
                    knownLimitations = "Simulates triode warmth via digital PEQ and soft-clipping transfer curves rather than a full physical SPICE / transformer hysteresis circuit model."
                )
                "Late Night Intimacy" -> DspPresetDocumentation(
                    presetName = preset.name,
                    category = "Spatial / Psychoacoustic",
                    basisClassification = "Psychoacoustic Model (ISO 226:2003 Equal-Loudness Contours)",
                    purpose = "Compensates reduced human hearing sensitivity across 20 Hz - 20 kHz at low playback SPL (~55 phon) and gently controls wide orchestral dynamic range.",
                    referenceTargetOrEquipment = "ISO 226:2003 Equal-Loudness Contour delta (~55 phon vs 85 phon) + 2.2:1 RMS/Peak gentle dynamics leveling.",
                    sourceCitation = "ISO 226:2003 Acoustics — Normal equal-loudness-level contours; Bauer/Jan Meier binaural crossfeed.",
                    referenceUrl = "https://www.iso.org/standard/34222.html",
                    processingAlgorithm = "+4.0 dB Low Shelf (40 Hz), +1.4 dB (120 Hz), +2.0 dB High Shelf (16 kHz), 2.2:1 soft-knee compressor (-18 dBFS threshold, 15ms/160ms) + -0.5 dB limiter + 650 Hz crossfeed, -5.5 dB headroom preamp.",
                    expectedBehavior = "Preserves sub-bass weight, vocal intelligibility, and 16-20 kHz air at quiet volumes while preventing sudden loud peaks.",
                    knownLimitations = "Compresses intentional dynamic contrast on classical/jazz masters; bypass Dynamics stage if full macro-dynamics are desired."
                )
                else -> DspPresetDocumentation(
                    presetName = preset.name,
                    category = preset.category,
                    basisClassification = if (preset.isBuiltIn) "Factory Profile" else "User Custom Profile",
                    purpose = preset.userNotes.ifBlank { "Custom user-authored Studio DSP preset capturing active PEQ, FIR, Spatial, Dynamics, and Mastering parameters." },
                    referenceTargetOrEquipment = "User-calibrated headphone, IEM, or speaker chain.",
                    sourceCitation = "Stored locally in Cinencci Room SQLite database.",
                    referenceUrl = "",
                    processingAlgorithm = "7+ band RBJ PEQ + optional FIR / Spatial / Dynamics / Harmonic DSP graph.",
                    expectedBehavior = "Applies exact saved filter coefficients, gain, and Q parameters.",
                    knownLimitations = "Subjective or transducer-specific tuning; verify peak headroom with Anti-Clipping Guard."
                )
            }
        }
    }
}
