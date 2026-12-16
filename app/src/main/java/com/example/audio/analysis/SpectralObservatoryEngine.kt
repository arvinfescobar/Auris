package com.example.audio.analysis

import android.media.AudioFormat
import android.os.Build
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Lock-free SPSC PCM monitoring engine driving the Cinencci Spectral Observatory.
 *
 * Threading guarantees:
 * - Audio / decoder threads write into fixed-capacity ring buffers with zero locks and zero heap allocations.
 * - All FFT computation, windowing, spectral averaging, peak-hold, and waterfall pixel generation
 *   execute asynchronously on a dedicated single-thread background worker (~30–60 Hz adaptive update).
 * - Playback PCM buffers are strictly read-only and never modified, resampled, or normalized.
 */
class SpectralObservatoryEngine {

    private class TapRingBuffer {
        val left = FloatArray(RING_CAPACITY)
        val right = FloatArray(RING_CAPACITY)
        val writeFrames = AtomicLong(0L)
        val sampleRateHz = AtomicInteger(0)
        val bitDepth = AtomicInteger(0)
        val channelCount = AtomicInteger(0)
        val lastWriteMs = AtomicLong(0L)

        fun pushStereoPair(l: Float, r: Float, pos: Long) {
            val idx = (pos and RING_MASK).toInt()
            left[idx] = l
            right[idx] = r
        }

        fun reset() {
            writeFrames.set(0L)
            lastWriteMs.set(0L)
            sampleRateHz.set(0)
            bitDepth.set(0)
            channelCount.set(0)
        }
    }

    private val taps = Array(SpectralSourcePoint.entries.size) { TapRingBuffer() }
    private val tapReadCursors = LongArray(SpectralSourcePoint.entries.size) { 0L }

    private val configRef = AtomicReference(SpectralConfig())
    private val _config = MutableStateFlow(SpectralConfig())
    val config: StateFlow<SpectralConfig> = _config.asStateFlow()

    private val _isFrozen = MutableStateFlow(false)
    val isFrozen: StateFlow<Boolean> = _isFrozen.asStateFlow()

    private val isPlaybackActive = AtomicBoolean(false)
    private val playbackStartMs = AtomicLong(0L)

    private val _telemetry = MutableStateFlow(SpectralTelemetryState())
    val telemetry: StateFlow<SpectralTelemetryState> = _telemetry.asStateFlow()

    // Dedicated background worker & native/Kotlin FFT kernel
    private val fftKernel = NativeSpectralKernel()
    private val workerLock = Any()
    private var workerExecutor: ScheduledExecutorService? = null

    // Worker-only reusable scratch buffers (zero allocations per STFT slice)
    private val bins = SpectralTelemetryState.SPECTRAL_LOG_BINS
    private val historyRows = WATERFALL_ROWS
    private val workLeft = FloatArray(MAX_FFT_SIZE)
    private val workRight = FloatArray(MAX_FFT_SIZE)
    private val rawMainDb = FloatArray(bins)
    private val rawRightDb = FloatArray(bins)
    private val smoothedMainDb = FloatArray(bins) { -120f }
    private val smoothedRightDb = FloatArray(bins) { -120f }
    private val peakHoldDb = FloatArray(bins) { -120f }
    private val statsOut = FloatArray(4)

    // Accumulation buffer when multiple hops fall inside a single waterfall row slot
    private val pendingRowDb = FloatArray(bins) { -120f }
    private var hasPendingRowEnergy = false
    private var lastRowPushMs = 0L

    // Waterfall circular row storage (newest row written at waterfallHeadRow; read top-to-bottom)
    private val waterfallLock = Any()
    private val waterfallDbRows = FloatArray(historyRows * bins) { -120f }
    private var waterfallHeadRow = 0
    private var waterfallFilledRows = 0
    private var waterfallVersionCounter = 0L
    private var waterfallSampleRateHz = 48000
    private var waterfallMinFreqHz = 20f
    private var waterfallMaxFreqHz = 20000f
    private var waterfallDynamicRangeDb = 100f
    private var waterfallColorIntensity = 1.0f

    private var lastConfigSignature = ""

    fun startWorker() {
        synchronized(workerLock) {
            if (workerExecutor != null) return
            val exec = Executors.newSingleThreadScheduledExecutor { r ->
                Thread(r, "CinencciSpectralWorker").apply {
                    isDaemon = true
                    priority = Thread.NORM_PRIORITY
                }
            }
            exec.scheduleAtFixedRate({ runWorkerTickSafe() }, 20L, 20L, TimeUnit.MILLISECONDS)
            workerExecutor = exec
        }
    }

