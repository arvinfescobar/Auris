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
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.UsbOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.capabilities.UsbBitPerfectVerdict
import com.example.audio.capabilities.UsbCapabilityDiagnostics
import com.example.audio.engine.AudioEngineDiagnostics
import com.example.audio.usb.GenericDriverConnectionStatus
import com.example.audio.usb.GenericDriverDiagnostics
import com.example.audio.usb.UsbAudioDeviceInfo
import com.example.audio.usb.UsbBitPerfectStatus
import com.example.ui.theme.AurisColors
import com.example.ui.theme.PlusJakartaSans
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UsbAudioSheet(
    usbDeviceInfo: UsbAudioDeviceInfo,
    diagnostics: AudioEngineDiagnostics = AudioEngineDiagnostics(),
    usbDiagnostics: UsbCapabilityDiagnostics? = null,
    isBitPerfectSettingEnabled: Boolean = true,
    onToggleBitPerfect: (Boolean) -> Unit = {},
    onRestoreUnityVolume: () -> Unit = {},
    genericDiagnostics: GenericDriverDiagnostics = GenericDriverDiagnostics(),
    isGenericDriverSelected: Boolean = false,
    isGenericUsbHardwareVolumeEnabled: Boolean = false,
    onToggleGenericHardwareVolume: (Boolean) -> Unit = {},
    onRequestUsbPermission: () -> Unit = {},
    onClearGenericDiagnosticLog: () -> Unit = {},
    onRefresh: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = AurisColors
    val clipboardManager = LocalClipboardManager.current
    var logCopied by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val statusColor = when (usbDeviceInfo.bitPerfectStatus) {
        UsbBitPerfectStatus.USB_BIT_PERFECT,
        UsbBitPerfectStatus.USB_GENERIC_BIT_PERFECT -> palette.bitPerfectEmerald
        UsbBitPerfectStatus.USB_GENERIC_DSP,
        UsbBitPerfectStatus.USB_STANDARD -> palette.electricCyan
        UsbBitPerfectStatus.USB_BIT_PERFECT_FALLBACK,
        UsbBitPerfectStatus.USB_GENERIC_PERMISSION_NEEDED -> palette.tubeAmber
        UsbBitPerfectStatus.USB_BIT_PERFECT_UNAVAILABLE -> palette.errorRed
        UsbBitPerfectStatus.USB_DISCONNECTED -> palette.textDisabled
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.pitchBlack,
        contentColor = palette.textPrimary,
        dragHandle = null,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("usb_audio_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Header Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(statusColor.copy(alpha = 0.15f))
                            .border(1.dp, statusColor.copy(alpha = 0.45f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (usbDeviceInfo.isConnected) Icons.Default.Usb else Icons.Default.UsbOff,
                            contentDescription = "USB DAC Audio Engine",
                            tint = statusColor,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "USB DAC AUDIO ENGINE",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Android AudioMixerAttributes & HAL Inspector",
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
                            .testTag("usb_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = "Refresh USB DAC State",
                            tint = palette.electricCyan,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("usb_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close USB DAC Inspector",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            // Connected / Disconnected Status Card
            if (usbDeviceInfo.isConnected) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aurisGlassPanel(
                            shape = RoundedCornerShape(16.dp),
                            accentColor = statusColor,
                            borderColor = statusColor.copy(alpha = 0.55f)
                        )
                        .padding(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Column(modifier = Modifier.padding(end = 8.dp)) {
                                Text(
                                    text = listOfNotNull(
                                        usbDeviceInfo.manufacturerName,
                                        usbDeviceInfo.productName
                                    ).distinct().joinToString(" "),
                                    color = palette.textPrimary,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                                Text(
                                    text = "${usbDeviceInfo.deviceTypeLabel} • ${usbDeviceInfo.usbIdsFormatted}",
                                    color = palette.textTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .aurisGlassPanel(
                                        shape = RoundedCornerShape(100.dp),
                                        tintColor = statusColor,
                                        tintAlpha = 0.16f,
                                        accentColor = statusColor,
                                        borderColor = statusColor.copy(alpha = 0.55f)
                                    )
                                    .padding(horizontal = 9.dp, vertical = 4.dp)
                                    .testTag("usb_status_badge")
                            ) {
                                Text(
                                    text = usbDeviceInfo.bitPerfectStatus.label,
                                    color = statusColor,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }

                        Text(
                            text = usbDeviceInfo.statusReason,
                            color = palette.textSecondary,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp,
                            fontFamily = PlusJakartaSans
                        )

                        // Quick remediation chips if DSP or software volume blocks Bit-Perfect
                        if (!usbDeviceInfo.isSoftwareVolumeBypassed || !isBitPerfectSettingEnabled) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                if (!usbDeviceInfo.isSoftwareVolumeBypassed) {
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 36.dp)
                                            .aurisGlassPanel(
                                                shape = RoundedCornerShape(100.dp),
                                                tintColor = palette.tubeAmber,
                                                tintAlpha = 0.18f,
                                                accentColor = palette.tubeAmber,
                                                borderColor = palette.tubeAmber.copy(alpha = 0.6f)
                                            )
                                            .clickable { onRestoreUnityVolume() }
                                            .padding(horizontal = 12.dp, vertical = 6.dp)
                                            .testTag("usb_restore_unity_button"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Lock 0.0 dBFS Unity Volume",
                                            color = palette.tubeAmber,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }
                                if (!isBitPerfectSettingEnabled) {
                                    Box(
                                        modifier = Modifier
                                            .heightIn(min = 36.dp)
                                            .aurisGlassPanel(
                                                shape = RoundedCornerShape(100.dp),
                                                tintColor = palette.electricCyan,
                                                tintAlpha = 0.18f,
                                                borderColor = palette.electricCyan.copy(alpha = 0.6f)
                                            )
                                            .clickable { onToggleBitPerfect(true) }
                                            .padding(horizontal = 12.dp, vertical = 6.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "Enable USB Bit-Perfect",
                                            color = palette.electricCyan,
                                            fontSize = 10.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aurisGlassPanel(shape = RoundedCornerShape(16.dp))
                        .padding(18.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.UsbOff,
                            contentDescription = null,
                            tint = palette.textDisabled,
                            modifier = Modifier.size(32.dp)
                        )
                        Text(
                            text = "No USB DAC Connected",
                            color = palette.textSecondary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = "Connect a USB-C DAC or OTG USB audio interface to inspect AudioMixerAttributes and enable Android 14+ BIT_PERFECT playback.",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }

            // Live Stream & Mixer Behavior Telemetry
            Text(
                text = "VERIFIED USB STREAM & MIXER TELEMETRY",
                color = palette.electricCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aurisGlassPanel(shape = RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    UsbInfoRow(
                        label = "Android OS / API",
                        value = "Android ${usbDeviceInfo.androidReleaseVersion} (API ${usbDeviceInfo.androidApiLevel})"
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    UsbInfoRow(
                        label = "Requested Mixer Behavior",
                        value = usbDeviceInfo.requestedMixerBehavior
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    UsbInfoRow(
                        label = "Actual Mixer Behavior",
                        value = usbDeviceInfo.actualMixerBehavior,
                        highlight = usbDeviceInfo.bitPerfectStatus == UsbBitPerfectStatus.USB_BIT_PERFECT,
                        highlightColor = palette.bitPerfectEmerald
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    UsbInfoRow(
                        label = "Active Output Stream",
                        value = if (usbDeviceInfo.activeOutputSampleRate > 0) {
                            "${usbDeviceInfo.activeOutputSampleRate} Hz • ${usbDeviceInfo.activeOutputEncodingLabel} • ${usbDeviceInfo.activeOutputChannels}ch"
                        } else {
                            "Idle (No active stream)"
                        }
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    UsbInfoRow(
                        label = "Routing & API Backend",
                        value = if (usbDeviceInfo.isConnected) {
                            "${diagnostics.audioApi} -> ${if (usbDeviceInfo.isRoutingToUsb) usbDeviceInfo.productName else diagnostics.actualOutputDevice}"
                        } else {
                            diagnostics.actualOutputDevice
                        }
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    UsbInfoRow(
                        label = "In-App DSP / Stems",
                        value = if (usbDeviceInfo.isDspBypassed) "Bypassed (Unmodified)" else "Active (Overrides BIT_PERFECT)",
                        highlight = !usbDeviceInfo.isDspBypassed,
                        highlightColor = palette.tubeAmber
                    )
                    HorizontalDivider(color = palette.glassBorder)
                    UsbInfoRow(
                        label = "USB Hardware Volume",
                        value = if (usbDeviceInfo.isSoftwareVolumeBypassed) "0.0 dBFS Unity Lock (Hardware Control)" else "Attenuated (Overrides BIT_PERFECT)",
                        highlight = !usbDeviceInfo.isSoftwareVolumeBypassed,
                        highlightColor = palette.tubeAmber
                    )
                    if (!usbDeviceInfo.errorOrFallbackReason.isNullOrBlank()) {
                        HorizontalDivider(color = palette.glassBorder)
                        UsbInfoRow(
                            label = "Status / Fallback Reason",
                            value = usbDeviceInfo.errorOrFallbackReason,
                            highlight = true,
                            highlightColor = palette.tubeAmber
                        )
                    }
                }
            }

            // USB Descriptor Hardware Capabilities vs Android USB HAL Verified Capabilities
            Text(
                text = "ANDROID USB HAL & HARDWARE DESCRIPTORS",
                color = palette.electricCyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 1.sp
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aurisGlassPanel(shape = RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!usbDeviceInfo.isConnected) {
                        Text(
                            text = "Connect a USB DAC to query getSupportedMixerAttributes() and raw UAC hardware descriptors.",
                            color = palette.textTertiary,
                            fontSize = 11.5.sp,
                            fontFamily = PlusJakartaSans
                        )
                    } else {
                        if (usbDiagnostics?.descriptorExceedsHalNotice != null) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.tubeAmber.copy(alpha = 0.14f))
                                    .border(0.5.dp, palette.tubeAmber.copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = palette.tubeAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = usbDiagnostics.descriptorExceedsHalNotice,
                                    color = palette.tubeAmber,
                                    fontSize = 11.sp,
                                    lineHeight = 15.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }

                        if (usbDiagnostics != null) {
                            Text(
                                text = "USB DESCRIPTOR HARDWARE CAPABILITIES",
                                color = palette.electricCyan,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans,
                                letterSpacing = 0.8.sp
                            )
                            UsbInfoRow(label = "UAC Descriptor Rates", value = usbDiagnostics.usbDescriptorHardwareRates.value)
                            UsbInfoRow(label = "UAC Descriptor Depths", value = usbDiagnostics.usbDescriptorHardwareBitDepths.value)
                            UsbInfoRow(label = "UAC Descriptor Channels", value = usbDiagnostics.usbDescriptorHardwareChannels.value)
                            HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(vertical = 2.dp))
                        }

                        Text(
                            text = "ANDROID USB HAL VERIFIED CAPABILITIES (AudioDeviceInfo)",
                            color = palette.textTertiary,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 0.8.sp
                        )
                        val ratesStr = if (usbDeviceInfo.supportedSampleRates.isNotEmpty()) {
                            usbDeviceInfo.supportedSampleRates.joinToString(", ") {
                                if (it % 1000 == 0) "${it / 1000}k" else String.format(Locale.US, "%.1fk", it / 1000.0)
                            }
                        } else {
                            "Device-determined"
                        }
                        val encsStr = if (usbDeviceInfo.supportedEncodingLabels.isNotEmpty()) {
                            usbDeviceInfo.supportedEncodingLabels.joinToString(", ")
                        } else {
                            "Standard PCM"
                        }
                        UsbInfoRow(label = "HAL Sample Rates", value = ratesStr)
                        UsbInfoRow(label = "HAL PCM Encodings", value = encsStr)

                        if (usbDeviceInfo.supportedMixerConfigs.isEmpty()) {
                            HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(vertical = 4.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Warning,
                                    contentDescription = null,
                                    tint = palette.tubeAmber,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (usbDeviceInfo.androidApiLevel < 34) {
                                        "getSupportedMixerAttributes() requires Android 14 (API 34+)."
                                    } else {
                                        "Vendor Audio HAL returned 0 AudioMixerAttributes entries for this USB endpoint."
                                    },
                                    color = palette.textSecondary,
                                    fontSize = 11.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        } else {
                            HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "Queried Mixer Configurations (${usbDeviceInfo.supportedMixerConfigs.size}):",
                                color = palette.textTertiary,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            usbDeviceInfo.supportedMixerConfigs.take(12).forEach { cfg ->
                                val isBp = cfg.mixerBehaviorLabel == "BIT_PERFECT"
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.secondarySurface)
                                        .border(
                                            0.5.dp,
                                            if (isBp) palette.bitPerfectEmerald.copy(alpha = 0.45f) else palette.glassBorder,
                                            RoundedCornerShape(10.dp)
                                        )
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "${cfg.sampleRate} Hz • ${cfg.encodingLabel} • ${cfg.channelLabel}",
                                        color = palette.textPrimary,
                                        fontSize = 11.sp,
                                        fontFamily = PlusJakartaSans,
                                        modifier = Modifier.padding(end = 8.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(100.dp))
                                            .background(if (isBp) palette.bitPerfectEmerald.copy(alpha = 0.16f) else palette.interactiveSurface)
                                            .padding(horizontal = 7.dp, vertical = 2.dp)
                                    ) {
                                        Text(
                                            text = cfg.mixerBehaviorLabel,
                                            color = if (isBp) palette.bitPerfectEmerald else palette.textSecondary,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // USB Audio Class Descriptor, DSD & 9-Stage Bit-Perfect Analysis
            if (usbDiagnostics != null) {
                Text(
                    text = "USB AUDIO CLASS & 9-STAGE CHECKLIST",
                    color = palette.electricCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )

                val verdictColor = when (usbDiagnostics.bitPerfectVerdict) {
                    UsbBitPerfectVerdict.VERIFIED_BIT_PERFECT -> palette.bitPerfectEmerald
                    UsbBitPerfectVerdict.BIT_PERFECT_CAPABILITY_AVAILABLE -> palette.electricCyan
                    UsbBitPerfectVerdict.NOT_BIT_PERFECT -> palette.tubeAmber
                    UsbBitPerfectVerdict.UNKNOWN_NOT_VERIFIABLE -> palette.textSecondary
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aurisGlassPanel(shape = RoundedCornerShape(16.dp))
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        UsbInfoRow(
                            label = "Bit-Perfect Verdict",
                            value = usbDiagnostics.bitPerfectVerdict.label,
                            highlight = true,
                            highlightColor = verdictColor
                        )
                        HorizontalDivider(color = palette.glassBorder)
                        UsbInfoRow(
                            label = "USB Audio Class",
                            value = usbDiagnostics.usbAudioClassSummary.value
                        )
                        HorizontalDivider(color = palette.glassBorder)
                        UsbInfoRow(
                            label = "USB Interfaces",
                            value = usbDiagnostics.usbInterfaceDetails
                        )
                        HorizontalDivider(color = palette.glassBorder)
                        UsbInfoRow(
                            label = "Native DSD / DoP",
                            value = usbDiagnostics.nativeDsdSupport.value
                        )
                        HorizontalDivider(color = palette.glassBorder)
                        UsbInfoRow(
                            label = "PCM Conversion Check",
                            value = usbDiagnostics.pcmConversionReason,
                            highlight = usbDiagnostics.pcmConversionNeeded,
                            highlightColor = palette.tubeAmber
                        )

                        if (usbDiagnostics.bitPerfectPipelineStages.isNotEmpty()) {
                            HorizontalDivider(color = palette.glassBorder)
                            usbDiagnostics.bitPerfectPipelineStages.forEach { stage ->
                                val stColor = when (stage.passesBitPerfect) {
                                    true -> palette.bitPerfectEmerald
                                    false -> palette.tubeAmber
                                    null -> palette.textTertiary
                                }
                                FlowRow(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(palette.secondarySurface)
                                        .border(0.5.dp, stColor.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Column(modifier = Modifier.padding(end = 8.dp)) {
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
                                    Text(
                                        text = stage.status.label,
                                        color = stColor,
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = PlusJakartaSans
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Generic Driver (libusb UAC1 / UAC2 / UAC3) Control & Trace Log
            if (isGenericDriverSelected ||
                genericDiagnostics.isUsbDacAttached ||
                genericDiagnostics.diagnosticTraceLog.isNotBlank()
            ) {
                val genericColor = when (genericDiagnostics.status) {
                    GenericDriverConnectionStatus.STREAMING_BIT_PERFECT,
                    GenericDriverConnectionStatus.READY -> palette.bitPerfectEmerald
                    GenericDriverConnectionStatus.STREAMING_WITH_DSP -> palette.electricCyan
                    GenericDriverConnectionStatus.PERMISSION_REQUIRED,
                    GenericDriverConnectionStatus.PERMISSION_DENIED -> palette.tubeAmber
                    GenericDriverConnectionStatus.OPEN_ERROR -> palette.errorRed
                    GenericDriverConnectionStatus.NO_USB_DAC -> palette.textSecondary
                }

                Text(
                    text = "GENERIC DRIVER (LIBUSB UAC 1 / 2 / 3) & TRACE LOG",
                    color = palette.electricCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aurisGlassPanel(
                            shape = RoundedCornerShape(16.dp),
                            accentColor = genericColor,
                            borderColor = genericColor.copy(alpha = 0.45f)
                        )
                        .padding(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        UsbInfoRow(
                            label = "Generic Driver Status",
                            value = genericDiagnostics.status.label,
                            highlight = true,
                            highlightColor = genericColor
                        )
                        HorizontalDivider(color = palette.glassBorder)
                        UsbInfoRow(
                            label = "USB Device / Chipset",
                            value = buildString {
                                append(genericDiagnostics.deviceName)
                                if (genericDiagnostics.vidPidFormatted != "—") {
                                    append(" (${genericDiagnostics.vidPidFormatted})")
                                }
                                if (genericDiagnostics.isKtMicroChipDetected) {
                                    append(" • KT02H20 Quirk Active")
                                }
                            }
                        )
                        HorizontalDivider(color = palette.glassBorder)
                        UsbInfoRow(
                            label = "USB Audio Class & Speed",
                            value = "${genericDiagnostics.uacVersionLabel} • ${genericDiagnostics.usbSpeedLabel}"
                        )
                        if (genericDiagnostics.isStreaming || genericDiagnostics.activeSampleRateHz > 0) {
                            HorizontalDivider(color = palette.glassBorder)
                            UsbInfoRow(
                                label = "Active UAC Endpoint",
                                value = "Alt ${genericDiagnostics.activeAltSetting} • ${genericDiagnostics.activeSampleRateHz} Hz • ${genericDiagnostics.activeBitResolution}-bit (${genericDiagnostics.activeSubslotBytes}B subslot) • ${genericDiagnostics.activeChannels}ch"
                            )
                            HorizontalDivider(color = palette.glassBorder)
                            UsbInfoRow(
                                label = "Isochronous Clock & URBs",
                                value = "${if (genericDiagnostics.isAsyncFeedbackActive) "Async Feedback" else "Adaptive/Sync"} • ${genericDiagnostics.isoCompleted} ok / ${genericDiagnostics.isoErrors} err / ${genericDiagnostics.underrunCount} xruns • ~${genericDiagnostics.estimatedLatencyMs} ms"
                            )
                        }

                        if (genericDiagnostics.isUsbDacAttached && !genericDiagnostics.hasUsbPermission) {
                            HorizontalDivider(color = palette.glassBorder)
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .aurisGlassPanel(
                                        shape = RoundedCornerShape(12.dp),
                                        tintColor = palette.tubeAmber,
                                        tintAlpha = 0.22f,
                                        accentColor = palette.tubeAmber,
                                        borderColor = palette.tubeAmber.copy(alpha = 0.65f)
                                    )
                                    .clickable { onRequestUsbPermission() }
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                                    .testTag("usb_grant_permission_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Grant USB Host Permission",
                                    color = palette.tubeAmber,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }

                        HorizontalDivider(color = palette.glassBorder)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                Text(
                                    text = "USB Feature Unit Hardware Volume",
                                    color = palette.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans
                                )
                                Text(
                                    text = if (genericDiagnostics.hasHardwareVolumeControl) {
                                        "Supported on attached DAC (keeps PCM words bit-exact)"
                                    } else {
                                        "Uses UAC Feature Unit 0x0A SET_CUR gain when supported"
                                    },
                                    color = palette.textTertiary,
                                    fontSize = 10.5.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                            Switch(
                                checked = isGenericUsbHardwareVolumeEnabled,
                                onCheckedChange = onToggleGenericHardwareVolume,
                                modifier = Modifier.testTag("usb_hw_volume_switch")
                            )
                        }

                        HorizontalDivider(color = palette.glassBorder)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "USB Diagnostic Trace Log",
                                color = palette.textSecondary,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = genericDiagnostics.diagnosticTraceLog.isNotBlank()) {
                                            clipboardManager.setText(AnnotatedString(genericDiagnostics.diagnosticTraceLog))
                                            logCopied = true
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                        .testTag("usb_copy_trace_log_button"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ContentCopy,
                                        contentDescription = "Copy USB Diagnostic Trace Log",
                                        tint = palette.electricCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (logCopied) "Copied" else "Copy",
                                        color = palette.electricCyan,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = PlusJakartaSans
                                    )
                                }
                                Row(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable(enabled = genericDiagnostics.diagnosticTraceLog.isNotBlank()) {
                                            onClearGenericDiagnosticLog()
                                            logCopied = false
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp)
                                        .testTag("usb_clear_trace_log_button"),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "Clear USB Diagnostic Trace Log",
                                        tint = palette.textTertiary,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Clear",
                                        color = palette.textTertiary,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = PlusJakartaSans
                                    )
                                }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 64.dp, max = 180.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(palette.secondarySurface)
                                .border(0.5.dp, palette.glassBorder, RoundedCornerShape(10.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                                .testTag("usb_trace_log_box")
                        ) {
                            SelectionContainer {
                                Text(
                                    text = genericDiagnostics.diagnosticTraceLog.ifBlank {
                                        "No libusb Generic Driver trace entries yet. Select Generic Driver and tap Play to capture descriptor, altsetting, and isochronous logs."
                                    },
                                    color = palette.textSecondary,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }
                }
            }

            // Safety & Architecture Clarification Card
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aurisGlassPanel(shape = RoundedCornerShape(16.dp))
                    .padding(14.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(18.dp)
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Official Android AudioMixerAttributes Architecture",
                            color = palette.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = "Auris uses Android's official MIXER_BEHAVIOR_BIT_PERFECT API on API 34+ while preserving system alarms, calls, and unplug safety. Status switches to USB BIT-PERFECT only when verified by Android's mixer listener; internal AAudio MMAP Exclusive remains separate.",
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun UsbInfoRow(
    label: String,
    value: String,
    highlight: Boolean = false,
    highlightColor: Color = Color.Unspecified
) {
    val palette = AurisColors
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
                .weight(0.42f)
                .padding(end = 8.dp)
        )
        Text(
            text = value,
            color = if (highlight) resolvedHighlight else palette.textPrimary,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.58f)
        )
    }
}
