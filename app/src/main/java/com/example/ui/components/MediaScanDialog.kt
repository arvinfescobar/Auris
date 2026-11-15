package com.example.ui.components

import android.os.Environment
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.ScanProgressState
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.io.File

@Composable
fun MediaScanDialog(
    scanProgress: ScanProgressState,
    scanBannerText: String?,
    onStartScan: (customFolders: List<String>?) -> Unit,
    onDismiss: () -> Unit
) {
    var scanMode by remember { mutableStateOf(if (scanProgress.isScanning) 2 else 0) } // 0: Full scan, 1: Specific folders, 2: Scanning
    var customPathInput by remember { mutableStateOf("") }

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
        list.add("/storage/emulated/0/Audio")
        list.add("/storage/emulated/0/Hi-Res")

        // Include SD card music roots
        storageRoots.forEach { root ->
            if (root != "/storage/emulated/0") {
                list.add("$root/Music")
                list.add("$root/Audio")
                list.add("$root/Hi-Res")
                list.add(root)
            }
        }
        list.distinct().filter { File(it).exists() }
    }

    val selectedFolders = remember {
        mutableStateListOf<String>().apply {
            addAll(standardFolders.take(3))
        }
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
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = if (scanProgress.isScanning) "MEDIA SCANNER" else "SCAN MEDIA LIBRARY",
                        color = TextPrimary,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = TextSecondary,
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
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (scanProgress.isScanning) {
                    // LIVE SCAN PROGRESS VIEW
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(NoirPitchBlack)
                            .border(1.dp, ElectricCyan.copy(alpha = 0.5f), RoundedCornerShape(16.dp))
                            .padding(16.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CircularProgressIndicator(
                                color = ElectricCyan,
                                strokeWidth = 3.dp,
                                modifier = Modifier.size(40.dp)
                            )

                            Text(
                                text = "Indexing high-resolution media...",
                                color = TextPrimary,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )

                            Text(
                                text = "Discovered: ${scanProgress.filesScanned} audio files",
                                color = BitPerfectEmerald,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )

                            if (scanProgress.currentFile.isNotEmpty()) {
                                Text(
                                    text = scanProgress.currentFile,
                                    color = TextTertiary,
                                    fontSize = 11.sp,
                                    fontFamily = PlusJakartaSans,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Text(
                        text = "You can run this scan in the background and continue listening to your music without interruption.",
                        color = TextSecondary,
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
                                .background(BitPerfectEmerald.copy(alpha = 0.12f))
                                .border(1.dp, BitPerfectEmerald.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                                .padding(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = BitPerfectEmerald,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = scanBannerText,
                                    color = TextPrimary,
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
                            .background(NoirPitchBlack)
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (scanMode == 0) NoirElevatedSurface else NoirPitchBlack)
                                .clickable { scanMode = 0 }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Full Storage",
                                color = if (scanMode == 0) ElectricCyan else TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                        }

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (scanMode == 1) NoirElevatedSurface else NoirPitchBlack)
                                .clickable { scanMode = 1 }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "Select Folders",
                                color = if (scanMode == 1) ElectricCyan else TextSecondary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    if (scanMode == 0) {
                        Text(
                            text = "Scans MediaStore and standard music directories across device storage and SD cards. Includes automatic deduplication and ghost file pruning.",
                            color = TextSecondary,
                            fontSize = 12.sp,
                            fontFamily = PlusJakartaSans
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Select directories to scan (faster, scoped):",
                                color = TextPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )

                            standardFolders.forEach { folderPath ->
                                val isChecked = selectedFolders.contains(folderPath)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(NoirElevatedSurface)
                                        .clickable {
                                            if (isChecked) selectedFolders.remove(folderPath)
                                            else selectedFolders.add(folderPath)
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = {
                                            if (it) selectedFolders.add(folderPath)
                                            else selectedFolders.remove(folderPath)
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = ElectricCyan,
                                            checkmarkColor = NoirPitchBlack,
                                            uncheckedColor = TextTertiary
                                        ),
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Column {
                                        Text(
                                            text = folderPath.substringAfterLast('/'),
                                            color = TextPrimary,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                            fontFamily = PlusJakartaSans
                                        )
                                        Text(
                                            text = folderPath,
                                            color = TextTertiary,
                                            fontSize = 10.sp,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Quick base path pre-fill chips (Internal & SD Cards)
                            Text(
                                text = "Pre-fill Storage Base Path:",
                                color = TextTertiary,
                                fontSize = 11.sp,
                                fontFamily = PlusJakartaSans
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                storageRoots.forEach { root ->
                                    val isSdCard = root != "/storage/emulated/0"
                                    val label = if (isSdCard) "SD Card (${root.substringAfterLast('/')})" else "Internal Storage"
                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(NoirInteractiveSurface)
                                            .border(0.5.dp, GlassBorder, RoundedCornerShape(8.dp))
                                            .clickable { customPathInput = "$root/" }
                                            .padding(horizontal = 8.dp, vertical = 5.dp)
                                    ) {
                                        Text(
                                            text = label,
                                            color = ElectricCyan,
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
                                placeholder = { Text("e.g. /storage/emulated/0/MyFLACs", color = TextTertiary, fontSize = 11.5.sp, fontFamily = PlusJakartaSans) },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                trailingIcon = {
                                    if (customPathInput.isNotBlank()) {
                                        IconButton(onClick = {
                                            val trimmed = customPathInput.trim()
                                            if (trimmed.isNotEmpty() && !selectedFolders.contains(trimmed)) {
                                                selectedFolders.add(trimmed)
                                                customPathInput = ""
                                            }
                                        }) {
                                            Icon(Icons.Default.Check, contentDescription = "Add", tint = ElectricCyan, modifier = Modifier.size(16.dp))
                                        }
                                    }
                                },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = NoirElevatedSurface,
                                    unfocusedContainerColor = NoirElevatedSurface,
                                    focusedBorderColor = ElectricCyan,
                                    unfocusedBorderColor = GlassBorder,
                                    focusedTextColor = TextPrimary,
                                    unfocusedTextColor = TextPrimary
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (scanProgress.isScanning) {
                Button(
                    onClick = onDismiss,
                    colors = ButtonDefaults.buttonColors(containerColor = NoirInteractiveSurface),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("scan_run_in_background_button")
                ) {
                    Text(
                        text = "Run in Background",
                        color = ElectricCyan,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                }
            } else {
                Button(
                    onClick = {
                        val folders = if (scanMode == 1) selectedFolders.toList().takeIf { it.isNotEmpty() } else null
                        onStartScan(folders)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.testTag("start_scan_button")
                ) {
                    Text(
                        text = if (scanMode == 1) "Scan Selected Folders" else "Start Full Scan",
                        color = NoirPitchBlack,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }
            }
        },
        dismissButton = {
            if (!scanProgress.isScanning) {
                TextButton(onClick = onDismiss) {
                    Text("Close", color = TextSecondary, fontFamily = PlusJakartaSans)
                }
            }
        },
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(20.dp)
    )
}
