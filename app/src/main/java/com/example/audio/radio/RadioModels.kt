package com.example.audio.radio

import java.util.Locale

enum class RadioCategory(val label: String, val queryTag: String?, val countryCode: String? = null) {
    ALL("All Stations", null),
    PHILIPPINES("Philippines", null, "PH"),
    INTERNATIONAL("International", null),
    REGIONAL("Regional", null),
    FAVORITES("Favorites", null),
    RECENT("Recently Played", null),
    NEWS("News", "news"),
    MUSIC("Music", "music"),
    CLASSICAL("Classical", "classical"),
    JAZZ("Jazz", "jazz"),
    ROCK("Rock", "rock"),
    POP("Pop", "pop")
}

enum class InternetRadioAvailability(val badgeText: String) {
    AVAILABLE("INTERNET RADIO AVAILABLE"),
    INTERNET_REQUIRED("INTERNET CONNECTION REQUIRED"),
    STREAM_UNAVAILABLE("STREAM UNAVAILABLE"),
    DATA_LIMIT_EXHAUSTED("DATA ALLOWANCE EXHAUSTED")
}

enum class RadioDspStatus(val badgeText: String) {
    DSP_VERIFIED("DSP VERIFIED"),
    DSP_BYPASSED("DSP BYPASSED")
}

enum class RadioStationAvailability(val label: String) {
    AVAILABLE("Available"),
    CHECKING("Checking"),
    UNAVAILABLE("Unavailable"),
    UNSUPPORTED("Unsupported"),
    BLOCKED("Blocked"),
    TEMPORARILY_OFFLINE("Temporarily Offline")
}

enum class DataLimitUnit(val label: String, val bytesPerUnit: Long) {
    MB("MB", 1024L * 1024L),
    GB("GB", 1024L * 1024L * 1024L)
}

enum class DataTrackingScope(val label: String) {
    MOBILE_ONLY("Mobile Data Only"),
    MOBILE_AND_WIFI("Mobile + Wi-Fi")
}

enum class DataResetPeriod(val label: String) {
    DAILY("Daily"),
    WEEKLY("Weekly"),
    MONTHLY("Monthly"),
    MANUAL("Manual")
}

data class RadioDataLimiterState(
    val isEnabled: Boolean = false,
    val limitAmount: Double = 500.0,
    val unit: DataLimitUnit = DataLimitUnit.MB,
    val trackingScope: DataTrackingScope = DataTrackingScope.MOBILE_ONLY,
    val resetPeriod: DataResetPeriod = DataResetPeriod.DAILY,
    val bytesUsedInPeriod: Long = 0L,
    val periodStartEpochMs: Long = 0L,
    val lastUpdatedEpochMs: Long = 0L,
    val isCurrentlyMeteredActiveTransport: Boolean = true
) {
    val allowanceBytes: Long
        get() = (limitAmount.coerceAtLeast(1.0) * unit.bytesPerUnit.toDouble())
            .toLong()
            .coerceAtLeast(1024L * 1024L)

    val remainingBytes: Long
        get() = (allowanceBytes - bytesUsedInPeriod).coerceAtLeast(0L)

    val isExhausted: Boolean
        get() = isEnabled && bytesUsedInPeriod >= allowanceBytes

    val progressFraction: Float
        get() = if (allowanceBytes <= 0L) 0f
        else (bytesUsedInPeriod.toDouble() / allowanceBytes.toDouble()).toFloat().coerceIn(0f, 1f)

    val usedFormatted: String
        get() = formatBytes(bytesUsedInPeriod)

    val remainingFormatted: String
        get() = formatBytes(remainingBytes)

    val limitFormatted: String
        get() = formatBytes(allowanceBytes)

    companion object {
        fun formatBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe >= 1024L * 1024L * 1024L ->
                    String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
                safe >= 1024L * 1024L ->
                    String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
                safe >= 1024L ->
                    String.format(Locale.US, "%.0f KB", safe / 1024.0)
                else -> "$safe B"
            }
        }
    }
}

