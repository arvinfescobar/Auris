package com.example.audio.dsp

import com.example.audio.dsp.asca.ASCA_NUM_FILTER_BANDS
import com.example.audio.dsp.asca.AscaAnalysisTelemetry
import com.example.audio.dsp.asca.AscaAuditoryAnalyzer
import com.example.audio.dsp.asca.AscaBiquadCoeffs
import com.example.audio.dsp.asca.AscaCorrectionController
import com.example.audio.dsp.asca.AscaExternalDspContext
import com.example.audio.dsp.asca.AscaMaskingAndPerceptualEstimator
import com.example.audio.dsp.asca.AscaPublishedCorrection
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.LockSupport
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Measured steady-state distortion report produced by running a real coherent-bin
 * 1 kHz 64-bit sine signal through [CinencciSoundProcessor] and evaluating FFT residual energy.
 */
data class CinencciSoundMeasurement(
    val sampleRateHz: Int,
    val testFrequencyHz: Double,
    val thdPlusNPercent: Double,
    val thdPlusNDb: Double,
    val passbandDeviation20HzDb: Double,
    val exceedsReferenceBaseline: Boolean,
    val meetsTarget120Db: Boolean
)

/**
 * Cinencci Sound — Powered by ASCA (Adaptive Spectral Correction Algorithm).
 *
 * Real-time content-adaptive IEEE-754 64-bit DSP engine engineered for transparent,
 * non-fatiguing playback across bass, midrange, and treble:
 * - Zero heap allocations, zero blocking mutexes, and zero FFTs inside [processStereoInPlace].
 * - Audio callback pushes frames via a preallocated lock-free SPSC ring buffer to a dedicated
 *   background analysis worker (`Cinencci-ASCA-Worker`) running multiresolution STFT + 24-band ERB
 *   auditory analysis, simultaneous masking, temporal masking/transient preservation, sibilance
 *   detection, harshness estimation, and spectral separation control.
 * - Background worker publishes atomic 64-bit TDF-II parametric filter snapshots; the audio callback
 *   smoothly slews biquad coefficients per sample with unity passband transparency on neutral/balanced
 *   material, raised-cosine (~18 ms) toggle crossfade, denormal flushing, NaN/Inf guards, and
 *   graceful decay to neutral on worker underruns.
 */
class CinencciSoundProcessor {

