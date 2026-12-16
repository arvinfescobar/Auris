package com.example.ui.components

import android.content.Intent
import android.net.Uri
import android.os.Environment
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AudioFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.scanner.ColdBootAutoScanPlanner
import com.example.data.scanner.HybridScanProgress
import com.example.data.scanner.StageStatus
import com.example.ui.ScanProgressState
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import java.io.File

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MediaScanDialog(
    scanProgress: ScanProgressState,
    hybridProgress: HybridScanProgress = HybridScanProgress(isScanning = scanProgress.isScanning),
    scanBannerText: String?,
    savedSafFolders: List<String> = emptyList(),
    persistedSelectedFolders: List<String>? = null,
    persistedSelectedSafFolders: List<String>? = null,
    autoScanOnStartupEnabled: Boolean = false,
    onToggleAutoScanOnStartup: (Boolean) -> Unit = {},
    onUpdateSelectedScanTargets: (localFolders: List<String>, safUris: List<String>) -> Unit = { _, _ -> },
    onAddSafFolder: (String) -> Unit = {},
    onRemoveSafFolder: (String) -> Unit = {},
    onImportAudioFiles: (List<Uri>) -> Unit = {},
    onStartScan: (customFolders: List<String>?, safTreeUris: List<String>) -> Unit,
    onCancelScan: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val context = LocalContext.current
    val isPipelineRunning = hybridProgress.isScanning || hybridProgress.isBackgroundEnriching || scanProgress.isScanning
    var scanMode by remember { mutableStateOf(0) } // 0: Full storage, 1: Select folders
    var customPathInput by remember { mutableStateOf("") }

    val safFolderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { pickedUri: Uri? ->
        if (pickedUri != null) {
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                context.contentResolver.takePersistableUriPermission(pickedUri, flags)
            } catch (_: SecurityException) {
            } catch (_: Exception) {}
            onAddSafFolder(pickedUri.toString())
        }
    }

    val safAudioFilesPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { pickedUris: List<Uri> ->
        if (pickedUris.isNotEmpty()) {
            onImportAudioFiles(pickedUris)
        }
    }

    val storageRoots = remember {
        val roots = mutableListOf("/storage/emulated/0")
        try {
            val storageDir = File("/storage")
            if (storageDir.exists() && storageDir.canRead()) {
                val subDirs = storageDir.listFiles()
                subDirs?.forEach { sub ->
                    val path = sub.absolutePath
                    if (path != "/storage/emulated" && path != "/storage/self" && sub.isDirectory && sub.canRead()) {
                        roots.add(path)
                    }
                }
            }
        } catch (_: Exception) {}
        roots.distinct()
    }

    val standardFolders = remember(storageRoots) {
        val list = mutableListOf<String>()
        list.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)?.absolutePath ?: "/storage/emulated/0/Music")
        list.add(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.absolutePath ?: "/storage/emulated/0/Download")
        list.add("/storage/emulated/0/Music")
        list.add("/storage/emulated/0/Download")
        list.add("/storage/emulated/0/DSD")
        list.add("/storage/emulated/0/Audio")
        list.add("/storage/emulated/0/Hi-Res")

        storageRoots.forEach { root ->
            if (root != "/storage/emulated/0") {
                list.add("$root/Music")
                list.add("$root/DSD")
                list.add("$root/Audio")
                list.add("$root/Hi-Res")
                list.add(root)
            }
        }
        list.distinct().filter { File(it).exists() }
    }

    val extraInternalDownloads = remember {
        val dl = try {
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)?.absolutePath
        } catch (_: Throwable) {
            null
        }
        listOfNotNull(dl)
    }

    val selectedFolders = remember {
        mutableStateListOf<String>().apply {
            if (persistedSelectedFolders != null) {
                addAll(persistedSelectedFolders)
            } else {
                addAll(
                    ColdBootAutoScanPlanner.defaultSelectedFoldersExcludingDownloads(
                        discoveredStandardFolders = standardFolders,
                        extraInternalDownloadRoots = extraInternalDownloads
                    )
                )
            }
        }
    }
    val selectedSafUris = remember(savedSafFolders, persistedSelectedSafFolders) {
        mutableStateListOf<String>().apply {
            if (persistedSelectedSafFolders != null) {
                addAll(persistedSelectedSafFolders.filter { savedSafFolders.contains(it) })
            } else {
                addAll(savedSafFolders)
            }
        }
    }
    LaunchedEffect(persistedSelectedFolders) {
        if (persistedSelectedFolders != null && selectedFolders.toList() != persistedSelectedFolders) {
            selectedFolders.clear()
            selectedFolders.addAll(persistedSelectedFolders)
        }
    }
    val persistFolderTargets: () -> Unit = {
        onUpdateSelectedScanTargets(selectedFolders.toList(), selectedSafUris.toList())
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (isPipelineRunning) "HYBRID MEDIA SCANNER" else "SCAN MEDIA LIBRARY",
                        color = palette.textPrimary,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.minimumInteractiveComponentSize()
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isPipelineRunning) {
                    // 4-STAGE HYBRID SCANNER PROGRESS VIEW
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(palette.pitchBlack)
                            .border(1.dp, palette.electricCyan.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                            .padding(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(
                                    color = palette.electricCyan,
                                    strokeWidth = 2.5.dp,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column {
                                    Text(
                                        text = if (hybridProgress.isScanning) {
                                            "Discovering & indexing audio files..."
                                        } else {
                                            "Library ready — enriching in background"
                                        },
                                        color = palette.textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = PlusJakartaSans
                                    )
                                    if (hybridProgress.discoveredCount > 0) {
                                        Text(
                                            text = "${hybridProgress.discoveredCount} tracks discovered",
                                            color = palette.bitPerfectEmerald,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }
                            }

                            // Stage A: File Discovery (count-based / indeterminate — no misleading %)
                            ScanStageRow(
                                title = "1. File Discovery",
                                status = hybridProgress.discoveryStatus,
                                counterLabel = if (hybridProgress.discoveredCount > 0) "${hybridProgress.discoveredCount} found" else "Scanning",
                                progressFraction = null
                            )

                            // Stage B: Database Indexing
                            ScanStageRow(
                                title = "2. Library Indexing",
                                status = hybridProgress.indexingStatus,
                                counterLabel = when {
                                    hybridProgress.indexingStatus == StageStatus.DONE && hybridProgress.indexingTotal == 0 -> "Up to date"
                                    hybridProgress.indexingTotal > 0 -> "${hybridProgress.indexedCount}/${hybridProgress.indexingTotal}"
                                    else -> "Waiting"
                                },
                                progressFraction = if (hybridProgress.indexingTotal > 0 && hybridProgress.indexingStatus == StageStatus.RUNNING) {
                                    hybridProgress.indexedCount.toFloat() / hybridProgress.indexingTotal.toFloat()
                                } else null
                            )

                            // Stage C: Metadata Extraction (determinate ONLY when total workload is known)
                            ScanStageRow(
                                title = "3. Metadata Extraction",
                                status = hybridProgress.metadataStatus,
                                counterLabel = when {
                                    hybridProgress.metadataStatus == StageStatus.SKIPPED -> "Up to date"
                                    hybridProgress.metadataTotal > 0 -> "${hybridProgress.metadataProcessed}/${hybridProgress.metadataTotal} tags"
                                    else -> "Queued"
                                },
                                progressFraction = if (hybridProgress.metadataTotal > 0 && hybridProgress.metadataStatus == StageStatus.RUNNING) {
                                    (hybridProgress.metadataProcessed.toFloat() / hybridProgress.metadataTotal.toFloat()).coerceIn(0f, 1f)
                                } else null
                            )

                            // Stage D: Artwork Processing
                            ScanStageRow(
                                title = "4. Artwork Thumbnails",
                                status = hybridProgress.artworkStatus,
                                counterLabel = when {
                                    hybridProgress.artworkStatus == StageStatus.SKIPPED -> "Up to date"
                                    hybridProgress.artworkTotal > 0 -> "${hybridProgress.artworkProcessed}/${hybridProgress.artworkTotal} covers"
                                    else -> "Queued"
                                },
                                progressFraction = if (hybridProgress.artworkTotal > 0 && hybridProgress.artworkStatus == StageStatus.RUNNING) {
                                    (hybridProgress.artworkProcessed.toFloat() / hybridProgress.artworkTotal.toFloat()).coerceIn(0f, 1f)
                                } else null
                            )

                            if (hybridProgress.currentDetail.isNotEmpty()) {
                                Text(
                                    text = hybridProgress.currentDetail,
                                    color = palette.textTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = PlusJakartaSans,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Text(
                        text = "You can browse and play your library immediately while metadata and artwork finish in the background.",
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        fontFamily = PlusJakartaSans
                    )
                } else {
                    // CONFIGURATION VIEW
                    if (scanBannerText != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(palette.bitPerfectEmerald.copy(alpha = 0.12f))
                                .border(1.dp, palette.bitPerfectEmerald.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = palette.bitPerfectEmerald,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = scanBannerText,
                                    color = palette.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                    }

                    // Mode Selection Tabs
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(palette.pitchBlack)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (scanMode == 0) palette.elevatedSurface else palette.pitchBlack)
                                .clickable { scanMode = 0 }
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Full Storage",
                                color = if (scanMode == 0) palette.electricCyan else palette.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans,
                                textAlign = TextAlign.Center
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 42.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (scanMode == 1) palette.elevatedSurface else palette.pitchBlack)
                                .clickable { scanMode = 1 }
                                .padding(horizontal = 6.dp, vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Select Folders",
                                color = if (scanMode == 1) palette.electricCyan else palette.textSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    if (scanMode == 0) {
                        Text(
                            text = "MediaStore & non-standard file indexing (FLAC, WAV, AIFF, DSF, DFF) plus granted SAF folders and SD cards.",
                            color = palette.textSecondary,
                            fontSize = 12.sp,
                            fontFamily = PlusJakartaSans
                        )
                        if (savedSafFolders.isNotEmpty()) {
                            Text(
                                text = "${savedSafFolders.size} SAF folder(s) included automatically in Full Scan.",
                                color = palette.bitPerfectEmerald,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                fontFamily = PlusJakartaSans
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { safFolderPicker.launch(null) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, palette.electricCyan.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("full_scan_grant_saf_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CreateNewFolder,
                                    contentDescription = null,
                                    tint = palette.electricCyan,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Grant Folder",
                                    color = palette.electricCyan,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = { safAudioFilesPicker.launch(arrayOf("audio/*", "application/octet-stream", "*/*")) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, palette.bitPerfectEmerald.copy(alpha = 0.45f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("import_dsd_audio_files_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AudioFile,
                                    contentDescription = null,
                                    tint = palette.bitPerfectEmerald,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(5.dp))
                                Text(
                                    text = "Import DSD/Files",
                                    color = palette.bitPerfectEmerald,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Select directories or SAF folders to scan:",
                                color = palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )

                            val displayFolderList = remember(standardFolders, selectedFolders.size) {
                                (standardFolders + selectedFolders).map {
                                    ColdBootAutoScanPlanner.normalizePath(it)
                                }.filter { it.isNotBlank() }.distinct()
                            }

                            displayFolderList.forEach { folderPath ->
                                val isChecked = selectedFolders.contains(folderPath)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.pitchBlack.copy(alpha = 0.55f))
                                        .clickable {
                                            if (isChecked) selectedFolders.remove(folderPath)
                                            else selectedFolders.add(folderPath)
                                            persistFolderTargets()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = {
                                            if (it && !selectedFolders.contains(folderPath)) {
                                                selectedFolders.add(folderPath)
                                            } else if (!it) {
                                                selectedFolders.remove(folderPath)
                                            }
                                            persistFolderTargets()
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = palette.electricCyan,
                                            checkmarkColor = palette.accentOnPrimary,
                                            uncheckedColor = palette.textTertiary
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = folderPath.substringAfterLast('/'),
                                            color = palette.textPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            fontFamily = PlusJakartaSans
                                        )
                                        Text(
                                            text = folderPath,
                                            color = palette.textTertiary,
                                            fontSize = 10.sp,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Persisted SAF Tree URIs
                            savedSafFolders.forEach { safUri ->
                                val isSafChecked = selectedSafUris.contains(safUri)
                                val displayUri = Uri.decode(safUri).substringAfterLast(':').ifBlank { safUri }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .defaultMinSize(minHeight = 44.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.pitchBlack.copy(alpha = 0.7f))
                                        .border(0.5.dp, palette.electricCyan.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
                                        .clickable {
                                            if (isSafChecked) selectedSafUris.remove(safUri)
                                            else selectedSafUris.add(safUri)
                                            persistFolderTargets()
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isSafChecked,
                                        onCheckedChange = {
                                            if (it && !selectedSafUris.contains(safUri)) {
                                                selectedSafUris.add(safUri)
                                            } else if (!it) {
                                                selectedSafUris.remove(safUri)
                                            }
                                            persistFolderTargets()
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = palette.electricCyan,
                                            checkmarkColor = palette.accentOnPrimary,
                                            uncheckedColor = palette.textTertiary
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "SAF: $displayUri",
                                            color = palette.electricCyan,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            selectedSafUris.remove(safUri)
                                            onRemoveSafFolder(safUri)
                                        },
                                        modifier = Modifier.size(40.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.DeleteOutline,
                                            contentDescription = "Remove SAF Folder",
                                            tint = palette.textTertiary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                }
                            }

                            OutlinedButton(
                                onClick = { safFolderPicker.launch(null) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, palette.electricCyan.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("pick_saf_folder_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CreateNewFolder,
                                    contentDescription = null,
                                    tint = palette.electricCyan,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Choose Folder via System Picker (SAF)",
                                    color = palette.electricCyan,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans,
                                    textAlign = TextAlign.Center
                                )
                            }

                            OutlinedButton(
                                onClick = { safAudioFilesPicker.launch(arrayOf("audio/*", "application/octet-stream", "*/*")) },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, palette.bitPerfectEmerald.copy(alpha = 0.5f)),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .testTag("pick_dsd_files_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.AudioFile,
                                    contentDescription = null,
                                    tint = palette.bitPerfectEmerald,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Import Audio / DSD Files (.dsf, .dff)",
                                    color = palette.bitPerfectEmerald,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans,
                                    textAlign = TextAlign.Center
                                )
                            }

                            // Quick base path pre-fill chips (Internal & SD Cards)
                            Text(
                                text = "Pre-fill Storage Base Path:",
                                color = palette.textTertiary,
                                fontSize = 11.sp,
                                fontFamily = PlusJakartaSans
                            )
                            FlowRow(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                storageRoots.forEach { root ->
                                    val isSdCard = root != "/storage/emulated/0"
                                    val label = if (isSdCard) "SD Card (${root.substringAfterLast('/')})" else "Internal Storage"
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(palette.interactiveSurface)
                                            .border(0.5.dp, palette.glassBorder, RoundedCornerShape(8.dp))
                                            .clickable { customPathInput = "$root/" }
                                            .padding(horizontal = 8.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            color = palette.electricCyan,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }
                                }
                            }

                            // Custom folder input
                            OutlinedTextField(
                                value = customPathInput,
                                onValueChange = { customPathInput = it },
                                placeholder = { Text("e.g. /storage/emulated/0/MyFLACs", color = palette.textTertiary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                trailingIcon = {
                                    if (customPathInput.isNotBlank()) {
                                        IconButton(onClick = {
                                            val trimmed = ColdBootAutoScanPlanner.normalizePath(customPathInput)
                                            if (trimmed.isNotEmpty() && !selectedFolders.contains(trimmed)) {
                                                selectedFolders.add(trimmed)
                                                persistFolderTargets()
                                                customPathInput = ""
                                            }
                                        }) {
                                            Icon(Icons.Default.Check, contentDescription = "Add", tint = palette.electricCyan, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = palette.elevatedSurface,
                                    unfocusedContainerColor = palette.elevatedSurface,
                                    focusedBorderColor = palette.electricCyan,
                                    unfocusedBorderColor = palette.glassBorder,
                                    focusedTextColor = palette.textPrimary,
                                    unfocusedTextColor = palette.textPrimary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .defaultMinSize(minHeight = 48.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(palette.pitchBlack.copy(alpha = 0.55f))
                                    .border(
                                        width = 0.6.dp,
                                        color = if (autoScanOnStartupEnabled) palette.electricCyan.copy(alpha = 0.45f) else palette.glassBorder,
                                        shape = RoundedCornerShape(10.dp)
                                    )
                                    .clickable {
                                        persistFolderTargets()
                                        onToggleAutoScanOnStartup(!autoScanOnStartupEnabled)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = ColdBootAutoScanPlanner.AUTO_SCAN_SETTING_LABEL,
                                        color = palette.textPrimary,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = PlusJakartaSans
                                    )
                                    Text(
                                        text = "Runs only on cold launch using selected folders; keeps Internal Storage Downloads excluded.",
                                        color = palette.textTertiary,
                                        fontSize = 10.sp,
                                        fontFamily = PlusJakartaSans
                                    )
                                }
                                Switch(
                                    checked = autoScanOnStartupEnabled,
                                    onCheckedChange = { enabled ->
                                        persistFolderTargets()
                                        onToggleAutoScanOnStartup(enabled)
                                    },
                                    colors = SwitchDefaults.colors(
                                        checkedThumbColor = palette.accentOnPrimary,
                                        checkedTrackColor = palette.electricCyan,
                                        uncheckedThumbColor = palette.textTertiary,
                                        uncheckedTrackColor = palette.interactiveSurface
                                    ),
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .testTag("media_scan_auto_scan_startup_switch")
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (isPipelineRunning) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.interactiveSurface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("scan_browse_library_button")
                ) {
                    Text(
                        text = "Browse Library",
                        color = palette.electricCyan,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            } else {
                Button(
                    onClick = {
                        if (scanMode == 1) {
                            persistFolderTargets()
                            val local = selectedFolders.toList().takeIf { it.isNotEmpty() }
                            val saf = selectedSafUris.toList()
                            onStartScan(local, saf)
                        } else {
                            onStartScan(null, emptyList())
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("start_scan_button")
                ) {
                    Text(
                        text = if (scanMode == 1) "Scan Selected Folders" else "Start Full Scan",
                        color = palette.accentOnPrimary,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        },
        dismissButton = {
            if (isPipelineRunning) {
                TextButton(
                    onClick = onCancelScan,
                    modifier = Modifier.testTag("scan_cancel_button")
                ) {
                    Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                }
            } else {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                }
            }
        },
        containerColor = palette.elevatedSurface,
        shape = RoundedCornerShape(20.dp)
    )
}

@Composable
private fun ScanStageRow(
    title: String,
    status: StageStatus,
    counterLabel: String,
    progressFraction: Float?
) {
    val palette = CinencciColors
    val dotColor = when (status) {
        StageStatus.DONE, StageStatus.SKIPPED -> palette.bitPerfectEmerald
        StageStatus.RUNNING -> palette.electricCyan
        StageStatus.ERROR -> palette.errorRed
        StageStatus.PENDING -> palette.textTertiary
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = title,
                    color = if (status == StageStatus.PENDING) palette.textTertiary else palette.textPrimary,
                    fontSize = 11.5.sp,
                    fontWeight = if (status == StageStatus.RUNNING) FontWeight.SemiBold else FontWeight.Normal,
                    fontFamily = PlusJakartaSans
                )
            }
            Text(
                text = counterLabel,
                color = dotColor,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = PlusJakartaSans
            )
        }

        if (status == StageStatus.RUNNING) {
            if (progressFraction != null) {
                LinearProgressIndicator(
                    progress = { progressFraction },
                    color = palette.electricCyan,
                    trackColor = palette.interactiveSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            } else {
                LinearProgressIndicator(
                    color = palette.electricCyan,
                    trackColor = palette.interactiveSurface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }
        }
    }
}
