package com.example.ui.theme.materialyou

import android.os.Build
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.theme.CinencciPalette
import com.example.ui.theme.PlusJakartaSans
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

@Immutable
data class CuratedMaterialPresetSeed(
    val id: String,
    val name: String,
    val primaryHex: Long,
    val secondaryHex: Long,
    val tertiaryHex: Long,
    val neutralTintHex: Long
)

val CuratedMaterialPresets: List<CuratedMaterialPresetSeed> = listOf(
    CuratedMaterialPresetSeed(
        id = "cinencci_sapphire",
        name = "Studio Sapphire",
        primaryHex = 0xFF3E6BA8L,
        secondaryHex = 0xFF566882L,
        tertiaryHex = 0xFF7B5A8FL,
        neutralTintHex = 0xFF141B24L
    ),
    CuratedMaterialPresetSeed(
        id = "botanical_sage",
        name = "Botanical Sage",
        primaryHex = 0xFF386A50L,
        secondaryHex = 0xFF526356L,
        tertiaryHex = 0xFF3A656EL,
        neutralTintHex = 0xFF141B17L
    ),
    CuratedMaterialPresetSeed(
        id = "terracotta_warmth",
        name = "Warm Terracotta",
        primaryHex = 0xFF9C472FL,
        secondaryHex = 0xFF77574DL,
        tertiaryHex = 0xFF715C2EL,
        neutralTintHex = 0xFF1E1715L
    ),
    CuratedMaterialPresetSeed(
        id = "violet_studio",
        name = "Violet Dusk",
        primaryHex = 0xFF6B539CL,
        secondaryHex = 0xFF635B74L,
        tertiaryHex = 0xFF82506BL,
        neutralTintHex = 0xFF191621L
    ),
    CuratedMaterialPresetSeed(
        id = "amber_brass",
        name = "Brass & Honey",
        primaryHex = 0xFF825B12L,
        secondaryHex = 0xFF6B5E42L,
        tertiaryHex = 0xFF4A6547L,
        neutralTintHex = 0xFF1B1812L
    ),
    CuratedMaterialPresetSeed(
        id = "nordic_fjord",
        name = "Nordic Fjord",
        primaryHex = 0xFF1D6A78L,
        secondaryHex = 0xFF4A6268L,
        tertiaryHex = 0xFF565D82L,
        neutralTintHex = 0xFF121A1CL
    ),
    CuratedMaterialPresetSeed(
        id = "crimson_velvet",
        name = "Velvet Rose",
        primaryHex = 0xFF9E3A53L,
        secondaryHex = 0xFF75565DL,
        tertiaryHex = 0xFF7A5934L,
        neutralTintHex = 0xFF1E1517L
    ),
    CuratedMaterialPresetSeed(
        id = "monochrome_ink",
        name = "Editorial Ink",
        primaryHex = 0xFF494D54L,
        secondaryHex = 0xFF5F636AL,
        tertiaryHex = 0xFF6B7280L,
        neutralTintHex = 0xFF17181BL
    )
)