    fun shutdown() {
        synchronized(workerLock) {
            workerExecutor?.shutdownNow()
            workerExecutor = null
        }
        fftKernel.release()
    }

    fun updateConfig(transform: (SpectralConfig) -> SpectralConfig) {
        val updated = transform(_config.value)
        val normalized = updated.copy(
            fftSize = updated.sanitizedFftSize,
            overlapPercent = updated.sanitizedOverlapPercent,
            dynamicRangeDb = updated.dynamicRangeDb.coerceIn(60f, 120f),
            colorIntensity = updated.colorIntensity.coerceIn(0.5f, 1.8f),
            scrollSpeed = updated.scrollSpeed.coerceIn(0.4f, 2.5f),
            averagingFactor = updated.averagingFactor.coerceIn(0.1f, 0.9f),
            historySeconds = updated.historySeconds.coerceIn(4f, 30f)
        )
        _config.value = normalized
        configRef.set(normalized)
        synchronized(waterfallLock) {
            waterfallDynamicRangeDb = normalized.dynamicRangeDb
            waterfallColorIntensity = normalized.colorIntensity
        }
    }

    fun setFrozen(frozen: Boolean) {
        _isFrozen.value = frozen
        val current = _telemetry.value
        val activeNow = isPlaybackActive.get()
        _telemetry.value = current.copy(
            status = resolveStatus(activeNow, current.sampleRateHz > 0, frozen)
        )
    }

    fun resetPeakHold() {
        synchronized(workerLock) {
            peakHoldDb.fill(-120f)
        }
        val cur = _telemetry.value
        _telemetry.value = cur.copy(peakHoldDb = FloatArray(bins) { -120f })
    }

    fun clearHistory() {
        synchronized(waterfallLock) {
            waterfallDbRows.fill(-120f)
            waterfallHeadRow = 0
            waterfallFilledRows = 0
            waterfallVersionCounter++
        }
        synchronized(workerLock) {
            smoothedMainDb.fill(-120f)
            smoothedRightDb.fill(-120f)
            peakHoldDb.fill(-120f)
            pendingRowDb.fill(-120f)
            hasPendingRowEnergy = false
        }
    }

    fun markPlaybackActive(active: Boolean) {
        val prev = isPlaybackActive.getAndSet(active)
        if (active && !prev) {
            playbackStartMs.set(System.currentTimeMillis())
        }
        if (!active) {
            val cur = _telemetry.value
            _telemetry.value = cur.copy(
                isPlaybackActive = false,
                status = if (_isFrozen.value && cur.sampleRateHz > 0) SpectralStatus.FROZEN else SpectralStatus.IDLE
            )
        }
    }

    fun resetForNewTrack() {
        taps.forEach { it.reset() }
        tapReadCursors.fill(0L)
        clearHistory()
        _telemetry.value = SpectralTelemetryState(
            status = if (_isFrozen.value) SpectralStatus.FROZEN else SpectralStatus.IDLE,
            sourcePoint = configRef.get().sourcePoint,
            waterfallHeightBins = historyRows,
            waterfallWidthCols = bins,
            usingNativeFft = fftKernel.isUsingNative
        )
    }

    /**
     * Zero-allocation push for interleaved stereo float PCM.
     */
    fun pushInterleavedFloats(
        point: SpectralSourcePoint,
        interleaved: FloatArray,
        sampleCount: Int,
        sampleRateHz: Int,
        bitDepth: Int,
        channels: Int
    ) {
        if (sampleCount <= 0 || interleaved.isEmpty()) return
        val tap = taps[point.ordinal]
        val ch = channels.coerceAtLeast(1)
        val safeCount = sampleCount.coerceAtMost(interleaved.size)
        val frames = safeCount / ch
        if (frames <= 0) return

        var pos = tap.writeFrames.get()
        if (ch == 1) {
            for (i in 0 until frames) {
                val s = interleaved[i]
                tap.pushStereoPair(s, s, pos)
                pos++
            }
        } else {
            for (i in 0 until frames) {
                val base = i * ch
                tap.pushStereoPair(interleaved[base], interleaved[base + 1], pos)
                pos++
            }
        }
        tap.sampleRateHz.set(sampleRateHz)
        if (bitDepth > 0) tap.bitDepth.set(bitDepth)
        tap.channelCount.set(ch)
        tap.lastWriteMs.set(System.currentTimeMillis())
        tap.writeFrames.lazySet(pos)
    }

