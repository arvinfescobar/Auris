package com.example.ui.components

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
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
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
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Track
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.LibraryCardStyle
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.materialYouLibraryCard
import com.example.ui.theme.materialyou.toComposeShape
import com.example.ui.theme.materialyou.toContentScale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TrackItem(
    track: Track,
    isCurrentTrack: Boolean,
    isPlaying: Boolean,
    rawArtworkEnabled: Boolean = false,
    onClick: () -> Unit,
    onPlayNext: (() -> Unit)? = null,
    onAddToQueue: (() -> Unit)? = null,
    onRemoveFromPlaylist: (() -> Unit)? = null,
    onPlayAsPosition: (() -> Unit)? = null,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val libCfg = my.config.library
    val trackArtStyle = my.config.artwork.trackList
    var showMenu by remember { mutableStateOf(false) }
    var showTrackInfoSheet by remember { mutableStateOf(false) }

    if (showTrackInfoSheet) {
        ModalBottomSheet(
            onDismissRequest = { showTrackInfoSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = palette.elevatedSurface,
            contentColor = palette.textPrimary,
            dragHandle = null,
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 10.dp,
            modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "TRACK METADATA INSPECTOR",
                        color = palette.electricCyan,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        letterSpacing = 1.sp,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp)
                    )
                    IconButton(
                        onClick = { showTrackInfoSheet = false },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = palette.textSecondary
                        )
                    }
                }

                HorizontalDivider(color = palette.glassBorder, modifier = Modifier.padding(vertical = 8.dp))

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
                val drInspectorValue = track.dynamicRangeBadgeText?.let { badge ->
                    "$badge (${track.resolvedDynamicRangeSource.label})"
                } ?: "Unavailable"
                TrackMetaRow("Dynamic Range", drInspectorValue)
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
                        color = palette.electricCyan,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans
                    )
                }

                Spacer(modifier = Modifier.height(28.dp))
            }
        }
    }

    val outerRowMod = if (my.isActive) {
        modifier
            .fillMaxWidth()
            .padding(
                horizontal = 10.dp,
                vertical = (libCfg.itemSpacingDp * 0.4f).coerceIn(1f, 8f).dp
            )
            .testTag("track_item_${track.id}")
    } else {
        modifier
            .fillMaxWidth()
            .testTag("track_item_${track.id}")
    }
    Column(modifier = outerRowMod) {
        val scheme = MaterialTheme.colorScheme
        val rowModifier = if (my.isActive) {
            val containerBg = if (isCurrentTrack) {
                scheme.primaryContainer.copy(alpha = 0.72f)
            } else null
            Modifier
                .fillMaxWidth()
                .materialYouLibraryCard(
                    style = libCfg.cardStyle,
                    cornerRadiusDp = libCfg.cardCornerRadiusDp,
                    elevationDp = libCfg.cardElevationDp,
                    customContainerArgb = libCfg.customCardContainerArgb
                )
                .let { m -> if (containerBg != null) m.background(containerBg) else m }
                .clickable { onClick() }
                .padding(
                    horizontal = libCfg.cardPaddingDp.coerceIn(6f, 20f).dp,
                    vertical = libCfg.density.verticalPadDp.dp
                )
        } else {
            Modifier
                .fillMaxWidth()
                .clickable { onClick() }
                .background(if (isCurrentTrack) palette.electricCyan.copy(alpha = 0.12f) else Color.Transparent)
                .padding(horizontal = 14.dp, vertical = 10.dp)
        }
        Row(
            modifier = rowModifier,
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            val artSize = if (my.isActive) (56f * trackArtStyle.sizeScale).coerceIn(40f, 80f).dp else 56.dp
            val artShape = if (my.isActive) trackArtStyle.toComposeShape() else RoundedCornerShape(10.dp)
            val artBg = if (my.isActive) {
                trackArtStyle.containerBgArgb?.let { Color(it) } ?: scheme.surfaceContainerHighest
            } else {
                palette.pitchBlack
            }
            Box(
                modifier = Modifier
                    .size(artSize)
                    .let { m ->
                        if (my.isActive && trackArtStyle.shadowElevationDp > 0f) {
                            m.shadow(trackArtStyle.shadowElevationDp.coerceAtMost(12f).dp, artShape)
                        } else m
                    }
                    .clip(artShape)
                    .background(artBg)
                    .let { m ->
                        if (my.isActive && trackArtStyle.paddingDp > 0f && !trackArtStyle.edgeToEdge) {
                            m.padding((trackArtStyle.paddingDp * 0.4f).coerceAtMost(5f).dp)
                        } else m
                    }
                    .border(
                        0.5.dp,
                        if (isCurrentTrack) palette.electricCyan.copy(alpha = 0.5f) else palette.glassBorder,
                        artShape
                    )
                    .testTag("track_item_artwork_${track.id}"),
                contentAlignment = Alignment.Center
            ) {
                com.example.data.art.CinencciArtworkImage(
                    artworkUri = track.artworkUri,
                    artworkDrawable = track.artworkDrawable,
                    track = track,
                    targetSizePx = 160,
                    rawArtworkEnabled = rawArtworkEnabled,
                    contentDescription = track.title,
                    contentScale = if (my.isActive) trackArtStyle.toContentScale() else ContentScale.Fit,
                    modifier = Modifier.size(artSize),
                    placeholder = {
                        Icon(
                            imageVector = if (isCurrentTrack && isPlaying) Icons.Default.Equalizer else Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = if (track.isHiRes) palette.electricCyan else palette.textTertiary,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                )

                if (isCurrentTrack) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 14.dp)
                            .align(Alignment.BottomCenter)
                            .background(palette.electricCyan.copy(alpha = 0.92f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (isPlaying) "PLAY" else "PAUSE",
                            color = palette.accentOnPrimary,
                            fontSize = 7.5.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = if (my.isActive) my.fontFamilyFor(TypographyRole.CONTROLS) else PlusJakartaSans,
                            maxLines = 1
                        )
                    }
                }
            }

            // Track Metadata
            Column(modifier = Modifier.weight(1f)) {
                val showCodec = !my.isActive || libCfg.showCodec
                val showDr = !my.isActive || libCfg.showDynamicRange
                val showSr = !my.isActive || libCfg.showSampleRate
                val showBits = !my.isActive || libCfg.showBitDepth
                val showTitle = !my.isActive || libCfg.showTrackTitle
                val showArtist = !my.isActive || libCfg.showTrackArtist
                val showAlbum = !my.isActive || libCfg.showTrackAlbum
                val metaFont = if (my.isActive) my.fontFamilyFor(TypographyRole.METADATA) else PlusJakartaSans

                if (showCodec || showDr || track.hasLyrics) {
                    FlowRow(
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val badgeColor = if (track.isHiRes) palette.electricCyan else palette.textSecondary
                        var hasLeading = false

                        if (showCodec || showSr || showBits) {
                            Text(
                                text = track.audioBadgeLabel,
                                color = badgeColor,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = metaFont
                            )
                            hasLeading = true
                        }

                        val drBadge = if (showDr) track.dynamicRangeBadgeText else null
                        if (drBadge != null) {
                            if (hasLeading) Text(text = "•", color = palette.textTertiary, fontSize = 9.sp)
                            Text(
                                text = drBadge,
                                color = palette.bitPerfectEmerald,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = metaFont
                            )
                            hasLeading = true
                        }

                        if (showCodec) {
                            if (hasLeading) Text(text = "•", color = palette.textTertiary, fontSize = 9.sp)
                            Text(
                                text = track.format.substringBefore(" ").uppercase(),
                                color = palette.textSecondary,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.SemiBold,
                                fontFamily = metaFont
                            )
                            hasLeading = true
                        }

                        if (track.hasLyrics) {
                            if (hasLeading) Text(text = "•", color = palette.textTertiary, fontSize = 9.sp)
                            Text(
                                text = "LYRICS",
                                color = palette.electricCyan,
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = metaFont
                            )
                        }
                    }
                }

                if (showTitle) {
                    Spacer(modifier = Modifier.height(2.dp))
                    CinencciMarqueeText(
                        text = track.title,
                        color = if (isCurrentTrack) palette.electricCyan else palette.textPrimary,
                        fontSize = 14.5.sp,
                        fontWeight = if (isCurrentTrack) FontWeight.Bold else FontWeight.SemiBold,
                        typographyRole = TypographyRole.TRACK_TITLES,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("track_item_title_${track.id}")
                    )
                }

                if (showArtist || showAlbum) {
                    val subtitleText = listOfNotNull(
                        track.artist.takeIf { showArtist },
                        track.album.takeIf { showAlbum }
                    ).joinToString(" • ")
                    CinencciMarqueeText(
                        text = subtitleText,
                        color = palette.textSecondary,
                        fontSize = 11.5.sp,
                        typographyRole = if (showArtist) TypographyRole.ARTIST_NAMES else TypographyRole.ALBUM_NAMES,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("track_item_subtitle_${track.id}")
                    )
                }

                if (showSr || showBits) {
                    Spacer(modifier = Modifier.height(1.dp))
                    val techParts = listOfNotNull(
                        track.sampleRateFormatted.takeIf { showSr },
                        track.bitDepthFormatted.takeIf { showBits }
                    ).joinToString(" / ")
                    Text(
                        text = "$techParts • ${track.bitrateKbps} kbps",
                        color = palette.textTertiary,
                        fontSize = 10.sp,
                        fontFamily = metaFont
                    )
                }
            }

            // Duration & Three-Dot Ellipsis Menu Button
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                if (!my.isActive || libCfg.showDuration) {
                    Text(
                        text = track.durationFormatted,
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                        fontFamily = if (my.isActive) my.fontFamilyFor(TypographyRole.METADATA) else PlusJakartaSans,
                        fontWeight = FontWeight.Normal
                    )
                }

                Box {
                    IconButton(
                        onClick = { showMenu = true },
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("track_more_options_${track.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "Options",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        modifier = Modifier
                            .background(palette.elevatedSurface)
                            .border(1.dp, palette.glassBorder, RoundedCornerShape(12.dp))
                    ) {
                        DropdownMenuItem(
                            text = { Text("Play Now", color = palette.textPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Default.PlayArrow, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Play Next", color = palette.textPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.AutoMirrored.Filled.QueueMusic, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onPlayNext?.invoke()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Add to Queue", color = palette.textPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Default.Add, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                onAddToQueue?.invoke()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Track Info", color = palette.textPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                            leadingIcon = { Icon(Icons.Default.Info, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(18.dp)) },
                            onClick = {
                                showMenu = false
                                showTrackInfoSheet = true
                            }
                        )

                        if (onPlayAsPosition != null) {
                            DropdownMenuItem(
                                text = { Text("Play as", color = palette.textPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.SwapVert, contentDescription = null, tint = palette.electricCyan, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    onPlayAsPosition.invoke()
                                }
                            )
                        }

                        if (onMoveUp != null) {
                            DropdownMenuItem(
                                text = { Text("Move Up", color = palette.textPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.KeyboardArrowUp, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    onMoveUp.invoke()
                                }
                            )
                        }

                        if (onMoveDown != null) {
                            DropdownMenuItem(
                                text = { Text("Move Down", color = palette.textPrimary, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = palette.textSecondary, modifier = Modifier.size(18.dp)) },
                                onClick = {
                                    showMenu = false
                                    onMoveDown.invoke()
                                }
                            )
                        }

                        if (onRemoveFromPlaylist != null) {
                            HorizontalDivider(color = palette.glassBorder)
                            DropdownMenuItem(
                                text = { Text("Remove from Playlist", color = palette.errorRed, fontFamily = PlusJakartaSans, fontSize = 13.sp) },
                                leadingIcon = { Icon(Icons.Default.DeleteOutline, contentDescription = null, tint = palette.errorRed, modifier = Modifier.size(18.dp)) },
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

        if (!my.isActive || libCfg.cardStyle == LibraryCardStyle.TRANSPARENT) {
            HorizontalDivider(
                color = palette.subtleDivider,
                thickness = 0.5.dp,
                modifier = Modifier.padding(start = 82.dp)
            )
        }
    }
}

@Composable
private fun TrackMetaRow(label: String, value: String) {
    val palette = CinencciColors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            color = palette.textSecondary,
            fontSize = 12.sp,
            fontFamily = PlusJakartaSans,
            modifier = Modifier
                .weight(0.38f)
                .padding(end = 8.dp)
        )
        Text(
            text = value,
            color = palette.textPrimary,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = PlusJakartaSans,
            modifier = Modifier.weight(0.62f)
        )
    }
}