@Immutable
data class MaterialYouRuntime(
    val isActive: Boolean = false,
    val isDark: Boolean = true,
    val isDynamicColorAvailable: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
    val isDynamicColorApplied: Boolean = false,
    val config: MaterialYouConfig = MaterialYouConfig(),
    val colorScheme: ColorScheme = darkColorScheme(),
    val typography: Typography = Typography(),
    val headingsFontFamily: FontFamily = PlusJakartaSans,
    val trackTitleFontFamily: FontFamily = PlusJakartaSans,
    val artistFontFamily: FontFamily = PlusJakartaSans,
    val albumFontFamily: FontFamily = PlusJakartaSans,
    val metadataFontFamily: FontFamily = PlusJakartaSans,
    val controlsFontFamily: FontFamily = PlusJakartaSans
) {
    fun fontFamilyFor(role: TypographyRole): FontFamily {
        if (!isActive) return PlusJakartaSans
        return when (role) {
            TypographyRole.HEADINGS -> headingsFontFamily
            TypographyRole.TRACK_TITLES -> trackTitleFontFamily
            TypographyRole.ARTIST_NAMES -> artistFontFamily
            TypographyRole.ALBUM_NAMES -> albumFontFamily
            TypographyRole.METADATA -> metadataFontFamily
            TypographyRole.CONTROLS -> controlsFontFamily
        }
    }

    fun roleStyle(
        role: TypographyRole,
        baseSizeSp: Float,
        baseWeight: FontWeight = FontWeight.Normal,
        baseLetterSpacingSp: Float? = null
    ): TextStyle {
        if (!isActive) {
            return TextStyle(
                fontFamily = PlusJakartaSans,
                fontSize = baseSizeSp.sp,
                fontWeight = baseWeight,
                letterSpacing = baseLetterSpacingSp?.sp ?: TextUnit.Unspecified
            )
        }
        val spec = config.typography.specFor(role)
        val scaledSize = (baseSizeSp * spec.sizeMultiplier).coerceIn(8f, 44f)
        val resolvedLetterSpacing = ((baseLetterSpacingSp ?: 0f) + spec.letterSpacingSp).sp
        return TextStyle(
            fontFamily = fontFamilyFor(role),
            fontSize = scaledSize.sp,
            lineHeight = (scaledSize * spec.lineHeightMultiplier).sp,
            letterSpacing = resolvedLetterSpacing,
            fontWeight = weightFromAxis(spec.weight)
        )
    }

    fun libraryAxisSpecFor(role: LibraryTypographyRole): TypographyAxisSpec {
        config.library.typographySpecs[role]?.let { return it }
        return when (role) {
            LibraryTypographyRole.SCREEN_HEADER -> config.typography.specFor(TypographyRole.HEADINGS).copy(sizeMultiplier = 1.08f)
            LibraryTypographyRole.SECTION_TITLES -> config.typography.specFor(TypographyRole.HEADINGS)
            LibraryTypographyRole.ALBUM_TITLES -> config.typography.specFor(TypographyRole.ALBUM_NAMES)
            LibraryTypographyRole.ARTIST_NAMES -> config.typography.specFor(TypographyRole.ARTIST_NAMES)
            LibraryTypographyRole.TRACK_TITLES -> config.typography.specFor(TypographyRole.TRACK_TITLES)
            LibraryTypographyRole.SECONDARY_METADATA -> config.typography.specFor(TypographyRole.METADATA)
            LibraryTypographyRole.BADGES_TAGS -> config.typography.specFor(TypographyRole.METADATA).copy(weight = 650f, roundness = 60f)
            LibraryTypographyRole.NAV_LABELS -> config.typography.specFor(TypographyRole.CONTROLS)
        }
    }

    fun libraryFontFamilyFor(role: LibraryTypographyRole): FontFamily {
        if (!isActive) return PlusJakartaSans
        return VariableFontCache.getOrBuild(libraryAxisSpecFor(role))
    }

    fun libraryRoleStyle(
        role: LibraryTypographyRole,
        baseSizeSp: Float,
        baseLetterSpacingSp: Float? = null
    ): TextStyle {
        if (!isActive) {
            return TextStyle(
                fontFamily = PlusJakartaSans,
                fontSize = baseSizeSp.sp,
                letterSpacing = baseLetterSpacingSp?.sp ?: TextUnit.Unspecified
            )
        }
        val spec = libraryAxisSpecFor(role)
        val scaledSize = (baseSizeSp * spec.sizeMultiplier).coerceIn(8f, 44f)
        return TextStyle(
            fontFamily = VariableFontCache.getOrBuild(spec),
            fontSize = scaledSize.sp,
            lineHeight = (scaledSize * spec.lineHeightMultiplier).sp,
            letterSpacing = ((baseLetterSpacingSp ?: 0f) + spec.letterSpacingSp).sp,
            fontWeight = weightFromAxis(spec.weight)
        )
    }

    fun artworkShape(surface: ArtworkSurface): Shape {
        val style = config.artwork.forSurface(surface)
        return when (style.shape) {
            ArtworkShape.SQUARE -> RoundedCornerShape(0.dp)
            ArtworkShape.ROUNDED_SQUARE -> RoundedCornerShape(style.cornerRadiusDp.coerceIn(0f, 36f).dp)
            ArtworkShape.CIRCLE -> CircleShape
        }
    }

    fun artworkRadiusDp(surface: ArtworkSurface): Dp {
        val style = config.artwork.forSurface(surface)
        return when (style.shape) {
            ArtworkShape.SQUARE -> 0.dp
            ArtworkShape.ROUNDED_SQUARE -> style.cornerRadiusDp.coerceIn(0f, 36f).dp
            ArtworkShape.CIRCLE -> 999.dp
        }
    }
}

