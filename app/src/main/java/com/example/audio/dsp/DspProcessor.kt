package com.example.audio.dsp

import android.content.Context
import com.example.audio.spatial.NativeSpatialEngine
import com.example.audio.spatial.SofaStatusSnapshot
import com.example.audio.spatial.SpatialTelemetrySnapshot
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

class BiquadFilter {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0

    // Stage 1 Double states (64-bit precision)
    private var x1L = 0.0; private var x2L = 0.0; private var y1L = 0.0; private var y2L = 0.0
    private var x1R = 0.0; private var x2R = 0.0; private var y1R = 0.0; private var y2R = 0.0

    // Stage 2 Double states (used when slopeDbPerOct == 24 on HPF/LPF)
    private var x1L2 = 0.0; private var x2L2 = 0.0; private var y1L2 = 0.0; private var y2L2 = 0.0
    private var x1R2 = 0.0; private var x2R2 = 0.0; private var y1R2 = 0.0; private var y2R2 = 0.0

    // 32-bit Float states (used when 64-bit Processing is OFF)
    private var fb0 = 1f; private var fb1 = 0f; private var fb2 = 0f; private var fa1 = 0f; private var fa2 = 0f
    private var fx1L = 0f; private var fx2L = 0f; private var fy1L = 0f; private var fy2L = 0f
    private var fx1R = 0f; private var fx2R = 0f; private var fy1R = 0f; private var fy2R = 0f
    private var fx1L2 = 0f; private var fx2L2 = 0f; private var fy1L2 = 0f; private var fy2L2 = 0f
    private var fx1R2 = 0f; private var fx2R2 = 0f; private var fy1R2 = 0f; private var fy2R2 = 0f

    private var isCascaded24Db = false

    fun configure(
        type: PeqFilterType,
        freq: Float,
        gainDb: Float,
        q: Float,
        sampleRate: Int,
        slopeDbPerOct: Int = 12
    ) {
        val coeffs = computeCoefficients(type, freq, gainDb, q, sampleRate)
        b0 = coeffs.b0; b1 = coeffs.b1; b2 = coeffs.b2; a1 = coeffs.a1; a2 = coeffs.a2
        fb0 = b0.toFloat(); fb1 = b1.toFloat(); fb2 = b2.toFloat(); fa1 = a1.toFloat(); fa2 = a2.toFloat()
        isCascaded24Db = (slopeDbPerOct == 24) && (type == PeqFilterType.HIGH_PASS || type == PeqFilterType.LOW_PASS)
    }

    // Transposed Direct Form II guarantees superior 32-bit & 64-bit parity across ±60 dB and 20Hz..22.5kHz
    fun processLeft64(x: Double): Double {
        val safeX = if (x.isFinite()) x else 0.0
        val y1Raw = b0 * safeX + x1L
        val y1 = if (y1Raw.isFinite()) y1Raw else 0.0
        val s1 = b1 * safeX - a1 * y1 + x2L
        val s2 = b2 * safeX - a2 * y1
        x1L = if (s1.isFinite() && abs(s1) > 1e-300) s1 else 0.0
        x2L = if (s2.isFinite() && abs(s2) > 1e-300) s2 else 0.0
        if (!isCascaded24Db) return y1
        val y2Raw = b0 * y1 + x1L2
        val y2 = if (y2Raw.isFinite()) y2Raw else 0.0
        val s1_2 = b1 * y1 - a1 * y2 + x2L2
        val s2_2 = b2 * y1 - a2 * y2
        x1L2 = if (s1_2.isFinite() && abs(s1_2) > 1e-300) s1_2 else 0.0
        x2L2 = if (s2_2.isFinite() && abs(s2_2) > 1e-300) s2_2 else 0.0
        return y2
    }

    fun processRight64(x: Double): Double {
        val safeX = if (x.isFinite()) x else 0.0
        val y1Raw = b0 * safeX + x1R
        val y1 = if (y1Raw.isFinite()) y1Raw else 0.0
        val s1 = b1 * safeX - a1 * y1 + x2R
        val s2 = b2 * safeX - a2 * y1
        x1R = if (s1.isFinite() && abs(s1) > 1e-300) s1 else 0.0
        x2R = if (s2.isFinite() && abs(s2) > 1e-300) s2 else 0.0
        if (!isCascaded24Db) return y1
        val y2Raw = b0 * y1 + x1R2
        val y2 = if (y2Raw.isFinite()) y2Raw else 0.0
        val s1_2 = b1 * y1 - a1 * y2 + x2R2
        val s2_2 = b2 * y1 - a2 * y2
        x1R2 = if (s1_2.isFinite() && abs(s1_2) > 1e-300) s1_2 else 0.0
        x2R2 = if (s2_2.isFinite() && abs(s2_2) > 1e-300) s2_2 else 0.0
        return y2
    }

    fun processLeft32(x: Float): Float {
        val safeX = if (x.isFinite()) x else 0f
        val y1Raw = fb0 * safeX + fx1L
        val y1 = if (y1Raw.isFinite()) y1Raw else 0f
        val s1 = fb1 * safeX - fa1 * y1 + fx2L
        val s2 = fb2 * safeX - fa2 * y1
        fx1L = if (s1.isFinite() && abs(s1) > 1e-30f) s1 else 0f
        fx2L = if (s2.isFinite() && abs(s2) > 1e-30f) s2 else 0f
        if (!isCascaded24Db) return y1
        val y2Raw = fb0 * y1 + fx1L2
        val y2 = if (y2Raw.isFinite()) y2Raw else 0f
        val s1_2 = fb1 * y1 - fa1 * y2 + fx2L2
        val s2_2 = fb2 * y1 - fa2 * y2
        fx1L2 = if (s1_2.isFinite() && abs(s1_2) > 1e-30f) s1_2 else 0f
        fx2L2 = if (s2_2.isFinite() && abs(s2_2) > 1e-30f) s2_2 else 0f
        return y2
    }

    fun processRight32(x: Float): Float {
        val safeX = if (x.isFinite()) x else 0f
        val y1Raw = fb0 * safeX + fx1R
        val y1 = if (y1Raw.isFinite()) y1Raw else 0f
        val s1 = fb1 * safeX - fa1 * y1 + fx2R
        val s2 = fb2 * safeX - fa2 * y1
        fx1R = if (s1.isFinite() && abs(s1) > 1e-30f) s1 else 0f
        fx2R = if (s2.isFinite() && abs(s2) > 1e-30f) s2 else 0f
        if (!isCascaded24Db) return y1
        val y2Raw = fb0 * y1 + fx1R2
        val y2 = if (y2Raw.isFinite()) y2Raw else 0f
        val s1_2 = fb1 * y1 - fa1 * y2 + fx2R2
        val s2_2 = fb2 * y1 - fa2 * y2
        fx1R2 = if (s1_2.isFinite() && abs(s1_2) > 1e-30f) s1_2 else 0f
        fx2R2 = if (s2_2.isFinite() && abs(s2_2) > 1e-30f) s2_2 else 0f
        return y2
    }

    fun reset() {
        x1L = 0.0; x2L = 0.0; y1L = 0.0; y2L = 0.0
        x1R = 0.0; x2R = 0.0; y1R = 0.0; y2R = 0.0
        x1L2 = 0.0; x2L2 = 0.0; y1L2 = 0.0; y2L2 = 0.0
        x1R2 = 0.0; x2R2 = 0.0; y1R2 = 0.0; y2R2 = 0.0
        fx1L = 0f; fx2L = 0f; fy1L = 0f; fy2L = 0f
        fx1R = 0f; fx2R = 0f; fy1R = 0f; fy2R = 0f
        fx1L2 = 0f; fx2L2 = 0f; fy1L2 = 0f; fy2L2 = 0f
        fx1R2 = 0f; fx2R2 = 0f; fy1R2 = 0f; fy2R2 = 0f
    }

    data class Coefficients(
        val b0: Double,
        val b1: Double,
        val b2: Double,
        val a1: Double,
        val a2: Double
    )

