package com.example.audio.dsp

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class PeqFilterType(val displayName: String) {
    PEAKING("Peaking / Bell"),
    LOW_SHELF("Low Shelf"),
    HIGH_SHELF("High Shelf"),
    HIGH_PASS("High Pass (12dB/oct)"),
    LOW_PASS("Low Pass (12dB/oct)")
}

data class PeqBand(
    val bandIndex: Int,
    val freqHz: Float,
    val gainDb: Float,
    val qFactor: Float = 1.0f,
    val filterType: PeqFilterType = PeqFilterType.PEAKING,
    val isEnabled: Boolean = true
)

data class FirConvolutionConfig(
    val isEnabled: Boolean = false,
    val profileName: String = "Harman In-Ear 2019v2 Target",
    val impulseLengthMs: Int = 120,
    val wetDryMix: Float = 1.0f
)

data class CrossfeedConfig(
    val isEnabled: Boolean = false,
    val modelName: String = "Jan Meier Headphone Natural Crossfeed",
    val cutoffFreqHz: Int = 700,
    val crossfeedLevelDb: Float = -6.0f
)

data class ChannelBalanceConfig(
    val balanceTrimDb: Float = 0.0f // -6.0 dB (Left) to +6.0 dB (Right)
)

data class ReplayGainConfig(
    val isEnabled: Boolean = false,
    val mode: String = "Track Mode",
    val preampGainDb: Float = 0.0f,
    val preventClipping: Boolean = true
)

data class DspSettings(
    val isMasterDspEnabled: Boolean = false,
    val is64BitProcessingEnabled: Boolean = true,
    val peqBands: List<PeqBand> = defaultPeqBands(),
    val convolution: FirConvolutionConfig = FirConvolutionConfig(),
    val crossfeed: CrossfeedConfig = CrossfeedConfig(),
    val balance: ChannelBalanceConfig = ChannelBalanceConfig(),
    val replayGain: ReplayGainConfig = ReplayGainConfig(),
    val activePresetName: String = "Flat / Reference Bypass"
)

@Entity(tableName = "dsp_presets")
data class DspPresetEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val category: String,
    val isBuiltIn: Boolean = false,
    val is64Bit: Boolean = true,
    val peqGainsCsv: String, // comma-separated 7 band gains
    val peqFreqsCsv: String, // comma-separated 7 band freqs
    val peqQsCsv: String,    // comma-separated 7 band Qs
    val convolutionProfile: String = "",
    val crossfeedEnabled: Boolean = false,
    val crossfeedLevelDb: Float = -6.0f,
    val balanceTrimDb: Float = 0.0f,
    val replayGainPreampDb: Float = 0.0f
)

fun defaultPeqBands(): List<PeqBand> = listOf(
    PeqBand(0, 32f, 0.0f, 0.71f, PeqFilterType.LOW_SHELF),
    PeqBand(1, 125f, 0.0f, 1.41f, PeqFilterType.PEAKING),
    PeqBand(2, 500f, 0.0f, 1.41f, PeqFilterType.PEAKING),
    PeqBand(3, 1000f, 0.0f, 1.41f, PeqFilterType.PEAKING),
    PeqBand(4, 2000f, 0.0f, 1.41f, PeqFilterType.PEAKING),
    PeqBand(5, 4000f, 0.0f, 1.41f, PeqFilterType.PEAKING),
    PeqBand(6, 12000f, 0.0f, 0.71f, PeqFilterType.HIGH_SHELF)
)
