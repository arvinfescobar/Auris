package com.example.audio.bluetooth

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class BluetoothAudioDevice(
    val name: String,
    val address: String = "",
    val isConnected: Boolean,
    val isA2dpActive: Boolean,
    val negotiatedCodec: String,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val bitrateKbps: Int,
    val latencyMs: Int,
    val connectionStatus: String,
    val isCodecVerifiedByStack: Boolean = false,
    val availableCodecsSummary: String? = null,
    val bitrateProvenance: BluetoothBitrateProvenance = BluetoothBitrateProvenance.NOT_EXPOSED,
    val bitrateDetail: String = "Dynamic A2DP bitrate not exposed by OS"
)

class BluetoothAudioManager(private val context: Context) {

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val bluetoothAdapter: BluetoothAdapter? = try {
        BluetoothAdapter.getDefaultAdapter()
    } catch (_: Exception) {
        null
    }

    @Volatile
    private var a2dpProxy: BluetoothA2dp? = null

    private val _connectedDevice = MutableStateFlow<BluetoothAudioDevice?>(null)
    val connectedDevice: StateFlow<BluetoothAudioDevice?> = _connectedDevice.asStateFlow()

    private val _isAutoReconnectEnabled = MutableStateFlow(true)
    val isAutoReconnectEnabled: StateFlow<Boolean> = _isAutoReconnectEnabled.asStateFlow()

    init {
        bindA2dpProxyIfPermitted()
        refreshBluetoothState()
    }

    private fun hasBtConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun bindA2dpProxyIfPermitted() {
        if (!hasBtConnectPermission()) return
        try {
            bluetoothAdapter?.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(profile: Int, proxy: BluetoothProfile?) {
                    if (profile == BluetoothProfile.A2DP && proxy is BluetoothA2dp) {
                        a2dpProxy = proxy
                        refreshBluetoothState()
                    }
                }

                override fun onServiceDisconnected(profile: Int) {
                    if (profile == BluetoothProfile.A2DP) {
                        a2dpProxy = null
                    }
                }
            }, BluetoothProfile.A2DP)
        } catch (_: Throwable) {
        }
    }

    fun setAutoReconnect(enabled: Boolean) {
        _isAutoReconnectEnabled.value = enabled
    }

    fun isBluetoothAudioActive(): Boolean {
        refreshBluetoothState()
        return _connectedDevice.value?.isA2dpActive == true
    }

    fun refreshBluetoothState() {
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
                    device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                ) {
                    btDevice = device
                    break
                }
            }

            if (btDevice != null) {
                val devName = btDevice.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio Sink"
                val sampleRates = btDevice.sampleRates.filter { it > 0 }.distinct().sorted()
                val primarySampleRate = sampleRates.firstOrNull() ?: 0

                // Query genuine A2DP stack codec status via reflection when BLUETOOTH_CONNECT is granted;
                // NEVER guess codecs from brand names or sample rate thresholds.
                val stackInfo = inspectStackCodecTruthfully(btDevice)
                if (stackInfo != null) {
                    _connectedDevice.value = BluetoothAudioDevice(
                        name = devName,
                        address = stackInfo.address,
                        isConnected = true,
                        isA2dpActive = true,
                        negotiatedCodec = stackInfo.codecName,
                        sampleRateHz = stackInfo.sampleRateHz.takeIf { it > 0 } ?: primarySampleRate,
                        bitDepth = stackInfo.bitDepth,
                        bitrateKbps = stackInfo.bitrateKbps,
                        latencyMs = 150,
                        connectionStatus = "Active Bluetooth A2DP Sink (Stack Reported)",
                        isCodecVerifiedByStack = true,
                        availableCodecsSummary = stackInfo.availableCodecsSummary,
                        bitrateProvenance = stackInfo.bitrateProvenance,
                        bitrateDetail = stackInfo.bitrateDetail
                    )
                } else {
                    val profileDesc = when (btDevice.type) {
                        AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER -> "LE Audio / BAP"
                        else -> "Bluetooth A2DP"
                    }
                    _connectedDevice.value = BluetoothAudioDevice(
                        name = devName,
                        isConnected = true,
                        isA2dpActive = true,
                        negotiatedCodec = "Not Exposed ($profileDesc)",
                        sampleRateHz = primarySampleRate,
                        bitDepth = 0,
                        bitrateKbps = 0,
                        latencyMs = 150,
                        connectionStatus = "Active Bluetooth Audio Sink (Codec telemetry restricted by OS)",
                        isCodecVerifiedByStack = false,
                        availableCodecsSummary = null,
                        bitrateProvenance = BluetoothBitrateProvenance.NOT_EXPOSED,
                        bitrateDetail = "Active Bluetooth codec configuration is restricted by Android OS."
                    )
                }
            } else {
                _connectedDevice.value = null
            }
        } catch (e: Exception) {
            Log.e("BluetoothAudioManager", "Error checking Bluetooth devices", e)
            _connectedDevice.value = null
        }
    }

    private data class StackCodecResult(
        val address: String,
        val codecName: String,
        val sampleRateHz: Int,
        val bitDepth: Int,
        val bitrateKbps: Int,
        val bitrateProvenance: BluetoothBitrateProvenance,
        val bitrateDetail: String,
        val availableCodecsSummary: String?
    )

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

            // BluetoothA2dp.getCodecStatus is public in framework on Android O+ (hidden on some SDK stubs, accessed safely)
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
}
