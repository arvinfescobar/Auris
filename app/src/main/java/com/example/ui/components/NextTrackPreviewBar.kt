package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.QueueMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.art.CinencciArtworkImage
import com.example.data.model.Track
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.toComposeShape
import com.example.ui.theme.materialyou.toContentScale

/**
 * Uncarded, borderless Next Track Preview anchored at the bottom of Now Playing.
 * Sized generously (enlarged artwork & typography) so it rises close to the playback controls
 * while intentionally avoiding cards, elevated surfaces, borders, or top dividers, using only
 * a subtle vertical gradient fade and placing a hairline HorizontalDivider strictly below the row.
 */
@Composable
fun NextTrackPreviewBar(
    nextTrack: Track?,
    rawArtworkEnabled: Boolean,
    isCompact: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val artStyle = my.config.artwork.nextTrackPreview
    val fadeBottomColor = if (my.isActive) {
        MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.72f)
    } else if (palette.isDark) {
        palette.pitchBlack.copy(alpha = 0.22f)
    } else {
        palette.pitchBlack.copy(alpha = 0.08f)
    }
    val baseArtSize = if (isCompact) 48f else 68f
    val artSize = if (my.isActive) (baseArtSize * artStyle.sizeScale).coerceIn(38f, 88f).dp else baseArtSize.dp
    val artShape = if (my.isActive) artStyle.toComposeShape() else RoundedCornerShape(if (isCompact) 8.dp else 10.dp)
    val artBg = if (my.isActive) {
        artStyle.containerBgArgb?.let { Color(it) } ?: MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        palette.pitchBlack.copy(alpha = 0.72f)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(
                Brush.verticalGradient(
                    colors = listOf(Color.Transparent, fadeBottomColor)
                )
            )
            .clickable(onClick = onClick)
            .testTag("now_playing_next_track_preview")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (isCompact) 66.dp else 98.dp)
                .padding(
                    horizontal = if (isCompact) 6.dp else 12.dp,
                    vertical = if (isCompact) 10.dp else 15.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(artSize)
                    .let { m ->
                        if (my.isActive && artStyle.shadowElevationDp > 0f) {
                            m.shadow(artStyle.shadowElevationDp.coerceAtMost(14f).dp, artShape)
                        } else m
                    }
                    .clip(artShape)
                    .background(artBg)
                    .let { m ->
                        if (my.isActive && artStyle.paddingDp > 0f && !artStyle.edgeToEdge) {
                            m.padding((artStyle.paddingDp * 0.45f).coerceAtMost(6f).dp)
                        } else m
                    }
                    .alpha(if (my.isActive) 1f else 0.90f)
                    .testTag("next_track_preview_art"),
                contentAlignment = Alignment.Center
            ) {
                if (nextTrack != null) {
                    CinencciArtworkImage(
                        artworkUri = nextTrack.artworkUri,
                        artworkDrawable = nextTrack.artworkDrawable,
                        track = nextTrack,
                        targetSizePx = 256,
                        rawArtworkEnabled = rawArtworkEnabled,
                        contentDescription = nextTrack.title,
                        contentScale = if (my.isActive) artStyle.toContentScale() else ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                        placeholder = {
                            Icon(
                                imageVector = Icons.Default.MusicNote,
                                contentDescription = null,
                                tint = palette.textSecondary.copy(alpha = 0.78f),
                                modifier = Modifier.size(if (isCompact) 22.dp else 30.dp)
                            )
                        }
                    )
                } else {
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.QueueMusic,
                        contentDescription = null,
                        tint = palette.textTertiary.copy(alpha = 0.75f),
                        modifier = Modifier.size(if (isCompact) 22.dp else 28.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.width(if (isCompact) 10.dp else 14.dp))

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(if (isCompact) 2.dp else 4.dp)
            ) {
                Text(
                    text = if (nextTrack != null) "UP NEXT" else "QUEUE",
                    color = if (my.isActive) MaterialTheme.colorScheme.primary else palette.textTertiary.copy(alpha = 0.75f),
                    fontSize = if (isCompact) 9.sp else 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = if (my.isActive) my.fontFamilyFor(TypographyRole.METADATA) else PlusJakartaSans,
                    letterSpacing = 0.9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                CinencciMarqueeText(
                    text = nextTrack?.title ?: "End of Queue",
                    color = if (my.isActive) MaterialTheme.colorScheme.onSurface else palette.textPrimary.copy(alpha = 0.86f),
                    fontSize = if (isCompact) 14.sp else 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    typographyRole = TypographyRole.TRACK_TITLES,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("next_track_preview_title")
                )
                CinencciMarqueeText(
                    text = if (nextTrack != null) {
                        "${nextTrack.artist} • ${nextTrack.album}"
                    } else {
                        "Tap to view playback queue"
                    },
                    color = if (my.isActive) MaterialTheme.colorScheme.onSurfaceVariant else palette.textSecondary.copy(alpha = 0.68f),
                    fontSize = if (isCompact) 11.5.sp else 13.5.sp,
                    typographyRole = TypographyRole.ARTIST_NAMES,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("next_track_preview_subtitle")
                )
            }
        }

        HorizontalDivider(
            color = if (my.isActive) MaterialTheme.colorScheme.outlineVariant else palette.glassBorder.copy(alpha = 0.45f),
            thickness = 0.6.dp,
            modifier = Modifier.testTag("next_track_preview_bottom_divider")
        )
    }
}
