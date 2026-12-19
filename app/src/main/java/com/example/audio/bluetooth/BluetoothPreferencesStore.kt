package com.example.audio.bluetooth

import android.content.Context
import org.json.JSONObject

/**
 * Persists Cinencci's Preferred Bluetooth Audio Device, Preferred Device Monitoring toggle,
 * independent Connection Interruption Auto-Pause toggle, and locally observed Bluetooth
 * connection history. Safely migrates any legacy Automatic Reconnection preference to disabled.
 */
class BluetoothPreferencesStore(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadPreferredDeviceAddress(): String? =
        prefs.getString(KEY_PREFERRED_ADDRESS, null)?.takeIf { it.isNotBlank() }

    fun loadPreferredDeviceName(): String? =
        prefs.getString(KEY_PREFERRED_NAME, null)?.takeIf { it.isNotBlank() }

    fun loadPreferredDeviceCategory(): BluetoothDeviceCategory {
        val raw = prefs.getString(KEY_PREFERRED_CATEGORY, null) ?: return BluetoothDeviceCategory.UNKNOWN_AUDIO
        return try {
            BluetoothDeviceCategory.valueOf(raw)
        } catch (_: Exception) {
            BluetoothDeviceCategory.UNKNOWN_AUDIO
        }
    }

    fun savePreferredDevice(address: String, name: String, category: BluetoothDeviceCategory) {
        prefs.edit()
            .putString(KEY_PREFERRED_ADDRESS, address)
            .putString(KEY_PREFERRED_NAME, name)
            .putString(KEY_PREFERRED_CATEGORY, category.name)
            .apply()
    }

    fun clearPreferredDevice() {
        prefs.edit()
            .remove(KEY_PREFERRED_ADDRESS)
            .remove(KEY_PREFERRED_NAME)
            .remove(KEY_PREFERRED_CATEGORY)
            .remove(KEY_LAST_PREFERRED_EVENT_MSG)
            .remove(KEY_LAST_PREFERRED_EVENT_MS)
            .apply()
    }

    /**
     * Loads Preferred Device Monitoring state. If a legacy `auto_reconnect` key exists,
     * safely disables it rather than silently pretending app-forced reconnection is guaranteed.
     */
    fun loadPreferredDeviceMonitoringEnabled(): Boolean {
        if (prefs.contains(KEY_LEGACY_AUTO_RECONNECT)) {
            prefs.edit()
                .remove(KEY_LEGACY_AUTO_RECONNECT)
                .putBoolean(KEY_PREFERRED_MONITORING_ENABLED, false)
                .putBoolean(KEY_MIGRATED_LEGACY_RECONNECT, true)
                .apply()
            return false
        }
        return prefs.getBoolean(KEY_PREFERRED_MONITORING_ENABLED, false)
    }

    fun savePreferredDeviceMonitoringEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_PREFERRED_MONITORING_ENABLED, enabled)
            .apply()
    }

    fun didMigrateLegacyReconnect(): Boolean =
        prefs.getBoolean(KEY_MIGRATED_LEGACY_RECONNECT, false)

    fun clearLegacyReconnectMigrationNotice() {
        prefs.edit()
            .putBoolean(KEY_MIGRATED_LEGACY_RECONNECT, false)
            .apply()
    }

    fun loadAutoPauseOnInterruptionEnabled(): Boolean =
        prefs.getBoolean(KEY_AUTO_PAUSE_ON_INTERRUPTION, true)

    fun saveAutoPauseOnInterruptionEnabled(enabled: Boolean) {
        prefs.edit()
            .putBoolean(KEY_AUTO_PAUSE_ON_INTERRUPTION, enabled)
            .apply()
    }

    fun saveLastPreferredEvent(message: String, timestampMs: Long = System.currentTimeMillis()) {
        prefs.edit()
            .putString(KEY_LAST_PREFERRED_EVENT_MSG, message)
            .putLong(KEY_LAST_PREFERRED_EVENT_MS, timestampMs)
            .apply()
    }

    fun loadLastPreferredEvent(): Pair<String?, Long?> {
        val msg = prefs.getString(KEY_LAST_PREFERRED_EVENT_MSG, null)
        val ts = if (prefs.contains(KEY_LAST_PREFERRED_EVENT_MS)) {
            prefs.getLong(KEY_LAST_PREFERRED_EVENT_MS, 0L).takeIf { it > 0L }
        } else null
        return msg to ts
    }

    fun recordDeviceConnected(address: String, timestampMs: Long = System.currentTimeMillis()) {
        if (address.isBlank()) return
        val map = loadConnectionHistory().toMutableMap()
        map[address.uppercase()] = timestampMs
        val obj = JSONObject()
        // Keep history bounded to latest 64 devices
        map.entries
            .sortedByDescending { it.value }
            .take(64)
            .forEach { (addr, ts) -> obj.put(addr, ts) }
        prefs.edit().putString(KEY_CONNECTION_HISTORY_JSON, obj.toString()).apply()
    }

    fun loadConnectionHistory(): Map<String, Long> {
        val raw = prefs.getString(KEY_CONNECTION_HISTORY_JSON, null) ?: return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = mutableMapOf<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optLong(k, 0L)
                if (v > 0L) result[k.uppercase()] = v
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    companion object {
        const val PREFS_NAME = "cinencci_bluetooth_prefs_v1"
        const val KEY_PREFERRED_ADDRESS = "preferred_bt_address"
        const val KEY_PREFERRED_NAME = "preferred_bt_name"
        const val KEY_PREFERRED_CATEGORY = "preferred_bt_category"
        const val KEY_PREFERRED_MONITORING_ENABLED = "preferred_device_monitoring_enabled"
        const val KEY_LEGACY_AUTO_RECONNECT = "is_auto_reconnect_enabled"
        const val KEY_MIGRATED_LEGACY_RECONNECT = "migrated_legacy_reconnect_notice"
        const val KEY_AUTO_PAUSE_ON_INTERRUPTION = "auto_pause_on_interruption_enabled"
        const val KEY_LAST_PREFERRED_EVENT_MSG = "last_preferred_event_msg"
        const val KEY_LAST_PREFERRED_EVENT_MS = "last_preferred_event_ms"
        const val KEY_CONNECTION_HISTORY_JSON = "cinencci_bt_connection_history_v1"
    }
}