    companion object {
        private const val REFERENCE_BASELINE_THD_PERCENT = 0.00025
        private const val TARGET_THD_PERCENT = 0.00010
        private const val RING_CAPACITY = 65536 // power of 2
        private const val RING_MASK = RING_CAPACITY - 1
        private const val WORKER_PARK_NS = 5_000_000L // 5 ms max wait when idle

        /**
         * Measures steady-state 64-bit processing THD+N using a coherent-bin 1 kHz sine wave
         * through [CinencciSoundProcessor] and computing real FFT harmonic + noise residual power.
         */
        fun measureThdPlusN(sampleRateHz: Int = 48000): CinencciSoundMeasurement {
            val sr = sampleRateHz.coerceIn(8000, 768000)
            val nFft = 8192
            val fundamentalBin = ((1000.0 * nFft) / sr).toInt().coerceIn(8, nFft / 4)
            val actualFreq = (fundamentalBin.toDouble() * sr) / nFft.toDouble()

            val processor = CinencciSoundProcessor().apply {
                setSynchronousAnalysisForTest(true)
                configureSampleRate(sr)
                setEnabled(true)
                resetState()
            }

            try {
                val settleFrames = sr * 2
                val settleL = DoubleArray(2048)
                val settleR = DoubleArray(2048)
                val amplitude = 0.8912509381337456 // -1.0 dBFS reference tone
                var sampleCursor = 0
                while (sampleCursor < settleFrames) {
                    val block = minOf(2048, settleFrames - sampleCursor)
                    for (i in 0 until block) {
                        val v = amplitude * sin(2.0 * PI * fundamentalBin * (sampleCursor + i) / nFft)
                        settleL[i] = v
                        settleR[i] = v
                    }
                    processor.processStereoInPlace(settleL, settleR, block)
                    sampleCursor += block
                }

                val measL = DoubleArray(nFft)
                val measR = DoubleArray(nFft)
                for (i in 0 until nFft) {
                    val v = amplitude * sin(2.0 * PI * fundamentalBin * (sampleCursor + i) / nFft)
                    measL[i] = v
                    measR[i] = v
                }
                processor.processStereoInPlace(measL, measR, nFft)

                val im = DoubleArray(nFft)
                FirImpulseEngine.fft(measL, im, inverse = false)

                var fundamentalPower = 0.0
                var residualPower = 0.0
                for (k in 1 until nFft / 2) {
                    val p = measL[k] * measL[k] + im[k] * im[k]
                    if (k == fundamentalBin) {
                        fundamentalPower = p
                    } else {
                        residualPower += p
                    }
                }
                val ratio = sqrt((residualPower / fundamentalPower.coerceAtLeast(1e-30)).coerceAtLeast(0.0))
                val thdPercent = ratio * 100.0
                val thdDb = if (ratio > 1e-15) 20.0 * log10(ratio) else -300.0

                return CinencciSoundMeasurement(
                    sampleRateHz = sr,
                    testFrequencyHz = actualFreq,
                    thdPlusNPercent = thdPercent,
                    thdPlusNDb = thdDb,
                    passbandDeviation20HzDb = processor.evaluateMagnitude20HzDb(),
                    exceedsReferenceBaseline = thdPercent < REFERENCE_BASELINE_THD_PERCENT,
                    meetsTarget120Db = thdPercent <= TARGET_THD_PERCENT
                )
            } finally {
                processor.release()
            }
        }
    }

    // Lock-free control state read on the audio callback thread
    private val requestedSampleRate = AtomicInteger(48000)
    private val resetEpoch = AtomicLong(0L)
    private val externalContextRef = AtomicReference(AscaExternalDspContext())
    private val publishedCorrectionRef = AtomicReference(AscaPublishedCorrection.unity(48000))

    @Volatile
    private var enabled: Boolean = false

    @Volatile
    private var wetGain: Double = 0.0

    @Volatile
    private var synchronousAnalysisForTest: Boolean = false

    // Audio-callback-owned sample rate & TDF-II filter state (accessed exclusively by audio callback)
    private var callbackSampleRate: Int = 48000
    private var callbackResetEpoch: Long = 0L
    private var rampStepPerSample: Double = 1.0 / (0.018 * 48000.0)
    private var coeffSlewAlpha: Double = 1.0 - exp(-1.0 / (0.012 * 48000.0))
    private var lastAppliedSnapshotSeq: Long = -1L

    // Stage 0: 1.2 Hz 2nd-order Butterworth infrasonic DC stabilizer coefficients & states
    private var dcB0: Double = 1.0
    private var dcB1: Double = 0.0
    private var dcB2: Double = 0.0
    private var dcA1: Double = 0.0
    private var dcA2: Double = 0.0
    private var dcZ1L: Double = 0.0
    private var dcZ2L: Double = 0.0
    private var dcZ1R: Double = 0.0
    private var dcZ2R: Double = 0.0

    // Stages 1..5: Preallocated primitive arrays for ASCA dynamic 64-bit parametric TDF-II stages
    private val curB0 = DoubleArray(ASCA_NUM_FILTER_BANDS) { 1.0 }
    private val curB1 = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val curB2 = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val curA1 = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val curA2 = DoubleArray(ASCA_NUM_FILTER_BANDS)

    private val tgtB0 = DoubleArray(ASCA_NUM_FILTER_BANDS) { 1.0 }
    private val tgtB1 = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val tgtB2 = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val tgtA1 = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val tgtA2 = DoubleArray(ASCA_NUM_FILTER_BANDS)

