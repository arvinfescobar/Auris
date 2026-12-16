package com.example.audio.decoder

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Debug
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqFilterType
import com.example.audio.nativeengine.AndeCapabilities
import com.example.audio.nativeengine.NativeDecodeEngine
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

data class AndeBenchmarkReport(
    val timestampMs: Long,
    val capabilities: AndeCapabilities,
    val simdModeLabel: String,
    val simdWallMs: Double,
    val simdCpuMs: Double,
    val simdThroughputMbPerSec: Double,
    val scalarWallMs: Double,
    val scalarCpuMs: Double,
    val scalarThroughputMbPerSec: Double,
    val directWavModeLabel: String,
    val directWavWallMs: Double,
    val directWavCpuMs: Double,
    val directWavThroughputMbPerSec: Double,
    val mediaCodecAvailable: Boolean,
    val mediaCodecWallMs: Double?,
    val mediaCodecThroughputMbPerSec: Double?,
    val dspLoadWallMs: Double,
    val dspLoadCpuMs: Double,
    val dspRealtimeRatio: Double,
    val dspBufferUnderruns: Int,
    val peakAllocatedBufferBytes: Long,
    val heapDeltaKb: Long,
    val summaryNote: String
)

/**
 * Genuine runtime benchmark harness for Cinencci Native Decode Engine (ANDE).
 * Measures real wall time, CPU time, MB/s throughput, heap/native buffer footprint,
 * and simultaneous Studio DSP headroom—never synthesizing fake multipliers or static numbers.
 */
object AndeBenchmarkEngine {

