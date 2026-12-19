package com.example.audio.dsp

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class AudioOutputCategory(val label: String) {
    BLUETOOTH("Bluetooth"),
    USB("USB DAC"),
    WIRED("Wired"),
    SPEAKER("Speaker")
}

data class DeviceOutputIdentity(
    val key: String,
    val displayName: String,
    val category: AudioOutputCategory
)

data class DeviceEqProfile(
    val deviceKey: String,
    val displayName: String,
    val category: AudioOutputCategory,
    val presetId: Long,
    val presetName: String,
    val autoApply: Boolean = true,
    val lastUsedEpochMs: Long = System.currentTimeMillis()
)

/**
 * Persists per-device audio/EQ preset assignments (Bluetooth, USB DAC, Wired, Speaker)
 * and the global automatic profile-switching preference.
 */
class DeviceEqProfileStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isAutoSwitchEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_SWITCH_ENABLED, true)

    fun setAutoSwitchEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_SWITCH_ENABLED, enabled).apply()
    }

    fun loadProfiles(): List<DeviceEqProfile> {
        val raw = prefs.getString(KEY_PROFILES_JSON, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val key = obj.optString("deviceKey").trim()
                    val presetName = obj.optString("presetName").trim()
                    if (key.isEmpty() || presetName.isEmpty()) continue
                    val catRaw = obj.optString("category", AudioOutputCategory.SPEAKER.name)
                    val category = runCatching { AudioOutputCategory.valueOf(catRaw) }
                        .getOrDefault(AudioOutputCategory.SPEAKER)
                    add(
                        DeviceEqProfile(
                            deviceKey = key,
                            displayName = obj.optString("displayName").ifBlank { key },
                            category = category,
                            presetId = obj.optLong("presetId", 0L),
                            presetName = presetName,
                            autoApply = obj.optBoolean("autoApply", true),
                            lastUsedEpochMs = obj.optLong("lastUsedEpochMs", 0L)
                        )
                    )
                }
            }.sortedByDescending { it.lastUsedEpochMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun saveProfile(profile: DeviceEqProfile): List<DeviceEqProfile> {
        val existing = loadProfiles().filterNot { it.deviceKey.equals(profile.deviceKey, ignoreCase = true) }
        val updated = listOf(profile.copy(lastUsedEpochMs = System.currentTimeMillis())) + existing
        persistProfiles(updated.take(MAX_PROFILES))
        return loadProfiles()
    }

    fun setProfileAutoApply(deviceKey: String, autoApply: Boolean): List<DeviceEqProfile> {
        val updated = loadProfiles().map { profile ->
            if (profile.deviceKey.equals(deviceKey, ignoreCase = true)) {
                profile.copy(autoApply = autoApply)
            } else {
                profile
            }
        }
        persistProfiles(updated)
        return updated
    }

    fun removeProfile(deviceKey: String): List<DeviceEqProfile> {
        val updated = loadProfiles().filterNot { it.deviceKey.equals(deviceKey, ignoreCase = true) }
        persistProfiles(updated)
        return updated
    }

    fun findProfileForDevice(deviceKey: String): DeviceEqProfile? =
        loadProfiles().firstOrNull { it.deviceKey.equals(deviceKey, ignoreCase = true) }

    private fun persistProfiles(profiles: List<DeviceEqProfile>) {
        val array = JSONArray()
        profiles.forEach { profile ->
            array.put(
                JSONObject().apply {
                    put("deviceKey", profile.deviceKey)
                    put("displayName", profile.displayName)
                    put("category", profile.category.name)
                    put("presetId", profile.presetId)
                    put("presetName", profile.presetName)
                    put("autoApply", profile.autoApply)
                    put("lastUsedEpochMs", profile.lastUsedEpochMs)
                }
            )
        }
        prefs.edit().putString(KEY_PROFILES_JSON, array.toString()).apply()
    }

    companion object {
        const val PREFS_NAME = "cinencci_device_eq_profiles_v1"
        private const val KEY_AUTO_SWITCH_ENABLED = "auto_switch_enabled"
        private const val KEY_PROFILES_JSON = "device_eq_profiles_json"
        private const val MAX_PROFILES = 48

        fun resolveActiveDeviceIdentity(
            btConnected: Boolean,
            btAddress: String?,
            btName: String?,
            usbConnected: Boolean,
            usbVendorId: Int?,
            usbProductId: Int?,
            usbName: String?,
            routeLabel: String
        ): DeviceOutputIdentity {
            if (btConnected) {
                val cleanAddr = btAddress?.trim()?.uppercase(Locale.US).orEmpty()
                val cleanName = btName?.trim().takeUnless { it.isNullOrBlank() } ?: "Bluetooth Audio"
                val key = if (cleanAddr.isNotEmpty() && cleanAddr != "00:00:00:00:00:00") {
                    "bt:$cleanAddr"
                } else {
                    "bt_name:${cleanName.lowercase(Locale.US)}"
                }
                return DeviceOutputIdentity(key = key, displayName = cleanName, category = AudioOutputCategory.BLUETOOTH)
            }
            if (usbConnected) {
                val cleanName = usbName?.trim().takeUnless { it.isNullOrBlank() } ?: "USB Audio DAC"
                val key = if (usbVendorId != null && usbProductId != null && (usbVendorId != 0 || usbProductId != 0)) {
                    "usb:${usbVendorId.toString(16)}:${usbProductId.toString(16)}"
                } else {
                    "usb_name:${cleanName.lowercase(Locale.US)}"
                }
                return DeviceOutputIdentity(key = key, displayName = cleanName, category = AudioOutputCategory.USB)
            }
            val lower = routeLabel.lowercase(Locale.US)
            return if (lower.contains("wired") || lower.contains("headset") || lower.contains("headphone") || lower.contains("aux") || lower.contains("line")) {
                DeviceOutputIdentity(
                    key = "wired_analog",
                    displayName = "Wired Headphones",
                    category = AudioOutputCategory.WIRED
                )
            } else {
                DeviceOutputIdentity(
                    key = "internal_speaker",
                    displayName = "Internal Speaker",
                    category = AudioOutputCategory.SPEAKER
                )
            }
        }
    }
}
