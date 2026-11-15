package com.example.ui.components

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.TrackBookmark
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextDisabled
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

private fun formatTimestampMs(ms: Long): String {
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    val tenth = (ms % 1000) / 100
    return "%d:%02d.%d".format(min, sec, tenth)
}

/**
 * 1. A/B Playback Loop Dialog
 */
@Composable
fun AbLoopDialog(
    isLoopActive: Boolean,
    loopStartMs: Long?,
    loopEndMs: Long?,
    currentPositionMs: Long,
    durationMs: Long,
    onSetA: (Long) -> Unit,
    onSetB: (Long) -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onClearLoop: () -> Unit,
    onNudgeA: (Long) -> Unit,
    onNudgeB: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    val aMs = loopStartMs ?: 0L
    val bMs = loopEndMs ?: durationMs.takeIf { it > 0 } ?: (aMs + 10000L)
    val loopDurationSec = if (bMs > aMs) (bMs - aMs) / 1000.0 else 0.0

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Repeat, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                Text(
                    text = "A/B PLAYBACK LOOP",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Loop active toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(NoirSecondarySurface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Repeat Section Continuously", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                        Text(
                            text = if (isLoopActive && loopStartMs != null && loopEndMs != null) "Looping %.1fs section".format(loopDurationSec) else "Disabled",
                            color = if (isLoopActive) ElectricCyan else TextTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    Switch(
                        checked = isLoopActive,
                        onCheckedChange = onToggleActive,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = NoirPitchBlack,
                            checkedTrackColor = ElectricCyan,
                            uncheckedThumbColor = TextTertiary,
                            uncheckedTrackColor = NoirInteractiveSurface
                        )
                    )
                }

                // Marker A Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(NoirSecondarySurface)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(ElectricCyan),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("A", color = NoirPitchBlack, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                            }
                            Text("Marker A", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                        }
                        Text(formatTimestampMs(aMs), color = ElectricCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onSetA(currentPositionMs) },
                            modifier = Modifier.weight(1f).height(32.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NoirInteractiveSurface),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text("Set Current", color = TextPrimary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                        }
                        StepButton(label = "-0.5s") { onNudgeA(-500L) }
                        StepButton(label = "-0.1s") { onNudgeA(-100L) }
                        StepButton(label = "+0.1s") { onNudgeA(100L) }
                        StepButton(label = "+0.5s") { onNudgeA(500L) }
                    }
                }

                // Marker B Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(NoirSecondarySurface)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF287BFF)),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("B", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                            }
                            Text("Marker B", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                        }
                        Text(formatTimestampMs(bMs), color = Color(0xFF287BFF), fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onSetB(currentPositionMs) },
                            modifier = Modifier.weight(1f).height(32.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = NoirInteractiveSurface),
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 6.dp, vertical = 0.dp)
                        ) {
                            Text("Set Current", color = TextPrimary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                        }
                        StepButton(label = "-0.5s") { onNudgeB(-500L) }
                        StepButton(label = "-0.1s") { onNudgeB(-100L) }
                        StepButton(label = "+0.1s") { onNudgeB(100L) }
                        StepButton(label = "+0.5s") { onNudgeB(500L) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onClearLoop,
                modifier = Modifier.testTag("clear_ab_loop_button")
            ) {
                Text("Clear Loop", color = Color(0xFFFF5252), fontSize = 12.sp, fontFamily = PlusJakartaSans)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        }
    )
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(width = 38.dp, height = 32.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(NoirInteractiveSurface)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, color = TextSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
    }
}

/**
 * 2. Playback Speed with Pitch Lock Dialog
 */
