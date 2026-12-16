package com.example.audio.nativeengine

import android.media.AudioFormat
import android.util.Log

data class AndeCapabilities(
    val isNativeLoaded: Boolean = false,
    val isArm64: Boolean = false,
    val hasNeon: Boolean = false,
    val cpuCores: Int = Runtime.getRuntime().availableProcessors().coerceAtLeast(1),
    val architecture: String = System.getProperty("os.arch") ?: "unknown"
)

data class AndeOpenInfo(
    val success: Boolean = false,
    val pathCode: Int = NativeDecodeEngine.PATH_NONE,
    val sampleRate: Int = 48000,
    val channelCount: Int = 2,
    val androidEncoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val neonActive: Boolean = false,
    val durationUs: Long = 0L,
    val mimeType: String = ""
) {
    val pathLabel: String
        get() = when (pathCode) {
            NativeDecodeEngine.PATH_DIRECT_WAV_PCM -> "ANDE Direct WAV/PCM"
            NativeDecodeEngine.PATH_NDK_MEDIACODEC -> "ANDE NDK MediaCodec"
            NativeDecodeEngine.PATH_DIRECT_AIFF_PCM -> "ANDE Direct AIFF/PCM"
            NativeDecodeEngine.PATH_NATIVE_ALAC -> "ANDE Native ALAC"
            NativeDecodeEngine.PATH_NATIVE_FLAC -> "ANDE Native FLAC"
            NativeDecodeEngine.PATH_NATIVE_DSD -> "ANDE Native DSD"
            else -> "Android MediaCodec"
        }
}

data class DsdStreamDetails(
    val dsdSampleRateHz: Int,
    val dsdMultiplier: Int,
    val isDff: Boolean
)

data class DsdConfiguredFormat(
    val sampleRateHz: Int,
    val androidEncoding: Int
)

data class AndePacketReadResult(
    val byteCount: Int, // >0 decoded bytes, 0 timeout, -1 EOS, -2 error
    val ptsUs: Long,
    val sampleRate: Int,
    val channelCount: Int,
    val androidEncoding: Int
)

data class AndeRuntimeTelemetry(
    val isOpen: Boolean = false,
    val pathCode: Int = NativeDecodeEngine.PATH_NONE,
    val neonActive: Boolean = false,
    val sampleRate: Int = 48000,
    val channelCount: Int = 2,
    val androidEncoding: Int = AudioFormat.ENCODING_PCM_16BIT,
    val queueFillPackets: Int = 0,
    val underrunCount: Int = 0,
    val durationUs: Long = 0L,
    val framesDecoded: Long = 0L,
    val bytesDecoded: Long = 0L,
    val decodeWallTimeNs: Long = 0L,
    val decodeCpuTimeNs: Long = 0L,
    val peakBufferBytes: Long = 0L
)

data class NativeSimdBenchmarkResult(
    val available: Boolean = false,
    val isArm64: Boolean = false,
    val hasNeon: Boolean = false,
    val simdWallMs: Double = 0.0,
    val simdCpuMs: Double = 0.0,
    val simdThroughputMbPerSec: Double = 0.0,
    val scalarWallMs: Double = 0.0,
    val scalarCpuMs: Double = 0.0,
    val scalarThroughputMbPerSec: Double = 0.0,
    val peakBufferBytes: Long = 0L
)

data class NativeWavBenchmarkResult(
    val available: Boolean = false,
    val wallMs: Double = 0.0,
    val cpuMs: Double = 0.0,
    val throughputMbPerSec: Double = 0.0,
    val totalBytesRead: Long = 0L,
    val peakBufferBytes: Long = 0L
)

/**
 * Kotlin JNI bridge for Cinencci Native Decode Engine (ANDE).
 */
class NativeDecodeEngine {

    private var nativeHandle: Long = 0L
    private val handleLock = Any()

    init {
        if (NativeAAudioEngine.isNativeLoaded()) {
            try {
                nativeHandle = nativeCreateDecoder()
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to instantiate ANDE native decoder", t)
                nativeHandle = 0L
            }
        }
    }

    fun isAvailable(): Boolean = NativeAAudioEngine.isNativeLoaded() && nativeHandle != 0L

    fun openFd(
        fd: Int,
        offsetBytes: Long,
        lengthBytes: Long,
        formatHint: String,
        bitDepthHint: Int,
        allowFloatOutputHint: Boolean
    ): AndeOpenInfo {
        synchronized(handleLock) {
            if (!isAvailable() || fd < 0) return AndeOpenInfo()
            val ints = IntArray(6)
            val longs = LongArray(1)
            return try {
                val mime = nativeOpenFd(
                    handle = nativeHandle,
                    fd = fd,
                    offsetBytes = offsetBytes,
                    lengthBytes = lengthBytes,
                    formatHint = formatHint,
                    bitDepthHint = bitDepthHint,
                    allowFloatOutputHint = allowFloatOutputHint,
                    outInts = ints,
                    outLongs = longs
                )
                AndeOpenInfo(
                    success = ints[0] != 0,
                    pathCode = ints[1],
                    sampleRate = ints[2].coerceAtLeast(8000),
                    channelCount = ints[3].coerceIn(1, 8),
                    androidEncoding = ints[4],
                    neonActive = ints[5] != 0,
                    durationUs = longs[0].coerceAtLeast(0L),
                    mimeType = mime
                )
            } catch (t: Throwable) {
                Log.w(TAG, "ANDE nativeOpenFd failed: ${t.message}")
                AndeOpenInfo()
            }
        }
    }

