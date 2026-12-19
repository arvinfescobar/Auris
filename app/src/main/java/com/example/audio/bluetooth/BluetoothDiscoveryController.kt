package com.example.audio.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Manages user-initiated classic Bluetooth discovery (`BluetoothAdapter.startDiscovery()`).
 *
 * Strictly does NOT:
 * - scan continuously in the background
 * - initiate pairing or connections on discovery results
 * - acquire wake locks
 */
class BluetoothDiscoveryController(
    private val context: Context,
    private val adapterProvider: () -> BluetoothAdapter?,
    private val hasScanPermission: () -> Boolean,
    private val hasConnectPermission: () -> Boolean
) {

    private val appContext = context.applicationContext
    private val discoveredByAddress = LinkedHashMap<String, NearbyBluetoothDevice>()
    private var receiverRegistered = false

    private val _nearbyDevices = MutableStateFlow<List<NearbyBluetoothDevice>>(emptyList())
    val nearbyDevices: StateFlow<List<NearbyBluetoothDevice>> = _nearbyDevices.asStateFlow()

    private val _status = MutableStateFlow(BluetoothDiscoveryStatus.IDLE)
    val status: StateFlow<BluetoothDiscoveryStatus> = _status.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _bondingAddresses = MutableStateFlow<Set<String>>(emptySet())
    val bondingAddresses: StateFlow<Set<String>> = _bondingAddresses.asStateFlow()

    private val discoveryReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_DISCOVERY_STARTED -> {
                    _status.value = BluetoothDiscoveryStatus.SCANNING
                    _errorMessage.value = null
                }
                BluetoothAdapter.ACTION_DISCOVERY_FINISHED -> {
                    if (_status.value == BluetoothDiscoveryStatus.SCANNING) {
                        _status.value = BluetoothDiscoveryStatus.STOPPED
                    }
                }
                BluetoothDevice.ACTION_FOUND -> handleDeviceFound(intent)
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> handleBondStateChanged(intent)
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun startScan(clearPrevious: Boolean = false): Boolean {
        _errorMessage.value = null
        val adapter = adapterProvider()
        if (adapter == null) {
            _status.value = BluetoothDiscoveryStatus.UNAVAILABLE
            return false
        }
        if (!hasScanPermission()) {
            _status.value = BluetoothDiscoveryStatus.PERMISSION_REQUIRED
            return false
        }
        val btEnabled = try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            _status.value = BluetoothDiscoveryStatus.PERMISSION_REQUIRED
            return false
        }
        if (!btEnabled) {
            _status.value = BluetoothDiscoveryStatus.BLUETOOTH_OFF
            return false
        }

        if (clearPrevious) {
            synchronized(discoveredByAddress) {
                discoveredByAddress.clear()
                _nearbyDevices.value = emptyList()
            }
        }

        ensureReceiverRegistered()

        return try {
            if (adapter.isDiscovering) {
                adapter.cancelDiscovery()
            }
            val started = adapter.startDiscovery()
            if (started) {
                _status.value = BluetoothDiscoveryStatus.SCANNING
            } else {
                _status.value = BluetoothDiscoveryStatus.ERROR
                _errorMessage.value = "Android did not start Bluetooth discovery. Confirm Bluetooth is on and try again."
            }
            started
        } catch (se: SecurityException) {
            _status.value = BluetoothDiscoveryStatus.PERMISSION_REQUIRED
            _errorMessage.value = "Bluetooth scan permission is required to discover nearby devices."
            false
        } catch (e: Exception) {
            Log.w("BtDiscoveryController", "Unable to start discovery", e)
            _status.value = BluetoothDiscoveryStatus.ERROR
            _errorMessage.value = "Unable to start nearby Bluetooth scan."
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun stopScan() {
        val adapter = adapterProvider()
        if (adapter != null && hasScanPermission()) {
            try {
                if (adapter.isDiscovering) {
                    adapter.cancelDiscovery()
                }
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
        if (_status.value == BluetoothDiscoveryStatus.SCANNING) {
            _status.value = BluetoothDiscoveryStatus.STOPPED
        }
        unregisterReceiverIfNeeded()
    }

    fun refreshResults(): Boolean = startScan(clearPrevious = true)

    fun clearResults() {
        synchronized(discoveredByAddress) {
            discoveredByAddress.clear()
            _nearbyDevices.value = emptyList()
        }
    }

    fun onBluetoothDisabled() {
        stopScan()
        _status.value = BluetoothDiscoveryStatus.BLUETOOTH_OFF
    }

    fun onPermissionMissing() {
        unregisterReceiverIfNeeded()
        _status.value = BluetoothDiscoveryStatus.PERMISSION_REQUIRED
    }

    fun release() {
        stopScan()
        unregisterReceiverIfNeeded()
    }

    /**
     * Initiates standard Android Bluetooth pairing (`BluetoothDevice.createBond()`) for a
     * discovered or unpaired device. Uses official unprivileged APIs only; Android owns
     * the confirmation dialog and subsequent A2DP profile connection.
     */
    @SuppressLint("MissingPermission")
    fun bondDevice(address: String): Pair<Boolean, String> {
        val normalized = address.trim().uppercase()
        if (normalized.isEmpty()) return false to "Invalid Bluetooth address."
        val adapter = adapterProvider() ?: return false to "Bluetooth adapter unavailable."
        if (!hasConnectPermission()) {
            return false to "Allow BLUETOOTH_CONNECT to pair with this device."
        }
        val enabled = try { adapter.isEnabled } catch (_: SecurityException) { false }
        if (!enabled) {
            return false to "Turn on Bluetooth before pairing."
        }
        return try {
            if (hasScanPermission() && adapter.isDiscovering) {
                adapter.cancelDiscovery()
                if (_status.value == BluetoothDiscoveryStatus.SCANNING) {
                    _status.value = BluetoothDiscoveryStatus.STOPPED
                }
            }
            val device = adapter.getRemoteDevice(normalized)
            when (device.bondState) {
                BluetoothDevice.BOND_BONDED -> {
                    _bondingAddresses.value = _bondingAddresses.value - normalized
                    true to "Already paired — open System Bluetooth to switch audio output."
                }
                BluetoothDevice.BOND_BONDING -> {
                    _bondingAddresses.value = _bondingAddresses.value + normalized
                    true to "Pairing already in progress..."
                }
                else -> {
                    ensureReceiverRegistered()
                    val started = device.createBond()
                    if (started) {
                        _bondingAddresses.value = _bondingAddresses.value + normalized
                        updateDeviceBondLabel(normalized, "Pairing")
                        true to "Pairing request sent. Confirm on your device or system prompt."
                    } else {
                        false to "Android could not start pairing for this device."
                    }
                }
            }
        } catch (se: SecurityException) {
            false to "Bluetooth connect permission is required to pair."
        } catch (e: IllegalArgumentException) {
            false to "Unsupported Bluetooth device address."
        } catch (e: Exception) {
            Log.w("BtDiscoveryController", "Unable to initiate bonding for $normalized", e)
            false to "Could not start Bluetooth pairing."
        }
    }

    private fun updateDeviceBondLabel(address: String, bondLabel: String) {
        synchronized(discoveredByAddress) {
            val existing = discoveredByAddress.entries.firstOrNull {
                it.key.equals(address, ignoreCase = true)
            } ?: return
            discoveredByAddress[existing.key] = existing.value.copy(bondStateLabel = bondLabel)
            _nearbyDevices.value = discoveredByAddress.values.toList()
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleDeviceFound(intent: Intent) {
        if (!hasScanPermission()) return
        val device = extractBluetoothDevice(intent) ?: return
        val address = try {
            device.address?.takeIf { it.isNotBlank() } ?: return
        } catch (_: SecurityException) {
            return
        }

        val rssiRaw = intent.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE)
        val rssiDbm = if (rssiRaw != Short.MIN_VALUE) rssiRaw.toInt() else null

        val name = if (hasConnectPermission()) {
            try {
                device.name?.takeIf { it.isNotBlank() }
            } catch (_: SecurityException) {
                null
            }
        } else null

        val bondState = if (hasConnectPermission()) {
            try {
                device.bondState
            } catch (_: SecurityException) {
                BluetoothDevice.BOND_NONE
            }
        } else BluetoothDevice.BOND_NONE

        val btClass = if (hasConnectPermission()) {
            try {
                device.bluetoothClass
            } catch (_: SecurityException) {
                null
            }
        } else null

        val uuids = if (hasConnectPermission()) {
            try {
                device.uuids
            } catch (_: SecurityException) {
                null
            }
        } else null

        val displayName = name ?: "Unnamed Device (${address.takeLast(5)})"
        val category = BluetoothDeviceClassifier.classifyFromBluetoothClass(
            btClass = btClass,
            uuids = uuids,
            rawDeviceName = name
        )
        val bondLabel = when (bondState) {
            BluetoothDevice.BOND_BONDED -> "Paired"
            BluetoothDevice.BOND_BONDING -> "Pairing"
            BluetoothDevice.BOND_NONE -> "Not Paired"
            else -> "Unknown"
        }

        val entry = NearbyBluetoothDevice(
            address = address,
            name = displayName,
            category = category,
            isLikelyAudio = category.isPrimaryAudio || category.isUncertainOrOther,
            bondStateLabel = bondLabel,
            rssiDbm = rssiDbm,
            discoveryTimestampMs = System.currentTimeMillis()
        )

        synchronized(discoveredByAddress) {
            val prev = discoveredByAddress[address]
            // Preserve previously known non-null RSSI or resolved name if subsequent packet omits it
            discoveredByAddress[address] = if (prev != null) {
                entry.copy(
                    name = if (name != null) displayName else prev.name,
                    rssiDbm = rssiDbm ?: prev.rssiDbm
                )
            } else entry

            _nearbyDevices.value = discoveredByAddress.values.sortedWith(
                compareByDescending<NearbyBluetoothDevice> { it.category.isPrimaryAudio }
                    .thenByDescending { it.category.isUncertainOrOther }
                    .thenByDescending { it.rssiDbm ?: Int.MIN_VALUE }
                    .thenBy { it.name.lowercase() }
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleBondStateChanged(intent: Intent) {
        if (!hasConnectPermission()) return
        val device = extractBluetoothDevice(intent) ?: return
        val address = try {
            device.address ?: return
        } catch (_: SecurityException) {
            return
        }
        val bondState = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
        val bondLabel = when (bondState) {
            BluetoothDevice.BOND_BONDED -> "Paired"
            BluetoothDevice.BOND_BONDING -> "Pairing"
            BluetoothDevice.BOND_NONE -> "Not Paired"
            else -> "Unknown"
        }
        val upper = address.uppercase()
        if (bondState == BluetoothDevice.BOND_BONDING) {
            _bondingAddresses.value = _bondingAddresses.value + upper
        } else {
            _bondingAddresses.value = _bondingAddresses.value - upper
        }
        updateDeviceBondLabel(address, bondLabel)
    }

    private fun extractBluetoothDevice(intent: Intent): BluetoothDevice? {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun ensureReceiverRegistered() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED)
            addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            addAction(BluetoothDevice.ACTION_FOUND)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        }
        try {
            ContextCompat.registerReceiver(
                appContext,
                discoveryReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            receiverRegistered = true
        } catch (e: Exception) {
            Log.w("BtDiscoveryController", "Failed to register discovery receiver", e)
        }
    }

    private fun unregisterReceiverIfNeeded() {
        if (!receiverRegistered) return
        try {
            appContext.unregisterReceiver(discoveryReceiver)
        } catch (_: Exception) {
        }
        receiverRegistered = false
    }
}
