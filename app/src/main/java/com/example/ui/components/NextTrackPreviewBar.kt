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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.art.AurisArtworkImage
import com.example.data.model.Track
import com.example.ui.theme.AurisColors
import com.example.ui.theme.PlusJakartaSans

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
    val palette = AurisColors
    val fadeBottomColor = if (palette.isDark) {
        palette.pitchBlack.copy(alpha = 0.22f)
    } else {
        palette.pitchBlack.copy(alpha = 0.08f)
    }
    val artSize = if (isCompact) 44.dp else 64.dp
    val artCorner = if (isCompact) 8.dp else 12.dp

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
                .heightIn(min = if (isCompact) 62.dp else 96.dp)
                .padding(
                    horizontal = if (isCompact) 6.dp else 12.dp,
                    vertical = if (isCompact) 10.dp else 16.dp
                ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(artSize)
                    .clip(RoundedCornerShape(artCorner))
                    .alpha(0.88f)
                    .testTag("next_track_preview_art"),
                contentAlignment = Alignment.Center
            ) {
                if (nextTrack != null) {
                    AurisArtworkImage(
                        artworkUri = nextTrack.artworkUri,
                        artworkDrawable = nextTrack.artworkDrawable,
                        track = nextTrack,
                        targetSizePx = 256,
                        rawArtworkEnabled = rawArtworkEnabled,
                        contentDescription = nextTrack.title,
                        contentScale = ContentScale.Crop,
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
                    color = palette.textTertiary.copy(alpha = 0.75f),
                    fontSize = if (isCompact) 9.sp else 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = PlusJakartaSans,
                    letterSpacing = 0.9.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = nextTrack?.title ?: "End of Queue",
                    color = palette.textPrimary.copy(alpha = 0.86f),
                    fontSize = if (isCompact) 14.sp else 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("next_track_preview_title")
                )
                Text(
                    text = if (nextTrack != null) {
                        "${nextTrack.artist} • ${nextTrack.album}"
                    } else {
                        "Tap to view playback queue"
                    },
                    color = palette.textSecondary.copy(alpha = 0.68f),
                    fontSize = if (isCompact) 11.5.sp else 13.5.sp,
                    fontFamily = PlusJakartaSans,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("next_track_preview_subtitle")
                )
            }
        }

        HorizontalDivider(
            color = palette.glassBorder.copy(alpha = 0.45f),
            thickness = 0.6.dp,
            modifier = Modifier.testTag("next_track_preview_bottom_divider")
        )
    }
}
