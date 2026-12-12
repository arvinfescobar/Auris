package com.example.data.model

enum class AudioFormatType(
    val displayName: String,
    val extension: String,
    val isHiRes: Boolean,
    val defaultBitDepth: Int
) {
    FLAC("FLAC", ".flac", true, 24),
    WAV("WAV Studio", ".wav", true, 24),
    AIFF("AIFF", ".aiff", true, 24),
    ALAC("ALAC", ".alac", true, 24),
    DSF("DSD (DSF)", ".dsf", true, 1),
    DFF("DSD (DFF)", ".dff", true, 1),
    AAC("AAC Audio", ".aac", false, 16),
    M4A("M4A Audio", ".m4a", false, 16),
    OGG("Ogg Vorbis", ".ogg", false, 16),
    OPUS("Opus", ".opus", false, 16),
    MP3("MPEG-3", ".mp3", false, 16),
    UNKNOWN("Audio", "", false, 16);

    companion object {
        fun fromFileName(name: String): AudioFormatType {
            val lower = name.lowercase().trim()
            return when {
                lower.endsWith(".flac") -> FLAC
                lower.endsWith(".wav") -> WAV
                lower.endsWith(".aiff") || lower.endsWith(".aif") || lower.endsWith(".aifc") -> AIFF
                lower.endsWith(".alac") -> ALAC
                lower.endsWith(".dsf") -> DSF
                lower.endsWith(".dff") -> DFF
                lower.endsWith(".aac") -> AAC
                lower.endsWith(".m4a") -> M4A
                lower.endsWith(".ogg") -> OGG
                lower.endsWith(".opus") -> OPUS
                lower.endsWith(".mp3") -> MP3
                else -> UNKNOWN
            }
        }
    }
}
