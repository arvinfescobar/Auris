package com.example.audio.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor

/**
 * Stereo 32-bit float WSOLA (Waveform Similarity Overlap-Add) time-stretcher, pitch-scaler & varispeed engine.
 * - Preserves pitch when [pitchLock] is true across [0.5x .. 2.0x] on any audio backend.
 * - Supports decoupled [pitchScale] (e.g., Auris Sound A432Hz = 432/440) while maintaining exact playback tempo.
 * - Uses smooth cubic Hermite resampling with zero buffer aliasing and fractional hop error accumulation.
 */
class WsolaTimeStretcher {

    private var leftIn = FloatArray(32768)
    private var rightIn = FloatArray(32768)
    private var inFrames = 0

    // Separate staging buffers for cubic Hermite varispeed so composed pitch + WSOLA never aliases leftIn/rightIn
    private var varInL = FloatArray(16384)
    private var varInR = FloatArray(16384)

    // Persistent synthesis tail (last half-frame ready for overlap-add with next window)
    private var olaL = FloatArray(DEFAULT_WINDOW_FRAMES)
    private var olaR = FloatArray(DEFAULT_WINDOW_FRAMES)
    private var olaValid = false

    // Fractional analysis-hop error accumulator for drift-free 432Hz / arbitrary tempo lock
    private var hopFracError = 0.0

    // Varispeed state when pitchLock == false or pitchScale != 1.0f
    private var varispeedPos = 0.0
    private var varTailL = FloatArray(4096)
    private var varTailR = FloatArray(4096)
    private var varTailFrames = 0

    private var cachedWindowFrames = 0
    private var hannWindow = FloatArray(0)
    private var lastPitchLock: Boolean? = null
    private var lastPitchScale: Float? = null

    private var transitionFadeTotal = 0
    private var transitionFadeDone = 0

    fun reset() {
        inFrames = 0
        olaValid = false
        hopFracError = 0.0
        varispeedPos = 0.0
        varTailFrames = 0
    }

    private fun armTransitionFade(sampleRateHz: Int) {
        val frames = (sampleRateHz.coerceIn(8000, 768000) / 250).coerceIn(32, 3072) // ~4 ms de-click
        transitionFadeTotal = frames
        transitionFadeDone = 0
    }

    private fun applyTransitionFadeIfNeeded(samples: FloatArray) {
        val tot = transitionFadeTotal
        if (tot <= 0 || transitionFadeDone >= tot || samples.size < 2) return
        val totalFrames = samples.size / 2
        var idx = transitionFadeDone
        var f = 0
        while (f < totalFrames && idx < tot) {
            val g = (idx + 1).toFloat() / tot.toFloat()
            samples[f * 2] = samples[f * 2] * g
            samples[f * 2 + 1] = samples[f * 2 + 1] * g
            idx++
            f++
        }
        transitionFadeDone = idx
        if (transitionFadeDone >= tot) {
            transitionFadeTotal = 0
            transitionFadeDone = 0
        }
    }

    private fun ensureWindow(sampleRateHz: Int): Int {
        // ~21-32ms analysis window (even frame count for exact 50% overlap), scaling cleanly up to 768 kHz
        val raw = ((sampleRateHz.coerceIn(8000, 768000) * 32) / 1000).coerceIn(256, 16384)
        val winFrames = if (raw % 2 == 0) raw else raw + 1
        if (winFrames != cachedWindowFrames || hannWindow.size != winFrames) {
            cachedWindowFrames = winFrames
            hannWindow = FloatArray(winFrames) { i ->
                (0.5 * (1.0 - cos((2.0 * PI * i) / winFrames))).toFloat()
            }
            if (olaL.size < winFrames) {
                olaL = FloatArray(winFrames)
                olaR = FloatArray(winFrames)
            }
            olaValid = false
        }
        return winFrames
    }

    private fun ensureInCapacity(neededFrames: Int) {
        if (leftIn.size >= neededFrames) return
        val newCap = maxOf(neededFrames * 2, leftIn.size * 2)
        leftIn = leftIn.copyOf(newCap)
        rightIn = rightIn.copyOf(newCap)
    }

