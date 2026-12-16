package com.example.audio.nativeengine

import android.media.AudioFormat
import android.os.Build
import android.util.Log

data class NativeAAudioTelemetry(
    val isStreamOpen: Boolean = false,
    val isStreamStarted: Boolean = false,
    val isDisconnected: Boolean = false,
    val requestedSharingMode: Int = NativeAAudioEngine.SHARING_MODE_EXCLUSIVE,
    val actualSharingMode: Int = NativeAAudioEngine.SHARING_MODE_SHARED,
    val requestedPerformanceMode: Int = NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY,
    val actualPerformanceMode: Int = NativeAAudioEngine.PERFORMANCE_MODE_NONE,
    val mmapVerificationMode: Int = 0, // 0 = Not MMAP, 1 = AAudioStream_isMMapUsed(), 2 = Exclusive Low-Latency MMAP Grant
    val isMMapUsed: Boolean = false,
    val sampleRate: Int = 48000,
    val hardwareSampleRate: Int = 0,
    val channelCount: Int = 2,
    val hardwareChannelCount: Int = 0,
    val aaudioFormat: Int = NativeAAudioEngine.FORMAT_PCM_I16,
    val hardwareFormat: Int = 0,
    val deviceId: Int = 0,
    val framesPerBurst: Int = 0,
    val bufferSizeInFrames: Int = 0,
    val bufferCapacityInFrames: Int = 0,
    val underrunCount: Int = 0,
    val framesWritten: Long = 0L,
    val framesRead: Long = 0L,
    val streamStateCode: Int = 0,
    val lastErrorCode: Int = 0,
    val outputLatencyMs: Int = 0
) {
    val requestedSharingLabel: String
        get() = if (requestedSharingMode == NativeAAudioEngine.SHARING_MODE_EXCLUSIVE) "EXCLUSIVE" else "SHARED"

    val actualSharingLabel: String
        get() = if (actualSharingMode == NativeAAudioEngine.SHARING_MODE_EXCLUSIVE) "EXCLUSIVE" else "SHARED"

    val actualPerfLabel: String
        get() = when (actualPerformanceMode) {
            NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY -> "LOW_LATENCY"
            NativeAAudioEngine.PERFORMANCE_MODE_POWER_SAVING -> "POWER_SAVING"
            else -> "NONE"
        }

    val requestedPerfLabel: String
        get() = when (requestedPerformanceMode) {
            NativeAAudioEngine.PERFORMANCE_MODE_LOW_LATENCY -> "LOW_LATENCY"
            NativeAAudioEngine.PERFORMANCE_MODE_POWER_SAVING -> "POWER_SAVING"
            else -> "NONE"
        }

    val androidAudioEncoding: Int
        get() = NativeAAudioEngine.aaudioFormatToAndroidEncoding(aaudioFormat)

    val streamStateLabel: String
        get() = when (streamStateCode) {
            2 -> "OPEN"
            3 -> "STARTING"
            4 -> "STARTED"
            5 -> "PAUSING"
            6 -> "PAUSED"
            7 -> "FLUSHING"
            8 -> "FLUSHED"
            9 -> "STOPPING"
            10 -> "STOPPED"
            11 -> "CLOSING"
            12 -> "CLOSED"
            13 -> "DISCONNECTED"
            else -> "IDLE"
        }
}

class NativeAAudioEngine {

    private var nativeHandle: Long = 0L
    private val handleLock = Any()

    init {
        if (isNativeLoaded()) {
            try {
                nativeHandle = nativeCreateEngine()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to instantiate native AAudio engine", t)
                nativeHandle = 0L
            }
        }
    }

    fun isAvailable(): Boolean = isNativeLoaded() && nativeHandle != 0L

    fun openStream(
        sampleRate: Int,
        channelCount: Int,
        androidEncoding: Int,
        preferExclusive: Boolean = true,
        forceMmap: Boolean = true,
        performanceMode: Int = PERFORMANCE_MODE_LOW_LATENCY,
        burstMultiplier: Int = 2,
        preferredDeviceId: Int = 0,
        isRawPcmEnabled: Boolean = true,
        halNativeRate: Int = 48000,
        bypassProcessing: Boolean = false,
        dsdSilenceMode: Int = 0
    ): Boolean {
        synchronized(handleLock) {
            if (!isAvailable()) return false
            val aaudioFmt = androidEncodingToAAudioFormat(androidEncoding)
            val allowHiResIntFormats = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
            return try {
                if (bypassProcessing || dsdSilenceMode != 0) {
                    nativeOpenStreamEx(
                        handle = nativeHandle,
                        sampleRate = sampleRate,
                        channelCount = channelCount,
                        aaudioFormat = aaudioFmt,
                        preferExclusive = preferExclusive,
                        forceMmap = forceMmap,
                        perfMode = performanceMode,
                        burstMultiplier = burstMultiplier,
                        preferredDeviceId = preferredDeviceId,
                        allowHiResIntFormats = allowHiResIntFormats,
                        isRawPcmEnabled = isRawPcmEnabled,
                        halNativeRate = halNativeRate,
                        bypassProcessing = bypassProcessing,
                        dsdSilenceMode = dsdSilenceMode
                    )
                } else {
                    nativeOpenStream(
                        handle = nativeHandle,
                        sampleRate = sampleRate,
                        channelCount = channelCount,
                        aaudioFormat = aaudioFmt,
                        preferExclusive = preferExclusive,
                        forceMmap = forceMmap,
                        perfMode = performanceMode,
                        burstMultiplier = burstMultiplier,
                        preferredDeviceId = preferredDeviceId,
                        allowHiResIntFormats = allowHiResIntFormats,
                        isRawPcmEnabled = isRawPcmEnabled,
                        halNativeRate = halNativeRate
                    )
                }
            } catch (t: Throwable) {
                Log.e(TAG, "nativeOpenStream error", t)
                false
            }
        }
    }

