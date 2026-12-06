package com.example.audio.dsp

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.audio.spatial.SafSpatialConfig

enum class PeqFilterType(val displayName: String, val shortLabel: String) {
    PEAKING("Peaking / Bell", "Bell"),
    LOW_SHELF("Low Shelf", "Low Shelf"),
    HIGH_SHELF("High Shelf", "High Shelf"),
    HIGH_PASS("High Pass", "HPF"),
    LOW_PASS("Low Pass", "LPF"),
    NOTCH("Notch", "Notch"),
    BAND_PASS("Band Pass", "BPF")
}

enum class DspProcessorStage(val title: String, val chainCode: String) {
    PARAMETRIC_EQ("Parametric EQ", "PEQ"),
    FIR_CONVOLUTION("FIR Convolution", "FIR"),
    DYNAMICS("Dynamics", "DYN"),
    SPATIAL("Spatial", "SPC"),
    HARMONIC("Harmonic", "HRM"),
    MASTERING("Mastering", "MST"),
    ANALYSIS("Analysis", "FFT")
}

data class PeqBand(
    val bandIndex: Int,
    val freqHz: Float,
    val gainDb: Float,
    val qFactor: Float = 1.0f,
    val filterType: PeqFilterType = PeqFilterType.PEAKING,
    val isEnabled: Boolean = true,
    val slopeDbPerOct: Int = 12 // 12 or 24 dB/oct for HPF/LPF
)

data class FirConvolutionConfig(
    val isEnabled: Boolean = false,
    val profileName: String = "Harman In-Ear 2019v2 Target",
    val impulseLengthMs: Int = 120,
    val wetDryMix: Float = 1.0f,
    val customIrUri: String? = null,
    val customIrName: String? = null,
    val preGainDb: Float = 0.0f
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
    val preventClipping: Boolean = false
)

data class DynamicsConfig(
    val isEnabled: Boolean = false,
    val thresholdDb: Float = -18.0f,
    val ratio: Float = 2.2f,
    val attackMs: Float = 12.0f,
    val releaseMs: Float = 140.0f,
    val makeupGainDb: Float = 0.0f,
    val limiterEnabled: Boolean = false,
    val limiterCeilingDb: Float = -0.3f
)

data class SpatialConfig(
    val stereoWidth: Float = 1.0f, // 0.0 = Mono, 1.0 = Natural, 2.0 = Ultra-Wide M/S
    val midSideBalanceDb: Float = 0.0f, // -6.0 to +6.0 dB Side gain
    val isMonoFold: Boolean = false,
    val invertRightPolarity: Boolean = false,
    val safEnabled: Boolean = false,
    val safConfig: SafSpatialConfig = SafSpatialConfig()
)

data class HarmonicConfig(
    val isEnabled: Boolean = false, // Disabled by default on fresh install
    val drive: Float = 0.25f,
    val evenHarmonicBias: Float = 0.65f,
    val wetDryMix: Float = 0.45f
)

data class DitherConfig(
    val mode: String = "TPDF" // "OFF", "TPDF", "NOISE_SHAPED"
)

data class DspClipTelemetry(
    val preLimiterPeakLinear: Float = 0f,
    val preLimiterPeakDb: Float = -60f,
    val isClipping: Boolean = false,
    val clipCount: Int = 0,
    val recommendedPreampDb: Float = 0f,
    val predictedPeakBoostDb: Float = 0f
)

data class DynamicsTelemetry(
    val inputPeakDb: Float = -60f,
    val outputPeakDb: Float = -60f,
    val gainReductionDb: Float = 0f,
    val isLimiting: Boolean = false
)

enum class FirConvolutionMode(val label: String) {
    BYPASS("Bypass"),
    DIRECT_FIR("Direct FIR"),
    PARTITIONED_FFT("Partitioned FFT")
}

enum class FirBenchmarkStatus(val label: String) {
    IDLE("Pending"),
    RUNNING("Benchmarking"),
    VERIFIED("Verified"),
    STEPPED_DOWN("Adjusted (Performance Margin)")
}

enum class FirStabilityStatus(val label: String) {
    IDLE("Idle"),
    STABLE("Stable"),
    ELEVATED_LOAD("Elevated Load"),
    OVERLOAD_STEPPED_DOWN("Adjusted (Underrun Protection)")
}

