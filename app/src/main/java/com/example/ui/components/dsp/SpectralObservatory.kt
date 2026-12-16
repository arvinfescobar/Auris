package com.example.ui.components.dsp

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.analysis.SpectralConfig
import com.example.audio.analysis.SpectralFreqRange
import com.example.audio.analysis.SpectralObservatoryEngine
import com.example.audio.analysis.SpectralSourcePoint
import com.example.audio.analysis.SpectralStatus
import com.example.audio.analysis.SpectralTelemetryState
import com.example.ui.components.cinencciGlassPanel
import com.example.ui.theme.CinencciColors
import kotlin.math.log10
import kotlin.math.roundToInt

private val RULER_FREQ_MARKS = listOf(
    20.0 to "20",
    30.0 to "30",
    50.0 to "50",
    100.0 to "100",
    200.0 to "200",
    500.0 to "500",
    1000.0 to "1k",
    2000.0 to "2k",
    5000.0 to "5k",
    10000.0 to "10k",
    20000.0 to "20k"
)

private val LUT_LEGEND_BRUSH = Brush.verticalGradient(
    colors = listOf(
        Color(0xFFF4F7FA), // Soft white
        Color(0xFFFFB300), // Amber
        Color(0xFF14E0B5), // Teal
        Color(0xFF00B8D4), // Cyan
        Color(0xFF0B1B3B), // Deep navy
        Color(0xFF06080C)  // Near-black
    )
)

