package com.example.audio.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context

data class PairedInventoryResult(
    val primaryAudioDevices: List<PairedBluetoothAudioDevice>,
    val unclassifiedOrOtherDevices: List<PairedBluetoothAudioDevice>,
    val excludedNonAudioCount: Int
)

/**
 * Enumerates bonded Bluetooth devices using official Android APIs only (`getBondedDevices()`,
 * `getBondState()`, `BluetoothClass`, `getUuids()`, and `BluetoothA2dp.getConnectionState()`).
 *
 * A paired device is never treated as connected unless the Bluetooth profile or active
 * audio output route confirms it.
 */
class BluetoothDeviceInventoryProvider(
    private val context: Context,
    private val prefsStore: BluetoothPreferencesStore
) {

    @SuppressLint("MissingPermission")
    fun loadPairedInventory(
        adapter: BluetoothAdapter?,
        a2dpProxy: BluetoothA2dp?,
        activeRouteAddress: String?,
        activeRouteName: String?,
        hasConnectPermission: Boolean,
        transientConnectionStates: Map<String, Int>,
        aclConnectedAddresses: Set<String>
    ): PairedInventoryResult {
        if (adapter == null || !hasConnectPermission) {
            return PairedInventoryResult(emptyList(), emptyList(), 0)
        }

        val bonded = try {
            adapter.bondedDevices ?: emptySet()
        } catch (_: SecurityException) {
            return PairedInventoryResult(emptyList(), emptyList(), 0)
        } catch (_: Exception) {
            return PairedInventoryResult(emptyList(), emptyList(), 0)
        }

        val history = prefsStore.loadConnectionHistory()
        val preferredAddress = prefsStore.loadPreferredDeviceAddress()

        val primary = mutableListOf<PairedBluetoothAudioDevice>()
        val uncertain = mutableListOf<PairedBluetoothAudioDevice>()
        var excludedNonAudio = 0

        for (device in bonded) {
            val address = try {
                device.address?.takeIf { it.isNotBlank() } ?: continue
            } catch (_: SecurityException) {
                continue
            }
            val rawName = try {
                device.name?.takeIf { it.isNotBlank() }
            } catch (_: SecurityException) {
                null
            }
            val displayName = rawName ?: "Bluetooth Device (${address.takeLast(5)})"
            val bondState = try {
                device.bondState
            } catch (_: SecurityException) {
                BluetoothDevice.BOND_NONE
            }
            val btClass = try {
                device.bluetoothClass
            } catch (_: SecurityException) {
                null
            }
            val uuids = try {
                device.uuids
            } catch (_: SecurityException) {
                null
            }
            val uuidStrings = uuids?.mapNotNull { it?.uuid?.toString() } ?: emptyList()

            val isActiveRouteMatch = (!activeRouteAddress.isNullOrBlank() &&
                activeRouteAddress.equals(address, ignoreCase = true)) ||
                (activeRouteAddress.isNullOrBlank() && !activeRouteName.isNullOrBlank() &&
                    rawName != null && rawName.equals(activeRouteName, ignoreCase = true))

            val category = BluetoothDeviceClassifier.classifyFromBluetoothClass(
                btClass = btClass,
                uuids = uuids,
                rawDeviceName = rawName
            )

            val profileState = resolveA2dpState(a2dpProxy, device, transientConnectionStates[address.uppercase()])
            val isAclConnected = aclConnectedAddresses.contains(address.uppercase())
            val connectionState = resolveBondConnectionState(
                bondState = bondState,
                a2dpProfileState = profileState,
                isActiveAudioRoute = isActiveRouteMatch,
                isAclConnected = isAclConnected
            )

            val isA2dpConn = profileState == BluetoothProfile.STATE_CONNECTED || isActiveRouteMatch
            val profileSummary = BluetoothDeviceClassifier.buildProfileSummary(
                serviceUuids = uuidStrings,
                isA2dpConnected = isA2dpConn
            )
            val lastConn = history[address.uppercase()]
            val isPreferred = !preferredAddress.isNullOrBlank() &&
                preferredAddress.equals(address, ignoreCase = true)

            val entry = PairedBluetoothAudioDevice(
                address = address,
                name = displayName,
                category = category,
                bondState = bondState,
                connectionState = connectionState,
                profileSummary = profileSummary,
                previouslyConnectedInCinencci = lastConn != null,
                lastConnectedEpochMs = lastConn,
                isPreferred = isPreferred
            )

            when {
                category.isPrimaryAudio -> primary += entry
                category.isUncertainOrOther -> uncertain += entry
                // Keep preferred device visible even if its classification later becomes ambiguous
                isPreferred -> uncertain += entry
                else -> excludedNonAudio++
            }
        }

        val sorter = compareByDescending<PairedBluetoothAudioDevice> { it.isPreferred }
            .thenByDescending { it.connectionState == BluetoothBondConnectionState.PAIRED_CONNECTED }
            .thenByDescending { it.connectionState == BluetoothBondConnectionState.PAIRED_CONNECTING }
            .thenByDescending { it.previouslyConnectedInCinencci }
            .thenBy { it.name.lowercase() }

        return PairedInventoryResult(
            primaryAudioDevices = primary.sortedWith(sorter),
            unclassifiedOrOtherDevices = uncertain.sortedWith(sorter),
            excludedNonAudioCount = excludedNonAudio
        )
    }

    @SuppressLint("MissingPermission")
    private fun resolveA2dpState(
        a2dpProxy: BluetoothA2dp?,
        device: BluetoothDevice,
        cachedBroadcastState: Int?
    ): Int {
        if (a2dpProxy != null) {
            try {
                return a2dpProxy.getConnectionState(device)
            } catch (_: SecurityException) {
            } catch (_: Exception) {
            }
        }
        return cachedBroadcastState ?: -1
    }

    companion object {
        /**
         * Pure helper for mapping Android bond/profile states to Cinencci's explicit UI states.
         * Never marks a paired device as connected without verified profile/route confirmation.
         */
        fun resolveBondConnectionState(
            bondState: Int,
            a2dpProfileState: Int,
            isActiveAudioRoute: Boolean,
            isAclConnected: Boolean = false
        ): BluetoothBondConnectionState {
            if (bondState == BluetoothDevice.BOND_BONDING) {
                return BluetoothBondConnectionState.PAIRING
            }
            if (bondState != BluetoothDevice.BOND_BONDED) {
                return if (bondState == BluetoothDevice.BOND_NONE) {
                    BluetoothBondConnectionState.UNPAIRED
                } else {
                    BluetoothBondConnectionState.UNKNOWN
                }
            }
            return when {
                isActiveAudioRoute || a2dpProfileState == BluetoothProfile.STATE_CONNECTED ->
                    BluetoothBondConnectionState.PAIRED_CONNECTED
                a2dpProfileState == BluetoothProfile.STATE_CONNECTING ->
                    BluetoothBondConnectionState.PAIRED_CONNECTING
                a2dpProfileState == BluetoothProfile.STATE_DISCONNECTED ->
                    BluetoothBondConnectionState.PAIRED_DISCONNECTED
                isAclConnected -> BluetoothBondConnectionState.PAIRED_DISCONNECTED
                else -> BluetoothBondConnectionState.PAIRED_DISCONNECTED
            }
        }
    }
}
