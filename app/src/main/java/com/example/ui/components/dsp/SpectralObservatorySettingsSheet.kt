package com.example.ui.components.dsp

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.audio.analysis.SpectralChannelMode
import com.example.audio.analysis.SpectralConfig
import com.example.audio.analysis.SpectralFreqRange
import com.example.audio.analysis.SpectralObservatoryEngine
import com.example.audio.analysis.SpectralSourcePoint
import com.example.audio.analysis.SpectralTelemetryState
import com.example.audio.analysis.SpectralWindowType
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SpectralObservatorySettingsSheet(
    config: SpectralConfig,
    sampleRateHz: Int,
    onUpdateConfig: ((SpectralConfig) -> SpectralConfig) -> Unit,
    onResetPeakHold: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.elevatedSurface,
        contentColor = palette.textPrimary,
        dragHandle = null,
        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .testTag("spectral_settings_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SPECTRAL ANALYZER CONFIGURATION",
                    color = palette.electricCyan,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 1.sp,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Box(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 36.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { onResetPeakHold() }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                        .testTag("spectral_reset_peaks_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Reset Peaks",
                        color = palette.tubeAmber,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            // Monitoring Point
            SettingSectionLabel("ANALYSIS MONITORING POINT")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpectralSourcePoint.entries.forEach { src ->
                    ConfigPill(
                        label = src.shortLabel,
                        selected = config.sourcePoint == src,
                        testTag = "spectral_cfg_source_${src.name.lowercase()}",
                        onClick = { onUpdateConfig { it.copy(sourcePoint = src) } }
                    )
                }
            }
            Text(
                text = config.sourcePoint.disclaimer,
                color = palette.textTertiary,
                fontSize = 10.5.sp,
                fontFamily = PlusJakartaSans,
                lineHeight = 14.sp
            )

            HorizontalDivider(color = palette.glassBorder)

            // FFT Size + Resolution vs Time Trade-off explanation
            SettingSectionLabel("FFT RESOLUTION (N-POINT RADIX-2)")
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpectralConfig.SUPPORTED_FFT_SIZES.forEach { size ->
                    ConfigPill(
                        label = "$size",
                        selected = config.fftSize == size,
                        testTag = "spectral_cfg_fft_$size",
                        modifier = Modifier.weight(1f).widthIn(min = 72.dp),
                        onClick = { onUpdateConfig { it.copy(fftSize = size) } }
                    )
                }
            }
            Text(
                text = SpectralConfig.describeResolutionTradeoff(
                    fftSize = config.sanitizedFftSize,
                    sampleRateHz = sampleRateHz.takeIf { it > 0 } ?: 48000
                ),
                color = palette.textSecondary,
                fontSize = 10.5.sp,
                fontFamily = FontFamily.Monospace,
                lineHeight = 14.sp,
                modifier = Modifier.testTag("spectral_resolution_tradeoff_note")
            )

            // Window Function
            SettingSectionLabel("WINDOW FUNCTION")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpectralWindowType.entries.forEach { win ->
                    ConfigPill(
                        label = win.label,
                        selected = config.windowType == win,
                        testTag = "spectral_cfg_win_${win.name.lowercase()}",
                        onClick = { onUpdateConfig { it.copy(windowType = win) } }
                    )
                }
            }
            Text(
                text = config.windowType.summary,
                color = palette.textTertiary,
                fontSize = 10.5.sp,
                fontFamily = PlusJakartaSans
            )

            // Overlap %
            SettingSectionLabel("STFT WINDOW OVERLAP")
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpectralConfig.SUPPORTED_OVERLAPS.forEach { ov ->
                    val active = kotlin.math.abs(config.sanitizedOverlapPercent - ov) < 1f
                    ConfigPill(
                        label = if (ov == 87.5f) "87.5%" else "${ov.toInt()}%",
                        selected = active,
                        testTag = "spectral_cfg_overlap_${ov.toInt()}",
                        modifier = Modifier.weight(1f).widthIn(min = 72.dp),
                        onClick = { onUpdateConfig { it.copy(overlapPercent = ov) } }
                    )
                }
            }

            // Channel Selection
            SettingSectionLabel("CHANNEL ROUTING")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpectralChannelMode.entries.forEach { ch ->
                    ConfigPill(
                        label = ch.label,
                        selected = config.channelMode == ch,
                        testTag = "spectral_cfg_channel_${ch.name.lowercase()}",
                        onClick = { onUpdateConfig { it.copy(channelMode = ch) } }
                    )
                }
            }

            // Frequency Span
            SettingSectionLabel("FREQUENCY SPAN (LOG AXIS)")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpectralFreqRange.entries.forEach { range ->
                    ConfigPill(
                        label = range.label,
                        selected = config.freqRange == range,
                        testTag = "spectral_cfg_range_${range.name.lowercase()}",
                        onClick = { onUpdateConfig { it.copy(freqRange = range) } }
                    )
                }
            }

            // Dynamic Range dBFS
            SettingSectionLabel("AMPLITUDE DYNAMIC RANGE (dBFS)")
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                SpectralConfig.SUPPORTED_DYNAMIC_RANGES.forEach { dr ->
                    ConfigPill(
                        label = "${dr.toInt()} dB",
                        selected = kotlin.math.abs(config.dynamicRangeDb - dr) < 1f,
                        testTag = "spectral_cfg_range_db_${dr.toInt()}",
                        modifier = Modifier.weight(1f).widthIn(min = 72.dp),
                        onClick = { onUpdateConfig { it.copy(dynamicRangeDb = dr) } }
                    )
                }
            }

            // History Duration
            SettingSectionLabel("WATERFALL HISTORY SPAN")
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(5f, 12f, 15f, 30f).forEach { sec ->
                    ConfigPill(
                        label = "${sec.toInt()} s",
                        selected = kotlin.math.abs(config.historySeconds - sec) < 0.6f,
                        testTag = "spectral_cfg_history_${sec.toInt()}s",
                        modifier = Modifier.weight(1f).widthIn(min = 72.dp),
                        onClick = { onUpdateConfig { it.copy(historySeconds = sec) } }
                    )
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            // Fine Calibration Sliders
            ObservatorySliderRow(
                label = "Color Intensity Gain",
                valueLabel = "%.2fx".format(config.colorIntensity),
                value = config.colorIntensity,
                range = 0.6f..1.6f,
                accent = palette.electricCyan,
                onChange = { v -> onUpdateConfig { it.copy(colorIntensity = v) } }
            )
            ObservatorySliderRow(
                label = "Waterfall Scroll Speed",
                valueLabel = "%.2fx".format(config.scrollSpeed),
                value = config.scrollSpeed,
                range = 0.5f..2.0f,
                accent = palette.bitPerfectEmerald,
                onChange = { v -> onUpdateConfig { it.copy(scrollSpeed = v) } }
            )
            ObservatorySliderRow(
                label = "Spectral Averaging Smoothing",
                valueLabel = "%.0f%%".format((1f - config.averagingFactor) * 100f),
                value = config.averagingFactor,
                range = 0.15f..0.85f,
                accent = palette.tubeAmber,
                onChange = { v -> onUpdateConfig { it.copy(averagingFactor = v) } }
            )

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
fun FullscreenSpectralObservatoryDialog(
    telemetry: SpectralTelemetryState,
    config: SpectralConfig,
    isFrozen: Boolean,
    copyWaterfallPixels: (IntArray) -> Boolean,
    sampleCursor: (Float, Float) -> SpectralObservatoryEngine.CursorMeasurement,
    onUpdateConfig: ((SpectralConfig) -> SpectralConfig) -> Unit,
    onToggleFreeze: (Boolean) -> Unit,
    onResetPeakHold: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.pitchBlack)
                .safeDrawingPadding()
                .padding(10.dp)
                .testTag("spectral_fullscreen_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "CINENCCI SPECTRAL OBSERVATORY // FULLSCREEN LAB VIEW",
                        color = palette.electricCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("spectral_fullscreen_close_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close Fullscreen Observatory", tint = palette.textPrimary)
                    }
                }

                SpectralObservatoryPanel(
                    telemetry = telemetry,
                    config = config,
                    isFrozen = isFrozen,
                    isFullscreenMode = true,
                    copyWaterfallPixels = copyWaterfallPixels,
                    sampleCursor = sampleCursor,
                    onUpdateConfig = onUpdateConfig,
                    onToggleFreeze = onToggleFreeze,
                    onResetPeakHold = onResetPeakHold,
                    onToggleFullscreen = onDismiss,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SettingSectionLabel(text: String) {
    val palette = CinencciColors
    Text(
        text = text,
        color = palette.textSecondary,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        fontFamily = FontFamily.Monospace,
        letterSpacing = 0.7.sp
    )
}

@Composable
private fun ConfigPill(
    label: String,
    selected: Boolean,
    testTag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val palette = CinencciColors
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 36.dp)
            .clip(RoundedCornerShape(7.dp))
            .clickable { onClick() }
            .background(if (selected) palette.electricCyan.copy(alpha = 0.16f) else palette.secondarySurface)
            .border(1.dp, if (selected) palette.electricCyan else palette.glassBorder, RoundedCornerShape(7.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) palette.electricCyan else palette.textSecondary,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.Center
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ObservatorySliderRow(
    label: String,
    valueLabel: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    accent: Color,
    onChange: (Float) -> Unit
) {
    val palette = CinencciColors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(label, color = palette.textSecondary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
            Text(valueLabel, color = accent, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = accent,
                activeTrackColor = accent,
                inactiveTrackColor = palette.interactiveSurface
            ),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 28.dp)
        )
    }
}
