package com.example.audio.dsp

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Utilities for maintaining sequentially ordered, non-overlapping Parametric EQ bands.
 */
object PeqBandUtils {

    /**
     * Inserts a new Peaking band inside the largest logarithmic frequency gap between 20 Hz and 22,500 Hz,
     * sorts all bands ascending by frequency, re-assigns sequential bandIndex values (0..n-1),
     * and returns the sorted list paired with the index of the newly inserted band.
     */
    fun insertBandInLargestGap(
        existing: List<PeqBand>,
        maxBands: Int = 12
    ): Pair<List<PeqBand>, Int> {
        if (existing.size >= maxBands) {
            val sorted = reindexSorted(existing)
            return sorted to (sorted.lastIndex.coerceAtLeast(0))
        }

        val sortedFreqs = existing
            .map { it.freqHz.toDouble().coerceIn(20.0, 22500.0) }
            .sorted()

        // Build candidate boundary intervals across [20 Hz .. 22,500 Hz]
        val points = buildList {
            add(20.0)
            addAll(sortedFreqs)
            add(22500.0)
        }

        var bestMidFreq = 1000.0
        var bestScore = -1.0
        for (i in 0 until points.lastIndex) {
            val fA = points[i]
            val fB = points[i + 1]
            if (fB <= fA * 1.05) continue
            val logGap = ln(fB / fA)
            // Slightly prefer interior audible intervals over extreme 20 Hz / 20 kHz boundary edges if tied
            val isEdge = (i == 0 && existing.isNotEmpty()) || (i == points.lastIndex - 1 && existing.isNotEmpty())
            val score = if (isEdge) logGap * 0.72 else logGap
            if (score > bestScore) {
                bestScore = score
                bestMidFreq = sqrt(fA * fB)
            }
        }

        val candidateFreq = avoidOverlap(
            target = snapMusicalFreq(bestMidFreq.toFloat()),
            existingFreqs = sortedFreqs
        )

        val sentinelTag = -999999
        val newBand = PeqBand(
            bandIndex = sentinelTag,
            freqHz = candidateFreq,
            gainDb = 0.0f,
            qFactor = 1.41f,
            filterType = PeqFilterType.PEAKING,
            isEnabled = true,
            slopeDbPerOct = 12
        )

        val combinedSorted = (existing + newBand).sortedBy { it.freqHz }
        val insertedIdx = combinedSorted.indexOfFirst { it.bandIndex == sentinelTag }.coerceAtLeast(0)
        val finalBands = combinedSorted.mapIndexed { idx, band ->
            band.copy(bandIndex = idx)
        }
        return finalBands to insertedIdx
    }

    /**
     * Updates a band's frequency, sorts all bands ascending by frequency, re-indexes sequentially,
     * and returns the updated list alongside the edited band's new sorted index.
     */
    fun updateBandAndSortByFrequency(
        bands: List<PeqBand>,
        targetIndex: Int,
        updatedBand: PeqBand
    ): Pair<List<PeqBand>, Int> {
        if (targetIndex !in bands.indices) {
            val sorted = reindexSorted(bands)
            return sorted to 0
        }
        val sentinelTag = -888888
        val tagged = bands.mapIndexed { idx, band ->
            if (idx == targetIndex) updatedBand.copy(bandIndex = sentinelTag)
            else band.copy(bandIndex = idx)
        }.sortedWith(compareBy<PeqBand> { it.freqHz }.thenBy { it.bandIndex })

        val newSelectedIdx = tagged.indexOfFirst { it.bandIndex == sentinelTag }.coerceAtLeast(0)
        val reindexed = tagged.mapIndexed { idx, b -> b.copy(bandIndex = idx) }
        return reindexed to newSelectedIdx
    }

    fun reindexSorted(bands: List<PeqBand>): List<PeqBand> {
        return bands
            .sortedWith(compareBy<PeqBand> { it.freqHz }.thenBy { it.bandIndex })
            .mapIndexed { idx, band -> band.copy(bandIndex = idx) }
    }

    private fun snapMusicalFreq(rawHz: Float): Float {
        val f = rawHz.coerceIn(20f, 22500f)
        return when {
            f < 100f -> f.roundToInt().toFloat()
            f < 1000f -> ((f / 5f).roundToInt() * 5).toFloat()
            f < 5000f -> ((f / 10f).roundToInt() * 10).toFloat()
            else -> ((f / 50f).roundToInt() * 50).toFloat()
        }.coerceIn(20f, 22500f)
    }

    private fun avoidOverlap(target: Float, existingFreqs: List<Double>): Float {
        var candidate = target.toDouble()
        for (attempt in 0 until 6) {
            val tooClose = existingFreqs.any { abs(it - candidate) / candidate.coerceAtLeast(20.0) < 0.04 }
            if (!tooClose) break
            candidate = (candidate * 1.07).coerceIn(20.0, 22200.0)
        }
        return candidate.roundToInt().toFloat().coerceIn(20f, 22500f)
    }
}
