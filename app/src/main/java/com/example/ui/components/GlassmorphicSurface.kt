package com.example.ui.components

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.art.CinencciArtworkImage
import com.example.data.model.Track
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.GlassBorder
import com.example.ui.theme.NoirElevatedSurface
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.materialyou.CinencciMaterialYou

enum class GlassmorphicStyle(
    val defaultCornerRadius: Dp,
    val defaultBlurRadius: Dp,
    val defaultTintColor: Color,
    val defaultTintAlpha: Float,
    val defaultAccentGlowAlpha: Float,
    val defaultBorderColor: Color
) {
    NoirCard(
        defaultCornerRadius = 18.dp,
        defaultBlurRadius = 16.dp,
        defaultTintColor = NoirElevatedSurface,
        defaultTintAlpha = 0.74f,
        defaultAccentGlowAlpha = 0.06f,
        defaultBorderColor = GlassBorder
    ),
    NoirFloatingBar(
        defaultCornerRadius = 24.dp,
        defaultBlurRadius = 20.dp,
        defaultTintColor = NoirPitchBlack,
        defaultTintAlpha = 0.80f,
        defaultAccentGlowAlpha = 0.08f,
        defaultBorderColor = GlassBorder
    ),
    NoirPill(
        defaultCornerRadius = 999.dp,
        defaultBlurRadius = 14.dp,
        defaultTintColor = NoirElevatedSurface,
        defaultTintAlpha = 0.70f,
        defaultAccentGlowAlpha = 0.06f,
        defaultBorderColor = GlassBorder
    )
}

fun Modifier.cinencciBackdropBlur(blurRadius: Dp): Modifier {
    if (blurRadius <= 0.dp) return this
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        this.blur(radius = blurRadius, edgeTreatment = BlurredEdgeTreatment.Rectangle)
    } else {
        this
    }
}

/**
 * Shared specular-rimmed glass modifier used across buttons, badges, cards, panels, and chips
 * in both Dark Obsidian Graphite (smoked glass + platinum rim) and Light Misty White (frosted layers + subtle silver border + gentle shadow).
 */
@Composable
fun Modifier.cinencciGlassPanel(
    shape: Shape = RoundedCornerShape(18.dp),
    tintColor: Color = CinencciColors.elevatedSurface,
    tintAlpha: Float = if (CinencciColors.isDark) 0.72f else 0.74f,
    accentColor: Color = CinencciColors.electricCyan,
    accentGlowAlpha: Float = if (CinencciColors.isDark) 0.06f else 0.04f,
    borderColor: Color = CinencciColors.glassBorder,
    borderWidth: Dp = 1.dp,
    shadowElevation: Dp = if (CinencciColors.isDark) 0.dp else 4.dp
): Modifier {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    if (my.isActive) {
        val scheme = MaterialTheme.colorScheme
        val isAccentFill = accentColor != palette.electricCyan && tintAlpha < 0.4f
        val containerFill = if (isAccentFill) {
            tintColor.copy(alpha = tintAlpha.coerceAtLeast(0.16f))
        } else if (tintColor == palette.elevatedSurface || tintColor == palette.secondarySurface || tintColor == palette.interactiveSurface) {
            scheme.surfaceContainerHigh
        } else {
            tintColor.copy(alpha = tintAlpha.coerceIn(0f, 1f))
        }
        return this
            .clip(shape)
            .background(containerFill)
            .border(
                width = 0.75.dp,
                color = if (borderColor == palette.glassBorder || borderColor == palette.glassBorderSubtle) {
                    scheme.outlineVariant
                } else {
                    borderColor.copy(alpha = 0.65f)
                },
                shape = shape
            )
    }
    val topRim = if (palette.isDark) {
        palette.glassSheen.copy(alpha = 0.24f)
    } else {
        palette.glassSheen.copy(alpha = 0.90f)
    }
    val bottomRim = if (palette.isDark) {
        borderColor
    } else {
        borderColor.copy(alpha = (borderColor.alpha * 1.15f).coerceAtMost(0.45f))
    }
    val surfaceSheen = Brush.verticalGradient(
        colors = listOf(
            palette.glassSheen.copy(alpha = if (palette.isDark) 0.09f else 0.44f),
            accentColor.copy(alpha = accentGlowAlpha),
            Color.Transparent
        )
    )
    val shadowMod = if (shadowElevation > 0.dp) {
        this.shadow(
            elevation = shadowElevation,
            shape = shape,
            clip = false,
            ambientColor = if (palette.isDark) Color.Black.copy(alpha = 0.50f) else Color(0xFF64748B).copy(alpha = 0.22f),
            spotColor = if (palette.isDark) Color.Black.copy(alpha = 0.50f) else Color(0xFF475569).copy(alpha = 0.18f)
        )
    } else {
        this
    }
    return shadowMod
        .clip(shape)
        .background(tintColor.copy(alpha = tintAlpha.coerceIn(0f, 1f)))
        .background(surfaceSheen)
        .border(
            width = borderWidth,
            brush = Brush.verticalGradient(colors = listOf(topRim, bottomRim)),
            shape = shape
        )
}

