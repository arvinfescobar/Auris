package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

val AurisShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val NoirAuroraColorScheme = darkColorScheme(
    primary = ElectricCyan,
    onPrimary = NoirPitchBlack,
    primaryContainer = NoirElevatedSurface,
    onPrimaryContainer = TextPrimary,
    secondary = AuroraBlue,
    onSecondary = TextPrimary,
    secondaryContainer = NoirSecondarySurface,
    onSecondaryContainer = TextSecondary,
    tertiary = ElectricViolet,
    onTertiary = TextPrimary,
    background = NoirPitchBlack,
    onBackground = TextPrimary,
    surface = NoirDarkBackground,
    onSurface = TextPrimary,
    surfaceVariant = NoirElevatedSurface,
    onSurfaceVariant = TextSecondary,
    surfaceContainer = NoirElevatedSurface,
    surfaceContainerHigh = NoirSecondarySurface,
    surfaceContainerHighest = NoirInteractiveSurface,
    outline = GlassBorder,
    outlineVariant = GlassBorderSubtle
)

@Composable
fun AurisTheme(
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = NoirAuroraColorScheme,
        typography = Typography,
        shapes = AurisShapes,
        content = content
    )
}

@Composable
fun ResonaTheme(
    content: @Composable () -> Unit
) {
    AurisTheme(content = content)
}

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = true,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    AurisTheme(content = content)
}
