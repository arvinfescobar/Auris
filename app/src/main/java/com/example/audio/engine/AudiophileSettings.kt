package com.example.audio.engine

enum class OutputEngineType(val title: String, val subtitle: String) {
    AAUDIO_MMAP_EXCLUSIVE("AAudio MMAP Exclusive", "Direct hardware ring-buffer, completely bypasses AudioFlinger"),
    AUDIOTRACK_DIRECT("AudioTrack Direct Offload", "Low-latency hardware offload path with DSP bypass")
}

enum class LatencyProfile(val title: String, val frames: Int, val latencyMsApprox: Float) {
    ULTRA_LOW("Ultra-Low (MMAP)", 64, 1.3f),
    LOW("Low Latency", 128, 2.7f),
    AUDIOPHILE_SAFE("Safe Buffer", 256, 5.3f),
    STABLE("Deep Buffer", 512, 10.6f)
}

data class AudiophileSettings(
    val outputEngine: OutputEngineType = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
    val isBitPerfectEnabled: Boolean = true,
    val isMmapExclusiveEnabled: Boolean = true,
    val bypassDeviceDsp: Boolean = true,
    val isGaplessEnabled: Boolean = true,
    val latencyProfile: LatencyProfile = LatencyProfile.ULTRA_LOW,
    val preBufferDurationSec: Float = 2.0f,
    val sampleRateLock: Boolean = true,
    val bypassAndroidVolume: Boolean = true
)