    private val stageZ1L = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val stageZ2L = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val stageZ1R = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val stageZ2R = DoubleArray(ASCA_NUM_FILTER_BANDS)
    private val stageActive = BooleanArray(ASCA_NUM_FILTER_BANDS)

    // Lock-free SPSC ring buffer (audio thread = single producer, ASCA worker = single consumer)
    private val analysisRing = DoubleArray(RING_CAPACITY)
    private val ringWritePos = AtomicLong(0L)
    private val ringReadPos = AtomicLong(0L)
    private val audioSampleClock = AtomicLong(0L)
    private val workerUnderrunDecayCount = AtomicLong(0L)
    private val workerWakeCounter = AtomicLong(0L)

    // Dedicated background ASCA worker state
    private val workerLock = Any()
    private val workerShutdown = AtomicBoolean(false)
    private var workerThread: Thread? = null

    private val analyzer = AscaAuditoryAnalyzer(48000)
    private val estimator = AscaMaskingAndPerceptualEstimator()
    private val controller = AscaCorrectionController()
    private var workerSampleRate: Int = 48000
    private var workerResetEpoch: Long = 0L
    private var workerFramesAnalyzed: Long = 0L

    init {
        configureCallbackDcCoefficients(48000)
    }

    fun setEnabled(enable: Boolean) {
        enabled = enable
        if (enable && !synchronousAnalysisForTest && !workerShutdown.get()) {
            ensureWorkerStarted()
            LockSupport.unpark(workerThread)
        }
    }

    fun isEnabled(): Boolean = enabled

    fun isActiveOrRamping(): Boolean = enabled || wetGain > 1e-6

    fun getPredictedBoostDb(): Float {
        if (!enabled) return 0f
        return publishedCorrectionRef.get().maxPositiveBoostDb.toFloat().coerceIn(0f, 1.5f)
    }

    fun getLastTelemetry(): AscaAnalysisTelemetry = publishedCorrectionRef.get().telemetry

    fun updateProcessingContext(settings: DspSettings) {
        externalContextRef.set(AscaExternalDspContext.fromDspSettings(settings))
    }

    fun configureSampleRate(sampleRate: Int) {
        val safeRate = sampleRate.coerceIn(8000, 768000)
        requestedSampleRate.set(safeRate)
        if (synchronousAnalysisForTest && workerSampleRate != safeRate) {
            synchronized(workerLock) {
                reconfigureWorkerLocked(safeRate)
            }
        } else {
            LockSupport.unpark(workerThread)
        }
    }

    fun resetState() {
        resetEpoch.incrementAndGet()
        wetGain = if (enabled) 1.0 else 0.0
        publishedCorrectionRef.set(
            AscaPublishedCorrection.unity(
                sampleRateHz = requestedSampleRate.get(),
                sequenceId = publishedCorrectionRef.get().sequenceId + 1L,
                producedAtSample = audioSampleClock.get()
            )
        )
        if (synchronousAnalysisForTest) {
            synchronized(workerLock) {
                resetWorkerStateLocked()
            }
        } else {
            LockSupport.unpark(workerThread)
        }
    }

    fun release() {
        workerShutdown.set(true)
        val t = synchronized(workerLock) {
            val thread = workerThread
            workerThread = null
            thread
        }
        if (t != null) {
            LockSupport.unpark(t)
            try {
                t.join(250)
            } catch (_: InterruptedException) {}
        }
    }

    /**
     * Test-only mode switch enabling deterministic in-line ASCA analysis when validating
     * spectral estimators cleanly without OS thread-scheduler jitter.
     */
    internal fun setSynchronousAnalysisForTest(sync: Boolean) {
        synchronousAnalysisForTest = sync
    }

