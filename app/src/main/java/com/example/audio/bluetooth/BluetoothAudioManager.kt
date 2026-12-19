package com.example.audio.bluetooth

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ConcurrentHashMap

/**
 * Central Bluetooth Audio Device Manager & Connection Analyzer using official Android APIs.
 *
 * Responsibilities:
 * - Active Bluetooth audio output analysis (route, category, sample rates, PCM encodings,
 *   channel config, and read-only verified A2DP codec telemetry when exposed by OS)
 * - Paired Bluetooth audio-device inventory (`getBondedDevices` + `BluetoothA2dp`)
 * - User-initiated nearby discovery (delegated to [BluetoothDiscoveryController])
 * - Preferred Audio Device selection, persistence, and disconnect/reconnect monitoring
 *   (strictly under Android's connection management — zero forced A2DP reconnects)
 * - Independent Connection Interruption Auto-Pause preference and state reporting
 */
class BluetoothAudioManager(private val context: Context) {

    private val appContext = context.applicationContext
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val prefsStore = BluetoothPreferencesStore(appContext)
    private val inventoryProvider = BluetoothDeviceInventoryProvider(appContext, prefsStore)

    private val bluetoothAdapter: BluetoothAdapter? = try {
        val manager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        manager?.adapter ?: @Suppress("DEPRECATION") BluetoothAdapter.getDefaultAdapter()
    } catch (_: Exception) {
        null
    }

    @Volatile
    private var a2dpProxy: BluetoothA2dp? = null

    @Volatile
    private var proxyBound = false

    @Volatile
    private var stateReceiverRegistered = false

    // Latest broadcast-observed profile states by uppercase MAC address
    private val transientA2dpStates = ConcurrentHashMap<String, Int>()
    private val aclConnectedAddresses = ConcurrentHashMap.newKeySet<String>()

    private var connectPermissionDeniedFlag = false
    private var scanPermissionDeniedFlag = false
    private var lastObservedPreferredState: BluetoothBondConnectionState? = null

    private val discoveryController = BluetoothDiscoveryController(
        context = appContext,
        adapterProvider = { bluetoothAdapter },
        hasScanPermission = { hasBtScanPermission() },
        hasConnectPermission = { hasBtConnectPermission() }
    )

    private val _permissionState = MutableStateFlow(computePermissionState())
    val permissionState: StateFlow<BluetoothPermissionState> = _permissionState.asStateFlow()

    private val _connectedDevice = MutableStateFlow<BluetoothAudioDevice?>(null)
    val connectedDevice: StateFlow<BluetoothAudioDevice?> = _connectedDevice.asStateFlow()

    private val _pairedDevices = MutableStateFlow<List<PairedBluetoothAudioDevice>>(emptyList())
    val pairedDevices: StateFlow<List<PairedBluetoothAudioDevice>> = _pairedDevices.asStateFlow()

    private val _unclassifiedPairedDevices = MutableStateFlow<List<PairedBluetoothAudioDevice>>(emptyList())
    val unclassifiedPairedDevices: StateFlow<List<PairedBluetoothAudioDevice>> = _unclassifiedPairedDevices.asStateFlow()

    private val _excludedNonAudioCount = MutableStateFlow(0)
    val excludedNonAudioCount: StateFlow<Int> = _excludedNonAudioCount.asStateFlow()

    val nearbyDevices: StateFlow<List<NearbyBluetoothDevice>> = discoveryController.nearbyDevices
    val discoveryStatus: StateFlow<BluetoothDiscoveryStatus> = discoveryController.status
    val discoveryError: StateFlow<String?> = discoveryController.errorMessage
    val bondingAddresses: StateFlow<Set<String>> = discoveryController.bondingAddresses

    private val _actionNotice = MutableStateFlow<String?>(null)
    val actionNotice: StateFlow<String?> = _actionNotice.asStateFlow()

    private val _isPreferredDeviceMonitoringEnabled = MutableStateFlow(
        prefsStore.loadPreferredDeviceMonitoringEnabled()
    )
    val isPreferredDeviceMonitoringEnabled: StateFlow<Boolean> = _isPreferredDeviceMonitoringEnabled.asStateFlow()

