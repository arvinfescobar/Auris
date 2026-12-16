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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CinencciColors
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.SplashAlignment
import com.example.ui.theme.materialyou.SplashBackgroundMode
import com.example.ui.theme.materialyou.SplashLogoStyle
import com.example.ui.theme.materialyou.TypographyRole
import com.example.ui.theme.materialyou.ensureContrastForeground
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun SplashScreen(
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (CinencciMaterialYou.isActive) {
        MaterialYouSplashScreen(
            onSplashFinished = onSplashFinished,
            modifier = modifier
        )
        return
    }

    val palette = CinencciColors
    val logoAlpha = remember { Animatable(0f) }
    val logoScale = remember { Animatable(0.88f) }
    val waveProgress = remember { Animatable(0f) }
    val wordmarkAlpha = remember { Animatable(0f) }
    val subtitleAlpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        launch { logoAlpha.animateTo(1f, tween(780, easing = FastOutSlowInEasing)) }
        launch { logoScale.animateTo(1f, tween(840, easing = FastOutSlowInEasing)) }
        launch { waveProgress.animateTo(1f, tween(1350, easing = FastOutSlowInEasing)) }
        delay(360)
        launch { wordmarkAlpha.animateTo(1f, tween(680, easing = FastOutSlowInEasing)) }
        delay(220)
        launch { subtitleAlpha.animateTo(0.78f, tween(620, easing = FastOutSlowInEasing)) }
        delay(1300)
        onSplashFinished()
    }

    val infiniteTransition = rememberInfiniteTransition(label = "cinencci_ambient")
    val ambientScale by infiniteTransition.animateFloat(
        initialValue = 0.92f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(2400, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "cinencci_ambient_scale"
    )

    val ringColor = if (palette.isDark) Color(0xFF00D9F5) else Color(0xFF0284C7)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.pitchBlack)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onSplashFinished() }
            .testTag("cinencci_splash_screen"),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(340.dp)
                .scale(ambientScale)
                .alpha(if (palette.isDark) 0.14f else 0.16f)
                .background(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            ringColor,
                            Color(0xFF38BDF8),
                            Color.Transparent
                        )
                    ),
                    shape = CircleShape
                )
        )

        Canvas(modifier = Modifier.size(320.dp)) {
            val wp = waveProgress.value
            if (wp > 0.02f) {
                val maxR = size.minDimension * 0.48f
                val r1 = maxR * (0.44f + 0.50f * wp)
                val a1 = ((1f - wp) * 0.45f).coerceIn(0f, 0.45f)
                drawCircle(
                    color = ringColor.copy(alpha = a1),
                    radius = r1,
                    style = Stroke(width = 1.8.dp.toPx())
                )
                val wp2 = ((wp - 0.18f) / 0.82f).coerceIn(0f, 1f)
                if (wp2 > 0f) {
                    val r2 = maxR * (0.44f + 0.56f * wp2)
                    val a2 = ((1f - wp2) * 0.28f).coerceIn(0f, 0.28f)
                    drawCircle(
                        color = palette.textPrimary.copy(alpha = a2),
                        radius = r2,
                        style = Stroke(width = 1.2.dp.toPx())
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
                    .size(188.dp)
                    .scale(logoScale.value)
                    .alpha(logoAlpha.value),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(
                        id = if (palette.isDark) {
                            R.drawable.ic_cinencci_splash_logo
                        } else {
                            R.drawable.ic_launcher_monochrome
                        }
                    ),
                    contentDescription = "Cinencci Master Audio",
                    colorFilter = if (palette.isDark) null else ColorFilter.tint(palette.textPrimary),
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            Text(
                text = "C I N E N C C I",
                color = palette.textPrimary,
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = PlusJakartaSans,
                letterSpacing = 7.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(wordmarkAlpha.value)
            )

            Spacer(modifier = Modifier.height(6.dp))

            Text(
                text = "CINENCCI SOUND",
                color = palette.textSecondary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                fontFamily = PlusJakartaSans,
                letterSpacing = 4.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.alpha(subtitleAlpha.value)
            )
        }
    }
}

@Composable
private fun MaterialYouSplashScreen(
    onSplashFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val my = CinencciMaterialYou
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
        SplashLogoStyle.ORIGINAL -> if (isLightBg) wordmarkInk else null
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
            .testTag("cinencci_material_you_splash"),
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
            val logoRes = if (splash.logoStyle == SplashLogoStyle.ORIGINAL && !isLightBg) {
                R.drawable.ic_cinencci_splash_logo
            } else {
                R.drawable.ic_launcher_monochrome
            }
            Image(
                painter = painterResource(id = logoRes),
                contentDescription = "Cinencci Master Audio",
                colorFilter = logoTint?.let { ColorFilter.tint(it) },
                modifier = Modifier.size(splash.logoSizeDp.coerceIn(110f, 240f).dp),
                contentScale = ContentScale.Fit
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "C I N E N C C I",
                color = wordmarkInk,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = my.fontFamilyFor(TypographyRole.HEADINGS),
                letterSpacing = 6.sp,
                textAlign = TextAlign.Center
            )
        }
    }
}