@Composable
fun SpectralObservatoryPanel(
    telemetry: SpectralTelemetryState,
    config: SpectralConfig,
    isFrozen: Boolean,
    isFullscreenMode: Boolean = false,
    copyWaterfallPixels: (IntArray) -> Boolean,
    sampleCursor: (Float, Float) -> SpectralObservatoryEngine.CursorMeasurement,
    onUpdateConfig: ((SpectralConfig) -> SpectralConfig) -> Unit,
    onToggleFreeze: (Boolean) -> Unit,
    onResetPeakHold: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    var showSettingsSheet by remember { mutableStateOf(false) }
    var cursorNormPos by remember { mutableStateOf<Offset?>(null) }

    val bins = telemetry.waterfallWidthCols.coerceAtLeast(64)
    val rows = telemetry.waterfallHeightBins.coerceAtLeast(64)

    // Reusable native Bitmap + ARGB buffer for fast GPU texture upload
    val waterfallRenderBundle = remember(bins, rows) {
        val px = IntArray(bins * rows) { 0xFF06080C.toInt() }
        val bmp = Bitmap.createBitmap(bins, rows, Bitmap.Config.ARGB_8888)
        px to bmp
    }

    val waterfallImage: ImageBitmap = remember(telemetry.waterfallVersion, config.dynamicRangeDb, config.colorIntensity) {
        val (px, bmp) = waterfallRenderBundle
        if (copyWaterfallPixels(px)) {
            bmp.setPixels(px, 0, bins, 0, 0, bins, rows)
        }
        bmp.asImageBitmap()
    }

    if (showSettingsSheet) {
        SpectralObservatorySettingsSheet(
            config = config,
            sampleRateHz = telemetry.sampleRateHz,
            onUpdateConfig = onUpdateConfig,
            onResetPeakHold = onResetPeakHold,
            onDismiss = { showSettingsSheet = false }
        )
    }

    val displaySr = telemetry.sampleRateHz.takeIf { it > 0 } ?: 48000
    val resolvedMaxHz = config.freqRange.resolveMaxHz(displaySr).toDouble()
    val resolvedMinHz = config.freqRange.resolveMinHz(resolvedMaxHz.toFloat()).toDouble()
    val cursorReadout = remember(cursorNormPos, config.cursorEnabled, telemetry.waterfallVersion) {
        if (config.cursorEnabled && cursorNormPos != null) {
            sampleCursor(cursorNormPos!!.x, cursorNormPos!!.y)
        } else null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(14.dp))
            .padding(8.dp)
            .testTag("spectral_observatory_panel"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // 1. Header + Status Pill + Analysis Source Point Tabs
        ObservatoryHeaderAndSourceBar(
            telemetry = telemetry,
            config = config,
            onSelectSource = { src -> onUpdateConfig { it.copy(sourcePoint = src) } }
        )

        // 2. Technical Information Strip
        ObservatoryTelemetryStrip(
            telemetry = telemetry,
            config = config
        )

        // 3. Dominant STFT Spectrogram Waterfall (with shared log X-axis & vertical dBFS color scale)
        if (config.showWaterfall) {
            WaterfallDisplaySection(
                waterfallImage = waterfallImage,
                telemetry = telemetry,
                config = config,
                minFreqHz = resolvedMinHz,
                maxFreqHz = resolvedMaxHz,
                cursorNormPos = if (config.cursorEnabled) cursorNormPos else null,
                cursorReadout = cursorReadout,
                onMoveCursor = { nx, ny -> cursorNormPos = Offset(nx, ny) },
                modifier = if (isFullscreenMode) Modifier.fillMaxWidth().weight(1f)
                else Modifier.fillMaxWidth().height(235.dp)
            )
        }

        // 4. Shared Log Frequency Ruler (aligned 1:1 with waterfall and spectrum plots)
        LogFrequencyRulerBar(
            minFreqHz = resolvedMinHz,
            maxFreqHz = resolvedMaxHz
        )

        // 5. Compact Live Spectrum Analyzer directly beneath spectrogram
        if (config.showSpectrum) {
            CompactSpectrumAnalyzer(
                telemetry = telemetry,
                config = config,
                minFreqHz = resolvedMinHz,
                maxFreqHz = resolvedMaxHz,
                isFullscreenMode = isFullscreenMode,
                cursorNormX = if (config.cursorEnabled) cursorNormPos?.x else null,
                onMoveCursorX = { nx ->
                    val prevY = cursorNormPos?.y ?: 0.95f
                    cursorNormPos = Offset(nx, prevY)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = if (isFullscreenMode) 145.dp else 118.dp)
            )
        }

        // 6. Precision Minimal Toolbar
        ObservatoryToolbar(
            config = config,
            isFrozen = isFrozen,
            isFullscreenMode = isFullscreenMode,
            onToggleWaterfall = { onUpdateConfig { it.copy(showWaterfall = !it.showWaterfall || !it.showSpectrum) } },
            onToggleSpectrum = { onUpdateConfig { it.copy(showSpectrum = !it.showSpectrum || !it.showWaterfall) } },
            onToggleStereo = { onUpdateConfig { it.copy(stereoSplitEnabled = !it.stereoSplitEnabled) } },
            onToggleFreeze = { onToggleFreeze(!isFrozen) },
            onTogglePeakHold = { onUpdateConfig { it.copy(peakHoldEnabled = !it.peakHoldEnabled) } },
            onToggleAveraging = { onUpdateConfig { it.copy(averagingEnabled = !it.averagingEnabled) } },
            onToggleCursor = {
                val next = !config.cursorEnabled
                onUpdateConfig { it.copy(cursorEnabled = next) }
                if (next && cursorNormPos == null) {
                    cursorNormPos = Offset(0.55f, 0.85f)
                }
            },
            onCycleZoom = {
                val entries = SpectralFreqRange.entries
                val next = entries[(config.freqRange.ordinal + 1) % entries.size]
                onUpdateConfig { it.copy(freqRange = next) }
            },
            onOpenSettings = { showSettingsSheet = true },
            onToggleFullscreen = onToggleFullscreen
        )

        // Explicit monitoring-scope transparency note when OUTPUT STREAM is active
        if (config.sourcePoint == SpectralSourcePoint.OUTPUT_STREAM) {
            Text(
                text = SpectralSourcePoint.OUTPUT_STREAM.disclaimer,
                color = palette.textTertiary,
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 13.sp,
                modifier = Modifier.testTag("spectral_output_stream_disclaimer")
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ObservatoryHeaderAndSourceBar(
    telemetry: SpectralTelemetryState,
    config: SpectralConfig,
    onSelectSource: (SpectralSourcePoint) -> Unit
) {
    val palette = CinencciColors
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "SPECTRAL OBSERVATORY",
                color = palette.textPrimary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                letterSpacing = 0.9.sp
            )
            val (badgeColor, badgeBg) = when (telemetry.status) {
                SpectralStatus.LIVE -> palette.bitPerfectEmerald to palette.bitPerfectEmerald.copy(alpha = 0.14f)
                SpectralStatus.FROZEN -> palette.tubeAmber to palette.tubeAmber.copy(alpha = 0.14f)
                SpectralStatus.UNAVAILABLE -> palette.errorRed to palette.errorRed.copy(alpha = 0.14f)
                SpectralStatus.IDLE -> palette.textTertiary to palette.secondarySurface
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(badgeBg)
                    .border(0.7.dp, badgeColor.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
                    .testTag("spectral_status_badge")
            ) {
                Box(
                    modifier = Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(badgeColor)
                )
                Text(
                    text = telemetry.status.label,
                    color = badgeColor,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        // Monitoring Source Pills: PRE-DSP | POST-DSP | OUTPUT STREAM
        Row(
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.horizontalScroll(rememberScrollState())
        ) {
            SpectralSourcePoint.entries.forEach { src ->
                val active = config.sourcePoint == src
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .clickable { onSelectSource(src) }
                        .background(if (active) palette.electricCyan.copy(alpha = 0.16f) else palette.secondarySurface)
                        .border(0.8.dp, if (active) palette.electricCyan else palette.glassBorder, RoundedCornerShape(5.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("spectral_source_${src.name.lowercase()}")
                ) {
                    Text(
                        text = src.shortLabel,
                        color = if (active) palette.electricCyan else palette.textSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }
    }
}

@Composable
private fun ObservatoryTelemetryStrip(
    telemetry: SpectralTelemetryState,
    config: SpectralConfig
) {
    val palette = CinencciColors
    val srLabel = if (telemetry.sampleRateHz > 0) "${telemetry.sampleRateHz} Hz" else "---"
    val bitsLabel = if (telemetry.bitDepth > 0) "${telemetry.bitDepth}-bit" else "UNEXPOSED"
    val dfHz = (telemetry.sampleRateHz.takeIf { it > 0 } ?: 48000).toFloat() / config.sanitizedFftSize.toFloat()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(6.dp))
            .background(palette.secondarySurface)
            .border(0.6.dp, palette.glassBorder, RoundedCornerShape(6.dp))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 5.dp)
            .testTag("spectral_tech_strip"),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        TelemetryItem("FFT", "${config.sanitizedFftSize}")
        TelemetryItem("WIN", config.windowType.label.uppercase())
        TelemetryItem("OVLP", "${config.sanitizedOverlapPercent.roundToInt()}%")
        TelemetryItem("SR", srLabel)
        TelemetryItem("PCM", bitsLabel)
        TelemetryItem("CH", telemetry.channelLabel)
        TelemetryItem("SRC", config.sourcePoint.shortLabel)
        TelemetryItem("Δf", "%.1f Hz".format(dfHz))
    }
}

@Composable
private fun TelemetryItem(key: String, value: String) {
    val palette = CinencciColors
    Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = key,
            color = palette.textTertiary,
            fontSize = 9.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = value,
            color = palette.textPrimary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun WaterfallDisplaySection(
    waterfallImage: ImageBitmap,
    telemetry: SpectralTelemetryState,
    config: SpectralConfig,
    minFreqHz: Double,
    maxFreqHz: Double,
    cursorNormPos: Offset?,
    cursorReadout: SpectralObservatoryEngine.CursorMeasurement?,
    onMoveCursor: (Float, Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val logMin = log10(minFreqHz.coerceAtLeast(10.0))
    val logSpan = (log10(maxFreqHz.coerceAtLeast(minFreqHz + 50.0)) - logMin).coerceAtLeast(0.1)

    // Keep spectrogram plot deep obsidian so STFT bitmap LUT pixels (#06080C floor) blend cleanly
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF06080C))
            .border(0.8.dp, palette.glassBorder, RoundedCornerShape(8.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .padding(start = 28.dp)
                .testTag("spectral_waterfall_canvas")
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(config.cursorEnabled) {
                        if (!config.cursorEnabled) return@pointerInput
                        detectTapGestures { pos ->
                            onMoveCursor(
                                (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            )
                        }
                    }
                    .pointerInput(config.cursorEnabled) {
                        if (!config.cursorEnabled) return@pointerInput
                        detectDragGestures { change, _ ->
                            change.consume()
                            onMoveCursor(
                                (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                                (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            )
                        }
                    }
            ) {
                drawImage(
                    image = waterfallImage,
                    dstOffset = IntOffset.Zero,
                    dstSize = IntSize(size.width.roundToInt().coerceAtLeast(1), size.height.roundToInt().coerceAtLeast(1)),
                    filterQuality = FilterQuality.Low
                )

                // Restrained log frequency grid lines on dark spectrograph
                RULER_FREQ_MARKS.forEach { (freq, _) ->
                    if (freq in minFreqHz..maxFreqHz) {
                        val x = (((log10(freq) - logMin) / logSpan).toFloat() * size.width)
                        drawLine(
                            color = Color(0x1CFFFFFF),
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = 0.7.dp.toPx()
                        )
                    }
                }

                // Subtle horizontal time markers
                for (i in 1..3) {
                    val y = size.height * (i / 4f)
                    drawLine(
                        color = Color(0x14FFFFFF),
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 0.6.dp.toPx()
                    )
                }

                // Precision cyan crosshair cursor
                if (cursorNormPos != null) {
                    val cx = cursorNormPos.x * size.width
                    val cy = cursorNormPos.y * size.height
                    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 4f), 0f)
                    drawLine(
                        color = palette.electricCyan.copy(alpha = 0.85f),
                        start = Offset(cx, 0f),
                        end = Offset(cx, size.height),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dash
                    )
                    drawLine(
                        color = palette.electricCyan.copy(alpha = 0.85f),
                        start = Offset(0f, cy),
                        end = Offset(size.width, cy),
                        strokeWidth = 1.dp.toPx(),
                        pathEffect = dash
                    )
                    drawCircle(color = palette.electricCyan, radius = 3.dp.toPx(), center = Offset(cx, cy))
                }
            }

            // Floating Cursor Readout pill
            if (cursorReadout != null) {
                val freqStr = if (cursorReadout.freqHz >= 1000f) "%.2f kHz".format(cursorReadout.freqHz / 1000f)
                else "${cursorReadout.freqHz.roundToInt()} Hz"
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(palette.elevatedSurface.copy(alpha = 0.9f))
                        .border(0.8.dp, palette.electricCyan.copy(alpha = 0.65f), RoundedCornerShape(5.dp))
                        .padding(horizontal = 7.dp, vertical = 4.dp)
                        .testTag("spectral_cursor_readout")
                ) {
                    Text(
                        text = "$freqStr  |  %.1f dBFS  |  %.1fs  |  %s".format(
                            cursorReadout.amplitudeDb,
                            cursorReadout.timeOffsetSec,
                            cursorReadout.channelLabel
                        ),
                        color = palette.electricCyan,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            if (telemetry.status == SpectralStatus.IDLE || telemetry.status == SpectralStatus.UNAVAILABLE) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .clip(RoundedCornerShape(6.dp))
                        .background(palette.elevatedSurface.copy(alpha = 0.88f))
                        .border(0.6.dp, palette.glassBorder, RoundedCornerShape(6.dp))
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("spectral_idle_or_unavailable_notice")
                ) {
                    Text(
                        text = if (telemetry.status == SpectralStatus.UNAVAILABLE) {
                            "${config.sourcePoint.shortLabel} UNAVAILABLE (STREAM INACTIVE)"
                        } else {
                            "IDLE — PLAY AUDIO TO STREAM REAL-TIME STFT"
                        },
                        color = palette.textSecondary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
        }

        // Right-side vertical dBFS color intensity legend bar (labels fixed light on dark plot background)
        Column(
            modifier = Modifier
                .width(34.dp)
                .fillMaxHeight()
                .padding(vertical = 2.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Text("0", color = Color(0xFFB4BED1), fontSize = 8.sp, fontFamily = FontFamily.Monospace)
            Box(
                modifier = Modifier
                    .width(7.dp)
                    .weight(1f)
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(LUT_LEGEND_BRUSH)
                    .border(0.5.dp, Color(0x33FFFFFF), RoundedCornerShape(3.dp))
            )
            Text(
                text = "-${config.dynamicRangeDb.roundToInt()}",
                color = Color(0xFF8C97AB),
                fontSize = 8.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun LogFrequencyRulerBar(
    minFreqHz: Double,
    maxFreqHz: Double
) {
    val palette = CinencciColors
    val textMeasurer = rememberTextMeasurer()
    val logMin = log10(minFreqHz.coerceAtLeast(10.0))
    val logSpan = (log10(maxFreqHz.coerceAtLeast(minFreqHz + 50.0)) - logMin).coerceAtLeast(0.1)

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(16.dp)
            .padding(start = 32.dp, end = 38.dp)
            .testTag("spectral_freq_ruler")
    ) {
        val style = TextStyle(
            color = palette.textSecondary,
            fontSize = 8.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Medium
        )
        var lastLabelEndPx = -100f
        RULER_FREQ_MARKS.forEach { (freq, text) ->
            if (freq in minFreqHz..maxFreqHz) {
                val x = (((log10(freq) - logMin) / logSpan).toFloat() * size.width)
                drawLine(
                    color = palette.textPrimary.copy(alpha = 0.35f),
                    start = Offset(x, 0f),
                    end = Offset(x, 3.dp.toPx()),
                    strokeWidth = 0.8.dp.toPx()
                )
                val measured = textMeasurer.measure(text, style)
                val drawX = (x - measured.size.width / 2f).coerceIn(0f, (size.width - measured.size.width).coerceAtLeast(0f))
                if (drawX >= lastLabelEndPx + 4.dp.toPx()) {
                    drawText(measured, topLeft = Offset(drawX, 3.dp.toPx()))
                    lastLabelEndPx = drawX + measured.size.width
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CompactSpectrumAnalyzer(
    telemetry: SpectralTelemetryState,
    config: SpectralConfig,
    minFreqHz: Double,
    maxFreqHz: Double,
    isFullscreenMode: Boolean,
    cursorNormX: Float?,
    onMoveCursorX: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val textMeasurer = rememberTextMeasurer()
    val logMin = log10(minFreqHz.coerceAtLeast(10.0))
    val logSpan = (log10(maxFreqHz.coerceAtLeast(minFreqHz + 50.0)) - logMin).coerceAtLeast(0.1)
    val rangeDb = config.dynamicRangeDb.coerceIn(40f, 120f)

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(palette.pitchBlack)
            .border(0.8.dp, palette.glassBorder, RoundedCornerShape(8.dp))
            .padding(horizontal = 6.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        // Peak & RMS numeric telemetry strip
        val peakFreqStr = if (telemetry.peakFreqHz > 10f) {
            if (telemetry.peakFreqHz >= 1000f) "%.2f kHz".format(telemetry.peakFreqHz / 1000f)
            else "${telemetry.peakFreqHz.roundToInt()} Hz"
        } else "---"
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = "SPECTRUM  PEAK: $peakFreqStr (${if (telemetry.sampleRateHz > 0) "%.1f".format(telemetry.peakLevelDb) else "---"} dBFS)",
                color = palette.electricCyan,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = if (telemetry.sampleRateHz > 0) {
                    "RMS L:%.1f R:%.1f".format(telemetry.rmsLeftDb, telemetry.rmsRightDb)
                } else "RMS ---",
                color = palette.textSecondary,
                fontSize = 9.sp,
                fontFamily = FontFamily.Monospace
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (isFullscreenMode) 115.dp else 88.dp)
                .padding(end = 34.dp)
                .testTag("spectral_live_curve_canvas")
                .pointerInput(config.cursorEnabled) {
                    if (!config.cursorEnabled) return@pointerInput
                    detectTapGestures { pos ->
                        val leftPad = 28.dp.toPx()
                        val plotW = (size.width - leftPad).coerceAtLeast(1f)
                        onMoveCursorX(((pos.x - leftPad) / plotW).coerceIn(0f, 1f))
                    }
                }
        ) {
            val leftPad = 28.dp.toPx()
            val plotW = (size.width - leftPad).coerceAtLeast(1f)
            val plotH = size.height.coerceAtLeast(1f)
            val axisStyle = TextStyle(color = palette.textTertiary, fontSize = 7.5.sp, fontFamily = FontFamily.Monospace)
            val gridLineColor = palette.textPrimary.copy(alpha = 0.11f)

            // Vertical dBFS gridlines
            val dbSteps = 4
            for (s in 0..dbSteps) {
                val frac = s / dbSteps.toFloat()
                val dbVal = -(frac * rangeDb).roundToInt()
                val y = frac * plotH
                drawLine(gridLineColor, Offset(leftPad, y), Offset(leftPad + plotW, y), 0.6.dp.toPx())
                if (s == 0 || s == 2 || s == 4) {
                    val m = textMeasurer.measure("$dbVal", axisStyle)
                    drawText(m, topLeft = Offset((leftPad - m.size.width - 3.dp.toPx()).coerceAtLeast(0f), (y - m.size.height / 2f).coerceIn(0f, plotH - m.size.height)))
                }
            }

            // Log Frequency gridlines matching Waterfall
            RULER_FREQ_MARKS.forEach { (freq, _) ->
                if (freq in minFreqHz..maxFreqHz) {
                    val x = leftPad + (((log10(freq) - logMin) / logSpan).toFloat() * plotW)
                    drawLine(gridLineColor, Offset(x, 0f), Offset(x, plotH), 0.6.dp.toPx())
                }
            }

            fun dbToY(db: Float): Float {
                val norm = ((db + rangeDb) / rangeDb).coerceIn(0f, 1f)
                return plotH - norm * plotH
            }

            // Optional Peak Hold Trace
            if (config.peakHoldEnabled && telemetry.peakHoldDb.isNotEmpty()) {
                val peakPath = Path()
                val n = telemetry.peakHoldDb.size
                for (i in 0 until n) {
                    val x = leftPad + (i.toFloat() / (n - 1).coerceAtLeast(1)) * plotW
                    val y = dbToY(telemetry.peakHoldDb[i])
                    if (i == 0) peakPath.moveTo(x, y) else peakPath.lineTo(x, y)
                }
                drawPath(peakPath, color = palette.tubeAmber.copy(alpha = 0.65f), style = Stroke(width = 1.dp.toPx()))
            }

            // Main (or Left) Spectral Curve
            val mainBins = telemetry.spectrumDb
            if (mainBins.isNotEmpty()) {
                val curvePath = Path()
                val fillPath = Path()
                val n = mainBins.size
                for (i in 0 until n) {
                    val x = leftPad + (i.toFloat() / (n - 1).coerceAtLeast(1)) * plotW
                    val y = dbToY(mainBins[i])
                    if (i == 0) {
                        curvePath.moveTo(x, y)
                        fillPath.moveTo(x, plotH)
                        fillPath.lineTo(x, y)
                    } else {
                        curvePath.lineTo(x, y)
                        fillPath.lineTo(x, y)
                    }
                    if (i == n - 1) {
                        fillPath.lineTo(x, plotH)
                        fillPath.close()
                    }
                }
                drawPath(
                    path = fillPath,
                    brush = Brush.verticalGradient(
                        colors = listOf(palette.electricCyan.copy(alpha = 0.18f), Color.Transparent),
                        startY = 0f,
                        endY = plotH
                    )
                )
                drawPath(
                    path = curvePath,
                    color = palette.electricCyan,
                    style = Stroke(width = 1.5.dp.toPx(), cap = StrokeCap.Round)
                )
            }

            // Optional Right Channel trace when Stereo L/R split active
            val rightBins = telemetry.spectrumRightDb
            if (config.stereoSplitEnabled && rightBins.isNotEmpty()) {
                val rPath = Path()
                val n = rightBins.size
                for (i in 0 until n) {
                    val x = leftPad + (i.toFloat() / (n - 1).coerceAtLeast(1)) * plotW
                    val y = dbToY(rightBins[i])
                    if (i == 0) rPath.moveTo(x, y) else rPath.lineTo(x, y)
                }
                drawPath(rPath, color = palette.bitPerfectEmerald.copy(alpha = 0.85f), style = Stroke(width = 1.3.dp.toPx()))
            }

            if (cursorNormX != null) {
                val cx = leftPad + cursorNormX * plotW
                drawLine(
                    color = palette.electricCyan.copy(alpha = 0.75f),
                    start = Offset(cx, 0f),
                    end = Offset(cx, plotH),
                    strokeWidth = 0.9.dp.toPx(),
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f), 0f)
                )
            }
        }
    }
}

@Composable
private fun ObservatoryToolbar(
    config: SpectralConfig,
    isFrozen: Boolean,
    isFullscreenMode: Boolean,
    onToggleWaterfall: () -> Unit,
    onToggleSpectrum: () -> Unit,
    onToggleStereo: () -> Unit,
    onToggleFreeze: () -> Unit,
    onTogglePeakHold: () -> Unit,
    onToggleAveraging: () -> Unit,
    onToggleCursor: () -> Unit,
    onCycleZoom: () -> Unit,
    onOpenSettings: () -> Unit,
    onToggleFullscreen: () -> Unit
) {
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .testTag("spectral_toolbar"),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ToolbarButton("Waterfall", config.showWaterfall, "observatory_tool_waterfall", palette.electricCyan, onClick = onToggleWaterfall)
        ToolbarButton("Spectrum", config.showSpectrum, "observatory_tool_spectrum", palette.electricCyan, onClick = onToggleSpectrum)
        ToolbarButton("Stereo L/R", config.stereoSplitEnabled, "observatory_tool_stereo", palette.electricCyan, onClick = onToggleStereo)
        ToolbarButton(
            label = if (isFrozen) "Resume" else "Freeze",
            active = isFrozen,
            accent = palette.tubeAmber,
            testTag = "observatory_tool_freeze",
            onClick = onToggleFreeze
        )
        ToolbarButton("Peak Hold", config.peakHoldEnabled, "observatory_tool_peak_hold", palette.electricCyan, onClick = onTogglePeakHold)
        ToolbarButton("Averaging", config.averagingEnabled, "observatory_tool_averaging", palette.electricCyan, onClick = onToggleAveraging)
        ToolbarButton("Cursor", config.cursorEnabled, "observatory_tool_cursor", palette.electricCyan, onClick = onToggleCursor)
        ToolbarButton(
            label = "Zoom: ${config.freqRange.label.substringBefore(" ")}",
            active = config.freqRange != SpectralFreqRange.FULL_20_20K,
            accent = palette.electricCyan,
            testTag = "observatory_tool_zoom",
            onClick = onCycleZoom
        )

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { onOpenSettings() }
                .background(palette.secondarySurface)
                .border(0.8.dp, palette.glassBorder, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("observatory_tool_settings")
        ) {
            Icon(Icons.Default.Settings, contentDescription = "Spectral Settings", tint = palette.electricCyan, modifier = Modifier.size(13.dp))
            Text("Settings", color = palette.textPrimary, fontSize = 9.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = FontFamily.Monospace)
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .clickable { onToggleFullscreen() }
                .background(if (isFullscreenMode) palette.electricCyan.copy(alpha = 0.16f) else palette.secondarySurface)
                .border(0.8.dp, if (isFullscreenMode) palette.electricCyan else palette.glassBorder, RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .testTag("observatory_tool_fullscreen")
        ) {
            Icon(
                imageVector = if (isFullscreenMode) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                contentDescription = if (isFullscreenMode) "Exit Fullscreen" else "Fullscreen Observatory",
                tint = palette.electricCyan,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = if (isFullscreenMode) "Exit" else "Fullscreen",
                color = if (isFullscreenMode) palette.electricCyan else palette.textPrimary,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
private fun ToolbarButton(
    label: String,
    active: Boolean,
    testTag: String,
    accent: Color,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable { onClick() }
            .background(if (active) accent.copy(alpha = 0.15f) else palette.secondarySurface)
            .border(0.8.dp, if (active) accent else palette.glassBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .testTag(testTag)
    ) {
        Text(
            text = label,
            color = if (active) accent else palette.textSecondary,
            fontSize = 9.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            fontFamily = FontFamily.Monospace
        )
    }
}
