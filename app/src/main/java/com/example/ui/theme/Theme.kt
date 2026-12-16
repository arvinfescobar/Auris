package com.example.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.example.ui.theme.materialyou.LocalMaterialYouRuntime
import com.example.ui.theme.materialyou.MaterialYouConfig
import com.example.ui.theme.materialyou.MaterialYouRuntime
import com.example.ui.theme.materialyou.rememberMaterialYouRuntime
import com.example.ui.theme.materialyou.toHarmonizedCinencciPalette

val CinencciShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

val LocalCinencciPalette = staticCompositionLocalOf { DarkCinencciPalette }

val CinencciColors: CinencciPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalCinencciPalette.current

private val NoirAuroraColorScheme = darkColorScheme(
    primary = DarkCinencciPalette.electricCyan,
    onPrimary = DarkCinencciPalette.accentOnPrimary,
    primaryContainer = DarkCinencciPalette.elevatedSurface,
    onPrimaryContainer = DarkCinencciPalette.textPrimary,
    secondary = AuroraBlue,
    onSecondary = DarkCinencciPalette.accentOnPrimary,
    secondaryContainer = DarkCinencciPalette.secondarySurface,
    onSecondaryContainer = DarkCinencciPalette.textSecondary,
    tertiary = ElectricViolet,
    onTertiary = DarkCinencciPalette.textPrimary,
    background = DarkCinencciPalette.pitchBlack,
    onBackground = DarkCinencciPalette.textPrimary,
    surface = DarkCinencciPalette.darkBackground,
    onSurface = DarkCinencciPalette.textPrimary,
    surfaceVariant = DarkCinencciPalette.elevatedSurface,
    onSurfaceVariant = DarkCinencciPalette.textSecondary,
    surfaceContainer = DarkCinencciPalette.elevatedSurface,
    surfaceContainerHigh = DarkCinencciPalette.secondarySurface,
    surfaceContainerHighest = DarkCinencciPalette.interactiveSurface,
    outline = DarkCinencciPalette.glassBorder,
    outlineVariant = DarkCinencciPalette.glassBorderSubtle
)

private val LightAuroraColorScheme = lightColorScheme(
    primary = LightCinencciPalette.electricCyan,
    onPrimary = LightCinencciPalette.accentOnPrimary,
    primaryContainer = LightCinencciPalette.elevatedSurface,
    onPrimaryContainer = LightCinencciPalette.textPrimary,
    secondary = Color(0xFF475569),
    onSecondary = LightCinencciPalette.accentOnPrimary,
    secondaryContainer = LightCinencciPalette.secondarySurface,
    onSecondaryContainer = LightCinencciPalette.textSecondary,
    tertiary = Color(0xFF64748B),
    onTertiary = LightCinencciPalette.accentOnPrimary,
    background = LightCinencciPalette.pitchBlack,
    onBackground = LightCinencciPalette.textPrimary,
    surface = LightCinencciPalette.darkBackground,
    onSurface = LightCinencciPalette.textPrimary,
    surfaceVariant = LightCinencciPalette.elevatedSurface,
    onSurfaceVariant = LightCinencciPalette.textSecondary,
    surfaceContainer = LightCinencciPalette.elevatedSurface,
    surfaceContainerHigh = LightCinencciPalette.secondarySurface,
    surfaceContainerHighest = LightCinencciPalette.interactiveSurface,
    outline = LightCinencciPalette.glassBorder,
    outlineVariant = LightCinencciPalette.glassBorderSubtle
)

@Composable
fun CinencciTheme(
    darkTheme: Boolean = true,
    isMaterialYou: Boolean = false,
    materialYouConfig: MaterialYouConfig? = null,
    systemDark: Boolean = isSystemInDarkTheme(),
    wallpaperRefreshTick: Int = 0,
    content: @Composable () -> Unit
) {
    val activeConfig = materialYouConfig ?: MaterialYouConfig()
    val myRuntime = rememberMaterialYouRuntime(
        isMaterialYouActive = isMaterialYou,
        config = activeConfig,
        systemDark = systemDark,
        wallpaperRefreshTick = wallpaperRefreshTick
    )

    if (myRuntime.isActive) {
        val palette = myRuntime.colorScheme.toHarmonizedCinencciPalette(
            isDark = myRuntime.isDark,
            customAccentArgb = myRuntime.config.color.customAccentArgb
        )
        val cardRadius = myRuntime.config.library.cardCornerRadiusDp.coerceIn(4f, 28f)
        val shapes = CinencciShapes.copy(
            small = RoundedCornerShape((cardRadius * 0.7f).coerceAtLeast(4f).dp),
            medium = RoundedCornerShape(cardRadius.dp),
            large = RoundedCornerShape((cardRadius + 4f).dp)
        )
        CompositionLocalProvider(
            LocalCinencciPalette provides palette,
            LocalMaterialYouRuntime provides myRuntime
        ) {
            MaterialTheme(
                colorScheme = myRuntime.colorScheme,
                typography = myRuntime.typography,
                shapes = shapes,
                content = content
            )
        }
    } else {
        val palette = if (darkTheme) DarkCinencciPalette else LightCinencciPalette
        val colorScheme = if (darkTheme) NoirAuroraColorScheme else LightAuroraColorScheme
        CompositionLocalProvider(
            LocalCinencciPalette provides palette,
            LocalMaterialYouRuntime provides MaterialYouRuntime(isActive = false)
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = Typography,
                shapes = CinencciShapes,
                content = content
            )
        }
    }
}

@Composable
fun ResonaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    CinencciTheme(darkTheme = darkTheme, content = content)
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    CinencciTheme(darkTheme = darkTheme, content = content)
}