    fun runComprehensiveBenchmark(context: Context): AndeBenchmarkReport {
        val runtime = Runtime.getRuntime()
        val heapBefore = runtime.totalMemory() - runtime.freeMemory()
        val caps = NativeDecodeEngine.queryCapabilities()

        // 1. SIMD vs Scalar PCM kernel benchmark
        val nativeSimd = NativeDecodeEngine.runNativeSimdBenchmark(iterations = 160, sampleCount = 32768)
        val simdLabel: String
        val simdWallMs: Double
        val simdCpuMs: Double
        val simdMbSec: Double
        val scalarWallMs: Double
        val scalarCpuMs: Double
        val scalarMbSec: Double
        var peakBytes = nativeSimd.peakBufferBytes

        if (nativeSimd.available) {
            simdLabel = if (nativeSimd.hasNeon) "ARM64 NEON SIMD (Native C++)" else "Native C++ Vector Path"
            simdWallMs = nativeSimd.simdWallMs
            simdCpuMs = nativeSimd.simdCpuMs
            simdMbSec = nativeSimd.simdThroughputMbPerSec
            scalarWallMs = nativeSimd.scalarWallMs
            scalarCpuMs = nativeSimd.scalarCpuMs
            scalarMbSec = nativeSimd.scalarThroughputMbPerSec
        } else {
            // Reproducible JVM scalar timing when native .so is not loaded (e.g. unit test JVM)
            val fallback = runJvmScalarConversionBenchmark(iterations = 80, sampleCount = 16384)
            simdLabel = "JVM Scalar Baseline (Native .so not loaded)"
            simdWallMs = fallback.first
            simdCpuMs = fallback.second
            simdMbSec = fallback.third
            scalarWallMs = fallback.first
            scalarCpuMs = fallback.second
            scalarMbSec = fallback.third
            peakBytes = max(peakBytes, 16384L * 6L)
        }

        // 2. Direct RIFF/WAVE reader benchmark + real MediaCodec WAV comparison (when MediaCodec exists)
        val nativeWavBench = NativeDecodeEngine.runNativeWavReaderBenchmark(
            bytesPerSample = 3,
            sampleCount = 65536,
            iterations = 24
        )
        val directWavLabel: String
        val directWavWallMs: Double
        val directWavCpuMs: Double
        val directWavMbSec: Double

        val tmpWav = createTemporaryTestWavFile(context, sampleRate = 96000, frames = 96000) // ~1.0s stereo 24-bit WAV (~562 KB)
        val kotlinWavBench = try {
            runKotlinDirectWavBenchmark(tmpWav, iterations = 12)
        } finally {
            // Keep tmpWav for MediaCodec comparison right below, then delete in outer try/finally
        }

        if (nativeWavBench.available) {
            directWavLabel = "ANDE C++ POSIX pread() WAV Reader"
            directWavWallMs = nativeWavBench.wallMs
            directWavCpuMs = nativeWavBench.cpuMs
            directWavMbSec = nativeWavBench.throughputMbPerSec
            peakBytes = max(peakBytes, nativeWavBench.peakBufferBytes)
        } else {
            directWavLabel = "ANDE Kotlin FileChannel Direct WAV"
            directWavWallMs = kotlinWavBench.wallMs
            directWavCpuMs = kotlinWavBench.cpuMs
            directWavMbSec = kotlinWavBench.throughputMbPerSec
            peakBytes = max(peakBytes, kotlinWavBench.peakBytes)
        }

        val mediaCodecCompare = try {
            runAndroidMediaCodecWavComparison(tmpWav)
        } finally {
            try { tmpWav.delete() } catch (_: Throwable) {}
        }

        // 3. Simultaneous Studio DSP + 64-bit PEQ benchmark
        val dspBench = runSimultaneousDspBenchmark(context, sampleRateHz = 96000, blocks = 64, framesPerBlock = 2048)
        peakBytes = max(peakBytes, dspBench.peakBytes)

        val heapAfter = runtime.totalMemory() - runtime.freeMemory()
        val heapDeltaKb = ((heapAfter - heapBefore) / 1024L).coerceAtLeast(0L)

        val note = buildString {
            append(
                if (caps.isNativeLoaded) {
                    "Measured on ${caps.architecture} (${caps.cpuCores} cores, NEON=${caps.hasNeon}). "
                } else {
                    "Measured on JVM runtime (${caps.cpuCores} cores; native JNI library unavailable here). "
                }
            )
            append("Direct WAV/PCM bypasses MediaCodec entirely.")
        }

        return AndeBenchmarkReport(
            timestampMs = System.currentTimeMillis(),
            capabilities = caps,
            simdModeLabel = simdLabel,
            simdWallMs = simdWallMs,
            simdCpuMs = simdCpuMs,
            simdThroughputMbPerSec = simdMbSec,
            scalarWallMs = scalarWallMs,
            scalarCpuMs = scalarCpuMs,
            scalarThroughputMbPerSec = scalarMbSec,
            directWavModeLabel = directWavLabel,
            directWavWallMs = directWavWallMs,
            directWavCpuMs = directWavCpuMs,
            directWavThroughputMbPerSec = directWavMbSec,
            mediaCodecAvailable = mediaCodecCompare.available,
            mediaCodecWallMs = mediaCodecCompare.wallMs,
            mediaCodecThroughputMbPerSec = mediaCodecCompare.throughputMbPerSec,
            dspLoadWallMs = dspBench.wallMs,
            dspLoadCpuMs = dspBench.cpuMs,
            dspRealtimeRatio = dspBench.realtimeRatio,
            dspBufferUnderruns = dspBench.underruns,
            peakAllocatedBufferBytes = peakBytes,
            heapDeltaKb = heapDeltaKb,
            summaryNote = note
        )
    }

    private data class LocalWavBenchResult(val wallMs: Double, val cpuMs: Double, val throughputMbPerSec: Double, val peakBytes: Long)
    private data class CodecBenchResult(val available: Boolean, val wallMs: Double?, val throughputMbPerSec: Double?)
    private data class DspBenchResult(val wallMs: Double, val cpuMs: Double, val realtimeRatio: Double, val underruns: Int, val peakBytes: Long)

    private fun threadCpuNsSafe(): Long {
        return try {
            val v = Debug.threadCpuTimeNanos()
            if (v >= 0L) v else System.nanoTime()
        } catch (_: Throwable) {
            System.nanoTime()
        }
    }

    private fun runJvmScalarConversionBenchmark(iterations: Int, sampleCount: Int): Triple<Double, Double, Double> {
        val i16Src = ShortArray(sampleCount) { ((it * 179) % 65535 - 32768).toShort() }
        val f32Work = FloatArray(sampleCount)
        val i16Dst = ShortArray(sampleCount)
        val inv32768 = 1f / 32768f

        val cpuStart = threadCpuNsSafe()
        val wallStart = System.nanoTime()
        var accum = 0f
        for (it in 0 until iterations) {
            for (i in 0 until sampleCount) {
                val f = i16Src[i].toFloat() * inv32768
                f32Work[i] = f
                val a = abs(f)
                if (a > accum) accum = a
            }
            for (i in 0 until sampleCount) {
                val clamped = f32Work[i].coerceIn(-1f, 1f)
                i16Dst[i] = (clamped * 32767f).toInt().toShort()
            }
        }
        val wallMs = ((System.nanoTime() - wallStart) / 1_000_000.0).coerceAtLeast(0.001)
        val cpuMs = ((threadCpuNsSafe() - cpuStart) / 1_000_000.0).coerceAtLeast(0.0)
        val totalMb = (iterations.toDouble() * sampleCount.toDouble() * 6.0) / (1024.0 * 1024.0)
        val mbPerSec = totalMb / (wallMs / 1000.0)
        if (accum < -999f) i16Dst[0] = 0
        return Triple(wallMs, cpuMs, mbPerSec)
    }