data class RadioStation(
    val stationUuid: String,
    val name: String,
    val streamUrl: String,
    val resolvedUrl: String = streamUrl,
    val homepage: String = "",
    val faviconUrl: String = "",
    val country: String = "",
    val countryCode: String = "",
    val stateOrRegion: String = "",
    val language: String = "",
    val tags: String = "",
    val codec: String = "",
    val bitrateKbps: Int = 0,
    val votes: Int = 0,
    val lastCheckOk: Boolean = true,
    val isFavorite: Boolean = false,
    val lastPlayedEpochMs: Long = 0L,
    val availability: RadioStationAvailability = RadioStationAvailability.AVAILABLE,
    val compatibilityReason: String = "",
    val lastValidatedEpochMs: Long = 0L
) {
    val isCompatible: Boolean
        get() = availability == RadioStationAvailability.AVAILABLE ||
            availability == RadioStationAvailability.CHECKING

    val isRejected: Boolean
        get() = availability == RadioStationAvailability.UNAVAILABLE ||
            availability == RadioStationAvailability.UNSUPPORTED ||
            availability == RadioStationAvailability.BLOCKED ||
            availability == RadioStationAvailability.TEMPORARILY_OFFLINE

    val genreSummary: String
        get() = tags.split(",")
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .take(3)
            .joinToString(" • ")
            .ifBlank { "Radio" }

    val technicalSpec: String
        get() {
            val c = codec.uppercase().ifBlank { "STREAM" }
            val br = if (bitrateKbps > 0) "${bitrateKbps} kbps" else "Live"
            return "$c • $br"
        }

    val locationLabel: String
        get() = listOf(stateOrRegion, country)
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(", ")
            .ifBlank { countryCode.uppercase().ifBlank { "Global" } }

    fun matchesCategory(category: RadioCategory): Boolean {
        return when (category) {
            RadioCategory.ALL -> true
            RadioCategory.PHILIPPINES ->
                countryCode.equals("PH", ignoreCase = true) ||
                    country.contains("Philippines", ignoreCase = true)
            RadioCategory.INTERNATIONAL ->
                !countryCode.equals("PH", ignoreCase = true)
            RadioCategory.REGIONAL ->
                stateOrRegion.isNotBlank() ||
                    countryCode.uppercase() in REGIONAL_COUNTRY_CODES
            RadioCategory.FAVORITES -> isFavorite
            RadioCategory.RECENT -> lastPlayedEpochMs > 0L
            else -> {
                val tag = category.queryTag ?: return true
                tags.contains(tag, ignoreCase = true) || name.contains(tag, ignoreCase = true)
            }
        }
    }

    fun matchesQuery(query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return name.contains(q, ignoreCase = true) ||
            country.contains(q, ignoreCase = true) ||
            countryCode.contains(q, ignoreCase = true) ||
            stateOrRegion.contains(q, ignoreCase = true) ||
            tags.contains(q, ignoreCase = true) ||
            codec.contains(q, ignoreCase = true)
    }

    companion object {
        private val REGIONAL_COUNTRY_CODES = setOf(
            "PH", "JP", "KR", "SG", "MY", "TH", "ID", "VN", "TW", "HK", "AU", "NZ", "IN"
        )
    }
}

data class RadioPlaybackState(
    val isRadioModeActive: Boolean = false,
    val internetAvailability: InternetRadioAvailability = InternetRadioAvailability.AVAILABLE,
    val isInternetConnected: Boolean = true,
    val dspStatus: RadioDspStatus = RadioDspStatus.DSP_BYPASSED,
    val isBuffering: Boolean = false,
    val isPlaying: Boolean = false,
    val isPaused: Boolean = false,
    val activeStation: RadioStation? = null,
    val liveIcyTitle: String? = null,
    val streamSampleRateHz: Int = 0,
    val streamChannels: Int = 2,
    val streamCodecLabel: String = "",
    val errorMessage: String? = null,
    val isUsingCachedDirectory: Boolean = false,
    val lastDirectorySyncEpochMs: Long = 0L,
    val dataLimiter: RadioDataLimiterState = RadioDataLimiterState(),
    val isValidatingStations: Boolean = false,
    val compatibleStationCount: Int = 0,
    val rejectedStationCount: Int = 0
) {
    val isDataLimitExhausted: Boolean
        get() = dataLimiter.isExhausted ||
            internetAvailability == InternetRadioAvailability.DATA_LIMIT_EXHAUSTED
}
