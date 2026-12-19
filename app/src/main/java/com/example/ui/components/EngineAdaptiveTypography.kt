package com.example.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Adaptive typography and spacing metrics for the Engine interface.
 *
 * Responds to the device's system font scale ([LocalDensity.current.fontScale]):
 * - Small system fonts (< 0.95x): applies a compensatory boost so text stays comfortably legible.
 * - Normal system fonts (0.95x..1.15x): preserves compact studio hierarchy and density.
 * - Large system fonts (> 1.15x): gently damps base sp multipliers (keeping text noticeably
 *   larger than baseline while preventing panel blow-up, clipping, or overlap) and flips
 *   layout hints so narrow rows and chip grids stack cleanly.
 */
@Immutable
data class EngineTypeMetrics(
    val fontScale: Float,
    val isSmallFont: Boolean,
    val isLargeFont: Boolean,
    val useStackedRows: Boolean,
    val isCompactToggle: Boolean,
    val sectionTitleSize: TextUnit,
    val sectionTitleLineHeight: TextUnit,
    val cardTitleSize: TextUnit,
    val cardTitleLineHeight: TextUnit,
    val rowTitleSize: TextUnit,
    val rowTitleLineHeight: TextUnit,
    val bodySize: TextUnit,
    val bodyLineHeight: TextUnit,
    val metaSize: TextUnit,
    val metaLineHeight: TextUnit,
    val badgeSize: TextUnit,
    val badgeLineHeight: TextUnit,
    val actionLabelSize: TextUnit,
    val sectionSpacing: Dp,
    val cardPaddingHorizontal: Dp,
    val cardPaddingVertical: Dp,
    val rowVerticalPadding: Dp,
    val itemSpacing: Dp,
    val toggleScale: Float,
    val chipHorizontalPadding: Dp,
    val chipVerticalPadding: Dp,
    val minChipsPerRow: Int
)

fun computeEngineTypeMetrics(rawFontScale: Float): EngineTypeMetrics {
    val scale = rawFontScale.coerceIn(0.65f, 2.5f)
    val isSmall = scale < 0.95f
    val isLarge = scale > 1.15f
    val useStacked = scale >= 1.30f
    val isCompactToggle = scale >= 1.35f

    // Multiplier applied to base `sp` values *before* Android applies `fontScale`.
    // - For small scales (< 0.95): boost base sp so rendered px stays legible (>= ~0.95x baseline).
    // - For normal scales (0.95..1.15): neutral 1.0x.
    // - For large scales (> 1.15): gentle damping so effective rendered size still grows
    //   for accessibility without exploding panel bounds or clipping labels.
    val spCompensation = when {
        isSmall -> (1.0f / scale.coerceAtLeast(0.75f)).coerceIn(1.04f, 1.24f)
        scale <= 1.15f -> 1.0f
        else -> {
            // Smooth sub-linear damping: e.g. 1.3 -> ~0.94, 1.6 -> ~0.86, 2.0 -> ~0.78
            // Effective rendered size = sp * scale * spCompensation (still strictly increasing!)
            val excess = scale - 1.15f
            (1.0f / (1.0f + excess * 0.34f)).coerceIn(0.72f, 0.98f)
        }
    }

    fun adaptiveSp(base: Float): TextUnit = (base * spCompensation).sp

    val sectionSpacing = when {
        isSmall -> 18.dp
        useStacked -> 16.dp
        isLarge -> 18.dp
        else -> 22.dp
    }

    val cardPadH = when {
        scale >= 1.6f -> 12.dp
        isLarge -> 14.dp
        else -> 16.dp
    }

    val cardPadV = when {
        scale >= 1.6f -> 12.dp
        isLarge -> 13.dp
        else -> 14.dp
    }

    val rowPadV = when {
        scale >= 1.6f -> 10.dp
        isLarge -> 9.dp
        else -> 8.dp
    }

    val itemGap = when {
        scale >= 1.6f -> 6.dp
        isLarge -> 7.dp
        else -> 8.dp
    }

    val toggleScale = when {
        scale >= 1.7f -> 0.84f
        scale >= 1.35f -> 0.90f
        isSmall -> 0.96f
        else -> 1.0f
    }

    return EngineTypeMetrics(
        fontScale = scale,
        isSmallFont = isSmall,
        isLargeFont = isLarge,
        useStackedRows = useStacked,
        isCompactToggle = isCompactToggle,
        sectionTitleSize = adaptiveSp(11.0f),
        sectionTitleLineHeight = adaptiveSp(14.5f),
        cardTitleSize = adaptiveSp(14.5f),
        cardTitleLineHeight = adaptiveSp(19.0f),
        rowTitleSize = adaptiveSp(13.5f),
        rowTitleLineHeight = adaptiveSp(17.5f),
        bodySize = adaptiveSp(12.0f),
        bodyLineHeight = adaptiveSp(16.0f),
        metaSize = adaptiveSp(11.0f),
        metaLineHeight = adaptiveSp(14.5f),
        badgeSize = adaptiveSp(9.5f),
        badgeLineHeight = adaptiveSp(12.0f),
        actionLabelSize = adaptiveSp(11.5f),
        sectionSpacing = sectionSpacing,
        cardPaddingHorizontal = cardPadH,
        cardPaddingVertical = cardPadV,
        rowVerticalPadding = rowPadV,
        itemSpacing = itemGap,
        toggleScale = toggleScale,
        chipHorizontalPadding = if (scale >= 1.5f) 10.dp else 12.dp,
        chipVerticalPadding = if (scale >= 1.5f) 6.dp else 7.dp,
        minChipsPerRow = if (scale >= 1.45f) 1 else 2
    )
}

@Composable
fun rememberEngineTypeMetrics(): EngineTypeMetrics {
    val fontScale = LocalDensity.current.fontScale
    return remember(fontScale) { computeEngineTypeMetrics(fontScale) }
}
