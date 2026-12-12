package com.example.audio.usb

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.audio.nativeengine.NativeUsbDacEngine
import com.example.audio.nativeengine.NativeUsbDacTelemetry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale

enum class GenericDriverConnectionStatus(val label: String) {
    NO_USB_DAC("No USB Audio DAC Attached"),
    PERMISSION_REQUIRED("USB Host Permission Required"),
    PERMISSION_DENIED("USB Host Permission Denied"),
    READY("USB DAC Ready for Generic Driver"),
    STREAMING_BIT_PERFECT("Generic Driver USB Bit-Perfect Active"),
    STREAMING_WITH_DSP("Generic Driver USB + Auris DSP Active"),
    OPEN_ERROR("Generic Driver USB Open Failed")
}

data class GenericDriverDiagnostics(
    val status: GenericDriverConnectionStatus = GenericDriverConnectionStatus.NO_USB_DAC,
    val isUsbDacAttached: Boolean = false,
    val hasUsbPermission: Boolean = false,
    val isStreaming: Boolean = false,
    val isKtMicroChipDetected: Boolean = false,
    val deviceName: String = "No USB DAC",
    val manufacturerName: String? = null,
    val vendorId: Int = 0,
    val productId: Int = 0,
    val uacVersionLabel: String = "UAC 1.0 / 2.0 / 3.0",
    val statusMessage: String = "Connect a USB-C DAC or dongle and select Generic Driver for direct libusb bit-perfect playback up to 32-bit / 384 kHz.",
    val activeSampleRateHz: Int = 0,
    val activeBitResolution: Int = 0,
    val activeSubslotBytes: Int = 0,
    val activeChannels: Int = 0,
    val activeAltSetting: Int = 0,
    val usbSpeedLabel: String = "—",
    val isAsyncFeedbackActive: Boolean = false,
    val hasHardwareVolumeControl: Boolean = false,
    val isoSubmitted: Long = 0L,
    val isoCompleted: Long = 0L,
    val isoErrors: Long = 0L,
    val underrunCount: Long = 0L,
    val estimatedLatencyMs: Int = 0,
    val isRawDsdActive: Boolean = false,
    val isDopActive: Boolean = false,
    val diagnosticTraceLog: String = ""
) {
    val vidPidFormatted: String
        get() = if (vendorId != 0 || productId != 0) {
            String.format(Locale.US, "VID %04X : PID %04X", vendorId, productId)
        } else {
            "—"
        }
}

/**
 * Owns Android UsbHost permission & UsbDeviceConnection lifecycle for the userspace libusb
 * Generic Driver. Strictly enforces closing NativeUsbDacEngine BEFORE closing UsbDeviceConnection
 * because libusb_wrap_sys_device() keeps fd_keep = 1 on Linux/Android usbfs.
 */
class UsbGenericDriverManager(context: Context) {

    private val appContext = context.applicationContext
    private val usbManager: UsbManager? = try {
        appContext.getSystemService(Context.USB_SERVICE) as? UsbManager
    } catch (_: Throwable) {
        null
    }
    private val usbStreamWakeLock: PowerManager.WakeLock? = try {
        (appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager)
            ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Auris:UsbGenericStreaming")
            ?.apply { setReferenceCounted(false) }
    } catch (_: Throwable) {
        null
    }

    private val lock = Any()
    private var activeConnection: UsbDeviceConnection? = null
    private var activeDevice: UsbDevice? = null
    private var activeNativeEngine: NativeUsbDacEngine? = null
    private var lastPreservedLog: String = ""
    private var permissionDeniedDeviceKey: String? = null
    private var onPermissionResultCallback: ((granted: Boolean, device: UsbDevice?) -> Unit)? = null
    private var isPermissionRequestPending = false

    private val _diagnostics = MutableStateFlow(GenericDriverDiagnostics())
    val diagnostics: StateFlow<GenericDriverDiagnostics> = _diagnostics.asStateFlow()

