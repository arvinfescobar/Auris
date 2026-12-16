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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.audio.capabilities.BypassTruthState
import com.example.audio.capabilities.CapabilityClassification
import com.example.audio.capabilities.DeviceAudioCapabilityReport
import com.example.audio.capabilities.MeasurementProvenance
import com.example.audio.capabilities.ProvenancedValue
import com.example.audio.capabilities.UsbBitPerfectVerdict
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DeviceAudioCapabilitiesSheet(
    report: DeviceAudioCapabilityReport,
    onRefresh: () -> Unit,
    onOpenUsbAudioSheet: (() -> Unit)? = null,
    onOpenBluetoothSheet: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.pitchBlack,
        contentColor = palette.textPrimary,
        dragHandle = null,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("device_capabilities_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(palette.electricCyan.copy(alpha = 0.14f))
                            .border(1.dp, palette.electricCyan.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Memory,
                            contentDescription = "Device Audio Capabilities",
                            tint = palette.electricCyan,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Text(
                            text = "DEVICE AUDIO CAPABILITIES",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Hardware Output Inspector & Provenance Audit",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("capabilities_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh Capabilities",
                            tint = palette.electricCyan,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("capabilities_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Capabilities Inspector",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            // 1. Active Device Capability Summary + Anti-Chipmunk Output Adaptation
            InspectorSectionCard(
                icon = Icons.Default.GraphicEq,
                title = "DEVICE CAPABILITY SUMMARY",
                badgeText = report.summary.routeCategory,
                accentColor = palette.electricCyan,
                testTag = "capabilities_summary_card"
            ) {
                CapabilityKvRow("Active Output Route", report.summary.activeRouteLabel, highlight = true)
                CapabilityKvRow("Framework Reported", report.summary.frameworkReportedCapability)
                CapabilityKvRow("HAL Advertised Profile", report.summary.halProfileCapability)
                CapabilityKvRow("Opened Stream Config", report.summary.openedStreamConfig)
                CapabilityKvRow("Verified Final Output", report.summary.verifiedFinalOutput, highlight = true, highlightColor = palette.bitPerfectEmerald)
                CapabilityKvRow(
                    label = "Sample-Rate Conversion",
                    value = report.summary.srcDetail,
                    highlight = report.summary.srcActive,
                    highlightColor = palette.tubeAmber
                )
                CapabilityKvRow(
                    label = "Bit-Depth Dithering",
                    value = report.summary.ditheringDetail,
                    highlight = report.summary.ditheringActive,
                    highlightColor = palette.tubeAmber
                )

                HorizontalDivider(color = palette.glassBorder)

                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier
                            .size(16.dp)
                            .padding(top = 2.dp)
                    )
                    Text(
                        text = report.summary.antiChipmunkExplanation,
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            // 2. 7-Stage Pipeline Format Distinction
            InspectorSectionCard(
                icon = Icons.Default.Layers,
                title = "7-STAGE PIPELINE FORMAT DISTINCTION",
                badgeText = "NO CONFLATION",
                accentColor = palette.electricCyan,
                testTag = "capabilities_pipeline_distinction_card"
            ) {
                PipelineStageRow(1, "Source-File Resolution", report.pipelineDistinction.sourceFileResolution, palette.electricCyan)
                PipelineStageRow(2, "Decoder Output Format", report.pipelineDistinction.decoderOutputFormat, palette.electricCyan)
                PipelineStageRow(3, "Internal DSP Precision", report.pipelineDistinction.internalDspPrecision, palette.tubeAmber)
                PipelineStageRow(4, "Framework-Reported Caps", report.pipelineDistinction.frameworkReportedCapabilities, palette.textSecondary)
                PipelineStageRow(5, "Audio HAL Advertised Config", report.pipelineDistinction.halAdvertisedConfigurations, palette.textSecondary)
                PipelineStageRow(6, "Opened Stream Config", report.pipelineDistinction.successfullyOpenedStreamConfig, palette.electricCyan)
                PipelineStageRow(7, "Verified Final HW Output", report.pipelineDistinction.verifiedFinalHardwareOutput, palette.bitPerfectEmerald)
            }

            // 3. Internal Audio Hardware (Strict Separation from USB DAC)
            CollapsibleInspectorCard(
                icon = Icons.Default.PhoneAndroid,
                title = "INTERNAL AUDIO HARDWARE",
                subtitle = "${report.internalHardware.manufacturer} ${report.internalHardware.model} • ${report.internalHardware.androidVersion}",
                badgeText = "INTERNAL ONLY",
                accentColor = palette.electricCyan,
                initiallyExpanded = true,
                testTag = "capabilities_internal_hw_card"
            ) {
                CapabilityKvRow(
                    "Device / Board",
                    "${report.internalHardware.manufacturer} ${report.internalHardware.model} (${report.internalHardware.hardwareBoard})"
                )
                ProvenancedKvRow("SoC / Chipset", report.internalHardware.socChipset)
                ProvenancedKvRow("Internal Codec / DAC", report.internalHardware.internalCodecOrDac)
                ProvenancedKvRow("Audio HAL Profile", report.internalHardware.audioHalProfileInfo)
                CapabilityKvRow("Internal Speaker", report.internalHardware.speakerCapabilitiesSummary)
                CapabilityKvRow("3.5mm Wired Analog", report.internalHardware.wiredAnalogCapabilitiesSummary)
                ProvenancedKvRow("Max Internal PCM Depth", report.internalHardware.maxVerifiedPcmBitDepth)
                ProvenancedKvRow("Max Internal Sample Rate", report.internalHardware.maxVerifiedSampleRate)
            }

            // 4. MMAP & Transport Architecture Diagnostics
            CollapsibleInspectorCard(
                icon = Icons.Default.Tune,
                title = "MMAP & TRANSPORT ARCHITECTURE",
                subtitle = "AAudio NDK (${if (report.mmapArchitecture.nativeAAudioLoaded) "Loaded" else "Standby"}) • Mode: ${report.mmapArchitecture.actualSharingMode}",
                badgeText = report.mmapArchitecture.actualSharingMode,
                accentColor = if (report.mmapArchitecture.mmapActuallyUsed) palette.bitPerfectEmerald else palette.electricCyan,
                initiallyExpanded = true,
                testTag = "capabilities_mmap_card"
            ) {
                CapabilityKvRow("AAudio API Available", if (report.mmapArchitecture.aaudioAvailable) "True (API ${report.internalHardware.apiLevel})" else "False")
                CapabilityKvRow("Native libcinencci_aaudio", if (report.mmapArchitecture.nativeAAudioLoaded) "Loaded" else "Unavailable")
                ProvenancedKvRow("MMAP Availability", report.mmapArchitecture.mmapAvailable)
                CapabilityKvRow("MMAP Requested vs Used", "Req: ${report.mmapArchitecture.mmapRequested} • Used: ${report.mmapArchitecture.mmapActuallyUsed}")
                CapabilityKvRow("Sharing Mode", "Req Exclusive: ${report.mmapArchitecture.exclusiveRequested} • Granted: ${report.mmapArchitecture.actualSharingMode}")
                CapabilityKvRow(
                    "Opened Stream PCM",
                    if (report.mmapArchitecture.activeSampleRateHz > 0) {
                        "${report.mmapArchitecture.activeSampleRateHz} Hz • ${report.mmapArchitecture.activePcmFormat}"
                    } else {
                        "Idle"
                    }
                )
                CapabilityKvRow(
                    "AAudio Hardware Native",
                    if (report.mmapArchitecture.hardwareSampleRateHz > 0) {
                        "${report.mmapArchitecture.hardwareSampleRateHz} Hz • ${report.mmapArchitecture.hardwareFormatLabel}"
                    } else {
                        report.mmapArchitecture.hardwareFormatLabel
                    }
                )
                CapabilityKvRow("Active HAL Route", report.mmapArchitecture.activeHalRoute)
                CapabilityKvRow(
                    "Burst / Ring Buffer",
                    "${report.mmapArchitecture.framesPerBurst}f burst • ${report.mmapArchitecture.bufferSizeFrames}/${report.mmapArchitecture.bufferCapacityFrames}f"
                )
                if (report.mmapArchitecture.fallbackOccurred && !report.mmapArchitecture.fallbackReason.isNullOrBlank()) {
                    CapabilityKvRow(
                        label = "Fallback Reason",
                        value = report.mmapArchitecture.fallbackReason,
                        highlight = true,
                        highlightColor = palette.tubeAmber
                    )
                }
            }

            // 5. Android Mixer, Effects, OEM Enhancements & Digital Volume Bypass Truth Audit
            InspectorSectionCard(
                icon = Icons.Default.Shield,
                title = "MIXER, EFFECTS & VOLUME BYPASS AUDIT",
                badgeText = "TRUTH AUDIT",
                accentColor = palette.electricCyan,
                testTag = "capabilities_bypass_audit_card"
            ) {
                report.mixerEffectsBypass.entries.forEachIndexed { idx, entry ->
                    if (idx > 0) HorizontalDivider(color = palette.glassBorder)
                    BypassAuditRow(entry.title, entry.state, entry.summary, entry.technicalLimitationNote)
                }
            }

            // 6. External USB DAC Capabilities & 9-Stage Bit-Perfect Analysis
            val usb = report.usbDiagnostics
            val usbVerdictColor = when (usb.bitPerfectVerdict) {
                UsbBitPerfectVerdict.VERIFIED_BIT_PERFECT -> palette.bitPerfectEmerald
                UsbBitPerfectVerdict.BIT_PERFECT_CAPABILITY_AVAILABLE -> palette.electricCyan
                UsbBitPerfectVerdict.NOT_BIT_PERFECT -> palette.tubeAmber
                UsbBitPerfectVerdict.UNKNOWN_NOT_VERIFIABLE -> palette.textSecondary
            }
            CollapsibleInspectorCard(
                icon = Icons.Default.Usb,
                title = "EXTERNAL USB DAC & BIT-PERFECT CHECK",
                subtitle = if (usb.isConnected) "${usb.deviceName} (${usb.usbVendorProductIds})" else "No External USB DAC Connected",
                badgeText = usb.bitPerfectVerdict.label,
                accentColor = usbVerdictColor,
                initiallyExpanded = usb.isConnected,
                testTag = "capabilities_usb_card"
            ) {
                CapabilityKvRow("USB Device", usb.deviceName, highlight = usb.isConnected)
                CapabilityKvRow("Vendor : Product ID", usb.usbVendorProductIds)
                ProvenancedKvRow("USB Audio Class", usb.usbAudioClassSummary)
                CapabilityKvRow("USB Interfaces", usb.usbInterfaceDetails)
                if (usb.descriptorExceedsHalNotice != null) {
                    CapabilityKvRow(
                        label = "USB vs HAL Ceiling",
                        value = usb.descriptorExceedsHalNotice,
                        highlight = true,
                        highlightColor = palette.tubeAmber
                    )
                }
                HorizontalDivider(color = palette.glassBorder)
                Text(
                    text = "USB DESCRIPTOR HARDWARE CAPABILITIES",
                    color = palette.electricCyan,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.8.sp
                )
                ProvenancedKvRow("Descriptor Bit Depths", usb.usbDescriptorHardwareBitDepths)
                ProvenancedKvRow("Descriptor Sample Rates", usb.usbDescriptorHardwareRates)
                ProvenancedKvRow("Descriptor Channels", usb.usbDescriptorHardwareChannels)
                HorizontalDivider(color = palette.glassBorder)
                Text(
                    text = "ANDROID USB HAL VERIFIED CAPABILITIES",
                    color = palette.textTertiary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.8.sp
                )
                ProvenancedKvRow("HAL Bit Depths", usb.supportedBitDepths)
                ProvenancedKvRow("HAL Sample Rates", usb.supportedSampleRates)
                ProvenancedKvRow("HAL Channels", usb.supportedChannels)
                ProvenancedKvRow("Negotiated Output", usb.negotiatedOutputFormat)
                ProvenancedKvRow("Native DSD / DoP", usb.nativeDsdSupport)
                CapabilityKvRow(
                    label = "PCM Conversion Check",
                    value = usb.pcmConversionReason,
                    highlight = usb.pcmConversionNeeded,
                    highlightColor = palette.tubeAmber
                )
                CapabilityKvRow("Final Verdict", usb.bitPerfectVerdict.label, highlight = true, highlightColor = usbVerdictColor)
                Text(
                    text = usb.summaryExplanation,
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = PlusJakartaSans
                )

                if (usb.bitPerfectPipelineStages.isNotEmpty()) {
                    HorizontalDivider(color = palette.glassBorder)
                    Text(
                        text = "9-STAGE BIT-PERFECT CHECKLIST",
                        color = palette.electricCyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    usb.bitPerfectPipelineStages.forEach { stage ->
                        val stColor = when (stage.passesBitPerfect) {
                            true -> palette.bitPerfectEmerald
                            false -> palette.tubeAmber
                            null -> palette.textTertiary
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.secondarySurface)
                                .border(0.5.dp, stColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 10.dp, vertical = 7.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = "${stage.stageNumber}. ${stage.stageName}",
                                    color = palette.textPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans
                                )
                                Text(
                                    text = stage.value,
                                    color = palette.textSecondary,
                                    fontSize = 10.5.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                            ClassificationPill(stage.status)
                        }
                    }
                }

                if (onOpenUsbAudioSheet != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.electricCyan.copy(alpha = 0.14f))
                            .border(1.dp, palette.electricCyan.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clickable { onOpenUsbAudioSheet() }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("capabilities_open_usb_sheet_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "OPEN FULL USB DAC AUDIO ENGINE SHEET",
                            color = palette.electricCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // 7. Bluetooth Audio Capabilities & Honest Range/Stability
            val bt = report.bluetoothDiagnostics
            CollapsibleInspectorCard(
                icon = Icons.Default.Bluetooth,
                title = "BLUETOOTH AUDIO & RANGE TRUTH",
                subtitle = if (bt.isConnected) "${bt.deviceName} • ${bt.negotiatedCodec.value}" else "No Bluetooth Audio Sink Connected",
                badgeText = if (bt.isConnected) bt.negotiatedCodec.classification.label else "DISCONNECTED",
                accentColor = if (bt.isConnected) palette.electricCyan else palette.textDisabled,
                initiallyExpanded = bt.isConnected,
                testTag = "capabilities_bluetooth_card"
            ) {
                CapabilityKvRow("Connected Device", bt.deviceName, highlight = bt.isConnected)
                ProvenancedKvRow("Bluetooth Spec Version", bt.bluetoothVersion)
                ProvenancedKvRow("Supported Profiles", bt.supportedProfiles)
                ProvenancedKvRow("Available Codecs", bt.availableCodecs)
                ProvenancedKvRow("Negotiated Codec", bt.negotiatedCodec)
                ProvenancedKvRow("Sample Rate", bt.sampleRate)
                ProvenancedKvRow("Bit Depth", bt.bitDepth)
                ProvenancedKvRow("Bitrate", bt.bitrate)
                ProvenancedKvRow("Channel Mode", bt.channelMode)
                ProvenancedKvRow("PHY / Link Quality", bt.phyAndConnectionQuality)

                if (bt.rangeAndStabilityFactors.isNotEmpty()) {
                    HorizontalDivider(color = palette.glassBorder)
                    Text(
                        text = "RANGE & WIRELESS STABILITY FACTORS",
                        color = palette.electricCyan,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = bt.rangeAndStabilitySummary,
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        lineHeight = 15.sp,
                        fontFamily = PlusJakartaSans
                    )
                    bt.rangeAndStabilityFactors.forEach { factor ->
                        Text(
                            text = "- $factor",
                            color = palette.textTertiary,
                            fontSize = 10.5.sp,
                            lineHeight = 14.5.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                if (onOpenBluetoothSheet != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.electricCyan.copy(alpha = 0.14f))
                            .border(1.dp, palette.electricCyan.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                            .clickable { onOpenBluetoothSheet() }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("capabilities_open_bt_sheet_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "OPEN BLUETOOTH CONNECTION INSPECTOR",
                            color = palette.electricCyan,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // 8. Analog Audio Quality Specs (Strict No-Fabrication Rule)
            CollapsibleInspectorCard(
                icon = Icons.Default.CheckCircle,
                title = "ANALOG AUDIO QUALITY SPECIFICATIONS",
                subtitle = "THD+N, SNR, Dynamic Range, Output Power & Impedance",
                badgeText = "STRICT PROVENANCE",
                accentColor = palette.tubeAmber,
                initiallyExpanded = false,
                testTag = "capabilities_quality_specs_card"
            ) {
                Text(
                    text = report.audioQualitySpecs.disclaimer,
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = PlusJakartaSans
                )
                HorizontalDivider(color = palette.glassBorder)
                report.audioQualitySpecs.metrics.forEach { metric ->
                    val provColor = when (metric.provenance) {
                        MeasurementProvenance.NOT_EXPOSED -> palette.textTertiary
                        MeasurementProvenance.CINENCCI_MEASUREMENT -> palette.bitPerfectEmerald
                        MeasurementProvenance.INDEPENDENT_LAB_MEASUREMENT -> palette.electricCyan
                        MeasurementProvenance.MANUFACTURER_SPECIFICATION -> palette.tubeAmber
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = metric.metricName,
                                color = palette.textPrimary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                            Text(
                                text = "${metric.value} • ${metric.provenance.label}",
                                color = provColor,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                        if (metric.note.isNotBlank()) {
                            Text(
                                text = metric.note,
                                color = palette.textTertiary,
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun InspectorSectionCard(
    icon: ImageVector,
    title: String,
    badgeText: String,
    accentColor: Color,
    testTag: String,
    content: @Composable () -> Unit
) {
    val palette = CinencciColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(16.dp),
                accentColor = accentColor
            )
            .padding(14.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = title,
                    color = accentColor,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.8.sp
                )
            }
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(accentColor.copy(alpha = 0.14f))
                    .border(0.5.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(100.dp))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = badgeText,
                    color = accentColor,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }
        content()
    }
}

@Composable
private fun CollapsibleInspectorCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    badgeText: String,
    accentColor: Color,
    initiallyExpanded: Boolean,
    testTag: String,
    content: @Composable () -> Unit
) {
    val palette = CinencciColors
    var expanded by remember { mutableStateOf(initiallyExpanded) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(16.dp),
                accentColor = accentColor
            )
            .padding(14.dp)
            .testTag(testTag),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        color = accentColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    Text(
                        text = subtitle,
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(100.dp))
                        .background(accentColor.copy(alpha = 0.14f))
                        .border(0.5.dp, accentColor.copy(alpha = 0.5f), RoundedCornerShape(100.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badgeText,
                        color = accentColor,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
                Text(
                    text = if (expanded) "HIDE" else "DETAILS",
                    color = palette.textTertiary,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }
        if (expanded) {
            HorizontalDivider(color = palette.glassBorder)
            content()
        }
    }
}

@Composable
private fun PipelineStageRow(stage: Int, label: String, value: String, accentColor: Color) {
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(10.dp),
                tintColor = palette.secondarySurface,
                tintAlpha = if (palette.isDark) 0.58f else 0.68f,
                accentColor = accentColor,
                borderWidth = 0.75.dp
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            modifier = Modifier
                .defaultMinSize(minWidth = 22.dp, minHeight = 22.dp)
                .clip(CircleShape)
                .background(accentColor.copy(alpha = 0.16f))
                .border(0.5.dp, accentColor.copy(alpha = 0.5f), CircleShape)
                .padding(horizontal = 4.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = stage.toString(),
                color = accentColor,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = label,
                color = palette.textTertiary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans
            )
            Text(
                text = value,
                color = palette.textPrimary,
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@Composable
private fun CapabilityKvRow(
    label: String,
    value: String,
    highlight: Boolean = false,
    highlightColor: Color = Color.Unspecified
) {
    val palette = CinencciColors
    val resolvedHighlight = if (highlightColor == Color.Unspecified) palette.electricCyan else highlightColor
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
            fontFamily = PlusJakartaSans,
            modifier = Modifier
                .weight(0.4f)
                .padding(end = 8.dp)
        )
        Text(
            text = value,
            color = if (highlight) resolvedHighlight else palette.textPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.6f)
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProvenancedKvRow(label: String, pv: ProvenancedValue) {
    val palette = CinencciColors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = label,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.padding(end = 8.dp)
            )
            ClassificationPill(pv.classification)
        }
        Text(
            text = pv.value,
            color = palette.textPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans
        )
        if (pv.detail.isNotBlank()) {
            Text(
                text = pv.detail,
                color = palette.textTertiary,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@Composable
private fun ClassificationPill(classification: CapabilityClassification) {
    val palette = CinencciColors
    val color = when (classification) {
        CapabilityClassification.VERIFIED_OUTPUT -> palette.bitPerfectEmerald
        CapabilityClassification.SUCCESSFULLY_OPENED,
        CapabilityClassification.FRAMEWORK_REPORTED,
        CapabilityClassification.HAL_ADVERTISED -> palette.electricCyan
        CapabilityClassification.MANUFACTURER_SPECIFIED -> palette.tubeAmber
        CapabilityClassification.UNSUPPORTED -> palette.errorRed
        CapabilityClassification.NOT_EXPOSED,
        CapabilityClassification.UNKNOWN -> palette.textTertiary
    }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(100.dp))
            .background(color.copy(alpha = 0.14f))
            .border(0.5.dp, color.copy(alpha = 0.45f), RoundedCornerShape(100.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp)
    ) {
        Text(
            text = classification.label,
            color = color,
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun BypassAuditRow(
    title: String,
    state: BypassTruthState,
    summary: String,
    limitationNote: String
) {
    val palette = CinencciColors
    val badgeColor = when (state) {
        BypassTruthState.VERIFIED_EFFECTIVE -> palette.bitPerfectEmerald
        BypassTruthState.ACCEPTED_BY_SYSTEM -> palette.electricCyan
        BypassTruthState.REQUESTED -> palette.tubeAmber
        BypassTruthState.NOT_SUPPORTED -> palette.errorRed
        BypassTruthState.NOT_EXPOSED,
        BypassTruthState.UNKNOWN -> palette.textTertiary
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = palette.textPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(100.dp))
                    .background(badgeColor.copy(alpha = 0.14f))
                    .border(0.5.dp, badgeColor.copy(alpha = 0.5f), RoundedCornerShape(100.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(
                    text = state.label,
                    color = badgeColor,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }
        }
        Text(
            text = summary,
            color = palette.textSecondary,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            fontFamily = PlusJakartaSans
        )
        Text(
            text = limitationNote,
            color = palette.textTertiary,
            fontSize = 10.sp,
            lineHeight = 14.sp,
            fontFamily = PlusJakartaSans
        )
    }
}
