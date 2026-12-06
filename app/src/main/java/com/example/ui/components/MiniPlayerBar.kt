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
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.graphics.Brush
import com.example.data.model.Track
import com.example.ui.theme.AuroraColors
import com.example.ui.theme.AurisColors
import com.example.ui.theme.MistySlateColors
import com.example.ui.theme.PlusJakartaSans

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

    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = if (isCompact) 8.dp else 14.dp, vertical = 2.dp)
    ) {
        GlassmorphicSurface(
            style = GlassmorphicStyle.NoirFloatingBar,
            cornerRadius = if (isCompact) 18.dp else 24.dp,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = if (isCompact) 48.dp else 56.dp)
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
                        .alpha(if (palette.isDark) 0.32f else 0.16f),
                    placeholder = {}
                )
            }
        ) {
            if (durationMs > 0L) {
                val progress = (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth(progress)
                        .height(2.dp)
                        .background(Brush.horizontalGradient(if (palette.isDark) AuroraColors else MistySlateColors))
                )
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
                        .padding(end = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (isCompact) 8.dp else 10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(if (isCompact) 32.dp else 38.dp)
                            .aurisGlassPanel(
                                shape = RoundedCornerShape(if (isCompact) 10.dp else 14.dp),
                                tintColor = palette.secondarySurface,
                                tintAlpha = if (palette.isDark) 0.72f else 0.78f,
                                accentColor = palette.electricCyan,
                                accentGlowAlpha = 0.05f,
                                borderColor = palette.glassBorder
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        com.example.data.art.AurisArtworkImage(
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
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = palette.electricCyan,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        )
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text(
                            text = track.title,
                            color = palette.textPrimary,
                            fontSize = if (isCompact) 12.sp else 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            fontFamily = PlusJakartaSans,
                            maxLines = if (isCompact) 1 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${track.artist} • ${track.sampleRateFormatted}",
                            color = palette.textSecondary,
                            fontSize = if (isCompact) 10.sp else 11.sp,
                            fontWeight = FontWeight.Normal,
                            fontFamily = PlusJakartaSans,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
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

                    IconButton(
                        onClick = onSkipNext,
                        modifier = Modifier
                            .size(44.dp)
                            .testTag("mini_next_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.SkipNext,
                            contentDescription = "Next Track",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}
