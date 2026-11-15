package com.example.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Track
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaybackQueueSheet(
    queue: List<Track>,
    currentTrack: Track?,
    isPlaying: Boolean,
    onTrackClick: (index: Int, track: Track) -> Unit,
    onPlayNext: (Track) -> Unit = {},
    onRemoveFromQueue: (Int) -> Unit,
    onMoveQueueItem: (fromIndex: Int, targetPosition1Based: Int) -> Unit = { _, _ -> },
    onClearQueue: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    var playAsTargetIndex by remember { mutableStateOf<Int?>(null) }
    var playAsTargetTrack by remember { mutableStateOf<Track?>(null) }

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
        containerColor = NoirElevatedSurface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        tonalElevation = 8.dp,
        modifier = Modifier.testTag("playback_queue_sheet")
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
                    Icon(
                        imageVector = Icons.Default.QueueMusic,
                        contentDescription = null,
                        tint = ElectricCyan,
                        modifier = Modifier.size(22.dp)
                    )
                    Text(
                        text = "PLAYBACK QUEUE (${queue.size})",
                        color = TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (queue.size > 1) {
                        TextButton(
                            onClick = onClearQueue,
                            modifier = Modifier.testTag("clear_queue_button")
                        ) {
                            Text(
                                text = "Clear",
                                color = ElectricCyan,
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
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = GlassBorder)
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
                        color = TextSecondary,
                        fontSize = 14.sp,
                        fontFamily = PlusJakartaSans
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(410.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    itemsIndexed(
                        items = queue,
                        key = { index, track -> "${track.id}_$index" }
                    ) { index, track ->
                        val isCurrent = currentTrack?.id == track.id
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
                                    .clickable { onTrackClick(index, track) }
                                    .background(if (isCurrent) Color(0x1F00D9F5) else Color.Transparent)
                                    .border(
                                        width = 1.dp,
                                        color = if (isCurrent) Color(0x3300D9F5) else Color.Transparent,
                                        shape = RoundedCornerShape(16.dp)
                                    )
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    // Album artwork thumbnail with established 20dp radius
                                    Box(
                                        modifier = Modifier
                                            .size(44.dp)
                                            .clip(RoundedCornerShape(20.dp))
                                            .background(NoirPitchBlack)
                                            .border(0.5.dp, GlassBorder, RoundedCornerShape(20.dp)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        com.example.data.art.AurisArtworkImage(
                                            artworkUri = track.artworkUri,
                                            artworkDrawable = track.artworkDrawable,
                                            track = track,
                                            targetSizePx = 128,
                                            contentDescription = track.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize(),
                                            placeholder = {
                                                Icon(
                                                    imageVector = if (isCurrent) Icons.Default.Equalizer else Icons.Default.MusicNote,
                                                    contentDescription = null,
                                                    tint = if (isCurrent) ElectricCyan else TextTertiary,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        )
                                    }

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = track.title,
                                            color = if (isCurrent) ElectricCyan else TextPrimary,
                                            fontSize = 13.5.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.basicMarquee()
                                        )
                                        Text(
                                            text = "${track.artist} • ${track.sampleRateFormatted}",
                                            color = TextSecondary,
                                            fontSize = 11.sp,
                                            fontFamily = PlusJakartaSans,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.basicMarquee()
                                        )
                                    }
                                }

                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = track.durationFormatted,
                                        color = TextTertiary,
                                        fontSize = 11.sp,
                                        fontFamily = PlusJakartaSans,
                                        modifier = Modifier.padding(end = 2.dp)
                                    )

                                    // Three-dot ellipsis menu for Queue item actions
                                    Box {
                                        IconButton(
                                            onClick = { showItemMenu = true },
                                            modifier = Modifier
                                                .size(34.dp)
                                                .testTag("queue_menu_btn_$index")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.MoreVert,
                                                contentDescription = "Queue Item Options",
                                                tint = TextSecondary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }

                                        DropdownMenu(
                                            expanded = showItemMenu,
                                            onDismissRequest = { showItemMenu = false },
                                            modifier = Modifier
                                                .background(NoirElevatedSurface)
                                                .border(1.dp, GlassBorder, RoundedCornerShape(14.dp))
                                        ) {
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "Play Next",
                                                        color = TextPrimary,
                                                        fontFamily = PlusJakartaSans,
                                                        fontSize = 13.sp
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.AutoMirrored.Filled.QueueMusic,
                                                        contentDescription = null,
                                                        tint = ElectricCyan,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showItemMenu = false
                                                    onPlayNext(track)
                                                }
                                            )

                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "Play as",
                                                        color = TextPrimary,
                                                        fontFamily = PlusJakartaSans,
                                                        fontSize = 13.sp
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Default.SwapVert,
                                                        contentDescription = null,
                                                        tint = ElectricCyan,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showItemMenu = false
                                                    playAsTargetIndex = index
                                                    playAsTargetTrack = track
                                                }
                                            )

                                            HorizontalDivider(color = GlassBorder)

                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "Remove from Queue",
                                                        color = Color(0xFFF87171),
                                                        fontFamily = PlusJakartaSans,
                                                        fontSize = 13.sp
                                                    )
                                                },
                                                leadingIcon = {
                                                    Icon(
                                                        imageVector = Icons.Default.DeleteOutline,
                                                        contentDescription = null,
                                                        tint = Color(0xFFF87171),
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
                                color = Color(0x0FFFFFFF),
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
