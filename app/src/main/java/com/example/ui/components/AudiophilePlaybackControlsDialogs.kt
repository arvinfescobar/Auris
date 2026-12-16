package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.Timer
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.BookmarkPlaybackState
import com.example.data.model.TrackBookmark
import com.example.ui.theme.AuroraBlue
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import java.util.Locale
import kotlin.math.roundToInt

private fun formatTimestampMs(ms: Long): String = TrackBookmark.formatMsPrecision(ms)

/**
 * 1. A/B Playback Loop Dialog (Millisecond precision, A/B Preamp, & Track Bookmark saving)
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AbLoopDialog(
    isLoopActive: Boolean,
    loopStartMs: Long?,
    loopEndMs: Long?,
    abLoopPreampDb: Float = 0f,
    currentPositionMs: Long,
    durationMs: Long,
    onSetA: (Long) -> Unit,
    onSetB: (Long) -> Unit,
    onToggleActive: (Boolean) -> Unit,
    onClearLoop: () -> Unit,
    onNudgeA: (Long) -> Unit,
    onNudgeB: (Long) -> Unit,
    onSetAbLoopPreampDb: (Float) -> Unit = {},
    onSaveLoopBookmark: ((Long, Long, String) -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val aMs = loopStartMs ?: 0L
    val bMs = loopEndMs ?: durationMs.takeIf { it > 0 } ?: (aMs + 10000L)
    val loopDurationSec = if (bMs > aMs) (bMs - aMs) / 1000.0 else 0.0
    var preampSlider by remember(abLoopPreampDb) { mutableFloatStateOf(abLoopPreampDb.coerceIn(-24f, 12f)) }
    var bookmarkSavedHint by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.elevatedSurface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Repeat, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(20.dp))
                Text(
                    text = "A/B PLAYBACK LOOP",
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Loop active toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.secondarySurface)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            "Repeat Section Continuously",
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Text(
                            text = if (isLoopActive && loopStartMs != null && loopEndMs != null) {
                                String.format(Locale.US, "Looping %.3fs section", loopDurationSec)
                            } else "Disabled",
                            color = if (isLoopActive) palette.electricCyan else palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    Switch(
                        checked = isLoopActive,
                        onCheckedChange = onToggleActive,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = palette.accentOnPrimary,
                            checkedTrackColor = palette.electricCyan,
                            uncheckedThumbColor = palette.textTertiary,
                            uncheckedTrackColor = palette.interactiveSurface
                        )
                    )
                }

                // Marker A Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.secondarySurface)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(palette.electricCyan),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("A", color = palette.accentOnPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                            }
                            Text("Marker A", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                        }
                        Text(formatTimestampMs(aMs), color = palette.electricCyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onSetA(currentPositionMs) },
                            modifier = Modifier.heightIn(min = 36.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.interactiveSurface),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Set Current", color = palette.textPrimary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                        }
                        StepButton(label = "-500ms") { onNudgeA(-500L) }
                        StepButton(label = "-100ms") { onNudgeA(-100L) }
                        StepButton(label = "-10ms") { onNudgeA(-10L) }
                        StepButton(label = "-1ms") { onNudgeA(-1L) }
                        StepButton(label = "+1ms") { onNudgeA(1L) }
                        StepButton(label = "+10ms") { onNudgeA(10L) }
                        StepButton(label = "+100ms") { onNudgeA(100L) }
                        StepButton(label = "+500ms") { onNudgeA(500L) }
                    }
                }

                // Marker B Controls
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.secondarySurface)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier.weight(1f).padding(end = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(AuroraBlue),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("B", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                            }
                            Text("Marker B", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                        }
                        Text(formatTimestampMs(bMs), color = AuroraBlue, fontSize = 13.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            onClick = { onSetB(currentPositionMs) },
                            modifier = Modifier.heightIn(min = 36.dp),
                            shape = RoundedCornerShape(8.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = palette.interactiveSurface),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text("Set Current", color = palette.textPrimary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                        }
                        StepButton(label = "-500ms") { onNudgeB(-500L) }
                        StepButton(label = "-100ms") { onNudgeB(-100L) }
                        StepButton(label = "-10ms") { onNudgeB(-10L) }
                        StepButton(label = "-1ms") { onNudgeB(-1L) }
                        StepButton(label = "+1ms") { onNudgeB(1L) }
                        StepButton(label = "+10ms") { onNudgeB(10L) }
                        StepButton(label = "+100ms") { onNudgeB(100L) }
                        StepButton(label = "+500ms") { onNudgeB(500L) }
                    }
                }

                // A/B Loop Preamp Gain with Clipping Protection
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.secondarySurface)
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "A/B Loop Preamp Gain",
                            color = palette.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = String.format(Locale.US, "%+.1f dB", preampSlider),
                                color = if (preampSlider > 0f) palette.tubeAmber else palette.electricCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = PlusJakartaSans
                            )
                            if (preampSlider != 0f) {
                                Text(
                                    text = "0 dB",
                                    color = palette.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.interactiveSurface)
                                        .clickable {
                                            preampSlider = 0f
                                            onSetAbLoopPreampDb(0f)
                                        }
                                        .padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Slider(
                        value = preampSlider,
                        onValueChange = { raw ->
                            val snapped = (raw.coerceIn(-24f, 12f) * 10f).roundToInt() / 10f
                            preampSlider = snapped
                            onSetAbLoopPreampDb(snapped)
                        },
                        valueRange = -24f..12f,
                        steps = 0,
                        colors = SliderDefaults.colors(
                            thumbColor = if (preampSlider > 0f) palette.tubeAmber else palette.electricCyan,
                            activeTrackColor = if (preampSlider > 0f) palette.tubeAmber else palette.electricCyan,
                            inactiveTrackColor = palette.interactiveSurface
                        ),
                        modifier = Modifier.fillMaxWidth().testTag("ab_loop_preamp_slider")
                    )
                    Text(
                        text = "Applies soft-knee peak limiting on 32-bit float buffers to prevent clipping.",
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontFamily = PlusJakartaSans
                    )
                }

                // Save Loop Region as Track Bookmark
                if (onSaveLoopBookmark != null && bMs > aMs) {
                    Button(
                        onClick = {
                            val label = "Loop ${formatTimestampMs(aMs)} → ${formatTimestampMs(bMs)}"
                            onSaveLoopBookmark(aMs, bMs, label)
                            bookmarkSavedHint = "Saved \"$label\""
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = palette.electricCyan.copy(alpha = 0.16f),
                            contentColor = palette.electricCyan
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 42.dp)
                            .testTag("save_loop_bookmark_button")
                    ) {
                        Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text(
                            text = "Save Loop Region as Bookmark",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    if (bookmarkSavedHint != null) {
                        Text(
                            text = bookmarkSavedHint!!,
                            color = palette.bitPerfectEmerald,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = onClearLoop,
                modifier = Modifier.testTag("clear_ab_loop_button")
            ) {
                Text("Clear Loop", color = palette.errorRed, fontSize = 12.sp, fontFamily = PlusJakartaSans)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = palette.electricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        }
    )
}

@Composable
private fun StepButton(label: String, onClick: () -> Unit) {
    val palette = CinencciColors
    Box(
        modifier = Modifier
            .defaultMinSize(minWidth = 42.dp, minHeight = 36.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(palette.interactiveSurface)
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, color = palette.textSecondary, fontSize = 10.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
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
    val palette = CinencciColors
    var speedSlider by remember(playbackSpeed) { mutableFloatStateOf(playbackSpeed) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.elevatedSurface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.Speed, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(20.dp))
                Text(
                    text = "PLAYBACK SPEED",
                    color = palette.textPrimary,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Speed Factor", color = palette.textSecondary, fontSize = 13.sp, fontFamily = PlusJakartaSans, modifier = Modifier.weight(1f).padding(end = 8.dp))
                    Text(
                        text = String.format(Locale.US, "%.2f×", speedSlider),
                        color = palette.electricCyan,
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
                        thumbColor = palette.electricCyan,
                        activeTrackColor = palette.electricCyan,
                        inactiveTrackColor = palette.interactiveSurface
                    ),
                    modifier = Modifier.fillMaxWidth().testTag("speed_slider")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("0.5×", color = palette.textTertiary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                    Text(
                        "1.0× (Standard)",
                        color = if (speedSlider in 0.98f..1.02f) palette.electricCyan else palette.textTertiary,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                    )
                    Text("2.0×", color = palette.textTertiary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                }

                // Pitch Lock switch
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.secondarySurface)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text("Pitch Lock", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = PlusJakartaSans)
                        Text(
                            text = if (isPitchLock) "Preserves original musical key (Time-stretch)" else "Pitch changes with speed (Varispeed mode)",
                            color = palette.textTertiary,
                            fontSize = 11.sp,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    Switch(
                        checked = isPitchLock,
                        onCheckedChange = onTogglePitchLock,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = palette.accentOnPrimary,
                            checkedTrackColor = palette.electricCyan,
                            uncheckedThumbColor = palette.textTertiary,
                            uncheckedTrackColor = palette.interactiveSurface
                        )
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    speedSlider = 1.0f
                    onResetSpeed()
                },
                modifier = Modifier.testTag("reset_speed_button")
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(16.dp))
                    Text("Reset 1.0×", color = palette.electricCyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Done", color = palette.textPrimary, fontSize = 12.sp, fontFamily = PlusJakartaSans)
            }
        }
    )
}

/**
 * 4. Track Bookmarks Bottom Sheet (Persistent Room DB + Sequential Bookmark Playback)
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackBookmarksSheet(
    trackId: Long,
    signatureHash: String,
    currentPositionMs: Long,
    bookmarks: List<TrackBookmark>,
    bookmarkPlaybackState: BookmarkPlaybackState = BookmarkPlaybackState(),
    onJumpTo: (Long) -> Unit,
    onSaveBookmark: (trackId: Long, signatureHash: String, name: String, timestampMs: Long) -> Unit,
    onUpdateBookmark: (TrackBookmark) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onPlayAllBookmarks: (List<TrackBookmark>) -> Unit = {},
    onStopBookmarkPlayback: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    var newBookmarkName by remember { mutableStateOf("") }
    var editingBookmark by remember { mutableStateOf<TrackBookmark?>(null) }
    var editedName by remember { mutableStateOf("") }
    val fontScale = LocalDensity.current.fontScale

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.elevatedSurface,
        contentColor = palette.textPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("track_bookmarks_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Default.Bookmark, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(22.dp))
                    Text(
                        text = "TRACK BOOKMARKS (${bookmarks.size})",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = palette.glassBorder)
            Spacer(modifier = Modifier.height(14.dp))

            // Add Bookmark Section
            BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val stackInput = maxWidth < 340.dp || fontScale >= 1.35f
                val nameInput: @Composable (Modifier) -> Unit = { mod ->
                    OutlinedTextField(
                        value = newBookmarkName,
                        onValueChange = { newBookmarkName = it },
                        placeholder = { Text("Bookmark name (e.g. Solo, Drop)", color = palette.textTertiary, fontSize = 12.sp, fontFamily = PlusJakartaSans) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                            focusedBorderColor = palette.electricCyan,
                            unfocusedBorderColor = palette.glassBorder,
                            focusedContainerColor = palette.secondarySurface,
                            unfocusedContainerColor = palette.secondarySurface
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = mod
                    )
                }
                val addButton: @Composable (Modifier) -> Unit = { mod ->
                    Button(
                        onClick = {
                            val name = newBookmarkName.trim().ifEmpty { "Bookmark at ${formatTimestampMs(currentPositionMs)}" }
                            onSaveBookmark(trackId, signatureHash, name, currentPositionMs)
                            newBookmarkName = ""
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan),
                        modifier = mod.heightIn(min = 44.dp)
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.Add, contentDescription = null, tint = palette.accentOnPrimary, modifier = Modifier.size(16.dp))
                            Text("Add @ ${formatTimestampMs(currentPositionMs)}", color = palette.accentOnPrimary, fontSize = 11.5.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                        }
                    }
                }
                if (stackInput) {
                    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        nameInput(Modifier.fillMaxWidth())
                        addButton(Modifier.fillMaxWidth())
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        nameInput(Modifier.weight(1f))
                        addButton(Modifier)
                    }
                }
            }

            if (bookmarks.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                val isSequenceActive = bookmarkPlaybackState.isActive
                Button(
                    onClick = {
                        if (isSequenceActive) onStopBookmarkPlayback() else onPlayAllBookmarks(bookmarks)
                    },
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isSequenceActive) palette.errorRed.copy(alpha = 0.16f) else palette.bitPerfectEmerald.copy(alpha = 0.16f),
                        contentColor = if (isSequenceActive) palette.errorRed else palette.bitPerfectEmerald
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 42.dp)
                        .testTag("play_all_bookmarks_button")
                ) {
                    Icon(
                        imageVector = if (isSequenceActive) Icons.Default.Stop else Icons.Default.PlaylistPlay,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text(
                        text = if (isSequenceActive) {
                            "Stop Sequence (${bookmarkPlaybackState.activeIndex + 1}/${bookmarkPlaybackState.bookmarks.size})"
                        } else {
                            "Play All Bookmarks Sequentially (${bookmarks.size})"
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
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
                        text = "No bookmarks saved for this track yet.\nTap 'Add' to mark the current timestamp or save an A/B loop region.",
                        color = palette.textSecondary,
                        fontSize = 13.sp,
                        fontFamily = PlusJakartaSans,
                        lineHeight = 18.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(bookmarks, key = { it.id }) { bm ->
                        val isActiveSequential = bookmarkPlaybackState.isActive && bookmarkPlaybackState.activeBookmarkId == bm.id
                        FlowRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(
                                    if (isActiveSequential) palette.bitPerfectEmerald.copy(alpha = 0.14f)
                                    else palette.secondarySurface
                                )
                                .border(
                                    width = if (isActiveSequential) 1.dp else 0.5.dp,
                                    color = if (isActiveSequential) palette.bitPerfectEmerald else palette.glassBorder,
                                    shape = RoundedCornerShape(14.dp)
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column(modifier = Modifier.padding(end = 8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = bm.name,
                                        color = if (isActiveSequential) palette.bitPerfectEmerald else palette.textPrimary,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        fontFamily = PlusJakartaSans,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (bm.isLoopRegion) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(4.dp))
                                                .background(palette.tubeAmber.copy(alpha = 0.16f))
                                                .padding(horizontal = 5.dp, vertical = 1.dp)
                                        ) {
                                            Text(
                                                text = "A/B",
                                                color = palette.tubeAmber,
                                                fontSize = 9.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = PlusJakartaSans
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = bm.rangeFormatted,
                                    color = if (isActiveSequential) palette.bitPerfectEmerald else palette.electricCyan,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = PlusJakartaSans
                                )
                            }

                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .defaultMinSize(minHeight = 36.dp)
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(palette.interactiveSurface)
                                        .clickable { onJumpTo(bm.timestampMs) }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(14.dp))
                                        Text("Jump", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                                    }
                                }

                                IconButton(
                                    onClick = {
                                        editingBookmark = bm
                                        editedName = bm.name
                                    },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit", tint = palette.textTertiary, modifier = Modifier.size(16.dp))
                                }

                                IconButton(
                                    onClick = { onDeleteBookmark(bm.id) },
                                    modifier = Modifier.size(40.dp)
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Delete", tint = palette.errorRed, modifier = Modifier.size(16.dp))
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
            containerColor = palette.elevatedSurface,
            title = { Text("Rename Bookmark", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans) },
            text = {
                OutlinedTextField(
                    value = editedName,
                    onValueChange = { editedName = it },
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.electricCyan,
                        unfocusedBorderColor = palette.glassBorder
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
                    Text("Save", color = palette.electricCyan, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                }
            },
            dismissButton = {
                TextButton(onClick = { editingBookmark = null }) {
                    Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
                }
            }
        )
    }
}

/**
 * 5. 'Play as' / Target Position Reorder Dialog for Queue & Playlist
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayAsPositionDialog(
    trackTitle: String,
    currentPosition1Based: Int,
    totalCount: Int,
    isPlaylist: Boolean = false,
    onConfirmPosition: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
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
        containerColor = palette.elevatedSurface,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Default.SwapVert, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(20.dp))
                Text(
                    text = if (isPlaylist) "POSITION IN PLAYLIST" else "PLAY AS (QUEUE POSITION)",
                    color = palette.textPrimary,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 1.sp
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = trackTitle,
                    color = palette.electricCyan,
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
                    color = palette.textSecondary,
                    fontSize = 12.sp,
                    fontFamily = PlusJakartaSans
                )

                // Input box
                OutlinedTextField(
                    value = inputPositionText,
                    onValueChange = { inputPositionText = it.filter { c -> c.isDigit() } },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = palette.textPrimary,
                        unfocusedTextColor = palette.textPrimary,
                        focusedBorderColor = palette.electricCyan,
                        unfocusedBorderColor = palette.glassBorder,
                        focusedContainerColor = palette.secondarySurface,
                        unfocusedContainerColor = palette.secondarySurface
                    ),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("play_as_position_input")
                )

                // Adaptive Quick Preset Buttons
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Quick Presets:", color = palette.textTertiary, fontSize = 11.sp, fontFamily = PlusJakartaSans)
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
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
                                    .defaultMinSize(minHeight = 36.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(if (inputPositionText == preset.toString()) palette.electricCyan else palette.interactiveSurface)
                                    .clickable { inputPositionText = preset.toString() }
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    color = if (inputPositionText == preset.toString()) palette.accentOnPrimary else palette.textPrimary,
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
                colors = ButtonDefaults.buttonColors(containerColor = palette.electricCyan)
            ) {
                Text("Confirm", color = palette.accentOnPrimary, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = palette.textSecondary, fontFamily = PlusJakartaSans)
            }
        }
    )
}

/**
 * 6. Sleep Timer Bottom Sheet (Quick Presets, Custom Minutes, End of Track, Start Timer)
 * Opens as a glassmorphic sheet without using a blocking alert dialog popup.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun SleepTimerSheet(
    sleepTimerRemainingSec: Int?,
    onSetSleepTimer: (Int?) -> Unit,
    onSetSleepTimerEndOfTrack: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val quickPresets = remember { listOf(15, 30, 45, 60, 90) }
    var isEndOfTrackSelected by remember(sleepTimerRemainingSec) {
        mutableStateOf(sleepTimerRemainingSec == -1)
    }
    var customMinutesText by remember(sleepTimerRemainingSec) {
        val initialMins = when {
            sleepTimerRemainingSec != null && sleepTimerRemainingSec > 0 ->
                ((sleepTimerRemainingSec + 59) / 60).coerceIn(1, 360)
            else -> 30
        }
        mutableStateOf(initialMins.toString())
    }
    val parsedMinutes = (customMinutesText.toIntOrNull() ?: 0).coerceIn(0, 360)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = palette.elevatedSurface,
        contentColor = palette.textPrimary,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp,
        modifier = Modifier
            .windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
            .testTag("sleep_timer_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Timer,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "SLEEP TIMER",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = palette.textSecondary, modifier = Modifier.size(20.dp))
                }
            }

            HorizontalDivider(color = palette.glassBorder)

            if (sleepTimerRemainingSec != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .cinencciGlassPanel(
                            shape = RoundedCornerShape(14.dp),
                            tintColor = palette.electricCyan,
                            tintAlpha = if (palette.isDark) 0.14f else 0.12f,
                            borderColor = palette.electricCyan.copy(alpha = 0.42f),
                            borderWidth = 0.75.dp
                        )
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(
                            text = "ACTIVE TIMER",
                            color = palette.electricCyan,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans,
                            letterSpacing = 0.8.sp
                        )
                        val activeStatus = if (sleepTimerRemainingSec == -1) {
                            "Stopping after current track plays out"
                        } else {
                            val mm = sleepTimerRemainingSec / 60
                            val ss = sleepTimerRemainingSec % 60
                            String.format(Locale.US, "Stopping playback in %d:%02d", mm, ss)
                        }
                        Text(
                            text = activeStatus,
                            color = palette.textPrimary,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                    TextButton(
                        onClick = {
                            onSetSleepTimer(null)
                            onDismiss()
                        },
                        modifier = Modifier.testTag("cancel_sleep_timer_button")
                    ) {
                        Text(
                            text = "Turn Off",
                            color = palette.errorRed,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "QUICK DURATION PRESETS",
                    color = palette.textTertiary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.8.sp
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    quickPresets.forEach { mins ->
                        val selected = !isEndOfTrackSelected && parsedMinutes == mins
                        Box(
                            modifier = Modifier
                                .defaultMinSize(minHeight = 40.dp)
                                .cinencciGlassPanel(
                                    shape = RoundedCornerShape(12.dp),
                                    tintColor = if (selected) palette.electricCyan else palette.secondarySurface,
                                    tintAlpha = if (selected) (if (palette.isDark) 0.24f else 0.18f) else (if (palette.isDark) 0.58f else 0.68f),
                                    borderColor = if (selected) palette.electricCyan else palette.glassBorder,
                                    borderWidth = if (selected) 1.dp else 0.75.dp
                                )
                                .clickable {
                                    isEndOfTrackSelected = false
                                    customMinutesText = mins.toString()
                                }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                                .testTag("sleep_preset_$mins"),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "$mins min",
                                color = if (selected) palette.electricCyan else palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minHeight = 40.dp)
                            .cinencciGlassPanel(
                                shape = RoundedCornerShape(12.dp),
                                tintColor = if (isEndOfTrackSelected) palette.electricCyan else palette.secondarySurface,
                                tintAlpha = if (isEndOfTrackSelected) (if (palette.isDark) 0.24f else 0.18f) else (if (palette.isDark) 0.58f else 0.68f),
                                borderColor = if (isEndOfTrackSelected) palette.electricCyan else palette.glassBorder,
                                borderWidth = if (isEndOfTrackSelected) 1.dp else 0.75.dp
                            )
                            .clickable { isEndOfTrackSelected = true }
                            .padding(horizontal = 14.dp, vertical = 8.dp)
                            .testTag("sleep_preset_end_of_track"),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.StopCircle,
                                contentDescription = null,
                                tint = if (isEndOfTrackSelected) palette.electricCyan else palette.textSecondary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = "End of Track",
                                color = if (isEndOfTrackSelected) palette.electricCyan else palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = if (isEndOfTrackSelected) FontWeight.Bold else FontWeight.Medium,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "CUSTOM DURATION (MINUTES)",
                    color = palette.textTertiary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.8.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                            .cinencciGlassPanel(shape = RoundedCornerShape(12.dp))
                            .clickable {
                                isEndOfTrackSelected = false
                                val next = (parsedMinutes - 5).coerceIn(1, 360)
                                customMinutesText = next.toString()
                            }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("-5", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }

                    OutlinedTextField(
                        value = customMinutesText,
                        onValueChange = { raw ->
                            isEndOfTrackSelected = false
                            customMinutesText = raw.filter { it.isDigit() }.take(3)
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        placeholder = {
                            Text("Minutes (1-360)", color = palette.textTertiary, fontSize = 12.sp, fontFamily = PlusJakartaSans)
                        },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = palette.textPrimary,
                            unfocusedTextColor = palette.textPrimary,
                            focusedBorderColor = palette.electricCyan,
                            unfocusedBorderColor = palette.glassBorder,
                            focusedContainerColor = palette.secondarySurface,
                            unfocusedContainerColor = palette.secondarySurface
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("sleep_custom_minutes_input")
                    )

                    Box(
                        modifier = Modifier
                            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
                            .cinencciGlassPanel(shape = RoundedCornerShape(12.dp))
                            .clickable {
                                isEndOfTrackSelected = false
                                val next = (parsedMinutes + 5).coerceIn(1, 360)
                                customMinutesText = next.toString()
                            }
                            .padding(horizontal = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("+5", color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Bold, fontFamily = PlusJakartaSans)
                    }
                }
            }

            Button(
                onClick = {
                    if (isEndOfTrackSelected) {
                        onSetSleepTimerEndOfTrack()
                    } else {
                        val validMins = (customMinutesText.toIntOrNull() ?: 30).coerceIn(1, 360)
                        onSetSleepTimer(validMins)
                    }
                    onDismiss()
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.electricCyan,
                    contentColor = palette.accentOnPrimary
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("start_sleep_timer_button")
            ) {
                Text(
                    text = if (isEndOfTrackSelected) "Start Stop-at-End Timer" else "Start Timer (${parsedMinutes.coerceIn(1, 360)} min)",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

