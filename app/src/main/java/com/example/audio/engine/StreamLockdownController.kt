package com.example.audio.engine

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.util.Log

data class StreamLockdownStatus(
    val isToggleEnabled: Boolean = false,
    val hasPolicyPermission: Boolean = false,
    val isMmapExclusiveActive: Boolean = false,
    val isLockedDownActive: Boolean = false,
    val reason: String = "Disabled"
)

/**
 * Coordinates Cinencci Stream Lockdown when MMAP Exclusive is verified active:
 * - Verifies ACCESS_NOTIFICATION_POLICY permission before claiming DND priority policy.
 * - Uses INTERRUPTION_FILTER_PRIORITY with a Policy that explicitly allows media playback
 *   (PRIORITY_CATEGORY_MEDIA) and silences notifications, calls, and optionally alarms —
 *   NEVER applying Total Silence (INTERRUPTION_FILTER_NONE) or muting AudioManager.STREAM_MUSIC.
 * - Restores the previous DND interruption filter, notification policy, and non-media stream
 *   volumes when paused, stopped, falling back to Shared/AudioTrack, disabled, or released.
 */
class StreamLockdownController(context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val notificationManager = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private val lock = Any()
    private var isEngaged = false
    private var engagedMuteAlarms = false
    private var savedInterruptionFilter: Int? = null
    private var savedNotificationPolicy: NotificationManager.Policy? = null
    private val savedStreamMutes = mutableMapOf<Int, Boolean>()
    private val savedStreamVolumes = mutableMapOf<Int, Int>()

    private val baseNuisanceStreams = intArrayOf(
        AudioManager.STREAM_NOTIFICATION,
        AudioManager.STREAM_RING,
        AudioManager.STREAM_SYSTEM
    )

    fun hasPolicyPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                notificationManager.isNotificationPolicyAccessGranted
            } catch (_: Throwable) {
                false
            }
        } else {
            true
        }
    }

    fun evaluateAndApply(
        toggleEnabled: Boolean,
        isPlaying: Boolean,
        isMmapExclusiveVerified: Boolean,
        muteAlarms: Boolean = false
    ): StreamLockdownStatus {
        val granted = hasPolicyPermission()
        val shouldEngage = toggleEnabled && granted && isPlaying && isMmapExclusiveVerified

        synchronized(lock) {
            if (shouldEngage && !isEngaged) {
                engageLocked(muteAlarms)
            } else if (shouldEngage && isEngaged && engagedMuteAlarms != muteAlarms) {
                restoreLocked()
                engageLocked(muteAlarms)
            } else if (!shouldEngage && isEngaged) {
                restoreLocked()
            }
        }

        val reason = when {
            !toggleEnabled -> "Stream Lockdown toggle is off."
            !granted -> "Notification Policy (Do Not Disturb) access required."
            !isPlaying -> "Standby — activates automatically once MMAP Exclusive playback starts."
            !isMmapExclusiveVerified -> "Waiting for verified AAudio MMAP Exclusive path (unavailable on Shared/Bluetooth)."
            isEngaged && engagedMuteAlarms ->
                "Lockdown Active: Priority DND silences calls, notifications & alarms while explicitly allowing Cinencci media playback (AUDIOFOCUS_GAIN active)."
            isEngaged ->
                "Lockdown Active: Priority DND silences calls & notifications while explicitly allowing alarms & Cinencci media playback (AUDIOFOCUS_GAIN active)."
            else -> "Standby"
        }

        return StreamLockdownStatus(
            isToggleEnabled = toggleEnabled,
            hasPolicyPermission = granted,
            isMmapExclusiveActive = isMmapExclusiveVerified,
            isLockedDownActive = isEngaged,
            reason = reason
        )
    }

    fun release() {
        synchronized(lock) {
            if (isEngaged) {
                restoreLocked()
            }
        }
    }

    private fun engageLocked(muteAlarms: Boolean) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && notificationManager.isNotificationPolicyAccessGranted) {
                savedInterruptionFilter = notificationManager.currentInterruptionFilter
                val prevPolicy = notificationManager.notificationPolicy
                savedNotificationPolicy = prevPolicy

                val mediaCategory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    NotificationManager.Policy.PRIORITY_CATEGORY_MEDIA
                } else {
                    0
                }
                val alarmCategory = if (!muteAlarms) {
                    NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS
                } else {
                    0
                }
                val lockdownPolicy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && prevPolicy != null) {
                    NotificationManager.Policy(
                        mediaCategory or alarmCategory,
                        prevPolicy.priorityCallSenders,
                        prevPolicy.priorityMessageSenders,
                        prevPolicy.suppressedVisualEffects
                    )
                } else {
                    NotificationManager.Policy(
                        mediaCategory or alarmCategory,
                        prevPolicy?.priorityCallSenders ?: NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
                        prevPolicy?.priorityMessageSenders ?: NotificationManager.Policy.PRIORITY_SENDERS_STARRED
                    )
                }
                notificationManager.notificationPolicy = lockdownPolicy
                // Explicitly use INTERRUPTION_FILTER_PRIORITY (never INTERRUPTION_FILTER_NONE)
                // so Cinencci media playback is never silenced by system Total Silence.
                notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
            }
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to configure Priority DND policy: ${t.message}")
        }

        val streamsToSilence = if (muteAlarms) {
            baseNuisanceStreams + AudioManager.STREAM_ALARM
        } else {
            baseNuisanceStreams
        }

        savedStreamMutes.clear()
        savedStreamVolumes.clear()
        for (stream in streamsToSilence) {
            if (stream == AudioManager.STREAM_MUSIC) continue
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    savedStreamMutes[stream] = audioManager.isStreamMute(stream)
                }
                savedStreamVolumes[stream] = audioManager.getStreamVolume(stream)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_MUTE, 0)
                } else {
                    @Suppress("DEPRECATION")
                    audioManager.setStreamMute(stream, true)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Stream mute skipped for stream=$stream: ${t.message}")
            }
        }
        engagedMuteAlarms = muteAlarms
        isEngaged = true
    }

    private fun restoreLocked() {
        for (stream in savedStreamVolumes.keys.toList()) {
            try {
                val wasMuted = savedStreamMutes[stream] ?: false
                val prevVol = savedStreamVolumes[stream]
                if (!wasMuted) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        audioManager.adjustStreamVolume(stream, AudioManager.ADJUST_UNMUTE, 0)
                    } else {
                        @Suppress("DEPRECATION")
                        audioManager.setStreamMute(stream, false)
                    }
                    if (prevVol != null && audioManager.getStreamVolume(stream) != prevVol) {
                        audioManager.setStreamVolume(stream, prevVol, 0)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Stream restore skipped for stream=$stream: ${t.message}")
            }
        }
        savedStreamMutes.clear()
        savedStreamVolumes.clear()

        val prevFilter = savedInterruptionFilter
        val prevPolicy = savedNotificationPolicy
        savedInterruptionFilter = null
        savedNotificationPolicy = null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            try {
                if (notificationManager.isNotificationPolicyAccessGranted) {
                    if (prevPolicy != null) {
                        notificationManager.notificationPolicy = prevPolicy
                    }
                    if (prevFilter != null) {
                        notificationManager.setInterruptionFilter(prevFilter)
                    }
                }
            } catch (t: Throwable) {
                Log.w(TAG, "DND policy/filter restore failed: ${t.message}")
            }
        }
        engagedMuteAlarms = false
        isEngaged = false
    }

    companion object {
        private const val TAG = "StreamLockdown"
    }
}
