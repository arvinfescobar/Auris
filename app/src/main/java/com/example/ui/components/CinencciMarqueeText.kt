package com.example.ui.components

import androidx.compose.foundation.MarqueeAnimationMode
import androidx.compose.foundation.MarqueeSpacing
import androidx.compose.foundation.basicMarquee
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import com.example.ui.theme.PlusJakartaSans
import com.example.ui.theme.materialyou.CinencciMaterialYou
import com.example.ui.theme.materialyou.TypographyRole

object CinencciMarqueeDefaults {
    const val INITIAL_DELAY_MS: Int = 1500
    const val REPEAT_DELAY_MS: Int = 1800
    val VELOCITY: Dp = 32.dp
    val GAP: Dp = 32.dp
}

/**
 * Shared intelligent marquee text component used across Cinencci surfaces.
 *
 * - Remains completely stationary when the text fits cleanly inside its available width.
 * - Scrolls smoothly horizontally only when content overflows, pausing before starting
 *   and pausing cleanly between loops so titles remain legible without wrapping or colliding
 *   with adjacent artwork, durations, playback controls, or overflow menus.
 */
@Composable
fun CinencciMarqueeText(
    text: String,
    color: Color,
    fontSize: TextUnit,
    modifier: Modifier = Modifier,
    fontWeight: FontWeight = FontWeight.Normal,
    fontFamily: FontFamily = PlusJakartaSans,
    typographyRole: TypographyRole? = null,
    textAlign: TextAlign = TextAlign.Start,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    initialDelayMillis: Int = CinencciMarqueeDefaults.INITIAL_DELAY_MS,
    repeatDelayMillis: Int = CinencciMarqueeDefaults.REPEAT_DELAY_MS,
    velocity: Dp = CinencciMarqueeDefaults.VELOCITY
) {
    val my = CinencciMaterialYou
    val resolvedRole = typographyRole ?: TypographyRole.TRACK_TITLES
    val resolvedFontFamily = if (my.isActive) my.fontFamilyFor(resolvedRole) else fontFamily
    val resolvedSize = if (my.isActive && typographyRole != null) {
        val spec = my.config.typography.specFor(resolvedRole)
        fontSize * spec.sizeMultiplier
    } else {
        fontSize
    }
    Text(
        text = text,
        color = color,
        fontSize = resolvedSize,
        fontWeight = fontWeight,
        fontFamily = resolvedFontFamily,
        textAlign = textAlign,
        letterSpacing = letterSpacing,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        modifier = modifier.basicMarquee(
            iterations = Int.MAX_VALUE,
            animationMode = MarqueeAnimationMode.Immediately,
            repeatDelayMillis = repeatDelayMillis,
            initialDelayMillis = initialDelayMillis,
            spacing = MarqueeSpacing(CinencciMarqueeDefaults.GAP),
            velocity = velocity
        )
    )
}
