package com.example.ui.components.dsp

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.dsp.DspPresetEntity
import com.example.audio.dsp.DspPresetRepository
import com.example.audio.dsp.DspSettings
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DspPresetSelectorSheet(
    presets: List<DspPresetEntity>,
    dspSettings: DspSettings,
    presetNotes: Map<String, String>,
    onApplyPreset: (DspPresetEntity) -> Unit,
    onSaveCustomPreset: (name: String, category: String, notes: String) -> Unit,
    onDuplicatePreset: (source: DspPresetEntity, newName: String) -> Unit,
    onRenameCustomPreset: (id: Long, newName: String) -> Unit,
    onDeleteCustomPreset: (Long) -> Unit,
    onRestoreFactoryPresets: () -> Unit,
    onInspectDocs: (DspPresetEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var showSaveDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DspPresetEntity?>(null) }
    var duplicateTarget by remember { mutableStateOf<DspPresetEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<DspPresetEntity?>(null) }
    var showRestoreConfirm by remember { mutableStateOf(false) }

    val categories = listOf("All", "Reference", "Headphone", "Tonal", "Spatial", "Creative", "Custom")
    val filteredPresets = remember(presets, searchQuery, selectedCategory) {
        presets.filter { p ->
            val catMatch = selectedCategory == "All" ||
                (selectedCategory == "Custom" && !p.isBuiltIn) ||
                p.category.equals(selectedCategory, ignoreCase = true)
            val q = searchQuery.trim().lowercase()
            val textMatch = q.isEmpty() ||
                p.name.lowercase().contains(q) ||
                p.category.lowercase().contains(q)
            catMatch && textMatch
        }
    }

    if (showSaveDialog) {
        PresetNameDialog(
            title = "Save Current Configuration",
            initialName = if (dspSettings.activePresetName.isNotBlank() && dspSettings.activePresetName != "Custom") {
                "${dspSettings.activePresetName} Custom"
            } else {
                "Custom Profile"
            },
            includeNotes = true,
            confirmLabel = "Save Preset",
            inputTag = "custom_preset_name_input",
            confirmTag = "confirm_save_preset_button",
            onConfirm = { name, notes ->
                onSaveCustomPreset(name, "Custom", notes)
                showSaveDialog = false
            },
            onDismiss = { showSaveDialog = false }
        )
    }

    renameTarget?.let { target ->
        PresetNameDialog(
            title = "Rename Custom Preset",
            initialName = target.name,
            includeNotes = false,
            confirmLabel = "Rename",
            inputTag = "rename_preset_input",
            confirmTag = "confirm_rename_preset_button",
            onConfirm = { newName, _ ->
                onRenameCustomPreset(target.id, newName)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }

    duplicateTarget?.let { source ->
        PresetNameDialog(
            title = "Duplicate Preset",
            initialName = "${source.name} Copy",
            includeNotes = false,
            confirmLabel = "Duplicate",
            inputTag = "duplicate_preset_input",
            confirmTag = "confirm_duplicate_preset_button",
            onConfirm = { newName, _ ->
                onDuplicatePreset(source, newName)
                duplicateTarget = null
            },
            onDismiss = { duplicateTarget = null }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = palette.elevatedSurface,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Delete Custom Preset?", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans) },
            text = {
                Text(
                    text = "Delete \"${target.name}\"? Factory presets are protected and unaffected.",
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    fontFamily = PlusJakartaSans
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteCustomPreset(target.id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.errorRed),
                    modifier = Modifier.testTag("confirm_delete_custom_preset_button")
                ) {
                    Text("Delete", color = Color.White, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                }
            }
        )
    }

    if (showRestoreConfirm) {
        AlertDialog(
            onDismissRequest = { showRestoreConfirm = false },
            containerColor = palette.elevatedSurface,
            shape = RoundedCornerShape(20.dp),
            title = { Text("Restore Factory Presets?", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans) },
            text = {
                Text(
                    text = "Re-inserts any missing built-in factory presets. Your custom presets and notes remain intact.",
                    color = palette.textSecondary,
                    fontSize = 12.5.sp,
                    fontFamily = PlusJakartaSans
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRestoreFactoryPresets()
                        showRestoreConfirm = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                    modifier = Modifier.testTag("confirm_restore_factory_presets_button")
                ) {
                    Text("Restore", color = palette.accentOnPrimary, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            },
            dismissButton = {
                TextButton(onClick = { showRestoreConfirm = false }) {
                    Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                }
            }
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = palette.pitchBlack,
        dragHandle = null,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("preset_selector_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = "STUDIO DSP PRESETS",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                    Text(
                        text = "Factory targets protected • Custom presets editable",
                        color = palette.textTertiary,
                        fontSize = 11.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close Presets", tint = palette.textSecondary)
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = { showSaveDialog = true },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 140.dp)
                        .heightIn(min = 44.dp)
                        .testTag("save_custom_preset_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, tint = palette.accentOnPrimary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save Current", color = palette.accentOnPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }

                OutlinedButton(
                    onClick = { showRestoreConfirm = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 44.dp)
                        .testTag("sheet_restore_factory_button")
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = palette.tubeAmber, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Factory", color = palette.tubeAmber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter presets by name or category", color = palette.textTertiary, fontSize = 12.sp, fontFamily = PlusJakartaSans) },
                singleLine = true,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = palette.electricCyan,
                    unfocusedBorderColor = palette.glassBorder,
                    focusedTextColor = palette.textPrimary,
                    unfocusedTextColor = palette.textPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("preset_search_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                categories.forEach { cat ->
                    val active = selectedCategory == cat
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { selectedCategory = cat }
                            .background(if (active) palette.electricCyan.copy(alpha = 0.16f) else palette.secondarySurface)
                            .border(1.dp, if (active) palette.electricCyan else palette.glassBorder, RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                            .testTag("preset_cat_${cat.lowercase()}")
                    ) {
                        Text(
                            text = cat,
                            color = if (active) palette.electricCyan else palette.textSecondary,
                            fontSize = 11.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            if (filteredPresets.isEmpty()) {
                Text(
                    text = "No matching presets found.",
                    color = palette.textTertiary,
                    fontSize = 12.sp,
                    fontFamily = PlusJakartaSans,
                    modifier = Modifier.padding(vertical = 12.dp)
                )
            } else {
                filteredPresets.forEach { preset ->
                    val isSelected = (dspSettings.activePresetId != 0L && dspSettings.activePresetId == preset.id) ||
                        dspSettings.activePresetName.equals(preset.name, ignoreCase = true)
                    val note = presetNotes[preset.name].orEmpty().ifBlank { preset.userNotes }
                    PresetRowCard(
                        preset = preset,
                        isSelected = isSelected,
                        hasPersonalNote = note.isNotBlank(),
                        onApply = {
                            onApplyPreset(preset)
                            onDismiss()
                        },
                        onInspectDocs = { onInspectDocs(preset) },
                        onDuplicate = { duplicateTarget = preset },
                        onRename = if (!preset.isBuiltIn) {
                            { renameTarget = preset }
                        } else null,
                        onDelete = if (!preset.isBuiltIn) {
                            { deleteTarget = preset }
                        } else null
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PresetRowCard(
    preset: DspPresetEntity,
    isSelected: Boolean,
    hasPersonalNote: Boolean,
    onApply: () -> Unit,
    onInspectDocs: () -> Unit,
    onDuplicate: () -> Unit,
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    val palette = CinencciColors
    val fontScale = LocalDensity.current.fontScale
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { onApply() }
            .background(if (isSelected) palette.electricCyan.copy(alpha = 0.12f) else palette.elevatedSurface)
            .border(1.dp, if (isSelected) palette.electricCyan else palette.glassBorder, RoundedCornerShape(12.dp))
            .padding(12.dp)
            .testTag("preset_item_${preset.name}")
    ) {
        val stackActions = maxWidth < 330.dp || fontScale >= 1.35f
        val titleAndBadges: @Composable (Modifier) -> Unit = { colMod ->
            Column(modifier = colMod) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isSelected) {
                        Icon(Icons.Default.Check, contentDescription = "Active", tint = palette.electricCyan, modifier = Modifier.size(15.dp))
                    }
                    Text(
                        text = preset.name,
                        color = if (isSelected) palette.electricCyan else palette.textPrimary,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    BadgeChip(
                        text = if (preset.isBuiltIn) "FACTORY" else "CUSTOM",
                        accent = if (preset.isBuiltIn) palette.bitPerfectEmerald else palette.tubeAmber
                    )
                    BadgeChip(text = preset.category.uppercase(), accent = palette.textSecondary)
                    if (hasPersonalNote) {
                        BadgeChip(text = "NOTES", accent = palette.electricCyan)
                    }
                }
            }
        }
        val actionIcons: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = onInspectDocs,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("docs_preset_${preset.name}")
                ) {
                    Icon(Icons.Default.Info, contentDescription = "Technical Documentation", tint = palette.electricCyan, modifier = Modifier.size(18.dp))
                }
                IconButton(
                    onClick = onDuplicate,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("duplicate_preset_${preset.name}")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = "Duplicate Preset", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
                }
                if (onRename != null) {
                    IconButton(
                        onClick = onRename,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("rename_preset_${preset.name}")
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Rename Preset", tint = palette.textSecondary, modifier = Modifier.size(17.dp))
                    }
                }
                if (onDelete != null) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .size(40.dp)
                            .testTag("delete_preset_${preset.name}")
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = "Delete Custom Preset", tint = palette.errorRed, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }

        if (stackActions) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                titleAndBadges(Modifier.fillMaxWidth())
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    actionIcons()
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                titleAndBadges(Modifier.weight(1f).padding(end = 6.dp))
                actionIcons()
            }
        }
    }
}

@Composable
fun PresetTechnicalDocsDialog(
    preset: DspPresetEntity?,
    fallbackPresetName: String,
    existingNote: String,
    onSaveNote: (presetKey: String, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val presetName = preset?.name ?: fallbackPresetName
    val resolvedEntity = remember(preset, presetName) {
        preset ?: DspPresetEntity(
            name = presetName,
            category = "Custom",
            peqGainsCsv = "",
            peqFreqsCsv = "",
            peqQsCsv = ""
        )
    }
    val docs = remember(resolvedEntity) { DspPresetRepository.getDocumentationForPreset(resolvedEntity) }
    var noteDraft by remember(presetName, existingNote) { mutableStateOf(existingNote) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.elevatedSurface,
        shape = RoundedCornerShape(20.dp),
        title = {
            Column {
                Text(
                    text = docs.presetName,
                    color = palette.electricCyan,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "${docs.category} • ${docs.basisClassification}",
                    color = palette.textTertiary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .testTag("preset_tech_docs_dialog"),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                DocsSection("Intended Purpose", docs.purpose)
                DocsSection("Reference Target / Equipment", docs.referenceTargetOrEquipment)
                DocsSection("Processing Algorithm", docs.processingAlgorithm)
                DocsSection("Expected Behavior", docs.expectedBehavior)
                DocsSection("Known Limitations", docs.knownLimitations)
                if (docs.sourceCitation.isNotBlank()) {
                    DocsSection(
                        "Technical Source",
                        if (docs.referenceUrl.isNotBlank()) "${docs.sourceCitation}\n${docs.referenceUrl}" else docs.sourceCitation
                    )
                }
                HorizontalDivider(color = palette.glassBorder)
                Text(
                    text = "Personal Preset Notes",
                    color = palette.textPrimary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                OutlinedTextField(
                    value = noteDraft,
                    onValueChange = { noteDraft = it },
                    placeholder = { Text("Add IEM/headphone pairing notes...", color = palette.textTertiary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans) },
                    minLines = 2,
                    maxLines = 4,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.electricCyan,
                        unfocusedBorderColor = palette.glassBorder,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("preset_notes_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSaveNote(presetName, noteDraft)
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("save_preset_note_button")
            ) {
                Text("Save Note", color = palette.accentOnPrimary, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = palette.textSecondary, fontFamily = PlusJakartaSans)
            }
        }
    )
}

@Composable
private fun DocsSection(title: String, body: String) {
    val palette = CinencciColors
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = title,
            color = palette.bitPerfectEmerald,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans
        )
        Text(
            text = body,
            color = palette.textSecondary,
            fontSize = 11.5.sp,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun BadgeChip(text: String, accent: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(accent.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            color = accent,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans
        )
    }
}

@Composable
private fun PresetNameDialog(
    title: String,
    initialName: String,
    includeNotes: Boolean,
    confirmLabel: String,
    inputTag: String,
    confirmTag: String,
    onConfirm: (name: String, notes: String) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    var name by remember { mutableStateOf(initialName) }
    var notes by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.elevatedSurface,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    placeholder = { Text("Preset name", color = palette.textTertiary, fontFamily = PlusJakartaSans) },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = palette.electricCyan,
                        unfocusedBorderColor = palette.glassBorder,
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag(inputTag)
                )
                if (includeNotes) {
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        placeholder = { Text("Optional notes (e.g. IEM/headphone target)", color = palette.textTertiary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans) },
                        minLines = 2,
                        maxLines = 3,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = palette.electricCyan,
                            unfocusedBorderColor = palette.glassBorder,
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) {
                        onConfirm(trimmed, notes.trim())
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag(confirmTag)
            ) {
                Text(confirmLabel, color = palette.accentOnPrimary, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
            }
        }
    )
}
