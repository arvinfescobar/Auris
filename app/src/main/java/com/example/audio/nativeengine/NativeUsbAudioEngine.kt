package com.example.audio.nativeengine

import android.util.Log

data class NativeUsbAudioTelemetry(
    val isOpen: Boolean = false,
    val isRunning: Boolean = false,
    val isPaused: Boolean = false,
    val hasFatalError: Boolean = false,
    val clockSyncLocked: Boolean = false,
    val feedbackStalled: Boolean = false,
    val sampleRateHz: Int = 0,
    val channels: Int = 0,
    val bytesPerSample: Int = 0,
    val lastErrno: Int = 0,
    val urbSubmitted: Long = 0L,
    val urbCompleted: Long = 0L,
    val urbErrors: Long = 0L,
    val feedbackPackets: Long = 0L,
    val ringUnderruns: Long = 0L,
    val ringOverruns: Long = 0L,
    val framesWritten: Long = 0L,
    val feedbackLastHz: Float = 0f,
    val lastErrorDetail: String = ""
)

class NativeUsbAudioEngine {

    private var nativeHandle: Long = 0L
    private val handleLock = Any()

    init {
        if (NativeAAudioEngine.isNativeLoaded()) {
            try {
                nativeHandle = nativeCreateEngine()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to instantiate NativeUsbAudioEngine", t)
                nativeHandle = 0L
            }
        }
    }

    fun isAvailable(): Boolean = NativeAAudioEngine.isNativeLoaded() && nativeHandle != 0L

    fun configureAndOpen(
        usbFd: Int,
        acInterfaceNumber: Int,
        asInterfaceNumber: Int,
        alternateSetting: Int,
        uacProtocol: Int,
        clockSourceId: Int,
        outEndpointAddress: Int,
        outMaxPacketSize: Int,
        outInterval: Int,
        outSyncType: Int,
        feedbackEndpointAddress: Int,
        feedbackMaxPacketSize: Int,
        feedbackInterval: Int,
        isHighSpeed: Boolean,
        sampleRateHz: Int,
        channels: Int,
        bytesPerSample: Int
    ): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        return try {
            nativeConfigureAndOpen(
                handle = nativeHandle,
                usbFd = usbFd,
                acInterfaceNumber = acInterfaceNumber,
                asInterfaceNumber = asInterfaceNumber,
                alternateSetting = alternateSetting,
                uacProtocol = uacProtocol,
                clockSourceId = clockSourceId,
                outEndpointAddress = outEndpointAddress,
                outMaxPacketSize = outMaxPacketSize,
                outInterval = outInterval,
                outSyncType = outSyncType,
                feedbackEndpointAddress = feedbackEndpointAddress,
                feedbackMaxPacketSize = feedbackMaxPacketSize,
                feedbackInterval = feedbackInterval,
                isHighSpeed = isHighSpeed,
                sampleRateHz = sampleRateHz,
                channels = channels,
                bytesPerSample = bytesPerSample
            )
        } catch (t: Throwable) {
            Log.e(TAG, "configureAndOpen error", t)
            false
        }
    }

    fun start(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativeStart(nativeHandle)
    }

    fun pause(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativePause(nativeHandle)
    }

    fun resume(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativeResume(nativeHandle)
    }

    fun flush() = synchronized(handleLock) {
        if (isAvailable()) nativeFlush(nativeHandle)
    }

    fun stop() = synchronized(handleLock) {
        if (isAvailable()) nativeStop(nativeHandle)
    }

    fun closeStream() = synchronized(handleLock) {
        if (isAvailable()) nativeCloseStream(nativeHandle)
    }

    fun writePcmBytes(data: ByteArray, offsetBytes: Int, numBytes: Int): Int {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return -1
        return nativeWritePcmBytes(h, data, offsetBytes, numBytes)
    }

    fun getRingBufferFillBytes(): Int {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return 0
        return try {
            nativeGetRingBufferFillBytes(h)
        } catch (_: Throwable) {
            0
        }
    }

    fun setFeatureUnitVolume(acInterfaceNumber: Int, featureUnitId: Int, volumeDbFixed: Int): Boolean {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return false
        return nativeSetFeatureUnitVolume(h, acInterfaceNumber, featureUnitId, volumeDbFixed)
    }

    fun setFeatureUnitMute(acInterfaceNumber: Int, featureUnitId: Int, muted: Boolean): Boolean {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return false
        return nativeSetFeatureUnitMute(h, acInterfaceNumber, featureUnitId, muted)
    }

    fun getTelemetry(): NativeUsbAudioTelemetry? {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return null
        val ints = IntArray(10)
        val longs = LongArray(7)
        val floats = FloatArray(1)
        val detail = nativeGetTelemetry(h, ints, longs, floats)
        return NativeUsbAudioTelemetry(
            isOpen = ints[0] != 0,
            isRunning = ints[1] != 0,
            isPaused = ints[2] != 0,
            hasFatalError = ints[3] != 0,
            clockSyncLocked = ints[4] != 0,
            feedbackStalled = ints[5] != 0,
            sampleRateHz = ints[6],
            channels = ints[7],
            bytesPerSample = ints[8],
            lastErrno = ints[9],
            urbSubmitted = longs[0],
            urbCompleted = longs[1],
            urbErrors = longs[2],
            feedbackPackets = longs[3],
            ringUnderruns = longs[4],
            ringOverruns = longs[5],
            framesWritten = longs[6],
            feedbackLastHz = floats[0],
            lastErrorDetail = detail
        )
    }

    fun release() {
        synchronized(handleLock) {
            if (NativeAAudioEngine.isNativeLoaded() && nativeHandle != 0L) {
                try {
                    nativeCloseStream(nativeHandle)
                    nativeDestroyEngine(nativeHandle)
                } catch (_: Throwable) {
                }
                nativeHandle = 0L
            }
        }
    }

    private external fun nativeCreateEngine(): Long
    private external fun nativeDestroyEngine(handle: Long)
    private external fun nativeConfigureAndOpen(
        handle: Long,
        usbFd: Int,
        acInterfaceNumber: Int,
        asInterfaceNumber: Int,
        alternateSetting: Int,
        uacProtocol: Int,
        clockSourceId: Int,
        outEndpointAddress: Int,
        outMaxPacketSize: Int,
        outInterval: Int,
        outSyncType: Int,
        feedbackEndpointAddress: Int,
        feedbackMaxPacketSize: Int,
        feedbackInterval: Int,
        isHighSpeed: Boolean,
        sampleRateHz: Int,
        channels: Int,
        bytesPerSample: Int
    ): Boolean

    private external fun nativeStart(handle: Long): Boolean
    private external fun nativePause(handle: Long): Boolean
    private external fun nativeResume(handle: Long): Boolean
    private external fun nativeFlush(handle: Long)
    private external fun nativeStop(handle: Long)
    private external fun nativeCloseStream(handle: Long)
    private external fun nativeWritePcmBytes(handle: Long, data: ByteArray, offsetBytes: Int, numBytes: Int): Int
    private external fun nativeGetRingBufferFillBytes(handle: Long): Int
    private external fun nativeSetFeatureUnitVolume(handle: Long, acInterfaceNumber: Int, featureUnitId: Int, volumeDbFixed: Int): Boolean
    private external fun nativeSetFeatureUnitMute(handle: Long, acInterfaceNumber: Int, featureUnitId: Int, muted: Boolean): Boolean
    private external fun nativeGetTelemetry(
        handle: Long,
        outInts: IntArray,
        outLongs: LongArray,
        outFloats: FloatArray
    ): String

    companion object {
        private const val TAG = "NativeUsbAudioEngine"
    }
}