/**
 * Ambient blurred cover-art backdrop with theme-calibrated readability scrims.
 * - Library / Acoustics / Engine layer uses a calm smoked-graphite or misty-white veil so dense lists/panels stay crisp.
 * - Now Playing layer breathes richer ambient artwork aura behind unboxed floating controls.
 */
@Composable
fun CinencciAmbientBlurBackdrop(
    track: Track?,
    isLibraryLayer: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    if (my.isActive) {
        val scheme = MaterialTheme.colorScheme
        Box(modifier = modifier.fillMaxSize().background(scheme.background)) {
            if (!isLibraryLayer && track != null) {
                CinencciArtworkImage(
                    artworkUri = track.artworkUri,
                    artworkDrawable = track.artworkDrawable,
                    track = track,
                    targetSizePx = 96,
                    rawArtworkEnabled = false,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .cinencciBackdropBlur(68.dp)
                        .alpha(if (my.isDark) 0.14f else 0.09f),
                    placeholder = {}
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                scheme.primaryContainer.copy(alpha = if (isLibraryLayer) 0.14f else 0.24f),
                                scheme.background.copy(alpha = 0.88f),
                                scheme.background
                            )
                        )
                    )
            )
        }
        return
    }
    Box(modifier = modifier.fillMaxSize()) {
        if (track != null) {
            val artAlpha = when {
                isLibraryLayer -> if (palette.isDark) 0.16f else 0.13f
                else -> if (palette.isDark) 0.28f else 0.20f
            }
            CinencciArtworkImage(
                artworkUri = track.artworkUri,
                artworkDrawable = track.artworkDrawable,
                track = track,
                targetSizePx = 128,
                rawArtworkEnabled = false,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .cinencciBackdropBlur(if (isLibraryLayer) 64.dp else 56.dp)
                    .alpha(artAlpha),
                placeholder = {}
            )
        }

        val topGlowAlpha = when {
            track == null -> if (palette.isDark) 0.05f else 0.04f
            isLibraryLayer -> if (palette.isDark) 0.05f else 0.04f
            else -> if (palette.isDark) 0.08f else 0.05f
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.radialGradient(
                        colors = listOf(
                            palette.electricCyan.copy(alpha = topGlowAlpha),
                            Color.Transparent
                        )
                    )
                )
        )

        val scrimBrush = if (isLibraryLayer) {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to palette.pitchBlack.copy(alpha = if (palette.isDark) 0.86f else 0.80f),
                    0.38f to palette.darkBackground.copy(alpha = if (palette.isDark) 0.80f else 0.74f),
                    0.78f to palette.pitchBlack.copy(alpha = if (palette.isDark) 0.88f else 0.82f),
                    1.0f to palette.pitchBlack.copy(alpha = if (palette.isDark) 0.94f else 0.88f)
                )
            )
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to palette.pitchBlack.copy(alpha = if (palette.isDark) 0.70f else 0.72f),
                    0.34f to palette.darkBackground.copy(alpha = if (palette.isDark) 0.46f else 0.52f),
                    0.72f to palette.pitchBlack.copy(alpha = if (palette.isDark) 0.80f else 0.78f),
                    1.0f to palette.pitchBlack.copy(alpha = if (palette.isDark) 0.95f else 0.90f)
                )
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(scrimBrush)
        )
    }
}

