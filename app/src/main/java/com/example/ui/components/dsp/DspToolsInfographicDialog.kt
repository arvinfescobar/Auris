package com.example.ui.components.dsp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.audio.dsp.DspProcessor
import com.example.audio.dsp.DynamicsConfig
import com.example.audio.dsp.HarmonicConfig
import com.example.audio.dsp.PeqBand
import com.example.audio.dsp.PeqFilterType
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

private data class FilterInfographicItem(
    val title: String,
    val badge: String,
    val sampleBand: PeqBand,
    val purpose: String,
    val whenToUse: String,
    val cautions: String
)

private data class ModuleInfographicItem(
    val title: String,
    val badge: String,
    val accent: Color,
    val diagramKind: Int,
    val purpose: String,
    val whenToUse: String,
    val cautions: String
)

@Composable
fun DspToolsInfographicDialog(
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    var selectedSection by remember { mutableIntStateOf(0) } // 0 = PEQ Filters, 1 = Studio Modules

    val filterItems = remember {
        listOf(
            FilterInfographicItem(
                title = "Bell (Peaking EQ)",
                badge = "PEAKING",
                sampleBand = PeqBand(0, 1000f, 6.0f, 1.41f, PeqFilterType.PEAKING, true),
                purpose = "Boosts or cuts a localized band centered at Frequency with width controlled by Q.",
                whenToUse = "Taming IEM resonance spikes (e.g. 5–8 kHz) or adding targeted midrange body.",
                cautions = "Excessive positive boost without negative Preamp causes digital clipping; very high Q (> 6) can sound hollow or ring."
            ),
            FilterInfographicItem(
                title = "Low Shelf",
                badge = "LOW SHELF",
                sampleBand = PeqBand(0, 120f, 5.0f, 0.71f, PeqFilterType.LOW_SHELF, true),
                purpose = "Uniformly lifts or attenuates all frequencies below the corner frequency.",
                whenToUse = "Adding sub-bass warmth to neutral open-back headphones or reducing room bass boom.",
                cautions = "Large sub-bass boosts (> +5 dB) sharply reduce headroom and can mask vocals or stress small drivers."
            ),
            FilterInfographicItem(
                title = "High Shelf",
                badge = "HIGH SHELF",
                sampleBand = PeqBand(0, 6500f, 4.5f, 0.71f, PeqFilterType.HIGH_SHELF, true),
                purpose = "Broadly increases or decreases treble air and brilliance above the corner frequency.",
                whenToUse = "Restoring sparkle on dark headphones or gently softening overly bright masters.",
                cautions = "Boosting above 6 kHz too aggressively amplifies sibilance, hiss, and listening fatigue."
            ),
            FilterInfographicItem(
                title = "High Pass (12 / 24 dB/oct)",
                badge = "HPF",
                sampleBand = PeqBand(0, 180f, 0f, 0.707f, PeqFilterType.HIGH_PASS, true, 24),
                purpose = "Attenuates frequencies below the cutoff at 12 dB/oct (single biquad) or 24 dB/oct (cascaded).",
                whenToUse = "Removing sub-audible rumble (< 25 Hz) or protecting small transducers from over-excursion.",
                cautions = "Setting cutoff too high thins bass weight; 24 dB/oct introduces steeper low-end phase shift."
            ),
            FilterInfographicItem(
                title = "Low Pass (12 / 24 dB/oct)",
                badge = "LPF",
                sampleBand = PeqBand(0, 4500f, 0f, 0.707f, PeqFilterType.LOW_PASS, true, 24),
                purpose = "Rolls off high frequencies above the cutoff while preserving lower audio.",
                whenToUse = "Taming harsh upper-treble noise or simulating bandwidth-limited vintage playback.",
                cautions = "Audible loss of air and transient detail if placed inside 8–14 kHz on full-range gear."
            ),
            FilterInfographicItem(
                title = "Notch Filter",
                badge = "NOTCH",
                sampleBand = PeqBand(0, 1200f, 0f, 3.5f, PeqFilterType.NOTCH, true),
                purpose = "Creates a narrow, deep null exactly at the target frequency with minimal nearby spill.",
                whenToUse = "Surgically removing a tonal hum (50/60 Hz) or sharp IEM coupler peak.",
                cautions = "If set too wide (low Q), gouges musical harmonics; if misaligned, fails to catch the peak."
            ),
            FilterInfographicItem(
                title = "Band Pass",
                badge = "BPF",
                sampleBand = PeqBand(0, 1000f, 0f, 1.4f, PeqFilterType.BAND_PASS, true),
                purpose = "Passes only a window centered around Frequency while attenuating both lows and highs.",
                whenToUse = "Auditioning a specific frequency region or isolating midrange/vocal presence during analysis.",
                cautions = "Never leave active in full-range listening chains unless intentionally band-limiting."
            )
        )
    }

    val moduleItems = remember(palette) {
        listOf(
            ModuleInfographicItem(
                title = "FIR Convolution Engine",
                badge = "LINEAR / TARGET IR",
                accent = palette.bitPerfectEmerald,
                diagramKind = 0,
                purpose = "Convolves stereo PCM with loaded .WAV or built-in target impulse responses across 20 Hz–22.5 kHz.",
                whenToUse = "Applying measurement-derived headphone targets or room correction kernels.",
                cautions = "Watch Wet/Dry Mix and Pre-Gain; heavy positive IR corrections can consume digital headroom."
            ),
            ModuleInfographicItem(
                title = "Spatial & Jan Meier Crossfeed",
                badge = "M/S + BINAURAL",
                accent = palette.electricCyan,
                diagramKind = 1,
                purpose = "Blends frequency-shaped interaural cross-bleed for speaker-like staging plus Mid/Side width control.",
                whenToUse = "Relieving hard-panned stereo fatigue on headphones or narrowing/widening soundstage.",
                cautions = "Over-boosting Stereo Width (> 135%) hollows center vocals and causes mono-fold cancellation."
            ),
            ModuleInfographicItem(
                title = "Dynamics & True-Peak Limiter",
                badge = "COMPRESSION",
                accent = palette.tubeAmber,
                diagramKind = 2,
                purpose = "Reduces peak-to-average dynamic range above Threshold while guarding ceiling against overshoot.",
                whenToUse = "Taming hyper-dynamic classical recordings in noisy environments or preventing inter-sample clipping.",
                cautions = "High Ratio + Makeup Gain with fast Attack squashes transients and creates volume pumping."
            ),
            ModuleInfographicItem(
                title = "Harmonic Saturation",
                badge = "WAVESHAPER",
                accent = palette.tubeAmber,
                diagramKind = 3,
                purpose = "Adds controlled asymmetric 2nd/3rd-order harmonic overtones with DC blocking (Off by default).",
                whenToUse = "Subtle analog warmth on overly clinical tracks.",
                cautions = "High Drive (> 40%) measurably alters waveform fidelity and adds audible distortion."
            ),
            ModuleInfographicItem(
                title = "ReplayGain & Anti-Clipping Guard",
                badge = "HEADROOM",
                accent = palette.bitPerfectEmerald,
                diagramKind = 4,
                purpose = "Applies preamp trim and automatically attenuates gain when EQ boost risks exceeding 0 dBFS.",
                whenToUse = "Any time positive PEQ/Shelf boosts exceed +1 dB.",
                cautions = "Disabling Anti-Clipping with large boosts risks hard quantization clipping."
            ),
            ModuleInfographicItem(
                title = "64-Bit Double Processing",
                badge = "OFF BY DEFAULT",
                accent = palette.electricCyan,
                diagramKind = 5,
                purpose = "Runs IIR biquad state accumulators in IEEE-754 64-bit double precision instead of 32-bit float.",
                whenToUse = "Deep sub-bass or high-Q filters at 192 kHz+ sample rates to eliminate coefficient quantization noise.",
                cautions = "Marginally increases CPU work per frame; leave OFF for minimum battery/CPU footprint."
            )
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(palette.pitchBlack)
                .safeDrawingPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("dsp_infographic_dialog")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "STUDIO DSP CONFIGURATION GUIDE",
                            color = palette.electricCyan,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = FontFamily.Monospace,
                            letterSpacing = 0.9.sp
                        )
                        Text(
                            text = "Visual reference for PEQ filter curves, processing modules & safe gain staging",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("dsp_infographic_close_button")
                    ) {
                        Icon(Icons.Default.Close, contentDescription = "Close Guide", tint = palette.textPrimary)
                    }
                }

                // Section Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(palette.secondarySurface)
                        .border(1.dp, palette.glassBorder, RoundedCornerShape(10.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(0 to "Filter Curves (7)", 1 to "DSP Modules (6)").forEach { (idx, label) ->
                        val active = selectedSection == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(7.dp))
                                .clickable { selectedSection = idx }
                                .background(if (active) palette.electricCyan else Color.Transparent)
                                .padding(vertical = 8.dp)
                                .testTag("infographic_tab_$idx"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) palette.accentOnPrimary else palette.textSecondary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace,
                                textAlign = TextAlign.Center,
                                maxLines = 2
                            )
                        }
                    }
                }

                val listScroll = rememberScrollState()
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .verticalScroll(listScroll)
                        .padding(top = 4.dp, bottom = 36.dp)
                        .testTag("infographic_list"),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedSection == 0) {
                        filterItems.forEach { item ->
                            FilterInfographicCard(item)
                        }
                    } else {
                        moduleItems.forEach { item ->
                            ModuleInfographicCard(item)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterInfographicCard(item: FilterInfographicItem) {
    val palette = CinencciColors
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.elevatedSurface)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        val stackVertical = maxWidth < 360.dp || fontScale >= 1.35f
        val diagram: @Composable (Modifier) -> Unit = { boxMod ->
            Box(
                modifier = boxMod
                    .height(74.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.pitchBlack)
                    .border(0.8.dp, palette.glassBorder, RoundedCornerShape(8.dp))
                    .padding(6.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val midY = size.height / 2f
                    drawLine(palette.textPrimary.copy(alpha = 0.2f), Offset(0f, midY), Offset(size.width, midY), 0.8.dp.toPx())
                    val path = Path()
                    val steps = 64
                    for (i in 0..steps) {
                        val frac = i / steps.toDouble()
                        val freq = 20.0 * 1125.0.pow(frac)
                        val db = DspProcessor.evaluateBandResponseDb(item.sampleBand, freq, 48000).coerceIn(-12f, 12f)
                        val x = (frac.toFloat() * size.width)
                        val y = midY - (db / 12f) * (size.height * 0.44f)
                        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
                    }
                    drawPath(path, color = palette.electricCyan, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
                }
            }
        }
        val details: @Composable (Modifier) -> Unit = { colMod ->
            Column(modifier = colMod, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = item.title,
                        color = palette.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Text(
                        text = item.badge,
                        color = palette.electricCyan,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
                Text(item.purpose, color = palette.textSecondary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans, lineHeight = 14.sp)
                Text("Use: ${item.whenToUse}", color = palette.bitPerfectEmerald, fontSize = 10.sp, fontFamily = PlusJakartaSans, lineHeight = 13.5.sp)
                Text("Caution: ${item.cautions}", color = palette.tubeAmber, fontSize = 10.sp, fontFamily = PlusJakartaSans, lineHeight = 13.5.sp)
            }
        }
        if (stackVertical) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                diagram(Modifier.fillMaxWidth())
                details(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                diagram(Modifier.width(106.dp))
                details(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ModuleInfographicCard(item: ModuleInfographicItem) {
    val palette = CinencciColors
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(palette.elevatedSurface)
            .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp))
            .padding(10.dp)
    ) {
        val stackVertical = maxWidth < 360.dp || fontScale >= 1.35f
        val diagram: @Composable (Modifier) -> Unit = { boxMod ->
            Box(
                modifier = boxMod
                    .height(74.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.pitchBlack)
                    .border(0.8.dp, palette.glassBorder, RoundedCornerShape(8.dp))
                    .padding(6.dp)
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val midY = size.height / 2f
                    val midX = size.width / 2f
                    val axisColor = palette.textPrimary.copy(alpha = 0.2f)
                    when (item.diagramKind) {
                        0 -> {
                            drawLine(axisColor, Offset(0f, midY), Offset(size.width, midY), 1f)
                            val p = Path()
                            for (i in 0..50) {
                                val t = (i / 50f) * 2f - 0.5f
                                val env = exp(-t * t * 6f)
                                val yVal = if (kotlin.math.abs(t) < 0.05f) 1f else (sin(t * 14f) / (t * 14f)) * env
                                val px = (i / 50f) * size.width
                                val py = midY - yVal * (size.height * 0.42f)
                                if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                            }
                            drawPath(p, color = item.accent, style = Stroke(1.8.dp.toPx()))
                        }
                        1 -> {
                            drawCircle(item.accent.copy(alpha = 0.65f), radius = size.minDimension * 0.34f, center = Offset(midX - 8f, midY), style = Stroke(1.6.dp.toPx()))
                            drawCircle(palette.electricCyan.copy(alpha = 0.65f), radius = size.minDimension * 0.34f, center = Offset(midX + 8f, midY), style = Stroke(1.6.dp.toPx()))
                        }
                        2 -> {
                            drawLine(axisColor, Offset(0f, size.height), Offset(size.width, 0f), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
                            val cfg = DynamicsConfig(isEnabled = true, thresholdDb = -20f, ratio = 4f, limiterEnabled = true, limiterCeilingDb = -2f)
                            val p = Path()
                            for (i in 0..48) {
                                val inDb = -48f + i
                                val outDb = DspProcessor.evaluateDynamicsTransferDb(inDb, cfg)
                                val px = ((inDb + 48f) / 48f) * size.width
                                val py = size.height - ((outDb + 48f) / 48f) * size.height
                                if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                            }
                            drawPath(p, color = item.accent, style = Stroke(2.dp.toPx()))
                        }
                        3 -> {
                            drawLine(axisColor, Offset(0f, size.height), Offset(size.width, 0f), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 4f)))
                            val cfg = HarmonicConfig(isEnabled = true, drive = 0.75f, evenHarmonicBias = 0.65f, wetDryMix = 1f)
                            val p = Path()
                            for (i in 0..40) {
                                val xIn = -1f + 2f * (i / 40f)
                                val yOut = DspProcessor.evaluateHarmonicTransfer(xIn, cfg)
                                val px = (i / 40f) * size.width
                                val py = midY - yOut * (size.height * 0.44f)
                                if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
                            }
                            drawPath(p, color = item.accent, style = Stroke(2.dp.toPx()))
                        }
                        4 -> {
                            drawLine(palette.errorRed.copy(alpha = 0.45f), Offset(0f, size.height * 0.2f), Offset(size.width, size.height * 0.2f), 1.4.dp.toPx())
                            drawRect(
                                brush = Brush.verticalGradient(listOf(item.accent, item.accent.copy(alpha = 0.2f))),
                                topLeft = Offset(size.width * 0.28f, size.height * 0.34f),
                                size = androidx.compose.ui.geometry.Size(size.width * 0.44f, size.height * 0.6f)
                            )
                        }
                        else -> {
                            val p = Path()
                            p.moveTo(0f, size.height * 0.8f)
                            p.lineTo(size.width, size.height * 0.2f)
                            drawPath(p, color = item.accent, style = Stroke(2.dp.toPx()))
                            drawLine(axisColor, Offset(0f, midY), Offset(size.width, midY), 0.8.dp.toPx())
                        }
                    }
                }
            }
        }
        val details: @Composable (Modifier) -> Unit = { colMod ->
            Column(modifier = colMod, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = item.title,
                        color = palette.textPrimary,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier.padding(end = 6.dp)
                    )
                    Text(item.badge, color = item.accent, fontSize = 8.5.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
                }
                Text(item.purpose, color = palette.textSecondary, fontSize = 10.5.sp, fontFamily = PlusJakartaSans, lineHeight = 14.sp)
                Text("Use: ${item.whenToUse}", color = palette.bitPerfectEmerald, fontSize = 10.sp, fontFamily = PlusJakartaSans, lineHeight = 13.5.sp)
                Text("Caution: ${item.cautions}", color = palette.tubeAmber, fontSize = 10.sp, fontFamily = PlusJakartaSans, lineHeight = 13.5.sp)
            }
        }
        if (stackVertical) {
            Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                diagram(Modifier.fillMaxWidth())
                details(Modifier.fillMaxWidth())
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                diagram(Modifier.width(106.dp))
                details(Modifier.weight(1f))
            }
        }
    }
}