    fun start(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativeStartStream(nativeHandle)
    }

    fun pause(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativePauseStream(nativeHandle)
    }

    fun flush(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativeFlushStream(nativeHandle)
    }

    fun drain(timeoutMs: Int = 1800): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        try {
            nativeDrainStream(nativeHandle, timeoutMs)
        } catch (_: Throwable) {
            false
        }
    }

    fun stop(): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        nativeStopStream(nativeHandle)
    }

    fun prepareForReuse(burstMultiplier: Int = 2): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        try {
            nativePrepareForReuse(nativeHandle, burstMultiplier)
        } catch (_: Throwable) {
            false
        }
    }

    fun abortWrites() {
        val h = nativeHandle
        if (isNativeLoaded() && h != 0L) {
            try {
                nativeAbortWrites(h)
            } catch (_: Throwable) {}
        }
    }

    fun closeStream() = synchronized(handleLock) {
        if (isAvailable()) {
            nativeCloseStream(nativeHandle)
        }
    }

    fun setDuckGain(gain: Float) {
        val h = nativeHandle
        if (isNativeLoaded() && h != 0L) {
            nativeSetDuckGain(h, gain.coerceIn(0f, 1f))
        }
    }

    fun writeShorts(data: ShortArray, offset: Int, count: Int): Int {
        val h = nativeHandle
        if (!isNativeLoaded() || h == 0L) return -1
        return nativeWriteShorts(h, data, offset, count)
    }

    fun writeFloats(data: FloatArray, offset: Int, count: Int): Int {
        val h = nativeHandle
        if (!isNativeLoaded() || h == 0L) return -1
        return nativeWriteFloats(h, data, offset, count)
    }

    fun writeBytes(data: ByteArray, offset: Int, count: Int): Int {
        val h = nativeHandle
        if (!isNativeLoaded() || h == 0L) return -1
        return nativeWriteBytes(h, data, offset, count)
    }

    fun getRingBufferFillFrames(): Int {
        val h = nativeHandle
        if (!isNativeLoaded() || h == 0L) return 0
        return try {
            nativeGetRingBufferFillFrames(h)
        } catch (_: Throwable) {
            0
        }
    }

    fun getTelemetry(): NativeAAudioTelemetry? {
        val h = nativeHandle
        if (!isNativeLoaded() || h == 0L) return null
        val ints = IntArray(21)
        val longs = LongArray(4)
        if (!nativeGetTelemetry(h, ints, longs)) return null
        return NativeAAudioTelemetry(
            isStreamOpen = ints[0] != 0,
            isStreamStarted = ints[1] != 0,
            isDisconnected = ints[2] != 0,
            requestedSharingMode = ints[3],
            actualSharingMode = ints[4],
            requestedPerformanceMode = ints[5],
            actualPerformanceMode = ints[6],
            mmapVerificationMode = ints[7],
            isMMapUsed = ints[8] != 0,
            sampleRate = ints[9],
            hardwareSampleRate = ints[10],
            channelCount = ints[11],
            hardwareChannelCount = ints[12],
            aaudioFormat = ints[13],
            hardwareFormat = ints[14],
            deviceId = ints[15],
            framesPerBurst = ints[16],
            bufferSizeInFrames = ints[17],
            bufferCapacityInFrames = ints[18],
            underrunCount = ints[19],
            framesWritten = longs[0],
            framesRead = longs[1],
            streamStateCode = longs[2].toInt(),
            lastErrorCode = longs[3].toInt(),
            outputLatencyMs = ints[20]
        )
    }

    fun release() {
        synchronized(handleLock) {
            if (isNativeLoaded() && nativeHandle != 0L) {
                try {
                    nativeCloseStream(nativeHandle)
                    nativeDestroyEngine(nativeHandle)
                } catch (_: Throwable) {}
                nativeHandle = 0L
            }
        }
    }

    private external fun nativeCreateEngine(): Long
    private external fun nativeDestroyEngine(handle: Long)
    private external fun nativeOpenStream(
        handle: Long,
        sampleRate: Int,
        channelCount: Int,
        aaudioFormat: Int,
        preferExclusive: Boolean,
        forceMmap: Boolean,
        perfMode: Int,
        burstMultiplier: Int,
        preferredDeviceId: Int,
        allowHiResIntFormats: Boolean,
        isRawPcmEnabled: Boolean,
        halNativeRate: Int
    ): Boolean

    private external fun nativeOpenStreamEx(
        handle: Long,
        sampleRate: Int,
        channelCount: Int,
        aaudioFormat: Int,
        preferExclusive: Boolean,
        forceMmap: Boolean,
        perfMode: Int,
        burstMultiplier: Int,
        preferredDeviceId: Int,
        allowHiResIntFormats: Boolean,
        isRawPcmEnabled: Boolean,
        halNativeRate: Int,
        bypassProcessing: Boolean,
        dsdSilenceMode: Int
    ): Boolean

    private external fun nativeStartStream(handle: Long): Boolean
    private external fun nativePauseStream(handle: Long): Boolean
    private external fun nativeFlushStream(handle: Long): Boolean
    private external fun nativeDrainStream(handle: Long, timeoutMs: Int): Boolean
    private external fun nativeStopStream(handle: Long): Boolean
    private external fun nativePrepareForReuse(handle: Long, burstMultiplier: Int): Boolean
    private external fun nativeAbortWrites(handle: Long)
    private external fun nativeCloseStream(handle: Long)
    private external fun nativeSetDuckGain(handle: Long, gain: Float)
    private external fun nativeWriteShorts(handle: Long, data: ShortArray, offsetShorts: Int, countShorts: Int): Int
    private external fun nativeWriteFloats(handle: Long, data: FloatArray, offsetFloats: Int, countFloats: Int): Int
    private external fun nativeWriteBytes(handle: Long, data: ByteArray, offsetBytes: Int, countBytes: Int): Int
    private external fun nativeGetTelemetry(handle: Long, outInts: IntArray, outLongs: LongArray): Boolean
    private external fun nativeGetRingBufferFillFrames(handle: Long): Int
    private external fun nativeErrorCodeToText(errorCode: Int): String

    fun errorCodeToText(errorCode: Int): String {
        if (!isNativeLoaded()) return "AAUDIO_ERROR($errorCode)"
        return try {
            nativeErrorCodeToText(errorCode)
        } catch (_: Throwable) {
            "AAUDIO_ERROR($errorCode)"
        }
    }

    companion object {
        private const val TAG = "NativeAAudioEngine"

        const val SHARING_MODE_EXCLUSIVE = 0
        const val SHARING_MODE_SHARED = 1

        const val PERFORMANCE_MODE_NONE = 10
        const val PERFORMANCE_MODE_POWER_SAVING = 11
        const val PERFORMANCE_MODE_LOW_LATENCY = 12

        const val DSD_SILENCE_PCM = 0
        const val DSD_SILENCE_NATIVE = 1
        const val DSD_SILENCE_DOP = 2

        const val FORMAT_PCM_I16 = 1
        const val FORMAT_PCM_FLOAT = 2
        const val FORMAT_PCM_I24_PACKED = 3
        const val FORMAT_PCM_I32 = 4
        const val FORMAT_DSD = 5 // Maps Android ENCODING_DSD -> native AAUDIO_FORMAT_PCM_I32 / packed 32-bit container when passed through

        @Volatile
        private var libraryLoaded: Boolean? = null

        fun isNativeLoaded(): Boolean {
            libraryLoaded?.let { return it }
            return synchronized(this) {
                libraryLoaded ?: run {
                    val loaded = try {
                        try {
                            System.loadLibrary("usb1.0")
                        } catch (_: Throwable) {
                            // Fall through; linker may still resolve DT_NEEDED directly from apk lib dir
                        }
                        System.loadLibrary("cinencci_aaudio")
                        true
                    } catch (t: UnsatisfiedLinkError) {
                        Log.i(TAG, "libcinencci_aaudio.so unavailable on this runtime (${t.message}); AudioTrack fallback active")
                        false
                    } catch (t: Throwable) {
                        Log.w(TAG, "Native library load failed", t)
                        false
                    }
                    libraryLoaded = loaded
                    loaded
                }
            }
        }

        fun androidEncodingToAAudioFormat(encoding: Int): Int {
            return when {
                encoding == NativeDecodeEngine.ENCODING_DSD -> FORMAT_PCM_I32
                encoding == AudioFormat.ENCODING_PCM_FLOAT -> FORMAT_PCM_FLOAT
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> FORMAT_PCM_I24_PACKED
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    encoding == AudioFormat.ENCODING_PCM_32BIT -> FORMAT_PCM_I32
                else -> FORMAT_PCM_I16
            }
        }

        fun aaudioFormatToAndroidEncoding(aaudioFormat: Int): Int {
            return when (aaudioFormat) {
                FORMAT_PCM_FLOAT -> AudioFormat.ENCODING_PCM_FLOAT
                FORMAT_PCM_I24_PACKED -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AudioFormat.ENCODING_PCM_24BIT_PACKED
                } else {
                    AudioFormat.ENCODING_PCM_FLOAT
                }
                FORMAT_PCM_I32 -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    AudioFormat.ENCODING_PCM_32BIT
                } else {
                    AudioFormat.ENCODING_PCM_FLOAT
                }
                else -> AudioFormat.ENCODING_PCM_16BIT
            }
        }
    }
}
