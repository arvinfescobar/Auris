package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.material.icons.automirrored.filled.QueueMusic
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Track
import com.example.ui.theme.BitPerfectEmerald
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirInteractiveSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.NoirSecondarySurface
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import com.example.ui.theme.TubeAmber
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackItem(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onPlayAsPosition: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var showMenu by remember { mutableStateOf(false) }
    var showTrackInfoSheet by remember { mutableStateOf(false) }

    if (showTrackInfoSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTrackInfoSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = NoirElevatedSurface,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 10.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 8.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "TRACK METADATA INSPECTOR",
                        color = ElectricCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp
                    )
                    IconButton(onClick = { showTrackInfoSheet = false }) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Close", tint = TextSecondary)
                    }
                }

                HorizontalDivider(color = GlassBorder, modifier = Modifier.padding(vertical = 8.dp))

                TrackMetaRow("Title", track.title)
                TrackMetaRow("Artist", track.artist)
                TrackMetaRow("Album", track.album)
                if (!track.albumArtist.isNullOrBlank()) {
                    TrackMetaRow("Album Artist", track.albumArtist)
                }
                TrackMetaRow("Format", track.format)
                TrackMetaRow("Sample Rate", track.sampleRateFormatted)
                TrackMetaRow("Bit Depth", track.bitDepthFormatted)
                TrackMetaRow("Bitrate", "${track.bitrateKbps} kbps")
                TrackMetaRow("Channels", if (track.channels == 2) "Stereo (2.0)" else "${track.channels} Channels")
                TrackMetaRow("Dynamic Range", "DR${track.dynamicRangeScore} (Master Grade)")
                TrackMetaRow("Duration", track.durationFormatted)
                TrackMetaRow("Disc / Track", "Disc ${track.discNumber} • Track ${track.trackNumber}")
                if (!track.year.isNullOrBlank()) {
                    TrackMetaRow("Release Year", track.year)
                }
                if (!track.genre.isNullOrBlank()) {
                    TrackMetaRow("Genre", track.genre)
                }
                TrackMetaRow("File Size", "%.2f MB".format(track.fileSizeBytes / (1024.0 * 1024.0)))
                TrackMetaRow("File Path", track.filePath.ifEmpty { track.uri })

                if (track.hasLyrics) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = "EMBEDDED LYRICS AVAILABLE",
                        color = ElectricCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("track_item_${track.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .background(if (isCurrentTrack) Color(0x1F00D9F5) else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Artwork with established 20dp radius
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(NoirPitchBlack)
                    .border(0.5.dp, if (isCurrentTrack) ElectricCyan.copy(alpha = 0.5f) else GlassBorder, RoundedCornerShape(20.dp)),
                contentAlignment = Alignment.Center
            ) {
                com.example.data.art.AurisArtworkImage(
                    artworkUri = track.artworkUri,
                    artworkDrawable = track.artworkDrawable,
                    track = track,
                    targetSizePx = 128,
                    contentDescription = track.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.size(48.dp),
                    placeholder = {
                        Icon(
                            imageVector = if (isCurrentTrack && isPlaying) Icons.Default.Equalizer else Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = if (track.isHiRes) ElectricCyan else TextTertiary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                )

                if (isCurrentTrack) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(14.dp)
                            .align(Alignment.BottomCenter)
                            .background(ElectricCyan.copy(alpha = 0.92f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isPlaying) "PLAY" else "PAUSE",
                            color = NoirPitchBlack,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }
            }

            // Track Metadata
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val badgeColor = if (track.isHiRes) ElectricCyan else TextSecondary

                    Text(
                        text = track.audioBadgeLabel,
                        color = badgeColor,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )

                    Text(
                        text = "•",
                        color = Color(0x40FFFFFF),
                        fontSize = 9.sp
                    )

                    Text(
                        text = "DR${track.dynamicRangeScore}",
                        color = BitPerfectEmerald,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )

                    Text(
                        text = "•",
                        color = Color(0x40FFFFFF),
                        fontSize = 9.sp
                    )

                    Text(
                        text = track.format.substringBefore(" ").uppercase(),
                        color = TextSecondary,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )

                    if (track.hasLyrics) {
                        Text(
                            text = "•",
                            color = Color(0x40FFFFFF),
                            fontSize = 9.sp
                        )
                        Text(
                            text = "LYRICS",
                            color = ElectricCyan,
                            fontSize = 8.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PlusJakartaSans
                        )
                    }
                }

                Spacer(modifier = Modifier.height(2.dp))

                Text(
                    text = track.title,
                    color = if (isCurrentTrack) ElectricCyan else TextPrimary,
                    fontSize = 14.sp,
                    fontWeight = if (isCurrentTrack) FontWeight.Bold else FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.basicMarquee()
                )

                Text(
                    text = "${track.artist} • ${track.album}",
                    color = TextSecondary,
                    fontSize = 11.5.sp,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.basicMarquee()
                )

                Spacer(modifier = Modifier.height(1.dp))

                Text(
                    text = "${track.sampleRateFormatted} / ${track.bitDepthFormatted} • ${track.bitrateKbps} kbps",
                    color = TextTertiary,
                    fontSize = 10.sp,
                    fontFamily = PlusJakartaSans
                )
            }

            // Duration & Three-Dot Ellipsis Menu Button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = track.durationFormatted,
                    color = TextSecondary,
                    fontSize = 11.sp,
                    fontFamily = PlusJakartaSans,
                    fontWeight = FontWeight.Normal
                )

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier
                            .size(36.dp)
                            .testTag("track_more_options_${track.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options",
                            tint = TextSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier
                            .background(NoirElevatedSurface)
                            .border(1.dp, GlassBorder, RoundedCornerShape(12.dp))
                    ) {
                        DropdownMenuItem(
                            text = { Text("Play Now", color = TextPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Play Next", color = TextPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onPlayNext?.invoke()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Add to Queue", color = TextPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onAddToQueue?.invoke()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Track Info", color = TextPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                showTrackInfoSheet = true
                            }
                        )

                        if (onPlayAsPosition != null) {
                            DropdownMenuItem(
                                text = { Text("Play as", color = TextPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.SwapVert, contentDescription = null, tint = ElectricCyan, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    onPlayAsPosition.invoke()
                                }
                            )
                        }

                        if (onMoveUp != null) {
                            DropdownMenuItem(
                                text = { Text("Move Up", color = TextPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    onMoveUp.invoke()
                                }
                            )
                        }

                        if (onMoveDown != null) {
                            DropdownMenuItem(
                                text = { Text("Move Down", color = TextPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    onMoveDown.invoke()
                                }
                            )
                        }

                        if (onRemoveFromPlaylist != null) {
                            HorizontalDivider(color = GlassBorder)
                            DropdownMenuItem(
                                text = { Text("Remove from Playlist", color = Color(0xFFF87171), fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    onRemoveFromPlaylist.invoke()
                                }
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(
            color = Color(0x0EFFFFFF),
            thickness = 0.5.dp,
            modifier = Modifier.padding(start = 74.dp)
        )
    }
}

@Composable
private fun TrackMetaRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = TextSecondary,
            fontSize = 12.sp,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.width(110.dp)
        )
        Text(
            text = value,
            color = TextPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.weight(1f)
        )
    }
}
