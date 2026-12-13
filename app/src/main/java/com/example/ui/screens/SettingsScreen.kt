package com.example.ui.screens

import android.content.Intent
import android.provider.Settings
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.VolumeUp
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.AllInclusive
import androidx.compose.material.icons.outlined.AltRoute
import androidx.compose.material.icons.outlined.Brightness6
import androidx.compose.material.icons.outlined.DeveloperBoard
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.HighQuality
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.RuleFolder
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shuffle
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.decoder.AndeBenchmarkEngine
import com.example.audio.decoder.AndeBenchmarkReport
import com.example.audio.engine.AdaptiveNoiseShapingMode
import com.example.audio.engine.AppThemeMode
import com.example.audio.engine.AudioEngineDiagnostics
import com.example.audio.engine.AudioRoutingPreference
import com.example.audio.engine.AudiophileSettings
import com.example.audio.engine.DsdPlaybackMode
import com.example.audio.engine.LatencyProfile
import com.example.audio.engine.OutputEngineType
import com.example.audio.engine.PlaybackStatusPresentation
import com.example.audio.engine.ShakeSensitivity
import com.example.audio.engine.SignalPathInfo
import com.example.audio.engine.StreamLockdownStatus
import com.example.audio.engine.TransferEngineMode
import com.example.audio.usb.GenericDriverConnectionStatus
import com.example.audio.usb.GenericDriverDiagnostics
import com.example.data.art.RawArtworkCapabilityReport
import com.example.ui.components.aurisGlassPanel
import com.example.ui.theme.AurisColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.AurisMaterialYou
import com.example.ui.theme.materialyou.MaterialYouSwitch
import com.example.ui.theme.materialyou.TypographyRole
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    settings: AudiophileSettings,
    streamLockdownStatus: StreamLockdownStatus = StreamLockdownStatus(),
    rawCoverArtReport: RawArtworkCapabilityReport? = null,
    autoScanSelectedFoldersOnStartup: Boolean = false,
    onToggleAutoScanSelectedFoldersOnStartup: (Boolean) -> Unit = {},
    onThemeModeChange: (AppThemeMode) -> Unit = {},
    onToggleRawCoverArt: (Boolean) -> Unit = {},
    isAccelerometerAvailable: Boolean = true,
    onToggleShakeToShuffle: (Boolean) -> Unit = {},
    onShakeSensitivityChange: (ShakeSensitivity) -> Unit = {},
    onToggleStreamLockdown: (Boolean) -> Unit = {},
    onToggleStreamLockdownMuteAlarms: (Boolean) -> Unit = {},
    onRefreshStreamLockdownPermission: () -> Unit = {},
    isBluetoothActive: Boolean = false,
    bluetoothDeviceName: String? = null,
    onOpenBluetoothSheet: () -> Unit = {},
    isUsbAudioConnected: Boolean = false,
    usbDeviceName: String? = null,
    usbBitPerfectStatusLabel: String = "USB DISCONNECTED",
    genericDriverDiagnostics: GenericDriverDiagnostics = GenericDriverDiagnostics(),
    onRequestUsbGenericPermission: () -> Unit = {},
    onToggleGenericUsbHardwareVolume: (Boolean) -> Unit = {},
    onOpenUsbAudioSheet: () -> Unit = {},
    activeRouteSummary: String = "Inspect Hardware, HAL, USB, BT & Bypass Audit",
    onOpenDeviceCapabilities: () -> Unit = {},
    onOutputEngineChange: (OutputEngineType) -> Unit,
    onToggleBitPerfect: (Boolean) -> Unit,
    onToggleRawPcm: (Boolean) -> Unit = {},
    onToggleMmapExclusive: (Boolean) -> Unit,
    onToggleBypassDsp: (Boolean) -> Unit,
    onToggleGapless: (Boolean) -> Unit,
    onDsdPlaybackModeChange: (DsdPlaybackMode) -> Unit = {},
    onAdaptiveNoiseShapingModeChange: (AdaptiveNoiseShapingMode) -> Unit = {},
    onLatencyProfileChange: (LatencyProfile) -> Unit,
    adaptiveDmaPlanSummary: String = "",
    onToggleAdaptiveDmaBuffer: (Boolean) -> Unit = {},
    onToggleBypassVolume: (Boolean) -> Unit,
    diagnostics: AudioEngineDiagnostics = AudioEngineDiagnostics(),
    signalPath: SignalPathInfo? = null,
    statusPresentation: PlaybackStatusPresentation? = null,
    onTransferEngineToggle: (Boolean) -> Unit = {},
    onTransferEngineModeChange: (TransferEngineMode) -> Unit = {},
    onRoutingPreferenceChange: (AudioRoutingPreference) -> Unit = {},
    onResetBufferConfiguration: () -> Unit = {},
    onResetAudioRoutingPreferences: () -> Unit = {},
    onResetTransferEngineConfiguration: () -> Unit = {},
    onResetAndroidBypassRequests: () -> Unit = {},
    onResetAllEngineSettings: () -> Unit = {},
    onRerunFirBenchmark: (() -> Unit)? = null,
    onOpenMaterialYouStudio: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = AurisColors
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var showLatencyProfileDialog by remember { mutableStateOf(false) }
    var showResetAllEngineDialog by remember { mutableStateOf(false) }
    var showAndeBenchmarkSheet by remember { mutableStateOf(false) }
    var isAndeBenchRunning by remember { mutableStateOf(false) }
    var andeBenchmarkReport by remember { mutableStateOf<AndeBenchmarkReport?>(null) }

    val triggerAndeBenchmark: () -> Unit = {
        showAndeBenchmarkSheet = true
        if (!isAndeBenchRunning) {
            isAndeBenchRunning = true
            coroutineScope.launch {
                val report = withContext(Dispatchers.Default) {
                    AndeBenchmarkEngine.runComprehensiveBenchmark(context)
                }
                andeBenchmarkReport = report
                isAndeBenchRunning = false
            }
        }
    }

    if (showResetAllEngineDialog) {
        AlertDialog(
            onDismissRequest = { showResetAllEngineDialog = false },
            containerColor = palette.elevatedSurface,
            shape = RoundedCornerShape(20.dp),
            title = {
                Text(
                    text = "Reset Engine Settings to Default?",
                    color = palette.textPrimary,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            },
            text = {
                Text(
                    text = "Restores Transport Engine, Transfer Engine, Audio Routing, Android Bypass requests, and DMA Buffer configuration to their factory defaults. Studio DSP settings will not be affected.",
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    fontFamily = PlusJakartaSans
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onResetAllEngineSettings()
                        showResetAllEngineDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.errorRed),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("confirm_reset_engine_all_button")
                ) {
                    Text("Reset Engine", color = Color.White, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showResetAllEngineDialog = false },
                    modifier = Modifier.testTag("cancel_reset_engine_all_button")
                ) {
                    Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                }
            }
        )
    }

    if (showLatencyProfileDialog) {
        val latencySheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showLatencyProfileDialog = false },
            sheetState = latencySheetState,
            containerColor = palette.elevatedSurface,
            contentColor = palette.textPrimary,
            dragHandle = null,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
                .testTag("latency_profile_sheet")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "DMA HARDWARE LATENCY PROFILE",
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 1.sp
                        )
                        Text(
                            text = "Select DMA ring buffer size (64f – 32,768f)",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    IconButton(
                        onClick = { showLatencyProfileDialog = false },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Latency Profiles",
                            tint = palette.textSecondary
                        )
                    }
                }

                HorizontalDivider(color = palette.glassBorder)

                if (settings.isAdaptiveDmaBufferEnabled && adaptiveDmaPlanSummary.isNotBlank()) {
                    Text(
                        text = "Adaptive DMA Active: $adaptiveDmaPlanSummary (selected profile sets minimum floor)",
                        color = palette.bitPerfectEmerald,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        fontFamily = PlusJakartaSans
                    )
                    HorizontalDivider(color = palette.glassBorder)
                }

                val profileItems = listOf(
                    Triple(LatencyProfile.ULTRA_LOW, "Ultra-Low MMAP (64f / ~1.3 ms)", "Smallest DMA burst buffer (64 frames) for minimum jitter and instant seek") to "latency_profile_64",
                    Triple(LatencyProfile.LOW, "Low-Latency Direct (128f / ~2.7 ms)", "Low-latency DMA burst buffer (128 frames) for fast responsive transport") to "latency_profile_128",
                    Triple(LatencyProfile.AUDIOPHILE_SAFE, "Balanced Buffer (256f / ~5.3 ms)", "Safe DMA buffer (256 frames) balancing low latency and battery efficiency") to "latency_profile_256",
                    Triple(LatencyProfile.STABLE, "High-Stability Buffer (512f / ~10.6 ms)", "Stable buffer (512 frames) to prevent glitches during multitasking") to "latency_profile_512",
                    Triple(LatencyProfile.EXCLUSIVE_HIGH, "Deep Sync Buffer (1024f / ~21.3 ms)", "Deep DMA ring buffer (1024 frames) for hi-res stability headroom with queue-compensated lyrics sync") to "latency_profile_1024",
                    Triple(LatencyProfile.EXTENDED_BUFFER, "Extended Exclusive / BT Buffer (2048f / ~42.7 ms)", "Extended ring buffer (2048 frames) for dropout-free Exclusive Hi-Res, USB, and Bluetooth streams") to "latency_profile_2048",
                    Triple(LatencyProfile.STUDIO_4K, "Studio Hi-Res Buffer (4096f / ~85.3 ms)", "Large studio buffer (4096 frames) preventing xruns during 24/192 USB & heavy multitasking") to "latency_profile_4096",
                    Triple(LatencyProfile.DEEP_8K, "Deep USB DAC Buffer (8192f / ~170.7 ms)", "Deep USB DAC buffer (8192 frames) isolating 32-bit/192kHz+ streams from CPU scheduling jitter") to "latency_profile_8192",
                    Triple(LatencyProfile.ULTRA_16K, "Ultra USB / Exclusive Buffer (16384f / ~341.3 ms)", "Ultra-deep buffer (16384 frames) for extreme 384kHz PCM & high-bitrate background resilience") to "latency_profile_16384",
                    Triple(LatencyProfile.MAX_32K, "Maximum 32K Hardware Buffer (32768f / ~682.7 ms)", "Maximum 32K frames hardware buffer for peak dropout immunity with delay-compensated lyrics sync") to "latency_profile_32768"
                )

                profileItems.forEachIndexed { idx, (triple, tag) ->
                    val (profile, title, subtitle) = triple
                    if (idx > 0) HorizontalDivider(color = palette.glassBorder)
                    LatencyProfileOption(
                        title = title,
                        subtitle = subtitle,
                        isSelected = settings.latencyProfile == profile,
                        onClick = {
                            onLatencyProfileChange(profile)
                            showLatencyProfileDialog = false
                        },
                        testTag = tag
                    )
                }

                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Section: Appearance & Engine Theme Selector (Obsidian Dark / Misty White / Material You / Follow System)
        val isMySelected = settings.themeMode == AppThemeMode.MATERIAL_YOU
        SettingsSection(title = "APPEARANCE & ENGINE THEME") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Brightness6,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Select canvas theme across Auris & Splash",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                if (!isMySelected) {
                    Text(
                        text = "Studio ›",
                        color = palette.electricCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable {
                                onThemeModeChange(AppThemeMode.MATERIAL_YOU)
                                onOpenMaterialYouStudio()
                            }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                            .testTag("open_material_you_studio_quick")
                    )
                }
            }
            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val singleCol = maxWidth < 260.dp || fontScale >= 1.55f
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    maxItemsInEachRow = if (singleCol) 1 else 2,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        ThemeModeChip(
                            mode = mode,
                            selected = settings.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // Material You Customization Studio Launcher Card (expanded when Material You is active)
            if (isMySelected) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .let { m ->
                            if (my.isActive) {
                                m.clip(RoundedCornerShape(16.dp))
                                    .background(scheme.primaryContainer.copy(alpha = 0.85f))
                                    .border(1.dp, scheme.primary.copy(alpha = 0.40f), RoundedCornerShape(16.dp))
                            } else {
                                m.aurisGlassPanel(
                                    shape = RoundedCornerShape(16.dp),
                                    tintColor = palette.electricCyan,
                                    tintAlpha = 0.16f,
                                    borderColor = palette.electricCyan.copy(alpha = 0.5f)
                                )
                            }
                        }
                        .testTag("open_material_you_studio_button")
                        .clickable { onOpenMaterialYouStudio() }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Palette,
                            contentDescription = "Open Material You Studio",
                            tint = if (my.isActive) scheme.onPrimaryContainer else palette.electricCyan,
                            modifier = Modifier.size(22.dp)
                        )
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Material You Studio",
                                color = if (my.isActive) scheme.onPrimaryContainer else palette.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS)
                            )
                            Text(
                                text = "Customize dynamic colors, Google Sans Flex, artwork, controls, app icon, splash & 1080p widgets",
                                color = if (my.isActive) scheme.onPrimaryContainer.copy(alpha = 0.82f) else palette.textSecondary,
                                fontSize = 11.sp,
                                fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(100.dp))
                            .background(if (my.isActive) scheme.primary else palette.electricCyan.copy(alpha = 0.16f))
                            .padding(horizontal = 10.dp, vertical = 5.dp)
                    ) {
                        Text(
                            text = "STUDIO",
                            color = if (my.isActive) scheme.onPrimary else palette.electricCyan,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS)
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            // Hardware-evaluated Raw Cover Art Mode (compact row + status badge; concise capability note only when unsupported)
            val rawSupported = rawCoverArtReport?.isSupported ?: false
            val rawChecked = settings.isRawCoverArtEnabled && rawSupported
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .alpha(if (rawSupported) 1f else 0.62f),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f).padding(end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.HighQuality,
                            contentDescription = null,
                            tint = if (rawChecked) palette.electricCyan else palette.textTertiary,
                            modifier = Modifier.size(20.dp)
                        )
                        FlowRow(
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Raw Cover Art Mode",
                                color = palette.textPrimary,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Box(
                                modifier = Modifier
                                    .aurisGlassPanel(
                                        shape = RoundedCornerShape(100.dp),
                                        tintColor = if (rawSupported) palette.bitPerfectEmerald else palette.tubeAmber,
                                        tintAlpha = 0.15f,
                                        accentColor = if (rawSupported) palette.bitPerfectEmerald else palette.tubeAmber,
                                        borderColor = (if (rawSupported) palette.bitPerfectEmerald else palette.tubeAmber).copy(alpha = 0.42f),
                                        borderWidth = 0.75.dp
                                    )
                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = rawCoverArtReport?.tierLabel ?: "Checking Hardware",
                                    color = if (rawSupported) palette.bitPerfectEmerald else palette.tubeAmber,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                    }
                    Switch(
                        checked = rawChecked,
                        onCheckedChange = { requested ->
                            if (rawSupported) onToggleRawCoverArt(requested)
                        },
                        enabled = rawSupported,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = palette.accentOnPrimary,
                            checkedTrackColor = palette.electricCyan,
                            uncheckedThumbColor = palette.textTertiary,
                            uncheckedTrackColor = palette.interactiveSurface
                        ),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("toggle_raw_cover_art")
                    )
                }
                if (!rawSupported && !rawCoverArtReport?.reason.isNullOrBlank()) {
                    Text(
                        text = rawCoverArtReport!!.reason,
                        color = palette.textTertiary,
                        fontSize = 10.5.sp,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier.padding(start = 32.dp)
                    )
                }
            }
        }

        // Section: Saved Preference vs Requested vs Actual Runtime Truth
        SettingsSection(title = "ENGINE CONFIGURATION & RUNTIME TRUTH") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("engine_truth_audit_card"),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                EngineTruthRow(
                    label = "User-Selected Config (Saved)",
                    value = "${settings.outputEngine.title} • Transfer: ${if (settings.isTransferEngineEnabled) settings.transferEngineMode.title else "Bypassed"} • Route: ${settings.routingPreference.title} • Buffer: ${settings.latencyProfile.frames}f",
                    accent = palette.electricCyan
                )
                HorizontalDivider(color = palette.glassBorder)
                EngineTruthRow(
                    label = "Requested HAL & Bypass",
                    value = "Sharing: ${diagnostics.requestedSharingMode} • RAW PCM: ${if (settings.isRawPcmEnabled) "Requested" else "Off"} • Direct PCM: ${if (settings.isBitPerfectEnabled) "Requested" else "Off"} • Effects Bypass: ${if (settings.bypassDeviceDsp) "Requested" else "Off"} • Vol Bypass: ${if (settings.bypassAndroidVolume) "Requested" else "Off"}",
                    accent = palette.tubeAmber
                )
                HorizontalDivider(color = palette.glassBorder)
                EngineTruthRow(
                    label = "Successfully Applied / Actual Runtime",
                    value = "${diagnostics.audioApi} (${diagnostics.actualSharingMode}) • ${diagnostics.actualOutputDevice} • ${diagnostics.pcmFormat} @ ${diagnostics.sampleRate}",
                    accent = palette.bitPerfectEmerald
                )
                HorizontalDivider(color = palette.glassBorder)
                EngineTruthRow(
                    label = "Auris Native Decode Engine (ANDE)",
                    value = "${diagnostics.decoderEngine} • ${diagnostics.neonSimdStatus}",
                    accent = palette.electricCyan
                )
                if (signalPath != null || statusPresentation != null) {
                    val lifecycleSummary = statusPresentation?.let {
                        "Stream Lifecycle: ${it.lifecycleLabel} • Badge: ${it.badgeText} • "
                    } ?: ""
                    Text(
                        text = "${lifecycleSummary}MMAP Audit: ${diagnostics.mmapStatus} • RAW PCM: ${diagnostics.rawPcmStatus}",
                        color = palette.textTertiary,
                        fontSize = 10.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Unsupported hardware requests never overwrite your saved user preferences.",
                        color = palette.textTertiary,
                        fontSize = 10.5.sp,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    Text(
                        text = "ANDE Benchmark",
                        color = palette.electricCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { triggerAndeBenchmark() }
                            .padding(horizontal = 8.dp, vertical = 6.dp)
                            .testTag("open_ande_benchmark_button")
                    )
                }
            }
        }

        // Section: Library & Cold-Boot Startup Scanner
        SettingsSection(title = "LIBRARY & STARTUP SCANNER") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable {
                        onToggleAutoScanSelectedFoldersOnStartup(!autoScanSelectedFoldersOnStartup)
                    }
                    .padding(vertical = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.RuleFolder,
                        contentDescription = null,
                        tint = if (autoScanSelectedFoldersOnStartup) palette.electricCyan else palette.textTertiary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = com.example.data.scanner.ColdBootAutoScanPlanner.AUTO_SCAN_SETTING_LABEL,
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = "Runs strictly once when Auris launches cold, scanning only your checked folders while excluding Internal Storage Downloads.",
                            color = palette.textTertiary,
                            fontSize = 10.5.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
                Switch(
                    checked = autoScanSelectedFoldersOnStartup,
                    onCheckedChange = onToggleAutoScanSelectedFoldersOnStartup,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.electricCyan,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("auto_scan_startup_switch")
                )
            }
        }

        // Section: 5 Audio Transports & Transfer Engine
        SettingsSection(
            title = "AUDIO TRANSPORT & TRANSFER ENGINE",
            resetLabel = "Reset Transfer",
            resetTestTag = "reset_transfer_engine_button",
            onResetClick = onResetTransferEngineConfiguration
        ) {
            OutputEngineOption(
                title = "AAudio MMAP Exclusive",
                description = "1. Direct hardware DMA ring buffer. Completely bypasses Android AudioFlinger and mixer threads.",
                isSelected = settings.outputEngine == OutputEngineType.AAUDIO_MMAP_EXCLUSIVE,
                badge = "RECOMMENDED",
                onClick = { onOutputEngineChange(OutputEngineType.AAUDIO_MMAP_EXCLUSIVE) },
                testTag = "engine_aaudio_mmap"
            )

            HorizontalDivider(color = palette.glassBorder)

            OutputEngineOption(
                title = "AudioTrack Direct Offload",
                description = "2. Native hardware offload with kernel power savings and sample rate switching.",
                isSelected = settings.outputEngine == OutputEngineType.AUDIOTRACK_DIRECT,
                badge = "OFFLOAD",
                onClick = { onOutputEngineChange(OutputEngineType.AUDIOTRACK_DIRECT) },
                testTag = "engine_audiotrack"
            )

            HorizontalDivider(color = palette.glassBorder)

            OutputEngineOption(
                title = "Bluetooth Connection",
                description = if (isBluetoothActive) {
                    "3. Active Bluetooth A2DP sink (${bluetoothDeviceName ?: "Connected"}). Tap to inspect negotiated codec (LDAC, aptX, AAC, SBC)."
                } else {
                    "3. Wireless Bluetooth A2DP transport, negotiated codec inspection, and auto-reconnect."
                },
                isSelected = settings.outputEngine == OutputEngineType.BLUETOOTH_A2DP || isBluetoothActive,
                badge = if (isBluetoothActive) "BLUETOOTH" else "WIRELESS",
                onClick = {
                    onOutputEngineChange(OutputEngineType.BLUETOOTH_A2DP)
                    onOpenBluetoothSheet()
                },
                testTag = "engine_bluetooth"
            )

            HorizontalDivider(color = palette.glassBorder)

            OutputEngineOption(
                title = "USB DAC Audio (Android 14+ Native)",
                description = if (isUsbAudioConnected && settings.outputEngine != OutputEngineType.USB_GENERIC_LIBUSB) {
                    "4. First-priority Android 14+ AudioMixerAttributes BIT_PERFECT on ${usbDeviceName ?: "External DAC"} ($usbBitPerfectStatusLabel). Tap to inspect."
                } else {
                    "4. First-priority Android 14+ native AudioMixerAttributes BIT_PERFECT transport for supported USB-C DACs. Tap to inspect."
                },
                isSelected = settings.outputEngine == OutputEngineType.USB_DAC_NATIVE,
                badge = usbBitPerfectStatusLabel,
                onClick = {
                    onOutputEngineChange(OutputEngineType.USB_DAC_NATIVE)
                    onOpenUsbAudioSheet()
                },
                testTag = "engine_usb_dac"
            )

            HorizontalDivider(color = palette.glassBorder)

            val isGenericSelected = settings.outputEngine == OutputEngineType.USB_GENERIC_LIBUSB
            val genericBadge = when {
                genericDriverDiagnostics.status == GenericDriverConnectionStatus.STREAMING_BIT_PERFECT -> "LIVE BIT-PERFECT"
                genericDriverDiagnostics.status == GenericDriverConnectionStatus.STREAMING_WITH_DSP -> "LIVE + DSP"
                genericDriverDiagnostics.status == GenericDriverConnectionStatus.PERMISSION_REQUIRED ||
                    genericDriverDiagnostics.status == GenericDriverConnectionStatus.PERMISSION_DENIED -> "PERMISSION"
                genericDriverDiagnostics.status == GenericDriverConnectionStatus.OPEN_ERROR -> "USB ERROR"
                genericDriverDiagnostics.isUsbDacAttached -> genericDriverDiagnostics.uacVersionLabel
                else -> "LIBUSB"
            }
            val genericDescription =
                "5. Generic USB Driver via libusb if your device doesn't support Native USB Bit-Perfect."
            OutputEngineOption(
                title = "Generic Driver (libusb Bit-Perfect)",
                description = genericDescription,
                isSelected = isGenericSelected,
                badge = genericBadge,
                onClick = { onOutputEngineChange(OutputEngineType.USB_GENERIC_LIBUSB) },
                testTag = "engine_usb_generic_libusb"
            )

            if (isGenericSelected || genericDriverDiagnostics.isUsbDacAttached) {
                val genericAccent = when (genericDriverDiagnostics.status) {
                    GenericDriverConnectionStatus.STREAMING_BIT_PERFECT,
                    GenericDriverConnectionStatus.READY -> palette.bitPerfectEmerald
                    GenericDriverConnectionStatus.STREAMING_WITH_DSP -> palette.electricCyan
                    GenericDriverConnectionStatus.PERMISSION_REQUIRED,
                    GenericDriverConnectionStatus.PERMISSION_DENIED -> palette.tubeAmber
                    GenericDriverConnectionStatus.OPEN_ERROR -> palette.errorRed
                    GenericDriverConnectionStatus.NO_USB_DAC -> palette.textTertiary
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aurisGlassPanel(
                            shape = RoundedCornerShape(14.dp),
                            tintColor = genericAccent,
                            tintAlpha = if (palette.isDark) 0.14f else 0.12f,
                            accentColor = genericAccent,
                            borderColor = genericAccent.copy(alpha = 0.42f),
                            borderWidth = 0.8.dp
                        )
                        .padding(12.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = genericDriverDiagnostics.status.label,
                                color = genericAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = genericDriverDiagnostics.statusMessage,
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            lineHeight = 15.sp,
                            fontFamily = PlusJakartaSans
                        )

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (genericDriverDiagnostics.isUsbDacAttached && !genericDriverDiagnostics.hasUsbPermission) {
                                Box(
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .aurisGlassPanel(
                                            shape = RoundedCornerShape(12.dp),
                                            tintColor = palette.tubeAmber,
                                            tintAlpha = 0.22f,
                                            accentColor = palette.tubeAmber,
                                            borderColor = palette.tubeAmber.copy(alpha = 0.65f)
                                        )
                                        .clickable { onRequestUsbGenericPermission() }
                                        .padding(horizontal = 12.dp, vertical = 8.dp)
                                        .testTag("settings_grant_usb_permission"),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "Grant USB Permission",
                                        color = palette.tubeAmber,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = PlusJakartaSans
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .aurisGlassPanel(
                                        shape = RoundedCornerShape(12.dp),
                                        tintColor = palette.electricCyan,
                                        tintAlpha = 0.16f,
                                        borderColor = palette.electricCyan.copy(alpha = 0.45f)
                                    )
                                    .clickable { onOpenUsbAudioSheet() }
                                    .padding(horizontal = 12.dp, vertical = 8.dp)
                                    .testTag("settings_open_usb_trace_button"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "Inspect UAC & Trace Log",
                                    color = palette.electricCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }

                        if (isGenericSelected) {
                            HorizontalDivider(color = palette.glassBorder)
                            SettingToggleRow(
                                icon = Icons.AutoMirrored.Outlined.VolumeUp,
                                title = "USB Feature Unit Hardware Volume",
                                checked = settings.isGenericUsbHardwareVolumeEnabled,
                                onCheckedChange = onToggleGenericUsbHardwareVolume,
                                testTag = "toggle_generic_usb_hw_volume"
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            SettingToggleRow(
                icon = Icons.Outlined.Memory,
                title = "Transfer Engine",
                checked = settings.isTransferEngineEnabled,
                onCheckedChange = onTransferEngineToggle,
                testTag = "toggle_transfer_engine"
            )

            val fontScale = LocalDensity.current.fontScale
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val useCompactChips = maxWidth < 340.dp || fontScale >= 1.3f
                if (useCompactChips) {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TransferEngineMode.entries.forEach { mode ->
                            val selected = settings.transferEngineMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .widthIn(min = 96.dp)
                                    .heightIn(min = 44.dp)
                                    .aurisGlassPanel(
                                        shape = RoundedCornerShape(12.dp),
                                        tintColor = if (selected) palette.electricCyan else palette.secondarySurface,
                                        tintAlpha = if (selected) (if (palette.isDark) 0.22f else 0.18f) else (if (palette.isDark) 0.58f else 0.66f),
                                        accentGlowAlpha = if (selected) 0.12f else 0.04f,
                                        borderColor = if (selected) palette.electricCyan else palette.glassBorder
                                    )
                                    .clickable(enabled = settings.isTransferEngineEnabled) { onTransferEngineModeChange(mode) }
                                    .padding(vertical = 10.dp, horizontal = 8.dp)
                                    .testTag("transfer_mode_${mode.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.title,
                                    color = if (selected) palette.electricCyan else if (settings.isTransferEngineEnabled) palette.textSecondary else palette.textTertiary,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = PlusJakartaSans,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TransferEngineMode.entries.forEach { mode ->
                            val selected = settings.transferEngineMode == mode
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .aurisGlassPanel(
                                        shape = RoundedCornerShape(12.dp),
                                        tintColor = if (selected) palette.electricCyan else palette.secondarySurface,
                                        tintAlpha = if (selected) (if (palette.isDark) 0.22f else 0.18f) else (if (palette.isDark) 0.58f else 0.66f),
                                        accentGlowAlpha = if (selected) 0.12f else 0.04f,
                                        borderColor = if (selected) palette.electricCyan else palette.glassBorder
                                    )
                                    .clickable(enabled = settings.isTransferEngineEnabled) { onTransferEngineModeChange(mode) }
                                    .padding(vertical = 10.dp, horizontal = 6.dp)
                                    .testTag("transfer_mode_${mode.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = mode.title,
                                    color = if (selected) palette.electricCyan else if (settings.isTransferEngineEnabled) palette.textSecondary else palette.textTertiary,
                                    fontSize = 11.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = PlusJakartaSans,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section: Auris Stream Lockdown (Priority DND & Playback Protection)
        SettingsSection(title = "AURIS STREAM LOCKDOWN") {
            SettingToggleRow(
                icon = Icons.Outlined.Lock,
                title = "Stream Lockdown",
                checked = settings.isStreamLockdownEnabled,
                onCheckedChange = { checked ->
                    onToggleStreamLockdown(checked)
                    onRefreshStreamLockdownPermission()
                },
                testTag = "toggle_stream_lockdown"
            )

            HorizontalDivider(color = palette.glassBorder)

            SettingToggleRow(
                icon = Icons.Outlined.NotificationsOff,
                title = "Silence Alarms in Lockdown",
                checked = settings.isLockdownMuteAlarms,
                onCheckedChange = { muteAlarms ->
                    onToggleStreamLockdownMuteAlarms(muteAlarms)
                    onRefreshStreamLockdownPermission()
                },
                testTag = "toggle_lockdown_mute_alarms"
            )

            val lockdownTint = when {
                streamLockdownStatus.isLockedDownActive -> palette.bitPerfectEmerald
                settings.isStreamLockdownEnabled && !streamLockdownStatus.hasPolicyPermission -> palette.tubeAmber
                settings.isStreamLockdownEnabled -> palette.electricCyan
                else -> palette.textTertiary
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aurisGlassPanel(
                        shape = RoundedCornerShape(12.dp),
                        tintColor = lockdownTint,
                        tintAlpha = if (palette.isDark) 0.14f else 0.12f,
                        accentColor = lockdownTint,
                        borderColor = lockdownTint.copy(alpha = 0.38f),
                        borderWidth = 0.75.dp
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("stream_lockdown_status_banner")
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Security,
                        contentDescription = null,
                        tint = lockdownTint,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = streamLockdownStatus.reason,
                        color = lockdownTint,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }

            if (!streamLockdownStatus.hasPolicyPermission) {
                Button(
                    onClick = {
                        try {
                            val dndIntent = Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                            context.startActivity(dndIntent)
                        } catch (_: Throwable) {
                            try {
                                context.startActivity(
                                    Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            } catch (_: Throwable) {}
                        }
                        onRefreshStreamLockdownPermission()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.tubeAmber.copy(alpha = 0.18f),
                        contentColor = palette.tubeAmber
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .testTag("grant_dnd_access_button")
                ) {
                    Text(
                        text = "Grant Do Not Disturb Access",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }

        // Section: Motion & Playback Gestures (Shake to Shuffle)
        SettingsSection(title = "MOTION & PLAYBACK GESTURES") {
            SettingToggleRow(
                icon = Icons.Outlined.Shuffle,
                title = "Shake to Shuffle Playlist",
                checked = settings.isShakeToShuffleEnabled,
                onCheckedChange = onToggleShakeToShuffle,
                testTag = "toggle_shake_to_shuffle"
            )
            if (!isAccelerometerAvailable) {
                Text(
                    text = "Hardware accelerometer not detected on this device.",
                    color = palette.tubeAmber,
                    fontSize = 10.5.sp,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.padding(start = 32.dp)
                )
            }

            if (settings.isShakeToShuffleEnabled) {
                HorizontalDivider(color = palette.glassBorder)
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "SHAKE SENSITIVITY",
                        color = palette.textTertiary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 0.8.sp
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShakeSensitivity.entries.forEach { level ->
                            val selected = settings.shakeSensitivity == level
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .aurisGlassPanel(
                                        shape = RoundedCornerShape(12.dp),
                                        tintColor = if (selected) palette.electricCyan else palette.secondarySurface,
                                        tintAlpha = if (selected) (if (palette.isDark) 0.22f else 0.18f) else (if (palette.isDark) 0.58f else 0.66f),
                                        accentGlowAlpha = if (selected) 0.12f else 0.04f,
                                        borderColor = if (selected) palette.electricCyan else palette.glassBorder
                                    )
                                    .clickable { onShakeSensitivityChange(level) }
                                    .padding(vertical = 8.dp, horizontal = 8.dp)
                                    .testTag("shake_sensitivity_${level.name.lowercase()}"),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = level.title,
                                    color = if (selected) palette.electricCyan else palette.textSecondary,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    fontFamily = PlusJakartaSans,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }
            }
        }

        // Section: Audio Routing Preferences
        SettingsSection(
            title = "AUDIO ROUTING PREFERENCES",
            resetLabel = "Reset Routing",
            resetTestTag = "reset_routing_button",
            onResetClick = onResetAudioRoutingPreferences
        ) {
            AudioRoutingPreference.entries.forEachIndexed { idx, pref ->
                if (idx > 0) HorizontalDivider(color = palette.glassBorder)
                val selected = settings.routingPreference == pref
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onRoutingPreferenceChange(pref) }
                        .background(if (selected) palette.electricCyan.copy(alpha = 0.12f) else Color.Transparent)
                        .border(1.dp, if (selected) palette.electricCyan.copy(alpha = 0.35f) else Color.Transparent, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                        .testTag("routing_pref_${pref.name.lowercase()}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Route,
                            contentDescription = null,
                            tint = if (selected) palette.electricCyan else palette.textTertiary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = pref.title,
                                color = if (selected) palette.electricCyan else palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = pref.subtitle,
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                    if (selected) {
                        Icon(Icons.Default.Check, contentDescription = "Selected", tint = palette.electricCyan, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Section: Direct Audio Toggles (Direct PCM + RAW PCM Coexistence)
        SettingsSection(
            title = "DIRECT AUDIO PURITY & DSP BYPASS",
            resetLabel = "Reset Bypass",
            resetTestTag = "reset_bypass_requests_button",
            onResetClick = onResetAndroidBypassRequests
        ) {
            SettingToggleRow(
                icon = Icons.Outlined.Tune,
                title = "Direct PCM Mode",
                checked = settings.isBitPerfectEnabled,
                onCheckedChange = onToggleBitPerfect,
                testTag = "toggle_bit_perfect"
            )

            HorizontalDivider(color = palette.glassBorder)

            SettingToggleRow(
                icon = Icons.Outlined.GraphicEq,
                title = "RAW PCM",
                checked = settings.isRawPcmEnabled,
                onCheckedChange = onToggleRawPcm,
                testTag = "toggle_raw_pcm"
            )

            HorizontalDivider(color = palette.glassBorder)

            SettingToggleRow(
                icon = Icons.Outlined.DeveloperBoard,
                title = "AAudio MMAP Exclusive Stream",
                checked = settings.isMmapExclusiveEnabled,
                onCheckedChange = onToggleMmapExclusive,
                testTag = "toggle_mmap"
            )

            HorizontalDivider(color = palette.glassBorder)

            SettingToggleRow(
                icon = Icons.Outlined.AltRoute,
                title = "Bypass Android Mixer & Effects",
                checked = settings.bypassDeviceDsp,
                onCheckedChange = onToggleBypassDsp,
                testTag = "toggle_bypass_dsp"
            )

            HorizontalDivider(color = palette.glassBorder)

            SettingToggleRow(
                icon = Icons.Outlined.AllInclusive,
                title = "Gapless Playback",
                checked = settings.isGaplessEnabled,
                onCheckedChange = onToggleGapless,
                testTag = "toggle_gapless"
            )

            HorizontalDivider(color = palette.glassBorder)

            SettingToggleRow(
                icon = Icons.AutoMirrored.Outlined.VolumeUp,
                title = "Bypass Android Digital Volume",
                checked = settings.bypassAndroidVolume,
                onCheckedChange = onToggleBypassVolume,
                testTag = "toggle_bypass_volume"
            )
        }

        // Section: Native DSD Playback Engine (.dsf / .dff)
        SettingsSection(title = "DSD PLAYBACK ENGINE (DSF / DFF)") {
            DsdPlaybackMode.entries.forEachIndexed { idx, mode ->
                if (idx > 0) HorizontalDivider(color = palette.glassBorder)
                val selected = settings.dsdPlaybackMode == mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onDsdPlaybackModeChange(mode) }
                        .background(if (selected) palette.electricCyan.copy(alpha = 0.12f) else Color.Transparent)
                        .border(1.dp, if (selected) palette.electricCyan.copy(alpha = 0.35f) else Color.Transparent, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                        .testTag("dsd_mode_option_${mode.name.lowercase()}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.HighQuality,
                            contentDescription = null,
                            tint = if (selected) palette.electricCyan else palette.textTertiary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = mode.title,
                                color = if (selected) palette.electricCyan else palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = mode.subtitle,
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                    if (selected) {
                        Icon(Icons.Default.Check, contentDescription = "Selected", tint = palette.electricCyan, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Section: Adaptive Noise Shaping (DSD-to-PCM & Final Quantization)
        SettingsSection(title = "ADAPTIVE NOISE SHAPING") {
            val activeShapingLabel = signalPath?.noiseShapingStatus ?: "Idle (${settings.adaptiveNoiseShapingMode.title})"
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .aurisGlassPanel(
                        shape = RoundedCornerShape(12.dp),
                        tintColor = palette.electricCyan,
                        tintAlpha = if (palette.isDark) 0.10f else 0.08f,
                        borderColor = palette.electricCyan.copy(alpha = 0.28f)
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Active Stage",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = activeShapingLabel,
                    color = palette.electricCyan,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    textAlign = TextAlign.End
                )
            }

            Spacer(modifier = Modifier.height(4.dp))

            AdaptiveNoiseShapingMode.entries.forEachIndexed { idx, mode ->
                if (idx > 0) HorizontalDivider(color = palette.glassBorder)
                val selected = settings.adaptiveNoiseShapingMode == mode
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onAdaptiveNoiseShapingModeChange(mode) }
                        .background(if (selected) palette.electricCyan.copy(alpha = 0.12f) else Color.Transparent)
                        .border(1.dp, if (selected) palette.electricCyan.copy(alpha = 0.35f) else Color.Transparent, RoundedCornerShape(12.dp))
                        .padding(10.dp)
                        .testTag("noise_shaping_option_${mode.name.lowercase()}"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.GraphicEq,
                            contentDescription = null,
                            tint = if (selected) palette.electricCyan else palette.textTertiary,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = mode.title,
                                color = if (selected) palette.electricCyan else palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                            Text(
                                text = mode.subtitle,
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                    if (selected) {
                        Icon(Icons.Default.Check, contentDescription = "Selected", tint = palette.electricCyan, modifier = Modifier.size(18.dp))
                    }
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .aurisGlassPanel(
                        shape = RoundedCornerShape(12.dp),
                        tintColor = palette.tubeAmber,
                        tintAlpha = if (palette.isDark) 0.10f else 0.08f,
                        borderColor = palette.tubeAmber.copy(alpha = 0.32f)
                    )
                    .padding(10.dp)
                    .testTag("noise_shaping_warning_card"),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Audiophile Guidance • Native PCM & Native DSD Stay Untouched",
                    color = palette.tubeAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "Auris automatically bypasses shaping on bit-exact Native PCM and Native DSD / DoP passthrough. Noise shaping never runs continuously on already-quantized audio, and high sample rates (>= 88.2 kHz) bound ultrasonic noise energy to protect downstream analog equipment.",
                    color = palette.textSecondary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        }

        // Section: Device Audio Capabilities & Output Configuration Inspector
        SettingsSection(title = "DEVICE AUDIO CAPABILITIES & INSPECTOR") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .aurisGlassPanel(
                        shape = RoundedCornerShape(14.dp),
                        tintColor = palette.electricCyan,
                        tintAlpha = if (palette.isDark) 0.12f else 0.10f,
                        accentGlowAlpha = 0.10f,
                        borderColor = palette.electricCyan.copy(alpha = 0.42f)
                    )
                    .clickable { onOpenDeviceCapabilities() }
                    .padding(12.dp)
                    .testTag("open_device_capabilities_button"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Memory,
                        contentDescription = "Inspect Device Audio Capabilities",
                        tint = palette.electricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Device Audio Capabilities Inspector",
                            color = palette.textPrimary,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = activeRouteSummary,
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .aurisGlassPanel(
                            shape = RoundedCornerShape(100.dp),
                            tintColor = palette.electricCyan,
                            tintAlpha = 0.92f,
                            borderColor = palette.electricCyan
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "INSPECT",
                        color = palette.accentOnPrimary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }

        // Section: Adaptive FIR Convolution Engine Status & Telemetry
        val firDiag = diagnostics.firDiagnostics
        SettingsSection(
            title = "FIR CONVOLUTION ENGINE STATUS",
            resetLabel = if (onRerunFirBenchmark != null) "Re-Evaluate" else null,
            resetTestTag = if (onRerunFirBenchmark != null) "settings_fir_rebenchmark_button" else null,
            onResetClick = onRerunFirBenchmark
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_fir_engine_section"),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                EngineTruthRow(
                    label = "Convolution Engine",
                    value = firDiag.convolutionEngine,
                    accent = palette.electricCyan
                )
                EngineTruthRow(
                    label = "Device Benchmark Status",
                    value = "${firDiag.benchmarkStatus} (${firDiag.cpuArchitecture.ifBlank { "Native" }}, ${firDiag.cpuCores} cores, ${firDiag.availableMemoryMb} MB free)",
                    accent = palette.bitPerfectEmerald
                )
                EngineTruthRow(
                    label = "Max Verified Built-in FIR Taps",
                    value = if (firDiag.maxVerifiedBuiltInTaps > 0) "${firDiag.maxVerifiedBuiltInTaps} taps" else "Pending calibration",
                    accent = palette.electricCyan
                )
                EngineTruthRow(
                    label = "Active FIR Taps",
                    value = "${firDiag.activeFirTaps} taps",
                    accent = palette.textPrimary
                )
                if (firDiag.importedIrOriginalSampleCount != null) {
                    EngineTruthRow(
                        label = "Imported IR Original Metadata",
                        value = "${firDiag.importedIrOriginalSampleCount} samples @ ${firDiag.importedIrSampleRateHz ?: 48000} Hz (${firDiag.importedIrChannelCount ?: 2}ch) — Unfiltered 20Hz–22.5kHz",
                        accent = palette.bitPerfectEmerald
                    )
                }
                EngineTruthRow(
                    label = "Active Output Sample Rate & Partitioning",
                    value = "${firDiag.activeOutputSampleRateHz} Hz • ${firDiag.partitionConfiguration}",
                    accent = palette.electricCyan
                )
                EngineTruthRow(
                    label = "Processing Load / Memory Usage",
                    value = "${"%.1f".format(firDiag.processingLoadPercent)}% CPU Budget • ${"%.2f".format(firDiag.memoryUsageMb)} MB",
                    accent = if (firDiag.processingLoadPercent > 65f) palette.tubeAmber else palette.bitPerfectEmerald
                )
                EngineTruthRow(
                    label = "Audio Underruns & Processing Stability",
                    value = "${firDiag.audioUnderrunCount} underruns • ${firDiag.processingStability}",
                    accent = if (firDiag.audioUnderrunCount > 0) palette.tubeAmber else palette.bitPerfectEmerald
                )
            }
        }

        // Section: Hardware Latency Profile
        SettingsSection(
            title = "DMA HARDWARE LATENCY PROFILE",
            resetLabel = "Reset Buffer",
            resetTestTag = "reset_buffer_config_button",
            onResetClick = onResetBufferConfiguration
        ) {
            SettingToggleRow(
                icon = Icons.Outlined.Layers,
                title = "Adaptive DMA Buffer Size",
                checked = settings.isAdaptiveDmaBufferEnabled,
                onCheckedChange = onToggleAdaptiveDmaBuffer,
                testTag = "toggle_adaptive_dma_buffer"
            )
            HorizontalDivider(color = palette.glassBorder)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .aurisGlassPanel(
                        shape = RoundedCornerShape(14.dp),
                        tintColor = palette.secondarySurface,
                        tintAlpha = if (palette.isDark) 0.58f else 0.68f
                    )
                    .clickable { showLatencyProfileDialog = true }
                    .padding(12.dp)
                    .testTag("open_latency_profile_button"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Speed,
                        contentDescription = "DMA Hardware Latency Profile",
                        tint = palette.electricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "${settings.latencyProfile.title} (${settings.latencyProfile.frames}f / ~${settings.latencyProfile.latencyMsApprox} ms)",
                            color = palette.textPrimary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = if (settings.isAdaptiveDmaBufferEnabled && adaptiveDmaPlanSummary.isNotBlank()) {
                                adaptiveDmaPlanSummary
                            } else if (settings.isAdaptiveDmaBufferEnabled) {
                                "Adaptive DMA floor (64f – 32,768f)"
                            } else {
                                "Tap to choose DMA ring buffer (64f – 32,768f)"
                            },
                            color = palette.textSecondary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .aurisGlassPanel(
                            shape = RoundedCornerShape(100.dp),
                            tintColor = palette.electricCyan,
                            tintAlpha = 0.16f,
                            borderColor = palette.electricCyan.copy(alpha = 0.45f)
                        )
                        .padding(horizontal = 9.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "CONFIGURE",
                        color = palette.electricCyan,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }

        // Section: Global Engine Reset
        SettingsSection(title = "ENGINE RESET & MAINTENANCE") {
            Text(
                text = "Selective resets above restore individual sections cleanly. Use the action below to restore all Engine preferences to factory defaults without altering Studio DSP presets.",
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                fontFamily = PlusJakartaSans
            )
            Button(
                onClick = { showResetAllEngineDialog = true },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.errorRed.copy(alpha = 0.14f),
                    contentColor = palette.errorRed
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("reset_engine_all_button")
            ) {
                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "Reset Engine Settings to Default",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    textAlign = TextAlign.Center
                )
            }
        }

        // Dedicated INFORMATION & SUPPORT section
        com.example.ui.components.InformationAndSupportSection()
    }

    if (showAndeBenchmarkSheet) {
        AndeBenchmarkModalSheet(
            report = andeBenchmarkReport,
            isRunning = isAndeBenchRunning,
            onRerun = triggerAndeBenchmark,
            onDismiss = { showAndeBenchmarkSheet = false }
        )
    }
}

@Composable
private fun ThemeModeChip(
    mode: AppThemeMode,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = AurisColors
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .let { m ->
                if (my.isActive) {
                    m.clip(RoundedCornerShape(14.dp))
                        .background(if (selected) scheme.primaryContainer else scheme.surfaceContainer)
                        .border(
                            width = if (selected) 1.5.dp else 1.dp,
                            color = if (selected) scheme.primary else scheme.outlineVariant,
                            shape = RoundedCornerShape(14.dp)
                        )
                } else {
                    m.aurisGlassPanel(
                        shape = RoundedCornerShape(12.dp),
                        tintColor = if (selected) palette.electricCyan else palette.secondarySurface,
                        tintAlpha = if (selected) (if (palette.isDark) 0.22f else 0.18f) else (if (palette.isDark) 0.58f else 0.66f),
                        accentGlowAlpha = if (selected) 0.12f else 0.04f,
                        borderColor = if (selected) palette.electricCyan else palette.glassBorder
                    )
                }
            }
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 8.dp)
            .testTag("theme_mode_${mode.name.lowercase()}"),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = mode.title,
            color = if (my.isActive) {
                if (selected) scheme.onPrimaryContainer else scheme.onSurfaceVariant
            } else {
                if (selected) palette.electricCyan else palette.textSecondary
            },
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun EngineTruthRow(
    label: String,
    value: String,
    accent: Color
) {
    val palette = AurisColors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            color = accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans
        )
        Text(
            text = value,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun SettingsSection(
    title: String,
    resetLabel: String? = null,
    resetTestTag: String? = null,
    onResetClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val palette = AurisColors
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                color = if (my.isActive) scheme.primary else palette.electricCyan,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS),
                letterSpacing = 1.sp,
                modifier = Modifier.weight(1f).padding(end = 8.dp)
            )
            if (resetLabel != null && onResetClick != null) {
                Text(
                    text = resetLabel,
                    color = palette.tubeAmber,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onResetClick() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .let { if (resetTestTag != null) it.testTag(resetTestTag) else it }
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aurisGlassPanel(shape = RoundedCornerShape(18.dp))
                .padding(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                content()
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutputEngineOption(
    title: String,
    description: String,
    isSelected: Boolean,
    badge: String,
    onClick: () -> Unit,
    testTag: String
) {
    val palette = AurisColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .background(if (isSelected) palette.electricCyan.copy(alpha = 0.12f) else Color.Transparent)
            .border(
                1.dp,
                if (isSelected) palette.electricCyan.copy(alpha = 0.4f) else Color.Transparent,
                RoundedCornerShape(14.dp)
            )
            .padding(10.dp)
            .testTag(testTag),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = title,
                    color = if (isSelected) palette.electricCyan else palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Box(
                    modifier = Modifier
                        .aurisGlassPanel(
                            shape = RoundedCornerShape(100.dp),
                            tintColor = if (isSelected) palette.electricCyan else palette.secondarySurface,
                            tintAlpha = if (isSelected) 0.92f else (if (palette.isDark) 0.62f else 0.72f),
                            borderColor = if (isSelected) palette.electricCyan else palette.glassBorder,
                            borderWidth = 0.75.dp
                        )
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                ) {
                    Text(
                        text = badge,
                        color = if (isSelected) palette.accentOnPrimary else palette.textSecondary,
                        fontSize = 8.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
            Text(
                text = description,
                color = palette.textSecondary,
                fontSize = 11.5.sp,
                fontFamily = PlusJakartaSans,
                modifier = Modifier.padding(top = 2.dp)
            )
        }

        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = palette.electricCyan,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@Composable
private fun SettingToggleRow(
    icon: ImageVector,
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    val palette = AurisColors
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (checked) (if (my.isActive) scheme.primary else palette.electricCyan) else palette.textTertiary,
                modifier = Modifier.size(20.dp)
            )
            Text(
                text = title,
                color = if (my.isActive) scheme.onSurface else palette.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = my.fontFamilyFor(TypographyRole.CONTROLS),
                lineHeight = 18.sp
            )
        }

        MaterialYouSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@Composable
private fun LatencyProfileOption(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit,
    testTag: String? = null
) {
    val palette = AurisColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
            .background(if (isSelected) palette.electricCyan.copy(alpha = 0.12f) else Color.Transparent)
            .border(
                1.dp,
                if (isSelected) palette.electricCyan.copy(alpha = 0.35f) else Color.Transparent,
                RoundedCornerShape(12.dp)
            )
            .padding(10.dp)
            .let { if (testTag != null) it.testTag(testTag) else it },
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = if (isSelected) palette.electricCyan else palette.textPrimary,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans
            )
            Text(
                text = subtitle,
                color = palette.textSecondary,
                fontSize = 11.sp,
                fontFamily = PlusJakartaSans
            )
        }

        if (isSelected) {
            Icon(
                imageVector = Icons.Default.Check,
                contentDescription = "Selected",
                tint = palette.electricCyan,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AndeBenchmarkModalSheet(
    report: AndeBenchmarkReport?,
    isRunning: Boolean,
    onRerun: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = AurisColors
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.elevatedSurface,
        contentColor = palette.textPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("ande_benchmark_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "ANDE PERFORMANCE VERIFICATION",
                        color = palette.electricCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Live on-device CPU, SIMD NEON, Direct WAV/PCM, MediaCodec & DSP headroom benchmark",
                        color = palette.textTertiary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close Benchmark", tint = palette.textSecondary)
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            if (isRunning || report == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        color = palette.electricCyan,
                        modifier = Modifier.size(22.dp),
                        strokeWidth = 2.5.dp
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Running live native & DSP benchmarks...",
                        color = palette.textSecondary,
                        fontSize = 12.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
            } else {
                EngineTruthRow(
                    label = "Hardware & Native Bridge",
                    value = "Arch: ${report.capabilities.architecture} • Cores: ${report.capabilities.cpuCores} • NEON: ${report.capabilities.hasNeon} • Native .so: ${report.capabilities.isNativeLoaded}",
                    accent = palette.electricCyan
                )
                HorizontalDivider(color = palette.glassBorder)
                EngineTruthRow(
                    label = "PCM Kernel (${report.simdModeLabel})",
                    value = "SIMD: ${"%.2f".format(report.simdWallMs)} ms (${"%.1f".format(report.simdCpuMs)} ms CPU, ${"%.1f".format(report.simdThroughputMbPerSec)} MB/s)\nScalar Baseline: ${"%.2f".format(report.scalarWallMs)} ms (${"%.1f".format(report.scalarCpuMs)} ms CPU, ${"%.1f".format(report.scalarThroughputMbPerSec)} MB/s)",
                    accent = palette.bitPerfectEmerald
                )
                HorizontalDivider(color = palette.glassBorder)
                val codecNote = if (report.mediaCodecAvailable && report.mediaCodecWallMs != null) {
                    "\nAndroid MediaCodec (WAV): ${"%.2f".format(report.mediaCodecWallMs)} ms (${"%.1f".format(report.mediaCodecThroughputMbPerSec ?: 0.0)} MB/s)"
                } else {
                    "\nAndroid MediaCodec WAV comparison: Unavailable in this runtime"
                }
                EngineTruthRow(
                    label = "Direct WAV/PCM Reader (${report.directWavModeLabel})",
                    value = "Direct Read: ${"%.2f".format(report.directWavWallMs)} ms (${"%.1f".format(report.directWavCpuMs)} ms CPU, ${"%.1f".format(report.directWavThroughputMbPerSec)} MB/s)$codecNote",
                    accent = palette.electricCyan
                )
                HorizontalDivider(color = palette.glassBorder)
                EngineTruthRow(
                    label = "Simultaneous 96 kHz 64-Bit Studio DSP Load",
                    value = "Wall: ${"%.2f".format(report.dspLoadWallMs)} ms • CPU: ${"%.1f".format(report.dspLoadCpuMs)} ms • Speed: ${"%.1f".format(report.dspRealtimeRatio)}x realtime • Underruns: ${report.dspBufferUnderruns}",
                    accent = if (report.dspBufferUnderruns == 0) palette.bitPerfectEmerald else palette.tubeAmber
                )
                HorizontalDivider(color = palette.glassBorder)
                EngineTruthRow(
                    label = "Memory & Buffer Footprint",
                    value = "Peak Working Buffer: ${report.peakAllocatedBufferBytes / 1024L} KB • Heap Delta: ${report.heapDeltaKb} KB",
                    accent = palette.textPrimary
                )
                Text(
                    text = report.summaryNote,
                    color = palette.textTertiary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )

                Button(
                    onClick = onRerun,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.electricCyan,
                        contentColor = palette.accentOnPrimary
                    ),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("rerun_ande_benchmark_button")
                ) {
                    Text(
                        text = "Re-Run Benchmark",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        }
    }
}