data class AdaptiveFirCapabilitySnapshot(
    val cpuArchitecture: String = "",
    val cpuCores: Int = 1,
    val availableMemoryMb: Long = 0L,
    val totalMemoryMb: Long = 0L,
    val lowMemoryFlag: Boolean = false,
    val outputSampleRateHz: Int = 48000,
    val bufferFrames: Int = 256,
    val processingDeadlineMs: Float = 5.33f,
    val outputRoute: String = "Internal Speaker",
    val benchmarkStatus: FirBenchmarkStatus = FirBenchmarkStatus.IDLE,
    val maxVerifiedBuiltInTaps: Int = 0,
    val verifiedTiers: List<Int> = emptyList(),
    val lastBenchmarkDurationMs: Float = 0f
)

data class CustomIrCompatibilityState(
    val hasPendingWarning: Boolean = false,
    val rejectedIrName: String? = null,
    val rejectedIrUri: String? = null,
    val originalSampleCount: Int = 0,
    val originalSampleRateHz: Int = 0,
    val originalChannelCount: Int = 0,
    val estimatedMemoryMb: Float = 0f,
    val estimatedCpuLoadPercent: Float = 0f,
    val warningMessage: String? = null,
    val canOfferResampledCopy: Boolean = false,
    val activeOutputSampleRateHz: Int = 48000
)

data class FirEngineDiagnostics(
    val convolutionEngine: String = "Bypass",
    val benchmarkStatus: String = "Pending",
    val maxVerifiedBuiltInTaps: Int = 0,
    val activeFirTaps: Int = 0,
    val importedIrOriginalSampleCount: Int? = null,
    val importedIrSampleRateHz: Int? = null,
    val importedIrChannelCount: Int? = null,
    val activeOutputSampleRateHz: Int = 48000,
    val partitionConfiguration: String = "None",
    val processingLoadPercent: Float = 0f,
    val memoryUsageMb: Float = 0f,
    val audioUnderrunCount: Int = 0,
    val processingStability: String = "Idle",
    val outputRoute: String = "Internal Speaker",
    val cpuArchitecture: String = "",
    val cpuCores: Int = 0,
    val availableMemoryMb: Long = 0L,
    val customIrWarning: CustomIrCompatibilityState = CustomIrCompatibilityState()
)

data class FirImpulseSummary(
    val profileName: String = "Bypass",
    val isCustomFile: Boolean = false,
    val tapCount: Int = 0,
    val durationMs: Float = 0f,
    val sampleRateHz: Int = 48000,
    val channelCount: Int = 1,
    val fftLatencyMs: Float = 0f,
    val isActive: Boolean = false,
    val waveformPreview: List<Float> = emptyList(),
    val fftFreqsHz: List<Float> = emptyList(),
    val fftMagnitudeDb: List<Float> = emptyList(),
    val engineMode: String = "Bypass",
    val partitionConfig: String = "None",
    val activeOutputSampleRateHz: Int = sampleRateHz,
    val memoryUsageMb: Float = 0f,
    val processingLoadPercent: Float = 0f,
    val maxVerifiedBuiltInTaps: Int = 0,
    val benchmarkStatus: String = "Pending",
    val stabilityStatus: String = "Idle"
)

data class AudioAnalysisSnapshot(
    val hasActiveSignal: Boolean = false,
    val sampleRateHz: Int = 48000,
    val lufsMomentary: Float = -60f,
    val lufsShortTerm: Float = -60f,
    val lufsIntegrated: Float = -60f,
    val rmsLeftDb: Float = -60f,
    val rmsRightDb: Float = -60f,
    val truePeakDb: Float = -60f,
    val crestFactorDb: Float = 0f,
    val dcOffset: Float = 0f,
    val phaseCorrelation: Float = 1f,
    val spectrum64: List<Float> = List(64) { 0f },
    val spectrogramHistory: List<List<Float>> = emptyList(),
    val waveformLeft: List<Float> = emptyList(),
    val waveformRight: List<Float> = emptyList()
)

data class DspSettings(
    val isMasterDspEnabled: Boolean = false,
    val is64BitProcessingEnabled: Boolean = false, // Strictly OFF by default on fresh install
    val isPeqEnabled: Boolean = true,
    val peqBands: List<PeqBand> = defaultPeqBands(),
    val convolution: FirConvolutionConfig = FirConvolutionConfig(),
    val crossfeed: CrossfeedConfig = CrossfeedConfig(),
    val balance: ChannelBalanceConfig = ChannelBalanceConfig(),
    val replayGain: ReplayGainConfig = ReplayGainConfig(),
    val dynamics: DynamicsConfig = DynamicsConfig(),
    val spatial: SpatialConfig = SpatialConfig(),
    val harmonic: HarmonicConfig = HarmonicConfig(),
    val dither: DitherConfig = DitherConfig(),
    val activePresetId: Long = 0L,
    val activePresetName: String = "Flat / Reference Bypass"
)