    private fun ensureVarInCapacity(neededFrames: Int) {
        if (varInL.size >= neededFrames) return
        val newCap = maxOf(neededFrames * 2, varInL.size * 2)
        varInL = FloatArray(newCap)
        varInR = FloatArray(newCap)
    }

    fun processStereoFloats(
        input: FloatArray,
        sampleCount: Int,
        sampleRateHz: Int,
        speed: Float,
        pitchLock: Boolean,
        pitchScale: Float = 1.0f
    ): FloatArray {
        val frames = sampleCount / 2
        if (frames <= 0) return FloatArray(0)
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitchScale = pitchScale.coerceIn(0.5f, 2.0f)

        val pitchScaleChanged = lastPitchScale != null && abs(lastPitchScale!! - safePitchScale) > 0.0005f
        val pitchLockChanged = lastPitchLock != null && lastPitchLock != pitchLock
        if (pitchLockChanged || pitchScaleChanged) {
            reset()
            armTransitionFade(sampleRateHz)
        }
        lastPitchLock = pitchLock
        lastPitchScale = safePitchScale

        val speedIdentity = abs(safeSpeed - 1.0f) <= 0.0005f
        val pitchIdentity = abs(safePitchScale - 1.0f) <= 0.0005f

        // Exact 1:1 passthrough when neither speed nor pitch tuning is altered
        if (speedIdentity && pitchIdentity) {
            reset()
            val out = input.copyOf(frames * 2)
            applyTransitionFadeIfNeeded(out)
            return out
        }

        val out = when {
            pitchIdentity -> {
                if (pitchLock) {
                    processWsolaPitchLocked(input, frames, sampleRateHz, safeSpeed)
                } else {
                    processVarispeedCubic(input, frames, safeSpeed)
                }
            }
            else -> {
                // Independent pitch tuning (e.g. A432Hz = 432/440) composed with speed/pitchLock:
                // Step 1: Cubic Hermite resampling sets exact target pitch ratio (shifts frequency cleanly)
                // Step 2: WSOLA time-scales back to exact requested playback tempo (preserves duration & LRC timing)
                val targetPitchFactor = ((if (pitchLock) 1.0f else safeSpeed) * safePitchScale).coerceIn(0.4f, 2.5f)
                val wsolaTempoFactor = (safeSpeed / targetPitchFactor).coerceIn(0.4f, 2.5f)
                val pitched = processVarispeedCubic(input, frames, targetPitchFactor)
                if (pitched.size < 2) {
                    FloatArray(0)
                } else if (abs(wsolaTempoFactor - 1.0f) <= 0.0002f) {
                    pitched
                } else {
                    processWsolaPitchLocked(pitched, pitched.size / 2, sampleRateHz, wsolaTempoFactor)
                }
            }
        }
        applyTransitionFadeIfNeeded(out)
        return out
    }

    fun flush(
        sampleRateHz: Int,
        speed: Float,
        pitchLock: Boolean,
        pitchScale: Float = 1.0f
    ): FloatArray {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitchScale = pitchScale.coerceIn(0.5f, 2.0f)
        val speedIdentity = abs(safeSpeed - 1.0f) <= 0.0005f
        val pitchIdentity = abs(safePitchScale - 1.0f) <= 0.0005f
        if (speedIdentity && pitchIdentity) {
            reset()
            return FloatArray(0)
        }
        val out = if (pitchIdentity) {
            if (pitchLock) {
                flushWsolaTail(sampleRateHz, safeSpeed)
            } else {
                flushVarispeed(safeSpeed)
            }
        } else {
            val targetPitchFactor = ((if (pitchLock) 1.0f else safeSpeed) * safePitchScale).coerceIn(0.4f, 2.5f)
            val wsolaTempoFactor = (safeSpeed / targetPitchFactor).coerceIn(0.4f, 2.5f)
            val varTail = flushVarispeed(targetPitchFactor)
            if (abs(wsolaTempoFactor - 1.0f) <= 0.0002f) {
                varTail
            } else {
                val postVar = if (varTail.size >= 2) {
                    processWsolaPitchLocked(varTail, varTail.size / 2, sampleRateHz, wsolaTempoFactor)
                } else {
                    FloatArray(0)
                }
                val finalWsola = flushWsolaTail(sampleRateHz, wsolaTempoFactor)
                when {
                    postVar.isNotEmpty() && finalWsola.isNotEmpty() -> postVar + finalWsola
                    postVar.isNotEmpty() -> postVar
                    else -> finalWsola
                }
            }
        }
        reset()
        transitionFadeTotal = 0
        transitionFadeDone = 0
        return out
    }

