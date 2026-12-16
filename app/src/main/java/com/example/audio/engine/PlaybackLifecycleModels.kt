package com.example.audio.engine

enum class PlaybackLifecycleState(
    val label: String,
    val isTransitioning: Boolean,
    val isWakeLockRequired: Boolean
) {
    IDLE("IDLE", false, false),
    SELECTED("SELECTED", true, true),
    PREPARING("PREPARING", true, true),
    OPENING("OPENING", true, true),
    CONFIGURED("CONFIGURED", true, true),
    STARTING("STARTING", true, true),
    PLAYING("PLAYING", false, true),
    PAUSED("PAUSED", false, false),
    STOPPED("STOPPED", false, false),
    RECOVERING("RECOVERING", true, true),
    ERROR("ERROR", false, false)
}

enum class PlaybackBadgeTone {
    BIT_PERFECT,
    ACCENT,
    TRANSITIONING,
    NEUTRAL,
    WARNING,
    ERROR
}

data class PlaybackStatusPresentation(
    val badgeText: String = "STANDARD",
    val lifecycleLabel: String = PlaybackLifecycleState.IDLE.label,
    val detailLabel: String = "Ready",
    val tone: PlaybackBadgeTone = PlaybackBadgeTone.NEUTRAL,
    val isExclusiveActive: Boolean = false,
    val isMmapActive: Boolean = false,
    val isBitPerfectActive: Boolean = false,
    val isTransitioning: Boolean = false
)

fun resolvePlaybackBadge(
    lifecycleState: PlaybackLifecycleState,
    signalPath: SignalPathInfo,
    requestedMmapExclusive: Boolean,
    isDspEnabled: Boolean
): PlaybackStatusPresentation {
    return when (lifecycleState) {
        PlaybackLifecycleState.SELECTED,
        PlaybackLifecycleState.PREPARING,
        PlaybackLifecycleState.OPENING,
        PlaybackLifecycleState.CONFIGURED -> {
            PlaybackStatusPresentation(
                badgeText = "INITIALIZING",
                lifecycleLabel = lifecycleState.label,
                detailLabel = when (lifecycleState) {
                    PlaybackLifecycleState.SELECTED -> "Track selected"
                    PlaybackLifecycleState.PREPARING -> "Preparing decoder & pre-roll"
                    PlaybackLifecycleState.OPENING -> if (requestedMmapExclusive) {
                        "Opening AAudio stream"
                    } else {
                        "Opening audio sink"
                    }
                    PlaybackLifecycleState.CONFIGURED -> "Buffer configured & primed"
                    else -> "Initializing"
                },
                tone = PlaybackBadgeTone.TRANSITIONING,
                isExclusiveActive = false,
                isMmapActive = false,
                isBitPerfectActive = false,
                isTransitioning = true
            )
        }

        PlaybackLifecycleState.STARTING -> {
            PlaybackStatusPresentation(
                badgeText = "STARTING",
                lifecycleLabel = lifecycleState.label,
                detailLabel = "Verifying audio stream start",
                tone = PlaybackBadgeTone.TRANSITIONING,
                isExclusiveActive = false,
                isMmapActive = false,
                isBitPerfectActive = false,
                isTransitioning = true
            )
        }

        PlaybackLifecycleState.RECOVERING -> {
            PlaybackStatusPresentation(
                badgeText = "RECOVERING",
                lifecycleLabel = lifecycleState.label,
                detailLabel = "Re-initializing audio stream",
                tone = PlaybackBadgeTone.WARNING,
                isExclusiveActive = false,
                isMmapActive = false,
                isBitPerfectActive = false,
                isTransitioning = true
            )
        }

        PlaybackLifecycleState.ERROR -> {
            PlaybackStatusPresentation(
                badgeText = "STREAM ERROR",
                lifecycleLabel = lifecycleState.label,
                detailLabel = "Audio stream failed",
                tone = PlaybackBadgeTone.ERROR,
                isExclusiveActive = false,
                isMmapActive = false,
                isBitPerfectActive = false,
                isTransitioning = false
            )
        }

        PlaybackLifecycleState.PLAYING,
        PlaybackLifecycleState.PAUSED -> {
            val verifiedExclusive = signalPath.isMmapExclusiveVerified
            val verifiedBitPerfect = signalPath.isBitPerfectVerified
            val rawBadge = signalPath.transportBadge
            val tone = when {
                verifiedBitPerfect ||
                    rawBadge == "EXCLUSIVE" ||
                    rawBadge == "USB BIT-PERFECT" ->
                    PlaybackBadgeTone.BIT_PERFECT
                rawBadge.contains("UNAVAILABLE") ||
                    rawBadge.contains("FALLBACK") ||
                    rawBadge.contains("UNVERIFIED") ->
                    PlaybackBadgeTone.WARNING
                rawBadge.endsWith("+DSP") ||
                    rawBadge.contains("CINENCCI SOUND") ||
                    rawBadge.startsWith("SHARED") ||
                    rawBadge.startsWith("BLUETOOTH") ||
                    rawBadge.startsWith("STEMS") ||
                    rawBadge.startsWith("ACOUSTICS") ||
                    isDspEnabled ->
                    PlaybackBadgeTone.ACCENT
                else -> PlaybackBadgeTone.NEUTRAL
            }
            PlaybackStatusPresentation(
                badgeText = rawBadge,
                lifecycleLabel = lifecycleState.label,
                detailLabel = signalPath.halStatus,
                tone = tone,
                isExclusiveActive = verifiedExclusive,
                isMmapActive = verifiedExclusive,
                isBitPerfectActive = verifiedBitPerfect,
                isTransitioning = false
            )
        }

        PlaybackLifecycleState.IDLE,
        PlaybackLifecycleState.STOPPED -> {
            val idleBadge = when {
                signalPath.transportBadge.contains("CINENCCI SOUND") -> signalPath.transportBadge
                isDspEnabled -> "STANDARD+DSP"
                else -> "STANDARD"
            }
            PlaybackStatusPresentation(
                badgeText = idleBadge,
                lifecycleLabel = lifecycleState.label,
                detailLabel = signalPath.halStatus,
                tone = if (isDspEnabled || idleBadge.contains("CINENCCI SOUND")) PlaybackBadgeTone.ACCENT else PlaybackBadgeTone.NEUTRAL,
                isExclusiveActive = false,
                isMmapActive = false,
                isBitPerfectActive = false,
                isTransitioning = false
            )
        }
    }
}