    private fun runKotlinDirectWavBenchmark(wavFile: File, iterations: Int): LocalWavBenchResult {
        val scratch = ByteArray(NativeDecodeEngine.MAX_PACKET_BYTES)
        var totalBytes = 0L
        val cpuStart = threadCpuNsSafe()
        val wallStart = System.nanoTime()
        DirectWavPcmReader.openFile(wavFile)?.use { reader ->
            for (it in 0 until iterations) {
                reader.seekUs(0L)
                while (true) {
                    val (n, _) = reader.readFrames(scratch)
                    if (n <= 0) break
                    totalBytes += n.toLong()
                }
            }
        }
        val wallMs = ((System.nanoTime() - wallStart) / 1_000_000.0).coerceAtLeast(0.001)
        val cpuMs = ((threadCpuNsSafe() - cpuStart) / 1_000_000.0).coerceAtLeast(0.0)
        val totalMb = totalBytes.toDouble() / (1024.0 * 1024.0)
        return LocalWavBenchResult(wallMs, cpuMs, totalMb / (wallMs / 1000.0), scratch.size.toLong())
    }

    private fun runAndroidMediaCodecWavComparison(wavFile: File): CodecBenchResult {
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        return try {
            val ext = MediaExtractor()
            extractor = ext
            ext.setDataSource(wavFile.absolutePath)
            var audioIdx = -1
            var fmt: MediaFormat? = null
            for (i in 0 until ext.trackCount) {
                val f = ext.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    audioIdx = i
                    fmt = f
                    break
                }
            }
            if (audioIdx < 0 || fmt == null) return CodecBenchResult(false, null, null)
            ext.selectTrack(audioIdx)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: return CodecBenchResult(false, null, null)
            val mc = MediaCodec.createDecoderByType(mime)
            codec = mc
            mc.configure(fmt, null, null, 0)
            mc.start()

            val info = MediaCodec.BufferInfo()
            var inputEos = false
            var outputEos = false
            var totalBytes = 0L
            val wallStart = System.nanoTime()

            var safetyLoops = 0
            while (!outputEos && safetyLoops++ < 4000) {
                if (!inputEos) {
                    val inIdx = mc.dequeueInputBuffer(1500L)
                    if (inIdx >= 0) {
                        val inBuf = mc.getInputBuffer(inIdx)
                        val sz = if (inBuf != null) ext.readSampleData(inBuf, 0) else -1
                        if (sz < 0) {
                            mc.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputEos = true
                        } else {
                            mc.queueInputBuffer(inIdx, 0, sz, ext.sampleTime, 0)
                            ext.advance()
                        }
                    }
                }
                val outIdx = mc.dequeueOutputBuffer(info, 1500L)
                if (outIdx >= 0) {
                    totalBytes += info.size.toLong()
                    mc.releaseOutputBuffer(outIdx, false)
                    if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        outputEos = true
                    }
                }
            }
            val wallMs = ((System.nanoTime() - wallStart) / 1_000_000.0).coerceAtLeast(0.001)
            val mbSec = (totalBytes.toDouble() / (1024.0 * 1024.0)) / (wallMs / 1000.0)
            CodecBenchResult(totalBytes > 0L, wallMs, mbSec)
        } catch (_: Throwable) {
            CodecBenchResult(false, null, null)
        } finally {
            try { codec?.stop() } catch (_: Throwable) {}
            try { codec?.release() } catch (_: Throwable) {}
            try { extractor?.release() } catch (_: Throwable) {}
        }
    }

    private fun runSimultaneousDspBenchmark(
        context: Context,
        sampleRateHz: Int,
        blocks: Int,
        framesPerBlock: Int
    ): DspBenchResult {
        val dsp = DspProcessor(context)
        val settings = DspSettings(
            isMasterDspEnabled = true,
            is64BitProcessingEnabled = true,
            isPeqEnabled = true,
            peqBands = listOf(
                PeqBand(bandIndex = 0, freqHz = 85f, gainDb = 2.5f, qFactor = 0.7f, filterType = PeqFilterType.LOW_SHELF, isEnabled = true),
                PeqBand(bandIndex = 1, freqHz = 1200f, gainDb = -1.5f, qFactor = 1.4f, filterType = PeqFilterType.PEAKING, isEnabled = true),
                PeqBand(bandIndex = 2, freqHz = 9500f, gainDb = 1.8f, qFactor = 0.7f, filterType = PeqFilterType.HIGH_SHELF, isEnabled = true)
            )
        )
        dsp.updateFilters(settings, sampleRateHz)

        val floatCount = framesPerBlock * 2
        val stereoBlock = FloatArray(floatCount) { i ->
            (0.35 * sin(2.0 * Math.PI * 440.0 * (i / 2) / sampleRateHz)).toFloat()
        }
        val blockDurationMs = (framesPerBlock.toDouble() * 1000.0) / sampleRateHz.toDouble()
        var underruns = 0

        val cpuStart = threadCpuNsSafe()
        val wallStart = System.nanoTime()
        for (b in 0 until blocks) {
            val t0 = System.nanoTime()
            dsp.processStereoFloats(stereoBlock, floatCount, settings)
            val blockMs = (System.nanoTime() - t0) / 1_000_000.0
            if (blockMs > blockDurationMs) underruns++
        }
        val wallMs = ((System.nanoTime() - wallStart) / 1_000_000.0).coerceAtLeast(0.001)
        val cpuMs = ((threadCpuNsSafe() - cpuStart) / 1_000_000.0).coerceAtLeast(0.0)
        val audioTotalMs = blockDurationMs * blocks.toDouble()
        val realtimeRatio = audioTotalMs / wallMs

        return DspBenchResult(
            wallMs = wallMs,
            cpuMs = cpuMs,
            realtimeRatio = realtimeRatio,
            underruns = underruns,
            peakBytes = floatCount.toLong() * 4L
        )
    }

    private fun createTemporaryTestWavFile(context: Context, sampleRate: Int, frames: Int): File {
        val channels = 2
        val bps = 3 // 24-bit PCM test file
        val dataBytes = frames * channels * bps
        val file = File(context.cacheDir, "ande_bench_probe.wav")
        val hdr = ByteArray(44)
        hdr[0] = 'R'.code.toByte(); hdr[1] = 'I'.code.toByte(); hdr[2] = 'F'.code.toByte(); hdr[3] = 'F'.code.toByte()
        putLe32(hdr, 4, 36 + dataBytes)
        hdr[8] = 'W'.code.toByte(); hdr[9] = 'A'.code.toByte(); hdr[10] = 'V'.code.toByte(); hdr[11] = 'E'.code.toByte()
        hdr[12] = 'f'.code.toByte(); hdr[13] = 'm'.code.toByte(); hdr[14] = 't'.code.toByte(); hdr[15] = ' '.code.toByte()
        putLe32(hdr, 16, 16)
        putLe16(hdr, 20, 1) // PCM
        putLe16(hdr, 22, channels)
        putLe32(hdr, 24, sampleRate)
        putLe32(hdr, 28, sampleRate * channels * bps)
        putLe16(hdr, 32, channels * bps)
        putLe16(hdr, 34, bps * 8)
        hdr[36] = 'd'.code.toByte(); hdr[37] = 'a'.code.toByte(); hdr[38] = 't'.code.toByte(); hdr[39] = 'a'.code.toByte()
        putLe32(hdr, 40, dataBytes)

        val chunk = ByteArray(16384) { ((it * 31) and 0x7F).toByte() }
        FileOutputStream(file).use { fos ->
            fos.write(hdr)
            var rem = dataBytes
            while (rem > 0) {
                val n = minOf(rem, chunk.size)
                fos.write(chunk, 0, n)
                rem -= n
            }
        }
        return file
    }

    private fun putLe16(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
    }

    private fun putLe32(b: ByteArray, off: Int, v: Int) {
        b[off] = (v and 0xFF).toByte()
        b[off + 1] = ((v ushr 8) and 0xFF).toByte()
        b[off + 2] = ((v ushr 16) and 0xFF).toByte()
        b[off + 3] = ((v ushr 24) and 0xFF).toByte()
    }
}