    private fun flushWsolaTail(sampleRateHz: Int, speed: Float): FloatArray {
        val winFrames = ensureWindow(sampleRateHz)
        val hopSyn = winFrames / 2
        val idealHop = hopSyn.toDouble() * speed.toDouble()
        if (!olaValid) {
            if (inFrames <= 0) return FloatArray(0)
            val count = (inFrames / speed.toDouble()).toInt().coerceIn(1, inFrames)
            val arr = FloatArray(count * 2)
            for (i in 0 until count) {
                val src = (i.toDouble() * speed.toDouble()).toInt().coerceIn(0, inFrames - 1)
                val fade = 1.0f - (i.toFloat() / count.toFloat())
                arr[i * 2] = (leftIn[src] * fade).coerceIn(-1.0f, 1.0f)
                arr[i * 2 + 1] = (rightIn[src] * fade).coerceIn(-1.0f, 1.0f)
            }
            return arr
        }

        val tolerance = (winFrames / 4).coerceIn(16, 1024)
        val outChunks = ArrayList<Float>(hopSyn * 4)

        while (inFrames >= hopSyn) {
            val nominalStart = tolerance.coerceAtMost((inFrames - hopSyn).coerceAtLeast(0))
            val searchTol = tolerance.coerceAtMost(minOf(nominalStart, (inFrames - hopSyn - nominalStart).coerceAtLeast(0)))
            val bestOffset = if (searchTol >= 8) {
                findBestCorrelationOffset(
                    center = nominalStart,
                    tolerance = searchTol,
                    overlapLen = hopSyn
                )
            } else 0
            val startIdx = (nominalStart + bestOffset).coerceIn(0, (inFrames - hopSyn).coerceAtLeast(0))

            for (i in 0 until hopSyn) {
                val wIn = hannWindow[i]
                val sL = olaL[i] + leftIn[startIdx + i] * wIn
                val sR = olaR[i] + rightIn[startIdx + i] * wIn
                outChunks.add(sL.coerceIn(-1.0f, 1.0f))
                outChunks.add(sR.coerceIn(-1.0f, 1.0f))
            }
            for (i in 0 until hopSyn) {
                val wOut = hannWindow[hopSyn + i]
                val srcIdx = startIdx + hopSyn + i
                olaL[i] = if (srcIdx < inFrames) leftIn[srcIdx] * wOut else 0f
                olaR[i] = if (srcIdx < inFrames) rightIn[srcIdx] * wOut else 0f
            }

            val total = idealHop + hopFracError
            val quantized = floor(total + 0.5).toInt().coerceAtLeast(16)
            hopFracError = total - quantized.toDouble()
            shiftInputLeft(quantized.coerceAtMost(inFrames))
        }

        val tailFrames = ((inFrames / speed.toDouble()).toInt()).coerceIn(64, hopSyn)
        for (i in 0 until tailFrames) {
            val wIn = hannWindow[i]
            val remL = if (i < inFrames) leftIn[i] * wIn else 0f
            val remR = if (i < inFrames) rightIn[i] * wIn else 0f
            val fade = 1.0f - (i.toFloat() / tailFrames.toFloat())
            outChunks.add(((olaL[i] + remL) * fade).coerceIn(-1.0f, 1.0f))
            outChunks.add(((olaR[i] + remR) * fade).coerceIn(-1.0f, 1.0f))
        }

        return FloatArray(outChunks.size) { idx -> outChunks[idx] }
    }

