package com.example.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.SpectrumPresentationMode
import com.example.audio.engine.SpectrumVisualizerDamping
import com.example.audio.engine.SpectrumVisualizerStyle
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DISPLAY_BAR_COUNT = SpectrumBandCalculator.DISPLAY_BAR_COUNT
private val GRID_DB_LEVELS = floatArrayOf(0f, -18f, -36f, -54f, -72f)
private val RULER_BAR_INDICES = intArrayOf(0, 5, 10, 15, 20, 25, 31)

/**
 * Audio Spectrum Visualizer overlay supporting three presentation modes:
 * - [SpectrumPresentationMode.VISUAL]: Pure animated spectrum geometry with zero text labels.
 * - [SpectrumPresentationMode.ANALYTICAL]: Per-bar frequency (Hz/kHz), current dBFS, max peak dBFS,
 *   and dBFS gridlines aligned 1:1 with the real PCM FFT bands.
 * - [SpectrumPresentationMode.INSPECTION]: Interactive tap/drag individual band inspector with
 *   detailed frequency range, geometric center, bandwidth, current dBFS, and latched max peak dBFS.
 */
@Composable
fun NowPlayingSpectrumVisualizer(
    spectrumBands: FloatArray,
    isPlaying: Boolean,
    style: SpectrumVisualizerStyle,
    damping: SpectrumVisualizerDamping,
    showPeaks: Boolean,
    showColor: Boolean = false,
    presentationMode: SpectrumPresentationMode = SpectrumPresentationMode.VISUAL,
    resetKey: Any? = null,
    isCompact: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val isInfoActive = presentationMode != SpectrumPresentationMode.VISUAL
    val recordedMaxPeaks = remember(resetKey) { FloatArray(DISPLAY_BAR_COUNT) { 0f } }
    var inspectedBarIndex by remember(presentationMode) {
        mutableStateOf(
            if (presentationMode == SpectrumPresentationMode.INSPECTION) DISPLAY_BAR_COUNT / 2 else null
        )
    }
    var readoutTick by remember { mutableIntStateOf(0) }
    var lastReadoutUpdateNs by remember { mutableLongStateOf(0L) }
    val latestTargets = remember { FloatArray(DISPLAY_BAR_COUNT) { 0f } }

    LaunchedEffect(spectrumBands, isPlaying, resetKey) {
        SpectrumBandCalculator.aggregateDisplayBands(spectrumBands, isPlaying, latestTargets)
        var peakChanged = false
        for (i in 0 until DISPLAY_BAR_COUNT) {
            if (latestTargets[i] > recordedMaxPeaks[i]) {
                recordedMaxPeaks[i] = latestTargets[i]
                peakChanged = true
            }
        }
        if (isInfoActive) {
            val nowNs = System.nanoTime()
            if (peakChanged || (nowNs - lastReadoutUpdateNs) >= 95_000_000L) {
                lastReadoutUpdateNs = nowNs
                readoutTick++
            }
        }
    }

    val activeSpec = inspectedBarIndex?.let { SpectrumBandCalculator.specForBar(it) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = if (isCompact) 8.dp else 14.dp, vertical = if (isCompact) 6.dp else 10.dp)
            .testTag("now_playing_spectrum_visualizer"),
        verticalArrangement = Arrangement.Bottom
    ) {
        AnimatedVisibility(
            visible = isInfoActive && activeSpec != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val spec = activeSpec ?: SpectrumBandCalculator.specForBar(0)
            // Touch readoutTick so inspection values refresh at ~10 Hz without recomposing bars every frame.
            val currentDb = if (readoutTick >= 0) {
                SpectrumBandCalculator.normalizedToDbfs(latestTargets[spec.index])
            } else {
                SpectrumBandCalculator.DB_FLOOR
            }
            val maxPeakDb = if (readoutTick >= 0) {
                SpectrumBandCalculator.normalizedToDbfs(recordedMaxPeaks[spec.index])
            } else {
                SpectrumBandCalculator.DB_FLOOR
            }
            SpectrumInspectionReadoutCard(
                spec = spec,
                currentDb = currentDb,
                maxPeakDb = maxPeakDb,
                isCompact = isCompact,
                showDismiss = presentationMode == SpectrumPresentationMode.ANALYTICAL,
                onResetPeaks = {
                    for (i in 0 until DISPLAY_BAR_COUNT) {
                        recordedMaxPeaks[i] = latestTargets[i]
                    }
                    readoutTick++
                },
                onDismiss = { inspectedBarIndex = null },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
            )
        }

        if (presentationMode == SpectrumPresentationMode.INSPECTION && activeSpec == null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 6.dp)
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(100.dp),
                        tintColor = palette.elevatedSurface,
                        tintAlpha = if (palette.isDark) 0.72f else 0.85f,
                        borderColor = palette.glassBorder,
                        borderWidth = 0.75.dp
                    )
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("spectrum_inspection_hint")
            ) {
                Text(
                    text = "Tap or slide across bars to inspect frequency bands",
                    color = palette.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
        ) {
            NowPlayingSpectrumCanvas(
                spectrumBands = spectrumBands,
                isPlaying = isPlaying,
                style = style,
                damping = damping,
                showPeaks = showPeaks,
                showColor = showColor,
                presentationMode = presentationMode,
                recordedMaxPeaks = recordedMaxPeaks,
                selectedBarIndex = inspectedBarIndex,
                onSelectBarIndex = if (isInfoActive) {
                    { idx -> inspectedBarIndex = idx }
                } else {
                    null
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun SpectrumInspectionReadoutCard(
    spec: SpectrumBandSpec,
    currentDb: Float,
    maxPeakDb: Float,
    isCompact: Boolean,
    showDismiss: Boolean,
    onResetPeaks: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val accent = if (palette.isDark) {
        lerp(palette.textPrimary, palette.electricCyan, 0.45f)
    } else {
        lerp(palette.textPrimary, palette.electricCyan, 0.50f)
    }

    Column(
        modifier = modifier
            .cinencciGlassPanel(
                shape = RoundedCornerShape(14.dp),
                tintColor = palette.elevatedSurface,
                tintAlpha = if (palette.isDark) 0.78f else 0.88f,
                borderColor = accent.copy(alpha = 0.40f),
                borderWidth = 0.85.dp
            )
            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp)
            .testTag("spectrum_inspection_card")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "BAND ${spec.index + 1}/$DISPLAY_BAR_COUNT • ${spec.rangeLabel}",
                    color = accent,
                    fontSize = if (isCompact) 9.5.sp else 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.4.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("spectrum_inspection_band_range")
                )
                Text(
                    text = "Center ${spec.centerFreqLabel} • BW ${SpectrumBandCalculator.formatFrequencyHz(spec.bandwidthHz)} (${spec.octaveFractionLabel})",
                    color = palette.textSecondary,
                    fontSize = if (isCompact) 9.sp else 9.5.sp,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onResetPeaks,
                    modifier = Modifier
                        .semantics { contentDescription = "Reset recorded peak levels" }
                        .testTag("spectrum_reset_peaks_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = "Reset Max Peaks",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(16.dp)
                    )
                }
                if (showDismiss) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("spectrum_inspection_dismiss_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Band Inspector",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            MetricReadout(
                label = "CURRENT",
                value = SpectrumBandCalculator.formatDbfs(currentDb),
                valueColor = palette.textPrimary,
                testTag = "spectrum_inspection_current_db"
            )
            MetricReadout(
                label = "MAX PEAK",
                value = SpectrumBandCalculator.formatDbfs(maxPeakDb),
                valueColor = if (maxPeakDb >= -1.0f) palette.errorRed else palette.tubeAmber,
                testTag = "spectrum_inspection_peak_db"
            )
        }
    }
}

@Composable
private fun MetricReadout(
    label: String,
    value: String,
    valueColor: Color,
    testTag: String
) {
    val palette = CinencciColors
    Row(
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = palette.textTertiary,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            letterSpacing = 0.5.sp
        )
        Text(
            text = value,
            color = valueColor,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.testTag(testTag)
        )
    }
}

/**
 * Pop-up configuration container opened from the Now Playing top bar Spectrum button.
 * Lets the user choose presentation mode (Visual, Analytical, Inspection), style, damping,
 * peak hold, frequency color, and optional full-screen artwork dimming with a live preview.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SpectrumVisualizerConfigDialog(
    isEnabled: Boolean,
    spectrumBands: FloatArray,
    isPlaying: Boolean,
    style: SpectrumVisualizerStyle,
    damping: SpectrumVisualizerDamping,
    showPeaks: Boolean,
    showColor: Boolean = false,
    presentationMode: SpectrumPresentationMode = SpectrumPresentationMode.VISUAL,
    isArtworkDimEnabled: Boolean = true,
    onSelectStyle: (SpectrumVisualizerStyle) -> Unit,
    onSelectDamping: (SpectrumVisualizerDamping) -> Unit,
    onToggleShowPeaks: (Boolean) -> Unit,
    onToggleShowColor: (Boolean) -> Unit = {},
    onSelectPresentationMode: (SpectrumPresentationMode) -> Unit = {},
    onToggleArtworkDim: (Boolean) -> Unit = {},
    onSetEnabled: (Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val primaryTone = if (palette.isDark) {
        lerp(palette.textPrimary, palette.electricCyan, 0.38f)
    } else {
        lerp(palette.textPrimary, palette.electricCyan, 0.42f)
    }
    val previewBands = remember(spectrumBands, isPlaying) {
        val hasEnergy = isPlaying && spectrumBands.any { it > 0.01f }
        if (hasEnergy) {
            spectrumBands
        } else {
            FloatArray(64) { idx ->
                val x = idx / 63f
                (0.24f + 0.48f * abs(sin(x * PI * 2.4f + 0.5f)).toFloat() * (1f - 0.32f * x))
                    .coerceIn(0.08f, 0.92f)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.elevatedSurface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = primaryTone,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "SPECTRUM VISUALIZER",
                        color = palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                }

                Box(
                    modifier = Modifier
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(100.dp),
                            tintColor = if (isEnabled) palette.electricCyan else palette.secondarySurface,
                            tintAlpha = if (isEnabled) 0.16f else 0.55f,
                            borderColor = if (isEnabled) palette.electricCyan.copy(alpha = 0.45f) else palette.glassBorder,
                            borderWidth = 0.75.dp
                        )
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (isEnabled) "ACTIVE" else "OFF",
                        color = if (isEnabled) palette.electricCyan else palette.textTertiary,
                        fontSize = 9.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .testTag("spectrum_config_panel"),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(82.dp)
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(14.dp),
                            tintColor = palette.secondarySurface,
                            tintAlpha = if (palette.isDark) 0.62f else 0.74f,
                            borderColor = palette.glassBorder,
                            borderWidth = 0.75.dp
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    NowPlayingSpectrumCanvas(
                        spectrumBands = previewBands,
                        isPlaying = true,
                        style = style,
                        damping = damping,
                        showPeaks = showPeaks,
                        showColor = showColor,
                        presentationMode = presentationMode,
                        selectedBarIndex = if (presentationMode == SpectrumPresentationMode.INSPECTION) 12 else null,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "PRESENTATION MODE",
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpectrumPresentationMode.entries.forEach { mode ->
                            VisualizerConfigChip(
                                label = mode.title,
                                selected = mode == presentationMode,
                                accentColor = primaryTone,
                                onClick = { onSelectPresentationMode(mode) },
                                modifier = Modifier.testTag("spectrum_mode_${mode.name.lowercase()}")
                            )
                        }
                    }
                    Text(
                        text = when (presentationMode) {
                            SpectrumPresentationMode.VISUAL -> "Clean animated spectrum with zero text labels."
                            SpectrumPresentationMode.ANALYTICAL -> "Displays frequency (Hz/kHz), current dBFS, and max peak per band."
                            SpectrumPresentationMode.INSPECTION -> "Tap or slide across individual bands for detailed PCM readings."
                        },
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontFamily = PlusJakartaSans
                    )
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "VISUALIZER STYLE",
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpectrumVisualizerStyle.entries.forEach { item ->
                            VisualizerConfigChip(
                                label = item.title,
                                selected = item == style,
                                accentColor = primaryTone,
                                onClick = { onSelectStyle(item) },
                                modifier = Modifier.testTag("spectrum_style_${item.name.lowercase()}")
                            )
                        }
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "RESPONSE, COLOR & READABILITY",
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SpectrumVisualizerDamping.entries.forEach { mode ->
                            VisualizerConfigChip(
                                label = mode.title,
                                selected = mode == damping,
                                accentColor = primaryTone,
                                onClick = { onSelectDamping(mode) },
                                modifier = Modifier.testTag("spectrum_damping_${mode.name.lowercase()}")
                            )
                        }
                        VisualizerConfigChip(
                            label = if (showPeaks) "Peak Hold: On" else "Peak Hold: Off",
                            selected = showPeaks,
                            accentColor = primaryTone,
                            onClick = { onToggleShowPeaks(!showPeaks) },
                            modifier = Modifier.testTag("spectrum_peaks_toggle")
                        )
                        VisualizerConfigChip(
                            label = if (showColor) "Spectrum Color: On" else "Spectrum Color: Off",
                            selected = showColor,
                            accentColor = primaryTone,
                            onClick = { onToggleShowColor(!showColor) },
                            modifier = Modifier.testTag("spectrum_color_toggle")
                        )
                        VisualizerConfigChip(
                            label = if (isArtworkDimEnabled) "Artwork Dim: On" else "Artwork Dim: Off",
                            selected = isArtworkDimEnabled,
                            accentColor = primaryTone,
                            onClick = { onToggleArtworkDim(!isArtworkDimEnabled) },
                            modifier = Modifier.testTag("artwork_dim_toggle")
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            onSetEnabled(false)
                            onDismiss()
                        },
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("spectrum_turn_off_button")
                    ) {
                        Text(
                            text = "Turn Off",
                            color = if (isEnabled) palette.errorRed else palette.textSecondary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    Spacer(modifier = Modifier.weight(1f))

                    Button(
                        onClick = {
                            onSetEnabled(true)
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.electricCyan,
                            contentColor = palette.accentOnPrimary
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("spectrum_apply_display_button")
                    ) {
                        Text(
                            text = if (isEnabled) "Done" else "Display on Cover",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }
        },
        confirmButton = {}
    )
}

@Composable
fun NowPlayingSpectrumCanvas(
    spectrumBands: FloatArray,
    isPlaying: Boolean,
    style: SpectrumVisualizerStyle,
    damping: SpectrumVisualizerDamping,
    showPeaks: Boolean,
    showColor: Boolean = false,
    presentationMode: SpectrumPresentationMode = SpectrumPresentationMode.VISUAL,
    recordedMaxPeaks: FloatArray? = null,
    selectedBarIndex: Int? = null,
    onSelectBarIndex: ((Int) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val density = LocalDensity.current
    val isAnalytical = presentationMode == SpectrumPresentationMode.ANALYTICAL
    val isInspection = presentationMode == SpectrumPresentationMode.INSPECTION
    val isInfoMode = isAnalytical || isInspection

    val targetBands = remember(spectrumBands, isPlaying) {
        FloatArray(DISPLAY_BAR_COUNT).also { out ->
            SpectrumBandCalculator.aggregateDisplayBands(spectrumBands, isPlaying, out)
        }
    }

    val smoothedLevels = remember { FloatArray(DISPLAY_BAR_COUNT) { 0f } }
    val peakLevels = remember { FloatArray(DISPLAY_BAR_COUNT) { 0f } }
    val internalMaxPeaks = remember { FloatArray(DISPLAY_BAR_COUNT) { 0f } }
    val effectiveMaxPeaks = recordedMaxPeaks ?: internalMaxPeaks
    var frameTick by remember { mutableIntStateOf(0) }

    val targetHash = remember(targetBands, isPlaying) {
        var h = if (isPlaying) 1 else 0
        for (i in targetBands.indices) {
            h = 31 * h + (targetBands[i] * 1000f).roundToInt()
        }
        h
    }

    LaunchedEffect(targetHash, damping, showPeaks) {
        for (step in 0 until 90) {
            var maxDiff = 0f
            var activePeakDecay = false
            withFrameNanos {
                for (i in 0 until DISPLAY_BAR_COUNT) {
                    val target = targetBands[i]
                    if (recordedMaxPeaks == null && target > internalMaxPeaks[i]) {
                        internalMaxPeaks[i] = target
                    }
                    val cur = smoothedLevels[i]
                    val alpha = if (target >= cur) damping.attackAlpha else damping.releaseAlpha
                    val next = if (abs(target - cur) < 0.002f) target else cur + (target - cur) * alpha
                    smoothedLevels[i] = next
                    val diff = abs(target - next)
                    if (diff > maxDiff) maxDiff = diff

                    if (showPeaks) {
                        if (next >= peakLevels[i]) {
                            peakLevels[i] = next
                        } else {
                            val dropped = (peakLevels[i] - 0.0085f).coerceAtLeast(next)
                            if (abs(dropped - peakLevels[i]) > 0.001f) activePeakDecay = true
                            peakLevels[i] = dropped
                        }
                    } else {
                        peakLevels[i] = 0f
                    }
                }
                frameTick++
            }
            if (maxDiff < 0.002f && !activePeakDecay) break
        }
    }

    val primaryTone = if (palette.isDark) {
        lerp(palette.textPrimary, palette.electricCyan, 0.38f)
    } else {
        lerp(palette.textPrimary, palette.electricCyan, 0.42f)
    }
    val secondaryTone = if (palette.isDark) {
        palette.textSecondary.copy(alpha = 0.45f)
    } else {
        palette.textSecondary.copy(alpha = 0.36f)
    }
    val peakTone = if (palette.isDark) {
        lerp(palette.textSecondary, palette.tubeAmber, 0.32f).copy(alpha = 0.78f)
    } else {
        palette.textPrimary.copy(alpha = 0.62f)
    }
    val maxPeakColor = palette.tubeAmber
    val gridHairline = palette.glassBorder.copy(alpha = if (palette.isDark) 0.50f else 0.72f)
    val spectrumLowColor = if (palette.isDark) Color(0xFF38BDF8) else Color(0xFF0284C7)
    val spectrumMidColor = if (palette.isDark) Color(0xFF34D399) else Color(0xFF059669)
    val spectrumHighColor = if (palette.isDark) Color(0xFFFBBF24) else Color(0xFFD97706)

    // Pre-allocated native Paint objects strictly for Analytical / Inspection modes (zero per-frame allocs).
    val freqPaint = remember(palette.textSecondary, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.textSecondary.copy(alpha = 0.88f).toArgb()
            textSize = with(density) { 7.5.sp.toPx() }
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
    }
    val verticalLabelPaint = remember(palette.textPrimary, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.textPrimary.copy(alpha = 0.90f).toArgb()
            textSize = with(density) { 7.sp.toPx() }
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }
    val verticalPeakPaint = remember(maxPeakColor, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = maxPeakColor.copy(alpha = 0.92f).toArgb()
            textSize = with(density) { 6.5.sp.toPx() }
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
    }
    val gridLabelPaint = remember(palette.textTertiary, density) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.textTertiary.copy(alpha = 0.85f).toArgb()
            textSize = with(density) { 7.sp.toPx() }
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.NORMAL)
        }
    }
    val dashedEffect = remember { PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f) }

    fun toneForBand(fraction: Float, isDimmed: Boolean): Color {
        val base = if (!showColor) {
            primaryTone
        } else {
            val t = fraction.coerceIn(0f, 1f)
            if (t <= 0.5f) {
                lerp(spectrumLowColor, spectrumMidColor, t * 2f)
            } else {
                lerp(spectrumMidColor, spectrumHighColor, (t - 0.5f) * 2f)
            }
        }
        return if (isDimmed) base.copy(alpha = 0.34f) else base
    }

    val interactiveModifier = if (onSelectBarIndex != null) {
        modifier
            .pointerInput(onSelectBarIndex) {
                detectTapGestures { offset ->
                    val leftInset = if (isInfoMode) 22.dp.toPx() else 0f
                    val chartW = (size.width - leftInset).coerceAtLeast(1f)
                    val idx = SpectrumBandCalculator.barIndexForX(offset.x - leftInset, chartW)
                    onSelectBarIndex(idx)
                }
            }
            .pointerInput(onSelectBarIndex) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    val leftInset = if (isInfoMode) 22.dp.toPx() else 0f
                    val chartW = (size.width - leftInset).coerceAtLeast(1f)
                    val idx = SpectrumBandCalculator.barIndexForX(change.position.x - leftInset, chartW)
                    onSelectBarIndex(idx)
                }
            }
    } else {
        modifier
    }

    Canvas(modifier = interactiveModifier) {
        val tickObserver = frameTick
        if (tickObserver < 0) return@Canvas

        val totalW = size.width
        val totalH = size.height
        if (totalW <= 2f || totalH <= 2f) return@Canvas

        val leftPad = if (isInfoMode) 22.dp.toPx() else 0f
        val chartW = (totalW - leftPad).coerceAtLeast(1f)
        val topPad = if (isAnalytical) 20.dp.toPx() else 2.dp.toPx()
        val bottomPad = when {
            isAnalytical -> 32.dp.toPx()
            isInspection -> 16.dp.toPx()
            else -> 2.dp.toPx()
        }
        val usableH = (totalH - topPad - bottomPad).coerceAtLeast(1f)
        val baseY = topPad + usableH

        // Subtle horizontal dBFS reference gridlines in Analytical & Inspection modes
        if (isInfoMode) {
            for (db in GRID_DB_LEVELS) {
                val frac = ((db - SpectrumBandCalculator.DB_FLOOR) / SpectrumBandCalculator.DB_RANGE)
                    .coerceIn(0f, 1f)
                val gy = baseY - frac * usableH
                drawLine(
                    color = gridHairline.copy(alpha = if (db == 0f || db == -72f) 0.55f else 0.30f),
                    start = Offset(leftPad, gy),
                    end = Offset(totalW, gy),
                    strokeWidth = 0.65.dp.toPx(),
                    pathEffect = if (db == -72f) null else dashedEffect
                )
                drawIntoCanvas { canvas ->
                    canvas.nativeCanvas.drawText(
                        "${db.roundToInt()}",
                        0f,
                        gy + gridLabelPaint.textSize * 0.35f,
                        gridLabelPaint
                    )
                }
            }
        } else {
            drawLine(
                color = gridHairline,
                start = Offset(leftPad, baseY),
                end = Offset(totalW, baseY),
                strokeWidth = 0.75.dp.toPx()
            )
        }

        // Selected-band column highlight & vertical crosshair
        if (isInfoMode && selectedBarIndex != null) {
            val selIdx = selectedBarIndex.coerceIn(0, DISPLAY_BAR_COUNT - 1)
            val slotW = chartW / DISPLAY_BAR_COUNT
            val selLeft = leftPad + selIdx * slotW
            val selCenter = selLeft + slotW * 0.5f
            drawRect(
                color = primaryTone.copy(alpha = 0.14f),
                topLeft = Offset(selLeft, topPad),
                size = Size(slotW, usableH)
            )
            drawLine(
                color = primaryTone.copy(alpha = 0.55f),
                start = Offset(selCenter, topPad),
                end = Offset(selCenter, baseY),
                strokeWidth = 1.dp.toPx()
            )
        }

        when (style) {
            SpectrumVisualizerStyle.REFINED_BARS -> {
                val slotW = chartW / DISPLAY_BAR_COUNT
                val barW = (slotW * 0.56f).coerceIn(2.dp.toPx(), 7.dp.toPx())
                val capR = barW * 0.45f
                for (i in 0 until DISPLAY_BAR_COUNT) {
                    val isDimmed = isInspection && selectedBarIndex != null && i != selectedBarIndex
                    val amp = smoothedLevels[i].coerceIn(0.025f, 1f)
                    val barH = (amp * usableH).coerceAtLeast(1.5.dp.toPx())
                    val leftX = leftPad + i * slotW + (slotW - barW) / 2f
                    val topY = baseY - barH
                    val bandFrac = if (DISPLAY_BAR_COUNT > 1) i.toFloat() / (DISPLAY_BAR_COUNT - 1f) else 0f
                    val barTone = toneForBand(bandFrac, isDimmed)

                    drawRoundRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                barTone.copy(alpha = if (isDimmed) 0.36f else 0.90f),
                                barTone.copy(alpha = if (isDimmed) 0.12f else 0.36f)
                            ),
                            startY = topY,
                            endY = baseY
                        ),
                        topLeft = Offset(leftX, topY),
                        size = Size(barW, barH),
                        cornerRadius = CornerRadius(capR, capR)
                    )

                    if (showPeaks && peakLevels[i] > 0.04f) {
                        val peakY = (baseY - peakLevels[i].coerceIn(0f, 1f) * usableH).coerceAtLeast(topPad)
                        drawLine(
                            color = when {
                                isDimmed -> peakTone.copy(alpha = 0.25f)
                                showColor -> barTone.copy(alpha = 0.85f)
                                else -> peakTone
                            },
                            start = Offset(leftX, peakY),
                            end = Offset(leftX + barW, peakY),
                            strokeWidth = 1.2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    // Latched max recorded peak marker in Analytical / Inspection modes
                    if (isInfoMode && effectiveMaxPeaks[i] > 0.04f) {
                        val maxY = (baseY - effectiveMaxPeaks[i].coerceIn(0f, 1f) * usableH).coerceAtLeast(topPad)
                        drawLine(
                            color = maxPeakColor.copy(alpha = if (isDimmed) 0.28f else 0.88f),
                            start = Offset(leftX, maxY),
                            end = Offset(leftX + barW, maxY),
                            strokeWidth = 1.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }

            SpectrumVisualizerStyle.HARMONIC_RIBBON -> {
                val pts = Array(DISPLAY_BAR_COUNT) { i ->
                    val x = leftPad + if (DISPLAY_BAR_COUNT > 1) {
                        (i.toFloat() / (DISPLAY_BAR_COUNT - 1)) * chartW
                    } else 0f
                    val amp = smoothedLevels[i].coerceIn(0.02f, 1f)
                    Offset(x, baseY - amp * usableH)
                }
                val strokePath = Path()
                val fillPath = Path()
                strokePath.moveTo(pts[0].x, pts[0].y)
                fillPath.moveTo(pts[0].x, baseY)
                fillPath.lineTo(pts[0].x, pts[0].y)
                for (i in 1 until pts.size) {
                    val prev = pts[i - 1]
                    val cur = pts[i]
                    val midX = (prev.x + cur.x) * 0.5f
                    strokePath.cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                    fillPath.cubicTo(midX, prev.y, midX, cur.y, cur.x, cur.y)
                }
                fillPath.lineTo(pts.last().x, baseY)
                fillPath.close()

                if (showColor) {
                    drawPath(
                        path = fillPath,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                spectrumLowColor.copy(alpha = 0.24f),
                                spectrumMidColor.copy(alpha = 0.24f),
                                spectrumHighColor.copy(alpha = 0.24f)
                            ),
                            startX = leftPad,
                            endX = totalW
                        )
                    )
                    drawPath(
                        path = strokePath,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                spectrumLowColor.copy(alpha = 0.90f),
                                spectrumMidColor.copy(alpha = 0.90f),
                                spectrumHighColor.copy(alpha = 0.90f)
                            ),
                            startX = leftPad,
                            endX = totalW
                        ),
                        style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
                    )
                } else {
                    drawPath(
                        path = fillPath,
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                primaryTone.copy(alpha = 0.26f),
                                primaryTone.copy(alpha = 0.02f)
                            ),
                            startY = topPad,
                            endY = baseY
                        )
                    )
                    drawPath(
                        path = strokePath,
                        color = primaryTone.copy(alpha = 0.90f),
                        style = Stroke(width = 1.7.dp.toPx(), cap = StrokeCap.Round)
                    )
                }

                if (showPeaks) {
                    val peakPath = Path()
                    for (i in 0 until DISPLAY_BAR_COUNT) {
                        val x = leftPad + if (DISPLAY_BAR_COUNT > 1) (i.toFloat() / (DISPLAY_BAR_COUNT - 1)) * chartW else 0f
                        val py = (baseY - peakLevels[i].coerceIn(0.02f, 1f) * usableH).coerceAtLeast(topPad)
                        if (i == 0) peakPath.moveTo(x, py)
                        else {
                            val pxPrev = leftPad + ((i - 1).toFloat() / (DISPLAY_BAR_COUNT - 1)) * chartW
                            val pyPrev = (baseY - peakLevels[i - 1].coerceIn(0.02f, 1f) * usableH).coerceAtLeast(topPad)
                            val mx = (pxPrev + x) * 0.5f
                            peakPath.cubicTo(mx, pyPrev, mx, py, x, py)
                        }
                    }
                    drawPath(
                        path = peakPath,
                        color = secondaryTone,
                        style = Stroke(width = 1.dp.toPx(), cap = StrokeCap.Round)
                    )
                }
            }

            SpectrumVisualizerStyle.MIRROR_PULSE -> {
                val centerY = topPad + usableH * 0.5f
                drawLine(
                    color = gridHairline,
                    start = Offset(leftPad, centerY),
                    end = Offset(totalW, centerY),
                    strokeWidth = 0.7.dp.toPx()
                )
                val slotW = chartW / DISPLAY_BAR_COUNT
                val strokeW = (slotW * 0.36f).coerceIn(1.5.dp.toPx(), 3.6.dp.toPx())
                for (i in 0 until DISPLAY_BAR_COUNT) {
                    val isDimmed = isInspection && selectedBarIndex != null && i != selectedBarIndex
                    val amp = smoothedLevels[i].coerceIn(0.03f, 1f)
                    val halfH = (amp * usableH * 0.48f).coerceAtLeast(1.5.dp.toPx())
                    val cx = leftPad + i * slotW + slotW * 0.5f
                    val bandFrac = if (DISPLAY_BAR_COUNT > 1) i.toFloat() / (DISPLAY_BAR_COUNT - 1f) else 0f
                    val pulseTone = toneForBand(bandFrac, isDimmed)

                    drawLine(
                        color = pulseTone.copy(alpha = if (isDimmed) 0.35f else 0.86f),
                        start = Offset(cx, centerY - halfH),
                        end = Offset(cx, centerY + halfH),
                        strokeWidth = strokeW,
                        cap = StrokeCap.Round
                    )

                    if (showPeaks && peakLevels[i] > 0.05f) {
                        val peakHalf = (peakLevels[i].coerceIn(0f, 1f) * usableH * 0.48f)
                        val dotTint = when {
                            isDimmed -> peakTone.copy(alpha = 0.25f)
                            showColor -> pulseTone.copy(alpha = 0.85f)
                            else -> peakTone
                        }
                        drawCircle(
                            color = dotTint,
                            radius = strokeW * 0.55f,
                            center = Offset(cx, (centerY - peakHalf).coerceAtLeast(topPad))
                        )
                        drawCircle(
                            color = dotTint,
                            radius = strokeW * 0.55f,
                            center = Offset(cx, (centerY + peakHalf).coerceAtMost(baseY))
                        )
                    }
                }
            }
        }

        // Per-bar analytical labels (frequency Hz/kHz, current dBFS, and max recorded peak dBFS)
        if (isAnalytical) {
            val slotW = chartW / DISPLAY_BAR_COUNT
            val showAllLabels = slotW >= 8.5.dp.toPx()
            val stride = if (showAllLabels) 1 else 2
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                for (i in 0 until DISPLAY_BAR_COUNT step stride) {
                    val cx = leftPad + i * slotW + slotW * 0.5f
                    val spec = SpectrumBandCalculator.DISPLAY_BAND_SPECS[i]
                    val curDbStr = SpectrumBandCalculator.formatDbfs(
                        SpectrumBandCalculator.normalizedToDbfs(smoothedLevels[i]),
                        compact = true
                    )
                    val maxDbStr = SpectrumBandCalculator.formatDbfs(
                        SpectrumBandCalculator.normalizedToDbfs(effectiveMaxPeaks[i]),
                        compact = true
                    )

                    // Vertical frequency label below baseline
                    nc.save()
                    nc.rotate(-90f, cx, totalH - 2.dp.toPx())
                    nc.drawText(
                        spec.compactFreqLabel,
                        cx + 2.dp.toPx(),
                        (totalH - 2.dp.toPx()) + freqPaint.textSize * 0.34f,
                        verticalLabelPaint.apply {
                            color = palette.textSecondary.copy(alpha = 0.90f).toArgb()
                        }
                    )
                    nc.restore()

                    // Current amplitude (dBFS) rotated neatly above bar top
                    val curAnchorY = (baseY - smoothedLevels[i].coerceIn(0f, 1f) * usableH - 2.dp.toPx())
                        .coerceIn(topPad + 2.dp.toPx(), baseY - 2.dp.toPx())
                    if (smoothedLevels[i] > 0.03f) {
                        nc.save()
                        nc.rotate(-90f, cx, curAnchorY)
                        nc.drawText(
                            curDbStr,
                            cx,
                            curAnchorY + verticalLabelPaint.textSize * 0.34f,
                            verticalLabelPaint.apply {
                                color = palette.textPrimary.copy(alpha = 0.88f).toArgb()
                            }
                        )
                        nc.restore()
                    }

                    // Max recorded peak amplitude (dBFS) rotated along the top ruler strip
                    if (effectiveMaxPeaks[i] > 0.03f) {
                        nc.save()
                        nc.rotate(-90f, cx, topPad - 2.dp.toPx())
                        nc.drawText(
                            maxDbStr,
                            cx,
                            (topPad - 2.dp.toPx()) + verticalPeakPaint.textSize * 0.34f,
                            verticalPeakPaint
                        )
                        nc.restore()
                    }
                }
            }
        } else if (isInspection) {
            // Crisp logarithmic reference frequency ticks along baseline
            val slotW = chartW / DISPLAY_BAR_COUNT
            drawIntoCanvas { canvas ->
                val nc = canvas.nativeCanvas
                for (barIdx in RULER_BAR_INDICES) {
                    val cx = leftPad + barIdx * slotW + slotW * 0.5f
                    nc.drawText(
                        SpectrumBandCalculator.DISPLAY_BAND_SPECS[barIdx].compactFreqLabel,
                        cx,
                        totalH - 2.dp.toPx(),
                        freqPaint
                    )
                }
            }
        }
    }
}

@Composable
private fun VisualizerConfigChip(
    label: String,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .defaultMinSize(minHeight = 36.dp)
            .clip(RoundedCornerShape(100.dp))
            .background(
                if (selected) accentColor.copy(alpha = if (palette.isDark) 0.22f else 0.14f)
                else palette.interactiveSurface.copy(alpha = 0.45f)
            )
            .border(
                width = 0.75.dp,
                color = if (selected) accentColor.copy(alpha = 0.65f) else palette.glassBorder,
                shape = RoundedCornerShape(100.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) palette.textPrimary else palette.textSecondary,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = PlusJakartaSans,
            maxLines = 1
        )
    }
}
