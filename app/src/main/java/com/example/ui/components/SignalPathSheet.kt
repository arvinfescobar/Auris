package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.AudioEngineDiagnostics
import com.example.audio.engine.SignalPathInfo
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.TubeAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SignalPathSheet(
    signalPath: SignalPathInfo,
    diagnostics: AudioEngineDiagnostics = AudioEngineDiagnostics(),
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 12.dp,
        modifier = Modifier.testTag("signal_path_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp)
                .verticalScroll(rememberScrollState())
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "AUDIO SIGNAL PATH",
                            color = TextPrimary,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.2.sp
                        )
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(100.dp))
                                .background(if (signalPath.isBitPerfect) BitPerfectEmerald.copy(alpha = 0.2f) else NoirInteractiveSurface)
                                .border(
                                    0.5.dp,
                                    if (signalPath.isBitPerfect) BitPerfectEmerald else GlassBorder,
                                    RoundedCornerShape(100.dp)
                                )
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = signalPath.transportBadge,
                                color = if (signalPath.isBitPerfect) BitPerfectEmerald else ElectricCyan,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                    Text(
                        text = "Real-time hardware transport & Direct HAL inspector",
                        color = TextSecondary,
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
                        tint = TextSecondary
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // Node 1: SOURCE STREAM
            SignalNodeCard(
                icon = Icons.Default.GraphicEq,
                stageLabel = "1. SOURCE AUDIO STREAM",
                title = signalPath.sourceFormat,
                description = signalPath.sourceSpec,
                accentColor = ElectricCyan,
                badge = "NATIVE SOURCE"
            )

            SignalFlowArrow()

            // Node 2: ACTIVE AUDIO TRANSPORT
            SignalNodeCard(
                icon = Icons.Default.Memory,
                stageLabel = "2. ACTIVE AUDIO TRANSPORT",
                title = signalPath.engineMode,
                description = if (signalPath.isBitPerfect) {
                    "Exclusive MMAP Verified • ${signalPath.halStatus}"
                } else {
                    "Verified Backend State • ${signalPath.halStatus}"
                },
                accentColor = if (signalPath.isBitPerfect) BitPerfectEmerald else ElectricCyan,
                badge = signalPath.transportBadge
            )

            SignalFlowArrow()

            // Node 3: DSP STATUS NODE
            SignalNodeCard(
                icon = Icons.Default.Tune,
                stageLabel = "3. DIGITAL SIGNAL PROCESSING",
                title = if (signalPath.dspBypassed) "DSP Bypassed" else "64-Bit Studio DSP",
                description = signalPath.dspSummary,
                accentColor = if (signalPath.dspBypassed) BitPerfectEmerald else ElectricCyan,
                badge = if (signalPath.dspBypassed) "DIRECT PASS" else "ACTIVE DSP"
            )

            SignalFlowArrow()

            // Node 4: HARDWARE SINK
            SignalNodeCard(
                icon = Icons.Default.Speaker,
                stageLabel = "4. HARDWARE OUTPUT SINK",
                title = signalPath.outputTarget,
                description = signalPath.outputSpec,
                accentColor = ElectricCyan,
                badge = "${signalPath.bufferLatencyMs}ms BURST"
            )

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // REAL-TIME AUDIO TRUTH AUDIT (VERIFIED)
            Text(
                text = "REAL-TIME AUDIO TRUTH AUDIT (VERIFIED)",
                color = ElectricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
            Text(
                text = "Hardware metrics live verified at every audio clock cycle. Requesting a path does not guarantee granted status.",
                color = TextTertiary,
                fontSize = 11.sp,
                fontFamily = PlusJakartaSans
            )

            Spacer(modifier = Modifier.height(10.dp))

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // 1. Direct Unresampled PCM Verification
                TruthAuditCard(
                    title = "Direct Unresampled PCM",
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

                // 5. External USB-C DAC Notice if Connected
                if (signalPath.isUsbAudioConnected && signalPath.usbAudioAuditReason != null) {
                    TruthAuditCard(
                        title = "External USB-C DAC (Android Direct HAL)",
                        isVerified = true,
                        verifiedBadge = "DIRECT (NO USB EXCL)",
                        reason = signalPath.usbAudioAuditReason
                    )
                }

                // 6. Bluetooth Notice if Active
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
            HorizontalDivider(color = GlassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // 8 Independent Runtime Properties & Telemetry Snapshot
            Text(
                text = "RUNTIME STREAM TELEMETRY",
                color = ElectricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )
            Spacer(modifier = Modifier.height(8.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(NoirSecondarySurface)
                    .border(1.dp, GlassBorder, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                TelemetryKvRow("Audio API", diagnostics.audioApi)
                TelemetryKvRow("Sharing Mode", "${diagnostics.actualSharingMode} (Req: ${diagnostics.requestedSharingMode})")
                TelemetryKvRow("MMAP Status", diagnostics.mmapStatus)
                TelemetryKvRow("Performance Mode", diagnostics.performanceMode)
                TelemetryKvRow("Output Device", diagnostics.actualOutputDevice)
                TelemetryKvRow("Audio Format", "${diagnostics.pcmFormat} (${diagnostics.channelCount}ch)")
                TelemetryKvRow("Sample Rate", diagnostics.sampleRate)
                TelemetryKvRow("DSP Pipeline", signalPath.dspSummary)
                TelemetryKvRow("Audio Focus", diagnostics.audioFocusState)
                TelemetryKvRow("Burst / Buffer", "${diagnostics.framesPerBurst}f burst • ${diagnostics.bufferSizeFrames}/${diagnostics.bufferCapacityFrames}f")
                TelemetryKvRow("XRuns / State", "${diagnostics.underrunCount} underruns • ${diagnostics.streamState}")
                TelemetryKvRow("Error / Recovery", "${diagnostics.errorCodes} • ${diagnostics.recoveryEvents} events")
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Technical Specs Row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(NoirSecondarySurface)
                    .border(1.dp, GlassBorder, RoundedCornerShape(18.dp))
                    .padding(vertical = 12.dp, horizontal = 8.dp),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                SpecItem(label = "DYNAMIC RANGE", value = "DR${signalPath.dynamicRange}")
                SpecItem(label = "BUFFER LATENCY", value = "${signalPath.bufferLatencyMs} ms")
                SpecItem(label = "TRANSPORT", value = signalPath.transportBadge)
                SpecItem(label = "SHARING MODE", value = diagnostics.actualSharingMode)
            }

            Spacer(modifier = Modifier.height(30.dp))
        }
    }
}

@Composable
private fun TelemetryKvRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = TextTertiary,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.weight(0.38f)
        )
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.weight(0.62f)
        )
    }
}

@Composable
private fun TruthAuditCard(
    title: String,
    isVerified: Boolean,
    verifiedBadge: String,
    reason: String
) {
    val accent = if (isVerified) BitPerfectEmerald else Color(0xFFF87171)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(NoirSecondarySurface)
            .border(0.5.dp, if (isVerified) BitPerfectEmerald.copy(alpha = 0.4f) else GlassBorder, RoundedCornerShape(14.dp))
            .padding(12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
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
                        color = TextPrimary,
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
                color = TextSecondary,
                fontSize = 10.5.sp,
                lineHeight = 14.sp,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@Composable
private fun SignalNodeCard(
    icon: ImageVector,
    stageLabel: String,
    title: String,
    description: String,
    accentColor: Color,
    badge: String
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(NoirSecondarySurface)
            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stageLabel,
                        color = TextTertiary,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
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
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )

                Text(
                    text = description,
                    color = TextSecondary,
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
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.ArrowDownward,
            contentDescription = null,
            tint = ElectricCyan.copy(alpha = 0.7f),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun SpecItem(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            color = TextTertiary,
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans
        )
    }
}
