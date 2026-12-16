package com.example.ui.theme.materialyou

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.data.art.ArtworkManager
import com.example.data.model.Track
import com.example.ui.theme.CinencciColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

fun ArtworkSurfaceStyle.toComposeShape(): Shape = when (shape) {
    ArtworkShape.SQUARE -> RoundedCornerShape(0.dp)
    ArtworkShape.ROUNDED_SQUARE -> RoundedCornerShape(cornerRadiusDp.coerceIn(0f, 36f).dp)
    ArtworkShape.CIRCLE -> CircleShape
}

fun ArtworkSurfaceStyle.toContentScale(): ContentScale =
    if (preserveAspectRatio) ContentScale.Fit else ContentScale.Crop

fun MaterialYouPlayShape.toComposeShape(): Shape = when (this) {
    MaterialYouPlayShape.CIRCLE -> CircleShape
    MaterialYouPlayShape.SQUIRCLE -> RoundedCornerShape(22.dp)
    MaterialYouPlayShape.ROUNDED_SQUARE -> RoundedCornerShape(14.dp)
}

fun MaterialYouNavIndicatorShape.toComposeShape(): Shape = when (this) {
    MaterialYouNavIndicatorShape.PILL -> CircleShape
    MaterialYouNavIndicatorShape.ROUNDED_SQUARE -> RoundedCornerShape(14.dp)
    MaterialYouNavIndicatorShape.CIRCLE -> CircleShape
}

@Composable
fun Modifier.materialYouLibraryCard(
    style: LibraryCardStyle,
    cornerRadiusDp: Float,
    elevationDp: Float,
    customContainerArgb: Long?
): Modifier {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(cornerRadiusDp.coerceIn(4f, 28f).dp)
    val baseFill = customContainerArgb?.let { Color(it) } ?: when (style) {
        LibraryCardStyle.TONAL -> scheme.surfaceContainerHigh
        LibraryCardStyle.OUTLINED -> scheme.surfaceContainerLow
        LibraryCardStyle.ELEVATED -> scheme.surfaceContainer
        LibraryCardStyle.TRANSPARENT -> Color.Transparent
    }
    val elev = when (style) {
        LibraryCardStyle.ELEVATED -> elevationDp.coerceIn(1f, 16f).dp
        LibraryCardStyle.TONAL -> (elevationDp * 0.35f).coerceIn(0f, 6f).dp
        else -> 0.dp
    }
    val withShadow = if (elev > 0.dp) {
        this.shadow(elevation = elev, shape = shape, clip = false)
    } else {
        this
    }
    val clipped = withShadow
        .clip(shape)
        .let { m -> if (baseFill != Color.Transparent) m.background(baseFill) else m }
    return if (style == LibraryCardStyle.OUTLINED) {
        clipped.border(1.dp, scheme.outlineVariant, shape)
    } else {
        clipped
    }
}

@Composable
fun MaterialYouSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val palette = CinencciColors
    val my = CinencciMaterialYou
    if (!my.isActive) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = palette.accentOnPrimary,
                checkedTrackColor = palette.electricCyan,
                uncheckedThumbColor = palette.textTertiary,
                uncheckedTrackColor = palette.interactiveSurface
            ),
            modifier = modifier.minimumInteractiveComponentSize()
        )
        return
    }

    val comp = my.config.components
    val scheme = MaterialTheme.colorScheme
    val checkedTrack = comp.customSwitchCheckedTrackArgb?.let { Color(it) } ?: scheme.primary
    val checkedThumb = comp.customSwitchCheckedThumbArgb?.let { Color(it) } ?: ensureContrastForeground(checkedTrack)
    val uncheckedTrack = comp.customSwitchUncheckedTrackArgb?.let { Color(it) } ?: scheme.surfaceContainerHighest
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        thumbContent = if (checked && comp.switchShowThumbIcon) {
            {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize)
                )
            }
        } else {
            null
        },
        colors = SwitchDefaults.colors(
            checkedThumbColor = checkedThumb,
            checkedTrackColor = checkedTrack,
            checkedIconColor = checkedTrack,
            uncheckedThumbColor = scheme.outline,
            uncheckedTrackColor = uncheckedTrack,
            uncheckedBorderColor = scheme.outline
        ),
        modifier = modifier.minimumInteractiveComponentSize()
    )
}

@Composable
fun rememberAlbumArtDerivedColor(
    track: Track?,
    fallback: Color,
    isDarkSurface: Boolean
): Color {
    val context = LocalContext.current
    var extracted by remember(track?.id, track?.artworkUri, track?.artworkDrawable, fallback, isDarkSurface) {
        mutableStateOf(fallback)
    }

    LaunchedEffect(track?.id, track?.artworkUri, track?.artworkDrawable, isDarkSurface) {
        if (track == null) {
            extracted = fallback
            return@LaunchedEffect
        }
        val sampled = withContext(Dispatchers.IO) {
            try {
                val bmp = ArtworkManager.loadSampledBitmapBlocking(
                    context = context,
                    source = track.artworkUri,
                    targetWidth = 36,
                    targetHeight = 36,
                    trackFallback = track,
                    rawArtworkEnabled = false
                ) ?: return@withContext null
                extractDominantAccentColor(bmp, isDarkSurface)
            } catch (_: Throwable) {
                null
            }
        }
        extracted = sampled ?: fallback
    }
    return extracted
}

private fun extractDominantAccentColor(bitmap: Bitmap, isDarkSurface: Boolean): Color? {
    val w = bitmap.width
    val h = bitmap.height
    if (w <= 0 || h <= 0) return null
    val stepX = max(1, w / 16)
    val stepY = max(1, h / 16)
    var bestScore = -1f
    var bestColor: Int? = null
    var sumR = 0L
    var sumG = 0L
    var sumB = 0L
    var count = 0

    for (y in 0 until h step stepY) {
        for (x in 0 until w step stepX) {
            val px = bitmap.getPixel(x, y)
            val alpha = (px ushr 24) and 0xFF
            if (alpha < 128) continue
            val r = ((px ushr 16) and 0xFF) / 255f
            val g = ((px ushr 8) and 0xFF) / 255f
            val b = (px and 0xFF) / 255f
            val maxC = max(r, max(g, b))
            val minC = min(r, min(g, b))
            val sat = if (maxC > 0.001f) (maxC - minC) / maxC else 0f
            val luma = 0.2126f * r + 0.7152f * g + 0.0722f * b
            sumR += (r * 255f).toLong()
            sumG += (g * 255f).toLong()
            sumB += (b * 255f).toLong()
            count++

            // Prefer rich chroma that isn't clipped pure black or pure white
            val midBonus = 1f - kotlin.math.abs(luma - 0.5f) * 1.15f
            val score = sat * 1.6f + midBonus.coerceAtLeast(0f) * 0.45f
            if (score > bestScore && luma in 0.08f..0.92f) {
                bestScore = score
                bestColor = px
            }
        }
    }
    val raw = when {
        bestColor != null -> Color(bestColor)
        count > 0 -> Color((sumR / count).toInt(), (sumG / count).toInt(), (sumB / count).toInt())
        else -> return null
    }
    val lum = raw.luminance()
    return if (isDarkSurface && lum < 0.26f) {
        lerp(raw, Color(0xFFF0F4FF), 0.52f)
    } else if (!isDarkSurface && lum > 0.62f) {
        lerp(raw, Color(0xFF0E1826), 0.46f)
    } else {
        raw
    }
}
