package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NoirPitchBlack
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.TextPrimary
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

private data class SparkleParticle(
    val angleRad: Float,
    val maxRadius: Float,
    val targetWordOffsetX: Float,
    val targetWordOffsetY: Float,
    val size: Float,
    val color: Color
)

@Composable
fun SplashScreen(
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    // 5-second choreographed cinematic splash
    val brushAlpha = remember { Animatable(0f) }
    val brushScale = remember { Animatable(0.85f) }
    val explosionProgress = remember { Animatable(0f) }
    val coalesceProgress = remember { Animatable(0f) }
    val wordmarkAlpha = remember { Animatable(0f) }

    // Particle field
    val particles = remember {
        val list = mutableListOf<SparkleParticle>()
        val colors = listOf(
            Color(0xFF00D9F5), // Electric Cyan
            Color(0xFF287BFF), // Aurora Blue
            Color(0xFF873CFF), // Electric Violet
            Color(0xFFE2E8F0), // Platinum silver
            Color(0xFF38BDF8)
        )
        val rnd = Random(42)
        val wordPositions = listOf(-100f, -50f, 0f, 50f, 100f) // positions for A, U, R, I, S
        for (i in 0 until 90) {
            val angle = rnd.nextFloat() * 2f * Math.PI.toFloat()
            val maxR = 140f + rnd.nextFloat() * 160f
            val letterIdx = rnd.nextInt(5)
            val tx = wordPositions[letterIdx] + (rnd.nextFloat() - 0.5f) * 20f
            val ty = (rnd.nextFloat() - 0.5f) * 16f
            val sz = 2.5f + rnd.nextFloat() * 4.5f
            val col = colors[rnd.nextInt(colors.size)]
            list.add(SparkleParticle(angle, maxR, tx, ty, sz, col))
        }
        list
    }

    LaunchedEffect(Unit) {
        // 0.0s - 1.2s: Brush 'A' fades in and scales gently
        launch {
            brushAlpha.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
        }
        launch {
            brushScale.animateTo(1.05f, tween(1200, easing = FastOutSlowInEasing))
        }

        delay(1200)

        // 1.2s - 2.8s: Glitter particles scatter outward from 'A'
        launch {
            explosionProgress.animateTo(1f, tween(1600, easing = FastOutSlowInEasing))
        }

        delay(1600)

        // 2.8s - 4.2s: Particles coalesce into 'AURIS' wordmark, brush fades gracefully
        launch {
            brushAlpha.animateTo(0.2f, tween(800, easing = LinearEasing))
        }
        launch {
            coalesceProgress.animateTo(1f, tween(1400, easing = FastOutSlowInEasing))
        }
        launch {
            delay(400)
            wordmarkAlpha.animateTo(1f, tween(1000, easing = FastOutSlowInEasing))
        }

        delay(2200) // Reaches ~5.0 seconds total hold
        onSplashFinished()
    }

    // Ambient background subtle pulse
    val infiniteTransition = rememberInfiniteTransition(label = "aurora_ambient")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0.8f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(2200, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NoirPitchBlack)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onSplashFinished() } // Allow instantaneous skip on tap
            .testTag("auris_splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        // Ambient Aurora background aura
        Box(
            modifier = Modifier
                .size(380.dp)
                .scale(pulse)
                .alpha(0.16f)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ElectricCyan,
                            Color(0xFF287BFF),
                            Color(0xFF873CFF),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )

        // Canvas for the scatter & coalesce glittering particles
        Canvas(modifier = Modifier.size(360.dp)) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val exp = explosionProgress.value
            val coal = coalesceProgress.value

            particles.forEach { p ->
                val outwardRadius = p.maxRadius * exp
                val startX = center.x + outwardRadius * cos(p.angleRad)
                val startY = center.y + outwardRadius * sin(p.angleRad)

                val wordCenterX = center.x + p.targetWordOffsetX
                val wordCenterY = center.y + 110f + p.targetWordOffsetY

                // Interpolate from outward scatter to assembled word position
                val currentX = startX + (wordCenterX - startX) * coal
                val currentY = startY + (wordCenterY - startY) * coal

                val particleAlpha = if (exp > 0.05f) {
                    (1f - coal * 0.4f).coerceIn(0f, 1f)
                } else 0f

                if (particleAlpha > 0f) {
                    drawCircle(
                        color = p.color.copy(alpha = particleAlpha),
                        radius = p.size,
                        center = Offset(currentX, currentY)
                    )
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Showcased Auris Music Logo directly floating with no enclosing square (enlarged)
            Box(
                modifier = Modifier
                    .size(200.dp)
                    .scale(brushScale.value)
                    .alpha(brushAlpha.value),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.auris_splash_logo),
                    contentDescription = "Auris Master Audio",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }

            Spacer(modifier = Modifier.height(28.dp))

            // Coalesced Minimal Wordmark: 'A U R I S' (No progress bar, no tagline)
            Text(
                text = "A U R I S",
                color = TextPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 8.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(wordmarkAlpha.value)
            )
        }
    }
}
