package com.example.audio.engine

enum class AppThemeMode(val title: String, val subtitle: String) {
    DARK("Obsidian Graphite", "Deep charcoal-black canvas with smoked glass & muted platinum"),
    LIGHT("Misty White", "Frosted white translucent surfaces with silver borders & gentle shadows"),
    MATERIAL_YOU("Material You", "Dynamic & customizable Material Design 3 design studio experience"),
    FOLLOW_SYSTEM("Follow System", "Follows Android system Dark or Light theme")
}

enum class OutputEngineType(val title: String, val subtitle: String) {
    AAUDIO_MMAP_EXCLUSIVE("AAudio MMAP Exclusive", "Direct hardware ring-buffer, completely bypasses AudioFlinger"),
    AUDIOTRACK_DIRECT("AudioTrack Direct Offload", "Low-latency hardware offload path with DSP bypass"),
    BLUETOOTH_A2DP("Bluetooth Connection", "Wireless A2DP codec streaming tuned for Bluetooth headphones & speakers"),
    USB_DAC_NATIVE("USB DAC Audio (Android 14+ Native)", "First-priority official Android 14+ MIXER_BEHAVIOR_BIT_PERFECT USB path"),
    USB_GENERIC_LIBUSB("Generic Driver (libusb Bit-Perfect)", "Generic USB Driver via libusb if your device doesn't support Native USB Bit-Perfect.")
}

enum class TransferEngineMode(val title: String, val subtitle: String) {
    DIRECT_HAL("Direct HAL Transfer", "Source-matched integer or float PCM transfer without internal resampling"),
    RING_BUFFER("Lock-Free Ring Buffer", "Isochronous block ring-buffer scheduling for ultra-low jitter"),
    STANDARD_PCM("Standard Framework Transfer", "Standard Android framework PCM buffer streaming")
}

enum class AudioRoutingPreference(val title: String, val subtitle: String) {
    AUTO("Automatic Route Selection", "Prioritize USB DAC > Wired Analog > Bluetooth > Speaker"),
    PREFER_USB_DAC("Prefer External USB DAC", "Route to attached USB-C DAC when connected"),
    PREFER_WIRED_ANALOG("Prefer Wired Analog", "Prioritize 3.5mm wired headphones / analog line out"),
    PREFER_INTERNAL_SPEAKER("Internal Speaker", "Keep audio on built-in device speakers when preferred")
}

enum class LatencyProfile(val title: String, val frames: Int, val latencyMsApprox: Float) {
    ULTRA_LOW("Ultra-Low MMAP", 64, 1.3f),
    LOW("Low-Latency Direct", 128, 2.7f),
    AUDIOPHILE_SAFE("Balanced Buffer", 256, 5.3f),
    STABLE("High-Stability Buffer", 512, 10.6f),
    EXCLUSIVE_HIGH("Deep Sync Buffer", 1024, 21.3f),
    EXTENDED_BUFFER("Extended Exclusive / BT Buffer", 2048, 42.7f),
    STUDIO_4K("Studio Hi-Res Buffer (4K)", 4096, 85.3f),
    DEEP_8K("Deep USB DAC Buffer (8K)", 8192, 170.7f),
    ULTRA_16K("Ultra USB / Exclusive Buffer (16K)", 16384, 341.3f),
    MAX_32K("Maximum 32K Hardware Buffer", 32768, 682.7f)
}

enum class SpectrumVisualizerStyle(val title: String) {
    REFINED_BARS("Refined Bars"),
    HARMONIC_RIBBON("Harmonic Ribbon"),
    MIRROR_PULSE("Mirror Pulse")
}

enum class SpectrumVisualizerDamping(val title: String, val attackAlpha: Float, val releaseAlpha: Float) {
    SILK("Silk", 0.24f, 0.08f),
    BALANCED("Balanced", 0.42f, 0.16f),
    RESPONSIVE("Crisp", 0.65f, 0.28f)
}

enum class SpectrumPresentationMode(val title: String) {
    VISUAL("Visual"),
    ANALYTICAL("Analytical"),
    INSPECTION("Inspection")
}

enum class ShakeSensitivity(val title: String, val thresholdG: Float) {
    LIGHT("Gentle", 2.15f),
    BALANCED("Balanced", 2.65f),
    FIRM("Firm", 3.25f)
}

