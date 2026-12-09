package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Track
import com.example.ui.theme.AuroraColors
import com.example.ui.theme.AurisColors
import com.example.ui.theme.MistySlateColors
import com.example.ui.theme.materialyou.ArtworkSurface
import com.example.ui.theme.materialyou.AurisMaterialYou
import com.example.ui.theme.materialyou.ProgressColorSource
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.rememberAlbumArtDerivedColor
import com.example.ui.theme.materialyou.toComposeShape
import com.example.ui.theme.materialyou.toContentScale

@Composable
fun MiniPlayerBar(
    track: Track?,
    isPlaying: Boolean,
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    rawArtworkEnabled: Boolean = false,
    isCompact: Boolean = false,
    onBarClick: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSkipNext: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (track == null) return
    val palette = AurisColors
    val my = AurisMaterialYou
    val miniArtStyle = my.config.artwork.miniPlayer

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = if (isCompact) 8.dp else 14.dp, vertical = 2.dp)
    ) {
        GlassmorphicSurface(
            style = GlassmorphicStyle.NoirFloatingBar,
            cornerRadius = if (my.isActive) {
                my.config.library.cardCornerRadiusDp.coerceIn(10f, 28f).dp
            } else if (isCompact) 18.dp else 22.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (isCompact) 54.dp else 66.dp)
                .clickable { onBarClick() }
                .testTag("mini_player_bar"),
            backdropContent = {
                com.example.data.art.AurisArtworkImage(
                    artworkUri = track.artworkUri,
                    artworkDrawable = track.artworkDrawable,
                    track = track,
                    targetSizePx = 64,
                    rawArtworkEnabled = false,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (palette.isDark) 0.30f else 0.14f),
                    placeholder = {}
                )
            }
        ) {
            if (durationMs > 0L) {
                val progress = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                if (my.isActive) {
                    val pCfg = my.config.progressBar
                    val derivedAccent = if (pCfg.colorSource == ProgressColorSource.ALBUM_ART_DERIVED) {
                        rememberAlbumArtDerivedColor(track, MaterialTheme.colorScheme.primary, my.isDark)
                    } else MaterialTheme.colorScheme.primary
                    val activeBarColor = when (pCfg.colorSource) {
                        ProgressColorSource.THEME_PRIMARY -> MaterialTheme.colorScheme.primary
                        ProgressColorSource.ALBUM_ART_DERIVED -> derivedAccent
                        ProgressColorSource.CUSTOM -> Color(pCfg.customActiveArgb)
                    }
                    val miniBarHeight = (pCfg.trackThicknessDp * 0.45f).coerceIn(2f, 5f).dp
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(progress)
                            .height(miniBarHeight)
                            .background(activeBarColor)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth(progress)
                            .height(2.dp)
                            .background(Brush.horizontalGradient(if (palette.isDark) AuroraColors else MistySlateColors))
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = if (isCompact) 8.dp else 10.dp, vertical = if (isCompact) 6.dp else 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isCompact) 10.dp else 12.dp)
                ) {
                    val baseArtSize = if (isCompact) 40f else 48f
                    val miniArtSize = if (my.isActive) {
                        (baseArtSize * miniArtStyle.sizeScale).coerceIn(32f, 64f).dp
                    } else {
                        baseArtSize.dp
                    }
                    val miniArtShape = if (my.isActive) {
                        miniArtStyle.toComposeShape()
                    } else {
                        RoundedCornerShape(if (isCompact) 8.dp else 10.dp)
                    }
                    val miniBg = if (my.isActive) {
                        miniArtStyle.containerBgArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.surfaceContainerHighest
                    } else {
                        palette.pitchBlack
                    }
                    Box(
                        modifier = Modifier
                            .size(miniArtSize)
                            .let { m ->
                                if (my.isActive && miniArtStyle.shadowElevationDp > 0f) {
                                    m.shadow(miniArtStyle.shadowElevationDp.coerceAtMost(12f).dp, miniArtShape)
                                } else m
                            }
                            .clip(miniArtShape)
                            .background(miniBg)
                            .let { m ->
                                if (my.isActive && miniArtStyle.paddingDp > 0f && !miniArtStyle.edgeToEdge) {
                                    m.padding((miniArtStyle.paddingDp * 0.4f).coerceAtMost(5f).dp)
                                } else m
                            }
                            .border(
                                0.6.dp,
                                if (my.isActive) MaterialTheme.colorScheme.outlineVariant else palette.glassBorder,
                                miniArtShape
                            )
                            .testTag("mini_player_artwork"),
                        contentAlignment = Alignment.Center
                    ) {
                        com.example.data.art.AurisArtworkImage(
                            artworkUri = track.artworkUri,
                            artworkDrawable = track.artworkDrawable,
                            track = track,
                            targetSizePx = 160,
                            rawArtworkEnabled = rawArtworkEnabled,
                            contentDescription = track.title,
                            contentScale = if (my.isActive) miniArtStyle.toContentScale() else ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                            placeholder = {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = if (my.isActive) MaterialTheme.colorScheme.primary else palette.electricCyan,
                                    modifier = Modifier.size(if (isCompact) 18.dp else 22.dp)
                                )
                            }
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                    ) {
                        AurisMarqueeText(
                            text = track.title,
                            color = if (my.isActive) MaterialTheme.colorScheme.onSurface else palette.textPrimary,
                            fontSize = if (isCompact) 12.5.sp else 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            typographyRole = TypographyRole.TRACK_TITLES,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mini_player_title")
                        )
                        AurisMarqueeText(
                            text = "${track.artist} • ${track.sampleRateFormatted}",
                            color = if (my.isActive) MaterialTheme.colorScheme.onSurfaceVariant else palette.textSecondary,
                            fontSize = if (isCompact) 10.5.sp else 11.5.sp,
                            fontWeight = FontWeight.Normal,
                            typographyRole = TypographyRole.ARTIST_NAMES,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("mini_player_subtitle")
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (my.isActive) {
                        val scheme = MaterialTheme.colorScheme
                        val playShape = my.config.components.playButtonShape
                        val btnShape = when (playShape) {
                            com.example.ui.theme.materialyou.MaterialYouPlayShape.CIRCLE -> CircleShape
                            com.example.ui.theme.materialyou.MaterialYouPlayShape.SQUIRCLE -> RoundedCornerShape(14.dp)
                            com.example.ui.theme.materialyou.MaterialYouPlayShape.ROUNDED_SQUARE -> RoundedCornerShape(10.dp)
                        }
                        val btnFill = my.config.components.customTransportActiveArgb?.let { Color(it) }
                            ?: scheme.primaryContainer
                        val iconTint = scheme.onPrimaryContainer
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(40.dp)
                                .clip(btnShape)
                                .background(btnFill)
                                .clickable { onTogglePlayPause() }
                                .testTag("mini_play_pause_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = iconTint,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .size(40.dp)
                                .aurisGlassPanel(
                                    shape = CircleShape,
                                    tintColor = palette.interactiveSurface,
                                    tintAlpha = if (palette.isDark) 0.76f else 0.78f,
                                    accentColor = palette.electricCyan,
                                    accentGlowAlpha = 0.12f,
                                    borderColor = palette.electricCyan.copy(alpha = 0.52f)
                                )
                                .clickable { onTogglePlayPause() }
                                .testTag("mini_play_pause_button"),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = "Play/Pause",
                                tint = palette.electricCyan,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("mini_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next Track",
                            tint = if (my.isActive) MaterialTheme.colorScheme.onSurfaceVariant else palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