    private fun processWsolaPitchLocked(
        input: FloatArray,
        frames: Int,
        sampleRateHz: Int,
        speed: Float
    ): FloatArray {
        val winFrames = ensureWindow(sampleRateHz)
        val hopSyn = winFrames / 2
        val idealHop = hopSyn.toDouble() * speed.toDouble()
        val tolerance = (winFrames / 4).coerceIn(16, 1024)

        ensureInCapacity(inFrames + frames)
        for (i in 0 until frames) {
            leftIn[inFrames + i] = input[i * 2]
            rightIn[inFrames + i] = input[i * 2 + 1]
        }
        inFrames += frames

        val outChunks = ArrayList<Float>(
            (((frames / speed).toInt() + hopSyn * 2) * 2).coerceAtLeast(hopSyn * 2)
        )

        fun nextAnalysisHop(): Int {
            val total = idealHop + hopFracError
            val quantized = floor(total + 0.5).toInt().coerceAtLeast(16)
            hopFracError = total - quantized.toDouble()
            return quantized
        }

        if (!olaValid) {
            if (inFrames < winFrames) {
                return FloatArray(0)
            }
            for (i in 0 until winFrames) {
                val w = hannWindow[i]
                olaL[i] = leftIn[i] * w
                olaR[i] = rightIn[i] * w
            }
            olaValid = true
            for (i in 0 until hopSyn) {
                outChunks.add(leftIn[i].coerceIn(-1.0f, 1.0f))
                outChunks.add(rightIn[i].coerceIn(-1.0f, 1.0f))
            }
            for (i in 0 until hopSyn) {
                val w = hannWindow[hopSyn + i]
                olaL[i] = leftIn[hopSyn + i] * w
                olaR[i] = rightIn[hopSyn + i] * w
            }
            val consume = nextAnalysisHop().coerceAtMost(inFrames)
            shiftInputLeft(consume)
        }

        while (inFrames >= tolerance * 2 + winFrames) {
            val nominalStart = tolerance
            val bestOffset = findBestCorrelationOffset(
                center = nominalStart,
                tolerance = tolerance,
                overlapLen = hopSyn
            )
            val startIdx = nominalStart + bestOffset

            for (i in 0 until hopSyn) {
                val wIn = hannWindow[i]
                val sL = olaL[i] + leftIn[startIdx + i] * wIn
                val sR = olaR[i] + rightIn[startIdx + i] * wIn
                outChunks.add(sL.coerceIn(-1.0f, 1.0f))
                outChunks.add(sR.coerceIn(-1.0f, 1.0f))
            }
            for (i in 0 until hopSyn) {
                val wOut = hannWindow[hopSyn + i]
                olaL[i] = leftIn[startIdx + hopSyn + i] * wOut
                olaR[i] = rightIn[startIdx + hopSyn + i] * wOut
            }
            val hop = nextAnalysisHop()
            shiftInputLeft(hop)
        }

        val out = FloatArray(outChunks.size)
        for (i in outChunks.indices) {
            out[i] = outChunks[i]
        }
        return out
    }

    private fun findBestCorrelationOffset(
        center: Int,
        tolerance: Int,
        overlapLen: Int
    ): Int {
        var bestOffset = 0
        var bestScore = Double.NEGATIVE_INFINITY
        val step = if (tolerance > 96) 2 else 1
        val corrLen = overlapLen.coerceAtMost(256)
        val stride = (overlapLen / corrLen).coerceAtLeast(1)

        var offset = -tolerance
        while (offset <= tolerance) {
            val cand = center + offset
            var dot = 0.0
            var energy = 1e-9
            var k = 0
            while (k < overlapLen) {
                val refL = olaL[k].toDouble()
                val refR = olaR[k].toDouble()
                val cL = leftIn[cand + k].toDouble()
                val cR = rightIn[cand + k].toDouble()
                dot += refL * cL + refR * cR
                energy += cL * cL + cR * cR
                k += stride
            }
            val score = dot / kotlin.math.sqrt(energy)
            if (score > bestScore) {
                bestScore = score
                bestOffset = offset
            }
            offset += step
        }
        return bestOffset
    }

    private fun shiftInputLeft(count: Int) {
        val rem = (inFrames - count).coerceAtLeast(0)
        if (rem > 0 && count > 0) {
            java.lang.System.arraycopy(leftIn, count, leftIn, 0, rem)
            java.lang.System.arraycopy(rightIn, count, rightIn, 0, rem)
        }
        inFrames = rem
    }