    /**
     * Waits briefly for the asynchronous ASCA worker thread to drain pending SPSC samples in tests.
     */
    internal fun awaitWorkerDrainForTest(timeoutMs: Long = 350L): Boolean {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000L
        while (System.nanoTime() < deadline) {
            if (ringReadPos.get() >= ringWritePos.get()) {
                return true
            }
            LockSupport.unpark(workerThread)
            Thread.sleep(2)
        }
        return ringReadPos.get() >= ringWritePos.get()
    }

    private fun ensureWorkerStarted() {
        if (workerThread != null || workerShutdown.get()) return
        synchronized(workerLock) {
            if (workerThread != null || workerShutdown.get()) return
            val t = Thread({ runWorkerLoop() }, "Cinencci-ASCA-Worker").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY
            }
            workerThread = t
            t.start()
        }
    }

    private fun runWorkerLoop() {
        while (!workerShutdown.get()) {
            val drained = drainRingAndAnalyzeOnce()
            if (!drained && !workerShutdown.get()) {
                LockSupport.parkNanos(WORKER_PARK_NS)
            }
        }
    }

    private fun reconfigureWorkerLocked(sr: Int) {
        workerSampleRate = sr
        analyzer.configureSampleRate(sr)
        estimator.reset()
        controller.reset()
        publishedCorrectionRef.set(
            AscaPublishedCorrection.unity(
                sampleRateHz = sr,
                sequenceId = publishedCorrectionRef.get().sequenceId + 1L,
                producedAtSample = audioSampleClock.get()
            )
        )
    }

    private fun resetWorkerStateLocked() {
        analyzer.reset()
        estimator.reset()
        controller.reset()
        ringReadPos.set(ringWritePos.get())
    }

    private fun drainRingAndAnalyzeOnce(): Boolean {
        var didWork = false
        synchronized(workerLock) {
            val targetSr = requestedSampleRate.get()
            if (targetSr != workerSampleRate) {
                reconfigureWorkerLocked(targetSr)
                didWork = true
            }
            val targetEpoch = resetEpoch.get()
            if (targetEpoch != workerResetEpoch) {
                workerResetEpoch = targetEpoch
                resetWorkerStateLocked()
                didWork = true
            }

            val writeSnapshot = ringWritePos.get()
            var readCursor = ringReadPos.get()
            if (writeSnapshot - readCursor > RING_CAPACITY) {
                // Skip ahead gracefully if producer lapped consumer under extreme CPU load
                readCursor = writeSnapshot - RING_CAPACITY
                workerUnderrunDecayCount.incrementAndGet()
            }

            var processed = 0
            while (readCursor < writeSnapshot && processed < 16384) {
                val sample = analysisRing[(readCursor and RING_MASK.toLong()).toInt()]
                readCursor++
                processed++
                didWork = true
                if (analyzer.pushSample(sample)) {
                    workerFramesAnalyzed++
                    estimator.evaluate(analyzer)
                    val stepMs = (analyzer.longHopSize * 1000.0) / workerSampleRate.toDouble()
                    val correction = controller.stepAndSynthesize(
                        estimate = estimator.estimate,
                        externalCtx = externalContextRef.get(),
                        sampleRateHz = workerSampleRate,
                        frameStepMs = stepMs,
                        producedAtAudioSample = audioSampleClock.get(),
                        totalFramesAnalyzed = workerFramesAnalyzed,
                        underrunDecayCount = workerUnderrunDecayCount.get()
                    )
                    publishedCorrectionRef.set(correction)
                }
            }
            ringReadPos.set(readCursor)
        }
        return didWork
    }

    private fun syncCallbackConfigurationIfNeeded() {
        val reqSr = requestedSampleRate.get()
        val reqEpoch = resetEpoch.get()
        if (reqSr != callbackSampleRate) {
            configureCallbackDcCoefficients(reqSr)
            resetDynamicCallbackStagesToUnity()
            callbackResetEpoch = reqEpoch
            lastAppliedSnapshotSeq = -1L
        } else if (reqEpoch != callbackResetEpoch) {
            dcZ1L = 0.0; dcZ2L = 0.0; dcZ1R = 0.0; dcZ2R = 0.0
            resetDynamicCallbackStagesToUnity()
            callbackResetEpoch = reqEpoch
            lastAppliedSnapshotSeq = -1L
        }
    }

    private fun configureCallbackDcCoefficients(rate: Int) {
        callbackSampleRate = rate
        rampStepPerSample = 1.0 / (0.018 * rate).coerceAtLeast(16.0)
        coeffSlewAlpha = 1.0 - exp(-1.0 / (0.012 * rate).coerceAtLeast(8.0))

        val fc = 1.2
        val w0 = 2.0 * PI * fc / rate.toDouble()
        val cosW0 = cos(w0)
        val sinW0 = sin(w0)
        val alpha = sinW0 / sqrt(2.0)

        val a0 = 1.0 + alpha
        dcB0 = ((1.0 + cosW0) * 0.5) / a0
        dcB1 = (-(1.0 + cosW0)) / a0
        dcB2 = ((1.0 + cosW0) * 0.5) / a0
        dcA1 = (-2.0 * cosW0) / a0
        dcA2 = (1.0 - alpha) / a0

        dcZ1L = 0.0; dcZ2L = 0.0; dcZ1R = 0.0; dcZ2R = 0.0
    }

    private fun resetDynamicCallbackStagesToUnity() {
        for (b in 0 until ASCA_NUM_FILTER_BANDS) {
            curB0[b] = 1.0; curB1[b] = 0.0; curB2[b] = 0.0; curA1[b] = 0.0; curA2[b] = 0.0
            tgtB0[b] = 1.0; tgtB1[b] = 0.0; tgtB2[b] = 0.0; tgtA1[b] = 0.0; tgtA2[b] = 0.0
            stageZ1L[b] = 0.0; stageZ2L[b] = 0.0; stageZ1R[b] = 0.0; stageZ2R[b] = 0.0
            stageActive[b] = false
        }
    }

    /**
     * Lock-free, allocation-free, real-time 64-bit IEEE-754 audio callback entry point.
     * Supports click-free raised-cosine (~18 ms) crossfade on enable/disable.
     */
    fun processStereoInPlace(left: DoubleArray, right: DoubleArray, numFrames: Int) {
        if (numFrames <= 0) return
        syncCallbackConfigurationIfNeeded()

        val isEnabledNow = enabled
        var curWetGain = wetGain
        if (!isEnabledNow && curWetGain <= 1e-6) {
            wetGain = 0.0
            return
        }

        // Push stereo audio to lock-free SPSC ring for background ASCA analysis (linear mono/pan blend)
        var wPos = ringWritePos.get()
        for (i in 0 until numFrames) {
            val l = if (left[i].isFinite()) left[i] else 0.0
            val r = if (right[i].isFinite()) right[i] else 0.0
            analysisRing[(wPos and RING_MASK.toLong()).toInt()] = 0.6 * l + 0.4 * r
            wPos++
        }
        ringWritePos.lazySet(wPos)
        val currentSamplePos = audioSampleClock.addAndGet(numFrames.toLong())

        if (synchronousAnalysisForTest) {
            drainRingAndAnalyzeOnce()
        } else {
            val wakeTick = workerWakeCounter.incrementAndGet()
            if ((wakeTick and 1L) == 0L || (wPos - ringReadPos.get()) >= 512L) {
                LockSupport.unpark(workerThread)
            }
        }

        // Fetch latest published ASCA snapshot lock-free
        val snapshot = publishedCorrectionRef.get()
        val staleThresholdSamples = callbackSampleRate.toLong() * 2L
        val isWorkerStale = snapshot.producedAtAudioSample > 0L &&
            (currentSamplePos - snapshot.producedAtAudioSample) > staleThresholdSamples
        if (isWorkerStale) {
            workerUnderrunDecayCount.incrementAndGet()
        }

        if (snapshot.sampleRateHz == callbackSampleRate && !isWorkerStale) {
            if (snapshot.sequenceId != lastAppliedSnapshotSeq) {
                lastAppliedSnapshotSeq = snapshot.sequenceId
                val snapBands = snapshot.bands
                for (b in 0 until ASCA_NUM_FILTER_BANDS) {
                    val c = snapBands[b]
                    tgtB0[b] = c.b0
                    tgtB1[b] = c.b1
                    tgtB2[b] = c.b2
                    tgtA1[b] = c.a1
                    tgtA2[b] = c.a2
                    if (!c.isUnity) {
                        stageActive[b] = true
                    }
                }
            }
        } else {
            // Gracefully decay targets back to unity passthrough if worker starved or rate mismatched
            for (b in 0 until ASCA_NUM_FILTER_BANDS) {
                tgtB0[b] = 1.0; tgtB1[b] = 0.0; tgtB2[b] = 0.0; tgtA1[b] = 0.0; tgtA2[b] = 0.0
            }
        }

        // Check whether any dynamic ASCA stage actually needs active filtering or slewing this block
        var anyDynamicStageActive = false
        for (b in 0 until ASCA_NUM_FILTER_BANDS) {
            if (stageActive[b]) {
                val atUnityTarget = abs(tgtB0[b] - 1.0) < 1e-9 && abs(tgtB1[b]) < 1e-9 &&
                    abs(tgtB2[b]) < 1e-9 && abs(tgtA1[b]) < 1e-9 && abs(tgtA2[b]) < 1e-9
                val curAtUnity = abs(curB0[b] - 1.0) < 1e-8 && abs(curB1[b]) < 1e-8 &&
                    abs(curB2[b]) < 1e-8 && abs(curA1[b]) < 1e-8 && abs(curA2[b]) < 1e-8
                if (atUnityTarget && curAtUnity) {
                    curB0[b] = 1.0; curB1[b] = 0.0; curB2[b] = 0.0; curA1[b] = 0.0; curA2[b] = 0.0
                    stageZ1L[b] = 0.0; stageZ2L[b] = 0.0; stageZ1R[b] = 0.0; stageZ2R[b] = 0.0
                    stageActive[b] = false
                } else {
                    anyDynamicStageActive = true
                }
            }
        }

        val targetWet = if (isEnabledNow) 1.0 else 0.0
        val step = rampStepPerSample
        val slew = coeffSlewAlpha
        val lb0 = dcB0; val lb1 = dcB1; val lb2 = dcB2; val la1 = dcA1; val la2 = dcA2
        var lz1L = dcZ1L; var lz2L = dcZ2L; var lz1R = dcZ1R; var lz2R = dcZ2R

        val isSteadyEngaged = curWetGain >= 1.0 && targetWet == 1.0

        for (i in 0 until numFrames) {
            val rawL = left[i]
            val rawR = right[i]
            val dryL = if (rawL.isFinite()) rawL else 0.0
            val dryR = if (rawR.isFinite()) rawR else 0.0

            // Stage 0: 1.2 Hz Infrasonic DC Stabilizer (64-bit TDF-II)
            var yL = lb0 * dryL + lz1L
            val nDcZ1L = lb1 * dryL - la1 * yL + lz2L
            val nDcZ2L = lb2 * dryL - la2 * yL
            lz1L = if (nDcZ1L.isFinite() && abs(nDcZ1L) > 1e-300) nDcZ1L else 0.0
            lz2L = if (nDcZ2L.isFinite() && abs(nDcZ2L) > 1e-300) nDcZ2L else 0.0

            var yR = lb0 * dryR + lz1R
            val nDcZ1R = lb1 * dryR - la1 * yR + lz2R
            val nDcZ2R = lb2 * dryR - la2 * yR
            lz1R = if (nDcZ1R.isFinite() && abs(nDcZ1R) > 1e-300) nDcZ1R else 0.0
            lz2R = if (nDcZ2R.isFinite() && abs(nDcZ2R) > 1e-300) nDcZ2R else 0.0

            // Stages 1..5: Smoothly interpolated 64-bit ASCA dynamic parametric filters
            if (anyDynamicStageActive) {
                for (b in 0 until ASCA_NUM_FILTER_BANDS) {
                    if (!stageActive[b]) continue
                    val b0 = curB0[b] + slew * (tgtB0[b] - curB0[b])
                    val b1 = curB1[b] + slew * (tgtB1[b] - curB1[b])
                    val b2 = curB2[b] + slew * (tgtB2[b] - curB2[b])
                    val a1 = curA1[b] + slew * (tgtA1[b] - curA1[b])
                    val a2 = curA2[b] + slew * (tgtA2[b] - curA2[b])
                    curB0[b] = b0; curB1[b] = b1; curB2[b] = b2; curA1[b] = a1; curA2[b] = a2

                    val z1l = stageZ1L[b]; val z2l = stageZ2L[b]
                    val outL = b0 * yL + z1l
                    val s1L = b1 * yL - a1 * outL + z2l
                    val s2L = b2 * yL - a2 * outL
                    stageZ1L[b] = if (s1L.isFinite() && abs(s1L) > 1e-300) s1L else 0.0
                    stageZ2L[b] = if (s2L.isFinite() && abs(s2L) > 1e-300) s2L else 0.0
                    yL = if (outL.isFinite()) outL else yL

                    val z1r = stageZ1R[b]; val z2r = stageZ2R[b]
                    val outR = b0 * yR + z1r
                    val s1R = b1 * yR - a1 * outR + z2r
                    val s2R = b2 * yR - a2 * outR
                    stageZ1R[b] = if (s1R.isFinite() && abs(s1R) > 1e-300) s1R else 0.0
                    stageZ2R[b] = if (s2R.isFinite() && abs(s2R) > 1e-300) s2R else 0.0
                    yR = if (outR.isFinite()) outR else yR
                }
            }

            if (isSteadyEngaged) {
                left[i] = yL
                right[i] = yR
            } else {
                if (curWetGain < targetWet) {
                    curWetGain = minOf(curWetGain + step, targetWet)
                } else if (curWetGain > targetWet) {
                    curWetGain = maxOf(curWetGain - step, targetWet)
                }
                val smoothMix = when {
                    curWetGain <= 0.0 -> 0.0
                    curWetGain >= 1.0 -> 1.0
                    else -> 0.5 * (1.0 - cos(PI * curWetGain))
                }
                left[i] = dryL * (1.0 - smoothMix) + yL * smoothMix
                right[i] = dryR * (1.0 - smoothMix) + yR * smoothMix
            }
        }

        dcZ1L = lz1L; dcZ2L = lz2L; dcZ1R = lz1R; dcZ2R = lz2R
        wetGain = curWetGain
    }

    fun evaluateMagnitude20HzDb(): Double {
        val sr = requestedSampleRate.get().toDouble()
        val w = 2.0 * PI * 20.0 / sr
        val cosW = cos(w)
        val sinW = sin(w)
        val cos2W = cos(2.0 * w)
        val sin2W = sin(2.0 * w)
        val numRe = dcB0 + dcB1 * cosW + dcB2 * cos2W
        val numIm = -(dcB1 * sinW + dcB2 * sin2W)
        val denRe = 1.0 + dcA1 * cosW + dcA2 * cos2W
        val denIm = -(dcA1 * sinW + dcA2 * sin2W)
        val numSq = numRe * numRe + numIm * numIm
        val denSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-30)
        return 20.0 * log10(sqrt(numSq / denSq).coerceAtLeast(1e-12))
    }
}
