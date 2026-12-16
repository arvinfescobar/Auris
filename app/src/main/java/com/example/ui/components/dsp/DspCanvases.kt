package com.example.ui.components.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.dsp.AudioAnalysisSnapshot
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DynamicsConfig
import com.example.audio.dsp.DynamicsTelemetry
import com.example.audio.dsp.FirImpulseSummary
import com.example.audio.dsp.HarmonicConfig
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqFilterType
import com.example.audio.dsp.SpatialConfig
import com.example.audio.spatial.SafAmbiOrder
import com.example.audio.spatial.SafSpatialMode
import com.example.audio.spatial.SafSurroundLayout
import com.example.audio.spatial.SafVirtualLayout
import com.example.audio.spatial.SpatialRuntimeState
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.AuroraColors
import com.example.ui.theme.MistySlateColors
import com.example.ui.theme.PlusJakartaSans
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

enum class AnalysisDisplayMode(val label: String) {
    SPECTRUM("FFT"),
    SPECTROGRAM("Spectrogram"),
    OSCILLOSCOPE("Scope"),
    VECTORSCOPE("Vectorscope")
}

private const val MAX_DSP_FREQ_HZ = 22500.0
private const val MIN_DSP_FREQ_HZ = 20.0
private const val DSP_FREQ_RATIO = MAX_DSP_FREQ_HZ / MIN_DSP_FREQ_HZ // 1125.0
private const val MAX_DSP_GAIN_DB = 60f

