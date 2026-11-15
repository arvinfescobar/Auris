package com.example.audio.dsp

import com.example.data.db.DspPresetDao
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext

class DspPresetRepository(private val dspPresetDao: DspPresetDao) {

    val allPresets: Flow<List<DspPresetEntity>> = dspPresetDao.getAllPresets()

    suspend fun seedBuiltInPresetsIfEmpty() = withContext(Dispatchers.IO) {
        if (dspPresetDao.getCount() == 0) {
            val builtIns = listOf(
                DspPresetEntity(
                    name = "Flat / Reference Bypass",
                    category = "Reference",
                    isBuiltIn = true,
                    is64Bit = true,
                    peqGainsCsv = "0.0,0.0,0.0,0.0,0.0,0.0,0.0",
                    peqFreqsCsv = "32,125,500,1000,2000,4000,12000",
                    peqQsCsv = "0.71,1.41,1.41,1.41,1.41,1.41,0.71",
                    convolutionProfile = "Bypass",
                    crossfeedEnabled = false,
                    crossfeedLevelDb = -6.0f,
                    balanceTrimDb = 0.0f,
                    replayGainPreampDb = 0.0f
                ),
                DspPresetEntity(
                    name = "Harman IE 2019v2 Target",
                    category = "Target Curves",
                    isBuiltIn = true,
                    is64Bit = true,
                    peqGainsCsv = "4.5,2.0,-1.0,0.5,3.0,1.5,-0.5",
                    peqFreqsCsv = "32,125,500,1000,2000,4000,12000",
                    peqQsCsv = "0.71,1.2,1.41,1.0,1.8,1.41,0.71",
                    convolutionProfile = "Harman In-Ear 2019v2 Target",
                    crossfeedEnabled = true,
                    crossfeedLevelDb = -6.0f,
                    balanceTrimDb = 0.0f,
                    replayGainPreampDb = -1.0f
                ),
                DspPresetEntity(
                    name = "HD650 Acoustic Warmth",
                    category = "Headphone Voicing",
                    isBuiltIn = true,
                    is64Bit = true,
                    peqGainsCsv = "3.5,1.5,-0.5,0.0,0.0,-1.5,1.0",
                    peqFreqsCsv = "32,125,500,1000,2000,4000,12000",
                    peqQsCsv = "0.8,1.4,1.41,1.41,1.41,1.2,0.71",
                    convolutionProfile = "Studio Acoustic Hall",
                    crossfeedEnabled = true,
                    crossfeedLevelDb = -4.5f,
                    balanceTrimDb = 0.0f,
                    replayGainPreampDb = 0.0f
                ),
                DspPresetEntity(
                    name = "Planar Magnetic Sub-Bass",
                    category = "Headphone Voicing",
                    isBuiltIn = true,
                    is64Bit = true,
                    peqGainsCsv = "5.0,2.5,0.0,-0.5,0.0,1.0,2.0",
                    peqFreqsCsv = "32,125,500,1000,2000,4000,12000",
                    peqQsCsv = "0.71,1.0,1.41,1.41,1.41,1.41,0.71",
                    convolutionProfile = "Bypass",
                    crossfeedEnabled = false,
                    crossfeedLevelDb = -6.0f,
                    balanceTrimDb = 0.0f,
                    replayGainPreampDb = -1.5f
                ),
                DspPresetEntity(
                    name = "300B Triode Tube Saturation",
                    category = "Analog Voicing",
                    isBuiltIn = true,
                    is64Bit = true,
                    peqGainsCsv = "2.0,1.5,0.5,0.0,0.5,-0.5,-1.0",
                    peqFreqsCsv = "32,125,500,1000,2000,4000,12000",
                    peqQsCsv = "0.71,1.41,1.41,1.41,1.41,1.41,0.71",
                    convolutionProfile = "Analog 300B Triode Tube",
                    crossfeedEnabled = false,
                    crossfeedLevelDb = -6.0f,
                    balanceTrimDb = 0.0f,
                    replayGainPreampDb = 0.0f
                ),
                DspPresetEntity(
                    name = "Late Night Intimacy",
                    category = "Dynamic Profiles",
                    isBuiltIn = true,
                    is64Bit = true,
                    peqGainsCsv = "3.0,1.0,0.0,1.5,1.0,-1.0,-2.0",
                    peqFreqsCsv = "32,125,500,1000,2000,4000,12000",
                    peqQsCsv = "0.71,1.41,1.41,1.41,1.41,1.41,0.71",
                    convolutionProfile = "Bypass",
                    crossfeedEnabled = true,
                    crossfeedLevelDb = -8.0f,
                    balanceTrimDb = 0.0f,
                    replayGainPreampDb = -2.0f
                )
            )
            builtIns.forEach { dspPresetDao.insertPreset(it) }
        }
    }