    private val _isAutoPauseOnInterruptionEnabled = MutableStateFlow(
        prefsStore.loadAutoPauseOnInterruptionEnabled()
    )
    val isAutoPauseOnInterruptionEnabled: StateFlow<Boolean> = _isAutoPauseOnInterruptionEnabled.asStateFlow()

    private val _lastInterruptionNote = MutableStateFlow<String?>(null)
    val lastInterruptionNote: StateFlow<String?> = _lastInterruptionNote.asStateFlow()

    private val _preferredDeviceState = MutableStateFlow(buildInitialPreferredState())
    val preferredDeviceState: StateFlow<PreferredBluetoothDeviceState> = _preferredDeviceState.asStateFlow()

    private val stateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            when (intent?.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_OFF || state == BluetoothAdapter.STATE_TURNING_OFF) {
                        transientA2dpStates.clear()
                        aclConnectedAddresses.clear()
                        discoveryController.onBluetoothDisabled()
                    } else if (state == BluetoothAdapter.STATE_ON) {
                        bindA2dpProxyIfPermitted()
                    }
                    refreshBluetoothState()
                }
                BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED -> {
                    val device = extractBluetoothDevice(intent)
                    val newState = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                    val address = safeGetAddress(device)
                    if (!address.isNullOrBlank()) {
                        transientA2dpStates[address.uppercase()] = newState
                        if (newState == BluetoothProfile.STATE_CONNECTED) {
                            prefsStore.recordDeviceConnected(address)
                        }
                    }
                    refreshBluetoothState()
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    refreshBluetoothState()
                }
                BluetoothDevice.ACTION_ACL_CONNECTED -> {
                    val address = safeGetAddress(extractBluetoothDevice(intent))
                    if (!address.isNullOrBlank()) {
                        aclConnectedAddresses += address.uppercase()
                    }
                    refreshBluetoothState()
                }
                BluetoothDevice.ACTION_ACL_DISCONNECTED -> {
                    val address = safeGetAddress(extractBluetoothDevice(intent))
                    if (!address.isNullOrBlank()) {
                        aclConnectedAddresses.remove(address.uppercase())
                        transientA2dpStates[address.uppercase()] = BluetoothProfile.STATE_DISCONNECTED
                    }
                    refreshBluetoothState()
                }
            }
        }
    }

    private val a2dpServiceListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
            if (profile == BluetoothProfile.A2DP && proxy is BluetoothA2dp) {
                a2dpProxy = proxy
                refreshBluetoothState()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.A2DP) {
                a2dpProxy = null
                refreshBluetoothState()
            }
        }
    }

    init {
        registerStateReceiverIfNeeded()
        bindA2dpProxyIfPermitted()
        refreshBluetoothState()
    }

    private fun checkPermissionSafe(permission: String): Boolean {
        return try {
            appContext.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED
        } catch (_: Throwable) {
            false
        }
    }

    fun hasBtConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            checkPermissionSafe(Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            true
        }
    }

    fun hasBtScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            checkPermissionSafe(Manifest.permission.BLUETOOTH_SCAN)
        } else {
            // Android 11 and below require location permission for classic discovery results
            checkPermissionSafe(Manifest.permission.ACCESS_COARSE_LOCATION) ||
                checkPermissionSafe(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }

    private fun isAdapterEnabled(): Boolean {
        val adapter = bluetoothAdapter ?: return false
        return try {
            adapter.isEnabled
        } catch (_: SecurityException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    private fun computePermissionState(): BluetoothPermissionState {
        return BluetoothPermissionState(
            isBluetoothSupported = bluetoothAdapter != null,
            isBluetoothEnabled = isAdapterEnabled(),
            hasConnectPermission = hasBtConnectPermission(),
            hasScanPermission = hasBtScanPermission(),
            requiresLegacyLocationForScan = Build.VERSION.SDK_INT < Build.VERSION_CODES.S,
            connectPermissionDenied = connectPermissionDeniedFlag && !hasBtConnectPermission(),
            scanPermissionDenied = scanPermissionDeniedFlag && !hasBtScanPermission()
        )
    }

    fun refreshPermissions() {
        _permissionState.value = computePermissionState()
        if (hasBtConnectPermission()) {
            bindA2dpProxyIfPermitted()
        }
    }

    fun onConnectPermissionResult(granted: Boolean) {
        connectPermissionDeniedFlag = !granted
        refreshPermissions()
        if (granted) {
            bindA2dpProxyIfPermitted()
        }
        refreshBluetoothState()
    }

    fun onScanPermissionResult(granted: Boolean) {
        scanPermissionDeniedFlag = !granted
        refreshPermissions()
        if (!granted) {
            discoveryController.onPermissionMissing()
        }
    }

    fun startNearbyDiscovery(): Boolean {
        refreshPermissions()
        return discoveryController.startScan(clearPrevious = false)
    }

    fun stopNearbyDiscovery() {
        discoveryController.stopScan()
    }

    fun refreshNearbyDiscovery(): Boolean {
        refreshPermissions()
        return discoveryController.refreshResults()
    }

    fun pairNearbyDevice(address: String): Boolean {
        refreshPermissions()
        val (ok, message) = discoveryController.bondDevice(address)
        _actionNotice.value = message
        if (ok) {
            refreshBluetoothState()
        }
        return ok
    }

    fun clearActionNotice() {
        _actionNotice.value = null
    }

    fun openSystemBluetoothSettings(activityContext: Context) {
        try {
            val intent = Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                if (activityContext !is android.app.Activity) {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
            }
            activityContext.startActivity(intent)
        } catch (_: Exception) {
            _actionNotice.value = "Unable to open Android Bluetooth settings on this device."
        }
    }

    fun onManagerScreenClosed() {
        // Strictly stop discovery when leaving the discovery interface
        discoveryController.stopScan()
    }

    fun onActiveAudioRouteChanged() {
        refreshBluetoothState()
    }

    fun setPreferredDeviceMonitoringEnabled(enabled: Boolean) {
        prefsStore.savePreferredDeviceMonitoringEnabled(enabled)
        _isPreferredDeviceMonitoringEnabled.value = enabled
        updatePreferredDeviceState(recordTransition = false)
    }

    fun dismissLegacyMigrationNotice() {
        prefsStore.clearLegacyReconnectMigrationNotice()
        updatePreferredDeviceState(recordTransition = false)
    }

    fun selectPreferredDevice(device: PairedBluetoothAudioDevice) {
        prefsStore.savePreferredDevice(
            address = device.address,
            name = device.name,
            category = device.category
        )
        // Reset transition tracker so the newly chosen device reflects its current state immediately
        lastObservedPreferredState = device.connectionState
        prefsStore.saveLastPreferredEvent(
            message = "Selected as preferred device (${device.connectionState.label})"
        )
        refreshBluetoothState()
    }

    fun clearPreferredDevice() {
        prefsStore.clearPreferredDevice()
        lastObservedPreferredState = null
        refreshBluetoothState()
    }

    fun setAutoPauseOnInterruptionEnabled(enabled: Boolean) {
        prefsStore.saveAutoPauseOnInterruptionEnabled(enabled)
        _isAutoPauseOnInterruptionEnabled.value = enabled
    }

    fun recordRouteInterruption(reason: String) {
        _lastInterruptionNote.value = reason
    }

    fun recordRouteRestored(deviceName: String?) {
        val label = deviceName?.takeIf { it.isNotBlank() } ?: "Bluetooth audio route"
        _lastInterruptionNote.value = "$label available again. Playback remains paused until you resume."
    }

    fun isBluetoothAudioActive(): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { device ->
                    device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                        device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                        device.type == AudioDeviceInfo.TYPE_HEARING_AID
                }
            } else {
                _connectedDevice.value?.isA2dpActive == true
            }
        } catch (_: Throwable) {
            _connectedDevice.value?.isA2dpActive == true
        }
    }

    private fun bindA2dpProxyIfPermitted() {
        if (proxyBound || a2dpProxy != null || !hasBtConnectPermission()) return
        try {
            val bound = bluetoothAdapter?.getProfileProxy(appContext, a2dpServiceListener, BluetoothProfile.A2DP) ?: false
            proxyBound = bound
        } catch (_: SecurityException) {
        } catch (_: Throwable) {
        }
    }

    private fun registerStateReceiverIfNeeded() {
        if (stateReceiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
            addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
            addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        try {
            ContextCompat.registerReceiver(
                appContext,
                stateReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            stateReceiverRegistered = true
        } catch (e: Exception) {
            Log.w("BluetoothAudioManager", "Unable to register Bluetooth state receiver", e)
        }
    }

    fun refreshBluetoothState() {
        val perms = computePermissionState()
        _permissionState.value = perms

        try {
            val outputs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            } else {
                emptyArray()
            }
            var btDevice: AudioDeviceInfo? = null
            for (device in outputs) {
                if (device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                    device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER ||
                    device.type == AudioDeviceInfo.TYPE_HEARING_AID
                ) {
                    btDevice = device
                    break
                }
            }

            if (btDevice != null) {
                val devName = btDevice.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio Sink"
                val sampleRates = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    btDevice.sampleRates.filter { it > 0 }.distinct().sorted()
                } else emptyList()
                val primarySampleRate = sampleRates.firstOrNull() ?: 0
                val pcmEncodings = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    BluetoothDeviceClassifier.formatPcmEncodings(btDevice.encodings)
                } else emptyList()
                val channelConfig = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    BluetoothDeviceClassifier.formatChannelConfiguration(btDevice.channelCounts)
                } else "Not Exposed"
                val activeRouteLabel = when (btDevice.type) {
                    AudioDeviceInfo.TYPE_BLE_HEADSET -> "BLE Audio Headset"
                    AudioDeviceInfo.TYPE_BLE_SPEAKER -> "BLE Audio Speaker"
                    AudioDeviceInfo.TYPE_HEARING_AID -> "Hearing Aid Output"
                    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth A2DP Output"
                    else -> "Bluetooth Audio Output"
                }
                val profileDesc = when (btDevice.type) {
                    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "LE Audio / BAP"
                    AudioDeviceInfo.TYPE_HEARING_AID -> "ASHA Hearing Aid"
                    else -> "A2DP"
                }

                // Read-only codec status inspection when BLUETOOTH_CONNECT is granted;
                // never uses reflection for connecting or pairing and never guesses codecs from names.
                val stackInfo = inspectStackCodecTruthfully(btDevice)
                val resolvedAddress = stackInfo?.address?.takeIf { it.isNotBlank() }
                    ?: if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        btDevice.address.takeIf { it.isNotBlank() && it != "00:00:00:00:00:00" }.orEmpty()
                    } else ""
                if (resolvedAddress.isNotBlank()) {
                    prefsStore.recordDeviceConnected(resolvedAddress)
                }

                val category = BluetoothDeviceClassifier.classify(
                    majorDeviceClass = stackInfo?.majorDeviceClass,
                    deviceClass = stackInfo?.deviceClass,
                    serviceUuids = stackInfo?.serviceUuids ?: emptyList(),
                    rawDeviceName = devName,
                    audioDeviceInfoType = btDevice.type
                )

                if (stackInfo != null) {
                    _connectedDevice.value = BluetoothAudioDevice(
                        name = devName,
                        address = resolvedAddress,
                        isConnected = true,
                        isA2dpActive = true,
                        negotiatedCodec = stackInfo.codecName,
                        sampleRateHz = stackInfo.sampleRateHz.takeIf { it > 0 } ?: primarySampleRate,
                        bitDepth = stackInfo.bitDepth,
                        bitrateKbps = stackInfo.bitrateKbps,
                        latencyMs = 150,
                        connectionStatus = "Paired · Connected ($profileDesc)",
                        isCodecVerifiedByStack = true,
                        availableCodecsSummary = stackInfo.availableCodecsSummary,
                        bitrateProvenance = stackInfo.bitrateProvenance,
                        bitrateDetail = stackInfo.bitrateDetail,
                        category = category,
                        profileLabel = profileDesc,
                        activeRouteLabel = activeRouteLabel,
                        supportedSampleRatesHz = sampleRates,
                        availablePcmEncodings = pcmEncodings,
                        channelConfigLabel = channelConfig
                    )
                } else {
                    _connectedDevice.value = BluetoothAudioDevice(
                        name = devName,
                        address = resolvedAddress,
                        isConnected = true,
                        isA2dpActive = true,
                        negotiatedCodec = "Not Exposed",
                        sampleRateHz = primarySampleRate,
                        bitDepth = 0,
                        bitrateKbps = 0,
                        latencyMs = 0,
                        connectionStatus = "Paired · Connected ($profileDesc)",
                        isCodecVerifiedByStack = false,
                        availableCodecsSummary = null,
                        bitrateProvenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        bitrateDetail = if (!perms.hasConnectPermission && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            "Grant BLUETOOTH_CONNECT to query stack codec telemetry if exposed by Android."
                        } else {
                            "Active Bluetooth codec configuration is not exposed by Android OS."
                        },
                        category = category,
                        profileLabel = profileDesc,
                        activeRouteLabel = activeRouteLabel,
                        supportedSampleRatesHz = sampleRates,
                        availablePcmEncodings = pcmEncodings,
                        channelConfigLabel = channelConfig
                    )
                }
            } else {
                _connectedDevice.value = null
            }

            // Enumerate paired audio device inventory (only when BLUETOOTH_CONNECT is granted)
            val activeDev = _connectedDevice.value
            val inventory = inventoryProvider.loadPairedInventory(
                adapter = bluetoothAdapter,
                a2dpProxy = a2dpProxy,
                activeRouteAddress = activeDev?.address,
                activeRouteName = activeDev?.name,
                hasConnectPermission = perms.hasConnectPermission,
                transientConnectionStates = transientA2dpStates,
                aclConnectedAddresses = aclConnectedAddresses
            )
            _pairedDevices.value = inventory.primaryAudioDevices
            _unclassifiedPairedDevices.value = inventory.unclassifiedOrOtherDevices
            _excludedNonAudioCount.value = inventory.excludedNonAudioCount

            updatePreferredDeviceState(recordTransition = true)
        } catch (e: Exception) {
            Log.e("BluetoothAudioManager", "Error refreshing Bluetooth state", e)
            _connectedDevice.value = null
        }
    }

    private fun buildInitialPreferredState(): PreferredBluetoothDeviceState {
        val (lastMsg, lastTs) = prefsStore.loadLastPreferredEvent()
        return PreferredBluetoothDeviceState(
            address = prefsStore.loadPreferredDeviceAddress(),
            name = prefsStore.loadPreferredDeviceName(),
            category = prefsStore.loadPreferredDeviceCategory(),
            isMonitoringEnabled = _isPreferredDeviceMonitoringEnabled.value,
            connectionState = BluetoothBondConnectionState.UNKNOWN,
            lastEventMessage = lastMsg,
            lastEventEpochMs = lastTs,
            didMigrateLegacyReconnect = prefsStore.didMigrateLegacyReconnect()
        )
    }

    private fun updatePreferredDeviceState(recordTransition: Boolean) {
        val addr = prefsStore.loadPreferredDeviceAddress()
        val storedName = prefsStore.loadPreferredDeviceName()
        val storedCat = prefsStore.loadPreferredDeviceCategory()
        val monitoring = _isPreferredDeviceMonitoringEnabled.value
        val didMigrate = prefsStore.didMigrateLegacyReconnect()

        if (addr.isNullOrBlank()) {
            lastObservedPreferredState = null
            _preferredDeviceState.value = PreferredBluetoothDeviceState(
                address = null,
                name = null,
                category = BluetoothDeviceCategory.UNKNOWN_AUDIO,
                isMonitoringEnabled = monitoring,
                connectionState = BluetoothBondConnectionState.UNKNOWN,
                lastEventMessage = null,
                lastEventEpochMs = null,
                didMigrateLegacyReconnect = didMigrate
            )
            return
        }

        val matchingPaired = (_pairedDevices.value + _unclassifiedPairedDevices.value)
            .firstOrNull { it.address.equals(addr, ignoreCase = true) }
        val activeMatch = _connectedDevice.value?.takeIf {
            it.address.isNotBlank() && it.address.equals(addr, ignoreCase = true)
        }

        val currentState = when {
            activeMatch != null -> BluetoothBondConnectionState.PAIRED_CONNECTED
            matchingPaired != null -> matchingPaired.connectionState
            !hasBtConnectPermission() -> BluetoothBondConnectionState.UNKNOWN
            else -> BluetoothBondConnectionState.UNKNOWN
        }

        var (lastMsg, lastTs) = prefsStore.loadLastPreferredEvent()
        if (recordTransition && monitoring) {
            val prev = lastObservedPreferredState
            if (prev != null && prev != currentState) {
                val eventLabel = when (currentState) {
                    BluetoothBondConnectionState.PAIRED_CONNECTED -> "Reconnected (managed by Android)"
                    BluetoothBondConnectionState.PAIRED_DISCONNECTED -> "Disconnected"
                    BluetoothBondConnectionState.PAIRED_CONNECTING -> "Connecting..."
                    else -> currentState.label
                }
                val now = System.currentTimeMillis()
                prefsStore.saveLastPreferredEvent(eventLabel, now)
                lastMsg = eventLabel
                lastTs = now
            }
        }
        lastObservedPreferredState = currentState

        _preferredDeviceState.value = PreferredBluetoothDeviceState(
            address = addr,
            name = matchingPaired?.name ?: activeMatch?.name ?: storedName,
            category = matchingPaired?.category ?: activeMatch?.category ?: storedCat,
            isMonitoringEnabled = monitoring,
            connectionState = currentState,
            lastEventMessage = lastMsg,
            lastEventEpochMs = lastTs,
            didMigrateLegacyReconnect = didMigrate
        )
    }

    fun release() {
        discoveryController.release()
        if (stateReceiverRegistered) {
            try {
                appContext.unregisterReceiver(stateReceiver)
            } catch (_: Exception) {
            }
            stateReceiverRegistered = false
        }
        a2dpProxy?.let { proxy ->
            try {
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.A2DP, proxy)
            } catch (_: Exception) {
            }
        }
        a2dpProxy = null
        proxyBound = false
    }

    private data class StackCodecResult(
        val address: String,
        val majorDeviceClass: Int?,
        val deviceClass: Int?,
        val serviceUuids: List<String>,
        val codecName: String,
        val sampleRateHz: Int,
        val bitDepth: Int,
        val bitrateKbps: Int,
        val bitrateProvenance: BluetoothBitrateProvenance,
        val bitrateDetail: String,
        val availableCodecsSummary: String?
    )

    @SuppressLint("MissingPermission")
    private fun inspectStackCodecTruthfully(audioDev: AudioDeviceInfo): StackCodecResult? {
        if (!hasBtConnectPermission()) return null
        val proxy = a2dpProxy ?: return null
        return try {
            val activeDevices = proxy.connectedDevices
            val targetBtDev: BluetoothDevice = activeDevices.firstOrNull { dev ->
                val addrMatch = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    audioDev.address.isNotBlank() && audioDev.address.equals(dev.address, ignoreCase = true)
                } else false
                addrMatch || dev.name == audioDev.productName?.toString()
            } ?: activeDevices.firstOrNull() ?: return null

            val btClass = try { targetBtDev.bluetoothClass } catch (_: SecurityException) { null }
            val uuids = try { targetBtDev.uuids?.mapNotNull { it?.uuid?.toString() } ?: emptyList() } catch (_: SecurityException) { emptyList() }

            // Read-only codec status inspection (never invokes connection/bonding methods)
            val getStatusMethod = BluetoothA2dp::class.java.getMethod("getCodecStatus", BluetoothDevice::class.java)
            val codecStatus = getStatusMethod.invoke(proxy, targetBtDev) ?: return null

            val getConfigMethod = codecStatus.javaClass.getMethod("getCodecConfig")
            val codecConfig = getConfigMethod.invoke(codecStatus) ?: return null

            val codecType = codecConfig.javaClass.getMethod("getCodecType").invoke(codecConfig) as? Int ?: -1
            val sampleRateFlag = codecConfig.javaClass.getMethod("getSampleRate").invoke(codecConfig) as? Int ?: 0
            val bitsFlag = codecConfig.javaClass.getMethod("getBitsPerSample").invoke(codecConfig) as? Int ?: 0
            val channelModeFlag = try {
                codecConfig.javaClass.getMethod("getChannelMode").invoke(codecConfig) as? Int ?: 0
            } catch (_: Throwable) {
                0
            }
            val cs1 = try { (codecConfig.javaClass.getMethod("getCodecSpecific1").invoke(codecConfig) as? Number)?.toLong() ?: 0L } catch (_: Throwable) { 0L }
            val cs2 = try { (codecConfig.javaClass.getMethod("getCodecSpecific2").invoke(codecConfig) as? Number)?.toLong() ?: 0L } catch (_: Throwable) { 0L }
            val cs3 = try { (codecConfig.javaClass.getMethod("getCodecSpecific3").invoke(codecConfig) as? Number)?.toLong() ?: 0L } catch (_: Throwable) { 0L }
            val cs4 = try { (codecConfig.javaClass.getMethod("getCodecSpecific4").invoke(codecConfig) as? Number)?.toLong() ?: 0L } catch (_: Throwable) { 0L }

            val codecName = when (codecType) {
                0 -> "SBC (Sub-band Coding)"
                1 -> "MPEG-2/4 AAC"
                2 -> "Qualcomm aptX"
                3 -> "Qualcomm aptX HD"
                4 -> "Sony LDAC"
                5 -> "LC3 (LE Audio)"
                6 -> "Opus"
                else -> "System Codec #$codecType"
            }

            val rateHz = when (sampleRateFlag) {
                1 -> 44100
                2 -> 48000
                4 -> 88200
                8 -> 96000
                16 -> 176400
                32 -> 192000
                else -> 0
            }

            val bitDepth = when (bitsFlag) {
                1 -> 16
                2 -> 24
                4 -> 32
                else -> 0
            }

            val channelCount = if (channelModeFlag == 1) 1 else 2
            val bitrateEstimate = BluetoothBitrateEstimator.estimate(
                codecType = codecType,
                sampleRateHz = rateHz,
                channelCount = channelCount,
                channelModeFlag = channelModeFlag,
                codecSpecific1 = cs1,
                codecSpecific2 = cs2,
                codecSpecific3 = cs3,
                codecSpecific4 = cs4
            )

            val selectable = try {
                val selMethod = codecStatus.javaClass.getMethod("getCodecsSelectableCapabilities")
                @Suppress("UNCHECKED_CAST")
                val list = selMethod.invoke(codecStatus) as? List<Any> ?: emptyList()
                list.mapNotNull { cfg ->
                    val t = cfg.javaClass.getMethod("getCodecType").invoke(cfg) as? Int
                    when (t) {
                        0 -> "SBC"
                        1 -> "AAC"
                        2 -> "aptX"
                        3 -> "aptX HD"
                        4 -> "LDAC"
                        5 -> "LC3"
                        6 -> "Opus"
                        else -> null
                    }
                }.distinct().joinToString(", ").takeIf { it.isNotBlank() }
            } catch (_: Throwable) {
                null
            }

            StackCodecResult(
                address = targetBtDev.address ?: "",
                majorDeviceClass = btClass?.majorDeviceClass,
                deviceClass = btClass?.deviceClass,
                serviceUuids = uuids,
                codecName = codecName,
                sampleRateHz = rateHz,
                bitDepth = bitDepth,
                bitrateKbps = bitrateEstimate.bitrateKbps,
                bitrateProvenance = bitrateEstimate.provenance,
                bitrateDetail = bitrateEstimate.detail,
                availableCodecsSummary = selectable
            )
        } catch (_: Throwable) {
            null
        }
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

    @SuppressLint("MissingPermission")
    private fun safeGetAddress(device: BluetoothDevice?): String? {
        if (device == null || !hasBtConnectPermission()) return null
        return try {
            device.address?.takeIf { it.isNotBlank() }
        } catch (_: SecurityException) {
            null
        }
    }
}
