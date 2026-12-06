package com.example.ui.theme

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

val AurisShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

val LocalAurisPalette = staticCompositionLocalOf { DarkAurisPalette }

val AurisColors: AurisPalette
    @Composable
    @ReadOnlyComposable
    get() = LocalAurisPalette.current

private val NoirAuroraColorScheme = darkColorScheme(
    primary = DarkAurisPalette.electricCyan,
    onPrimary = DarkAurisPalette.accentOnPrimary,
    primaryContainer = DarkAurisPalette.elevatedSurface,
    onPrimaryContainer = DarkAurisPalette.textPrimary,
    secondary = AuroraBlue,
    onSecondary = DarkAurisPalette.accentOnPrimary,
    secondaryContainer = DarkAurisPalette.secondarySurface,
    onSecondaryContainer = DarkAurisPalette.textSecondary,
    tertiary = ElectricViolet,
    onTertiary = DarkAurisPalette.textPrimary,
    background = DarkAurisPalette.pitchBlack,
    onBackground = DarkAurisPalette.textPrimary,
    surface = DarkAurisPalette.darkBackground,
    onSurface = DarkAurisPalette.textPrimary,
    surfaceVariant = DarkAurisPalette.elevatedSurface,
    onSurfaceVariant = DarkAurisPalette.textSecondary,
    surfaceContainer = DarkAurisPalette.elevatedSurface,
    surfaceContainerHigh = DarkAurisPalette.secondarySurface,
    surfaceContainerHighest = DarkAurisPalette.interactiveSurface,
    outline = DarkAurisPalette.glassBorder,
    outlineVariant = DarkAurisPalette.glassBorderSubtle
)

private val LightAuroraColorScheme = lightColorScheme(
    primary = LightAurisPalette.electricCyan,
    onPrimary = LightAurisPalette.accentOnPrimary,
    primaryContainer = LightAurisPalette.elevatedSurface,
    onPrimaryContainer = LightAurisPalette.textPrimary,
    secondary = Color(0xFF475569),
    onSecondary = LightAurisPalette.accentOnPrimary,
    secondaryContainer = LightAurisPalette.secondarySurface,
    onSecondaryContainer = LightAurisPalette.textSecondary,
    tertiary = Color(0xFF64748B),
    onTertiary = LightAurisPalette.accentOnPrimary,
    background = LightAurisPalette.pitchBlack,
    onBackground = LightAurisPalette.textPrimary,
    surface = LightAurisPalette.darkBackground,
    onSurface = LightAurisPalette.textPrimary,
    surfaceVariant = LightAurisPalette.elevatedSurface,
    onSurfaceVariant = LightAurisPalette.textSecondary,
    surfaceContainer = LightAurisPalette.elevatedSurface,
    surfaceContainerHigh = LightAurisPalette.secondarySurface,
    surfaceContainerHighest = LightAurisPalette.interactiveSurface,
    outline = LightAurisPalette.glassBorder,
    outlineVariant = LightAurisPalette.glassBorderSubtle
)

@Composable
fun AurisTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkAurisPalette else LightAurisPalette
    val colorScheme = if (darkTheme) NoirAuroraColorScheme else LightAuroraColorScheme
    CompositionLocalProvider(LocalAurisPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = Typography,
            shapes = AurisShapes,
            content = content
        )
    }
}

@Composable
fun ResonaTheme(
    darkTheme: Boolean = true,
    content: @Composable () -> Unit
) {
    AurisTheme(darkTheme = darkTheme, content = content)
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    AurisTheme(darkTheme = darkTheme, content = content)
}