    private fun processVarispeedCubic(
        input: FloatArray,
        frames: Int,
        speed: Float
    ): FloatArray {
        val total = varTailFrames + frames
        ensureVarInCapacity(total)
        for (i in 0 until varTailFrames) {
            varInL[i] = varTailL[i]
            varInR[i] = varTailR[i]
        }
        for (i in 0 until frames) {
            varInL[varTailFrames + i] = input[i * 2]
            varInR[varTailFrames + i] = input[i * 2 + 1]
        }

        val limit = (total - 3).toDouble()
        if (limit <= varispeedPos + 1.0) {
            ensureVarTailCap(total)
            for (i in 0 until total) {
                varTailL[i] = varInL[i]
                varTailR[i] = varInR[i]
            }
            varTailFrames = total
            return FloatArray(0)
        }

        val step = speed.toDouble()
        val estOut = (((limit - varispeedPos) / step).toInt() + 8).coerceAtLeast(16)
        var out = FloatArray(estOut * 2)
        var outIdx = 0
        var pos = varispeedPos

        while (pos < limit) {
            val i1 = floor(pos).toInt().coerceAtLeast(1)
            val t = (pos - i1).toFloat()
            val sL = cubicHermite(
                varInL[i1 - 1], varInL[i1], varInL[i1 + 1], varInL[i1 + 2], t
            )
            val sR = cubicHermite(
                varInR[i1 - 1], varInR[i1], varInR[i1 + 1], varInR[i1 + 2], t
            )
            if (outIdx + 1 >= out.size) {
                out = out.copyOf(out.size * 2)
            }
            out[outIdx++] = sL.coerceIn(-1.0f, 1.0f)
            out[outIdx++] = sR.coerceIn(-1.0f, 1.0f)
            pos += step
        }

        val baseConsume = (floor(pos).toInt() - 1).coerceAtLeast(0)
        val newTail = (total - baseConsume).coerceAtLeast(0)
        ensureVarTailCap(newTail)
        for (i in 0 until newTail) {
            varTailL[i] = varInL[baseConsume + i]
            varTailR[i] = varInR[baseConsume + i]
        }
        varTailFrames = newTail
        varispeedPos = pos - baseConsume.toDouble()
        return if (outIdx == out.size) out else out.copyOf(outIdx)
    }

    private fun flushVarispeed(speed: Float): FloatArray {
        if (varTailFrames < 2) return FloatArray(0)
        val step = speed.toDouble()
        var out = FloatArray((((varTailFrames / step).toInt() + 8).coerceAtLeast(8)) * 2)
        var outIdx = 0
        var pos = varispeedPos
        while (pos < (varTailFrames - 1).toDouble()) {
            val i0 = floor(pos).toInt().coerceIn(0, varTailFrames - 2)
            val frac = (pos - i0).toFloat()
            val sL = varTailL[i0] + (varTailL[i0 + 1] - varTailL[i0]) * frac
            val sR = varTailR[i0] + (varTailR[i0 + 1] - varTailR[i0]) * frac
            if (outIdx + 1 >= out.size) {
                out = out.copyOf(out.size * 2)
            }
            out[outIdx++] = sL.coerceIn(-1.0f, 1.0f)
            out[outIdx++] = sR.coerceIn(-1.0f, 1.0f)
            pos += step
        }
        return if (outIdx == out.size) out else out.copyOf(outIdx)
    }

    private fun ensureVarTailCap(needed: Int) {
        if (varTailL.size >= needed) return
        val cap = maxOf(needed * 2, 4096)
        varTailL = FloatArray(cap)
        varTailR = FloatArray(cap)
    }

    private fun cubicHermite(y0: Float, y1: Float, y2: Float, y3: Float, t: Float): Float {
        val a0 = -0.5f * y0 + 1.5f * y1 - 1.5f * y2 + 0.5f * y3
        val a1 = y0 - 2.5f * y1 + 2.0f * y2 - 0.5f * y3
        val a2 = -0.5f * y0 + 0.5f * y2
        val a3 = y1
        return ((a0 * t + a1) * t + a2) * t + a3
    }

    companion object {
        private const val DEFAULT_WINDOW_FRAMES = 2048
        const val AURIS_SOUND_A432_PITCH_RATIO = 432.0f / 440.0f
    }
}
