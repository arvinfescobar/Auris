package com.example.ui.screens.studio

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DriveFileRenameOutline
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.FileUpload
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.materialyou.AppIconVariant
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.CinencciWidgetKind
import com.example.ui.theme.materialyou.MaterialYouAppIconConfig
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouProfile
import com.example.ui.theme.materialyou.MaterialYouSplashConfig
import com.example.ui.theme.materialyou.MaterialYouWidgetsConfig
import com.example.ui.theme.materialyou.ProfileImportResult
import com.example.ui.theme.materialyou.SplashAlignment
import com.example.ui.theme.materialyou.SplashBackgroundMode
import com.example.ui.theme.materialyou.SplashLogoStyle
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.WidgetArtworkFitMode
import com.example.ui.theme.materialyou.WidgetButtonStyle
import com.example.ui.theme.materialyou.WidgetProgressStyle
import kotlin.math.roundToInt

@Composable
fun StudioAppIconSection(
    config: MaterialYouAppIconConfig,
    onConfigChange: (MaterialYouAppIconConfig) -> Unit,
    onSelectAppIcon: (AppIconVariant) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou

    StudioSectionCard(
        title = "Launcher App Icon Variant",
        subtitle = "Switches active adaptive launcher alias cleanly without losing library or playback state"
    ) {
        AppIconVariant.entries.forEach { variant ->
            val selected = config.variant == variant
            val (bgTint, fgTint) = when (variant) {
                AppIconVariant.DEFAULT -> Color(0xFF0E141C) to Color(0xFF00E5FF)
                AppIconVariant.MATERIAL_YOU -> scheme.primaryContainer to scheme.onPrimaryContainer
                AppIconVariant.MONOCHROME -> Color(0xFF1A1C1E) to Color(0xFFF2F4F8)
                AppIconVariant.SAPPHIRE_STUDIO -> Color(0xFF1B3B6F) to Color(0xFFE5EEFF)
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) scheme.primaryContainer.copy(alpha = 0.72f) else scheme.surfaceContainerHigh)
                    .border(
                        width = if (selected) 1.5.dp else 1.dp,
                        color = if (selected) scheme.primary else scheme.outlineVariant,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable {
                        onConfigChange(config.copy(variant = variant))
                        onSelectAppIcon(variant)
                    }
                    .padding(12.dp)
                    .testTag("app_icon_variant_${variant.name.lowercase()}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(bgTint)
                        .border(1.dp, scheme.outlineVariant, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = variant.label,
                        tint = fgTint,
                        modifier = Modifier.size(26.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = variant.label,
                        color = if (selected) scheme.onPrimaryContainer else scheme.onSurface,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS)
                    )
                    Text(
                        text = variant.subtitle,
                        color = if (selected) scheme.onPrimaryContainer.copy(alpha = 0.80f) else scheme.onSurfaceVariant,
                        fontSize = 11.5.sp,
                        fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
                    )
                }
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = "Active Icon",
                        tint = scheme.primary
                    )
                }
            }
        }
        Text(
            text = "Android home launchers may take a few seconds to redraw cached shortcut icons after applying.",
            color = scheme.onSurfaceVariant,
            fontSize = 11.sp,
            fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
        )
    }
}

@Composable
fun StudioSplashSection(
    config: MaterialYouSplashConfig,
    onChange: (MaterialYouSplashConfig) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    StudioSectionCard(
        title = "Splash Screen Customization",
        subtitle = "Customize Material You startup logo, polarity backdrop, and fast-launch pacing",
        onResetSection = { onChange(MaterialYouSplashConfig()) },
        resetTestTag = "studio_reset_splash"
    ) {
        StudioChoiceChips(
            label = "Logo Style",
            items = SplashLogoStyle.entries,
            selected = config.logoStyle,
            itemLabel = { it.label },
            onSelect = { onChange(config.copy(logoStyle = it)) },
            tagPrefix = "splash_logo_style"
        )
        StudioChoiceChips(
            label = "Logo Vertical Alignment",
            items = SplashAlignment.entries,
            selected = config.alignment,
            itemLabel = { it.label },
            onSelect = { onChange(config.copy(alignment = it)) }
        )
        StudioChoiceChips(
            label = "Splash Backdrop",
            items = SplashBackgroundMode.entries,
            selected = config.backgroundMode,
            itemLabel = { it.label },
            onSelect = { onChange(config.copy(backgroundMode = it)) },
            scrollable = true
        )
        StudioLabeledSlider("Logo Size", config.logoSizeDp, 110f..240f, "${config.logoSizeDp.roundToInt()} dp", {
            onChange(config.copy(logoSizeDp = it))
        })
        StudioToggleRow("Subtle Reveal Motion", "Gentle fade & scale entrance", config.subtleMotionEnabled, {
            onChange(config.copy(subtleMotionEnabled = it))
        })
        StudioToggleRow("Fast Material You Launch", "Skip multi-second cinematic splash wait (~420ms)", config.fastLaunchEnabled, {
            onChange(config.copy(fastLaunchEnabled = it))
        }, testTag = "splash_fast_launch_switch")

        if (config.logoStyle == SplashLogoStyle.CUSTOM_TINT) {
            StudioColorSwatchRow("Custom Logo Tint", config.customLogoTintArgb, scheme.primary, true, {
                onChange(config.copy(customLogoTintArgb = it))
            })
        }
        if (config.backgroundMode == SplashBackgroundMode.CUSTOM) {
            StudioColorSwatchRow("Custom Splash Background", config.customBackgroundArgb, scheme.background, true, {
                onChange(config.copy(customBackgroundArgb = it))
            })
        }
    }
}