    private val permissionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val action = intent?.action ?: return
            when (action) {
                ACTION_USB_PERMISSION -> {
                    isPermissionRequestPending = false
                    val device: UsbDevice? = getUsbDeviceFromIntent(intent) ?: findAudioUsbDevice()
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false) ||
                        (device != null && usbManager?.hasPermission(device) == true)
                    if (!granted && device != null) {
                        permissionDeniedDeviceKey = device.deviceName
                        appendDiagnosticEvent("Android USB host permission denied by user for ${formatDeviceLabel(device)}.")
                    } else if (granted && device != null) {
                        permissionDeniedDeviceKey = null
                        appendDiagnosticEvent("Android USB host permission granted for ${formatDeviceLabel(device)}.")
                    }
                    refreshDeviceState()
                    val cb = synchronized(lock) {
                        val copy = onPermissionResultCallback
                        onPermissionResultCallback = null
                        copy
                    }
                    cb?.invoke(granted, device)
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    permissionDeniedDeviceKey = null
                    val attached = getUsbDeviceFromIntent(intent)
                    if (attached != null && isAudioUsbDevice(attached)) {
                        appendDiagnosticEvent("USB Audio device attached: ${formatDeviceLabel(attached)}")
                    }
                    refreshDeviceState()
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val detached = getUsbDeviceFromIntent(intent)
                    val matchesActive = synchronized(lock) {
                        activeDevice != null && detached != null && activeDevice?.deviceId == detached.deviceId
                    }
                    if (matchesActive) {
                        appendDiagnosticEvent("Active USB Audio device detached from host bus.")
                        closeActiveSession()
                    } else {
                        refreshDeviceState()
                    }
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        try {
            ContextCompat.registerReceiver(
                appContext,
                permissionReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
        } catch (t: Throwable) {
            Log.w(TAG, "Failed to register USB permission/hotplug receiver", t)
        }
        refreshDeviceState()
    }

    fun findAudioUsbDevice(): UsbDevice? {
        val devices = usbManager?.deviceList?.values ?: return null
        return devices.firstOrNull { isAudioUsbDevice(it) }
    }

    fun hasAudioUsbPermission(device: UsbDevice? = findAudioUsbDevice()): Boolean {
        val d = device ?: return false
        return try {
            usbManager?.hasPermission(d) == true
        } catch (_: Throwable) {
            false
        }
    }

    fun requestUsbPermission(
        device: UsbDevice? = findAudioUsbDevice(),
        onResult: ((Boolean, UsbDevice?) -> Unit)? = null
    ): Boolean {
        val target = device ?: findAudioUsbDevice()
        if (target == null || usbManager == null) {
            refreshDeviceState()
            onResult?.invoke(false, null)
            return false
        }
        if (hasAudioUsbPermission(target)) {
            permissionDeniedDeviceKey = null
            refreshDeviceState()
            onResult?.invoke(true, target)
            return true
        }
        synchronized(lock) {
            onPermissionResultCallback = onResult
            if (isPermissionRequestPending) return false
            isPermissionRequestPending = true
        }

        return try {
            val intent = Intent(ACTION_USB_PERMISSION).apply {
                setPackage(appContext.packageName)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val pendingIntent = PendingIntent.getBroadcast(appContext, 0, intent, flags)
            appendDiagnosticEvent("Requesting Android USB host permission for ${formatDeviceLabel(target)}...")
            usbManager.requestPermission(target, pendingIntent)
            refreshDeviceState()
            false
        } catch (t: Throwable) {
            synchronized(lock) {
                isPermissionRequestPending = false
                onPermissionResultCallback = null
            }
            appendDiagnosticEvent("Failed to launch USB permission dialog: ${t.message}")
            refreshDeviceState()
            onResult?.invoke(false, target)
            false
        }
    }

    data class OpenedSession(
        val engine: NativeUsbDacEngine,
        val device: UsbDevice,
        val actualSampleRate: Int,
        val actualChannels: Int,
        val actualSubslotBytes: Int,
        val actualBitResolution: Int,
        val telemetry: NativeUsbDacTelemetry?
    )

    sealed class OpenOutcome {
        data class Success(val session: OpenedSession) : OpenOutcome()
        data class PermissionNeeded(val device: UsbDevice) : OpenOutcome()
        data class Failed(val reason: String, val isNoDevice: Boolean = false) : OpenOutcome()
    }

    fun inspectCapabilitiesForConnectedDac(): UsbDescriptorCapabilities? {
        val dev = findAudioUsbDevice() ?: return null
        return try {
            UsbAudioDescriptorParser.inspectUsbDevice(usbManager, dev)
        } catch (_: Throwable) {
            null
        }
    }

    fun openAndStartSession(
        requestedSampleRate: Int,
        requestedChannels: Int,
        requestedBits: Int,
        hardwareVolumeMode: Boolean,
        initialVolumeFraction: Float,
        streamMode: Int = NativeUsbDacEngine.USB_STREAM_PCM,
        startPaused: Boolean = false
    ): OpenOutcome {
        synchronized(lock) {
            closeActiveSessionLocked()

            val device = findAudioUsbDevice()
            if (device == null || usbManager == null) {
                val msg = "No USB Audio Class DAC found on USB-C / OTG bus."
                updateStateLocked(
                    status = GenericDriverConnectionStatus.NO_USB_DAC,
                    device = null,
                    hasPerm = false,
                    message = msg,
                    telemetry = null
                )
                return OpenOutcome.Failed(msg, isNoDevice = true)
            }

            if (!hasAudioUsbPermission(device)) {
                val msg = "Tap Allow on the Android USB permission prompt to grant libusb access to ${device.productName ?: "USB DAC"}."
                updateStateLocked(
                    status = GenericDriverConnectionStatus.PERMISSION_REQUIRED,
                    device = device,
                    hasPerm = false,
                    message = msg,
                    telemetry = null
                )
                return OpenOutcome.PermissionNeeded(device)
            }

            val conn = try {
                usbManager.openDevice(device)
            } catch (t: Throwable) {
                null
            }
            if (conn == null || conn.fileDescriptor < 0) {
                val msg = "UsbManager.openDevice() failed for ${formatDeviceLabel(device)}."
                appendDiagnosticEvent("ERROR: $msg")
                updateStateLocked(
                    status = GenericDriverConnectionStatus.OPEN_ERROR,
                    device = device,
                    hasPerm = true,
                    message = msg,
                    telemetry = null
                )
                return OpenOutcome.Failed(msg)
            }

            val nativeEngine = NativeUsbDacEngine()
            if (!nativeEngine.isAvailable()) {
                try { conn.close() } catch (_: Throwable) {}
                val msg = "Native libusb1.0 / AurisUsbDacEngine shared library unavailable."
                appendDiagnosticEvent("ERROR: $msg")
                updateStateLocked(
                    status = GenericDriverConnectionStatus.OPEN_ERROR,
                    device = device,
                    hasPerm = true,
                    message = msg,
                    telemetry = null
                )
                return OpenOutcome.Failed(msg)
            }

            val rawDesc = try {
                conn.rawDescriptors
            } catch (_: Throwable) {
                null
            }

            val started = nativeEngine.openAndStart(
                sysFd = conn.fileDescriptor,
                rawDescriptors = rawDesc,
                vendorId = device.vendorId,
                productId = device.productId,
                requestedSampleRate = requestedSampleRate.coerceIn(8000, 768000),
                requestedChannels = requestedChannels.coerceIn(1, 2),
                requestedBits = requestedBits.coerceIn(16, 32),
                hardwareVolumeMode = hardwareVolumeMode,
                initialVolumeFraction = initialVolumeFraction.coerceIn(0f, 1f),
                streamMode = streamMode,
                startPaused = startPaused
            )

            val nativeLog = nativeEngine.getDiagnosticLog()
            if (nativeLog.isNotBlank()) {
                lastPreservedLog = nativeLog
            }

            if (!started) {
                val telemetry = nativeEngine.getTelemetry()
                nativeEngine.release()
                try { conn.close() } catch (_: Throwable) {}
                val msg = telemetry?.diagnosticSummary?.takeIf { it.isNotBlank() }
                    ?: "libusb failed to initialize USB DAC playback stream (check USB Diagnostic Log)."
                updateStateLocked(
                    status = GenericDriverConnectionStatus.OPEN_ERROR,
                    device = device,
                    hasPerm = true,
                    message = msg,
                    telemetry = telemetry
                )
                return OpenOutcome.Failed(msg)
            }

            val telemetry = nativeEngine.getTelemetry()
            activeDevice = device
            activeConnection = conn
            activeNativeEngine = nativeEngine
            try {
                if (usbStreamWakeLock?.isHeld != true) {
                    usbStreamWakeLock?.acquire(6 * 3600 * 1000L)
                }
            } catch (_: Throwable) {}

            val sr = telemetry?.sampleRate?.takeIf { it > 0 } ?: requestedSampleRate
            val ch = telemetry?.channels?.takeIf { it > 0 } ?: 2
            val subslot = telemetry?.subslotBytes?.takeIf { it in 2..4 } ?: 2
            val bits = telemetry?.bitResolution?.takeIf { it > 0 } ?: 16

            val modeTag = when {
                telemetry?.isRawDsdActive == true -> "Native DSD"
                telemetry?.isDopActive == true -> "DoP v1.1"
                else -> "PCM"
            }
            updateStateLocked(
                status = GenericDriverConnectionStatus.STREAMING_BIT_PERFECT,
                device = device,
                hasPerm = true,
                message = "Direct libusb ${telemetry?.uacLabel ?: "UAC"} $modeTag streaming • ${sr}Hz ${bits}-bit (${subslot}B/ch)",
                telemetry = telemetry
            )

            return OpenOutcome.Success(
                OpenedSession(
                    engine = nativeEngine,
                    device = device,
                    actualSampleRate = sr,
                    actualChannels = ch,
                    actualSubslotBytes = subslot,
                    actualBitResolution = bits,
                    telemetry = telemetry
                )
            )
        }
    }

    fun updateRuntimeTelemetry(isDspBypassed: Boolean) {
        synchronized(lock) {
            val eng = activeNativeEngine ?: return
            try {
                if (usbStreamWakeLock?.isHeld != true) {
                    usbStreamWakeLock?.acquire(6 * 3600 * 1000L)
                }
            } catch (_: Throwable) {}
            val dev = activeDevice ?: findAudioUsbDevice()
            val t = eng.getTelemetry()
            val log = eng.getDiagnosticLog()
            if (log.isNotBlank()) {
                lastPreservedLog = log
            }
            val status = if (isDspBypassed) {
                GenericDriverConnectionStatus.STREAMING_BIT_PERFECT
            } else {
                GenericDriverConnectionStatus.STREAMING_WITH_DSP
            }
            val msg = t?.diagnosticSummary?.takeIf { it.isNotBlank() }
                ?: if (isDspBypassed) {
                    "libusb UAC bit-perfect streaming active."
                } else {
                    "libusb UAC streaming with Auris DSP active."
                }
            updateStateLocked(
                status = status,
                device = dev,
                hasPerm = true,
                message = msg,
                telemetry = t
            )
        }
    }

    fun closeActiveSession() {
        synchronized(lock) {
            closeActiveSessionLocked()
            refreshDeviceStateLocked()
        }
    }

    fun closeSessionIfMatches(engine: NativeUsbDacEngine?) {
        if (engine == null) return
        synchronized(lock) {
            if (activeNativeEngine === engine) {
                closeActiveSessionLocked()
                refreshDeviceStateLocked()
            } else {
                try { engine.release() } catch (_: Throwable) {}
            }
        }
    }

    private fun closeActiveSessionLocked() {
        val eng = activeNativeEngine
        val conn = activeConnection
        activeNativeEngine = null
        activeConnection = null
        activeDevice = null

        if (eng != null) {
            try {
                val log = eng.getDiagnosticLog()
                if (log.isNotBlank()) {
                    lastPreservedLog = log
                }
            } catch (_: Throwable) {}
            // CRITICAL: stop libusb event thread & release interfaces BEFORE closing Android UsbDeviceConnection FD
            try {
                eng.release()
            } catch (_: Throwable) {}
        }
        if (conn != null) {
            try {
                conn.close()
            } catch (_: Throwable) {}
        }
        try {
            if (usbStreamWakeLock?.isHeld == true) {
                usbStreamWakeLock.release()
            }
        } catch (_: Throwable) {}
    }

    fun refreshDeviceState() {
        synchronized(lock) {
            refreshDeviceStateLocked()
        }
    }

    private fun refreshDeviceStateLocked() {
        val activeEng = activeNativeEngine
        if (activeEng != null) {
            val t = activeEng.getTelemetry()
            val log = activeEng.getDiagnosticLog()
            if (log.isNotBlank()) lastPreservedLog = log
            if (t?.isStreaming == true) {
                val currentStatus = if (_diagnostics.value.status == GenericDriverConnectionStatus.STREAMING_WITH_DSP) {
                    GenericDriverConnectionStatus.STREAMING_WITH_DSP
                } else {
                    GenericDriverConnectionStatus.STREAMING_BIT_PERFECT
                }
                updateStateLocked(
                    status = currentStatus,
                    device = activeDevice,
                    hasPerm = true,
                    message = t.diagnosticSummary,
                    telemetry = t
                )
                return
            }
        }

        val dev = findAudioUsbDevice()
        if (dev == null) {
            updateStateLocked(
                status = GenericDriverConnectionStatus.NO_USB_DAC,
                device = null,
                hasPerm = false,
                message = "No USB Audio DAC detected on USB-C / OTG bus.",
                telemetry = null
            )
            return
        }

        val hasPerm = hasAudioUsbPermission(dev)
        val status = when {
            hasPerm -> GenericDriverConnectionStatus.READY
            permissionDeniedDeviceKey == dev.deviceName -> GenericDriverConnectionStatus.PERMISSION_DENIED
            else -> GenericDriverConnectionStatus.PERMISSION_REQUIRED
        }
        val msg = when (status) {
            GenericDriverConnectionStatus.READY ->
                "USB permission granted for ${formatDeviceLabel(dev)}. Ready for direct libusb PCM (up to 32-bit / 384 kHz)."
            GenericDriverConnectionStatus.PERMISSION_DENIED ->
                "USB host permission was denied. Tap Grant USB Permission to use Generic Driver with ${formatDeviceLabel(dev)}."
            else ->
                "USB host permission needed so Generic Driver can detach Android kernel audio and open ${formatDeviceLabel(dev)}."
        }
        updateStateLocked(
            status = status,
            device = dev,
            hasPerm = hasPerm,
            message = msg,
            telemetry = null
        )
    }

    private fun updateStateLocked(
        status: GenericDriverConnectionStatus,
        device: UsbDevice?,
        hasPerm: Boolean,
        message: String,
        telemetry: NativeUsbDacTelemetry?
    ) {
        val vid = telemetry?.vendorId?.takeIf { it != 0 } ?: device?.vendorId ?: 0
        val pid = telemetry?.productId?.takeIf { it != 0 } ?: device?.productId ?: 0
        val isKt = telemetry?.isKtMicroQuirkApplied == true || vid == KT_MICRO_VENDOR_ID
        val uacVersionLabel = when {
            telemetry != null && telemetry.uacVersion > 0 -> telemetry.uacLabel
            device != null -> inferUacLabelFromDevice(device)
            else -> "UAC 1.0 / 2.0 / 3.0"
        }

        _diagnostics.value = GenericDriverDiagnostics(
            status = status,
            isUsbDacAttached = device != null,
            hasUsbPermission = hasPerm,
            isStreaming = telemetry?.isStreaming == true,
            isKtMicroChipDetected = isKt,
            deviceName = device?.productName?.takeIf { it.isNotBlank() } ?: "USB Audio DAC",
            manufacturerName = device?.manufacturerName?.takeIf { it.isNotBlank() },
            vendorId = vid,
            productId = pid,
            uacVersionLabel = uacVersionLabel,
            statusMessage = message,
            activeSampleRateHz = telemetry?.sampleRate ?: 0,
            activeBitResolution = telemetry?.bitResolution ?: 0,
            activeSubslotBytes = telemetry?.subslotBytes ?: 0,
            activeChannels = telemetry?.channels ?: 0,
            activeAltSetting = telemetry?.altSetting ?: 0,
            usbSpeedLabel = telemetry?.usbSpeedLabel ?: "—",
            isAsyncFeedbackActive = telemetry?.hasFeedbackEndpoint == true && telemetry.isAsyncMode,
            hasHardwareVolumeControl = telemetry?.hasHardwareVolume == true,
            isoSubmitted = telemetry?.isoTransfersSubmitted ?: 0L,
            isoCompleted = telemetry?.isoTransfersCompleted ?: 0L,
            isoErrors = telemetry?.isoTransferErrors ?: 0L,
            underrunCount = telemetry?.underrunEvents ?: 0L,
            estimatedLatencyMs = telemetry?.estimatedLatencyMs ?: 0,
            isRawDsdActive = telemetry?.isRawDsdActive == true,
            isDopActive = telemetry?.isDopActive == true,
            diagnosticTraceLog = lastPreservedLog
        )
    }

    private fun appendDiagnosticEvent(line: String) {
        lastPreservedLog = buildString {
            if (lastPreservedLog.isNotBlank()) {
                append(lastPreservedLog.trimEnd())
                append('\n')
            }
            append("[Host] ")
            append(line)
        }.takeLast(8000)
        _diagnostics.value = _diagnostics.value.copy(diagnosticTraceLog = lastPreservedLog)
    }

    fun clearDiagnosticLog() {
        synchronized(lock) {
            lastPreservedLog = ""
            _diagnostics.value = _diagnostics.value.copy(diagnosticTraceLog = "")
        }
    }

    fun release() {
        closeActiveSession()
        try {
            appContext.unregisterReceiver(permissionReceiver)
        } catch (_: Throwable) {}
    }

    companion object {
        private const val TAG = "UsbGenericDriverManager"
        private const val ACTION_USB_PERMISSION = "com.example.USB_PERMISSION"
        private const val KT_MICRO_VENDOR_ID = 0x31B2

        fun isAudioUsbDevice(device: UsbDevice?): Boolean {
            if (device == null) return false
            for (i in 0 until device.interfaceCount) {
                if (device.getInterface(i).interfaceClass == UsbConstants.USB_CLASS_AUDIO) {
                    return true
                }
            }
            return false
        }

        private fun inferUacLabelFromDevice(device: UsbDevice): String {
            var maxProto = -1
            for (i in 0 until device.interfaceCount) {
                val intf = device.getInterface(i)
                if (intf.interfaceClass == UsbConstants.USB_CLASS_AUDIO && intf.interfaceProtocol > maxProto) {
                    maxProto = intf.interfaceProtocol
                }
            }
            return when (maxProto) {
                0x30 -> "UAC 3.0"
                0x20 -> "UAC 2.0"
                0x00 -> "UAC 1.0"
                else -> "UAC"
            }
        }

        private fun formatDeviceLabel(device: UsbDevice): String {
            val name = device.productName?.takeIf { it.isNotBlank() } ?: "USB DAC"
            return String.format(Locale.US, "%s (%04X:%04X)", name, device.vendorId, device.productId)
        }

        @Suppress("DEPRECATION")
        private fun getUsbDeviceFromIntent(intent: Intent): UsbDevice? {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
            } else {
                intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
            }
        }
    }
}