val LocalMaterialYouRuntime = staticCompositionLocalOf { MaterialYouRuntime(isActive = false) }

val CinencciMaterialYou: MaterialYouRuntime
    @Composable
    @ReadOnlyComposable
    get() = LocalMaterialYouRuntime.current

private object VariableFontCache {
    private val map = ConcurrentHashMap<String, FontFamily>()

    @OptIn(ExperimentalTextApi::class)
    fun getOrBuild(spec: TypographyAxisSpec): FontFamily {
        val w = spec.weight.coerceIn(100f, 1000f)
        val wdth = spec.width.coerceIn(25f, 150f)
        val slnt = spec.slant.coerceIn(-10f, 0f)
        val opsz = spec.opticalSize.coerceIn(8f, 144f)
        val grad = spec.grade.coerceIn(-50f, 150f)
        val rond = spec.roundness.coerceIn(0f, 100f)
        val key = "%.0f|%.0f|%.1f|%.0f|%.0f|%.0f".format(w, wdth, slnt, opsz, grad, rond)
        return map.getOrPut(key) {
            try {
                val variation = FontVariation.Settings(
                    FontVariation.weight(w.toInt().coerceIn(1, 1000)),
                    FontVariation.width(wdth),
                    FontVariation.slant(slnt),
                    FontVariation.opticalSizing(opsz.sp),
                    FontVariation.Setting("GRAD", grad),
                    FontVariation.Setting("ROND", rond)
                )
                FontFamily(
                    Font(
                        resId = R.font.google_sans_flex,
                        weight = weightFromAxis(w),
                        variationSettings = variation
                    )
                )
            } catch (_: Throwable) {
                FontFamily(Font(R.font.google_sans_flex, weightFromAxis(w)))
            }
        }
    }
}

internal fun weightFromAxis(weightAxis: Float): FontWeight {
    val clamped = weightAxis.coerceIn(100f, 1000f).toInt()
    return FontWeight(clamped)
}

/**
 * Ensures legible foreground ink contrast (>= 4.5:1 WCAG AA or optimal contrast) on arbitrary tonal/custom fills.
 */
fun ensureContrastForeground(
    background: Color,
    preferredLight: Color = Color(0xFFFDFEFF),
    preferredDark: Color = Color(0xFF0E1116)
): Color {
    val bgLum = background.luminance()
    val lightRatio = (preferredLight.luminance() + 0.05f) / (bgLum + 0.05f)
    val darkRatio = (bgLum + 0.05f) / (preferredDark.luminance() + 0.05f)
    return if (lightRatio >= darkRatio) preferredLight else preferredDark
}

fun resolveMaterialYouIsDark(
    colorConfig: MaterialYouColorConfig,
    systemDark: Boolean
): Boolean = when (colorConfig.schemeMode) {
    MaterialYouSchemeMode.FOLLOW_SYSTEM -> systemDark
    MaterialYouSchemeMode.LIGHT -> false
    MaterialYouSchemeMode.DARK -> true
    MaterialYouSchemeMode.CUSTOM_LIGHT -> false
    MaterialYouSchemeMode.CUSTOM_DARK -> true
}

fun buildMaterialYouColorScheme(
    colorConfig: MaterialYouColorConfig,
    systemDark: Boolean,
    dynamicSchemeProvider: ((dark: Boolean) -> ColorScheme?)? = null
): Pair<ColorScheme, Boolean> {
    val isDark = resolveMaterialYouIsDark(colorConfig, systemDark)
    val isCustomScheme = colorConfig.schemeMode == MaterialYouSchemeMode.CUSTOM_LIGHT ||
        colorConfig.schemeMode == MaterialYouSchemeMode.CUSTOM_DARK

    if (colorConfig.sourceMode == MaterialYouColorSource.DYNAMIC_WALLPAPER &&
        !isCustomScheme &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    ) {
        val dynamic = dynamicSchemeProvider?.invoke(isDark)
        if (dynamic != null) {
            val tuned = applyTonalIntensity(dynamic, colorConfig.tonalIntensity, isDark)
            return tuned to true
        }
    }

    if (colorConfig.sourceMode == MaterialYouColorSource.CUSTOM_PALETTE || isCustomScheme) {
        return buildCustomScheme(colorConfig, isDark) to false
    }

    // Curated tonal palette (used cleanly on Android 8-11 OR when Curated Preset is chosen)
    val resolvedSeedId = if (colorConfig.presetSeedId == "auris_sapphire") "cinencci_sapphire" else colorConfig.presetSeedId
    val seed = CuratedMaterialPresets.firstOrNull { it.id == resolvedSeedId }
        ?: CuratedMaterialPresets.first()
    val seededScheme = buildSeededScheme(seed, isDark)
    return applyTonalIntensity(seededScheme, colorConfig.tonalIntensity, isDark) to false
}