enum class DsdPlaybackMode(val title: String, val subtitle: String) {
    AUTO("Auto (Native / DoP / PCM)", "Prefer Native DSD or DoP v1.1 when bit-perfect; auto-convert to high-res PCM if DSP is active"),
    NATIVE_DSD("Native DSD Raw", "Bit-exact raw 1-bit stream for UAC2/3 DACs and hardware DSD endpoints"),
    DOP("DoP v1.1 (DSD over PCM)", "Encapsulate native DSD inside 24-bit/32-bit PCM frames with zero conversion"),
    PCM_DECIMATION("DSD-to-PCM (+6 dB Calibrated)", "High-precision 64-tap LUT decimation for EQ, DSP, and universal compatibility")
}

enum class AdaptiveNoiseShapingMode(val title: String, val subtitle: String) {
    OFF("Off", "Untouched playback; dither only when final quantization is strictly required"),
    MODERATE("Moderate", "Conservative TPDF + 2nd-order shaping during DSD-to-PCM conversion or bit-depth reduction"),
    PSYCHOACOUSTIC("Psychoacoustic", "Optimized F-weighted shaping for final bit-depth reduction with ultrasonic protection")
}

enum class ArtworkVisibilityMode(val title: String, val subtitle: String) {
    NORMAL("Normal", "Original album artwork appearance"),
    DIMMED("Dimmed", "Adjustable darkness overlay for visualizer clarity"),
    HIDDEN("Hidden", "Removes album artwork from Now Playing")
}

data class AudiophileSettings(
    val outputEngine: OutputEngineType = OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
    val isTransferEngineEnabled: Boolean = true,
    val transferEngineMode: TransferEngineMode = TransferEngineMode.DIRECT_HAL,
    val routingPreference: AudioRoutingPreference = AudioRoutingPreference.AUTO,
    val isBitPerfectEnabled: Boolean = true,
    val isRawPcmEnabled: Boolean = true,
    val isMmapExclusiveEnabled: Boolean = true,
    val bypassDeviceDsp: Boolean = true,
    val isGaplessEnabled: Boolean = true,
    val dsdPlaybackMode: DsdPlaybackMode = DsdPlaybackMode.AUTO,
    val adaptiveNoiseShapingMode: AdaptiveNoiseShapingMode = AdaptiveNoiseShapingMode.MODERATE,
    val latencyProfile: LatencyProfile = LatencyProfile.ULTRA_LOW,
    val isAdaptiveDmaBufferEnabled: Boolean = true,
    val preBufferDurationSec: Float = 2.0f,
    val sampleRateLock: Boolean = true,
    val bypassAndroidVolume: Boolean = true,
    val isGenericUsbHardwareVolumeEnabled: Boolean = false,
    val themeMode: AppThemeMode = AppThemeMode.DARK,
    val isRawCoverArtEnabled: Boolean = false,
    val isStreamLockdownEnabled: Boolean = false,
    val isLockdownMuteAlarms: Boolean = false,
    val lyricsAutoMmapSyncEnabled: Boolean = true,
    val lyricsManualOffsetMs: Long = 0L,
    val lyricsFontSizeSp: Float = 16f,
    val lyricsFontWeight: Int = 500,
    val lyricsTextAlign: String = "CENTER",
    val lyricsLineSpacing: Float = 1.46f,
    val lyricsTrackOffsetsMs: Map<Long, Long> = emptyMap(),
    val abLoopPreampDb: Float = 0f,
    val isVolumeAntiClippingGuardEnabled: Boolean = false,
    val isNowPlayingSpectrumEnabled: Boolean = false,
    val spectrumVisualizerStyle: SpectrumVisualizerStyle = SpectrumVisualizerStyle.REFINED_BARS,
    val spectrumVisualizerDamping: SpectrumVisualizerDamping = SpectrumVisualizerDamping.SILK,
    val spectrumVisualizerShowPeaks: Boolean = true,
    val isSpectrumColorEnabled: Boolean = false,
    val spectrumPresentationMode: SpectrumPresentationMode = SpectrumPresentationMode.VISUAL,
    val isNowPlayingArtworkDimEnabled: Boolean = true,
    val artworkVisibilityMode: ArtworkVisibilityMode = ArtworkVisibilityMode.DIMMED,
    val artworkDarknessLevel: Float = 0.35f,
    val isCinencciSoundEnabled: Boolean = false,
    val isShakeToShuffleEnabled: Boolean = true,
    val shakeSensitivity: ShakeSensitivity = ShakeSensitivity.BALANCED,
    val isSimpleModeEnabled: Boolean = false
)