    fun seekUs(targetUs: Long): Boolean = synchronized(handleLock) {
        if (!isAvailable()) return false
        try {
            nativeSeekUs(nativeHandle, targetUs)
        } catch (_: Throwable) {
            false
        }
    }

    fun configureDsdOutput(
        dsdOutputMode: Int,
        targetPcmSampleRateHz: Int,
        initialDopOddMarker: Boolean = false
    ): DsdConfiguredFormat? = synchronized(handleLock) {
        if (!isAvailable()) return null
        val outInts = IntArray(2)
        return try {
            if (nativeConfigureDsdOutput(
                    nativeHandle,
                    dsdOutputMode,
                    targetPcmSampleRateHz,
                    initialDopOddMarker,
                    outInts
                )
            ) {
                DsdConfiguredFormat(
                    sampleRateHz = outInts[0].coerceAtLeast(8000),
                    androidEncoding = outInts[1]
                )
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun getDsdStreamInfo(): DsdStreamDetails? = synchronized(handleLock) {
        if (!isAvailable()) return null
        val outInts = IntArray(3)
        return try {
            if (nativeGetDsdStreamInfo(nativeHandle, outInts)) {
                DsdStreamDetails(
                    dsdSampleRateHz = outInts[0],
                    dsdMultiplier = outInts[1],
                    isDff = outInts[2] != 0
                )
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun getNextDopMarker(): Boolean {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return false
        return try {
            nativeGetNextDopMarker(h)
        } catch (_: Throwable) {
            false
        }
    }

    fun setDsdNoiseShapingMode(mode: Int) {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return
        try {
            nativeSetDsdNoiseShapingMode(h, mode)
        } catch (_: Throwable) {}
    }

    fun readPacket(
        outBytes: ByteArray,
        metaLongs: LongArray,
        formatInts: IntArray,
        waitMs: Int = 8
    ): AndePacketReadResult {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) {
            return AndePacketReadResult(-2, 0L, 48000, 2, AudioFormat.ENCODING_PCM_16BIT)
        }
        return try {
            val n = nativeReadPacket(h, outBytes, metaLongs, formatInts, waitMs)
            AndePacketReadResult(
                byteCount = n,
                ptsUs = metaLongs[0],
                sampleRate = formatInts[0].coerceAtLeast(8000),
                channelCount = formatInts[1].coerceIn(1, 8),
                androidEncoding = formatInts[2]
            )
        } catch (_: Throwable) {
            AndePacketReadResult(-2, 0L, 48000, 2, AudioFormat.ENCODING_PCM_16BIT)
        }
    }

    fun getTelemetry(): AndeRuntimeTelemetry? {
        val h = nativeHandle
        if (!NativeAAudioEngine.isNativeLoaded() || h == 0L) return null
        val ints = IntArray(8)
        val longs = LongArray(6)
        return try {
            if (!nativeGetTelemetry(h, ints, longs)) return null
            AndeRuntimeTelemetry(
                isOpen = ints[0] != 0,
                pathCode = ints[1],
                neonActive = ints[2] != 0,
                sampleRate = ints[3],
                channelCount = ints[4],
                androidEncoding = ints[5],
                queueFillPackets = ints[6],
                underrunCount = ints[7],
                durationUs = longs[0],
                framesDecoded = longs[1],
                bytesDecoded = longs[2],
                decodeWallTimeNs = longs[3],
                decodeCpuTimeNs = longs[4],
                peakBufferBytes = longs[5]
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun close() {
        synchronized(handleLock) {
            if (isAvailable()) {
                try {
                    nativeClose(nativeHandle)
                } catch (_: Throwable) {}
            }
        }
    }

    fun release() {
        synchronized(handleLock) {
            if (NativeAAudioEngine.isNativeLoaded() && nativeHandle != 0L) {
                try {
                    nativeClose(nativeHandle)
                    nativeDestroyDecoder(nativeHandle)
                } catch (_: Throwable) {}
                nativeHandle = 0L
            }
        }
    }

    private external fun nativeQueryCapabilities(outInts: IntArray, outStrings: Array<String>): Boolean
    private external fun nativeCreateDecoder(): Long
    private external fun nativeDestroyDecoder(handle: Long)
    private external fun nativeOpenFd(
        handle: Long,
        fd: Int,
        offsetBytes: Long,
        lengthBytes: Long,
        formatHint: String,
        bitDepthHint: Int,
        allowFloatOutputHint: Boolean,
        outInts: IntArray,
        outLongs: LongArray
    ): String

    private external fun nativeSeekUs(handle: Long, targetUs: Long): Boolean
    private external fun nativeConfigureDsdOutput(
        handle: Long,
        dsdOutputMode: Int,
        targetPcmSampleRateHz: Int,
        initialDopOddMarker: Boolean,
        outInts: IntArray
    ): Boolean
    private external fun nativeGetDsdStreamInfo(handle: Long, outInts: IntArray): Boolean
    private external fun nativeGetNextDopMarker(handle: Long): Boolean
    private external fun nativeSetDsdNoiseShapingMode(handle: Long, mode: Int)
    private external fun nativeReadPacket(
        handle: Long,
        outBytes: ByteArray,
        outMetaLongs: LongArray,
        outFormatInts: IntArray,
        waitMs: Int
    ): Int

    private external fun nativeClose(handle: Long)
    private external fun nativeGetTelemetry(handle: Long, outInts: IntArray, outLongs: LongArray): Boolean

    private external fun nativeRunSimdBenchmark(
        iterations: Int,
        sampleCount: Int,
        outDoubles: DoubleArray,
        outLongs: LongArray
    ): Boolean

    private external fun nativeRunWavReaderBenchmark(
        bytesPerSample: Int,
        sampleCount: Int,
        iterations: Int,
        outDoubles: DoubleArray,
        outLongs: LongArray
    ): Boolean

    companion object {
        private const val TAG = "NativeDecodeEngine"

        const val PATH_NONE = 0
        const val PATH_DIRECT_WAV_PCM = 1
        const val PATH_NDK_MEDIACODEC = 2
        const val PATH_DIRECT_AIFF_PCM = 3
        const val PATH_NATIVE_ALAC = 4
        const val PATH_NATIVE_FLAC = 5
        const val PATH_NATIVE_DSD = 6

        const val DSD_MODE_NATIVE_U32 = 0
        const val DSD_MODE_DOP_24 = 1
        const val DSD_MODE_DOP_32 = 2
        const val DSD_MODE_PCM_DECIMATION = 3

        const val ENCODING_DSD = 31
        const val MAX_PACKET_BYTES = 32768

        fun queryCapabilities(): AndeCapabilities {
            if (!NativeAAudioEngine.isNativeLoaded()) {
                return AndeCapabilities(isNativeLoaded = false)
            }
            return try {
                val bridge = NativeDecodeEngine()
                val ints = IntArray(3)
                val strs = Array(1) { "unknown" }
                val ok = bridge.nativeQueryCapabilities(ints, strs)
                bridge.release()
                if (!ok) {
                    AndeCapabilities(isNativeLoaded = false)
                } else {
                    AndeCapabilities(
                        isNativeLoaded = true,
                        isArm64 = ints[0] != 0,
                        hasNeon = ints[1] != 0,
                        cpuCores = ints[2].coerceAtLeast(1),
                        architecture = strs[0]
                    )
                }
            } catch (_: Throwable) {
                AndeCapabilities(isNativeLoaded = false)
            }
        }

        fun runNativeSimdBenchmark(iterations: Int = 180, sampleCount: Int = 32768): NativeSimdBenchmarkResult {
            if (!NativeAAudioEngine.isNativeLoaded()) return NativeSimdBenchmarkResult(available = false)
            return try {
                val bridge = NativeDecodeEngine()
                val doubles = DoubleArray(6)
                val longs = LongArray(4)
                val ok = bridge.nativeRunSimdBenchmark(iterations, sampleCount, doubles, longs)
                bridge.release()
                if (!ok) {
                    NativeSimdBenchmarkResult(available = false)
                } else {
                    NativeSimdBenchmarkResult(
                        available = true,
                        isArm64 = longs[0] != 0L,
                        hasNeon = longs[1] != 0L,
                        simdWallMs = doubles[0],
                        simdCpuMs = doubles[1],
                        simdThroughputMbPerSec = doubles[2],
                        scalarWallMs = doubles[3],
                        scalarCpuMs = doubles[4],
                        scalarThroughputMbPerSec = doubles[5],
                        peakBufferBytes = longs[2]
                    )
                }
            } catch (_: Throwable) {
                NativeSimdBenchmarkResult(available = false)
            }
        }

        fun runNativeWavReaderBenchmark(
            bytesPerSample: Int = 3,
            sampleCount: Int = 65536,
            iterations: Int = 24
        ): NativeWavBenchmarkResult {
            if (!NativeAAudioEngine.isNativeLoaded()) return NativeWavBenchmarkResult(available = false)
            return try {
                val bridge = NativeDecodeEngine()
                val doubles = DoubleArray(3)
                val longs = LongArray(3)
                val ok = bridge.nativeRunWavReaderBenchmark(bytesPerSample, sampleCount, iterations, doubles, longs)
                bridge.release()
                if (!ok || longs[0] == 0L) {
                    NativeWavBenchmarkResult(available = false)
                } else {
                    NativeWavBenchmarkResult(
                        available = true,
                        wallMs = doubles[0],
                        cpuMs = doubles[1],
                        throughputMbPerSec = doubles[2],
                        totalBytesRead = longs[1],
                        peakBufferBytes = longs[2]
                    )
                }
            } catch (_: Throwable) {
                NativeWavBenchmarkResult(available = false)
            }
        }
    }
}