@Entity(tableName = "dsp_presets")
data class DspPresetEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val category: String,
    val isBuiltIn: Boolean = false,
    val is64Bit: Boolean = false,
    val peqGainsCsv: String,
    val peqFreqsCsv: String,
    val peqQsCsv: String,
    val peqTypesCsv: String = "",
    val peqSlopesCsv: String = "",
    val peqEnabledCsv: String = "",
    val convolutionProfile: String = "",
    val convolutionWetDry: Float = 1.0f,
    val crossfeedEnabled: Boolean = false,
    val crossfeedCutoffHz: Int = 700,
    val crossfeedLevelDb: Float = -6.0f,
    val balanceTrimDb: Float = 0.0f,
    val replayGainEnabled: Boolean = false,
    val replayGainPreampDb: Float = 0.0f,
    val replayGainPreventClipping: Boolean = false,
    val dynamicsEnabled: Boolean = false,
    val dynamicsThresholdDb: Float = -18.0f,
    val dynamicsRatio: Float = 2.2f,
    val dynamicsAttackMs: Float = 12.0f,
    val dynamicsReleaseMs: Float = 140.0f,
    val dynamicsMakeupDb: Float = 0.0f,
    val dynamicsLimiterEnabled: Boolean = false,
    val dynamicsLimiterCeilingDb: Float = -0.3f,
    val spatialWidth: Float = 1.0f,
    val spatialMidSideDb: Float = 0.0f,
    val spatialMonoFold: Boolean = false,
    val spatialInvertRight: Boolean = false,
    val harmonicEnabled: Boolean = false,
    val harmonicDrive: Float = 0.25f,
    val harmonicEvenBias: Float = 0.65f,
    val harmonicWetDry: Float = 0.45f,
    val userNotes: String = "",
    val spatialSafEnabled: Boolean = false,
    val spatialSafMode: Int = 0,
    val spatialVirtualLayout: Int = 0,
    val spatialSpeakerAngleDeg: Float = 30.0f,
    val spatialSpeakerSeparation: Float = 1.0f,
    val spatialSurroundLayout: Int = 0,
    val spatialAmbiOrder: Int = 1,
    val spatialAmbiChannelOrder: Int = 0,
    val spatialAmbiNorm: Int = 1,
    val spatialAzimuthDeg: Float = 0.0f,
    val spatialElevationDeg: Float = 0.0f,
    val spatialDistanceMeters: Float = 1.5f,
    val spatialRoomEnabled: Boolean = false,
    val spatialRoomSize: Float = 0.45f,
    val spatialRoomAbsorption: Float = 0.40f,
    val spatialRoomReverbTimeSec: Float = 0.65f,
    val spatialRoomWetDry: Float = 0.25f,
    val spatialHrtfInterp: Boolean = true,
    val spatialHeadTracking: Boolean = false,
    val spatialSofaName: String = ""
)

data class DspPresetDocumentation(
    val presetName: String,
    val category: String,
    val basisClassification: String,
    val purpose: String,
    val referenceTargetOrEquipment: String,
    val sourceCitation: String,
    val referenceUrl: String,
    val processingAlgorithm: String,
    val expectedBehavior: String,
    val knownLimitations: String
)

fun defaultPeqBands(): List<PeqBand> = listOf(
    PeqBand(0, 32f, 0.0f, 0.71f, PeqFilterType.LOW_SHELF, true, 12),
    PeqBand(1, 125f, 0.0f, 1.41f, PeqFilterType.PEAKING, true, 12),
    PeqBand(2, 500f, 0.0f, 1.41f, PeqFilterType.PEAKING, true, 12),
    PeqBand(3, 1000f, 0.0f, 1.41f, PeqFilterType.PEAKING, true, 12),
    PeqBand(4, 2000f, 0.0f, 1.41f, PeqFilterType.PEAKING, true, 12),
    PeqBand(5, 4000f, 0.0f, 1.41f, PeqFilterType.PEAKING, true, 12),
    PeqBand(6, 12000f, 0.0f, 0.71f, PeqFilterType.HIGH_SHELF, true, 12)
)