private fun applyTonalIntensity(
    scheme: ColorScheme,
    intensity: Float,
    isDark: Boolean
): ColorScheme {
    val t = (intensity - 1f).coerceIn(-0.5f, 0.5f)
    if (abs(t) < 0.02f) return scheme
    val neutralTarget = if (isDark) Color(0xFF141518) else Color(0xFFF6F6F9)
    val factor = if (t < 0f) abs(t) * 0.55f else 0f
    return if (t < 0f) {
        scheme.copy(
            primary = lerp(scheme.primary, neutralTarget, factor),
            primaryContainer = lerp(scheme.primaryContainer, neutralTarget, factor),
            secondaryContainer = lerp(scheme.secondaryContainer, neutralTarget, factor),
            tertiary = lerp(scheme.tertiary, neutralTarget, factor)
        )
    } else {
        val boost = t * 0.35f
        val richBg = lerp(scheme.surfaceContainer, scheme.primary, boost * 0.25f)
        scheme.copy(
            surfaceContainer = richBg,
            surfaceContainerHigh = lerp(scheme.surfaceContainerHigh, scheme.primary, boost * 0.22f),
            primaryContainer = lerp(scheme.primaryContainer, scheme.primary, boost * 0.30f)
        )
    }
}

private fun buildSeededScheme(seed: CuratedMaterialPresetSeed, isDark: Boolean): ColorScheme {
    val rawPrimary = Color(seed.primaryHex)
    val rawSecondary = Color(seed.secondaryHex)
    val rawTertiary = Color(seed.tertiaryHex)
    val tint = Color(seed.neutralTintHex)

    return if (isDark) {
        val primary = lerp(rawPrimary, Color(0xFFD6E4FF), 0.58f)
        val onPrimary = ensureContrastForeground(primary)
        val primaryContainer = lerp(rawPrimary, Color(0xFF0A0D12), 0.42f)
        val secondary = lerp(rawSecondary, Color(0xFFD0DCEB), 0.52f)
        val secondaryContainer = lerp(rawSecondary, Color(0xFF101318), 0.56f)
        val tertiary = lerp(rawTertiary, Color(0xFFE7D3F5), 0.56f)
        val tertiaryContainer = lerp(rawTertiary, Color(0xFF14101A), 0.52f)
        val background = lerp(Color(0xFF0F1115), tint, 0.45f)
        val surface = lerp(Color(0xFF12151B), tint, 0.45f)
        val surfaceContainerLow = lerp(Color(0xFF181C23), tint, 0.42f)
        val surfaceContainer = lerp(Color(0xFF1E232B), tint, 0.40f)
        val surfaceContainerHigh = lerp(Color(0xFF262C36), tint, 0.38f)
        val surfaceContainerHighest = lerp(Color(0xFF2F3643), tint, 0.36f)
        val surfaceVariant = lerp(surfaceContainerHigh, rawSecondary, 0.16f)
        darkColorScheme(
            primary = primary,
            onPrimary = onPrimary,
            primaryContainer = primaryContainer,
            onPrimaryContainer = ensureContrastForeground(primaryContainer),
            secondary = secondary,
            onSecondary = ensureContrastForeground(secondary),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = ensureContrastForeground(secondaryContainer),
            tertiary = tertiary,
            onTertiary = ensureContrastForeground(tertiary),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = ensureContrastForeground(tertiaryContainer),
            background = background,
            onBackground = Color(0xFFEAECEF),
            surface = surface,
            onSurface = Color(0xFFEAECEF),
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = Color(0xFFC4C9D3),
            surfaceContainerLowest = background,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            outline = Color(0xFF8C939E),
            outlineVariant = Color(0xFF424852),
            error = Color(0xFFF2B8B5),
            onError = Color(0xFF601410)
        )
    } else {
        val primary = lerp(rawPrimary, Color(0xFF0A0D12), 0.12f)
        val primaryContainer = lerp(rawPrimary, Color(0xFFF8FAFF), 0.78f)
        val secondary = lerp(rawSecondary, Color(0xFF101318), 0.10f)
        val secondaryContainer = lerp(rawSecondary, Color(0xFFF4F7FC), 0.78f)
        val tertiary = lerp(rawTertiary, Color(0xFF16101B), 0.10f)
        val tertiaryContainer = lerp(rawTertiary, Color(0xFFFAF5FF), 0.78f)
        val background = lerp(Color(0xFFFBFBFD), rawPrimary, 0.03f)
        val surface = lerp(Color(0xFFF9FBFD), rawPrimary, 0.04f)
        val surfaceContainerLow = lerp(Color(0xFFF2F5F9), rawPrimary, 0.06f)
        val surfaceContainer = lerp(Color(0xFFECF0F6), rawPrimary, 0.08f)
        val surfaceContainerHigh = lerp(Color(0xFFE4E9F1), rawPrimary, 0.10f)
        val surfaceContainerHighest = lerp(Color(0xFFDCE2EC), rawPrimary, 0.12f)
        val surfaceVariant = lerp(surfaceContainerHigh, rawSecondary, 0.10f)
        lightColorScheme(
            primary = primary,
            onPrimary = ensureContrastForeground(primary),
            primaryContainer = primaryContainer,
            onPrimaryContainer = ensureContrastForeground(primaryContainer),
            secondary = secondary,
            onSecondary = ensureContrastForeground(secondary),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = ensureContrastForeground(secondaryContainer),
            tertiary = tertiary,
            onTertiary = ensureContrastForeground(tertiary),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = ensureContrastForeground(tertiaryContainer),
            background = background,
            onBackground = Color(0xFF191C20),
            surface = surface,
            onSurface = Color(0xFF191C20),
            surfaceVariant = surfaceVariant,
            onSurfaceVariant = Color(0xFF434852),
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = surfaceContainerLow,
            surfaceContainer = surfaceContainer,
            surfaceContainerHigh = surfaceContainerHigh,
            surfaceContainerHighest = surfaceContainerHighest,
            outline = Color(0xFF737882),
            outlineVariant = Color(0xFFC4C8D0),
            error = Color(0xFFB3261E),
            onError = Color.White
        )
    }
}