@Composable
fun PeqResponseCanvas(
    bands: List<PeqBand>,
    selectedBandIndex: Int,
    sampleRateHz: Int,
    isInteractive: Boolean,
    showLiveFftOverlay: Boolean,
    analysisSnapshot: AudioAnalysisSnapshot,
    onSelectBand: (Int) -> Unit,
    onDragBand: (Int, Float, Float) -> Unit,
    isCanvasLocked: Boolean = true,
    onToggleCanvasLock: (() -> Unit)? = null,
    onDragFinished: (() -> Unit)? = null,
    isPeqEnabled: Boolean = true,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val textMeasurer = rememberTextMeasurer()
    var draggedIndex by remember { mutableIntStateOf(-1) }
    val logSpan = remember { log10(DSP_FREQ_RATIO) }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(220.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.pitchBlack)
            .border(1.dp, if (!isCanvasLocked && isInteractive) palette.electricCyan.copy(alpha = 0.45f) else palette.glassBorder, RoundedCornerShape(14.dp))
    ) {
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("peq_response_canvas")
                .pointerInput(bands, isInteractive) {
                    if (!isInteractive) return@pointerInput
                    val leftPad = 34.dp.toPx()
                    val rightPad = 18.dp.toPx()
                    val topPad = 14.dp.toPx()
                    val bottomPad = 20.dp.toPx()
                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                    val midY = topPad + plotH / 2f

                    fun findNearestBand(offset: Offset): Int {
                        var bestIdx = -1
                        var bestDist = Float.MAX_VALUE
                        bands.forEachIndexed { idx, band ->
                            val f = band.freqHz.toDouble().coerceIn(MIN_DSP_FREQ_HZ, MAX_DSP_FREQ_HZ)
                            val bx = leftPad + (((log10(f) - log10(MIN_DSP_FREQ_HZ)) / logSpan).toFloat() * plotW)
                            val nodeDb = when (band.filterType) {
                                PeqFilterType.HIGH_PASS, PeqFilterType.LOW_PASS,
                                PeqFilterType.NOTCH, PeqFilterType.BAND_PASS -> 0f
                                else -> band.gainDb
                            }
                            val by = (midY - (nodeDb / MAX_DSP_GAIN_DB) * (plotH / 2f)).coerceIn(topPad, topPad + plotH)
                            val d = hypot2(offset.x - bx, offset.y - by)
                            if (d < bestDist) {
                                bestDist = d
                                bestIdx = idx
                            }
                        }
                        return if (bestDist <= 42.dp.toPx()) bestIdx else -1
                    }

                    detectTapGestures { pos ->
                        val hit = findNearestBand(pos)
                        if (hit >= 0) onSelectBand(hit)
                    }
                }
                .pointerInput(bands, isInteractive, isCanvasLocked) {
                    if (!isInteractive || isCanvasLocked) return@pointerInput
                    val leftPad = 34.dp.toPx()
                    val rightPad = 18.dp.toPx()
                    val topPad = 14.dp.toPx()
                    val bottomPad = 20.dp.toPx()
                    val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
                    val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
                    val midY = topPad + plotH / 2f

                    fun xToFreq(x: Float): Float {
                        val frac = ((x - leftPad) / plotW).coerceIn(0f, 1f)
                        return (MIN_DSP_FREQ_HZ * 10.0.pow(frac * logSpan)).roundToInt().toFloat().coerceIn(20f, 22500f)
                    }

                    fun yToDb(y: Float): Float {
                        return (((midY - y) / (plotH / 2f)) * MAX_DSP_GAIN_DB).coerceIn(-MAX_DSP_GAIN_DB, MAX_DSP_GAIN_DB)
                    }

                    detectDragGestures(
                        onDragStart = { startOffset ->
                            var bestIdx = -1
                            var bestDist = Float.MAX_VALUE
                            bands.forEachIndexed { idx, band ->
                                val f = band.freqHz.toDouble().coerceIn(MIN_DSP_FREQ_HZ, MAX_DSP_FREQ_HZ)
                                val bx = leftPad + (((log10(f) - log10(MIN_DSP_FREQ_HZ)) / logSpan).toFloat() * plotW)
                                val nodeDb = DspProcessor.evaluateTotalCurveDb(bands, f, sampleRateHz)
                                val by = (midY - (nodeDb / MAX_DSP_GAIN_DB) * (plotH / 2f)).coerceIn(topPad, topPad + plotH)
                                val d = hypot2(startOffset.x - bx, startOffset.y - by)
                                if (d < bestDist) {
                                    bestDist = d
                                    bestIdx = idx
                                }
                            }
                            if (bestIdx >= 0 && bestDist <= 46.dp.toPx()) {
                                draggedIndex = bestIdx
                                onSelectBand(bestIdx)
                            } else {
                                draggedIndex = selectedBandIndex.coerceIn(0, bands.lastIndex.coerceAtLeast(0))
                            }
                        },
                        onDragEnd = {
                            draggedIndex = -1
                            onDragFinished?.invoke()
                        },
                        onDragCancel = {
                            draggedIndex = -1
                            onDragFinished?.invoke()
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            val idx = if (draggedIndex in bands.indices) draggedIndex else selectedBandIndex
                            if (idx in bands.indices) {
                                onDragBand(idx, xToFreq(change.position.x), yToDb(change.position.y))
                            }
                        }
                    )
                }
        ) {
            val leftPad = 34.dp.toPx()
            val rightPad = 18.dp.toPx()
            val topPad = 14.dp.toPx()
            val bottomPad = 20.dp.toPx()
            val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
            val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val midY = topPad + plotH / 2f

            fun freqToX(freqHz: Double): Float {
                val f = freqHz.coerceIn(MIN_DSP_FREQ_HZ, MAX_DSP_FREQ_HZ)
                val frac = ((log10(f) - log10(MIN_DSP_FREQ_HZ)) / logSpan).toFloat()
                return leftPad + frac * plotW
            }

            fun dbToY(db: Float): Float {
                return (midY - (db / MAX_DSP_GAIN_DB) * (plotH / 2f)).coerceIn(topPad, topPad + plotH)
            }

            val labelStyle = TextStyle(
                color = palette.textTertiary,
                fontSize = 8.5.sp,
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Medium
            )

            // dB Gridlines (+/-60 dB)
            val dbMarks = listOf(60f to "+60", 30f to "+30", 0f to "0", -30f to "-30", -60f to "-60")
            val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
            dbMarks.forEach { (db, text) ->
                val y = dbToY(db)
                drawLine(
                    color = if (db == 0f) palette.textPrimary.copy(alpha = 0.34f) else palette.textPrimary.copy(alpha = 0.10f),
                    start = Offset(leftPad, y),
                    end = Offset(leftPad + plotW, y),
                    strokeWidth = if (db == 0f) 1.1.dp.toPx() else 0.7.dp.toPx(),
                    pathEffect = if (db == 0f) null else dashedEffect
                )
                val measured = textMeasurer.measure(text, labelStyle)
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset((leftPad - measured.size.width - 4.dp.toPx()).coerceAtLeast(2f), y - measured.size.height / 2f)
                )
            }

            // Log Frequency Gridlines (20 Hz - 22.5 kHz)
            val freqMarks = listOf(
                20.0 to "20", 60.0 to "60", 125.0 to "125", 250.0 to "250",
                500.0 to "500", 1000.0 to "1k", 2000.0 to "2k", 4000.0 to "4k",
                8000.0 to "8k", 16000.0 to "16k", 22500.0 to "22.5k"
            )
            freqMarks.forEach { (freq, text) ->
                val x = freqToX(freq)
                drawLine(
                    color = palette.textPrimary.copy(alpha = 0.09f),
                    start = Offset(x, topPad),
                    end = Offset(x, topPad + plotH),
                    strokeWidth = 0.7.dp.toPx()
                )
                val measured = textMeasurer.measure(text, labelStyle)
                val labelX = (x - measured.size.width / 2f).coerceIn(
                    leftPad - 4.dp.toPx(),
                    (size.width - measured.size.width - 2.dp.toPx()).coerceAtLeast(leftPad)
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(labelX, topPad + plotH + 4.dp.toPx())
                )
            }

            // Optional Live Real FFT Spectrum Overlay (strictly gated by active playback signal)
            if (showLiveFftOverlay && analysisSnapshot.hasActiveSignal && analysisSnapshot.spectrum64.isNotEmpty()) {
                val bins = analysisSnapshot.spectrum64
                val barW = plotW / bins.size
                bins.forEachIndexed { idx, norm ->
                    val barH = (norm.coerceIn(0f, 1f) * plotH * 0.7f)
                    drawRect(
                        color = palette.electricCyan.copy(alpha = 0.14f),
                        topLeft = Offset(leftPad + idx * barW, topPad + plotH - barH),
                        size = Size((barW - 1f).coerceAtLeast(1f), barH)
                    )
                }
            }

            val numPoints = 180

            // Selected individual band response contour evaluated at activeSampleRate
            if (selectedBandIndex in bands.indices) {
                val selBand = bands[selectedBandIndex]
                val bandPath = Path()
                for (i in 0..numPoints) {
                    val frac = i / numPoints.toDouble()
                    val freq = MIN_DSP_FREQ_HZ * 10.0.pow(frac * logSpan)
                    val x = leftPad + (frac.toFloat() * plotW)
                    val bandDb = DspProcessor.evaluateBandResponseDb(selBand, freq, sampleRateHz)
                    val y = dbToY(bandDb)
                    if (i == 0) bandPath.moveTo(x, y) else bandPath.lineTo(x, y)
                }
                drawPath(
                    path = bandPath,
                    color = palette.electricCyan.copy(alpha = 0.35f),
                    style = Stroke(width = 1.4.dp.toPx())
                )
            }

            // Composite Biquad Magnitude Response Curve
            val compositePath = Path()
            val fillPath = Path()
            for (i in 0..numPoints) {
                val frac = i / numPoints.toDouble()
                val freq = MIN_DSP_FREQ_HZ * 10.0.pow(frac * logSpan)
                val x = leftPad + (frac.toFloat() * plotW)
                val totalDb = DspProcessor.evaluateTotalCurveDb(bands, freq, sampleRateHz)
                val y = dbToY(totalDb)
                if (i == 0) {
                    compositePath.moveTo(x, y)
                    fillPath.moveTo(x, midY)
                    fillPath.lineTo(x, y)
                } else {
                    compositePath.lineTo(x, y)
                    fillPath.lineTo(x, y)
                }
                if (i == numPoints) {
                    fillPath.lineTo(x, midY)
                    fillPath.close()
                }
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        palette.electricCyan.copy(alpha = if (isPeqEnabled) 0.22f else 0.06f),
                        Color.Transparent,
                        palette.bitPerfectEmerald.copy(alpha = if (isPeqEnabled) 0.14f else 0.04f)
                    ),
                    startY = topPad,
                    endY = topPad + plotH
                ),
                style = Fill
            )

            val activeCurveColors = if (palette.isDark) AuroraColors else MistySlateColors
            drawPath(
                path = compositePath,
                brush = Brush.horizontalGradient(
                    if (isPeqEnabled) activeCurveColors else activeCurveColors.map { it.copy(alpha = 0.28f) }
                ),
                style = Stroke(width = 2.3.dp.toPx(), cap = StrokeCap.Round)
            )

            // Band Handle Nodes
            val selectedNumStyle = TextStyle(
                color = palette.pitchBlack,
                fontSize = 8.sp,
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Bold
            )
            val defaultNumStyle = TextStyle(
                color = palette.accentOnPrimary,
                fontSize = 8.sp,
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Bold
            )
            bands.forEachIndexed { idx, band ->
                val x = freqToX(band.freqHz.toDouble())
                val totalAtBand = DspProcessor.evaluateTotalCurveDb(bands, band.freqHz.toDouble(), sampleRateHz)
                val y = dbToY(totalAtBand)
                val isSelected = idx == selectedBandIndex
                val nodeRadius = if (isSelected) 7.5.dp.toPx() else 5.5.dp.toPx()
                val fillColor = when {
                    !band.isEnabled -> palette.textDisabled
                    isSelected -> palette.textPrimary
                    else -> palette.electricCyan
                }
                if (isSelected) {
                    drawCircle(color = palette.electricCyan.copy(alpha = 0.28f), radius = 12.dp.toPx(), center = Offset(x, y))
                }
                drawCircle(color = fillColor, radius = nodeRadius, center = Offset(x, y))
                drawCircle(
                    color = if (isSelected) palette.electricCyan else palette.pitchBlack,
                    radius = nodeRadius,
                    center = Offset(x, y),
                    style = Stroke(width = 1.4.dp.toPx())
                )
                val numLayout = textMeasurer.measure(
                    "${idx + 1}",
                    if (isSelected || !band.isEnabled) selectedNumStyle else defaultNumStyle
                )
                drawText(
                    textLayoutResult = numLayout,
                    topLeft = Offset(x - numLayout.size.width / 2f, y - numLayout.size.height / 2f)
                )
            }
        }

        if (!isPeqEnabled) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.tubeAmber.copy(alpha = 0.18f))
                    .border(0.8.dp, palette.tubeAmber.copy(alpha = 0.6f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("peq_bypassed_badge")
            ) {
                Text(
                    text = "PEQ BYPASSED",
                    color = palette.tubeAmber,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        if (onToggleCanvasLock != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { onToggleCanvasLock() }
                    .background(if (isCanvasLocked) palette.elevatedSurface.copy(alpha = 0.88f) else palette.electricCyan.copy(alpha = 0.2f))
                    .border(
                        width = 0.8.dp,
                        color = if (isCanvasLocked) palette.glassBorder else palette.electricCyan,
                        shape = RoundedCornerShape(8.dp)
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("peq_canvas_lock_toggle")
            ) {
                Icon(
                    imageVector = if (isCanvasLocked) Icons.Default.Lock else Icons.Default.LockOpen,
                    contentDescription = if (isCanvasLocked) "Unlock EQ Curve Dragging" else "Lock EQ Curve Dragging",
                    tint = if (isCanvasLocked) palette.textSecondary else palette.electricCyan,
                    modifier = Modifier.size(12.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = if (isCanvasLocked) "LOCKED" else "DRAG ON",
                    color = if (isCanvasLocked) palette.textSecondary else palette.electricCyan,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }
    }
}

@Composable
fun FirResponseAndWaveformCanvas(
    summary: FirImpulseSummary,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val textMeasurer = rememberTextMeasurer()
    val logSpan = remember { log10(DSP_FREQ_RATIO) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(palette.pitchBlack)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = if (summary.isActive) {
                "FIR ${summary.engineMode} (${summary.tapCount} taps • %.1f ms • ${summary.sampleRateHz} Hz)".format(summary.durationMs)
            } else {
                "FIR Convolution Bypassed — Enable FIR or load .wav IR to inspect kernel"
            },
            color = if (summary.isActive) palette.electricCyan else palette.textTertiary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans
        )
        if (summary.isActive || summary.maxVerifiedBuiltInTaps > 0) {
            Text(
                text = "Verified Cap: ${if (summary.maxVerifiedBuiltInTaps > 0) "${summary.maxVerifiedBuiltInTaps} taps" else summary.benchmarkStatus} • ${summary.partitionConfig} • Load ${"%.1f".format(summary.processingLoadPercent)}% • ${"%.2f".format(summary.memoryUsageMb)} MB",
                color = palette.textSecondary,
                fontSize = 9.5.sp,
                fontFamily = PlusJakartaSans
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp)
                .testTag("fir_fft_canvas")
        ) {
            val leftPad = 34.dp.toPx()
            val rightPad = 18.dp.toPx()
            val topPad = 8.dp.toPx()
            val bottomPad = 18.dp.toPx()
            val plotW = (size.width - leftPad - rightPad).coerceAtLeast(1f)
            val plotH = (size.height - topPad - bottomPad).coerceAtLeast(1f)
            val midY = topPad + plotH / 2f

            fun dbToY(db: Float): Float {
                return (midY - (db.coerceIn(-MAX_DSP_GAIN_DB, MAX_DSP_GAIN_DB) / MAX_DSP_GAIN_DB) * (plotH / 2f)).coerceIn(topPad, topPad + plotH)
            }

            fun freqToX(freqHz: Double): Float {
                val f = freqHz.coerceIn(MIN_DSP_FREQ_HZ, MAX_DSP_FREQ_HZ)
                val frac = ((log10(f) - log10(MIN_DSP_FREQ_HZ)) / logSpan).toFloat()
                return leftPad + frac * plotW
            }

            val labelStyle = TextStyle(
                color = palette.textTertiary,
                fontSize = 8.sp,
                fontFamily = PlusJakartaSans,
                fontWeight = FontWeight.Medium
            )
            val dashedEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
            listOf(60f to "+60", 30f to "+30", 0f to "0", -30f to "-30", -60f to "-60").forEach { (db, label) ->
                val y = dbToY(db)
                drawLine(
                    color = if (db == 0f) palette.textPrimary.copy(alpha = 0.34f) else palette.textPrimary.copy(alpha = 0.10f),
                    start = Offset(leftPad, y),
                    end = Offset(leftPad + plotW, y),
                    strokeWidth = if (db == 0f) 1.0.dp.toPx() else 0.7.dp.toPx(),
                    pathEffect = if (db == 0f) null else dashedEffect
                )
                val m = textMeasurer.measure(label, labelStyle)
                drawText(
                    m,
                    topLeft = Offset((leftPad - m.size.width - 4.dp.toPx()).coerceAtLeast(2f), y - m.size.height / 2f)
                )
            }

            val freqMarks = listOf(
                20.0 to "20", 60.0 to "60", 125.0 to "125", 250.0 to "250",
                500.0 to "500", 1000.0 to "1k", 2000.0 to "2k", 4000.0 to "4k",
                8000.0 to "8k", 16000.0 to "16k", 22500.0 to "22.5k"
            )
            freqMarks.forEach { (freq, text) ->
                val x = freqToX(freq)
                drawLine(
                    color = palette.textPrimary.copy(alpha = 0.09f),
                    start = Offset(x, topPad),
                    end = Offset(x, topPad + plotH),
                    strokeWidth = 0.7.dp.toPx()
                )
                val measured = textMeasurer.measure(text, labelStyle)
                val labelX = (x - measured.size.width / 2f).coerceIn(
                    leftPad - 4.dp.toPx(),
                    (size.width - measured.size.width - 2.dp.toPx()).coerceAtLeast(leftPad)
                )
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(labelX, topPad + plotH + 3.dp.toPx())
                )
            }

            val mags = summary.fftMagnitudeDb
            val freqs = summary.fftFreqsHz
            if (mags.isNotEmpty()) {
                val path = Path()
                val hasMatchingFreqs = freqs.size == mags.size
                mags.forEachIndexed { idx, db ->
                    val x = if (hasMatchingFreqs) {
                        freqToX(freqs[idx].toDouble())
                    } else {
                        val frac = idx.toFloat() / (mags.size - 1).coerceAtLeast(1)
                        leftPad + frac * plotW
                    }
                    val y = dbToY(db)
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = palette.bitPerfectEmerald, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
            }
        }

        // Real IR Time-Domain Impulse Waveform Preview
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(palette.secondarySurface)
                .testTag("fir_waveform_canvas")
        ) {
            val midY = size.height / 2f
            drawLine(palette.textPrimary.copy(alpha = 0.16f), Offset(0f, midY), Offset(size.width, midY), strokeWidth = 1f)
            val wave = summary.waveformPreview
            if (wave.isNotEmpty()) {
                val step = size.width / wave.size.coerceAtLeast(1)
                wave.forEachIndexed { idx, amp ->
                    val x = idx * step + step * 0.5f
                    val h = (amp.coerceIn(-1f, 1f) * (size.height * 0.44f))
                    drawLine(
                        color = palette.electricCyan.copy(alpha = 0.85f),
                        start = Offset(x, midY),
                        end = Offset(x, midY - h),
                        strokeWidth = (step * 0.65f).coerceIn(1.2f, 4f)
                    )
                }
            }
        }
    }
}

@Composable
fun DynamicsTransferCanvas(
    config: DynamicsConfig,
    telemetry: DynamicsTelemetry,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val textMeasurer = rememberTextMeasurer()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 210.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.pitchBlack)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(190.dp)
                .testTag("dynamics_transfer_canvas")
        ) {
            val leftPad = 28.dp.toPx()
            val bottomPad = 18.dp.toPx()
            val plotW = (size.width - leftPad - 8.dp.toPx()).coerceAtLeast(1f)
            val plotH = (size.height - bottomPad - 8.dp.toPx()).coerceAtLeast(1f)
            val topPad = 8.dp.toPx()

            fun dbToX(db: Float): Float = leftPad + (((db + 48f) / 48f).coerceIn(0f, 1f) * plotW)
            fun dbToY(db: Float): Float = topPad + plotH - (((db + 48f) / 48f).coerceIn(0f, 1f) * plotH)

            val labelStyle = TextStyle(color = palette.textTertiary, fontSize = 8.sp, fontFamily = PlusJakartaSans)
            val gridColor = palette.textPrimary.copy(alpha = 0.11f)
            listOf(-48f, -36f, -24f, -12f, 0f).forEach { db ->
                val x = dbToX(db)
                val y = dbToY(db)
                drawLine(gridColor, Offset(leftPad, y), Offset(leftPad + plotW, y), 0.7.dp.toPx())
                drawLine(gridColor, Offset(x, topPad), Offset(x, topPad + plotH), 0.7.dp.toPx())
                val m = textMeasurer.measure("${db.toInt()}", labelStyle)
                drawText(m, topLeft = Offset(2f, y - m.size.height / 2f))
            }

            // Unity 1:1 diagonal reference
            drawLine(
                color = palette.textPrimary.copy(alpha = 0.25f),
                start = Offset(dbToX(-48f), dbToY(-48f)),
                end = Offset(dbToX(0f), dbToY(0f)),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
            )

            // Exact Dynamics Transfer Curve
            val path = Path()
            for (i in 0..48) {
                val inDb = -48f + i
                val outDb = DspProcessor.evaluateDynamicsTransferDb(inDb, config)
                val x = dbToX(inDb)
                val y = dbToY(outDb)
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            drawPath(path, color = palette.electricCyan, style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round))

            // Threshold marker
            val tx = dbToX(config.thresholdDb)
            drawLine(
                color = palette.tubeAmber.copy(alpha = 0.65f),
                start = Offset(tx, topPad),
                end = Offset(tx, topPad + plotH),
                strokeWidth = 1.dp.toPx()
            )
        }

        // Real-Time Gain Reduction Bar Meter
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .padding(vertical = 4.dp)
                .widthIn(min = 56.dp, max = 76.dp)
                .height(186.dp)
        ) {
            Text("GR", color = palette.textTertiary, fontSize = 9.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            val grFraction = (telemetry.gainReductionDb / 24f).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(0.55f)
                    .padding(vertical = 4.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(palette.secondarySurface)
                    .border(1.dp, palette.glassBorder, RoundedCornerShape(6.dp))
                    .padding(3.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawRect(
                        color = palette.tubeAmber,
                        topLeft = Offset.Zero,
                        size = Size(size.width, size.height * grFraction)
                    )
                }
            }
            Text(
                text = "-%.1f dB".format(telemetry.gainReductionDb),
                color = if (telemetry.gainReductionDb > 0.2f) palette.tubeAmber else palette.textSecondary,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@Composable
fun HarmonicTransferCanvas(
    config: HarmonicConfig,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 205.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.pitchBlack)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = if (config.isEnabled) {
                "Transfer Nonlinearity y = f(x) • Drive %.0f%% • Even Harmonics %.0f%%".format(config.drive * 100f, config.evenHarmonicBias * 100f)
            } else {
                "Harmonic Saturation Bypassed (Default: OFF • Linear 1:1 Transfer)"
            },
            color = if (config.isEnabled) palette.tubeAmber else palette.textTertiary,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans
        )
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(155.dp)
                .testTag("harmonic_transfer_canvas")
        ) {
            val midX = size.width / 2f
            val midY = size.height / 2f
            val axisColor = palette.textPrimary.copy(alpha = 0.16f)
            drawLine(axisColor, Offset(0f, midY), Offset(size.width, midY), 0.9.dp.toPx())
            drawLine(axisColor, Offset(midX, 0f), Offset(midX, size.height), 0.9.dp.toPx())

            // Linear unity reference
            drawLine(
                color = palette.textPrimary.copy(alpha = 0.24f),
                start = Offset(0f, size.height),
                end = Offset(size.width, 0f),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 5f), 0f)
            )

            // Actual waveshaper transfer curve
            val path = Path()
            val steps = 80
            for (i in 0..steps) {
                val xIn = -1f + 2f * (i / steps.toFloat())
                val yOut = DspProcessor.evaluateHarmonicTransfer(xIn, config).coerceIn(-1f, 1f)
                val px = (i / steps.toFloat()) * size.width
                val py = midY - yOut * (size.height * 0.45f)
                if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
            }
            drawPath(
                path = path,
                color = if (config.isEnabled) palette.tubeAmber else palette.bitPerfectEmerald,
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AnalysisVisualizersCanvas(
    mode: AnalysisDisplayMode,
    snapshot: AudioAnalysisSnapshot,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 225.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(palette.pitchBlack)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(14.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "${mode.label} • ${snapshot.sampleRateHz} Hz",
                color = palette.electricCyan,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans
            )
            Text(
                text = if (snapshot.hasActiveSignal) {
                    "Peak %+.1f dBFS • Corr %+.2f".format(snapshot.truePeakDb, snapshot.phaseCorrelation)
                } else {
                    "Idle • No Active Audio Signal"
                },
                color = if (snapshot.hasActiveSignal) palette.textSecondary else palette.textTertiary,
                fontSize = 10.sp,
                fontFamily = PlusJakartaSans
            )
        }

        if (!snapshot.hasActiveSignal) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 160.dp)
                    .testTag("analysis_idle_notice"),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "Play an audio track to stream real-time FFT, Spectrogram, Scope & Phase telemetry.",
                    color = palette.textTertiary,
                    fontSize = 11.5.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        } else {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .testTag("analysis_visualizer_canvas")
            ) {
                val gridStroke = palette.textPrimary.copy(alpha = 0.14f)
                when (mode) {
                    AnalysisDisplayMode.SPECTRUM -> {
                        val bins = snapshot.spectrum64
                        if (bins.isNotEmpty()) {
                            val barW = size.width / bins.size
                            bins.forEachIndexed { idx, v ->
                                val h = (v.coerceIn(0f, 1f) * size.height)
                                drawRect(
                                    brush = Brush.verticalGradient(listOf(palette.electricCyan, palette.bitPerfectEmerald)),
                                    topLeft = Offset(idx * barW, size.height - h),
                                    size = Size((barW - 1.5f).coerceAtLeast(1f), h)
                                )
                            }
                        }
                    }
                    AnalysisDisplayMode.SPECTROGRAM -> {
                        val history = snapshot.spectrogramHistory
                        if (history.isNotEmpty()) {
                            val rows = history.size
                            val rowH = size.height / rows
                            history.forEachIndexed { rIdx, bins ->
                                val colW = size.width / bins.size.coerceAtLeast(1)
                                bins.forEachIndexed { cIdx, v ->
                                    val c = when {
                                        v > 0.7f -> palette.tubeAmber.copy(alpha = v)
                                        v > 0.35f -> palette.electricCyan.copy(alpha = v)
                                        else -> palette.bitPerfectEmerald.copy(alpha = v * 0.8f)
                                    }
                                    drawRect(
                                        color = c,
                                        topLeft = Offset(cIdx * colW, rIdx * rowH),
                                        size = Size(colW + 0.5f, rowH + 0.5f)
                                    )
                                }
                            }
                        }
                    }
                    AnalysisDisplayMode.OSCILLOSCOPE -> {
                        val midY = size.height / 2f
                        drawLine(gridStroke, Offset(0f, midY), Offset(size.width, midY), 1f)
                        val waveL = snapshot.waveformLeft
                        val waveR = snapshot.waveformRight
                        if (waveL.size > 1) {
                            val pL = Path()
                            val pR = Path()
                            waveL.forEachIndexed { i, v ->
                                val x = (i.toFloat() / (waveL.size - 1)) * size.width
                                val yL = midY - v.coerceIn(-1f, 1f) * (size.height * 0.44f)
                                val yR = midY - (waveR.getOrNull(i) ?: 0f).coerceIn(-1f, 1f) * (size.height * 0.44f)
                                if (i == 0) {
                                    pL.moveTo(x, yL)
                                    pR.moveTo(x, yR)
                                } else {
                                    pL.lineTo(x, yL)
                                    pR.lineTo(x, yR)
                                }
                            }
                            drawPath(pR, color = palette.bitPerfectEmerald.copy(alpha = 0.6f), style = Stroke(width = 1.6.dp.toPx()))
                            drawPath(pL, color = palette.electricCyan, style = Stroke(width = 2.dp.toPx()))
                        }
                    }
                    AnalysisDisplayMode.VECTORSCOPE -> {
                        val cx = size.width / 2f
                        val cy = size.height / 2f
                        val radius = minOf(cx, cy) * 0.92f
                        drawCircle(gridStroke, radius = radius, center = Offset(cx, cy), style = Stroke(1f))
                        drawLine(gridStroke, Offset(cx - radius, cy), Offset(cx + radius, cy), 1f)
                        drawLine(gridStroke, Offset(cx, cy - radius), Offset(cx, cy + radius), 1f)
                        val waveL = snapshot.waveformLeft
                        val waveR = snapshot.waveformRight
                        for (i in waveL.indices) {
                            val l = waveL[i].coerceIn(-1f, 1f)
                            val r = (waveR.getOrNull(i) ?: l).coerceIn(-1f, 1f)
                            val mid = (l + r) * 0.5f
                            val side = (l - r) * 0.5f
                            val px = cx + side * radius
                            val py = cy - mid * radius
                            drawCircle(palette.electricCyan.copy(alpha = 0.78f), radius = 2.2.dp.toPx(), center = Offset(px, py))
                        }
                    }
                }
            }
        }

        // Phase Correlation Meter (-1 .. +1)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("-1", color = palette.textTertiary, fontSize = 9.sp, fontFamily = PlusJakartaSans)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(palette.secondarySurface)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val mid = size.width / 2f
                    val corr = snapshot.phaseCorrelation.coerceIn(-1f, 1f)
                    val endX = mid + corr * mid
                    val barColor = if (corr >= 0f) palette.bitPerfectEmerald else palette.errorRed
                    drawLine(
                        color = barColor,
                        start = Offset(mid, size.height / 2f),
                        end = Offset(endX, size.height / 2f),
                        strokeWidth = size.height
                    )
                }
            }
            Text("+1", color = palette.textTertiary, fontSize = 9.sp, fontFamily = PlusJakartaSans)
        }
    }
}

