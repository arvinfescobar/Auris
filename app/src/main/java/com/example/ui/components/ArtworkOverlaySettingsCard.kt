package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.audio.engine.ArtworkVisibilityMode
import com.example.data.art.CinencciArtworkImage
import com.example.data.model.Track
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.MaterialYouSwitch
import com.example.ui.theme.materialyou.TypographyRole
import kotlin.math.roundToInt

private val previewSpectrumHeights = floatArrayOf(
    0.26f, 0.42f, 0.64f, 0.78f, 0.56f, 0.88f, 0.72f, 0.94f,
    0.66f, 0.84f, 0.62f, 0.74f, 0.48f, 0.68f, 0.54f, 0.44f,
    0.58f, 0.36f, 0.52f, 0.30f, 0.40f, 0.24f, 0.34f, 0.20f
)

/**
 * Organized settings controls for Now Playing album artwork visibility, darkness adjustment,
 * real-time GPU-friendly preview, and visualizer readability presentation.
 * Changes affect only Now Playing display and never modify source artwork, Library, widgets, or audio.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ArtworkOverlaySettingsBlock(
    visibilityMode: ArtworkVisibilityMode,
    darknessLevel: Float,
    isImproveVisibilityEnabled: Boolean,
    previewTrack: Track?,
    rawArtworkEnabled: Boolean,
    metrics: EngineTypeMetrics,
    onToggleShowArtwork: (Boolean) -> Unit,
    onDarknessLevelChange: (Float) -> Unit,
    onToggleImproveVisibility: (Boolean) -> Unit,
    onSelectVisibilityMode: (ArtworkVisibilityMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val scheme = MaterialTheme.colorScheme
    val accent = if (my.isActive) scheme.primary else palette.electricCyan
    val showArtwork = visibilityMode != ArtworkVisibilityMode.HIDDEN
    val darknessPercent = (darknessLevel.coerceIn(0f, 1f) * 100f).roundToInt()

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("settings_artwork_overlay_section"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Group A: Album Artwork
        Text(
            text = "ALBUM ARTWORK",
            color = palette.textTertiary,
            fontSize = metrics.badgeSize,
            lineHeight = metrics.badgeLineHeight,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            letterSpacing = 0.8.sp
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "Show Album Artwork",
                    color = palette.textPrimary,
                    fontSize = metrics.rowTitleSize,
                    lineHeight = metrics.rowTitleLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "Now Playing only; Library and widgets stay unchanged",
                    color = palette.textSecondary,
                    fontSize = metrics.metaSize,
                    lineHeight = metrics.metaLineHeight,
                    fontFamily = PlusJakartaSans
                )
            }
            MaterialYouSwitch(
                checked = showArtwork,
                onCheckedChange = onToggleShowArtwork,
                modifier = Modifier.testTag("settings_show_artwork_switch")
            )
        }

        // Smooth darkness adjustment slider (always editable when not hidden; dragging from Normal promotes to Dimmed)
        AnimatedVisibility(
            visible = showArtwork,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Artwork Darkness",
                        color = palette.textPrimary,
                        fontSize = metrics.rowTitleSize,
                        lineHeight = metrics.rowTitleLineHeight,
                        fontWeight = FontWeight.SemiBold,
                        fontFamily = PlusJakartaSans
                    )
                    Text(
                        text = when {
                            visibilityMode == ArtworkVisibilityMode.NORMAL -> "0% (Normal)"
                            darknessPercent >= 99 -> "100% (Black)"
                            else -> "$darknessPercent%"
                        },
                        color = accent,
                        fontSize = metrics.metaSize,
                        fontWeight = FontWeight.Bold,
                        fontFamily = PlusJakartaSans,
                        modifier = Modifier.testTag("settings_artwork_darkness_value")
                    )
                }

                Slider(
                    value = if (visibilityMode == ArtworkVisibilityMode.NORMAL) 0f else darknessLevel.coerceIn(0f, 1f),
                    onValueChange = { onDarknessLevelChange(it.coerceIn(0f, 1f)) },
                    valueRange = 0f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = accent,
                        activeTrackColor = accent,
                        inactiveTrackColor = palette.glassBorder
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("settings_artwork_darkness_slider")
                )
            }
        }

        // Real-time GPU-friendly preview
        ArtworkVisibilityRealtimePreview(
            visibilityMode = visibilityMode,
            darknessLevel = darknessLevel,
            previewTrack = previewTrack,
            rawArtworkEnabled = rawArtworkEnabled,
            accentColor = accent,
            metrics = metrics
        )

        HorizontalDivider(color = palette.glassBorder)

        // Group B: Visualizer Presentation
        Text(
            text = "VISUALIZER PRESENTATION",
            color = palette.textTertiary,
            fontSize = metrics.badgeSize,
            lineHeight = metrics.badgeLineHeight,
            fontWeight = FontWeight.Bold,
            fontFamily = PlusJakartaSans,
            letterSpacing = 0.8.sp
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = "Improve Visualizer Visibility",
                    color = palette.textPrimary,
                    fontSize = metrics.rowTitleSize,
                    lineHeight = metrics.rowTitleLineHeight,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
                Text(
                    text = "Apply darkness scrim so spectrum bars stay sharp",
                    color = palette.textSecondary,
                    fontSize = metrics.metaSize,
                    lineHeight = metrics.metaLineHeight,
                    fontFamily = PlusJakartaSans
                )
            }
            MaterialYouSwitch(
                checked = isImproveVisibilityEnabled,
                onCheckedChange = onToggleImproveVisibility,
                modifier = Modifier.testTag("settings_artwork_dim_switch")
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Artwork Visibility Mode",
                color = palette.textPrimary,
                fontSize = metrics.rowTitleSize,
                lineHeight = metrics.rowTitleLineHeight,
                fontWeight = FontWeight.SemiBold,
                fontFamily = PlusJakartaSans
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ArtworkVisibilityMode.entries.forEach { mode ->
                    val selected = visibilityMode == mode
                    Box(
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) accent.copy(alpha = 0.16f) else palette.interactiveSurface
                            )
                            .border(
                                width = if (selected) 1.25.dp else 0.75.dp,
                                color = if (selected) accent else palette.glassBorder,
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable { onSelectVisibilityMode(mode) }
                            .padding(horizontal = 14.dp, vertical = 10.dp)
                            .testTag("artwork_visibility_mode_${mode.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = mode.title,
                            color = if (selected) accent else palette.textPrimary,
                            fontSize = metrics.bodySize,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            fontFamily = if (my.isActive) my.fontFamilyFor(TypographyRole.CONTROLS) else PlusJakartaSans,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            Text(
                text = visibilityMode.subtitle,
                color = palette.textSecondary,
                fontSize = metrics.metaSize,
                lineHeight = metrics.metaLineHeight,
                fontFamily = PlusJakartaSans
            )
        }
    }
}

@Composable
private fun ArtworkVisibilityRealtimePreview(
    visibilityMode: ArtworkVisibilityMode,
    darknessLevel: Float,
    previewTrack: Track?,
    rawArtworkEnabled: Boolean,
    accentColor: Color,
    metrics: EngineTypeMetrics
) {
    val palette = CinencciColors
    val scrimAlpha by animateFloatAsState(
        targetValue = when (visibilityMode) {
            ArtworkVisibilityMode.NORMAL -> 0f
            ArtworkVisibilityMode.DIMMED -> darknessLevel.coerceIn(0f, 1f)
            ArtworkVisibilityMode.HIDDEN -> 1f
        },
        animationSpec = tween(durationMillis = 120),
        label = "artwork_preview_scrim"
    )

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "Real-time Preview",
            color = palette.textSecondary,
            fontSize = metrics.metaSize,
            fontWeight = FontWeight.Medium,
            fontFamily = PlusJakartaSans
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black)
                .border(0.75.dp, palette.glassBorder, RoundedCornerShape(14.dp))
                .testTag("settings_artwork_preview"),
            contentAlignment = Alignment.BottomCenter
        ) {
            if (visibilityMode != ArtworkVisibilityMode.HIDDEN) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (previewTrack != null) {
                        CinencciArtworkImage(
                            artworkUri = previewTrack.artworkUri,
                            artworkDrawable = previewTrack.artworkDrawable,
                            track = previewTrack,
                            targetSizePx = 360,
                            rawArtworkEnabled = rawArtworkEnabled,
                            contentDescription = "Album artwork visibility preview",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                            placeholder = {
                                PreviewArtworkBackdrop(modifier = Modifier.fillMaxSize())
                            }
                        )
                    } else {
                        PreviewArtworkBackdrop(modifier = Modifier.fillMaxSize())
                    }
                    // GPU-friendly alpha-composited darkness overlay (1.0 = pure black)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = scrimAlpha }
                            .background(Color.Black)
                    )
                }
            }

            // Sample spectrum bars overlaid so user can immediately judge readability
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(68.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                val count = previewSpectrumHeights.size
                val slotWidth = size.width / count
                val barWidth = (slotWidth * 0.56f).coerceAtLeast(2f)
                val barOffsetX = (slotWidth - barWidth) * 0.5f
                previewSpectrumHeights.forEachIndexed { idx, value ->
                    val barHeight = size.height * value
                    val top = size.height - barHeight
                    drawRoundRect(
                        color = accentColor.copy(alpha = 0.90f),
                        topLeft = Offset(idx * slotWidth + barOffsetX, top),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    text = when (visibilityMode) {
                        ArtworkVisibilityMode.NORMAL -> "Normal"
                        ArtworkVisibilityMode.DIMMED -> "Dimmed ${(darknessLevel.coerceIn(0f, 1f) * 100f).roundToInt()}%"
                        ArtworkVisibilityMode.HIDDEN -> "Hidden • Visualizer Focus"
                    },
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = PlusJakartaSans
                )
            }
        }
    }
}

@Composable
private fun PreviewArtworkBackdrop(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .aspectRatio(16f / 9f, matchHeightConstraintsFirst = true)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(0xFF28557A),
                        Color(0xFF9C6644),
                        Color(0xFFE0B36B),
                        Color(0xFF3E6F8C)
                    )
                )
            )
    )
}