    /**
     * Zero-allocation push for 16-bit signed short PCM.
     */
    fun pushShorts(
        point: SpectralSourcePoint,
        shorts: ShortArray,
        sampleCount: Int,
        sampleRateHz: Int,
        bitDepth: Int,
        channels: Int
    ) {
        if (sampleCount <= 0 || shorts.isEmpty()) return
        val tap = taps[point.ordinal]
        val ch = channels.coerceAtLeast(1)
        val safeCount = sampleCount.coerceAtMost(shorts.size)
        val frames = safeCount / ch
        if (frames <= 0) return

        var pos = tap.writeFrames.get()
        val inv = 1.0f / 32768.0f
        if (ch == 1) {
            for (i in 0 until frames) {
                val s = shorts[i] * inv
                tap.pushStereoPair(s, s, pos)
                pos++
            }
        } else {
            for (i in 0 until frames) {
                val base = i * ch
                tap.pushStereoPair(shorts[base] * inv, shorts[base + 1] * inv, pos)
                pos++
            }
        }
        tap.sampleRateHz.set(sampleRateHz)
        if (bitDepth > 0) tap.bitDepth.set(bitDepth)
        tap.channelCount.set(ch)
        tap.lastWriteMs.set(System.currentTimeMillis())
        tap.writeFrames.lazySet(pos)
    }

