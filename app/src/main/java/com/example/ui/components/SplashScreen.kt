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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.AurisColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.AurisMaterialYou
import com.example.ui.theme.materialyou.SplashAlignment
import com.example.ui.theme.materialyou.SplashBackgroundMode
import com.example.ui.theme.materialyou.SplashLogoStyle
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.ensureContrastForeground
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
    if (AurisMaterialYou.isActive) {
        MaterialYouSplashScreen(
            onSplashFinished = onSplashFinished,
            modifier = modifier
        )
        return
    }

    val palette = AurisColors
    // 5-second choreographed cinematic splash (Obsidian Dark & Misty White invariant)
    val brushAlpha = remember { Animatable(0f) }
    val brushScale = remember { Animatable(0.85f) }
    val explosionProgress = remember { Animatable(0f) }
    val coalesceProgress = remember { Animatable(0f) }
    val wordmarkAlpha = remember { Animatable(0f) }

    val particles = remember(palette.isDark) {
        val list = mutableListOf<SparkleParticle>()
        val colors = if (palette.isDark) {
            listOf(
                Color(0xFF00D9F5),
                Color(0xFF287BFF),
                Color(0xFF873CFF),
                Color(0xFFE2E8F0),
                Color(0xFF38BDF8)
            )
        } else {
            listOf(
                Color(0xFF008CA8),
                Color(0xFF287BFF),
                Color(0xFF6D28D9),
                Color(0xFF0F172A),
                Color(0xFF0284C7)
            )
        }
        val rnd = Random(42)
        val wordPositions = listOf(-100f, -50f, 0f, 50f, 100f)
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
        launch { brushAlpha.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }
        launch { brushScale.animateTo(1.05f, tween(1200, easing = FastOutSlowInEasing)) }
        delay(1200)
        launch { explosionProgress.animateTo(1f, tween(1600, easing = FastOutSlowInEasing)) }
        delay(1600)
        launch { brushAlpha.animateTo(0.2f, tween(800, easing = LinearEasing)) }
        launch { coalesceProgress.animateTo(1f, tween(1400, easing = FastOutSlowInEasing)) }
        launch {
            delay(400)
            wordmarkAlpha.animateTo(1f, tween(1000, easing = FastOutSlowInEasing))
        }
        delay(2200)
        onSplashFinished()
    }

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
            .background(palette.pitchBlack)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onSplashFinished() }
            .testTag("auris_splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(380.dp)
                .scale(pulse)
                .alpha(if (palette.isDark) 0.16f else 0.22f)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            palette.electricCyan,
                            Color(0xFF287BFF),
                            Color(0xFF873CFF),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )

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
            modifier = Modifier
                .safeDrawingPadding()
                .padding(horizontal = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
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

            Text(
                text = "A U R I S",
                color = palette.textPrimary,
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

@Composable
private fun MaterialYouSplashScreen(
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val my = AurisMaterialYou
    val scheme = MaterialTheme.colorScheme
    val splash = my.config.splash

    val backdropColor = when (splash.backgroundMode) {
        SplashBackgroundMode.THEME_SURFACE -> scheme.background
        SplashBackgroundMode.DYNAMIC_ACCENT -> scheme.primaryContainer
        SplashBackgroundMode.SOLID_DARK -> Color(0xFF0B0E14)
        SplashBackgroundMode.SOLID_LIGHT -> Color(0xFFF7F9FC)
        SplashBackgroundMode.CUSTOM -> splash.customBackgroundArgb?.let { Color(it) } ?: scheme.background
    }

    val isLightBg = backdropColor.luminance() > 0.45f
    val wordmarkInk = ensureContrastForeground(
        background = backdropColor,
        preferredLight = Color(0xFFF4F7FC),
        preferredDark = Color(0xFF12161E)
    )

    val logoTint: Color? = when (splash.logoStyle) {
        SplashLogoStyle.ORIGINAL -> null
        SplashLogoStyle.MATERIAL_YOU -> scheme.primary
        SplashLogoStyle.MONOCHROME -> if (isLightBg) Color(0xFF141821) else Color(0xFFF5F7FA)
        SplashLogoStyle.CUSTOM_TINT -> splash.customLogoTintArgb?.let { Color(it) } ?: scheme.primary
    }

    val revealAlpha = remember { Animatable(if (splash.subtleMotionEnabled) 0f else 1f) }
    val revealScale = remember { Animatable(if (splash.subtleMotionEnabled) 0.90f else 1f) }

    LaunchedEffect(splash.fastLaunchEnabled, splash.subtleMotionEnabled) {
        if (splash.subtleMotionEnabled) {
            val animMs = if (splash.fastLaunchEnabled) 260 else 650
            launch { revealAlpha.animateTo(1f, tween(animMs, easing = FastOutSlowInEasing)) }
            launch { revealScale.animateTo(1f, tween(animMs + 60, easing = FastOutSlowInEasing)) }
        }
        delay(if (splash.fastLaunchEnabled) 420L else 1550L)
        onSplashFinished()
    }

    val boxAlignment = when (splash.alignment) {
        SplashAlignment.CENTER -> Alignment.Center
        SplashAlignment.UPPER_THIRD -> Alignment.TopCenter
        SplashAlignment.LOWER_THIRD -> Alignment.BottomCenter
    }

    val alignmentPadding = when (splash.alignment) {
        SplashAlignment.CENTER -> Modifier
        SplashAlignment.UPPER_THIRD -> Modifier.padding(top = 110.dp)
        SplashAlignment.LOWER_THIRD -> Modifier.padding(bottom = 110.dp)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(backdropColor)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onSplashFinished() }
            .testTag("auris_material_you_splash"),
        contentAlignment = boxAlignment
    ) {
        if (splash.backgroundMode == SplashBackgroundMode.THEME_SURFACE ||
            splash.backgroundMode == SplashBackgroundMode.DYNAMIC_ACCENT
        ) {
            Box(
                modifier = Modifier
                    .size(340.dp)
                    .alpha(0.24f)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                scheme.primary.copy(alpha = 0.42f),
                                scheme.tertiary.copy(alpha = 0.18f),
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            )
        }

        Column(
            modifier = Modifier
                .safeDrawingPadding()
                .then(alignmentPadding)
                .padding(horizontal = 24.dp)
                .alpha(revealAlpha.value)
                .scale(revealScale.value),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            val logoRes = if (splash.logoStyle == SplashLogoStyle.ORIGINAL) {
                R.drawable.auris_splash_logo
            } else {
                R.drawable.ic_launcher_monochrome
            }
            Image(
                painter = painterResource(id = logoRes),
                contentDescription = "Auris Master Audio",
                colorFilter = logoTint?.let { ColorFilter.tint(it) },
                modifier = Modifier.size(splash.logoSizeDp.coerceIn(110f, 240f).dp),
                contentScale = ContentScale.Fit
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "A U R I S",
                color = wordmarkInk,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS),
                letterSpacing = 7.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