    suspend fun saveCustomPreset(
        name: String,
        category: String = "Custom",
        settings: DspSettings
    ): Long = withContext(Dispatchers.IO) {
        val gains = settings.peqBands.joinToString(",") { "%.1f".format(it.gainDb) }
        val freqs = settings.peqBands.joinToString(",") { "%.0f".format(it.freqHz) }
        val qs = settings.peqBands.joinToString(",") { "%.2f".format(it.qFactor) }

        val entity = DspPresetEntity(
            name = name,
            category = category,
            isBuiltIn = false,
            is64Bit = settings.is64BitProcessingEnabled,
            peqGainsCsv = gains,
            peqFreqsCsv = freqs,
            peqQsCsv = qs,
            convolutionProfile = settings.convolution.profileName,
            crossfeedEnabled = settings.crossfeed.isEnabled,
            crossfeedLevelDb = settings.crossfeed.crossfeedLevelDb,
            balanceTrimDb = settings.balance.balanceTrimDb,
            replayGainPreampDb = settings.replayGain.preampGainDb
        )
        dspPresetDao.insertPreset(entity)
    }

    suspend fun deleteCustomPreset(id: Long) = withContext(Dispatchers.IO) {
        dspPresetDao.deletePreset(id)
    }

    fun applyPresetToSettings(entity: DspPresetEntity, currentSettings: DspSettings): DspSettings {
        val gains = entity.peqGainsCsv.split(",").mapNotNull { it.toFloatOrNull() }
        val freqs = entity.peqFreqsCsv.split(",").mapNotNull { it.toFloatOrNull() }
        val qs = entity.peqQsCsv.split(",").mapNotNull { it.toFloatOrNull() }

        val updatedBands = currentSettings.peqBands.mapIndexed { idx, band ->
            val gain = gains.getOrNull(idx) ?: band.gainDb
            val freq = freqs.getOrNull(idx) ?: band.freqHz
            val q = qs.getOrNull(idx) ?: band.qFactor
            band.copy(gainDb = gain, freqHz = freq, qFactor = q)
        }

        return currentSettings.copy(
            isMasterDspEnabled = true,
            is64BitProcessingEnabled = entity.is64Bit,
            peqBands = updatedBands,
            convolution = currentSettings.convolution.copy(
                isEnabled = entity.convolutionProfile.isNotEmpty() && entity.convolutionProfile != "Bypass",
                profileName = entity.convolutionProfile.ifEmpty { "Harman In-Ear 2019v2 Target" }
            ),
            crossfeed = currentSettings.crossfeed.copy(
                isEnabled = entity.crossfeedEnabled,
                crossfeedLevelDb = entity.crossfeedLevelDb
            ),
            balance = currentSettings.balance.copy(
                balanceTrimDb = entity.balanceTrimDb
            ),
            replayGain = currentSettings.replayGain.copy(
                preampGainDb = entity.replayGainPreampDb
            ),
            activePresetName = entity.name
        )
    }
}
