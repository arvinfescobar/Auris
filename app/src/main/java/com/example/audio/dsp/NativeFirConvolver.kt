package com.example.audio.dsp

import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

data class NativeFirRuntimeMetrics(
    val modeCode: Int = 0,
    val tapCount: Int = 0,
    val channelCount: Int = 2,
    val sampleRateHz: Int = 48000,
    val numTiers: Int = 0,
    val totalPartitions: Int = 0,
    val memoryBytes: Long = 0L,
    val lastBlockTimeUs: Float = 0f,
    val avgBlockTimeUs: Float = 0f,
    val cpuLoadPercent: Float = 0f,
    val partitionSummary: String = "Bypass"
)

data class NativeFirBenchmarkOutcome(
    val passed: Boolean = false,
    val memoryAllocated: Boolean = false,
    val tapCount: Int = 0,
    val memoryBytes: Long = 0L,
    val avgBlockTimeUs: Float = 0f,
    val maxBlockTimeUs: Float = 0f,
    val deadlineUs: Float = 0f,
    val cpuLoadPercent: Float = 0f,
    val partitionSummary: String = ""
)

/**
 * JNI wrapper over Cinencci's native C++ lock-free NUPOLS FFT + Direct FIR convolver.
 * Gracefully degrades to unloaded state on local JVM/Robolectric unit tests so Kotlin's
 * partitioned FFT fallback executes identically without mocking.
 */
class NativeFirConvolver {

    private val handleLock = Any()
    private val released = AtomicBoolean(false)
    private val inFlightProcessCount = AtomicInteger(0)

    @Volatile
    private var nativeHandle: Long = if (isLibraryLoaded) {
        try {
            nativeCreateConvolver()
        } catch (_: Throwable) {
            0L
        }
    } else {
        0L
    }

    val isAvailable: Boolean
        get() = isLibraryLoaded && !released.get() && nativeHandle != 0L

    private val metricsInts = IntArray(6)
    private val metricsLongs = LongArray(1)
    private val metricsFloats = FloatArray(3)

    fun configure(
        leftTaps: FloatArray,
        rightTaps: FloatArray?,
        tapCount: Int,
        channelCount: Int,
        sampleRateHz: Int,
        expectedBufferFrames: Int
    ): Boolean {
        synchronized(handleLock) {
            val h = nativeHandle
            if (released.get() || h == 0L || tapCount <= 0 || leftTaps.size < tapCount) return false
            return try {
                nativeConfigureConvolver(
                    handle = h,
                    leftTaps = leftTaps,
                    rightTaps = rightTaps,
                    tapCount = tapCount,
                    channelCount = channelCount,
                    sampleRateHz = sampleRateHz,
                    expectedBufferFrames = expectedBufferFrames
                )
            } catch (_: Throwable) {
                false
            }
        }
    }

    fun clear() {
        synchronized(handleLock) {
            val h = nativeHandle
            if (!released.get() && h != 0L) {
                try {
                    nativeClearConvolver(h)
                } catch (_: Throwable) {}
            }
        }
    }

    fun resetState() {
        synchronized(handleLock) {
            val h = nativeHandle
            if (!released.get() && h != 0L) {
                try {
                    nativeResetState(h)
                } catch (_: Throwable) {}
            }
        }
    }

    fun processStereo(
        inLeft: FloatArray,
        inRight: FloatArray,
        outLeft: FloatArray,
        outRight: FloatArray,
        numFrames: Int,
        wetMix: Float,
        preGainLinear: Float
    ): Boolean {
        if (released.get() || numFrames <= 0) return false
        inFlightProcessCount.incrementAndGet()
        return try {
            val h = nativeHandle
            if (released.get() || h == 0L) {
                false
            } else {
                nativeProcessStereo(h, inLeft, inRight, outLeft, outRight, numFrames, wetMix, preGainLinear)
                true
            }
        } catch (_: Throwable) {
            false
        } finally {
            inFlightProcessCount.decrementAndGet()
        }
    }