private fun buildCustomScheme(cfg: MaterialYouColorConfig, isDark: Boolean): ColorScheme {
    val rawPrimary = Color(cfg.customPrimaryArgb)
    val rawSecondary = Color(cfg.customSecondaryArgb)
    val rawTertiary = Color(cfg.customTertiaryArgb)
    val rawBg = Color(cfg.customBackgroundArgb)
    val rawSurface = Color(cfg.customSurfaceArgb)
    val rawSurfaceVar = Color(cfg.customSurfaceVariantArgb)
    val rawOutline = Color(cfg.customOutlineArgb)
    val rawError = Color(cfg.customErrorArgb)

    // Calibrate background/surface to match chosen Light or Dark polarity cleanly while keeping hues
    val bg = if (isDark && rawBg.luminance() > 0.35f) lerp(rawBg, Color(0xFF0C0F14), 0.84f)
    else if (!isDark && rawBg.luminance() < 0.45f) lerp(rawBg, Color(0xFFF7F8FC), 0.88f)
    else rawBg

    val surf = if (isDark && rawSurface.luminance() > 0.38f) lerp(rawSurface, Color(0xFF141922), 0.80f)
    else if (!isDark && rawSurface.luminance() < 0.45f) lerp(rawSurface, Color(0xFFFFFFFF), 0.85f)
    else rawSurface

    val surfVar = if (isDark && rawSurfaceVar.luminance() > 0.42f) lerp(rawSurfaceVar, Color(0xFF202734), 0.76f)
    else if (!isDark && rawSurfaceVar.luminance() < 0.45f) lerp(rawSurfaceVar, Color(0xFFE6EBF3), 0.80f)
    else rawSurfaceVar

    val container = lerp(surf, surfVar, 0.45f)
    val containerHigh = lerp(surfVar, rawPrimary, 0.08f)
    val primaryContainer = lerp(surfVar, rawPrimary, if (isDark) 0.42f else 0.25f)
    val secondaryContainer = lerp(surfVar, rawSecondary, if (isDark) 0.36f else 0.22f)
    val tertiaryContainer = lerp(surfVar, rawTertiary, if (isDark) 0.36f else 0.22f)

    val onBg = ensureContrastForeground(bg)
    val onSurf = ensureContrastForeground(surf)
    val onSurfVar = ensureContrastForeground(
        surfVar,
        preferredLight = Color(0xFFD5DCE6),
        preferredDark = Color(0xFF3E4654)
    )

    return if (isDark) {
        darkColorScheme(
            primary = if (rawPrimary.luminance() < 0.12f) lerp(rawPrimary, Color.White, 0.55f) else rawPrimary,
            onPrimary = ensureContrastForeground(rawPrimary),
            primaryContainer = primaryContainer,
            onPrimaryContainer = ensureContrastForeground(primaryContainer),
            secondary = if (rawSecondary.luminance() < 0.12f) lerp(rawSecondary, Color.White, 0.50f) else rawSecondary,
            onSecondary = ensureContrastForeground(rawSecondary),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = ensureContrastForeground(secondaryContainer),
            tertiary = if (rawTertiary.luminance() < 0.12f) lerp(rawTertiary, Color.White, 0.50f) else rawTertiary,
            onTertiary = ensureContrastForeground(rawTertiary),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = ensureContrastForeground(tertiaryContainer),
            background = bg,
            onBackground = onBg,
            surface = surf,
            onSurface = onSurf,
            surfaceVariant = surfVar,
            onSurfaceVariant = onSurfVar,
            surfaceContainerLowest = lerp(bg, Color.Black, 0.25f),
            surfaceContainerLow = lerp(bg, surf, 0.6f),
            surfaceContainer = container,
            surfaceContainerHigh = containerHigh,
            surfaceContainerHighest = lerp(containerHigh, rawPrimary, 0.12f),
            outline = rawOutline,
            outlineVariant = rawOutline.copy(alpha = 0.45f),
            error = rawError,
            onError = ensureContrastForeground(rawError)
        )
    } else {
        lightColorScheme(
            primary = if (rawPrimary.luminance() > 0.72f) lerp(rawPrimary, Color(0xFF101824), 0.45f) else rawPrimary,
            onPrimary = ensureContrastForeground(rawPrimary),
            primaryContainer = primaryContainer,
            onPrimaryContainer = ensureContrastForeground(primaryContainer),
            secondary = rawSecondary,
            onSecondary = ensureContrastForeground(rawSecondary),
            secondaryContainer = secondaryContainer,
            onSecondaryContainer = ensureContrastForeground(secondaryContainer),
            tertiary = rawTertiary,
            onTertiary = ensureContrastForeground(rawTertiary),
            tertiaryContainer = tertiaryContainer,
            onTertiaryContainer = ensureContrastForeground(tertiaryContainer),
            background = bg,
            onBackground = onBg,
            surface = surf,
            onSurface = onSurf,
            surfaceVariant = surfVar,
            onSurfaceVariant = onSurfVar,
            surfaceContainerLowest = Color.White,
            surfaceContainerLow = lerp(surf, container, 0.4f),
            surfaceContainer = container,
            surfaceContainerHigh = containerHigh,
            surfaceContainerHighest = lerp(containerHigh, Color(0xFFCBD5E1), 0.35f),
            outline = rawOutline,
            outlineVariant = rawOutline.copy(alpha = 0.38f),
            error = rawError,
            onError = ensureContrastForeground(rawError)
        )
    }
}