@Composable
fun GlassmorphicSurface(
    modifier: Modifier = Modifier,
    style: GlassmorphicStyle = GlassmorphicStyle.NoirCard,
    cornerRadius: Dp? = null,
    blurRadius: Dp? = null,
    tintColor: Color? = null,
    tintAlpha: Float? = null,
    accentGlowColor: Color = CinencciColors.electricCyan,
    accentGlowAlpha: Float? = null,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    shape: Shape? = null,
    shadowElevation: Dp? = null,
    backdropContent: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    val resolvedRadius = cornerRadius ?: style.defaultCornerRadius
    val resolvedBlur = blurRadius ?: style.defaultBlurRadius
    if (my.isActive) {
        val scheme = MaterialTheme.colorScheme
        val m3Shape = shape ?: RoundedCornerShape(resolvedRadius)
        val m3Container = when (style) {
            GlassmorphicStyle.NoirFloatingBar -> scheme.surfaceContainerHigh
            GlassmorphicStyle.NoirPill -> scheme.secondaryContainer
            GlassmorphicStyle.NoirCard -> scheme.surfaceContainer
        }
        val m3Elev = shadowElevation ?: when (style) {
            GlassmorphicStyle.NoirFloatingBar -> 4.dp
            GlassmorphicStyle.NoirCard -> 2.dp
            GlassmorphicStyle.NoirPill -> 0.dp
        }
        Box(
            modifier = modifier
                .let { b -> if (m3Elev > 0.dp) b.shadow(m3Elev, m3Shape, clip = false) else b }
                .clip(m3Shape)
                .background(m3Container)
                .border(0.75.dp, scheme.outlineVariant.copy(alpha = 0.7f), m3Shape)
        ) {
            content()
        }
        return
    }
    val adaptiveDefaultTint = when (style) {
        GlassmorphicStyle.NoirCard -> palette.elevatedSurface
        GlassmorphicStyle.NoirFloatingBar -> if (palette.isDark) palette.pitchBlack else palette.elevatedSurface
        GlassmorphicStyle.NoirPill -> palette.elevatedSurface
    }
    val resolvedTint = when {
        tintColor == null || tintColor == Color.Unspecified -> adaptiveDefaultTint
        !palette.isDark && tintColor == NoirElevatedSurface -> palette.elevatedSurface
        !palette.isDark && tintColor == NoirPitchBlack -> palette.elevatedSurface
        else -> tintColor
    }
    val defaultLightAlpha = when (style) {
        GlassmorphicStyle.NoirFloatingBar -> 0.78f
        GlassmorphicStyle.NoirPill -> 0.72f
        GlassmorphicStyle.NoirCard -> 0.74f
    }
    val resolvedTintAlpha = (tintAlpha ?: if (palette.isDark) style.defaultTintAlpha else defaultLightAlpha).coerceIn(0f, 1f)
    val resolvedGlowAlpha = (accentGlowAlpha ?: style.defaultAccentGlowAlpha).coerceIn(0f, 1f)
    val resolvedBorder = when {
        borderColor == null || borderColor == Color.Unspecified -> palette.glassBorder
        !palette.isDark && borderColor == GlassBorder -> palette.glassBorder
        else -> borderColor
    }
    val resolvedShape = shape ?: RoundedCornerShape(resolvedRadius)
    val resolvedShadow = shadowElevation ?: when (style) {
        GlassmorphicStyle.NoirFloatingBar -> if (palette.isDark) 8.dp else 12.dp
        GlassmorphicStyle.NoirCard -> if (palette.isDark) 4.dp else 8.dp
        GlassmorphicStyle.NoirPill -> if (palette.isDark) 2.dp else 5.dp
    }

    val topEdge = if (palette.isDark) {
        palette.glassSheen.copy(alpha = 0.26f)
    } else {
        palette.glassSheen.copy(alpha = 0.92f)
    }
    val bottomEdge = if (palette.isDark) {
        resolvedBorder
    } else {
        resolvedBorder.copy(alpha = (resolvedBorder.alpha * 1.15f).coerceAtMost(0.45f))
    }

    val sheenBrush = Brush.verticalGradient(
        colors = listOf(
            palette.glassSheen.copy(alpha = if (palette.isDark) 0.11f else 0.46f),
            accentGlowColor.copy(alpha = resolvedGlowAlpha),
            Color.Transparent
        )
    )

    Box(
        modifier = modifier
            .let { base ->
                if (resolvedShadow > 0.dp) {
                    base.shadow(
                        elevation = resolvedShadow,
                        shape = resolvedShape,
                        clip = false,
                        ambientColor = if (palette.isDark) Color.Black.copy(alpha = 0.55f) else Color(0xFF64748B).copy(alpha = 0.24f),
                        spotColor = if (palette.isDark) Color.Black.copy(alpha = 0.55f) else Color(0xFF475569).copy(alpha = 0.20f)
                    )
                } else {
                    base
                }
            }
            .clip(resolvedShape)
            .background(resolvedTint.copy(alpha = resolvedTintAlpha))
            .let { base ->
                if (backdropContent == null) base.background(sheenBrush) else base
            }
            .border(
                width = borderWidth,
                brush = Brush.verticalGradient(colors = listOf(topEdge, bottomEdge)),
                shape = resolvedShape
            )
    ) {
        if (backdropContent != null) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .cinencciBackdropBlur(resolvedBlur),
                content = backdropContent
            )
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(sheenBrush)
            )
        }
        content()
    }
}

@Composable
fun GlassmorphicPill(
    modifier: Modifier = Modifier,
    blurRadius: Dp = GlassmorphicStyle.NoirPill.defaultBlurRadius,
    tintColor: Color = CinencciColors.elevatedSurface,
    tintAlpha: Float = GlassmorphicStyle.NoirPill.defaultTintAlpha,
    accentGlowColor: Color = CinencciColors.electricCyan,
    accentGlowAlpha: Float = GlassmorphicStyle.NoirPill.defaultAccentGlowAlpha,
    borderColor: Color = CinencciColors.glassBorder,
    borderWidth: Dp = 1.dp,
    backdropContent: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    GlassmorphicSurface(
        modifier = modifier,
        style = GlassmorphicStyle.NoirPill,
        blurRadius = blurRadius,
        tintColor = tintColor,
        tintAlpha = tintAlpha,
        accentGlowColor = accentGlowColor,
        accentGlowAlpha = accentGlowAlpha,
        borderColor = borderColor,
        borderWidth = borderWidth,
        shape = CircleShape,
        backdropContent = backdropContent,
        content = content
    )
}