    fun getMetrics(): NativeFirRuntimeMetrics {
        synchronized(handleLock) {
            val h = nativeHandle
            if (released.get() || h == 0L) return NativeFirRuntimeMetrics()
            val summary = try {
                nativeGetMetrics(h, metricsInts, metricsLongs, metricsFloats)
            } catch (_: Throwable) {
                return NativeFirRuntimeMetrics()
            }
            return NativeFirRuntimeMetrics(
                modeCode = metricsInts[0],
                tapCount = metricsInts[1],
                channelCount = metricsInts[2],
                sampleRateHz = metricsInts[3],
                numTiers = metricsInts[4],
                totalPartitions = metricsInts[5],
                memoryBytes = metricsLongs[0],
                lastBlockTimeUs = metricsFloats[0],
                avgBlockTimeUs = metricsFloats[1],
                cpuLoadPercent = metricsFloats[2],
                partitionSummary = summary
            )
        }
    }

    fun release() {
        synchronized(handleLock) {
            if (!released.compareAndSet(false, true)) return
            val h = nativeHandle
            nativeHandle = 0L
            if (h != 0L) {
                var spins = 0
                while (inFlightProcessCount.get() > 0 && spins < 1000) {
                    Thread.yield()
                    spins++
                }
                try {
                    nativeDestroyConvolver(h)
                } catch (_: Throwable) {}
            }
        }
    }

    private external fun nativeCreateConvolver(): Long
    private external fun nativeDestroyConvolver(handle: Long)
    private external fun nativeConfigureConvolver(
        handle: Long,
        leftTaps: FloatArray,
        rightTaps: FloatArray?,
        tapCount: Int,
        channelCount: Int,
        sampleRateHz: Int,
        expectedBufferFrames: Int
    ): Boolean
    private external fun nativeClearConvolver(handle: Long)
    private external fun nativeResetState(handle: Long)
    private external fun nativeProcessStereo(
        handle: Long,
        inLeft: FloatArray,
        inRight: FloatArray,
        outLeft: FloatArray,
        outRight: FloatArray,
        numFrames: Int,
        wetMix: Float,
        preGainLinear: Float
    )
    private external fun nativeGetMetrics(
        handle: Long,
        outInts: IntArray,
        outLongs: LongArray,
        outFloats: FloatArray
    ): String

    companion object {
        val isLibraryLoaded: Boolean = try {
            System.loadLibrary("cinencci_aaudio")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        } catch (_: Throwable) {
            false
        }

        fun benchmarkTapCount(
            tapCount: Int,
            sampleRateHz: Int,
            bufferFrames: Int,
            iterations: Int = 24,
            maxAllowedCpuPercent: Float = 50f
        ): NativeFirBenchmarkOutcome? {
            if (!isLibraryLoaded) return null
            val ints = IntArray(3)
            val longs = LongArray(1)
            val floats = FloatArray(4)
            return try {
                val summary = nativeBenchmarkTapCount(
                    tapCount = tapCount,
                    sampleRateHz = sampleRateHz,
                    bufferFrames = bufferFrames,
                    iterations = iterations,
                    maxAllowedCpuPercent = maxAllowedCpuPercent,
                    outInts = ints,
                    outLongs = longs,
                    outFloats = floats
                )
                NativeFirBenchmarkOutcome(
                    passed = ints[0] != 0,
                    memoryAllocated = ints[1] != 0,
                    tapCount = ints[2],
                    memoryBytes = longs[0],
                    avgBlockTimeUs = floats[0],
                    maxBlockTimeUs = floats[1],
                    deadlineUs = floats[2],
                    cpuLoadPercent = floats[3],
                    partitionSummary = summary
                )
            } catch (_: Throwable) {
                null
            }
        }

        fun estimateMemoryBytes(tapCount: Int, channelCount: Int): Long {
            if (!isLibraryLoaded) {
                // Pure-JVM mirror estimate
                return if (tapCount <= 256) {
                    tapCount.toLong() * 8L * channelCount.coerceAtLeast(1) + 4096L
                } else {
                    tapCount.toLong() * 24L + 1_048_576L
                }
            }
            return try {
                nativeEstimateMemoryBytes(tapCount, channelCount)
            } catch (_: Throwable) {
                tapCount.toLong() * 24L + 1_048_576L
            }
        }

        @JvmStatic
        private external fun nativeBenchmarkTapCount(
            tapCount: Int,
            sampleRateHz: Int,
            bufferFrames: Int,
            iterations: Int,
            maxAllowedCpuPercent: Float,
            outInts: IntArray,
            outLongs: LongArray,
            outFloats: FloatArray
        ): String

        @JvmStatic
        private external fun nativeEstimateMemoryBytes(
            tapCount: Int,
            channelCount: Int
        ): Long
    }
}