fun ColorScheme.toHarmonizedCinencciPalette(
    isDark: Boolean,
    customAccentArgb: Long? = null
): CinencciPalette {
    val accent = customAccentArgb?.let { Color(it) }?.takeIf {
        val ratio = abs(it.luminance() - background.luminance())
        ratio > 0.18f
    } ?: primary
    return CinencciPalette(
        isDark = isDark,
        pitchBlack = background,
        darkBackground = surface,
        elevatedSurface = surfaceContainerHigh,
        secondarySurface = surfaceContainer,
        interactiveSurface = surfaceContainerHighest,
        textPrimary = onSurface,
        textSecondary = onSurfaceVariant,
        textTertiary = onSurfaceVariant.copy(alpha = 0.72f),
        textDisabled = onSurfaceVariant.copy(alpha = 0.42f),
        electricCyan = accent,
        accentOnPrimary = ensureContrastForeground(accent),
        bitPerfectEmerald = tertiary,
        tubeAmber = secondary,
        errorRed = error,
        glassBorder = outlineVariant.copy(alpha = if (isDark) 0.55f else 0.70f),
        glassBorderSubtle = outlineVariant.copy(alpha = 0.32f),
        subtleDivider = outlineVariant.copy(alpha = 0.28f),
        glassSheen = if (isDark) primary.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.45f)
    )
}