private fun hypot2(dx: Float, dy: Float): Float = sqrt(dx * dx + dy * dy)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpatialSoundfieldCanvas(
    spatialConfig: SpatialConfig,
    spatialRuntimeState: SpatialRuntimeState,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val saf = spatialConfig.safConfig
    val activeMode = SafSpatialMode.fromCode(saf.modeCode)
    val telemetry = spatialRuntimeState.telemetry
    val sofaStatus = spatialRuntimeState.sofaStatus
    val head = spatialRuntimeState.headOrientation

    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 258.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(palette.pitchBlack)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(16.dp))
            .padding(12.dp)
            .testTag("spatial_soundfield_canvas"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = if (spatialConfig.safEnabled) {
                    "SAF SPATIAL ENGINE • ${activeMode.label.uppercase()}"
                } else {
                    "SPATIAL SOUNDFIELD • BYPASSED"
                },
                color = if (spatialConfig.safEnabled) palette.electricCyan else palette.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 0.8.sp
            )
            val sofaBadge = when {
                sofaStatus.isCustomLoaded && sofaStatus.isValid ->
                    "SOFA: ${spatialRuntimeState.activeSofaName.take(18).ifBlank { "Custom HRTF" }}"
                else -> "HRTF: Built-in KEMAR"
            }
            Text(
                text = sofaBadge,
                color = if (sofaStatus.isCustomLoaded && sofaStatus.isValid) palette.bitPerfectEmerald else palette.textTertiary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans
            )
        }

        Box(modifier = Modifier.fillMaxWidth().height(186.dp)) {
            val measurer = rememberTextMeasurer()
            Canvas(modifier = Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val r = minOf(cx, cy) * 0.86f
                val ringColor = palette.textPrimary.copy(alpha = 0.14f)

                // Concentric distance rings (1.0m, 2.0m, 4.0m)
                listOf(0.35f, 0.68f, 1.0f).forEach { frac ->
                    drawCircle(
                        color = ringColor,
                        radius = r * frac,
                        center = Offset(cx, cy),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
                // Crosshair axes (0/180 front-back and +/-90 lateral)
                drawLine(ringColor, Offset(cx - r, cy), Offset(cx + r, cy), 1.dp.toPx())
                drawLine(ringColor, Offset(cx, cy - r), Offset(cx, cy + r), 1.dp.toPx())

                val labelStyle = TextStyle(
                    color = palette.textTertiary,
                    fontSize = 9.sp,
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.SemiBold
                )
                drawText(measurer, "0°", topLeft = Offset(cx - 8f, cy - r - 14.dp.toPx()), style = labelStyle)
                drawText(measurer, "-90°", topLeft = Offset(cx - r - 24.dp.toPx(), cy - 6.dp.toPx()), style = labelStyle)
                drawText(measurer, "+90°", topLeft = Offset(cx + r + 4.dp.toPx(), cy - 6.dp.toPx()), style = labelStyle)

                fun polarToCanvas(azimuthDeg: Float, normRadius: Float, elevDeg: Float = 0f): Offset {
                    val rad = (azimuthDeg - 90.0) * PI / 180.0
                    val elevShrink = (1.0 - (kotlin.math.abs(elevDeg) / 140.0)).coerceIn(0.35, 1.0)
                    val rr = r * normRadius.coerceIn(0.15f, 1.0f) * elevShrink.toFloat()
                    return Offset(
                        x = cx + (cos(rad) * rr).toFloat(),
                        y = cy + (sin(rad) * rr).toFloat()
                    )
                }

                // Draw active nodes depending on SAF mode
                val nodeColor = if (spatialConfig.safEnabled) palette.electricCyan else palette.textTertiary
                val secondaryNodeColor = if (spatialConfig.safEnabled) palette.bitPerfectEmerald else palette.textTertiary

                val normDist = ((saf.sourceDistanceMeters - 0.3f) / 7.7f).coerceIn(0.25f, 0.95f)
                when (activeMode) {
                    SafSpatialMode.BINAURAL_3D -> {
                        val spreadHalf = 30f * saf.stereoSpread.coerceIn(0f, 2f)
                        val lPos = polarToCanvas(saf.azimuthOffsetDeg - spreadHalf, normDist, saf.elevationOffsetDeg)
                        val rPos = polarToCanvas(saf.azimuthOffsetDeg + spreadHalf, normDist, saf.elevationOffsetDeg)
                        drawLine(nodeColor.copy(alpha = 0.45f), Offset(cx, cy), lPos, 1.5.dp.toPx())
                        drawLine(secondaryNodeColor.copy(alpha = 0.45f), Offset(cx, cy), rPos, 1.5.dp.toPx())
                        drawCircle(nodeColor, radius = 6.dp.toPx(), center = lPos)
                        drawCircle(secondaryNodeColor, radius = 6.dp.toPx(), center = rPos)
                    }
                    SafSpatialMode.VIRTUAL_SPEAKER -> {
                        val ang = saf.speakerAngleDeg * saf.speakerSeparation
                        val angles = if (saf.virtualLayoutCode == SafVirtualLayout.QUAD_4_0.code) {
                            listOf(-ang, ang, -110f, 110f)
                        } else {
                            listOf(-ang, ang)
                        }
                        angles.forEachIndexed { idx, deg ->
                            val pt = polarToCanvas(deg, 0.78f)
                            val col = if (idx % 2 == 0) nodeColor else secondaryNodeColor
                            drawLine(col.copy(alpha = 0.35f), Offset(cx, cy), pt, 1.4.dp.toPx())
                            drawCircle(col, radius = 6.dp.toPx(), center = pt)
                        }
                    }
                    SafSpatialMode.SURROUND -> {
                        val speakers = if (saf.surroundLayoutCode == SafSurroundLayout.SURROUND_7_1.code) {
                            listOf(-30f, 30f, 0f, -90f, 90f, -135f, 135f)
                        } else {
                            listOf(-30f, 30f, 0f, -110f, 110f)
                        }
                        speakers.forEach { deg ->
                            val pt = polarToCanvas(deg, 0.85f)
                            drawLine(nodeColor.copy(alpha = 0.3f), Offset(cx, cy), pt, 1.2.dp.toPx())
                            drawCircle(nodeColor, radius = 5.dp.toPx(), center = pt)
                        }
                    }
                    SafSpatialMode.AMBISONICS -> {
                        val ringCount = when (SafAmbiOrder.fromOrder(saf.ambisonicsOrder)) {
                            SafAmbiOrder.FIRST_ORDER -> 6
                            SafAmbiOrder.SECOND_ORDER -> 10
                            SafAmbiOrder.THIRD_ORDER -> 14
                        }
                        for (k in 0 until ringCount) {
                            val az = (k * (360f / ringCount)) + saf.sceneYawDeg
                            val pt = polarToCanvas(az, 0.80f, saf.scenePitchDeg)
                            drawCircle(palette.electricCyan.copy(alpha = 0.75f), radius = 4.dp.toPx(), center = pt)
                        }
                    }
                    SafSpatialMode.ROOM_ACOUSTICS -> {
                        val boxHalf = r * (0.45f + saf.roomSize.coerceIn(0f, 1f) * 0.48f)
                        drawRect(
                            color = palette.tubeAmber.copy(alpha = 0.4f),
                            topLeft = Offset(cx - boxHalf, cy - boxHalf),
                            size = Size(boxHalf * 2f, boxHalf * 2f),
                            style = Stroke(width = 1.6.dp.toPx())
                        )
                        val lPos = polarToCanvas(-30f, 0.55f)
                        val rPos = polarToCanvas(30f, 0.55f)
                        drawCircle(nodeColor, radius = 5.5.dp.toPx(), center = lPos)
                        drawCircle(secondaryNodeColor, radius = 5.5.dp.toPx(), center = rPos)
                    }
                    SafSpatialMode.HEAD_TRACKING -> {
                        val lPos = polarToCanvas(saf.azimuthOffsetDeg - 30f, normDist)
                        val rPos = polarToCanvas(saf.azimuthOffsetDeg + 30f, normDist)
                        drawCircle(nodeColor, radius = 6.dp.toPx(), center = lPos)
                        drawCircle(secondaryNodeColor, radius = 6.dp.toPx(), center = rPos)
                    }
                    SafSpatialMode.SOFA -> {
                        val lPos = polarToCanvas(-30f, 0.72f)
                        val rPos = polarToCanvas(30f, 0.72f)
                        drawLine(nodeColor.copy(alpha = 0.55f), Offset(cx, cy), lPos, 1.8.dp.toPx())
                        drawLine(secondaryNodeColor.copy(alpha = 0.55f), Offset(cx, cy), rPos, 1.8.dp.toPx())
                        drawCircle(nodeColor, radius = 6.5.dp.toPx(), center = lPos)
                        drawCircle(secondaryNodeColor, radius = 6.5.dp.toPx(), center = rPos)
                    }
                }

                // Listener head orientation wedge (driven by real gyroscope when active, locked in SOFA standalone mode)
                val headYaw = if (activeMode != SafSpatialMode.SOFA && saf.headTrackingEnabled && spatialRuntimeState.isTrackingActive) head.yawDeg else 0f
                val headNose = polarToCanvas(headYaw, 0.24f)
                drawCircle(palette.elevatedSurface, radius = 10.dp.toPx(), center = Offset(cx, cy))
                drawCircle(
                    color = if (activeMode != SafSpatialMode.SOFA && saf.headTrackingEnabled && spatialRuntimeState.isTrackingActive) palette.tubeAmber else palette.textPrimary,
                    radius = 10.dp.toPx(),
                    center = Offset(cx, cy),
                    style = Stroke(width = 1.8.dp.toPx())
                )
                drawLine(
                    color = if (activeMode != SafSpatialMode.SOFA && saf.headTrackingEnabled && spatialRuntimeState.isTrackingActive) palette.tubeAmber else palette.electricCyan,
                    start = Offset(cx, cy),
                    end = headNose,
                    strokeWidth = 2.4.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }

        // Bottom live SAF telemetry readout strip
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val itdText = String.format(java.util.Locale.US, "ITD %.2f ms", telemetry.estimatedMaxItdMs)
            val dirsText = if (telemetry.hrirDirectionCount > 0) {
                "${telemetry.hrirDirectionCount} dirs • ${telemetry.hrirFilterLength} taps"
            } else {
                "SAF ${if (spatialRuntimeState.nativeLoaded) "Ready" else "Unavailable"}"
            }
            val headText = when {
                activeMode == SafSpatialMode.SOFA -> "SOFA Standalone"
                saf.headTrackingEnabled && spatialRuntimeState.isTrackingActive ->
                    String.format(java.util.Locale.US, "Y:%+.0f° P:%+.0f° R:%+.0f°", head.yawDeg, head.pitchDeg, head.rollDeg)
                saf.headTrackingEnabled && !spatialRuntimeState.isSensorAvailable ->
                    "No Gyroscope"
                else -> "Head: Center"
            }
            Text("$itdText • $dirsText", color = palette.textSecondary, fontSize = 10.sp, fontFamily = PlusJakartaSans)
            Text(
                text = headText,
                color = if (activeMode != SafSpatialMode.SOFA && saf.headTrackingEnabled && spatialRuntimeState.isTrackingActive) palette.tubeAmber else palette.textTertiary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans
            )
        }
    }
}
