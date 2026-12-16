package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.AudioEngineDiagnostics
import com.example.audio.engine.PlaybackBadgeTone
import com.example.audio.engine.PlaybackStatusPresentation
import com.example.audio.engine.SignalPathInfo
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SignalPathSheet(
    signalPath: SignalPathInfo,
    diagnostics: AudioEngineDiagnostics = AudioEngineDiagnostics(),
    statusPresentation: PlaybackStatusPresentation? = null,
    onOpenDeviceCapabilities: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.elevatedSurface,
        contentColor = palette.textPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 12.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("signal_path_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    FlowRow(
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "AUDIO SIGNAL PATH",
                            color = palette.textPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.2.sp
                        )
                        val headerBadgeText = statusPresentation?.badgeText ?: signalPath.transportBadge
                        val headerBadgeColor = when (statusPresentation?.tone) {
                            PlaybackBadgeTone.BIT_PERFECT -> palette.bitPerfectEmerald
                            PlaybackBadgeTone.ACCENT -> palette.electricCyan
                            PlaybackBadgeTone.TRANSITIONING, PlaybackBadgeTone.WARNING -> palette.tubeAmber
                            PlaybackBadgeTone.ERROR -> palette.errorRed
                            PlaybackBadgeTone.NEUTRAL -> palette.textSecondary
                            null -> if (signalPath.isBitPerfect) palette.bitPerfectEmerald else palette.electricCyan
                        }
                        val isBitPerfectBadge = statusPresentation?.tone == PlaybackBadgeTone.BIT_PERFECT ||
                            (statusPresentation == null && signalPath.isBitPerfect)
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(
                                    if (isBitPerfectBadge) palette.bitPerfectEmerald.copy(alpha = 0.2f)
                                    else palette.interactiveSurface
                                )
                                .border(
                                    0.5.dp,
                                    if (isBitPerfectBadge) palette.bitPerfectEmerald else palette.glassBorder,
                                    RoundedCornerShape(100.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = headerBadgeText,
                                color = headerBadgeColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                    Text(
                        text = "Real-time hardware transport & Direct HAL inspector",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                }

                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("close_signal_path_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close Signal Path",
                        tint = palette.textSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = palette.glassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // Node 1: SOURCE STREAM
            SignalNodeCard(
                icon = Icons.Default.GraphicEq,
                stageLabel = "1. SOURCE AUDIO STREAM",
                title = signalPath.sourceFormat,
                description = signalPath.sourceSpec,
                accentColor = palette.electricCyan,
                badge = "NATIVE SOURCE"
            )

            SignalFlowArrow()

            // Node 2: ACTIVE AUDIO TRANSPORT
            SignalNodeCard(
                icon = Icons.Default.Memory,
                stageLabel = "2. ACTIVE AUDIO TRANSPORT",
                title = signalPath.engineMode,
                description = when {
                    signalPath.isUsbBitPerfectVerified -> "Android USB BIT_PERFECT Verified • ${signalPath.halStatus}"
                    signalPath.isMmapExclusiveVerified -> "Exclusive MMAP Verified • ${signalPath.halStatus}"
                    signalPath.isBitPerfect -> "Bit-Perfect Transport Verified • ${signalPath.halStatus}"
                    else -> "Verified Backend State • ${signalPath.halStatus}"
                },
                accentColor = if (signalPath.isBitPerfect) palette.bitPerfectEmerald else palette.electricCyan,
                badge = signalPath.transportBadge
            )

            SignalFlowArrow()

            // Node 3: DSP STATUS NODE
            SignalNodeCard(
                icon = Icons.Default.Tune,
                stageLabel = "3. DIGITAL SIGNAL PROCESSING",
                title = if (signalPath.dspBypassed) "DSP Bypassed" else "64-Bit Studio DSP",
                description = "${signalPath.dspSummary}\nInternal Engine: ${signalPath.dspInternalPrecision}",
                accentColor = if (signalPath.dspBypassed) palette.bitPerfectEmerald else palette.electricCyan,
                badge = if (signalPath.dspBypassed) "DIRECT PASS" else "ACTIVE DSP"
            )

            SignalFlowArrow()

            // Node 4: HARDWARE SINK
            SignalNodeCard(
                icon = Icons.Default.Speaker,
                stageLabel = "4. HARDWARE OUTPUT SINK",
                title = signalPath.outputTarget,
                description = "${signalPath.outputSpec}\nVerified Output: ${signalPath.verifiedOutputFormatSpec}",
                accentColor = palette.electricCyan,
                badge = "${signalPath.bufferLatencyMs}ms BURST"
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = palette.glassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // REAL-TIME AUDIO TRUTH AUDIT (VERIFIED)
            Text(
                text = "REAL-TIME AUDIO TRUTH AUDIT (VERIFIED)",
                color = palette.electricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
            Text(
                text = "Hardware metrics live verified at every audio clock cycle. Requesting a path does not guarantee granted status.",
                color = palette.textTertiary,
                fontSize = 11.sp,
                fontFamily = PlusJakartaSans
            )

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 1. Direct Unmodified PCM Verification
                TruthAuditCard(
                    title = "Direct Unmodified PCM",
                    isVerified = signalPath.isBitPerfectVerified,
                    verifiedBadge = if (signalPath.isBitPerfectVerified) "Verified: True" else "Verified: False",
                    reason = signalPath.bitPerfectAuditReason
                )

                // 2. MMAP Direct Verification
                TruthAuditCard(
                    title = "AAudio MMAP Direct HW Ring",
                    isVerified = signalPath.isMmapExclusiveVerified,
                    verifiedBadge = if (signalPath.isMmapExclusiveVerified) "Verified: True" else "Verified: False",
                    reason = signalPath.mmapAuditReason
                )

                // 3. Android AudioFlinger Mixer & Effects Bypass
                TruthAuditCard(
                    title = "Android Mixer & Effects Bypass",
                    isVerified = signalPath.isMixerBypassedVerified,
                    verifiedBadge = if (signalPath.isMixerBypassedVerified) "Verified: Bypassed" else "Verified: In Mixer",
                    reason = signalPath.mixerBypassAuditReason
                )

                // 4. Android Digital Volume Bypass
                TruthAuditCard(
                    title = "Android Digital Volume Bypass",
                    isVerified = signalPath.isDigitalVolumeBypassedVerified,
                    verifiedBadge = if (signalPath.isDigitalVolumeBypassedVerified) "Verified: True (0 dBFS)" else "Verified: Attenuating",
                    reason = signalPath.digitalVolumeAuditReason
                )

                // 5. RAW PCM Linear Output
                TruthAuditCard(
                    title = "RAW PCM Linear Output",
                    isVerified = signalPath.isRawPcmVerified,
                    verifiedBadge = when {
                        !signalPath.isRawPcmRequested -> "Disabled"
                        signalPath.isRawPcmVerified -> "Verified: Active"
                        else -> "Verified: Inactive"
                    },
                    reason = signalPath.rawPcmAuditReason
                )

                // 6. External USB-C DAC Truth Audit if Connected
                if (signalPath.isUsbAudioConnected && signalPath.usbAudioAuditReason != null) {
                    TruthAuditCard(
                        title = "External USB-C DAC (AudioMixerAttributes)",
                        isVerified = signalPath.isUsbBitPerfectVerified,
                        verifiedBadge = signalPath.usbBitPerfectStatusLabel,
                        reason = signalPath.usbAudioAuditReason
                    )
                }

                // 7. Bluetooth Notice if Active
                if (signalPath.isBluetoothActive && signalPath.bluetoothAuditReason != null) {
                    TruthAuditCard(
                        title = "Bluetooth Wireless Route",
                        isVerified = false,
                        verifiedBadge = "Verified: Lossy",
                        reason = signalPath.bluetoothAuditReason
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = palette.glassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // 8 Independent Runtime Properties & Telemetry Snapshot
            Text(
                text = "RUNTIME STREAM TELEMETRY",
                color = palette.electricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(16.dp),
                        tintColor = palette.secondarySurface,
                        tintAlpha = if (palette.isDark) 0.58f else 0.68f
                    )
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelemetryKvRow("Audio API", diagnostics.audioApi)
                TelemetryKvRow("Sharing Mode", "${diagnostics.actualSharingMode} (Req: ${diagnostics.requestedSharingMode})")
                TelemetryKvRow("MMAP Status", diagnostics.mmapStatus)
                TelemetryKvRow("RAW PCM", diagnostics.rawPcmStatus)
                TelemetryKvRow("Performance Mode", diagnostics.performanceMode)
                TelemetryKvRow("Output Device", diagnostics.actualOutputDevice)
                TelemetryKvRow("Decoded Format", signalPath.decodedFormatSpec)
                TelemetryKvRow("DSP Precision", signalPath.dspInternalPrecision)
                TelemetryKvRow("Audio Format", "${diagnostics.pcmFormat} (${diagnostics.channelCount}ch)")
                TelemetryKvRow("Sample Rate", diagnostics.sampleRate)
                TelemetryKvRow("Verified Output", signalPath.verifiedOutputFormatSpec)
                TelemetryKvRow("SRC & Dithering", signalPath.resamplerAndDitherNote)
                TelemetryKvRow("Adaptive Noise Shaping", signalPath.noiseShapingStatus)
                TelemetryKvRow("DSP Pipeline", signalPath.dspSummary)
                val firDiag = diagnostics.firDiagnostics
                TelemetryKvRow(
                    "FIR Convolution",
                    "${firDiag.convolutionEngine} (${firDiag.activeFirTaps} active / ${firDiag.maxVerifiedBuiltInTaps} verified max)"
                )
                TelemetryKvRow(
                    "FIR Partitions & Load",
                    "${firDiag.partitionConfiguration} • ${"%.1f".format(firDiag.processingLoadPercent)}% load • ${"%.2f".format(firDiag.memoryUsageMb)} MB (${firDiag.processingStability})"
                )
                if (firDiag.importedIrOriginalSampleCount != null) {
                    TelemetryKvRow(
                        "Custom IR Metadata",
                        "${firDiag.importedIrOriginalSampleCount} samples @ ${firDiag.importedIrSampleRateHz ?: 48000} Hz"
                    )
                }
                TelemetryKvRow("Audio Focus", diagnostics.audioFocusState)
                TelemetryKvRow("Burst / Buffer", "${diagnostics.framesPerBurst}f burst • ${diagnostics.bufferSizeFrames}/${diagnostics.bufferCapacityFrames}f")
                TelemetryKvRow(
                    "Stream Lifecycle",
                    statusPresentation?.let { "${it.lifecycleLabel} • ${it.badgeText} (${it.detailLabel})" }
                        ?: diagnostics.streamState
                )
                TelemetryKvRow("XRuns / State", "${diagnostics.underrunCount} underruns • ${diagnostics.streamState}")
                TelemetryKvRow("Error / Recovery", "${diagnostics.errorCodes} • ${diagnostics.recoveryEvents} events")
                if (diagnostics.usbDacName != "None" || signalPath.isUsbAudioConnected) {
                    TelemetryKvRow("USB DAC", diagnostics.usbDacName)
                    TelemetryKvRow("USB Device IDs", diagnostics.usbDeviceIdInfo)
                    TelemetryKvRow("USB Status", diagnostics.usbBitPerfectStatus)
                    TelemetryKvRow("Mixer Behavior", "${diagnostics.actualMixerBehavior} (Req: ${diagnostics.requestedMixerBehavior})")
                    if (!diagnostics.usbFallbackReason.isNullOrBlank()) {
                        TelemetryKvRow("USB Notice", diagnostics.usbFallbackReason)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Technical Specs Row
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .cinencciGlassPanel(
                        shape = RoundedCornerShape(18.dp),
                        tintColor = palette.secondarySurface,
                        tintAlpha = if (palette.isDark) 0.58f else 0.68f
                    )
                    .padding(vertical = 12.dp, horizontal = 10.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val drDisplay = signalPath.dynamicRange?.takeIf { it in 1..40 }?.let { score ->
                    val srcTag = when (signalPath.dynamicRangeSource) {
                        com.example.data.model.DynamicRangeSource.EMBEDDED -> "Tag"
                        com.example.data.model.DynamicRangeSource.ANALYZED -> "Measured"
                        com.example.data.model.DynamicRangeSource.UNAVAILABLE -> ""
                    }
                    if (srcTag.isNotEmpty()) "DR$score ($srcTag)" else "DR$score"
                } ?: "Unavailable"
                SpecItem(label = "DYNAMIC RANGE", value = drDisplay)
                SpecItem(label = "BUFFER LATENCY", value = "${signalPath.bufferLatencyMs} ms")
                SpecItem(label = "TRANSPORT", value = signalPath.transportBadge)
                SpecItem(label = "SHARING MODE", value = diagnostics.actualSharingMode)
            }

            if (onOpenDeviceCapabilities != null) {
                Spacer(modifier = Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(14.dp),
                            tintColor = palette.electricCyan,
                            tintAlpha = 0.14f,
                            borderColor = palette.electricCyan.copy(alpha = 0.45f)
                        )
                        .clickable { onOpenDeviceCapabilities() }
                        .padding(horizontal = 12.dp, vertical = 12.dp)
                        .testTag("signal_path_inspect_capabilities_button"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "INSPECT DEVICE AUDIO CAPABILITIES",
                        color = palette.electricCyan,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.6.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }

            Spacer(modifier = Modifier.height(30.dp))
        }
    }
}

@Composable
private fun TelemetryKvRow(label: String, value: String) {
    val palette = CinencciColors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = palette.textTertiary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            modifier = Modifier
                .weight(0.38f)
                .padding(end = 8.dp)
        )
        Text(
            text = value,
            color = palette.textPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.weight(0.62f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TruthAuditCard(
    title: String,
    isVerified: Boolean,
    verifiedBadge: String,
    reason: String
) {
    val palette = CinencciColors
    val accent = if (isVerified) palette.bitPerfectEmerald else palette.errorRed
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(14.dp),
                tintColor = palette.secondarySurface,
                tintAlpha = if (palette.isDark) 0.58f else 0.68f,
                accentColor = accent,
                borderColor = if (isVerified) palette.bitPerfectEmerald.copy(alpha = 0.4f) else palette.glassBorder,
                borderWidth = 0.75.dp
            )
            .padding(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(accent)
                    )
                    Text(
                        text = title,
                        color = palette.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(accent.copy(alpha = 0.15f))
                        .border(0.5.dp, accent, RoundedCornerShape(100.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = verifiedBadge,
                        color = accent,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            Text(
                text = reason,
                color = palette.textSecondary,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SignalNodeCard(
    icon: ImageVector,
    stageLabel: String,
    title: String,
    description: String,
    accentColor: Color,
    badge: String
) {
    val palette = CinencciColors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(18.dp),
                tintColor = palette.secondarySurface,
                tintAlpha = if (palette.isDark) 0.58f else 0.68f,
                accentColor = accentColor,
                borderColor = accentColor.copy(alpha = 0.35f)
            )
            .padding(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(accentColor.copy(alpha = 0.15f))
                    .border(1.dp, accentColor, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(22.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stageLabel,
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp,
                        modifier = Modifier.padding(end = 8.dp)
                    )

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(accentColor.copy(alpha = 0.2f))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = badge,
                            color = accentColor,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Text(
                    text = title,
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )

                Text(
                    text = description,
                    color = palette.textSecondary,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }
    }
}

@Composable
private fun SignalFlowArrow() {
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.ArrowDownward,
            contentDescription = null,
            tint = palette.electricCyan.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun SpecItem(label: String, value: String) {
    val palette = CinencciColors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.widthIn(min = 76.dp)
    ) {
        Text(
            text = label,
            color = palette.textTertiary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = palette.textPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.Center
        )
    }
}