@Composable
fun StudioWidgetsSection(
    config: MaterialYouWidgetsConfig,
    onChange: (MaterialYouWidgetsConfig) -> Unit,
    onRefreshWidgets: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var selectedKind by remember { mutableStateOf(CinencciWidgetKind.STUDIO) }
    val wCfg = config.forKind(selectedKind)

    StudioSectionCard(
        title = "Home-Screen Widgets & Adaptive Cover Art",
        subtitle = selectedKind.description,
        onResetSection = { onChange(MaterialYouWidgetsConfig()) },
        resetTestTag = "studio_reset_widgets"
    ) {
        StudioChoiceChips(
            label = "Widget Layout",
            items = CinencciWidgetKind.entries,
            selected = selectedKind,
            itemLabel = { it.label },
            onSelect = { selectedKind = it },
            scrollable = true,
            tagPrefix = "widget_kind"
        )

        StudioToggleRow(
            title = "Adaptive True-Color Cover Art",
            subtitle = "Adapts 32-bit uncompressed artwork resolution to widget size without upscaling",
            checked = wCfg.hd1080pArtwork,
            onCheckedChange = { checked ->
                onChange(config.updateKind(selectedKind) { it.copy(hd1080pArtwork = checked) })
            },
            testTag = "widget_hd_1080p_switch"
        )

        StudioChoiceChips(
            label = "Artwork Image Fitting",
            items = WidgetArtworkFitMode.entries,
            selected = wCfg.artworkFitMode,
            itemLabel = { it.label },
            onSelect = { fit -> onChange(config.updateKind(selectedKind) { it.copy(artworkFitMode = fit) }) },
            tagPrefix = "widget_fit_mode"
        )

        StudioToggleRow(
            title = "Circular Artwork Mask",
            subtitle = "Render 1:1 widget cover art as a smooth circle",
            checked = wCfg.artworkCircle,
            onCheckedChange = { checked ->
                onChange(config.updateKind(selectedKind) { it.copy(artworkCircle = checked) })
            },
            testTag = "widget_artwork_circle_switch"
        )

        StudioLabeledSlider(
            label = "Artwork Corner Radius",
            value = wCfg.artworkCornerRadiusDp,
            valueRange = 0f..28f,
            valueText = "${wCfg.artworkCornerRadiusDp.roundToInt()}dp",
            onValueChange = { v ->
                onChange(config.updateKind(selectedKind) { it.copy(artworkCornerRadiusDp = v) })
            }
        )

        StudioToggleRow(
            title = "Sync Colors with Material You Theme",
            subtitle = "Automatically harmonize widget surface, controls & progress bar",
            checked = wCfg.syncWithMaterialYouTheme,
            onCheckedChange = { checked ->
                onChange(config.updateKind(selectedKind) { it.copy(syncWithMaterialYouTheme = checked) })
            }
        )

        StudioChoiceChips(
            label = "Control Button Style",
            items = WidgetButtonStyle.entries,
            selected = wCfg.buttonStyle,
            itemLabel = { it.label },
            onSelect = { st -> onChange(config.updateKind(selectedKind) { it.copy(buttonStyle = st) }) }
        )

        StudioChoiceChips(
            label = "Widget Progress Bar",
            items = WidgetProgressStyle.entries,
            selected = wCfg.progressStyle,
            itemLabel = { it.label },
            onSelect = { st -> onChange(config.updateKind(selectedKind) { it.copy(progressStyle = st) }) }
        )

        StudioLabeledSlider("Background Opacity", wCfg.bgTransparency, 0.25f..1.0f, "${(wCfg.bgTransparency * 100f).roundToInt()}%", { v ->
            onChange(config.updateKind(selectedKind) { it.copy(bgTransparency = v) })
        })
        StudioLabeledSlider("Artwork Scale", wCfg.artworkSizeScale, 0.70f..1.30f, "${(wCfg.artworkSizeScale * 100f).roundToInt()}%", { v ->
            onChange(config.updateKind(selectedKind) { it.copy(artworkSizeScale = v) })
        })
        StudioLabeledSlider("Text Scale", wCfg.textScale, 0.80f..1.35f, "${(wCfg.textScale * 100f).roundToInt()}%", { v ->
            onChange(config.updateKind(selectedKind) { it.copy(textScale = v) })
        })

        StudioToggleRow("Show Album Info Line", null, wCfg.showAlbumInfo, { v ->
            onChange(config.updateKind(selectedKind) { it.copy(showAlbumInfo = v) })
        })
        StudioToggleRow("Show Shuffle & Repeat Controls", null, wCfg.showShuffleRepeat, { v ->
            onChange(config.updateKind(selectedKind) { it.copy(showShuffleRepeat = v) })
        })

        if (!wCfg.syncWithMaterialYouTheme) {
            StudioColorSwatchRow("Widget Background", wCfg.customBgArgb, scheme.surfaceContainerHigh, true, { argb ->
                onChange(config.updateKind(selectedKind) { it.copy(customBgArgb = argb) })
            })
            StudioColorSwatchRow("Title Color", wCfg.customTitleArgb, scheme.onSurface, true, { argb ->
                onChange(config.updateKind(selectedKind) { it.copy(customTitleArgb = argb) })
            })
            StudioColorSwatchRow("Play Button Fill", wCfg.customPlayBgArgb, scheme.primary, true, { argb ->
                onChange(config.updateKind(selectedKind) { it.copy(customPlayBgArgb = argb) })
            })
        }

        Button(
            onClick = onRefreshWidgets,
            modifier = Modifier.fillMaxWidth().testTag("push_widget_update_button")
        ) {
            Text("Push Live Update to Home Widgets")
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudioProfilesSection(
    profiles: List<MaterialYouProfile>,
    activeProfileId: String,
    draftConfig: MaterialYouConfig,
    onApplyProfile: (String) -> Unit,
    onSaveProfile: (String, MaterialYouConfig) -> Unit,
    onUpdateProfile: (String, MaterialYouConfig) -> Unit,
    onDuplicateProfile: (String, String?) -> Unit,
    onRenameProfile: (String, String) -> Unit,
    onDeleteProfile: (String) -> Unit,
    onRestoreDefault: () -> Unit,
    onExportJson: (String) -> String,
    onImportJson: (String) -> ProfileImportResult
) {
    val scheme = MaterialTheme.colorScheme
    val my = CinencciMaterialYou
    val context = LocalContext.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current

    var showSaveDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<MaterialYouProfile?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }
    var newNameText by remember { mutableStateOf("") }
    var pasteJsonText by remember { mutableStateOf("") }
    var importError by remember { mutableStateOf<String?>(null) }

    val exportDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            try {
                val json = onExportJson("Cinencci Material You Studio")
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                }
            } catch (_: Throwable) {
            }
        }
    }

    val importDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            try {
                val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val res = onImportJson(text)
                importError = (res as? ProfileImportResult.Error)?.message
            } catch (t: Throwable) {
                importError = t.message ?: "Failed to read selected JSON file"
            }
        }
    }

    StudioSectionCard(
        title = "Custom Profiles & JSON Sharing",
        subtitle = "Save multiple visual setups, export to JSON, or import shared Material You profiles"
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Button(
                onClick = {
                    newNameText = ""
                    showSaveDialog = true
                },
                modifier = Modifier.testTag("save_new_profile_button")
            ) {
                Text("Save As New Profile")
            }
            OutlinedButton(
                onClick = { exportDocLauncher.launch("cinencci_material_you_profile.json") },
                modifier = Modifier.testTag("export_profile_file_button")
            ) {
                Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Export JSON")
            }
            OutlinedButton(
                onClick = {
                    val json = onExportJson("Cinencci Material You Studio")
                    clipboard.setText(AnnotatedString(json))
                },
                modifier = Modifier.testTag("copy_profile_json_button")
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Copy JSON")
            }
            OutlinedButton(
                onClick = { importDocLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                modifier = Modifier.testTag("import_profile_file_button")
            ) {
                Icon(Icons.Default.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Import File")
            }
            OutlinedButton(
                onClick = {
                    pasteJsonText = ""
                    importError = null
                    showImportDialog = true
                },
                modifier = Modifier.testTag("paste_profile_json_button")
            ) {
                Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.size(6.dp))
                Text("Paste JSON")
            }
            TextButton(
                onClick = onRestoreDefault,
                modifier = Modifier.testTag("restore_default_material_you_button")
            ) {
                Text("Restore Defaults")
            }
        }

        if (!importError.isNullOrBlank()) {
            Text(
                text = importError!!,
                color = scheme.error,
                fontSize = 12.sp,
                fontFamily = my.fontFamilyFor(TypographyRole.METADATA),
                modifier = Modifier.testTag("profile_import_error_text")
            )
        }
    }

    StudioSectionCard(
        title = "Saved & Built-in Profiles (${profiles.size})",
        subtitle = "Tap any profile to preview and apply immediately"
    ) {
        profiles.forEach { profile ->
            val isActive = profile.id == activeProfileId
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (isActive) scheme.primaryContainer.copy(alpha = 0.72f) else scheme.surfaceContainerHigh)
                    .border(
                        width = if (isActive) 1.5.dp else 1.dp,
                        color = if (isActive) scheme.primary else scheme.outlineVariant,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .clickable { onApplyProfile(profile.id) }
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("profile_card_${profile.id}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = profile.name,
                        color = if (isActive) scheme.onPrimaryContainer else scheme.onSurface,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS)
                    )
                    Text(
                        text = if (profile.isBuiltIn) "Built-in Preset" else "Custom Profile • ${profile.config.progressBar.style.label}",
                        color = if (isActive) scheme.onPrimaryContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontFamily = my.fontFamilyFor(TypographyRole.METADATA)
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (!profile.isBuiltIn) {
                        TextButton(onClick = { onUpdateProfile(profile.id, draftConfig) }) {
                            Text("Save", fontSize = 11.5.sp)
                        }
                        IconButton(onClick = {
                            newNameText = profile.name
                            renameTarget = profile
                        }) {
                            Icon(Icons.Default.DriveFileRenameOutline, contentDescription = "Rename ${profile.name}", modifier = Modifier.size(18.dp))
                        }
                        IconButton(onClick = { onDeleteProfile(profile.id) }) {
                            Icon(Icons.Default.DeleteOutline, contentDescription = "Delete ${profile.name}", tint = scheme.error, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        TextButton(onClick = { onDuplicateProfile(profile.id, "${profile.name} Copy") }) {
                            Text("Duplicate", fontSize = 11.5.sp)
                        }
                    }
                }
            }
        }
    }

    if (showSaveDialog) {
        AlertDialog(
            onDismissRequest = { showSaveDialog = false },
            title = { Text("Save Custom Material You Profile") },
            text = {
                OutlinedTextField(
                    value = newNameText,
                    onValueChange = { newNameText = it },
                    label = { Text("Profile Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("save_profile_name_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onSaveProfile(newNameText.ifBlank { "Studio Preset" }, draftConfig)
                        showSaveDialog = false
                    },
                    modifier = Modifier.testTag("confirm_save_profile_button")
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showSaveDialog = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Profile") },
            text = {
                OutlinedTextField(
                    value = newNameText,
                    onValueChange = { newNameText = it },
                    label = { Text("New Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    if (newNameText.isNotBlank()) onRenameProfile(target.id, newNameText)
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text("Import Material You JSON") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = pasteJsonText,
                        onValueChange = { pasteJsonText = it },
                        label = { Text("Paste Profile JSON") },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth().testTag("paste_json_input")
                    )
                    if (!importError.isNullOrBlank()) {
                        Text(importError!!, color = scheme.error, fontSize = 11.5.sp)
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        when (val res = onImportJson(pasteJsonText)) {
                            is ProfileImportResult.Success -> {
                                importError = null
                                showImportDialog = false
                            }
                            is ProfileImportResult.Error -> {
                                importError = res.message
                            }
                        }
                    },
                    modifier = Modifier.testTag("confirm_import_json_button")
                ) { Text("Import & Apply") }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) { Text("Cancel") }
            }
        )
    }
}
