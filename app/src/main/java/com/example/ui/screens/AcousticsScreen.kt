package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.analysis.SpectralConfig
import com.example.audio.analysis.SpectralObservatoryEngine
import com.example.audio.analysis.SpectralTelemetryState
import com.example.audio.dsp.AudioAnalysisSnapshot
import com.example.audio.dsp.DeviceEqProfile
import com.example.audio.dsp.DeviceOutputIdentity
import com.example.audio.dsp.DspClipTelemetry
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.dsp.DspProcessorStage
import com.example.audio.dsp.DspSettings
import com.example.audio.dsp.DynamicsTelemetry
import com.example.audio.dsp.FirEngineDiagnostics
import com.example.audio.dsp.FirImpulseSummary
import com.example.audio.dsp.PeqBandUtils
import com.example.audio.dsp.PeqFilterType
import com.example.audio.stems.StemSettings
import com.example.ui.components.dsp.AnalysisDisplayMode
import com.example.ui.components.dsp.AnalysisInspector
import com.example.ui.components.dsp.AnalysisVisualizersCanvas
import com.example.ui.components.dsp.DeviceEqProfilesCard
import com.example.ui.components.dsp.DspPresetSelectorSheet
import com.example.ui.components.dsp.DspResetAndSettingsSheet
import com.example.ui.components.dsp.DspToolsInfographicDialog
import com.example.ui.components.dsp.DynamicsInspector
import com.example.ui.components.dsp.DynamicsTransferCanvas
import android.net.Uri
import com.example.audio.spatial.SpatialRuntimeState
import com.example.ui.components.dsp.FirConvolutionInspector
import com.example.ui.components.dsp.FirResponseAndWaveformCanvas
import com.example.ui.components.dsp.FullscreenSpectralObservatoryDialog
import com.example.ui.components.dsp.HarmonicInspector
import com.example.ui.components.dsp.HarmonicTransferCanvas
import com.example.ui.components.dsp.MasteringInspector
import com.example.ui.components.dsp.PeqBandInspector
import com.example.ui.components.dsp.PeqResponseCanvas
import com.example.ui.components.dsp.PresetTechnicalDocsDialog
import com.example.ui.components.dsp.SpatialInspector
import com.example.ui.components.dsp.SpatialSoundfieldCanvas
import com.example.ui.components.dsp.SpectralObservatoryPanel
import com.example.ui.components.cinencciGlassPanel
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import kotlin.math.abs
import kotlin.math.log10

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AcousticsScreen(
    dspSettings: DspSettings,
    presets: List<DspPresetEntity>,
    stemSettings: StemSettings,
    dspClipTelemetry: DspClipTelemetry = DspClipTelemetry(),
    dynamicsTelemetry: DynamicsTelemetry = DynamicsTelemetry(),
    analysisSnapshot: AudioAnalysisSnapshot = AudioAnalysisSnapshot(),
    firSummary: FirImpulseSummary = FirImpulseSummary(),
    presetNotes: Map<String, String> = emptyMap(),
    activeSampleRateHz: Int = 48000,
    onUpdateDspSettings: (DspSettings) -> Unit,
    onToggleAntiClipping: (Boolean) -> Unit = { enabled ->
        onUpdateDspSettings(
            dspSettings.copy(replayGain = dspSettings.replayGain.copy(preventClipping = enabled))
        )
    },
    onSaveCustomPreset: (String, DspSettings) -> Unit,
    onSaveCustomPresetDetailed: ((name: String, category: String, settings: DspSettings, notes: String) -> Unit)? = null,
    onDeleteCustomPreset: (Long) -> Unit,
    onApplyDspPreset: (DspPresetEntity) -> Unit,
    onDuplicatePreset: (DspPresetEntity, String) -> Unit = { _, _ -> },
    onRenameCustomPreset: (Long, String) -> Unit = { _, _ -> },
    onUpdatePresetNote: (DspPresetEntity?, String, String) -> Unit = { _, _, _ -> },
    onRestoreFactoryPresets: () -> Unit = {},
    onImportCustomFirWav: (uriStr: String, displayName: String) -> Unit = { _, _ -> },
    onResetEqBands: () -> Unit = {},
    onResetFirConfiguration: () -> Unit = {},
    onResetDynamicsSettings: () -> Unit = {},
    onResetSpatialSettings: () -> Unit = {},
    onResetSelectedProcessor: (DspProcessorStage) -> Unit = {},
    onResetCurrentPresetParameters: () -> Unit = {},
    onResetAllDspSettings: () -> Unit = {},
    onUpdateStemSettings: (StemSettings) -> Unit,
    onResetStemNeutral: () -> Unit,
    spatialRuntimeState: SpatialRuntimeState = SpatialRuntimeState(),
    onLoadCustomSofa: (Uri, String?) -> Unit = { _, _ -> },
    onClearCustomSofa: () -> Unit = {},
    onRecenterHeadTracking: () -> Unit = {},
    spectralTelemetry: SpectralTelemetryState = SpectralTelemetryState(),
    spectralConfig: SpectralConfig = SpectralConfig(),
    spectralFrozen: Boolean = false,
    onCopySpectralWaterfallPixels: (IntArray) -> Boolean = { false },
    onSampleSpectralCursor: (Float, Float) -> SpectralObservatoryEngine.CursorMeasurement = { _, _ ->
        SpectralObservatoryEngine.CursorMeasurement(1000f, -120f, 0f, "L+R")
    },
    onUpdateSpectralConfig: ((SpectralConfig) -> SpectralConfig) -> Unit = {},
    onToggleSpectralFreeze: (Boolean) -> Unit = {},
    onResetSpectralPeakHold: () -> Unit = {},
    firDiagnostics: FirEngineDiagnostics = FirEngineDiagnostics(),
    onRetryCustomFir: () -> Unit = {},
    onConfirmResampledCustomFir: () -> Unit = {},
    onDismissCustomFirWarning: () -> Unit = {},
    onRerunFirBenchmark: () -> Unit = {},
    isSimpleMode: Boolean = false,
    isCinencciSoundEnabled: Boolean = false,
    onToggleCinencciSound: (Boolean) -> Unit = {},
    onSwitchToStudioMode: () -> Unit = {},
    activeOutputDevice: DeviceOutputIdentity? = null,
    deviceEqProfiles: List<DeviceEqProfile> = emptyList(),
    isDeviceEqAutoSwitchEnabled: Boolean = true,
    onToggleDeviceEqAutoSwitch: (Boolean) -> Unit = {},
    onAssignPresetToDevice: (DeviceOutputIdentity, DspPresetEntity) -> Unit = { _, _ -> },
    onAssignCurrentPresetToActiveDevice: () -> Unit = {},
    onToggleDeviceProfileAutoApply: (String, Boolean) -> Unit = { _, _ -> },
    onRemoveDeviceEqProfile: (String) -> Unit = {},
    onApplyDeviceEqProfile: (DeviceEqProfile) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    var selectedSection by remember { mutableIntStateOf(0) } // 0 = Studio DSP, 1 = Stem Isolation
    var activeStage by remember { mutableStateOf(DspProcessorStage.PARAMETRIC_EQ) }
    var selectedBandIndex by remember { mutableIntStateOf(0) }
    var lastDraggedBandIndex by remember { mutableIntStateOf(0) }
    var isPeqCanvasLocked by remember { mutableStateOf(true) } // Locked by default to protect accidental touch edits
    var isChainExpanded by remember { mutableStateOf(false) }
    var showLiveFftOverlay by remember { mutableStateOf(false) }
    var analysisMode by remember { mutableStateOf(AnalysisDisplayMode.SPECTROGRAM) }
    var freezeAnalysis by remember { mutableStateOf(false) }
    var frozenSnapshot by remember { mutableStateOf(analysisSnapshot) }

    LaunchedEffect(analysisSnapshot, freezeAnalysis) {
        if (!freezeAnalysis) {
            frozenSnapshot = analysisSnapshot
        }
    }
    val effectiveSnapshot = if (freezeAnalysis) frozenSnapshot else analysisSnapshot

    var showPresetSheet by remember { mutableStateOf(false) }
    var showDspSettingsSheet by remember { mutableStateOf(false) }
    var showDspInfographicDialog by remember { mutableStateOf(false) }
    var showFullscreenObservatory by remember { mutableStateOf(false) }
    var docsTargetPreset by remember { mutableStateOf<DspPresetEntity?>(null) }
    var showTechDocsDialog by remember { mutableStateOf(false) }

    val activePresetEntity = remember(presets, dspSettings.activePresetId, dspSettings.activePresetName) {
        presets.firstOrNull {
            (dspSettings.activePresetId != 0L && it.id == dspSettings.activePresetId) ||
                it.name.equals(dspSettings.activePresetName, ignoreCase = true)
        }
    }

    if (showDspInfographicDialog) {
        DspToolsInfographicDialog(onDismiss = { showDspInfographicDialog = false })
    }

    if (showFullscreenObservatory) {
        FullscreenSpectralObservatoryDialog(
            telemetry = spectralTelemetry,
            config = spectralConfig,
            isFrozen = spectralFrozen,
            copyWaterfallPixels = onCopySpectralWaterfallPixels,
            sampleCursor = onSampleSpectralCursor,
            onUpdateConfig = onUpdateSpectralConfig,
            onToggleFreeze = onToggleSpectralFreeze,
            onResetPeakHold = onResetSpectralPeakHold,
            onDismiss = { showFullscreenObservatory = false }
        )
    }

    if (showPresetSheet) {
        DspPresetSelectorSheet(
            presets = presets,
            dspSettings = dspSettings,
            presetNotes = presetNotes,
            onApplyPreset = onApplyDspPreset,
            onSaveCustomPreset = { name, cat, notes ->
                if (onSaveCustomPresetDetailed != null) {
                    onSaveCustomPresetDetailed(name, cat, dspSettings, notes)
                } else {
                    onSaveCustomPreset(name, dspSettings)
                }
            },
            onDuplicatePreset = onDuplicatePreset,
            onRenameCustomPreset = onRenameCustomPreset,
            onDeleteCustomPreset = onDeleteCustomPreset,
            onRestoreFactoryPresets = onRestoreFactoryPresets,
            onInspectDocs = { preset ->
                docsTargetPreset = preset
                showTechDocsDialog = true
            },
            onDismiss = { showPresetSheet = false }
        )
    }

    if (showTechDocsDialog) {
        val target = docsTargetPreset ?: activePresetEntity
        val key = target?.name ?: dspSettings.activePresetName.ifBlank { "Custom" }
        val existingNote = presetNotes[key].orEmpty().ifBlank { target?.userNotes.orEmpty() }
        PresetTechnicalDocsDialog(
            preset = target,
            fallbackPresetName = key,
            existingNote = existingNote,
            onSaveNote = { presetKey, note ->
                onUpdatePresetNote(target, presetKey, note)
            },
            onDismiss = { showTechDocsDialog = false }
        )
    }

    if (showDspSettingsSheet) {
        DspResetAndSettingsSheet(
            dspSettings = dspSettings,
            activeStage = activeStage,
            onUpdateDspSettings = onUpdateDspSettings,
            onToggleAntiClipping = onToggleAntiClipping,
            onResetEqBands = onResetEqBands,
            onResetSelectedProcessor = onResetSelectedProcessor,
            onResetFirConfiguration = onResetFirConfiguration,
            onResetDynamicsSettings = onResetDynamicsSettings,
            onResetSpatialSettings = onResetSpatialSettings,
            onResetCurrentPresetParameters = onResetCurrentPresetParameters,
            onRestoreFactoryPresets = onRestoreFactoryPresets,
            onResetAllDspSettings = onResetAllDspSettings,
            onDismiss = { showDspSettingsSheet = false }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Transparent)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .testTag("acoustics_screen"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (activeOutputDevice != null) {
            DeviceEqProfilesCard(
                activeDevice = activeOutputDevice,
                profiles = deviceEqProfiles,
                presets = presets,
                activePresetId = dspSettings.activePresetId,
                activePresetName = dspSettings.activePresetName.ifBlank { "Studio Reference" },
                isAutoSwitchEnabled = isDeviceEqAutoSwitchEnabled,
                onToggleAutoSwitch = onToggleDeviceEqAutoSwitch,
                onAssignPresetToDevice = onAssignPresetToDevice,
                onAssignCurrentPresetToActiveDevice = onAssignCurrentPresetToActiveDevice,
                onToggleProfileAutoApply = onToggleDeviceProfileAutoApply,
                onRemoveProfile = onRemoveDeviceEqProfile,
                onApplyPresetByProfile = onApplyDeviceEqProfile
            )
        }

        if (isSimpleMode) {
            SimpleModeAcousticsCard(
                isCinencciSoundEnabled = isCinencciSoundEnabled,
                isMasterDspEnabled = dspSettings.isMasterDspEnabled,
                activePresetName = dspSettings.activePresetName.ifBlank { "Studio Reference" },
                onToggleCinencciSound = onToggleCinencciSound,
                onToggleMasterDsp = { enabled ->
                    onUpdateDspSettings(dspSettings.copy(isMasterDspEnabled = enabled))
                },
                onOpenPresets = { showPresetSheet = true },
                onSwitchToStudioMode = onSwitchToStudioMode
            )
            return@Column
        }

        // Acoustics Mode Switcher (Studio DSP vs 4-Stem Isolation)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(
                    shape = RoundedCornerShape(14.dp),
                    tintColor = palette.secondarySurface,
                    tintAlpha = if (palette.isDark) 0.64f else 0.72f
                )
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            listOf(0 to "Studio DSP", 1 to "Stem Isolation").forEach { (idx, label) ->
                val active = selectedSection == idx
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 38.dp)
                        .let { base ->
                            if (active) {
                                base.cinencciGlassPanel(
                                    shape = RoundedCornerShape(10.dp),
                                    tintColor = palette.electricCyan,
                                    tintAlpha = 0.92f,
                                    borderColor = palette.electricCyan
                                )
                            } else {
                                base.clip(RoundedCornerShape(10.dp))
                            }
                        }
                        .clickable { selectedSection = idx }
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                        .testTag(if (idx == 0) "tab_studio_dsp" else "tab_stem_isolation"),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (active) palette.accentOnPrimary else palette.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        if (selectedSection == 1) {
            StemIsolationSection(
                stemSettings = stemSettings,
                onUpdateStemSettings = onUpdateStemSettings,
                onResetNeutral = onResetStemNeutral
            )
            return@Column
        }

        // LEVEL 1: Compact DAW Studio DSP Header
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(shape = RoundedCornerShape(16.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .cinencciGlassPanel(
                                shape = RoundedCornerShape(10.dp),
                                tintColor = palette.secondarySurface,
                                tintAlpha = if (palette.isDark) 0.62f else 0.72f
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Default.Equalizer, contentDescription = "Studio DSP", tint = palette.electricCyan, modifier = Modifier.size(18.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Studio DSP",
                            color = palette.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                        val activePresetLabel = dspSettings.activePresetName.ifBlank { "Flat / Reference Bypass" }
                        Text(
                            text = "DSP: ${if (dspSettings.isMasterDspEnabled) "ON" else "OFF"} • Preset: $activePresetLabel • Config: Preserved • 64-Bit: ${if (dspSettings.is64BitProcessingEnabled) "ON" else "OFF"}",
                            color = if (dspSettings.isMasterDspEnabled) palette.bitPerfectEmerald else palette.textSecondary,
                            fontSize = 10.sp,
                            fontFamily = PlusJakartaSans,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("studio_dsp_status_line")
                        )
                    }
                }
                Switch(
                    checked = dspSettings.isMasterDspEnabled,
                    onCheckedChange = { enabled ->
                        onUpdateDspSettings(dspSettings.copy(isMasterDspEnabled = enabled))
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = palette.accentOnPrimary,
                        checkedTrackColor = palette.bitPerfectEmerald,
                        uncheckedThumbColor = palette.textTertiary,
                        uncheckedTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.testTag("master_dsp_switch")
                )
            }

            // Preset Selector Dropdown/Sheet Trigger + Technical Info + DSP Settings & Reset
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(12.dp),
                            tintColor = palette.secondarySurface,
                            tintAlpha = if (palette.isDark) 0.62f else 0.72f
                        )
                        .clickable { showPresetSheet = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("preset_selector_button"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = dspSettings.activePresetName.ifBlank { "Select Preset" },
                        color = palette.textPrimary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 4.dp)
                    )
                    Icon(Icons.Default.ArrowDropDown, contentDescription = "Open Presets", tint = palette.electricCyan, modifier = Modifier.size(20.dp))
                }

                IconButton(
                    onClick = { showDspInfographicDialog = true },
                    modifier = Modifier
                        .size(44.dp)
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(12.dp),
                            tintColor = palette.secondarySurface,
                            tintAlpha = if (palette.isDark) 0.62f else 0.72f,
                            accentColor = palette.bitPerfectEmerald
                        )
                        .testTag("dsp_tools_infographic_button")
                ) {
                    Icon(Icons.Default.MenuBook, contentDescription = "DSP Tools Guide", tint = palette.bitPerfectEmerald, modifier = Modifier.size(18.dp))
                }

                IconButton(
                    onClick = {
                        docsTargetPreset = activePresetEntity
                        showTechDocsDialog = true
                    },
                    modifier = Modifier
                        .size(44.dp)
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(12.dp),
                            tintColor = palette.secondarySurface,
                            tintAlpha = if (palette.isDark) 0.62f else 0.72f
                        )
                        .testTag("preset_tech_docs_button")
                ) {
                    Icon(Icons.Default.Info, contentDescription = "Preset Documentation", tint = palette.electricCyan, modifier = Modifier.size(18.dp))
                }

                IconButton(
                    onClick = { showDspSettingsSheet = true },
                    modifier = Modifier
                        .size(44.dp)
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(12.dp),
                            tintColor = palette.secondarySurface,
                            tintAlpha = if (palette.isDark) 0.62f else 0.72f,
                            accentColor = palette.tubeAmber
                        )
                        .testTag("dsp_settings_button")
                ) {
                    Icon(Icons.Default.Settings, contentDescription = "DSP Settings & Resets", tint = palette.tubeAmber, modifier = Modifier.size(18.dp))
                }
            }
        }

        // LEVEL 2: Collapsible Processing Chain Strip + Workspace Selector
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(shape = RoundedCornerShape(14.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { isChainExpanded = !isChainExpanded }
                    .padding(vertical = 2.dp)
                    .testTag("processing_chain_toggle"),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "SIGNAL CHAIN: DECODER -> ${activeStage.chainCode} -> OUTPUT",
                    color = palette.textSecondary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                )
                Icon(
                    imageVector = if (isChainExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = "Toggle Signal Chain",
                    tint = palette.electricCyan,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = isChainExpanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 4.dp)
                        .testTag("processing_chain_bar"),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ChainNode("Decoder", isActive = true, isSelected = false, onClick = null)
                    ChainArrow()
                    ChainNode(
                        label = "PEQ",
                        isActive = dspSettings.isMasterDspEnabled && dspSettings.isPeqEnabled && dspSettings.peqBands.any { it.isEnabled && (abs(it.gainDb) > 0.01f || it.filterType != PeqFilterType.PEAKING) },
                        isSelected = activeStage == DspProcessorStage.PARAMETRIC_EQ,
                        onClick = { activeStage = DspProcessorStage.PARAMETRIC_EQ }
                    )
                    ChainArrow()
                    ChainNode(
                        label = "FIR",
                        isActive = dspSettings.isMasterDspEnabled && dspSettings.convolution.isEnabled,
                        isSelected = activeStage == DspProcessorStage.FIR_CONVOLUTION,
                        onClick = { activeStage = DspProcessorStage.FIR_CONVOLUTION }
                    )
                    ChainArrow()
                    ChainNode(
                        label = "Spatial",
                        isActive = dspSettings.isMasterDspEnabled && (dspSettings.spatial.safEnabled || dspSettings.crossfeed.isEnabled || abs(dspSettings.spatial.stereoWidth - 1f) > 0.01f || dspSettings.spatial.isMonoFold),
                        isSelected = activeStage == DspProcessorStage.SPATIAL,
                        onClick = { activeStage = DspProcessorStage.SPATIAL }
                    )
                    ChainArrow()
                    ChainNode(
                        label = "Dynamics",
                        isActive = dspSettings.isMasterDspEnabled && (dspSettings.dynamics.isEnabled || dspSettings.dynamics.limiterEnabled),
                        isSelected = activeStage == DspProcessorStage.DYNAMICS,
                        onClick = { activeStage = DspProcessorStage.DYNAMICS }
                    )
                    ChainArrow()
                    ChainNode(
                        label = "Harmonic",
                        isActive = dspSettings.isMasterDspEnabled && dspSettings.harmonic.isEnabled,
                        isSelected = activeStage == DspProcessorStage.HARMONIC,
                        onClick = { activeStage = DspProcessorStage.HARMONIC }
                    )
                    ChainArrow()
                    ChainNode(
                        label = "Mastering",
                        isActive = dspSettings.isMasterDspEnabled && (dspSettings.replayGain.isEnabled || dspSettings.replayGain.preventClipping),
                        isSelected = activeStage == DspProcessorStage.MASTERING,
                        onClick = { activeStage = DspProcessorStage.MASTERING }
                    )
                    ChainArrow()
                    ChainNode("Output", isActive = true, isSelected = false, onClick = null)
                }
            }

            // Compact Workspace Selector Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                DspProcessorStage.entries.forEach { stage ->
                    val selected = activeStage == stage
                    Box(
                        modifier = Modifier
                            .cinencciGlassPanel(
                                shape = RoundedCornerShape(10.dp),
                                tintColor = if (selected) palette.electricCyan else palette.secondarySurface,
                                tintAlpha = if (selected) 0.92f else (if (palette.isDark) 0.60f else 0.70f),
                                borderColor = if (selected) palette.electricCyan else palette.glassBorder
                            )
                            .clickable { activeStage = stage }
                            .padding(horizontal = 11.dp, vertical = 7.dp)
                            .testTag("dsp_stage_${stage.name.lowercase()}")
                    ) {
                        Text(
                            text = stage.title,
                            color = if (selected) palette.accentOnPrimary else palette.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }
        }

        // LEVEL 3: Responsive DAW Canvas + Active Parameter Inspector (or Full-Width Spectral Observatory)
        if (activeStage == DspProcessorStage.ANALYSIS &&
            (analysisMode == AnalysisDisplayMode.SPECTROGRAM || analysisMode == AnalysisDisplayMode.SPECTRUM)
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                SpectralObservatoryPanel(
                    telemetry = spectralTelemetry,
                    config = spectralConfig,
                    isFrozen = spectralFrozen,
                    isFullscreenMode = false,
                    copyWaterfallPixels = onCopySpectralWaterfallPixels,
                    sampleCursor = onSampleSpectralCursor,
                    onUpdateConfig = onUpdateSpectralConfig,
                    onToggleFreeze = onToggleSpectralFreeze,
                    onResetPeakHold = onResetSpectralPeakHold,
                    onToggleFullscreen = { showFullscreenObservatory = true }
                )

                // Secondary quick switcher to classical Scope / Vectorscope views when needed
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cinencciGlassPanel(shape = RoundedCornerShape(12.dp))
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text("INSTRUMENT MODE", color = palette.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            AnalysisDisplayMode.SPECTROGRAM to "Observatory",
                            AnalysisDisplayMode.OSCILLOSCOPE to "Scope",
                            AnalysisDisplayMode.VECTORSCOPE to "Vectorscope"
                        ).forEach { (m, label) ->
                            val selected = analysisMode == m || (m == AnalysisDisplayMode.SPECTROGRAM && analysisMode == AnalysisDisplayMode.SPECTRUM)
                            Box(
                                modifier = Modifier
                                    .cinencciGlassPanel(
                                        shape = RoundedCornerShape(8.dp),
                                        tintColor = if (selected) palette.electricCyan else palette.secondarySurface,
                                        tintAlpha = if (selected) 0.18f else (if (palette.isDark) 0.58f else 0.68f),
                                        borderColor = if (selected) palette.electricCyan else palette.glassBorder
                                    )
                                    .clickable { analysisMode = m }
                                    .padding(horizontal = 9.dp, vertical = 5.dp)
                                    .testTag("analysis_mode_${m.name.lowercase()}")
                            ) {
                                Text(label, color = if (selected) palette.electricCyan else palette.textSecondary, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                            }
                        }
                    }
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val isWideLayout = maxWidth >= 700.dp

                val canvasBlock: @Composable (Modifier) -> Unit = { mod ->
                    Box(modifier = mod) {
                        when (activeStage) {
                            DspProcessorStage.PARAMETRIC_EQ -> PeqResponseCanvas(
                                bands = dspSettings.peqBands,
                                selectedBandIndex = selectedBandIndex,
                                sampleRateHz = activeSampleRateHz,
                                isInteractive = dspSettings.isMasterDspEnabled,
                                showLiveFftOverlay = showLiveFftOverlay,
                                analysisSnapshot = effectiveSnapshot,
                                isCanvasLocked = isPeqCanvasLocked,
                                onToggleCanvasLock = { isPeqCanvasLocked = !isPeqCanvasLocked },
                                isPeqEnabled = dspSettings.isPeqEnabled,
                                onSelectBand = { selectedBandIndex = it },
                                onDragBand = { idx, freq, gain ->
                                    if (idx in dspSettings.peqBands.indices) {
                                        lastDraggedBandIndex = idx
                                        val updated = dspSettings.peqBands.toMutableList()
                                        val cur = updated[idx]
                                        val snappedGain = Math.round(gain * 10f) / 10f
                                        updated[idx] = cur.copy(
                                            freqHz = freq,
                                            gainDb = if (cur.filterType == PeqFilterType.HIGH_PASS || cur.filterType == PeqFilterType.LOW_PASS || cur.filterType == PeqFilterType.NOTCH || cur.filterType == PeqFilterType.BAND_PASS) cur.gainDb else snappedGain
                                        )
                                        onUpdateDspSettings(dspSettings.copy(peqBands = updated, activePresetName = "Custom"))
                                    }
                                },
                                onDragFinished = {
                                    val idx = lastDraggedBandIndex.coerceIn(0, dspSettings.peqBands.lastIndex.coerceAtLeast(0))
                                    val edited = dspSettings.peqBands.getOrNull(idx)
                                    if (edited != null) {
                                        val (sorted, newIdx) = PeqBandUtils.updateBandAndSortByFrequency(dspSettings.peqBands, idx, edited)
                                        onUpdateDspSettings(dspSettings.copy(peqBands = sorted, activePresetName = "Custom"))
                                        selectedBandIndex = newIdx
                                    }
                                }
                            )
                            DspProcessorStage.FIR_CONVOLUTION -> FirResponseAndWaveformCanvas(summary = firSummary)
                            DspProcessorStage.DYNAMICS -> DynamicsTransferCanvas(config = dspSettings.dynamics, telemetry = dynamicsTelemetry)
                            DspProcessorStage.SPATIAL -> SpatialSoundfieldCanvas(spatialConfig = dspSettings.spatial, spatialRuntimeState = spatialRuntimeState)
                            DspProcessorStage.HARMONIC -> HarmonicTransferCanvas(config = dspSettings.harmonic)
                            DspProcessorStage.MASTERING -> AnalysisVisualizersCanvas(mode = AnalysisDisplayMode.SPECTRUM, snapshot = effectiveSnapshot)
                            DspProcessorStage.ANALYSIS -> AnalysisVisualizersCanvas(mode = analysisMode, snapshot = effectiveSnapshot)
                        }
                    }
                }

                val inspectorBlock: @Composable (Modifier) -> Unit = { mod ->
                    Box(modifier = mod) {
                        when (activeStage) {
                            DspProcessorStage.PARAMETRIC_EQ -> PeqBandInspector(
                                dspSettings = dspSettings,
                                selectedBandIndex = selectedBandIndex,
                                showLiveFftOverlay = showLiveFftOverlay,
                                onToggleLiveFftOverlay = { showLiveFftOverlay = it },
                                onSelectBand = { selectedBandIndex = it },
                                onUpdateSettings = onUpdateDspSettings,
                                onResetEqBands = onResetEqBands
                            )
                            DspProcessorStage.FIR_CONVOLUTION -> FirConvolutionInspector(
                                dspSettings = dspSettings,
                                firSummary = firSummary,
                                onUpdateSettings = onUpdateDspSettings,
                                onImportCustomFirWav = onImportCustomFirWav,
                                onResetFir = onResetFirConfiguration,
                                firDiagnostics = firDiagnostics,
                                onRetryCustomFir = onRetryCustomFir,
                                onConfirmResampledCustomFir = onConfirmResampledCustomFir,
                                onDismissCustomFirWarning = onDismissCustomFirWarning,
                                onRerunBenchmark = onRerunFirBenchmark
                            )
                            DspProcessorStage.DYNAMICS -> DynamicsInspector(
                                dspSettings = dspSettings,
                                telemetry = dynamicsTelemetry,
                                onUpdateSettings = onUpdateDspSettings,
                                onResetDynamics = onResetDynamicsSettings
                            )
                            DspProcessorStage.SPATIAL -> SpatialInspector(
                                dspSettings = dspSettings,
                                onUpdateSettings = onUpdateDspSettings,
                                onResetSpatial = onResetSpatialSettings,
                                spatialRuntimeState = spatialRuntimeState,
                                onLoadCustomSofa = onLoadCustomSofa,
                                onClearCustomSofa = onClearCustomSofa,
                                onRecenterHeadTracking = onRecenterHeadTracking
                            )
                            DspProcessorStage.HARMONIC -> HarmonicInspector(
                                dspSettings = dspSettings,
                                onUpdateSettings = onUpdateDspSettings,
                                onResetHarmonic = { onResetSelectedProcessor(DspProcessorStage.HARMONIC) }
                            )
                            DspProcessorStage.MASTERING -> MasteringInspector(
                                dspSettings = dspSettings,
                                dspClipTelemetry = dspClipTelemetry,
                                analysisSnapshot = effectiveSnapshot,
                                onUpdateSettings = onUpdateDspSettings,
                                onToggleAntiClipping = onToggleAntiClipping,
                                onResetMastering = { onResetSelectedProcessor(DspProcessorStage.MASTERING) }
                            )
                            DspProcessorStage.ANALYSIS -> AnalysisInspector(
                                mode = analysisMode,
                                isFrozen = freezeAnalysis,
                                snapshot = effectiveSnapshot,
                                onSelectMode = { analysisMode = it },
                                onToggleFreeze = { freezeAnalysis = it }
                            )
                        }
                    }
                }

                if (isWideLayout) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        canvasBlock(Modifier.weight(1.25f))
                        inspectorBlock(Modifier.weight(1f))
                    }
                } else {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        canvasBlock(Modifier.fillMaxWidth())
                        inspectorBlock(Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

@Composable
private fun ChainNode(
    label: String,
    isActive: Boolean,
    isSelected: Boolean,
    onClick: (() -> Unit)?
) {
    val palette = CinencciColors
    val borderColor = when {
        isSelected -> palette.electricCyan
        isActive -> palette.bitPerfectEmerald.copy(alpha = 0.6f)
        else -> palette.glassBorder
    }
    Box(
        modifier = Modifier
            .cinencciGlassPanel(
                shape = RoundedCornerShape(8.dp),
                tintColor = if (isSelected) palette.electricCyan else palette.secondarySurface,
                tintAlpha = if (isSelected) 0.18f else (if (palette.isDark) 0.60f else 0.70f),
                borderColor = borderColor
            )
            .let { if (onClick != null) it.clickable { onClick() } else it }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(
            text = label,
            color = if (isSelected) palette.electricCyan else if (isActive) palette.bitPerfectEmerald else palette.textTertiary,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun ChainArrow() {
    val palette = CinencciColors
    Text("->", color = palette.textTertiary, fontSize = 10.sp, fontFamily = PlusJakartaSans)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StemIsolationSection(
    stemSettings: StemSettings,
    onUpdateStemSettings: (StemSettings) -> Unit,
    onResetNeutral: () -> Unit
) {
    val palette = CinencciColors
    var vocals by remember(stemSettings.vocalsGain) { mutableFloatStateOf(stemSettings.vocalsGain) }
    var drums by remember(stemSettings.drumsGain) { mutableFloatStateOf(stemSettings.drumsGain) }
    var bass by remember(stemSettings.bassGain) { mutableFloatStateOf(stemSettings.bassGain) }
    var instruments by remember(stemSettings.instrumentsGain) { mutableFloatStateOf(stemSettings.instrumentsGain) }

    fun formatGainDb(factor: Float): String {
        return when {
            factor <= 0.001f -> "Muted (-inf)"
            abs(factor - 1.0f) < 0.02f -> "0.0 dB (1.0x)"
            else -> {
                val db = 20.0 * log10(factor.toDouble())
                val sign = if (db > 0) "+" else ""
                "$sign%.1f dB (%.2fx)".format(db, factor)
            }
        }
    }

    val stemViolet = Color(0xFFC084FC)

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(shape = RoundedCornerShape(16.dp), accentColor = stemViolet)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text("Real-Time 4-Stem Isolation", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                Text(
                    text = if (stemSettings.isEnabled) "Stem separation active independently of DSP" else "Bypassed (Original stereo mix)",
                    color = if (stemSettings.isEnabled) stemViolet else palette.textTertiary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Switch(
                checked = stemSettings.isEnabled,
                onCheckedChange = { en -> onUpdateStemSettings(stemSettings.copy(isEnabled = en)) },
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = stemViolet,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("master_stems_switch")
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .cinencciGlassPanel(shape = RoundedCornerShape(16.dp), accentColor = stemViolet)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = stemViolet, modifier = Modifier.size(18.dp))
                    Text("4-STEM MIX LEVELS", color = palette.textPrimary, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
                TextButton(
                    onClick = {
                        vocals = 1.0f; drums = 1.0f; bass = 1.0f; instruments = 1.0f
                        onResetNeutral()
                    },
                    modifier = Modifier.testTag("reset_stems_neutral_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = palette.tubeAmber, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Reset 0 dB", color = palette.tubeAmber, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                }
            }

            AcousticsStemSliderCard("Vocals", vocals, formatGainDb(vocals), palette.electricCyan, stemSettings.isEnabled) { g ->
                vocals = g; onUpdateStemSettings(stemSettings.copy(vocalsGain = g))
            }
            AcousticsStemSliderCard("Drums & Percussion", drums, formatGainDb(drums), palette.tubeAmber, stemSettings.isEnabled) { g ->
                drums = g; onUpdateStemSettings(stemSettings.copy(drumsGain = g))
            }
            AcousticsStemSliderCard("Bass & Low-End", bass, formatGainDb(bass), stemViolet, stemSettings.isEnabled) { g ->
                bass = g; onUpdateStemSettings(stemSettings.copy(bassGain = g))
            }
            AcousticsStemSliderCard("Melodies & Instruments", instruments, formatGainDb(instruments), palette.bitPerfectEmerald, stemSettings.isEnabled) { g ->
                instruments = g; onUpdateStemSettings(stemSettings.copy(instrumentsGain = g))
            }
            HorizontalDivider(color = palette.glassBorder)
            Text(
                text = "Stem Isolation operates independently of Studio DSP. Adjusting stem levels alters the PCM output and reflects accurately in the Audio Signal Path audit.",
                color = palette.textTertiary,
                fontSize = 10.5.sp,
                fontFamily = PlusJakartaSans,
                lineHeight = 15.sp
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AcousticsStemSliderCard(
    stemName: String,
    gain: Float,
    gainFormatted: String,
    accentColor: Color,
    enabled: Boolean,
    onGainChange: (Float) -> Unit
) {
    val palette = CinencciColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(
                shape = RoundedCornerShape(12.dp),
                tintColor = palette.secondarySurface,
                tintAlpha = if (palette.isDark) 0.58f else 0.68f,
                accentColor = accentColor
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(stemName, color = if (enabled) palette.textPrimary else palette.textTertiary, fontSize = 12.5.sp, fontWeight = FontWeight.Medium, fontFamily = PlusJakartaSans)
            Text(gainFormatted, color = if (enabled) accentColor else palette.textTertiary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
        }
        Slider(
            value = gain,
            onValueChange = onGainChange,
            valueRange = 0.0f..2.0f,
            enabled = enabled,
            colors = SliderDefaults.colors(
                thumbColor = accentColor,
                activeTrackColor = accentColor,
                inactiveTrackColor = palette.interactiveSurface
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun SimpleModeAcousticsCard(
    isCinencciSoundEnabled: Boolean,
    isMasterDspEnabled: Boolean,
    activePresetName: String,
    onToggleCinencciSound: (Boolean) -> Unit,
    onToggleMasterDsp: (Boolean) -> Unit,
    onOpenPresets: () -> Unit,
    onSwitchToStudioMode: () -> Unit
) {
    val palette = CinencciColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .cinencciGlassPanel(shape = RoundedCornerShape(18.dp))
            .padding(18.dp)
            .testTag("acoustics_simple_mode_card"),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Simple Listening Mode",
                color = palette.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans
            )
            Text(
                text = "Full 64-bit audio quality with distraction-free controls.",
                color = palette.textSecondary,
                fontSize = 12.sp,
                fontFamily = PlusJakartaSans
            )
        }

        HorizontalDivider(color = palette.glassBorder)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Cinencci Sound (ASCA)",
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "Adaptive tonal clarity and masking reduction",
                    color = palette.textTertiary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Switch(
                checked = isCinencciSoundEnabled,
                onCheckedChange = onToggleCinencciSound,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.electricCyan,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("simple_mode_cinencci_sound_switch")
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Sound Preset Engine",
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = if (isMasterDspEnabled) "Active: $activePresetName" else "Bypassed (flat playback)",
                    color = palette.textTertiary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
            Switch(
                checked = isMasterDspEnabled,
                onCheckedChange = onToggleMasterDsp,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = palette.accentOnPrimary,
                    checkedTrackColor = palette.electricCyan,
                    uncheckedThumbColor = palette.textTertiary,
                    uncheckedTrackColor = palette.interactiveSurface
                ),
                modifier = Modifier.testTag("simple_mode_master_dsp_switch")
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(palette.interactiveSurface.copy(alpha = 0.7f))
                .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp))
                .clickable { onOpenPresets() }
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .testTag("simple_mode_preset_picker_btn"),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Equalizer,
                    contentDescription = null,
                    tint = palette.electricCyan,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = activePresetName,
                    color = palette.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = "Choose preset",
                tint = palette.textSecondary
            )
        }

        HorizontalDivider(color = palette.glassBorder)

        TextButton(
            onClick = onSwitchToStudioMode,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("switch_to_studio_mode_btn")
        ) {
            Icon(
                imageVector = Icons.Default.Tune,
                contentDescription = null,
                tint = palette.electricCyan,
                modifier = Modifier.size(18.dp)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "Switch to Studio Mode for PEQ, FIR & Spatial",
                color = palette.electricCyan,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans,
                textAlign = TextAlign.Center
            )
        }
    }
}

