package com.example.audio.dsp

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Stereo 32-bit float WSOLA (Waveform Similarity Overlap-Add) time-stretcher & varispeed engine.
 * - Preserves pitch when [pitchLock] is true across [0.5x .. 2.0x] on any audio backend
 *   (AAudio MMAP Exclusive, AAudio Shared, AudioTrack, Bluetooth, USB DAC).
 * - Uses smooth cubic Hermite resampling when [pitchLock] is false (tape / varispeed mode).
 */
class WsolaTimeStretcher {

    private var leftIn = FloatArray(32768)
    private var rightIn = FloatArray(32768)
    private var inFrames = 0

    // Persistent synthesis tail (last half-frame ready for overlap-add with next window)
    private var olaL = FloatArray(DEFAULT_WINDOW_FRAMES)
    private var olaR = FloatArray(DEFAULT_WINDOW_FRAMES)
    private var olaValid = false

    // Varispeed state when pitchLock == false
    private var varispeedPos = 0.0
    private var varTailL = FloatArray(4096)
    private var varTailR = FloatArray(4096)
    private var varTailFrames = 0

    private var cachedWindowFrames = 0
    private var hannWindow = FloatArray(0)
    private var lastPitchLock: Boolean? = null

    fun reset() {
        inFrames = 0
        olaValid = false
        varispeedPos = 0.0
        varTailFrames = 0
    }

    private fun ensureWindow(sampleRateHz: Int): Int {
        // ~32ms analysis window (even frame count for exact 50% overlap)
        val raw = ((sampleRateHz.coerceIn(8000, 768000) * 32) / 1000).coerceIn(256, 8192)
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

    fun processStereoFloats(
        input: FloatArray,
        sampleCount: Int,
        sampleRateHz: Int,
        speed: Float,
        pitchLock: Boolean
    ): FloatArray {
        val frames = sampleCount / 2
        if (frames <= 0) return FloatArray(0)
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)

        if (lastPitchLock != null && lastPitchLock != pitchLock) {
            reset()
        }
        lastPitchLock = pitchLock

        // Exact 1:1 passthrough when speed == 1.0x
        if (abs(safeSpeed - 1.0f) <= 0.001f) {
            reset()
            return input.copyOf(frames * 2)
        }

        return if (pitchLock) {
            processWsolaPitchLocked(input, frames, sampleRateHz, safeSpeed)
        } else {
            processVarispeedCubic(input, frames, safeSpeed)
        }
    }

    fun flush(
        sampleRateHz: Int,
        speed: Float,
        pitchLock: Boolean
    ): FloatArray {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        if (abs(safeSpeed - 1.0f) <= 0.001f) {
            reset()
            return FloatArray(0)
        }
        val out = if (pitchLock) {
            val winFrames = ensureWindow(sampleRateHz)
            val hopSyn = winFrames / 2
            if (!olaValid || inFrames <= 0) {
                FloatArray(0)
            } else {
                val outFrames = minOf(hopSyn, hopSyn + inFrames)
                val arr = FloatArray(outFrames * 2)
                for (i in 0 until outFrames) {
                    val tailL = if (i < hopSyn) olaL[i] else 0f
                    val tailR = if (i < hopSyn) olaR[i] else 0f
                    val fade = 1.0f - (i.toFloat() / outFrames.toFloat())
                    arr[i * 2] = (tailL * fade).coerceIn(-1.0f, 1.0f)
                    arr[i * 2 + 1] = (tailR * fade).coerceIn(-1.0f, 1.0f)
                }
                arr
            }
        } else {
            flushVarispeed(safeSpeed)
        }
        reset()
        return out
    }

    private fun processWsolaPitchLocked(
        input: FloatArray,
        frames: Int,
        sampleRateHz: Int,
        speed: Float
    ): FloatArray {
        val winFrames = ensureWindow(sampleRateHz)
        val hopSyn = winFrames / 2
        val hopAna = (hopSyn * speed.toDouble()).roundToInt().coerceAtLeast(16)
        val tolerance = (winFrames / 4).coerceIn(16, 512)

        ensureInCapacity(inFrames + frames)
        for (i in 0 until frames) {
            leftIn[inFrames + i] = input[i * 2]
            rightIn[inFrames + i] = input[i * 2 + 1]
        }
        inFrames += frames

        val outChunks = ArrayList<Float>(
            (((frames / speed).toInt() + hopSyn * 2) * 2).coerceAtLeast(hopSyn * 2)
        )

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
            // Emit first half-window warm-up weighted linearly for clean start
            for (i in 0 until hopSyn) {
                outChunks.add(leftIn[i].coerceIn(-1.0f, 1.0f))
                outChunks.add(rightIn[i].coerceIn(-1.0f, 1.0f))
            }
            for (i in 0 until hopSyn) {
                val w = hannWindow[hopSyn + i]
                olaL[i] = leftIn[hopSyn + i] * w
                olaR[i] = rightIn[hopSyn + i] * w
            }
            val consume = hopAna.coerceAtMost(inFrames)
            shiftInputLeft(consume)
        }

        // Process as many full WSOLA windows as available in the buffer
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
            shiftInputLeft(hopAna)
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
        ensureInCapacity(total)
        for (i in 0 until varTailFrames) {
            leftIn[i] = varTailL[i]
            rightIn[i] = varTailR[i]
        }
        for (i in 0 until frames) {
            leftIn[varTailFrames + i] = input[i * 2]
            rightIn[varTailFrames + i] = input[i * 2 + 1]
        }

        val limit = (total - 3).toDouble()
        if (limit <= varispeedPos + 1.0) {
            ensureVarTailCap(total)
            for (i in 0 until total) {
                varTailL[i] = leftIn[i]
                varTailR[i] = rightIn[i]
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
                leftIn[i1 - 1], leftIn[i1], leftIn[i1 + 1], leftIn[i1 + 2], t
            )
            val sR = cubicHermite(
                rightIn[i1 - 1], rightIn[i1], rightIn[i1 + 1], rightIn[i1 + 2], t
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
            varTailL[i] = leftIn[baseConsume + i]
            varTailR[i] = rightIn[baseConsume + i]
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
    }
}