@Composable
fun PlaybackSpeedDialog(
    playbackSpeed: Float,
    isPitchLock: Boolean,
    onSetSpeed: (Float) -> Unit,
    onTogglePitchLock: (Boolean) -> Unit,
    onResetSpeed: () -> Unit,
    onDismiss: () -> Unit
) {
    var speedSlider by remember(playbackSpeed) { mutableFloatStateOf(playbackSpeed) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                Text(
                    text = "PLAYBACK SPEED",
                    color = TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speed Factor", color = TextSecondary, fontSize = 13.sp, fontFamily = PlusJakartaSans)
                    Text(
                        text = "%.2f×".format(speedSlider),
                        color = ElectricCyan,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Slider(
                    value = speedSlider,
                    onValueChange = {
                        speedSlider = it
                        onSetSpeed(it)
                    },
                    valueRange = 0.5f..2.0f,
                    steps = 29, // 0.05 increments
                    colors = SliderDefaults.colors(
                        thumbColor = ElectricCyan,
                        activeTrackColor = ElectricCyan,
                        inactiveTrackColor = NoirInteractiveSurface
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("speed_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("0.5×", color = TextTertiary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                    Text("1.0× (Standard)", color = if (speedSlider in 0.98f..1.02f) ElectricCyan else TextTertiary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    Text("2.0×", color = TextTertiary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                }

                // Pitch Lock switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(NoirSecondarySurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Pitch Lock", color = TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                        Text(
                            text = if (isPitchLock) "Preserves original musical key (Time-stretch)" else "Pitch changes with speed (Analog tape mode)",
                            color = TextTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    Switch(
                        checked = isPitchLock,
                        onCheckedChange = onTogglePitchLock,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = NoirPitchBlack,
                            checkedTrackColor = ElectricCyan,
                            uncheckedThumbColor = TextTertiary,
                            uncheckedTrackColor = NoirInteractiveSurface
                        )
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onResetSpeed) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(16.dp))
                    Text("Reset 1.0×", color = ElectricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = TextPrimary, fontSize = 12.sp, fontFamily = PlusJakartaSans)
            }
        }
    )
}

/**
 * 4. Track Bookmarks Bottom Sheet (Persistent Room DB)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackBookmarksSheet(
    trackId: Long,
    signatureHash: String,
    currentPositionMs: Long,
    bookmarks: List<TrackBookmark>,
    onJumpTo: (Long) -> Unit,
    onSaveBookmark: (trackId: Long, signatureHash: String, name: String, timestampMs: Long) -> Unit,
    onUpdateBookmark: (TrackBookmark) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDismiss: () -> Unit
) {
    var newBookmarkName by remember { mutableStateOf("") }
    var editingBookmark by remember { mutableStateOf<TrackBookmark?>(null) }
    var editedName by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp,
        modifier = Modifier.testTag("track_bookmarks_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Bookmark, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(22.dp))
                    Text(
                        text = "TRACK BOOKMARKS (${bookmarks.size})",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = TextSecondary, modifier = Modifier.size(20.dp))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = GlassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // Add Bookmark Section
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = newBookmarkName,
                    onValueChange = { newBookmarkName = it },
                    placeholder = { Text("Bookmark name (e.g. Solo, Drop)", color = TextTertiary, fontSize = 12.sp, fontFamily = PlusJakartaSans) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = GlassBorder,
                        focusedContainerColor = NoirSecondarySurface,
                        unfocusedContainerColor = NoirSecondarySurface
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f)
                )

                Button(
                    onClick = {
                        val name = newBookmarkName.trim().ifEmpty { "Bookmark at ${formatTimestampMs(currentPositionMs)}" }
                        onSaveBookmark(trackId, signatureHash, name, currentPositionMs)
                        newBookmarkName = ""
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = NoirPitchBlack, modifier = Modifier.size(16.dp))
                        Text("Add @ ${formatTimestampMs(currentPositionMs)}", color = NoirPitchBlack, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Bookmarks List
            if (bookmarks.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 32.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "No bookmarks saved for this track yet.\nTap 'Add' to mark the current timestamp.",
                        color = TextSecondary,
                        fontSize = 13.sp,
                        fontFamily = PlusJakartaSans,
                        lineHeight = 18.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(bookmarks, key = { it.id }) { bm ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(NoirSecondarySurface)
                                .border(0.5.dp, GlassBorder, RoundedCornerShape(14.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = bm.name,
                                    color = TextPrimary,
                                    fontSize = 13.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = bm.timestampFormatted,
                                    color = ElectricCyan,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                // Jump button
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(NoirInteractiveSurface)
                                        .clickable { onJumpTo(bm.timestampMs) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(14.dp))
                                        Text("Jump", color = TextPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                                    }
                                }

                                // Edit name
                                IconButton(
                                    onClick = {
                                        editingBookmark = bm
                                        editedName = bm.name
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit", tint = TextTertiary, modifier = Modifier.size(16.dp))
                                }

                                // Delete
                                IconButton(
                                    onClick = { onDeleteBookmark(bm.id) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = Color(0xFFFF5252), modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }

    // Edit Bookmark Name Dialog
    if (editingBookmark != null) {
        AlertDialog(
            onDismissRequest = { editingBookmark = null },
            containerColor = NoirElevatedSurface,
            title = { Text("Rename Bookmark", color = TextPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans) },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = GlassBorder
                    ),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val bm = editingBookmark
                        if (bm != null && editedName.isNotBlank()) {
                            onUpdateBookmark(bm.copy(name = editedName.trim()))
                        }
                        editingBookmark = null
                    }
                ) {
                    Text("Save", color = ElectricCyan, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingBookmark = null }) {
                    Text("Cancel", color = TextSecondary, fontFamily = PlusJakartaSans)
                }
            }
        )
    }
}

/**
 * 5. 'Play as' / Target Position Reorder Dialog for Queue & Playlist
 */
@Composable
fun PlayAsPositionDialog(
    trackTitle: String,
    currentPosition1Based: Int,
    totalCount: Int,
    isPlaylist: Boolean = false,
    onConfirmPosition: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    // Target position cannot be 1 (1 is currently playing track in queue)
    val minPos = if (isPlaylist) 1 else 2
    val maxPos = totalCount.coerceAtLeast(minPos)
    var inputPositionText by remember { mutableStateOf(minPos.toString()) }

    // Compute adaptive quick preset buttons
    val presets = remember(totalCount, minPos, maxPos) {
        val list = mutableListOf<Int>()
        if (maxPos <= minPos) {
            list.add(minPos)
        } else if (maxPos - minPos <= 5) {
            for (p in minPos..maxPos) list.add(p)
        } else {
            // Milestone points: 2, 25%, 50%, 75%, 100%
            list.add(minPos)
            val quarter = minPos + (maxPos - minPos) / 4
            val half = minPos + (maxPos - minPos) / 2
            val threeQuarter = minPos + (maxPos - minPos) * 3 / 4
            if (quarter > minPos && quarter < half) list.add(quarter)
            if (half > minPos && half < maxPos) list.add(half)
            if (threeQuarter > half && threeQuarter < maxPos) list.add(threeQuarter)
            if (!list.contains(maxPos)) list.add(maxPos)
        }
        list.distinct()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.SwapVert, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(20.dp))
                Text(
                    text = if (isPlaylist) "POSITION IN PLAYLIST" else "PLAY AS (QUEUE POSITION)",
                    color = TextPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = trackTitle,
                    color = ElectricCyan,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                Text(
                    text = if (isPlaylist) {
                        "Set track position in playlist (1 to $maxPos):"
                    } else {
                        "Set position in upcoming queue (starting from 2nd up to $maxPos):"
                    },
                    color = TextSecondary,
                    fontSize = 12.sp,
                    fontFamily = PlusJakartaSans
                )

                // Input box
                OutlinedTextField(
                    value = inputPositionText,
                    onValueChange = { inputPositionText = it.filter { c -> c.isDigit() } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedBorderColor = ElectricCyan,
                        unfocusedBorderColor = GlassBorder,
                        focusedContainerColor = NoirSecondarySurface,
                        unfocusedContainerColor = NoirSecondarySurface
                    ),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("play_as_position_input")
                )

                // Adaptive Quick Preset Buttons
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Quick Presets:", color = TextTertiary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        presets.forEach { preset ->
                            val suffix = when {
                                preset % 10 == 1 && preset % 100 != 11 -> "st"
                                preset % 10 == 2 && preset % 100 != 12 -> "nd"
                                preset % 10 == 3 && preset % 100 != 13 -> "rd"
                                else -> "th"
                            }
                            val label = "$preset$suffix"
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (inputPositionText == preset.toString()) ElectricCyan else NoirInteractiveSurface)
                                    .clickable { inputPositionText = preset.toString() }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (inputPositionText == preset.toString()) NoirPitchBlack else TextPrimary,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val pos = inputPositionText.toIntOrNull()?.coerceIn(minPos, maxPos) ?: minPos
                    onConfirmPosition(pos)
                    onDismiss()
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan)
            ) {
                Text("Confirm", color = NoirPitchBlack, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = TextSecondary, fontFamily = PlusJakartaSans)
            }
        }
    )
}