    companion object {
        fun computeCoefficients(
            type: PeqFilterType,
            freq: Float,
            gainDb: Float,
            q: Float,
            sampleRate: Int
        ): Coefficients {
            val sr = sampleRate.coerceIn(8000, 768000)
            val nyquistSafe = (sr / 2.0 - 100.0).coerceAtLeast(1000.0)
            val f0 = freq.toDouble().coerceIn(20.0, nyquistSafe)
            val qVal = q.toDouble().coerceIn(0.1, 12.0)
            val clampedGainDb = gainDb.toDouble().coerceIn(-60.0, 60.0)
            val a = 10.0.pow(clampedGainDb / 40.0)
            val w0 = 2.0 * PI * f0 / sr
            val alpha = sin(w0) / (2.0 * qVal)
            val cosW0 = cos(w0)

            var b0 = 1.0
            var b1 = 0.0
            var b2 = 0.0
            var a0 = 1.0
            var a1 = 0.0
            var a2 = 0.0

            when (type) {
                PeqFilterType.PEAKING -> {
                    b0 = 1.0 + alpha * a
                    b1 = -2.0 * cosW0
                    b2 = 1.0 - alpha * a
                    a0 = 1.0 + alpha / a
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha / a
                }
                PeqFilterType.LOW_SHELF -> {
                    val sqrtA = sqrt(a)
                    b0 = a * ((a + 1.0) - (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha)
                    b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW0)
                    b2 = a * ((a + 1.0) - (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha)
                    a0 = (a + 1.0) + (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha
                    a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW0)
                    a2 = (a + 1.0) + (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha
                }
                PeqFilterType.HIGH_SHELF -> {
                    val sqrtA = sqrt(a)
                    b0 = a * ((a + 1.0) + (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha)
                    b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW0)
                    b2 = a * ((a + 1.0) + (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha)
                    a0 = (a + 1.0) - (a - 1.0) * cosW0 + 2.0 * sqrtA * alpha
                    a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW0)
                    a2 = (a + 1.0) - (a - 1.0) * cosW0 - 2.0 * sqrtA * alpha
                }
                PeqFilterType.HIGH_PASS -> {
                    b0 = (1.0 + cosW0) / 2.0
                    b1 = -(1.0 + cosW0)
                    b2 = (1.0 + cosW0) / 2.0
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha
                }
                PeqFilterType.LOW_PASS -> {
                    b0 = (1.0 - cosW0) / 2.0
                    b1 = 1.0 - cosW0
                    b2 = (1.0 - cosW0) / 2.0
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha
                }
                PeqFilterType.NOTCH -> {
                    b0 = 1.0
                    b1 = -2.0 * cosW0
                    b2 = 1.0
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha
                }
                PeqFilterType.BAND_PASS -> {
                    b0 = alpha
                    b1 = 0.0
                    b2 = -alpha
                    a0 = 1.0 + alpha
                    a1 = -2.0 * cosW0
                    a2 = 1.0 - alpha
                }
            }

            if (!a0.isFinite() || abs(a0) < 1e-12) {
                return Coefficients(1.0, 0.0, 0.0, 0.0, 0.0)
            }
            val nb0 = b0 / a0
            val nb1 = b1 / a0
            val nb2 = b2 / a0
            val na1 = a1 / a0
            val na2 = a2 / a0
            return if (nb0.isFinite() && nb1.isFinite() && nb2.isFinite() && na1.isFinite() && na2.isFinite()) {
                Coefficients(nb0, nb1, nb2, na1, na2)
            } else {
                Coefficients(1.0, 0.0, 0.0, 0.0, 0.0)
            }
        }

        fun evaluateMagnitudeDb(coeffs: Coefficients, evalFreqHz: Double, sampleRate: Int): Double {
            val sr = sampleRate.coerceIn(8000, 768000)
            val w = 2.0 * PI * evalFreqHz.coerceIn(1.0, sr / 2.0 - 1.0) / sr
            val cosW = cos(w)
            val cos2W = cos(2.0 * w)
            val sinW = sin(w)
            val sin2W = sin(2.0 * w)

            val numRe = coeffs.b0 + coeffs.b1 * cosW + coeffs.b2 * cos2W
            val numIm = -(coeffs.b1 * sinW + coeffs.b2 * sin2W)
            val denRe = 1.0 + coeffs.a1 * cosW + coeffs.a2 * cos2W
            val denIm = -(coeffs.a1 * sinW + coeffs.a2 * sin2W)

            val numMagSq = numRe * numRe + numIm * numIm
            val denMagSq = (denRe * denRe + denIm * denIm).coerceAtLeast(1e-18)
            val mag = sqrt(numMagSq / denMagSq).coerceAtLeast(1e-6)
            return 20.0 * log10(mag)
        }
    }
}

class DspProcessor(context: Context? = null) {

    private val filters = mutableListOf<BiquadFilter>()
    private var activeFilterArray: Array<BiquadFilter> = emptyArray()
    val firEngine = FirImpulseEngine(context)
    val nativeSpatialEngine = NativeSpatialEngine()
    val cinencciSoundProcessor = CinencciSoundProcessor()

    private var spatialOutScratch = FloatArray(0)
    private var pcm16FloatScratch = FloatArray(0)
    private var firStageL = DoubleArray(0)
    private var firStageR = DoubleArray(0)
    private var cinencciStageL = DoubleArray(0)
    private var cinencciStageR = DoubleArray(0)

    @Volatile
    private var cinencciSoundEnabled: Boolean = false

    @Volatile
    var currentSampleRate: Int = 48000
        private set

    // Cached scalar DSP coefficients (updated lazily when parameters or sampleRate change)
    private var cachedSampleRate = -1
    private var cachedRgEnabled = false
    private var cachedRgDb = Float.NaN
    private var cachedRgGain = 1.0
    private var cachedTrimDb = Float.NaN
    private var cachedLeftTrim = 1.0
    private var cachedRightTrim = 1.0
    private var cachedCfLevelDb = Float.NaN
    private var cachedCfGain = 1.0
    private var cachedCfCutoff = -1
    private var cachedCfAlpha = 0.0
    private var cachedSideDb = Float.NaN
    private var cachedSideBalanceGain = 1.0
    private var cachedDynAttackMs = Float.NaN
    private var cachedDynAttCoeff = 0.0
    private var cachedDynReleaseMs = Float.NaN
    private var cachedDynRelCoeff = 0.0
    private var cachedDynMakeupDb = Float.NaN
    private var cachedDynMakeup = 1.0
    private var cachedLimCeilingDb = Float.NaN
    private var cachedLimiterCeilingLin = 1.0
    private var cachedAntiClipRelCoeff = 0.0
    private var cachedHarmDrive = Float.NaN
    private var cachedHarmBiasParam = Float.NaN
    private var cachedHarmMixParam = Float.NaN
    private var cachedHarmG = 1.0
    private var cachedHarmBias = 0.0
    private var cachedHarmPeakNorm = 1.0
    private var cachedHarmMix = 0.0
    private var cachedHarmDryMix = 1.0

    // Primitive output registers avoiding Pair<Double, Double> boxing inside hot audio loops
    private var harmOutL = 0.0
    private var harmOutR = 0.0

    // Crossfeed 1-pole low-pass cross-bleed state
    private var cfHistL = 0.0
    private var cfHistR = 0.0

    // Dynamics envelope & DC blocker state
    private var dynEnvLinear = 0.0
    private var harmDcX1L = 0.0; private var harmDcY1L = 0.0
    private var harmDcX1R = 0.0; private var harmDcY1R = 0.0

    // Smooth global anti-clipping peak envelope (unity passthrough when |x| <= ANTI_CLIP_CEILING)
    private var antiClipPeakEnv = ANTI_CLIP_CEILING
    private var safClipPeakEnv = ANTI_CLIP_CEILING
    private var loopClipPeakEnv = ANTI_CLIP_CEILING

    @Volatile
    var onClipTelemetry: ((DspClipTelemetry) -> Unit)? = null

    @Volatile
    var onDynamicsTelemetry: ((DynamicsTelemetry) -> Unit)? = null

    @Volatile
    var onAnalysisSnapshot: ((AudioAnalysisSnapshot) -> Unit)? = null

    private var cumulativeClipCount = 0
    private var lastClipEmitMs = 0L
    private var lastAnalysisEmitMs = 0L

    // Real 1024-point analysis ring window fed from live audio frames
    private val fftWindowSize = 1024
    private val fftWindowMask = fftWindowSize - 1
    private val analysisL = FloatArray(fftWindowSize)
    private val analysisR = FloatArray(fftWindowSize)
    private var analysisWriteIdx = 0
    private var analysisFilled = 0
    private val spectrogramRing = ArrayDeque<List<Float>>()
    private var integratedEnergySum = 0.0
    private var integratedBlockCount = 0L

    fun updateFilters(settings: DspSettings, sampleRate: Int = 48000) {
        val sr = updateFiltersWithoutFir(settings, sampleRate)
        if (settings.convolution.isEnabled) {
            firEngine.configure(settings.convolution, sr)
        }
    }

    @Synchronized
    fun updateFiltersWithoutFir(settings: DspSettings, sampleRate: Int = 48000): Int {
        currentSampleRate = sampleRate.coerceIn(8000, 768000)
        while (filters.size < settings.peqBands.size) {
            filters.add(BiquadFilter())
        }
        while (filters.size > settings.peqBands.size) {
            filters.removeAt(filters.lastIndex)
        }
        val activeList = ArrayList<BiquadFilter>(settings.peqBands.size)
        settings.peqBands.forEachIndexed { index, band ->
            val isShapeWithoutGain = band.filterType == PeqFilterType.HIGH_PASS ||
                band.filterType == PeqFilterType.LOW_PASS ||
                band.filterType == PeqFilterType.NOTCH ||
                band.filterType == PeqFilterType.BAND_PASS
            if (band.isEnabled && (isShapeWithoutGain || abs(band.gainDb) > 0.01f)) {
                val filter = filters[index]
                filter.configure(
                    type = band.filterType,
                    freq = band.freqHz,
                    gainDb = band.gainDb,
                    q = band.qFactor,
                    sampleRate = currentSampleRate,
                    slopeDbPerOct = band.slopeDbPerOct
                )
                activeList.add(filter)
            } else {
                filters[index].configure(
                    type = PeqFilterType.PEAKING,
                    freq = 1000f,
                    gainDb = 0f,
                    q = 1f,
                    sampleRate = currentSampleRate,
                    slopeDbPerOct = 12
                )
            }
        }
        activeFilterArray = activeList.toTypedArray()
        syncNativeSpatialConfig(settings, currentSampleRate)
        cinencciSoundProcessor.configureSampleRate(currentSampleRate)
        cinencciSoundProcessor.updateProcessingContext(settings)
        return currentSampleRate
    }

    private fun syncScalarCache(settings: DspSettings) {
        val sr = currentSampleRate
        val rateChanged = (sr != cachedSampleRate)
        if (rateChanged) {
            cachedSampleRate = sr
            cachedAntiClipRelCoeff = exp(-1.0 / (0.080 * sr))
        }

        val rg = settings.replayGain
        if (cachedRgEnabled != rg.isEnabled || cachedRgDb != rg.preampGainDb) {
            cachedRgEnabled = rg.isEnabled
            cachedRgDb = rg.preampGainDb
            cachedRgGain = if (rg.isEnabled) 10.0.pow(rg.preampGainDb.toDouble() / 20.0) else 1.0
        }

        val trimDb = settings.balance.balanceTrimDb
        if (cachedTrimDb != trimDb) {
            cachedTrimDb = trimDb
            val trimD = trimDb.toDouble()
            cachedLeftTrim = if (trimD < 0) 1.0 else 10.0.pow(-trimD / 20.0)
            cachedRightTrim = if (trimD > 0) 1.0 else 10.0.pow(trimD / 20.0)
        }

        val cf = settings.crossfeed
        if (cachedCfLevelDb != cf.crossfeedLevelDb) {
            cachedCfLevelDb = cf.crossfeedLevelDb
            cachedCfGain = 10.0.pow(cf.crossfeedLevelDb.toDouble() / 20.0)
        }
        val cfCut = cf.cutoffFreqHz.coerceIn(250, 2000)
        if (rateChanged || cachedCfCutoff != cfCut) {
            cachedCfCutoff = cfCut
            cachedCfAlpha = exp(-2.0 * PI * cfCut / sr)
        }

        val sideDb = settings.spatial.midSideBalanceDb
        if (cachedSideDb != sideDb) {
            cachedSideDb = sideDb
            cachedSideBalanceGain = 10.0.pow(sideDb.toDouble() / 20.0)
        }

        val dyn = settings.dynamics
        val attMs = dyn.attackMs.coerceIn(1f, 150f)
        if (rateChanged || cachedDynAttackMs != attMs) {
            cachedDynAttackMs = attMs
            cachedDynAttCoeff = exp(-1.0 / ((attMs / 1000.0) * sr))
        }
        val relMs = dyn.releaseMs.coerceIn(10f, 1000f)
        if (rateChanged || cachedDynReleaseMs != relMs) {
            cachedDynReleaseMs = relMs
            cachedDynRelCoeff = exp(-1.0 / ((relMs / 1000.0) * sr))
        }
        if (cachedDynMakeupDb != dyn.makeupGainDb) {
            cachedDynMakeupDb = dyn.makeupGainDb
            cachedDynMakeup = 10.0.pow(dyn.makeupGainDb.toDouble() / 20.0)
        }
        if (cachedLimCeilingDb != dyn.limiterCeilingDb) {
            cachedLimCeilingDb = dyn.limiterCeilingDb
            cachedLimiterCeilingLin = 10.0.pow(dyn.limiterCeilingDb.toDouble() / 20.0)
        }

        val harm = settings.harmonic
        if (cachedHarmDrive != harm.drive || cachedHarmBiasParam != harm.evenHarmonicBias || cachedHarmMixParam != harm.wetDryMix) {
            cachedHarmDrive = harm.drive
            cachedHarmBiasParam = harm.evenHarmonicBias
            cachedHarmMixParam = harm.wetDryMix
            val g = 1.0 + harm.drive.toDouble().coerceIn(0.0, 1.0) * 3.0
            val bias = harm.evenHarmonicBias.toDouble().coerceIn(0.0, 1.0) * 0.35
            val mix = harm.wetDryMix.toDouble().coerceIn(0.0, 1.0)
            cachedHarmG = g
            cachedHarmBias = bias
            cachedHarmPeakNorm = tanh(g * (1.0 + bias)).coerceAtLeast(0.5)
            cachedHarmMix = mix
            cachedHarmDryMix = 1.0 - mix
        }
    }

    @Synchronized
    fun setCinencciSoundEnabled(enabled: Boolean) {
        cinencciSoundEnabled = enabled
        cinencciSoundProcessor.setEnabled(enabled)
    }

    fun isCinencciSoundEnabled(): Boolean = cinencciSoundEnabled

    fun isCinencciSoundActiveOrRamping(): Boolean = cinencciSoundProcessor.isActiveOrRamping()

    fun getCinencciSoundPredictedBoostDb(): Float =
        if (cinencciSoundEnabled) cinencciSoundProcessor.getPredictedBoostDb() else 0f

    fun configureFirOnly(convolution: FirConvolutionConfig, sampleRate: Int = currentSampleRate) {
        if (convolution.isEnabled) {
            firEngine.configure(convolution, sampleRate.coerceIn(8000, 768000))
        }
    }

    private fun syncNativeSpatialConfig(settings: DspSettings, sampleRate: Int) {
        val saf = settings.spatial.safConfig
        val active = settings.isMasterDspEnabled && settings.spatial.safEnabled
        nativeSpatialEngine.configure(
            enabled = active,
            mode = saf.modeCode,
            sampleRate = sampleRate,
            inputChannels = 2,
            outputChannels = 2,
            hrtfInterpolationEnabled = saf.hrtfInterpolationEnabled,
            virtualLayout = saf.virtualLayoutCode,
            virtualSpeakerBinauralOut = saf.virtualSpeakerBinauralOut,
            surroundLayout = saf.surroundLayoutCode,
            surroundUseBinauralForStereoOut = saf.surroundUseBinauralForStereoOut,
            surroundAllowPhysicalMultichannel = saf.surroundAllowPhysicalMultichannel,
            ambisonicsOrder = saf.ambisonicsOrder,
            ambisonicsChannelOrder = saf.ambisonicsChannelOrderCode,
            ambisonicsNorm = saf.ambisonicsNormCode,
            ambisonicsDecodeToBinaural = saf.ambisonicsDecodeToBinaural,
            roomEnabled = saf.roomEnabled,
            headTrackingEnabled = saf.headTrackingEnabled,
            azimuthOffsetDeg = saf.azimuthOffsetDeg,
            elevationOffsetDeg = saf.elevationOffsetDeg,
            sourceDistanceMeters = saf.sourceDistanceMeters,
            stereoSpread = saf.stereoSpread,
            speakerAngleDeg = saf.speakerAngleDeg,
            speakerSeparation = saf.speakerSeparation,
            phantomCenterGain = saf.phantomCenterGain,
            sceneYawDeg = saf.sceneYawDeg,
            scenePitchDeg = saf.scenePitchDeg,
            sceneRollDeg = saf.sceneRollDeg,
            roomSize = saf.roomSize,
            roomAbsorption = saf.roomAbsorption,
            roomReverbTimeSec = saf.roomReverbTimeSec,
            roomWetDryMix = saf.roomWetDryMix
        )
    }

    fun loadCustomSofaFile(filePath: String): Boolean {
        return nativeSpatialEngine.loadSofaFile(filePath)
    }

    fun clearCustomSofa() {
        nativeSpatialEngine.clearCustomSofa()
    }

    fun updateHeadOrientation(yawDeg: Float, pitchDeg: Float, rollDeg: Float) {
        nativeSpatialEngine.setHeadOrientation(yawDeg, pitchDeg, rollDeg)
    }

    fun getSpatialTelemetrySnapshot(): SpatialTelemetrySnapshot {
        return nativeSpatialEngine.getTelemetry()
    }

    fun getSofaStatusSnapshot(): SofaStatusSnapshot {
        return nativeSpatialEngine.getSofaStatusDetailed()
    }

    fun getFirSummary(config: FirConvolutionConfig): FirImpulseSummary {
        return firEngine.getSummary(config, currentSampleRate)
    }

    fun getFirDiagnostics(isFirEnabled: Boolean): FirEngineDiagnostics {
        return firEngine.getDiagnostics(isFirEnabled)
    }

    fun runFirAdaptiveBenchmark(
        sampleRate: Int = currentSampleRate,
        bufferFrames: Int = 256,
        outputRoute: String = "Internal Speaker"
    ): AdaptiveFirCapabilitySnapshot {
        return firEngine.runAdaptiveCapabilityBenchmark(sampleRate, bufferFrames, outputRoute)
    }

    fun recordFirUnderrunTelemetry(totalUnderruns: Int): Boolean {
        return firEngine.recordUnderrunTelemetry(totalUnderruns)
    }

    fun inspectAndActivateCustomFirWav(
        uriStr: String,
        displayName: String
    ): Pair<LoadedImpulseResponse?, CustomIrCompatibilityState> {
        val parsed = firEngine.loadCustomWavFromUri(uriStr, displayName)
            ?: return null to CustomIrCompatibilityState(
                hasPendingWarning = true,
                rejectedIrName = displayName,
                rejectedIrUri = uriStr,
                warningMessage = "Could not decode \"$displayName\". Supported formats: uncompressed PCM 8/16/24/32-bit or IEEE Float 32/64-bit .WAV.",
                canOfferResampledCopy = false,
                activeOutputSampleRateHz = currentSampleRate
            )
        val status = firEngine.tryActivateCustomImpulse(parsed)
        return parsed to status
    }

    fun tryActivateCustomFir(ir: LoadedImpulseResponse): CustomIrCompatibilityState {
        return firEngine.tryActivateCustomImpulse(ir)
    }

    fun dismissCustomFirWarning() {
        firEngine.dismissCustomIrWarning()
    }

    fun getCurrentFirImpulse(): LoadedImpulseResponse = firEngine.getCurrentImpulse()

    @Synchronized
    fun processPcm16(
        buffer: ShortArray,
        length: Int,
        settings: DspSettings
    ) {
        if (length < 2) return
        val cinencciSoundActive = cinencciSoundProcessor.isActiveOrRamping()
        if (!settings.isMasterDspEnabled && !cinencciSoundActive) {
            captureAnalysisFromShortBuffer(buffer, length)
            return
        }

        if (filters.size != settings.peqBands.size) {
            updateFilters(settings, currentSampleRate)
        }
        syncScalarCache(settings)

        val use64 = settings.is64BitProcessingEnabled
        val rgGain = cachedRgGain
        val leftTrim = cachedLeftTrim
        val rightTrim = cachedRightTrim
        val preGainL = rgGain * leftTrim
        val preGainR = rgGain * rightTrim

        val cfEnabled = settings.crossfeed.isEnabled
        val cfGain = cachedCfGain
        val cfAlpha = cachedCfAlpha
        val cfOneMinusAlpha = 1.0 - cfAlpha

        val firEnabled = settings.convolution.isEnabled
        val dynEnabled = settings.dynamics.isEnabled || settings.dynamics.limiterEnabled
        val dynActive = settings.dynamics.isEnabled
        val limActive = settings.dynamics.limiterEnabled
        val dynThresholdDb = settings.dynamics.thresholdDb
        val dynRatio = settings.dynamics.ratio.coerceAtLeast(1.0f)
        val harmEnabled = settings.harmonic.isEnabled
        val spatial = settings.spatial
        val stereoWidthD = spatial.stereoWidth.toDouble()
        val sideBalanceGain = cachedSideBalanceGain
        val stereoSideScale = 0.5 * stereoWidthD * sideBalanceGain
        val monoFold = spatial.isMonoFold
        val invertRight = spatial.invertRightPolarity
        val spatialActive = monoFold || invertRight ||
            abs(spatial.stereoWidth - 1.0f) > 0.01f || abs(spatial.midSideBalanceDb) > 0.01f

        val dynAttCoeff = cachedDynAttCoeff
        val dynRelCoeff = cachedDynRelCoeff
        val dynMakeup = cachedDynMakeup
        val limiterCeilingLin = cachedLimiterCeilingLin
        val preventClip = settings.replayGain.preventClipping

        var blockPeak = 0.0
        var blockInputPeak = 0.0
        var maxGrDb = 0.0
        var limitedAny = false
        var blockClips = 0

        val safActive = settings.isMasterDspEnabled && settings.spatial.safEnabled && nativeSpatialEngine.isAvailable
        val activeFilters = activeFilterArray
        val activeFilterCount = activeFilters.size
        val peqActive = settings.isPeqEnabled && activeFilterCount > 0
        val pairs = length / 2
        if (safActive || (settings.isMasterDspEnabled && firEnabled) || cinencciSoundActive) {
            val neededFloats = pairs * 2
            if (pcm16FloatScratch.size < neededFloats) {
                pcm16FloatScratch = FloatArray(neededFloats)
            }
            for (i in 0 until neededFloats) {
                pcm16FloatScratch[i] = buffer[i] / 32768f
            }
            processStereoFloats(pcm16FloatScratch, neededFloats, settings)
            for (i in 0 until neededFloats) {
                buffer[i] = (pcm16FloatScratch[i].coerceIn(-1f, 1f) * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            }
            return
        }

        val antiClipRelCoeff = cachedAntiClipRelCoeff

        for (i in 0 until pairs) {
            val idxL = i shl 1
            val idxR = idxL + 1

            var sL = (buffer[idxL] / 32768.0) * preGainL
            var sR = (buffer[idxR] / 32768.0) * preGainR

            if (peqActive) {
                if (use64) {
                    var fi = 0
                    while (fi < activeFilterCount) {
                        val f = activeFilters[fi++]
                        sL = f.processLeft64(sL)
                        sR = f.processRight64(sR)
                    }
                } else {
                    var fL = sL.toFloat()
                    var fR = sR.toFloat()
                    var fi = 0
                    while (fi < activeFilterCount) {
                        val f = activeFilters[fi++]
                        fL = f.processLeft32(fL)
                        fR = f.processRight32(fR)
                    }
                    sL = fL.toDouble()
                    sR = fR.toDouble()
                }
            }

            if (spatialActive) {
                val mid = 0.5 * (sL + sR)
                if (monoFold) {
                    sL = mid
                    sR = mid
                } else {
                    val side = (sL - sR) * stereoSideScale
                    sL = mid + side
                    sR = mid - side
                }
                if (invertRight) {
                    sR = -sR
                }
            }

            if (cfEnabled) {
                val newHistL = cfHistL * cfAlpha + sL * cfOneMinusAlpha
                val newHistR = cfHistR * cfAlpha + sR * cfOneMinusAlpha
                sL = sL * 0.85 + newHistR * cfGain
                sR = sR * 0.85 + newHistL * cfGain
                cfHistL = newHistL
                cfHistR = newHistR
            }

            if (harmEnabled) {
                applyHarmonicInPlace(sL, sR)
                sL = harmOutL
                sR = harmOutR
            }

            if (dynEnabled) {
                val level = maxOf(abs(sL), abs(sR))
                if (level > blockInputPeak) blockInputPeak = level
                dynEnvLinear = if (level > dynEnvLinear) {
                    dynAttCoeff * dynEnvLinear + (1.0 - dynAttCoeff) * level
                } else {
                    dynRelCoeff * dynEnvLinear + (1.0 - dynRelCoeff) * level
                }
                var dynGain = 1.0
                if (dynActive && dynEnvLinear > 1e-6) {
                    val envDb = 20.0 * log10(dynEnvLinear)
                    val overDb = envDb - dynThresholdDb
                    if (overDb > 0.0) {
                        val compressedOver = overDb / dynRatio
                        val grDb = (overDb - compressedOver)
                        if (grDb > maxGrDb) maxGrDb = grDb
                        dynGain = 10.0.pow(-grDb / 20.0)
                    }
                    dynGain *= dynMakeup
                }
                sL *= dynGain
                sR *= dynGain
                if (limActive) {
                    val outAbs = maxOf(abs(sL), abs(sR))
                    if (outAbs > limiterCeilingLin && outAbs > 1e-9) {
                        val limScale = limiterCeilingLin / outAbs
                        sL *= limScale
                        sR *= limScale
                        limitedAny = true
                    }
                }
            }

            val safeL = if (sL.isFinite()) sL else 0.0
            val safeR = if (sR.isFinite()) sR else 0.0
            val sampleMax = maxOf(abs(safeL), abs(safeR))
            if (sampleMax > blockPeak) blockPeak = sampleMax
            if (sampleMax > 1.0) blockClips++

            val clipGain = if (preventClip) {
                computeSmoothAntiClipGain(sampleMax, antiClipRelCoeff)
            } else 1.0

            val outL = (safeL * clipGain).coerceIn(-1.0, 1.0).toFloat()
            val outR = (safeR * clipGain).coerceIn(-1.0, 1.0).toFloat()
            pushAnalysisSample(outL, outR)

            buffer[idxL] = (outL * 32767f).toInt().coerceIn(-32768, 32767).toShort()
            buffer[idxR] = (outR * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }

        emitTelemetries(settings, blockPeak, blockInputPeak, maxGrDb, limitedAny, blockClips)
    }

    @Synchronized
    fun processStereoFloats(
        buffer: FloatArray,
        length: Int,
        settings: DspSettings
    ) {
        if (length < 2) return
        val cinencciSoundActive = cinencciSoundProcessor.isActiveOrRamping()
        if (!settings.isMasterDspEnabled && !cinencciSoundActive) {
            captureAnalysisFromFloatBuffer(buffer, length)
            return
        }

        syncScalarCache(settings)

        if (!settings.isMasterDspEnabled && cinencciSoundActive) {
            val pairsOnly = length / 2
            if (cinencciStageL.size < pairsOnly) {
                cinencciStageL = DoubleArray(pairsOnly)
                cinencciStageR = DoubleArray(pairsOnly)
            }
            val rgGainOnly = cachedRgGain
            for (i in 0 until pairsOnly) {
                val idx = i shl 1
                cinencciStageL[i] = buffer[idx].toDouble() * rgGainOnly
                cinencciStageR[i] = buffer[idx + 1].toDouble() * rgGainOnly
            }
            cinencciSoundProcessor.processStereoInPlace(cinencciStageL, cinencciStageR, pairsOnly)
            val antiClipRel = cachedAntiClipRelCoeff
            val preventClip = settings.replayGain.preventClipping
            var blockPeak = 0.0
            var blockClips = 0
            for (i in 0 until pairsOnly) {
                val rawL = cinencciStageL[i]
                val rawR = cinencciStageR[i]
                val safeL = if (rawL.isFinite()) rawL else 0.0
                val safeR = if (rawR.isFinite()) rawR else 0.0
                val sMax = maxOf(abs(safeL), abs(safeR))
                if (sMax > blockPeak) blockPeak = sMax
                if (sMax > 1.0) blockClips++
                val clipGain = if (preventClip) {
                    computeSmoothAntiClipGain(sMax, antiClipRel)
                } else 1.0
                val outL = (safeL * clipGain).coerceIn(-1.0, 1.0).toFloat()
                val outR = (safeR * clipGain).coerceIn(-1.0, 1.0).toFloat()
                val idx = i shl 1
                buffer[idx] = outL
                buffer[idx + 1] = outR
                pushAnalysisSample(outL, outR)
            }
            emitTelemetries(settings, blockPeak, blockPeak, 0.0, false, blockClips)
            return
        }

        if (filters.size != settings.peqBands.size) {
            updateFilters(settings, currentSampleRate)
        }

        val use64 = settings.is64BitProcessingEnabled
        val rgGain = cachedRgGain
        val leftTrim = cachedLeftTrim
        val rightTrim = cachedRightTrim
        val preGainL = rgGain * leftTrim
        val preGainR = rgGain * rightTrim

        val cfEnabled = settings.crossfeed.isEnabled
        val cfGain = cachedCfGain
        val cfAlpha = cachedCfAlpha
        val cfOneMinusAlpha = 1.0 - cfAlpha

        val firEnabled = settings.convolution.isEnabled
        val dynEnabled = settings.dynamics.isEnabled || settings.dynamics.limiterEnabled
        val dynActive = settings.dynamics.isEnabled
        val limActive = settings.dynamics.limiterEnabled
        val dynThresholdDb = settings.dynamics.thresholdDb
        val dynRatio = settings.dynamics.ratio.coerceAtLeast(1.0f)
        val harmEnabled = settings.harmonic.isEnabled
        val spatial = settings.spatial
        val stereoWidthD = spatial.stereoWidth.toDouble()
        val sideBalanceGain = cachedSideBalanceGain
        val stereoSideScale = 0.5 * stereoWidthD * sideBalanceGain
        val monoFold = spatial.isMonoFold
        val invertRight = spatial.invertRightPolarity
        val spatialActive = monoFold || invertRight ||
            abs(spatial.stereoWidth - 1.0f) > 0.01f || abs(spatial.midSideBalanceDb) > 0.01f

        val dynAttCoeff = cachedDynAttCoeff
        val dynRelCoeff = cachedDynRelCoeff
        val dynMakeup = cachedDynMakeup
        val limiterCeilingLin = cachedLimiterCeilingLin
        val preventClip = settings.replayGain.preventClipping

        var blockPeak = 0.0
        var blockInputPeak = 0.0
        var maxGrDb = 0.0
        var limitedAny = false
        var blockClips = 0

        val activeFilters = activeFilterArray
        val activeFilterCount = activeFilters.size
        val peqActive = settings.isPeqEnabled && activeFilterCount > 0
        val pairs = length / 2

        if (firEnabled && pairs > 0) {
            if (firStageL.size < pairs) {
                firStageL = DoubleArray(pairs)
                firStageR = DoubleArray(pairs)
            }
            for (i in 0 until pairs) {
                val idxL = i shl 1
                val idxR = idxL + 1

                var sL = buffer[idxL].toDouble() * preGainL
                var sR = buffer[idxR].toDouble() * preGainR

                if (peqActive) {
                    if (use64) {
                        var fi = 0
                        while (fi < activeFilterCount) {
                            val f = activeFilters[fi++]
                            sL = f.processLeft64(sL)
                            sR = f.processRight64(sR)
                        }
                    } else {
                        var fL = sL.toFloat()
                        var fR = sR.toFloat()
                        var fi = 0
                        while (fi < activeFilterCount) {
                            val f = activeFilters[fi++]
                            fL = f.processLeft32(fL)
                            fR = f.processRight32(fR)
                        }
                        sL = fL.toDouble()
                        sR = fR.toDouble()
                    }
                }
                firStageL[i] = sL
                firStageR[i] = sR
            }

            firEngine.processStereoBlock(
                leftBuf = firStageL,
                rightBuf = firStageR,
                numFrames = pairs,
                mix = settings.convolution.wetDryMix,
                preGainDb = settings.convolution.preGainDb,
                sampleRateHz = currentSampleRate
            )
        }

        val antiClipRelCoeff = cachedAntiClipRelCoeff

        for (i in 0 until pairs) {
            val idxL = i shl 1
            val idxR = idxL + 1

            var sL: Double
            var sR: Double
            if (firEnabled) {
                sL = firStageL[i]
                sR = firStageR[i]
            } else {
                sL = buffer[idxL].toDouble() * preGainL
                sR = buffer[idxR].toDouble() * preGainR

                if (peqActive) {
                    if (use64) {
                        var fi = 0
                        while (fi < activeFilterCount) {
                            val f = activeFilters[fi++]
                            sL = f.processLeft64(sL)
                            sR = f.processRight64(sR)
                        }
                    } else {
                        var fL = sL.toFloat()
                        var fR = sR.toFloat()
                        var fi = 0
                        while (fi < activeFilterCount) {
                            val f = activeFilters[fi++]
                            fL = f.processLeft32(fL)
                            fR = f.processRight32(fR)
                        }
                        sL = fL.toDouble()
                        sR = fR.toDouble()
                    }
                }
            }

            if (spatialActive) {
                val mid = 0.5 * (sL + sR)
                if (monoFold) {
                    sL = mid
                    sR = mid
                } else {
                    val side = (sL - sR) * stereoSideScale
                    sL = mid + side
                    sR = mid - side
                }
                if (invertRight) {
                    sR = -sR
                }
            }

            if (cfEnabled) {
                val newHistL = cfHistL * cfAlpha + sL * cfOneMinusAlpha
                val newHistR = cfHistR * cfAlpha + sR * cfOneMinusAlpha
                sL = sL * 0.85 + newHistR * cfGain
                sR = sR * 0.85 + newHistL * cfGain
                cfHistL = newHistL
                cfHistR = newHistR
            }

            if (harmEnabled) {
                applyHarmonicInPlace(sL, sR)
                sL = harmOutL
                sR = harmOutR
            }

            if (dynEnabled) {
                val level = maxOf(abs(sL), abs(sR))
                if (level > blockInputPeak) blockInputPeak = level
                dynEnvLinear = if (level > dynEnvLinear) {
                    dynAttCoeff * dynEnvLinear + (1.0 - dynAttCoeff) * level
                } else {
                    dynRelCoeff * dynEnvLinear + (1.0 - dynRelCoeff) * level
                }
                var dynGain = 1.0
                if (dynActive && dynEnvLinear > 1e-6) {
                    val envDb = 20.0 * log10(dynEnvLinear)
                    val overDb = envDb - dynThresholdDb
                    if (overDb > 0.0) {
                        val compressedOver = overDb / dynRatio
                        val grDb = (overDb - compressedOver)
                        if (grDb > maxGrDb) maxGrDb = grDb
                        dynGain = 10.0.pow(-grDb / 20.0)
                    }
                    dynGain *= dynMakeup
                }
                sL *= dynGain
                sR *= dynGain
                if (limActive) {
                    val outAbs = maxOf(abs(sL), abs(sR))
                    if (outAbs > limiterCeilingLin && outAbs > 1e-9) {
                        val limScale = limiterCeilingLin / outAbs
                        sL *= limScale
                        sR *= limScale
                        limitedAny = true
                    }
                }
            }

            val safeL = if (sL.isFinite()) sL else 0.0
            val safeR = if (sR.isFinite()) sR else 0.0
            val sampleMax = maxOf(abs(safeL), abs(safeR))
            if (sampleMax > blockPeak) blockPeak = sampleMax
            if (sampleMax > 1.0) blockClips++

            val clipGain = if (preventClip) {
                computeSmoothAntiClipGain(sampleMax, antiClipRelCoeff)
            } else 1.0

            buffer[idxL] = (safeL * clipGain).coerceIn(-1.0, 1.0).toFloat()
            buffer[idxR] = (safeR * clipGain).coerceIn(-1.0, 1.0).toFloat()
        }

        if (spatial.safEnabled && nativeSpatialEngine.isAvailable && pairs > 0) {
            val neededOut = pairs * 2
            if (spatialOutScratch.size < neededOut) {
                spatialOutScratch = FloatArray(neededOut)
            }
            val writtenFrames = nativeSpatialEngine.processInterleaved(
                inputInterleaved = buffer,
                numInputFrames = pairs,
                outputInterleaved = spatialOutScratch,
                maxOutputFrames = pairs
            )
            if (writtenFrames > 0) {
                val outPairs = minOf(writtenFrames, pairs)
                var safPeak = 0.0
                var safClips = 0
                for (p in 0 until outPairs) {
                    val kL = p shl 1
                    val kR = kL + 1
                    val rawL = spatialOutScratch[kL].toDouble()
                    val rawR = spatialOutScratch[kR].toDouble()
                    val vL = if (rawL.isFinite()) rawL else 0.0
                    val vR = if (rawR.isFinite()) rawR else 0.0
                    val a = maxOf(abs(vL), abs(vR))
                    if (a > safPeak) safPeak = a
                    if (a > 1.0) safClips++
                    val safGain = if (preventClip) computeSafAntiClipGain(a, antiClipRelCoeff) else 1.0
                    buffer[kL] = (vL * safGain).coerceIn(-1.0, 1.0).toFloat()
                    buffer[kR] = (vR * safGain).coerceIn(-1.0, 1.0).toFloat()
                }
                if (safPeak > blockPeak) blockPeak = safPeak
                if (safClips > blockClips) blockClips = safClips
            }
        }

        if (cinencciSoundActive && pairs > 0) {
            if (cinencciStageL.size < pairs) {
                cinencciStageL = DoubleArray(pairs)
                cinencciStageR = DoubleArray(pairs)
            }
            for (i in 0 until pairs) {
                val idx = i shl 1
                cinencciStageL[i] = buffer[idx].toDouble()
                cinencciStageR[i] = buffer[idx + 1].toDouble()
            }
            cinencciSoundProcessor.processStereoInPlace(cinencciStageL, cinencciStageR, pairs)
            for (i in 0 until pairs) {
                val rawL = cinencciStageL[i]
                val rawR = cinencciStageR[i]
                val safeL = if (rawL.isFinite()) rawL else 0.0
                val safeR = if (rawR.isFinite()) rawR else 0.0
                val sMax = maxOf(abs(safeL), abs(safeR))
                if (sMax > blockPeak) blockPeak = sMax
                if (sMax > 1.0) blockClips++
                val clipGain = if (preventClip) {
                    computeSmoothAntiClipGain(sMax, antiClipRelCoeff)
                } else 1.0
                val idx = i shl 1
                buffer[idx] = (safeL * clipGain).coerceIn(-1.0, 1.0).toFloat()
                buffer[idx + 1] = (safeR * clipGain).coerceIn(-1.0, 1.0).toFloat()
            }
        }

        for (i in 0 until pairs) {
            val idx = i shl 1
            pushAnalysisSample(buffer[idx], buffer[idx + 1])
        }

        emitTelemetries(settings, blockPeak, blockInputPeak, maxGrDb, limitedAny, blockClips)
    }

    private fun applyHarmonicInPlace(sL: Double, sR: Double) {
        val xL = sL.coerceIn(-1.0, 1.0)
        val xR = sR.coerceIn(-1.0, 1.0)
        val g = cachedHarmG
        val bias = cachedHarmBias
        val peakNorm = cachedHarmPeakNorm
        val mix = cachedHarmMix
        val dry = cachedHarmDryMix

        val rawL = (tanh(g * xL + bias * g * xL * xL) / peakNorm).coerceIn(-1.0, 1.0)
        val rawR = (tanh(g * xR + bias * g * xR * xR) / peakNorm).coerceIn(-1.0, 1.0)
        val shapedL = xL * dry + rawL * mix
        val shapedR = xR * dry + rawR * mix

        // 10Hz DC-blocking filter on asymmetric even-harmonic output
        val dcL = shapedL - harmDcX1L + 0.9985 * harmDcY1L
        harmDcX1L = shapedL; harmDcY1L = dcL
        val dcR = shapedR - harmDcX1R + 0.9985 * harmDcY1R
        harmDcX1R = shapedR; harmDcY1R = dcR
        harmOutL = dcL
        harmOutR = dcR
    }

    private fun captureAnalysisFromShortBuffer(buffer: ShortArray, length: Int) {
        val pairs = length / 2
        val step = if (pairs > 512) 2 else 1
        for (i in 0 until pairs step step) {
            pushAnalysisSample(buffer[i * 2] / 32768f, buffer[i * 2 + 1] / 32768f)
        }
        maybeEmitAnalysis()
    }

    private fun captureAnalysisFromFloatBuffer(buffer: FloatArray, length: Int) {
        val pairs = length / 2
        val step = if (pairs > 512) 2 else 1
        var blockPeak = 0.0
        var blockClips = 0
        for (i in 0 until pairs step step) {
            val l = buffer[i * 2]
            val r = buffer[i * 2 + 1]
            val absL = abs(l).toDouble()
            val absR = abs(r).toDouble()
            val sampleMax = maxOf(absL, absR)
            if (sampleMax > blockPeak) blockPeak = sampleMax
            if (sampleMax > 1.0001) blockClips++
            pushAnalysisSample(l, r)
        }
        val now = System.currentTimeMillis()
        if (blockClips > 0 || now - lastClipEmitMs >= 160L) {
            lastClipEmitMs = now
            if (blockClips > 0) cumulativeClipCount += blockClips
            val peakDb = if (blockPeak > 1e-6) (20.0 * log10(blockPeak)).toFloat() else -60f
            val isClip = blockClips > 0 || blockPeak > 1.0001
            val recPreamp = if (isClip) {
                val excessDb = (20.0 * log10(blockPeak)).toFloat()
                (floor((-excessDb - 0.5f) * 2f) / 2f).coerceIn(-60.0f, 0.0f)
            } else 0f
            onClipTelemetry?.invoke(
                DspClipTelemetry(
                    preLimiterPeakLinear = blockPeak.toFloat(),
                    preLimiterPeakDb = peakDb.coerceIn(-60f, 36f),
                    isClipping = isClip,
                    clipCount = cumulativeClipCount,
                    recommendedPreampDb = recPreamp,
                    predictedPeakBoostDb = 0f
                )
            )
        }
        maybeEmitAnalysis(now)
    }

    private fun pushAnalysisSample(l: Float, r: Float) {
        analysisL[analysisWriteIdx] = l
        analysisR[analysisWriteIdx] = r
        analysisWriteIdx = (analysisWriteIdx + 1) and fftWindowMask
        if (analysisFilled < fftWindowSize) analysisFilled++
    }

    private fun emitTelemetries(
        settings: DspSettings,
        blockPeak: Double,
        blockInputPeak: Double,
        maxGrDb: Double,
        limitedAny: Boolean,
        blockClips: Int
    ) {
        if (blockClips > 0) cumulativeClipCount += blockClips

        val now = System.currentTimeMillis()
        if (blockClips > 0 || now - lastClipEmitMs >= 160L) {
            lastClipEmitMs = now
            val peakDb = if (blockPeak > 1e-6) (20.0 * log10(blockPeak)).toFloat() else -60f
            val inPeakDb = if (blockInputPeak > 1e-6) (20.0 * log10(blockInputPeak)).toFloat() else peakDb
            val currentPreamp = if (settings.replayGain.isEnabled) settings.replayGain.preampGainDb else 0f
            val firSummary = if (settings.convolution.isEnabled) firEngine.getCachedSummaryFast() else null
            val theoretical = computePresetClipHeadroom(
                settings = settings,
                sampleRate = currentSampleRate,
                firSummary = firSummary,
                extraCinencciSoundBoostDb = getCinencciSoundPredictedBoostDb()
            )
            val liveRec = if (blockPeak > 1.0) {
                val excessDb = (20.0 * log10(blockPeak)).toFloat()
                val rawRec = currentPreamp - excessDb - 0.5f
                (floor(rawRec * 2f) / 2f).coerceIn(-60.0f, 12.0f)
            } else {
                theoretical.second
            }
            val recPreamp = minOf(liveRec, theoretical.second)
            val isClip = blockClips > 0 || blockPeak > 1.0
            onClipTelemetry?.invoke(
                DspClipTelemetry(
                    preLimiterPeakLinear = blockPeak.toFloat(),
                    preLimiterPeakDb = peakDb.coerceIn(-60f, 36f),
                    isClipping = isClip,
                    clipCount = cumulativeClipCount,
                    recommendedPreampDb = recPreamp,
                    predictedPeakBoostDb = theoretical.first
                )
            )
            onDynamicsTelemetry?.invoke(
                DynamicsTelemetry(
                    inputPeakDb = inPeakDb.coerceIn(-60f, 6f),
                    outputPeakDb = peakDb.coerceIn(-60f, 6f),
                    gainReductionDb = maxGrDb.toFloat(),
                    isLimiting = limitedAny
                )
            )
        }
        maybeEmitAnalysis(now)
    }

    private fun maybeEmitAnalysis(nowMs: Long = System.currentTimeMillis()) {
        if (analysisFilled < fftWindowSize || onAnalysisSnapshot == null) return
        if (nowMs - lastAnalysisEmitMs < 45L) return
        lastAnalysisEmitMs = nowMs

        val n = fftWindowSize
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        var sumSqL = 0.0
        var sumSqR = 0.0
        var sumLR = 0.0
        var sumDc = 0.0
        var peakLin = 0.0
        val waveL = ArrayList<Float>(64)
        val waveR = ArrayList<Float>(64)

        for (i in 0 until n) {
            val idx = (analysisWriteIdx + i) % n
            val l = analysisL[idx].toDouble()
            val r = analysisR[idx].toDouble()
            val mono = 0.5 * (l + r)
            val hann = 0.5 * (1.0 - cos(2.0 * PI * i / (n - 1)))
            re[i] = mono * hann
            im[i] = 0.0
            sumSqL += l * l
            sumSqR += r * r
            sumLR += l * r
            sumDc += mono
            peakLin = maxOf(peakLin, abs(l), abs(r))
            if (i % 16 == 0) {
                waveL.add(l.toFloat())
                waveR.add(r.toFloat())
            }
        }

        FirImpulseEngine.fft(re, im, inverse = false)

        val spectrum64 = MutableList(64) { 0f }
        for (band in 0 until 64) {
            val fStart = 20.0 * 10.0.pow((band / 64.0) * 3.0)
            val fEnd = 20.0 * 10.0.pow(((band + 1) / 64.0) * 3.0)
            val binStart = ((fStart / currentSampleRate) * n).toInt().coerceIn(1, n / 2 - 1)
            val binEnd = ((fEnd / currentSampleRate) * n).toInt().coerceIn(binStart, n / 2 - 1)
            var maxMag = 0.0
            for (b in binStart..binEnd) {
                val mag = sqrt(re[b] * re[b] + im[b] * im[b]) / (n * 0.25)
                if (mag > maxMag) maxMag = mag
            }
            val db = if (maxMag > 1e-6) 20.0 * log10(maxMag) else -72.0
            spectrum64[band] = ((db + 72.0) / 72.0).toFloat().coerceIn(0f, 1f)
        }

        spectrogramRing.addLast(spectrum64)
        while (spectrogramRing.size > 36) spectrogramRing.removeFirst()

        val rmsL = sqrt(sumSqL / n)
        val rmsR = sqrt(sumSqR / n)
        val rmsAvgSq = 0.5 * (sumSqL + sumSqR) / n
        val rmsDbL = if (rmsL > 1e-6) (20.0 * log10(rmsL)).toFloat().coerceIn(-60f, 0f) else -60f
        val rmsDbR = if (rmsR > 1e-6) (20.0 * log10(rmsR)).toFloat().coerceIn(-60f, 0f) else -60f
        val truePeakDb = if (peakLin > 1e-6) (20.0 * log10(peakLin)).toFloat().coerceIn(-60f, 12f) else -60f
        val momentaryLufs = if (rmsAvgSq > 1e-12) (-0.691 + 10.0 * log10(rmsAvgSq)).toFloat().coerceIn(-60f, 0f) else -60f
        integratedEnergySum += rmsAvgSq
        integratedBlockCount++
        val avgIntSq = integratedEnergySum / integratedBlockCount.coerceAtLeast(1L)
        val integratedLufs = if (avgIntSq > 1e-12) (-0.691 + 10.0 * log10(avgIntSq)).toFloat().coerceIn(-60f, 0f) else -60f

        val rmsCombinedDb = if (rmsAvgSq > 1e-12) (10.0 * log10(rmsAvgSq)).toFloat() else -60f
        val crestDb = (truePeakDb - rmsCombinedDb).coerceIn(0f, 36f)
        val denom = sqrt(sumSqL * sumSqR)
        val corr = if (denom > 1e-12) (sumLR / denom).toFloat().coerceIn(-1f, 1f) else 1f

        onAnalysisSnapshot?.invoke(
            AudioAnalysisSnapshot(
                hasActiveSignal = peakLin > 1e-5,
                sampleRateHz = currentSampleRate,
                lufsMomentary = momentaryLufs,
                lufsShortTerm = (momentaryLufs * 0.7f + integratedLufs * 0.3f),
                lufsIntegrated = integratedLufs,
                rmsLeftDb = rmsDbL,
                rmsRightDb = rmsDbR,
                truePeakDb = truePeakDb,
                crestFactorDb = crestDb,
                dcOffset = (sumDc / n).toFloat(),
                phaseCorrelation = corr,
                spectrum64 = spectrum64,
                spectrogramHistory = spectrogramRing.toList(),
                waveformLeft = waveL,
                waveformRight = waveR
            )
        )
    }

    private fun computeSmoothAntiClipGain(peak: Double, releaseCoeff: Double): Double {
        antiClipPeakEnv = if (peak > antiClipPeakEnv) {
            peak
        } else {
            maxOf(ANTI_CLIP_CEILING, antiClipPeakEnv * releaseCoeff)
        }
        return if (antiClipPeakEnv > ANTI_CLIP_CEILING) ANTI_CLIP_CEILING / antiClipPeakEnv else 1.0
    }

    private fun computeSafAntiClipGain(peak: Double, releaseCoeff: Double): Double {
        safClipPeakEnv = if (peak > safClipPeakEnv) {
            peak
        } else {
            maxOf(ANTI_CLIP_CEILING, safClipPeakEnv * releaseCoeff)
        }
        return if (safClipPeakEnv > ANTI_CLIP_CEILING) ANTI_CLIP_CEILING / safClipPeakEnv else 1.0
    }

    /**
     * Smooth gain-staged anti-clipping limiter used by independent pre-stages (e.g. A/B Loop Preamp)
     * when Master DSP is bypassed, ensuring clean headroom without hard digital clipping.
     */
    @Synchronized
    fun applyStandAloneAntiClipping(
        buffer: FloatArray,
        length: Int,
        sampleRate: Int = currentSampleRate
    ) {
        if (length < 2) return
        val sr = sampleRate.coerceIn(8000, 768000)
        val relCoeff = exp(-1.0 / (0.080 * sr))
        val pairs = length / 2
        for (i in 0 until pairs) {
            val idxL = i shl 1
            val idxR = idxL + 1
            val rawL = buffer[idxL].toDouble()
            val rawR = buffer[idxR].toDouble()
            val sL = if (rawL.isFinite()) rawL else 0.0
            val sR = if (rawR.isFinite()) rawR else 0.0
            val peak = maxOf(abs(sL), abs(sR))
            loopClipPeakEnv = if (peak > loopClipPeakEnv) {
                peak
            } else {
                maxOf(ANTI_CLIP_CEILING, loopClipPeakEnv * relCoeff)
            }
            val gain = if (loopClipPeakEnv > ANTI_CLIP_CEILING) ANTI_CLIP_CEILING / loopClipPeakEnv else 1.0
            buffer[idxL] = (sL * gain).coerceIn(-1.0, 1.0).toFloat()
            buffer[idxR] = (sR * gain).coerceIn(-1.0, 1.0).toFloat()
        }
    }

    @Synchronized
    fun flushTail(settings: DspSettings): FloatArray {
        if (!settings.isMasterDspEnabled || !settings.convolution.isEnabled) return FloatArray(0)
        val ir = firEngine.getCurrentImpulse()
        if (ir.tapCount <= 1) return FloatArray(0)
        val tailFrames = if (ir.isCustomFile || ir.profileName.contains("Room", ignoreCase = true) || ir.profileName.contains("Hall", ignoreCase = true)) {
            minOf(ir.tapCount, (currentSampleRate * 0.25).toInt()).coerceIn(64, 8192)
        } else {
            ((ir.tapCount - 1) / 2).coerceIn(32, 4096)
        }
        val out = FloatArray(tailFrames * 2)
        processStereoFloats(out, out.size, settings)
        // Trim trailing silence beyond -90 dBFS to avoid unnecessary silence gap
        var lastNonZeroPair = -1
        for (p in (tailFrames - 1) downTo 0) {
            if (abs(out[p * 2]) > 3e-5f || abs(out[p * 2 + 1]) > 3e-5f) {
                lastNonZeroPair = p
                break
            }
        }
        return if (lastNonZeroPair >= 0) out.copyOf((lastNonZeroPair + 1) * 2) else FloatArray(0)
    }

    @Synchronized
    fun reset() {
        filters.forEach { it.reset() }
        firEngine.reset()
        nativeSpatialEngine.resetState()
        cinencciSoundProcessor.resetState()
        cfHistL = 0.0; cfHistR = 0.0
        dynEnvLinear = 0.0
        antiClipPeakEnv = ANTI_CLIP_CEILING
        safClipPeakEnv = ANTI_CLIP_CEILING
        loopClipPeakEnv = ANTI_CLIP_CEILING
        harmDcX1L = 0.0; harmDcY1L = 0.0
        harmDcX1R = 0.0; harmDcY1R = 0.0
        cumulativeClipCount = 0
        resetAnalysis()
    }

    @Synchronized
    fun release() {
        firEngine.release()
        nativeSpatialEngine.release()
        cinencciSoundProcessor.release()
    }

    @Synchronized
    fun resetAnalysis() {
        analysisL.fill(0f)
        analysisR.fill(0f)
        analysisWriteIdx = 0
        analysisFilled = 0
        spectrogramRing.clear()
        integratedEnergySum = 0.0
        integratedBlockCount = 0L
        onAnalysisSnapshot?.invoke(AudioAnalysisSnapshot(hasActiveSignal = false, sampleRateHz = currentSampleRate))
    }

    companion object {
        private const val ANTI_CLIP_CEILING = 0.985

        fun evaluateBandResponseDb(
            band: PeqBand,
            evalFreqHz: Double,
            sampleRate: Int = 48000
        ): Float {
            if (!band.isEnabled) return 0f
            val isShapeWithoutGain = band.filterType == PeqFilterType.HIGH_PASS ||
                band.filterType == PeqFilterType.LOW_PASS ||
                band.filterType == PeqFilterType.NOTCH ||
                band.filterType == PeqFilterType.BAND_PASS
            if (!isShapeWithoutGain && abs(band.gainDb) <= 0.01f) return 0f
            val coeffs = BiquadFilter.computeCoefficients(
                type = band.filterType,
                freq = band.freqHz,
                gainDb = band.gainDb,
                q = band.qFactor,
                sampleRate = sampleRate
            )
            val singleStageDb = BiquadFilter.evaluateMagnitudeDb(coeffs, evalFreqHz, sampleRate)
            val isCascaded24 = (band.slopeDbPerOct == 24) &&
                (band.filterType == PeqFilterType.HIGH_PASS || band.filterType == PeqFilterType.LOW_PASS)
            return (if (isCascaded24) singleStageDb * 2.0 else singleStageDb).toFloat()
        }

        fun evaluateTotalCurveDb(
            bands: List<PeqBand>,
            evalFreqHz: Double,
            sampleRate: Int = 48000
        ): Float {
            var sumDb = 0.0
            for (band in bands) {
                sumDb += evaluateBandResponseDb(band, evalFreqHz, sampleRate).toDouble()
            }
            return sumDb.toFloat()
        }

        fun evaluateDynamicsTransferDb(inputDb: Float, config: DynamicsConfig): Float {
            var outDb = inputDb
            if (config.isEnabled && inputDb > config.thresholdDb) {
                val over = inputDb - config.thresholdDb
                outDb = config.thresholdDb + over / config.ratio.coerceAtLeast(1f)
            }
            if (config.isEnabled) {
                outDb += config.makeupGainDb
            }
            if (config.limiterEnabled && outDb > config.limiterCeilingDb) {
                outDb = config.limiterCeilingDb
            }
            return outDb.coerceIn(-60f, 6f)
        }

        fun evaluateHarmonicTransfer(input: Float, config: HarmonicConfig): Float {
            if (!config.isEnabled) return input
            val x = input.toDouble().coerceIn(-1.0, 1.0)
            val g = 1.0 + config.drive.toDouble().coerceIn(0.0, 1.0) * 3.0
            val bias = config.evenHarmonicBias.toDouble().coerceIn(0.0, 1.0) * 0.35
            val peakNorm = kotlin.math.tanh(g * (1.0 + bias)).coerceAtLeast(0.5)
            val rawShaped = (tanh(g * x + bias * g * x * x) / peakNorm).coerceIn(-1.0, 1.0)
            val mix = config.wetDryMix.toDouble().coerceIn(0.0, 1.0)
            return (x * (1.0 - mix) + rawShaped * mix).toFloat()
        }

        private fun evaluateFirEffectiveDbAt(
            convolution: FirConvolutionConfig,
            firSummary: FirImpulseSummary?,
            evalFreqHz: Double
        ): Float {
            if (!convolution.isEnabled) return 0f
            val preGainDb = convolution.preGainDb.coerceIn(-60f, 60f).toDouble()
            val mix = convolution.wetDryMix.coerceIn(0f, 1f).toDouble()
            if (mix <= 1e-4) return 0f

            val irDb = if (firSummary != null &&
                firSummary.fftFreqsHz.size >= 2 &&
                firSummary.fftMagnitudeDb.size == firSummary.fftFreqsHz.size
            ) {
                val freqs = firSummary.fftFreqsHz
                val mags = firSummary.fftMagnitudeDb
                val f = evalFreqHz.toFloat()
                when {
                    f <= freqs.first() -> mags.first().toDouble()
                    f >= freqs.last() -> mags.last().toDouble()
                    else -> {
                        var lo = 0
                        var hi = freqs.lastIndex
                        while (hi - lo > 1) {
                            val mid = (lo + hi) ushr 1
                            if (freqs[mid] <= f) lo = mid else hi = mid
                        }
                        val logF0 = log10(freqs[lo].toDouble().coerceAtLeast(1.0))
                        val logF1 = log10(freqs[hi].toDouble().coerceAtLeast(1.0))
                        val logEval = log10(evalFreqHz.coerceAtLeast(1.0))
                        val t = if (abs(logF1 - logF0) > 1e-9) {
                            ((logEval - logF0) / (logF1 - logF0)).coerceIn(0.0, 1.0)
                        } else {
                            0.0
                        }
                        mags[lo] * (1.0 - t) + mags[hi] * t
                    }
                }
            } else {
                0.0
            }

            val wetLin = 10.0.pow((irDb + preGainDb) / 20.0)
            val effLin = ((1.0 - mix) + mix * wetLin).coerceAtLeast(1e-6)
            return (20.0 * log10(effLin)).toFloat()
        }

        fun computePresetClipHeadroom(
            settings: DspSettings,
            sampleRate: Int = 48000,
            firSummary: FirImpulseSummary? = null,
            extraCinencciSoundBoostDb: Float = 0f
        ): Pair<Float, Float> {
            val cinencciBoost = extraCinencciSoundBoostDb.coerceAtLeast(0f)
            if (!settings.isMasterDspEnabled && cinencciBoost <= 0.01f) return 0f to 0f
            var maxCombinedDb = 0f
            if (settings.isMasterDspEnabled && (settings.isPeqEnabled || settings.convolution.isEnabled)) {
                val samples = 64
                val logSpan22500 = log10(22500.0 / 20.0)
                for (i in 0..samples) {
                    val frac = i / samples.toDouble()
                    val f = 20.0 * 10.0.pow(frac * logSpan22500)
                    val eqDb = if (settings.isPeqEnabled) {
                        evaluateTotalCurveDb(settings.peqBands, f, sampleRate)
                    } else 0f
                    val firDb = evaluateFirEffectiveDbAt(settings.convolution, firSummary, f)
                    val combinedDb = eqDb + firDb
                    if (combinedDb > maxCombinedDb) maxCombinedDb = combinedDb
                }
            }
            val currentPreamp = if (settings.replayGain.isEnabled) settings.replayGain.preampGainDb else 0f
            val cfExtraDb = if (settings.isMasterDspEnabled && settings.crossfeed.isEnabled) 0.5f else 0f
            val dynMakeup = if (settings.isMasterDspEnabled && settings.dynamics.isEnabled && !settings.dynamics.limiterEnabled) settings.dynamics.makeupGainDb else 0f
            val totalPeakBoost = maxCombinedDb + cfExtraDb + dynMakeup + cinencciBoost
            val maxNetBoostDb = totalPeakBoost + currentPreamp
            val targetPreamp = -totalPeakBoost
            val roundedRec = if (targetPreamp < 0f) {
                (floor(targetPreamp * 2f) / 2f).coerceIn(-60.0f, 0.0f)
            } else {
                0.0f
            }
            return maxNetBoostDb to roundedRec
        }

        /**
         * Resolves the deterministic per-track Auto Preamp Gain (dB) based on:
         * 1) Active PEQ + FIR convolution + Cinencci Sound headroom prediction across 20 Hz - 22.5 kHz, and
         * 2) Embedded track ReplayGain metadata (`REPLAYGAIN_TRACK_GAIN` / `REPLAYGAIN_TRACK_PEAK`) when available.
         * Resets cleanly to 0.0 dB when no clipping boost is detected/predicted and no ReplayGain offset applies.
         */
        fun resolveAutoPreampDb(
            settings: DspSettings,
            sampleRate: Int = 48000,
            firSummary: FirImpulseSummary? = null,
            trackReplayGainDb: Float? = null,
            trackReplayGainPeak: Float? = null,
            extraCinencciSoundBoostDb: Float = 0f
        ): Float {
            val cinencciBoost = extraCinencciSoundBoostDb.coerceAtLeast(0f)
            val dspHeadroomRec = if (settings.isMasterDspEnabled || cinencciBoost > 0.01f) {
                computePresetClipHeadroom(settings, sampleRate, firSummary, cinencciBoost).second
            } else {
                0.0f
            }

            if (trackReplayGainDb == null && trackReplayGainPeak == null) {
                return if (abs(dspHeadroomRec) <= 0.05f) 0.0f else dspHeadroomRec
            }

            val trackPeakDb = if (trackReplayGainPeak != null && trackReplayGainPeak > 1e-4f) {
                (20.0 * log10(trackReplayGainPeak.toDouble())).toFloat()
            } else {
                0.0f
            }
            val metaGain = trackReplayGainDb ?: 0.0f
            // Combine metadata gain with DSP boost headroom and cap against digital full-scale peak
            val desiredDb = metaGain + dspHeadroomRec
            val safePeakCeilingDb = (-trackPeakDb) + dspHeadroomRec
            val rawPreamp = minOf(desiredDb, safePeakCeilingDb)
            val rounded = (kotlin.math.round(rawPreamp.coerceIn(-60.0f, 12.0f) * 10.0f) / 10.0f)
            return if (abs(rounded) <= 0.05f) 0.0f else rounded
        }
    }
}
