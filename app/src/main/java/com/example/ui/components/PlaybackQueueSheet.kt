package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.defaultMinSize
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.CheckBoxOutlineBlank
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.PlaybackRepeatMode
import com.example.data.model.Track
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackQueueSheet(
    queue: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    playedTrackIds: Set<Long> = emptySet(),
    repeatMode: PlaybackRepeatMode = PlaybackRepeatMode.REPEAT_OFF,
    rawArtworkEnabled: Boolean = false,
    onTrackClick: (index: Int, track: Track) -> Unit,
    onPlayNext: (Track) -> Unit = {},
    onRemoveFromQueue: (Int) -> Unit,
    onMoveQueueItem: (fromIndex: Int, targetPosition1Based: Int) -> Unit = { _, _ -> },
    onRemoveQueueIndices: (Set<Int>) -> Unit = { indices ->
        indices.sortedDescending().forEach { onRemoveFromQueue(it) }
    },
    onMoveQueueIndicesNext: (Set<Int>) -> Unit = {},
    onAddSelectedTracksToPlaylist: ((List<Track>) -> Unit)? = null,
    onClearQueue: () -> Unit,
    onDismiss: () -> Unit
) {
    val palette = CinencciColors
    val listState = rememberLazyListState()

    var playAsTargetIndex by remember { mutableStateOf<Int?>(null) }
    var playAsTargetTrack by remember { mutableStateOf<Track?>(null) }
    var isSelectionMode by remember { mutableStateOf(false) }
    var selectedIndices by remember { mutableStateOf<Set<Int>>(emptySet()) }

    LaunchedEffect(queue.size) {
        selectedIndices = selectedIndices.filter { it in queue.indices }.toSet()
        if (queue.isEmpty()) isSelectionMode = false
    }

    // Auto-scroll to currently playing track when opening
    LaunchedEffect(currentTrack, queue) {
        val currentIdx = queue.indexOfFirst { it.id == currentTrack?.id }
        if (currentIdx >= 0) {
            listState.animateScrollToItem(currentIdx)
        }
    }

    if (playAsTargetIndex != null && playAsTargetTrack != null) {
        val fromIdx = playAsTargetIndex!!
        val tr = playAsTargetTrack!!
        PlayAsPositionDialog(
            trackTitle = tr.title,
            currentPosition1Based = fromIdx + 1,
            totalCount = queue.size,
            isPlaylist = false,
            onConfirmPosition = { targetPos ->
                onMoveQueueItem(fromIdx, targetPos)
                playAsTargetIndex = null
                playAsTargetTrack = null
            },
            onDismiss = {
                playAsTargetIndex = null
                playAsTargetTrack = null
            }
        )
    }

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
            .testTag("playback_queue_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            // Header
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.QueueMusic,
                        contentDescription = null,
                        tint = palette.electricCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "PLAYBACK QUEUE (${queue.size})",
                        color = palette.textPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (queue.size > 1) {
                        TextButton(
                            onClick = {
                                isSelectionMode = !isSelectionMode
                                if (!isSelectionMode) selectedIndices = emptySet()
                            },
                            modifier = Modifier.testTag("queue_multi_select_toggle")
                        ) {
                            Text(
                                text = if (isSelectionMode) "Done" else "Select",
                                color = palette.electricCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    if (!isSelectionMode && queue.size > 1) {
                        TextButton(
                            onClick = onClearQueue,
                            modifier = Modifier.testTag("clear_queue_button")
                        ) {
                            Text(
                                text = "Clear",
                                color = palette.electricCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = PlusJakartaSans
                            )
                        }
                    }

                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_queue_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Queue",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            if (isSelectionMode) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.secondarySurface)
                        .border(0.75.dp, palette.electricCyan.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("queue_bulk_action_bar"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    TextButton(
                        onClick = {
                            selectedIndices = if (selectedIndices.size == queue.size) {
                                emptySet()
                            } else {
                                queue.indices.toSet()
                            }
                        },
                        modifier = Modifier.testTag("queue_select_all_button")
                    ) {
                        Text(
                            text = if (selectedIndices.size == queue.size) "None (${selectedIndices.size})" else "All (${selectedIndices.size})",
                            color = palette.electricCyan,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selectedIndices.any { it > 0 }) {
                            TextButton(
                                onClick = {
                                    onMoveQueueIndicesNext(selectedIndices)
                                    selectedIndices = emptySet()
                                    isSelectionMode = false
                                },
                                modifier = Modifier.testTag("queue_bulk_play_next_btn")
                            ) {
                                Text(
                                    text = "Play Next",
                                    color = palette.textPrimary,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = PlusJakartaSans
                                )
                            }
                        }

                        if (onAddSelectedTracksToPlaylist != null && selectedIndices.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    val tracks = selectedIndices.sorted().mapNotNull { queue.getOrNull(it) }
                                    onAddSelectedTracksToPlaylist(tracks)
                                    selectedIndices = emptySet()
                                    isSelectionMode = false
                                },
                                modifier = Modifier.testTag("queue_bulk_add_playlist_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PlaylistAdd,
                                    contentDescription = "Add selected to playlist",
                                    tint = palette.electricCyan,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }

                        if (selectedIndices.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    onRemoveQueueIndices(selectedIndices)
                                    selectedIndices = emptySet()
                                    isSelectionMode = false
                                },
                                modifier = Modifier.testTag("queue_bulk_remove_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Default.DeleteOutline,
                                    contentDescription = "Remove selected from queue",
                                    tint = palette.errorRed,
                                    modifier = Modifier.size(19.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = palette.glassBorder)
            Spacer(modifier = Modifier.height(10.dp))

            if (queue.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(36.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "Playback queue is empty",
                        color = palette.textSecondary,
                        fontSize = 14.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 410.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = queue,
                        key = { index, track -> "${track.id}_$index" }
                    ) { index, track ->
                        val isCurrent = index == 0 && currentTrack?.id == track.id
                        val isPlayedDisabled = index > 0 &&
                            repeatMode != PlaybackRepeatMode.REPEAT_ALL &&
                            playedTrackIds.contains(track.id)
                        val isSelected = selectedIndices.contains(index)
                        var showItemMenu by remember { mutableStateOf(false) }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("queue_item_$index")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .clickable {
                                        if (isSelectionMode) {
                                            selectedIndices = if (isSelected) {
                                                selectedIndices - index
                                            } else {
                                                selectedIndices + index
                                            }
                                        } else {
                                            onTrackClick(index, track)
                                        }
                                    }
                                    .background(
                                        when {
                                            isSelectionMode && isSelected -> palette.electricCyan.copy(alpha = 0.16f)
                                            isCurrent -> palette.electricCyan.copy(alpha = 0.12f)
                                            isPlayedDisabled -> palette.secondarySurface.copy(alpha = 0.45f)
                                            else -> Color.Transparent
                                        }
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = when {
                                            isSelectionMode && isSelected -> palette.electricCyan.copy(alpha = 0.45f)
                                            isCurrent -> palette.electricCyan.copy(alpha = 0.25f)
                                            else -> Color.Transparent
                                        },
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier
                                        .weight(1f)
                                        .alpha(if (isPlayedDisabled) 0.42f else 1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    if (isSelectionMode) {
                                        Icon(
                                            imageVector = if (isSelected) Icons.Default.CheckBox else Icons.Default.CheckBoxOutlineBlank,
                                            contentDescription = if (isSelected) "Selected" else "Not selected",
                                            tint = if (isSelected) palette.electricCyan else palette.textTertiary,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    // 1-based Queue Position (1 = Currently Playing, 2 = Next, 3+ = Upcoming)
                                    Box(
                                        modifier = Modifier
                                            .defaultMinSize(minWidth = 26.dp, minHeight = 26.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(
                                                if (index == 0 && isCurrent) palette.electricCyan.copy(alpha = 0.18f)
                                                else palette.secondarySurface
                                            )
                                            .padding(horizontal = 4.dp, vertical = 2.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "${index + 1}",
                                            color = when {
                                                index == 0 && isCurrent -> palette.electricCyan
                                                index == 1 -> palette.electricCyan.copy(alpha = 0.8f)
                                                else -> palette.textTertiary
                                            },
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = PlusJakartaSans
                                        )
                                    }

                                    // Album artwork thumbnail with established 20dp radius
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(palette.pitchBlack)
                                            .border(0.5.dp, palette.glassBorder, RoundedCornerShape(20.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        com.example.data.art.CinencciArtworkImage(
                                            artworkUri = track.artworkUri,
                                            artworkDrawable = track.artworkDrawable,
                                            track = track,
                                            targetSizePx = 128,
                                            rawArtworkEnabled = rawArtworkEnabled,
                                            contentDescription = track.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                            placeholder = {
                                                Icon(
                                                    imageVector = if (isCurrent) Icons.Default.Equalizer else Icons.Default.MusicNote,
                                                    contentDescription = null,
                                                    tint = if (isCurrent) palette.electricCyan else palette.textTertiary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            color = if (isCurrent) palette.electricCyan else palette.textPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${track.artist} • ${track.sampleRateFormatted}",
                                            color = palette.textSecondary,
                                            fontSize = 11.sp,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    if (isPlayedDisabled) {
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.secondarySurface)
                                                .border(0.5.dp, palette.glassBorder, RoundedCornerShape(6.dp))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                                .testTag("queue_played_badge_$index")
                                        ) {
                                            Text(
                                                text = "PLAYED",
                                                color = palette.textTertiary,
                                                fontSize = 8.5.sp,
                                                fontWeight = FontWeight.Bold,
                                                fontFamily = PlusJakartaSans,
                                                letterSpacing = 0.5.sp
                                            )
                                        }
                                    }
                                    Text(
                                        text = track.durationFormatted,
                                        color = palette.textTertiary,
                                        fontSize = 11.sp,
                                        fontFamily = PlusJakartaSans,
                                        modifier = Modifier
                                            .alpha(if (isPlayedDisabled) 0.55f else 1f)
                                            .padding(end = 2.dp)
                                    )

                                    // Three-dot ellipsis menu for Queue item actions
                                    Box {
                                        IconButton(
                                            onClick = { showItemMenu = true },
                                            modifier = Modifier
                                                .size(44.dp)
                                                .testTag("queue_menu_btn_$index")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.MoreVert,
                                                contentDescription = "Queue Item Options",
                                                tint = palette.textSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }

                                        DropdownMenu(
                                            expanded = showItemMenu,
                                            onDismissRequest = { showItemMenu = false },
                                            modifier = Modifier
                                                .background(palette.elevatedSurface)
                                                .border(1.dp, palette.glassBorder, RoundedCornerShape(14.dp))
                                        ) {
                                            if (index > 1) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            "Play Next",
                                                            color = palette.textPrimary,
                                                            fontFamily = PlusJakartaSans,
                                                            fontSize = 13.sp
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                                            contentDescription = null,
                                                            tint = palette.electricCyan,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    },
                                                    onClick = {
                                                        showItemMenu = false
                                                        onMoveQueueItem(index, 2)
                                                    }
                                                )
                                            }

                                            if (index > 0) {
                                                DropdownMenuItem(
                                                    text = {
                                                        Text(
                                                            "Play as",
                                                            color = palette.textPrimary,
                                                            fontFamily = PlusJakartaSans,
                                                            fontSize = 13.sp
                                                        )
                                                    },
                                                    leadingIcon = {
                                                        Icon(
                                                            imageVector = Icons.Default.SwapVert,
                                                            contentDescription = null,
                                                            tint = palette.electricCyan,
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    },
                                                    onClick = {
                                                        showItemMenu = false
                                                        playAsTargetIndex = index
                                                        playAsTargetTrack = track
                                                    }
                                                )

                                                HorizontalDivider(color = palette.glassBorder)
                                            }

                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "Remove from Queue",
                                                        color = palette.errorRed,
                                                        fontFamily = PlusJakartaSans,
                                                        fontSize = 13.sp
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Default.DeleteOutline,
                                                        contentDescription = null,
                                                        tint = palette.errorRed,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showItemMenu = false
                                                    onRemoveFromQueue(index)
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(
                                color = palette.subtleDivider,
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(start = 66.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))
        }
    }
}
