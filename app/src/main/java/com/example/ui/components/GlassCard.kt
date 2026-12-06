package com.example.ui.components

import androidx.compose.foundation.layout.BoxScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.AurisColors

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 16.dp,
    backgroundColor: Color = AurisColors.elevatedSurface,
    borderColor: Color = AurisColors.glassBorder,
    borderWidth: Dp = 1.dp,
    blurRadius: Dp = 14.dp,
    accentGlowColor: Color = AurisColors.electricCyan,
    backdropContent: (@Composable BoxScope.() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    GlassmorphicSurface(
        modifier = modifier,
        cornerRadius = cornerRadius,
        blurRadius = blurRadius,
        tintColor = backgroundColor,
        tintAlpha = if (backgroundColor.alpha < 0.99f) backgroundColor.alpha else 0.78f,
        accentGlowColor = accentGlowColor,
        borderColor = borderColor,
        borderWidth = borderWidth,
        backdropContent = backdropContent,
        content = content
    )
}