    /**
     * Read-only inspection of packed LE byte buffer without altering ByteBuffer position/limit.
     */
    fun pushRawByteBuffer(
        point: SpectralSourcePoint,
        buffer: ByteBuffer,
        offsetBytes: Int,
        byteCount: Int,
        encoding: Int,
        sampleRateHz: Int,
        channels: Int
    ) {
        if (byteCount <= 0) return
        val tap = taps[point.ordinal]
        val ch = channels.coerceAtLeast(1)
        val dup = buffer.duplicate().order(ByteOrder.LITTLE_ENDIAN)
        if (offsetBytes < 0 || offsetBytes + byteCount > dup.capacity()) return
        dup.position(offsetBytes)
        dup.limit(offsetBytes + byteCount)

        var pos = tap.writeFrames.get()
        val resolvedBits: Int
        when {
            encoding == AudioFormat.ENCODING_PCM_FLOAT -> {
                resolvedBits = 32
                val totalSamples = byteCount / 4
                val frames = totalSamples / ch
                val fb = dup.asFloatBuffer()
                for (i in 0 until frames) {
                    val l = fb.get()
                    val r = if (ch > 1) fb.get() else l
                    for (skip in 2 until ch) fb.get()
                    tap.pushStereoPair(l, r, pos)
                    pos++
                }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                encoding == AudioFormat.ENCODING_PCM_32BIT -> {
                resolvedBits = 32
                val totalSamples = byteCount / 4
                val frames = totalSamples / ch
                val ib = dup.asIntBuffer()
                val inv = 1.0f / 2147483648.0f
                for (i in 0 until frames) {
                    val l = ib.get() * inv
                    val r = if (ch > 1) ib.get() * inv else l
                    for (skip in 2 until ch) ib.get()
                    tap.pushStereoPair(l, r, pos)
                    pos++
                }
            }
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                encoding == AudioFormat.ENCODING_PCM_24BIT_PACKED -> {
                resolvedBits = 24
                val totalSamples = byteCount / 3
                val frames = totalSamples / ch
                val inv = 1.0f / 8388608.0f
                for (i in 0 until frames) {
                    val l = readInt24(dup) * inv
                    val r = if (ch > 1) readInt24(dup) * inv else l
                    for (skip in 2 until ch) readInt24(dup)
                    tap.pushStereoPair(l, r, pos)
                    pos++
                }
            }
            else -> {
                resolvedBits = 16
                val totalSamples = byteCount / 2
                val frames = totalSamples / ch
                val sb = dup.asShortBuffer()
                val inv = 1.0f / 32768.0f
                for (i in 0 until frames) {
                    val l = sb.get() * inv
                    val r = if (ch > 1) sb.get() * inv else l
                    for (skip in 2 until ch) sb.get()
                    tap.pushStereoPair(l, r, pos)
                    pos++
                }
            }
        }

        tap.sampleRateHz.set(sampleRateHz)
        tap.bitDepth.set(resolvedBits)
        tap.channelCount.set(ch)
        tap.lastWriteMs.set(System.currentTimeMillis())
        tap.writeFrames.lazySet(pos)
    }

    /**
     * Read-only push for pre-packed ByteArray (PCM 24-bit packed or 32-bit int).
     */
    fun pushPackedBytes(
        point: SpectralSourcePoint,
        bytes: ByteArray,
        offsetBytes: Int,
        byteCount: Int,
        encoding: Int,
        sampleRateHz: Int,
        channels: Int
    ) {
        if (byteCount <= 0 || offsetBytes < 0 || offsetBytes + byteCount > bytes.size) return
        val buf = ByteBuffer.wrap(bytes, offsetBytes, byteCount)
        pushRawByteBuffer(point, buf, offsetBytes, byteCount, encoding, sampleRateHz, channels)
    }

    private fun readInt24(buf: ByteBuffer): Int {
        val b0 = buf.get().toInt() and 0xFF
        val b1 = buf.get().toInt() and 0xFF
        val b2 = buf.get().toInt() // sign-extended MSB
        return (b2 shl 16) or (b1 shl 8) or b0
    }

    /**
     * Runs one analysis pass synchronously. Used by the background worker loop and directly in unit tests.
     */
    fun processWorkerStepNow(nowMs: Long = System.currentTimeMillis()) {
        val cfg = configRef.get()
        val tapIdx = cfg.sourcePoint.ordinal
        val tap = taps[tapIdx]
        val frozen = _isFrozen.value
        val playbackOn = isPlaybackActive.get()

        val sig = "${cfg.sourcePoint.ordinal}:${cfg.sanitizedFftSize}:${cfg.windowType.code}:${cfg.channelMode.code}:${cfg.freqRange.ordinal}"
        if (sig != lastConfigSignature) {
            lastConfigSignature = sig
            smoothedMainDb.fill(-120f)
            smoothedRightDb.fill(-120f)
            pendingRowDb.fill(-120f)
            hasPendingRowEnergy = false
        }

        val sr = tap.sampleRateHz.get()
        val bits = tap.bitDepth.get()
        val ch = tap.channelCount.get()
        val lastWrite = tap.lastWriteMs.get()
        val totalWritten = tap.writeFrames.get()
        val tapActive = totalWritten > 0 && sr > 0 && (!playbackOn || (nowMs - lastWrite <= 1500L))

        if (frozen) {
            val cur = _telemetry.value
            if (cur.status != SpectralStatus.FROZEN || cur.sourcePoint != cfg.sourcePoint) {
                _telemetry.value = cur.copy(
                    status = SpectralStatus.FROZEN,
                    sourcePoint = cfg.sourcePoint
                )
            }
            return
        }

        if (!playbackOn && totalWritten == 0L) {
            val cur = _telemetry.value
            if (cur.status != SpectralStatus.IDLE || cur.sourcePoint != cfg.sourcePoint) {
                _telemetry.value = cur.copy(
                    status = SpectralStatus.IDLE,
                    sourcePoint = cfg.sourcePoint,
                    isPlaybackActive = false
                )
            }
            return
        }

        if (playbackOn && (!tapActive || sr <= 0)) {
            val cur = _telemetry.value
            if (nowMs - playbackStartMs.get() > 450L) {
                _telemetry.value = cur.copy(
                    status = SpectralStatus.UNAVAILABLE,
                    sourcePoint = cfg.sourcePoint,
                    isPlaybackActive = true,
                    sampleRateHz = sr,
                    bitDepth = bits,
                    channelCount = ch
                )
            }
            return
        }

        val fftSize = cfg.sanitizedFftSize
        val hop = cfg.hopFrames
        var readPos = tapReadCursors[tapIdx]

        // Snap cursor forward cleanly if ring overran or this is a brand new tap
        if (totalWritten - readPos > (RING_CAPACITY - 2048L) || readPos > totalWritten) {
            readPos = (totalWritten - fftSize.toLong()).coerceAtLeast(0L)
        }

        if (totalWritten - readPos < fftSize) {
            return
        }

        val resolvedMaxF = cfg.freqRange.resolveMaxHz(sr)
        val resolvedMinF = cfg.freqRange.resolveMinHz(resolvedMaxF)

        var processedAny = false
        var slicesThisTick = 0
        val slotDurationMs = ((cfg.historySeconds * 1000f) / (historyRows.toFloat() * cfg.scrollSpeed)).coerceIn(8f, 400f)

        while ((totalWritten - readPos) >= fftSize && slicesThisTick < 4) {
            for (i in 0 until fftSize) {
                val ringIdx = ((readPos + i) and RING_MASK).toInt()
                workLeft[i] = tap.left[ringIdx]
                workRight[i] = tap.right[ringIdx]
            }

            val ok = fftKernel.computeLogSpectrum(
                leftSamples = workLeft,
                rightSamples = workRight,
                fftSize = fftSize,
                sampleRateHz = sr,
                windowType = cfg.windowType,
                channelMode = cfg.channelMode,
                computeStereoRight = cfg.stereoSplitEnabled,
                minFreqHz = resolvedMinF,
                maxFreqHz = resolvedMaxF,
                numBins = bins,
                outMainDb = rawMainDb,
                outRightDb = rawRightDb,
                outStats = statsOut
            )

            if (ok) {
                processedAny = true
                val alpha = if (cfg.averagingEnabled) cfg.averagingFactor else 1.0f
                val oneMinusAlpha = 1.0f - alpha
                for (b in 0 until bins) {
                    val m = rawMainDb[b]
                    smoothedMainDb[b] = if (smoothedMainDb[b] <= -119f) m else (smoothedMainDb[b] * oneMinusAlpha + m * alpha)
                    if (cfg.peakHoldEnabled) {
                        if (m > peakHoldDb[b]) peakHoldDb[b] = m else peakHoldDb[b] = (peakHoldDb[b] - 0.14f).coerceAtLeast(-140f)
                    } else {
                        peakHoldDb[b] = smoothedMainDb[b]
                    }
                    if (cfg.stereoSplitEnabled) {
                        val r = rawRightDb[b]
                        smoothedRightDb[b] = if (smoothedRightDb[b] <= -119f) r else (smoothedRightDb[b] * oneMinusAlpha + r * alpha)
                    }

                    // Keep peak energy for crisp waterfall transients inside slot interval
                    val wVal = if (cfg.stereoSplitEnabled) maxOf(m, rawRightDb[b]) else m
                    if (!hasPendingRowEnergy || wVal > pendingRowDb[b]) {
                        pendingRowDb[b] = wVal
                    }
                }
                hasPendingRowEnergy = true
            }

            readPos += hop.toLong()
            slicesThisTick++
        }
        tapReadCursors[tapIdx] = readPos

        if (!processedAny) return

        // Commit waterfall row at calibrated time interval (or immediately on first frame / fast burst)
        if (hasPendingRowEnergy && (lastRowPushMs == 0L || (nowMs - lastRowPushMs) >= slotDurationMs)) {
            lastRowPushMs = nowMs
            synchronized(waterfallLock) {
                waterfallHeadRow = (waterfallHeadRow + 1) % historyRows
                val rowOffset = waterfallHeadRow * bins
                for (b in 0 until bins) {
                    waterfallDbRows[rowOffset + b] = pendingRowDb[b]
                }
                if (waterfallFilledRows < historyRows) waterfallFilledRows++
                waterfallVersionCounter++
                waterfallSampleRateHz = sr
                waterfallMinFreqHz = resolvedMinF
                waterfallMaxFreqHz = resolvedMaxF
                waterfallDynamicRangeDb = cfg.dynamicRangeDb
                waterfallColorIntensity = cfg.colorIntensity
            }
            pendingRowDb.fill(-120f)
            hasPendingRowEnergy = false
        }

        _telemetry.value = SpectralTelemetryState(
            status = resolveStatus(playbackOn, sr > 0, frozen),
            sourcePoint = cfg.sourcePoint,
            sampleRateHz = sr,
            bitDepth = bits,
            channelCount = ch,
            isPlaybackActive = playbackOn,
            spectrumDb = smoothedMainDb.copyOf(),
            spectrumRightDb = if (cfg.stereoSplitEnabled) smoothedRightDb.copyOf() else FloatArray(0),
            peakHoldDb = peakHoldDb.copyOf(),
            peakFreqHz = statsOut[0],
            peakLevelDb = statsOut[1],
            rmsLeftDb = statsOut[2],
            rmsRightDb = statsOut[3],
            waterfallVersion = waterfallVersionCounter,
            waterfallWidthCols = bins,
            waterfallHeightBins = historyRows,
            activeHistorySeconds = cfg.historySeconds / cfg.scrollSpeed,
            usingNativeFft = fftKernel.isUsingNative
        )
    }

    /**
     * Renders the circular waterfall dBFS rows into an ARGB pixel buffer (width = bins, height = historyRows)
     * with newest row at bottom (y = historyRows - 1) and older rows scrolling smoothly upward with progressive fade.
     */
    fun copyWaterfallArgbPixels(outPixels: IntArray): Boolean {
        if (outPixels.size < bins * historyRows) return false
        val lut = SpectrogramColorLut.argbTable
        synchronized(waterfallLock) {
            val range = waterfallDynamicRangeDb.coerceIn(40f, 120f)
            val intensity = waterfallColorIntensity.coerceIn(0.4f, 2.0f)
            for (y in 0 until historyRows) {
                // y = 0 is oldest (top), y = historyRows - 1 is newest (bottom)
                val ageRows = (historyRows - 1) - y
                val ageFrac = ageRows.toFloat() / (historyRows - 1).coerceAtLeast(1)
                val rowIdx = (waterfallHeadRow - ageRows + historyRows) % historyRows
                val rowOffset = rowIdx * bins
                val outOffset = y * bins
                for (x in 0 until bins) {
                    val db = waterfallDbRows[rowOffset + x]
                    val norm = (((db + range) / range) * intensity).coerceIn(0f, 1f)
                    val lutIdx = (norm * 255f).roundToInt().coerceIn(0, 255)
                    val baseArgb = lut[lutIdx]
                    outPixels[outOffset + x] = if (db <= -range - 1f) {
                        0xFF06080C.toInt()
                    } else {
                        SpectrogramColorLut.argbWithAgeFade(baseArgb, ageFrac)
                    }
                }
            }
        }
        return true
    }

    /**
     * Exact measurement lookup for interactive crosshair cursor at normalized canvas coordinates [0..1].
     * normX = 0 (minFreqHz) .. 1 (maxFreqHz), normY = 0 (top/oldest) .. 1 (bottom/newest 0.0s).
     */
    fun sampleCursorMeasurement(normX: Float, normY: Float): CursorMeasurement {
        val cfg = configRef.get()
        val cur = _telemetry.value
        val sr = cur.sampleRateHz.takeIf { it > 0 } ?: 48000
        val maxF = cfg.freqRange.resolveMaxHz(sr)
        val minF = cfg.freqRange.resolveMinHz(maxF)
        val nx = normX.coerceIn(0f, 1f)
        val ny = normY.coerceIn(0f, 1f)

        val logMin = log10(minF.toDouble())
        val logMax = log10(maxF.toDouble())
        val freqHz = 10.0.pow(logMin + nx * (logMax - logMin)).toFloat()

        val col = floor(nx * (bins - 1)).toInt().coerceIn(0, bins - 1)
        val ageRows = ((1f - ny) * (historyRows - 1)).roundToInt().coerceIn(0, historyRows - 1)
        val historySpan = (cfg.historySeconds / cfg.scrollSpeed).coerceAtLeast(1f)
        val timeOffsetSec = -(ageRows.toFloat() / (historyRows - 1).coerceAtLeast(1)) * historySpan

        val db = synchronized(waterfallLock) {
            val rowIdx = (waterfallHeadRow - ageRows + historyRows) % historyRows
            waterfallDbRows[rowIdx * bins + col]
        }

        return CursorMeasurement(
            freqHz = freqHz,
            amplitudeDb = db,
            timeOffsetSec = timeOffsetSec,
            channelLabel = if (cfg.stereoSplitEnabled) "L+R" else cfg.channelMode.label
        )
    }

    data class CursorMeasurement(
        val freqHz: Float,
        val amplitudeDb: Float,
        val timeOffsetSec: Float,
        val channelLabel: String
    )

    private fun runWorkerTickSafe() {
        try {
            processWorkerStepNow()
        } catch (_: Throwable) {
            // Never crash background telemetry worker
        }
    }

    private fun resolveStatus(playbackActive: Boolean, hasData: Boolean, frozen: Boolean): SpectralStatus {
        return when {
            frozen -> SpectralStatus.FROZEN
            playbackActive && hasData -> SpectralStatus.LIVE
            playbackActive -> SpectralStatus.UNAVAILABLE
            hasData -> SpectralStatus.IDLE
            else -> SpectralStatus.IDLE
        }
    }

    companion object {
        const val RING_CAPACITY = 32768
        const val RING_MASK = (RING_CAPACITY - 1).toLong()
        const val MAX_FFT_SIZE = 16384
        const val WATERFALL_ROWS = 200
    }
}
