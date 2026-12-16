package com.example.audio.nativeengine

import android.util.Log

data class NativeUsbDacTelemetry(
    val isDeviceOpen: Boolean = false,
    val isStreaming: Boolean = false,
    val isPaused: Boolean = false,
    val isDisconnected: Boolean = false,
    val vendorId: Int = 0,
    val productId: Int = 0,
    val uacVersion: Int = 0,
    val usbSpeedCode: Int = 0,
    val acInterface: Int = -1,
    val asInterface: Int = -1,
    val altSetting: Int = 0,
    val sampleRate: Int = 0,
    val channels: Int = 2,
    val subslotBytes: Int = 2,
    val bitResolution: Int = 16,
    val maxPacketBytes: Int = 0,
    val packetsPerSecond: Int = 1000,
    val hasFeedbackEndpoint: Boolean = false,
    val isAsyncMode: Boolean = false,
    val hasHardwareVolume: Boolean = false,
    val isKtMicroQuirkApplied: Boolean = false,
    val featureUnitId: Int = 0,
    val hardwareVolumeRaw16: Int = 0,
    val hardwareVolumeFraction: Float = 1.0f,
    val lastLibusbError: Int = 0,
    val ringFilledFrames: Int = 0,
    val estimatedLatencyMs: Int = 0,
    val isRawDsdActive: Boolean = false,
    val isDopActive: Boolean = false,
    val isoTransfersSubmitted: Long = 0L,
    val isoTransfersCompleted: Long = 0L,
    val isoTransferErrors: Long = 0L,
    val underrunEvents: Long = 0L,
    val framesWrittenToRing: Long = 0L,
    val framesSentToUsb: Long = 0L,
    val feedbackFreqQ16: Long = 0L,
    val diagnosticSummary: String = ""
) {
    val uacLabel: String
        get() = when (uacVersion) {
            1 -> "UAC 1.0"
            2 -> "UAC 2.0"
            3 -> "UAC 3.0"
            else -> "UAC"
        }

    val usbSpeedLabel: String
        get() = when (usbSpeedCode) {
            1 -> "Low-Speed (1.5 Mbps)"
            2 -> "Full-Speed (12 Mbps)"
            3 -> "High-Speed (480 Mbps)"
            4 -> "SuperSpeed (5 Gbps)"
            5 -> "SuperSpeed+ (10 Gbps)"
            else -> "USB Speed #$usbSpeedCode"
        }

    val pcmEncodingLabel: String
        get() = when {
            isRawDsdActive -> "Native DSD Raw (${subslotBytes * 8}-bit packed)"
            isDopActive && subslotBytes == 4 -> "DoP v1.1 (24-bit DSD-over-PCM in 32-bit LE)"
            isDopActive -> "DoP v1.1 (24-bit Packed DSD-over-PCM)"
            subslotBytes == 4 -> if (bitResolution == 24) "24-bit in 32-bit LE (S32_LE)" else "32-bit LE PCM (S32_LE)"
            subslotBytes == 3 -> "24-bit Packed LE (S24_3LE)"
            else -> "16-bit LE PCM (S16_LE)"
        }
}

/**
 * Kotlin JNI bridge to CinencciUsbDacEngine (libusb UAC1 / UAC2 / UAC3 userspace PCM driver).
 * Completely independent from Android's AudioTrack / AAudio mixer paths.
 */
class NativeUsbDacEngine {

    private var nativeHandle: Long = 0L
    private val handleLock = Any()

    init {
        if (NativeAAudioEngine.isNativeLoaded()) {
            try {
                nativeHandle = nativeCreateEngine()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to instantiate NativeUsbDacEngine", t)
                nativeHandle = 0L
            }
        }
    }

    fun isAvailable(): Boolean = NativeAAudioEngine.isNativeLoaded() && nativeHandle != 0L

    fun openAndStart(
        sysFd: Int,
        rawDescriptors: ByteArray?,
        vendorId: Int,
        productId: Int,
        requestedSampleRate: Int,
        requestedChannels: Int,
        requestedBits: Int,
        hardwareVolumeMode: Boolean,
        initialVolumeFraction: Float,
        streamMode: Int = USB_STREAM_PCM,
        startPaused: Boolean = false
    ): Boolean = synchronized(handleLock) {
        if (!isAvailable() || sysFd < 0) return false
        return try {
            nativeOpenAndStartEx(
                handle = nativeHandle,
                sysFd = sysFd,
                rawDescriptors = rawDescriptors,
                vendorId = vendorId,
                productId = productId,
                requestedSampleRate = requestedSampleRate,
                requestedChannels = requestedChannels,
                requestedBits = requestedBits,
                hardwareVolumeMode = hardwareVolumeMode,
                initialVolumeFraction = initialVolumeFraction.coerceIn(0f, 1f),
                streamMode = streamMode,
                startPaused = startPaused
            )
        } catch (t: Throwable) {
            Log.e(TAG, "nativeOpenAndStartEx error", t)
            false
        }
    }

    fun pause(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativePause(nativeHandle)
    }

    fun resume(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativeResume(nativeHandle)
    }

    fun flush(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativeFlush(nativeHandle)
    }

