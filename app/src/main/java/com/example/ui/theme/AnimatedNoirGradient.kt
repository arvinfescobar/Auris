package com.example.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import com.example.ui.theme.materialyou.CinencciMaterialYou

@Composable
fun rememberAnimatedNoirBrush(): Brush {
    if (CinencciMaterialYou.isActive) {
        val bg = MaterialTheme.colorScheme.background
        return remember(bg) { SolidColor(bg) }
    }
    val palette = CinencciColors
    val infiniteTransition = rememberInfiniteTransition(label = "noir_aurora_ambient_transition")
    val shift by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "noir_aurora_gradient_shift"
    )

    return remember(shift, palette.isDark) {
        val startX = shift * 240f
        val startY = shift * 320f
        val endX = 1000f + (1f - shift) * 260f
        val endY = 1900f + (1f - shift) * 240f
        if (palette.isDark) {
            Brush.linearGradient(
                colors = listOf(
                    palette.pitchBlack,
                    Color(0xFF101318),
                    palette.darkBackground,
                    Color(0xFF151820),
                    palette.pitchBlack
                ),
                start = Offset(startX, startY),
                end = Offset(endX, endY)
            )
        } else {
            Brush.linearGradient(
                colors = listOf(
                    palette.pitchBlack,
                    Color(0xFFF4F7FB),
                    palette.darkBackground,
                    Color(0xFFEDF2F8),
                    palette.pitchBlack
                ),
                start = Offset(startX, startY),
                end = Offset(endX, endY)
            )
        }
    }
}