fun buildMaterialYouTypography(config: MaterialYouTypographyConfig): Typography {
    val hSpec = config.specFor(TypographyRole.HEADINGS)
    val tSpec = config.specFor(TypographyRole.TRACK_TITLES)
    val aSpec = config.specFor(TypographyRole.ARTIST_NAMES)
    val mSpec = config.specFor(TypographyRole.METADATA)
    val cSpec = config.specFor(TypographyRole.CONTROLS)

    val hFont = VariableFontCache.getOrBuild(hSpec)
    val tFont = VariableFontCache.getOrBuild(tSpec)
    val aFont = VariableFontCache.getOrBuild(aSpec)
    val mFont = VariableFontCache.getOrBuild(mSpec)
    val cFont = VariableFontCache.getOrBuild(cSpec)

    return Typography(
        headlineLarge = TextStyle(
            fontFamily = hFont,
            fontWeight = weightFromAxis(hSpec.weight),
            fontSize = (28f * hSpec.sizeMultiplier).coerceIn(18f, 40f).sp,
            lineHeight = (28f * hSpec.sizeMultiplier * hSpec.lineHeightMultiplier).sp,
            letterSpacing = ((-0.5f) + hSpec.letterSpacingSp).sp
        ),
        headlineMedium = TextStyle(
            fontFamily = hFont,
            fontWeight = weightFromAxis(hSpec.weight),
            fontSize = (22f * hSpec.sizeMultiplier).coerceIn(16f, 34f).sp,
            lineHeight = (22f * hSpec.sizeMultiplier * hSpec.lineHeightMultiplier).sp,
            letterSpacing = ((-0.25f) + hSpec.letterSpacingSp).sp
        ),
        titleLarge = TextStyle(
            fontFamily = tFont,
            fontWeight = weightFromAxis(tSpec.weight),
            fontSize = (18f * tSpec.sizeMultiplier).coerceIn(13f, 28f).sp,
            lineHeight = (18f * tSpec.sizeMultiplier * tSpec.lineHeightMultiplier).sp,
            letterSpacing = tSpec.letterSpacingSp.sp
        ),
        titleMedium = TextStyle(
            fontFamily = tFont,
            fontWeight = weightFromAxis(tSpec.weight),
            fontSize = (15f * tSpec.sizeMultiplier).coerceIn(11f, 24f).sp,
            lineHeight = (15f * tSpec.sizeMultiplier * tSpec.lineHeightMultiplier).sp,
            letterSpacing = (0.15f + tSpec.letterSpacingSp).sp
        ),
        titleSmall = TextStyle(
            fontFamily = cFont,
            fontWeight = weightFromAxis(cSpec.weight),
            fontSize = (13f * cSpec.sizeMultiplier).coerceIn(10f, 20f).sp,
            lineHeight = (13f * cSpec.sizeMultiplier * cSpec.lineHeightMultiplier).sp,
            letterSpacing = (0.1f + cSpec.letterSpacingSp).sp
        ),
        bodyLarge = TextStyle(
            fontFamily = aFont,
            fontWeight = weightFromAxis(aSpec.weight),
            fontSize = (15f * aSpec.sizeMultiplier).coerceIn(11f, 22f).sp,
            lineHeight = (15f * aSpec.sizeMultiplier * aSpec.lineHeightMultiplier).sp,
            letterSpacing = (0.25f + aSpec.letterSpacingSp).sp
        ),
        bodyMedium = TextStyle(
            fontFamily = aFont,
            fontWeight = weightFromAxis(aSpec.weight),
            fontSize = (13f * aSpec.sizeMultiplier).coerceIn(10f, 20f).sp,
            lineHeight = (13f * aSpec.sizeMultiplier * aSpec.lineHeightMultiplier).sp,
            letterSpacing = (0.25f + aSpec.letterSpacingSp).sp
        ),
        bodySmall = TextStyle(
            fontFamily = mFont,
            fontWeight = weightFromAxis(mSpec.weight),
            fontSize = (11f * mSpec.sizeMultiplier).coerceIn(8.5f, 16f).sp,
            lineHeight = (11f * mSpec.sizeMultiplier * mSpec.lineHeightMultiplier).sp,
            letterSpacing = (0.4f + mSpec.letterSpacingSp).sp
        ),
        labelLarge = TextStyle(
            fontFamily = cFont,
            fontWeight = weightFromAxis(cSpec.weight),
            fontSize = (13f * cSpec.sizeMultiplier).coerceIn(10f, 18f).sp,
            lineHeight = (13f * cSpec.sizeMultiplier * cSpec.lineHeightMultiplier).sp,
            letterSpacing = (0.3f + cSpec.letterSpacingSp).sp
        ),
        labelMedium = TextStyle(
            fontFamily = mFont,
            fontWeight = weightFromAxis(mSpec.weight),
            fontSize = (11f * mSpec.sizeMultiplier).coerceIn(8.5f, 16f).sp,
            lineHeight = (11f * mSpec.sizeMultiplier * mSpec.lineHeightMultiplier).sp,
            letterSpacing = (0.4f + mSpec.letterSpacingSp).sp
        ),
        labelSmall = TextStyle(
            fontFamily = mFont,
            fontWeight = weightFromAxis(mSpec.weight),
            fontSize = (10f * mSpec.sizeMultiplier).coerceIn(8f, 14f).sp,
            lineHeight = (10f * mSpec.sizeMultiplier * mSpec.lineHeightMultiplier).sp,
            letterSpacing = (0.5f + mSpec.letterSpacingSp).sp
        )
    )
}

