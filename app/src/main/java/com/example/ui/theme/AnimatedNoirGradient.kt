package com.example.ui.theme

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

@Composable
fun rememberAnimatedNoirBrush(): Brush {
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

    return remember(shift) {
        val startX = shift * 240f
        val startY = shift * 320f
        val endX = 1000f + (1f - shift) * 260f
        val endY = 1900f + (1f - shift) * 240f
        Brush.linearGradient(
            colors = listOf(
                NoirPitchBlack,                    // #050608
                Color(0xFF070E1A),                 // Deep charcoal with delicate cyan undertone
                NoirDarkBackground,                // #090B10
                Color(0xFF0D0A1C),                 // Deep obsidian with delicate violet undertone
                NoirPitchBlack                     // #050608
            ),
            start = Offset(startX, startY),
            end = Offset(endX, endY)
        )
    }
}