    fun drain(timeoutMs: Int = 1500): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        try {
            nativeDrain(nativeHandle, timeoutMs)
        } catch (_: Throwable) {
            false
        }
    }

    fun abortWrites() {
        val h = nativeHandle
        if (NativeAAudioEngine.isNativeLoaded() && h != 0L) {
            try {
                nativeAbortWrites(h)
            } catch (_: Throwable) {}
        }
    }

    fun stopAndClose() = synchronized(handleLock) {
        if (isAvailable()) {
            try {
                nativeStopAndClose(nativeHandle)
            } catch (_: Throwable) {}
        }
    }

    fun setHardwareVolume(fraction: Float) {
        val h = nativeHandle
        if (NativeAAudioEngine.isNativeLoaded() && h != 0L) {
            try {
                nativeSetHardwareVolume(h, fraction.coerceIn(0f, 1f))
            } catch (_: Throwable) {}
        }
    }

    fun setDuckGain(gain: Float) {
        val h = nativeHandle
        if (NativeAAudioEngine.isNativeLoaded() && h != 0L) {
            try {
                nativeSetDuckGain(h, gain.coerceIn(0f, 1f))
            } catch (_: Throwable) {}
        }
    }

    fun writeBytes(data: ByteArray, offsetBytes: Int, countBytes: Int): Int {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return -1
        return nativeWriteBytes(h, data, offsetBytes, countBytes)
    }

    fun getTelemetry(): NativeUsbDacTelemetry? {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return null
        val ints = IntArray(23)
        val longs = LongArray(7)
        val floats = FloatArray(1)
        val summary = try {
            nativeGetTelemetry(h, ints, longs, floats)
        } catch (_: Throwable) {
            return null
        }
        val flags = ints[17]
        return NativeUsbDacTelemetry(
            isDeviceOpen = ints[0] != 0,
            isStreaming = ints[1] != 0,
            isPaused = ints[2] != 0,
            isDisconnected = ints[3] != 0,
            vendorId = ints[4],
            productId = ints[5],
            uacVersion = ints[6],
            usbSpeedCode = ints[7],
            acInterface = ints[8],
            asInterface = ints[9],
            altSetting = ints[10],
            sampleRate = ints[11],
            channels = ints[12],
            subslotBytes = ints[13],
            bitResolution = ints[14],
            maxPacketBytes = ints[15],
            packetsPerSecond = ints[16],
            hasFeedbackEndpoint = (flags and 1) != 0,
            isAsyncMode = (flags and 2) != 0,
            hasHardwareVolume = (flags and 4) != 0,
            isKtMicroQuirkApplied = (flags and 8) != 0,
            isRawDsdActive = (flags and 16) != 0,
            isDopActive = (flags and 32) != 0,
            featureUnitId = ints[18],
            hardwareVolumeRaw16 = ints[19],
            hardwareVolumeFraction = floats[0],
            lastLibusbError = ints[20],
            ringFilledFrames = ints[21],
            estimatedLatencyMs = ints[22],
            isoTransfersSubmitted = longs[0],
            isoTransfersCompleted = longs[1],
            isoTransferErrors = longs[2],
            underrunEvents = longs[3],
            framesWrittenToRing = longs[4],
            framesSentToUsb = longs[5],
            feedbackFreqQ16 = longs[6],
            diagnosticSummary = summary
        )
    }

    fun getDiagnosticLog(): String {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return ""
        return try {
            nativeGetDiagnosticLog(h)
        } catch (_: Throwable) {
            ""
        }
    }

    fun release() {
        synchronized(handleLock) {
            if (NativeAAudioEngine.isNativeLoaded() && nativeHandle != 0L) {
                try {
                    nativeStopAndClose(nativeHandle)
                    nativeDestroyEngine(nativeHandle)
                } catch (_: Throwable) {}
                nativeHandle = 0L
            }
        }
    }

    private external fun nativeCreateEngine(): Long
    private external fun nativeDestroyEngine(handle: Long)
    private external fun nativeOpenAndStart(
        handle: Long,
        sysFd: Int,
        rawDescriptors: ByteArray?,
        vendorId: Int,
        productId: Int,
        requestedSampleRate: Int,
        requestedChannels: Int,
        requestedBits: Int,
        hardwareVolumeMode: Boolean,
        initialVolumeFraction: Float
    ): Boolean

    private external fun nativeOpenAndStartEx(
        handle: Long,
        sysFd: Int,
        rawDescriptors: ByteArray?,
        vendorId: Int,
        productId: Int,
        requestedSampleRate: Int,
        requestedChannels: Int,
        requestedBits: Int,
        hardwareVolumeMode: Boolean,
        initialVolumeFraction: Float,
        streamMode: Int,
        startPaused: Boolean
    ): Boolean

    private external fun nativePause(handle: Long): Boolean
    private external fun nativeResume(handle: Long): Boolean
    private external fun nativeFlush(handle: Long): Boolean
    private external fun nativeDrain(handle: Long, timeoutMs: Int): Boolean
    private external fun nativeAbortWrites(handle: Long)
    private external fun nativeStopAndClose(handle: Long)
    private external fun nativeSetHardwareVolume(handle: Long, fraction: Float)
    private external fun nativeSetDuckGain(handle: Long, gain: Float)
    private external fun nativeWriteBytes(handle: Long, data: ByteArray, offsetBytes: Int, countBytes: Int): Int
    private external fun nativeGetTelemetry(
        handle: Long,
        outInts: IntArray,
        outLongs: LongArray,
        outFloats: FloatArray
    ): String

    private external fun nativeGetDiagnosticLog(handle: Long): String

    companion object {
        private const val TAG = "NativeUsbDacEngine"
        const val USB_STREAM_PCM = 0
        const val USB_STREAM_DOP = 1
        const val USB_STREAM_NATIVE_DSD = 2
    }
}