@Composable
fun rememberMaterialYouRuntime(
    isMaterialYouActive: Boolean,
    config: MaterialYouConfig,
    systemDark: Boolean,
    wallpaperRefreshTick: Int = 0
): MaterialYouRuntime {
    val context = LocalContext.current
    if (!isMaterialYouActive) {
        return remember(isMaterialYouActive) { MaterialYouRuntime(isActive = false) }
    }
    return remember(isMaterialYouActive, config, systemDark, wallpaperRefreshTick, context) {
        val isDark = resolveMaterialYouIsDark(config.color, systemDark)
        val (scheme, dynamicApplied) = buildMaterialYouColorScheme(
            colorConfig = config.color,
            systemDark = systemDark,
            dynamicSchemeProvider = { dark ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    try {
                        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
                    } catch (_: Throwable) {
                        null
                    }
                } else {
                    null
                }
            }
        )
        val typo = config.typography
        MaterialYouRuntime(
            isActive = true,
            isDark = isDark,
            isDynamicColorAvailable = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S,
            isDynamicColorApplied = dynamicApplied,
            config = config,
            colorScheme = scheme,
            typography = buildMaterialYouTypography(typo),
            headingsFontFamily = VariableFontCache.getOrBuild(typo.specFor(TypographyRole.HEADINGS)),
            trackTitleFontFamily = VariableFontCache.getOrBuild(typo.specFor(TypographyRole.TRACK_TITLES)),
            artistFontFamily = VariableFontCache.getOrBuild(typo.specFor(TypographyRole.ARTIST_NAMES)),
            albumFontFamily = VariableFontCache.getOrBuild(typo.specFor(TypographyRole.ALBUM_NAMES)),
            metadataFontFamily = VariableFontCache.getOrBuild(typo.specFor(TypographyRole.METADATA)),
            controlsFontFamily = VariableFontCache.getOrBuild(typo.specFor(TypographyRole.CONTROLS))
        )
    }
}
