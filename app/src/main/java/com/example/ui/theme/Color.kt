package com.example.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ==========================================
// CINENCCI — OBSIDIAN GRAPHITE & MISTY WHITE
// ==========================================

// Core Obsidian Graphite Constants (Dark Palette)
val NoirPitchBlack = Color(0xFF07080A)         // Deep obsidian-charcoal base
val NoirDarkBackground = Color(0xFF0D0F13)     // Charcoal ambient background layer
val NoirElevatedSurface = Color(0xFF15181E)    // Elevated matte graphite card surface
val NoirSecondarySurface = Color(0xFF1C2028)   // Nested graphite layer
val NoirInteractiveSurface = Color(0xFF262B35) // Tactile graphite control surface
val NoirCharcoal = Color(0xFF1A1E26)

// Muted Platinum & Smoked Silver Metallic Accents
val ElectricCyan = Color(0xFFD6DCE6)           // Primary muted platinum highlight
val AuroraBlue = Color(0xFFB3BCCB)             // Brushed silver midtone
val ElectricViolet = Color(0xFF8C96A8)         // Smoked pewter tone

val AuroraColors = listOf(Color(0xFFE6EBF2), Color(0xFFC0C9D7), Color(0xFF94A0B3))
val MistySlateColors = listOf(Color(0xFF232C3B), Color(0xFF3A4659), Color(0xFF566378))

val AuroraHorizontalBrush = Brush.horizontalGradient(AuroraColors)
val AuroraLinearBrush = Brush.linearGradient(AuroraColors)
val AuroraSubtleBrush = Brush.horizontalGradient(
    listOf(
        ElectricCyan.copy(alpha = 0.22f),
        AuroraBlue.copy(alpha = 0.18f),
        ElectricViolet.copy(alpha = 0.14f)
    )
)

// Text Colors (Obsidian Graphite Default Fallbacks)
val TextPrimary = Color(0xFFF3F5F8)
val TextSecondary = Color(0xFFA7B0BE)
val TextTertiary = Color(0xFF747D8C)
val TextDisabled = Color(0xFF4B525E)

// Status Accents
val BitPerfectEmerald = Color(0xFF10B981)
val BitPerfectEmeraldGlow = Color(0xFF34D399)
val TubeAmber = Color(0xFFF59E0B)
val VacuumTubeAmber = TubeAmber

// Smoked Glass & Graphite Elevation
val GlassCardBg = NoirElevatedSurface
val GlassCardElevated = NoirSecondarySurface
val GlassCardPressed = NoirInteractiveSurface
val GlassBorder = Color(0x2CD8DEE9)             // Muted platinum smoked glass edge
val GlassBorderSubtle = Color(0x18FFFFFF)       // Crisp smoked glass hairline

// Compatibility Aliases
val GlimmeringSilver = ElectricCyan
val GlimmeringSilverGlow = Color(0xFFF8FAFC)
val BrushedPlatinum = Color(0xFFCBD5E1)
val SilverMuted = Color(0xFF94A3B8)
val CinencciGold = ElectricCyan
val CinencciGoldGlow = Color(0xFFE2E8F0)
val HiResGold = ElectricCyan
val HiResGoldGlow = Color(0xFFE2E8F0)
val CinencciSilver = ElectricCyan

val GlassDarkBackground = NoirDarkBackground
val GlassSurfaceDark = NoirDarkBackground
val DeepChassisBlack = NoirPitchBlack
val SurfaceDark = NoirElevatedSurface
val SurfaceElevated = NoirElevatedSurface
val SurfaceCard = NoirSecondarySurface
val BorderSubtle = GlassBorder

val TextWhitePrimary = TextPrimary
val TextWhiteSecondary = TextSecondary
val TextWhiteTertiary = TextTertiary

@Immutable
data class CinencciPalette(
    val isDark: Boolean,
    val pitchBlack: Color,
    val darkBackground: Color,
    val elevatedSurface: Color,
    val secondarySurface: Color,
    val interactiveSurface: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textTertiary: Color,
    val textDisabled: Color,
    val electricCyan: Color,
    val accentOnPrimary: Color,
    val bitPerfectEmerald: Color,
    val tubeAmber: Color,
    val errorRed: Color,
    val glassBorder: Color,
    val glassBorderSubtle: Color,
    val subtleDivider: Color,
    val glassSheen: Color
)

val DarkCinencciPalette = CinencciPalette(
    isDark = true,
    pitchBlack = Color(0xFF07080A),          // Deep charcoal-black base
    darkBackground = Color(0xFF0D0F13),      // Ambient obsidian-graphite backdrop
    elevatedSurface = Color(0xFF15181E),     // Graphite elevation layer 1 (smoked glass cards)
    secondarySurface = Color(0xFF1C2028),    // Graphite elevation layer 2 (nested panels)
    interactiveSurface = Color(0xFF262B35),  // Graphite elevation layer 3 (tactile chips/buttons)
    textPrimary = Color(0xFFF3F5F8),         // Luminous platinum ink
    textSecondary = Color(0xFFA7B0BE),       // Muted cool silver secondary text
    textTertiary = Color(0xFF747D8C),        // Subdued pewter tertiary labels
    textDisabled = Color(0xFF4B525E),
    electricCyan = Color(0xFFD6DCE6),        // Muted platinum primary highlight
    accentOnPrimary = Color(0xFF0A0C10),     // Deep obsidian glyph on platinum controls
    bitPerfectEmerald = Color(0xFF34D399),
    tubeAmber = Color(0xFFF59E0B),
    errorRed = Color(0xFFF87171),
    glassBorder = Color(0x2CD8DEE9),         // Smoked platinum hairline border
    glassBorderSubtle = Color(0x18FFFFFF),   // Subtle smoked rim
    subtleDivider = Color(0x12FFFFFF),
    glassSheen = Color(0x28F1F5F9)           // Soft smoked-glass top highlight
)

val LightCinencciPalette = CinencciPalette(
    isDark = false,
    pitchBlack = Color(0xFFEAF0F6),          // Soft frosted misty white canvas (gentle on eyes)
    darkBackground = Color(0xFFE0E8F1),      // Soft cool atmospheric mist layer
    elevatedSurface = Color(0xFFF7FAFD),     // Translucent frosted white card surface
    secondarySurface = Color(0xFFEDF2F8),    // Soft translucent mist layer 2
    interactiveSurface = Color(0xFFDFE7F1),  // Tactile frosted silver-mist controls
    textPrimary = Color(0xFF0F172A),         // High-contrast deep obsidian ink (>= 13:1 contrast)
    textSecondary = Color(0xFF334155),       // Crisp slate secondary text (>= 8:1 contrast)
    textTertiary = Color(0xFF526074),        // Readable cool gray tertiary labels (>= 5:1 contrast)
    textDisabled = Color(0xFF8D9BAE),
    electricCyan = Color(0xFF2C3646),        // Muted obsidian-slate primary accent for Misty White
    accentOnPrimary = Color(0xFFF8FAFC),     // Frosted white glyph on slate primary controls
    bitPerfectEmerald = Color(0xFF059669),
    tubeAmber = Color(0xFFD97706),
    errorRed = Color(0xFFB91C1C),
    glassBorder = Color(0x4D94A3B8),         // Subtle silver border (#94A3B8 @ 30%)
    glassBorderSubtle = Color(0xB8FFFFFF),   // Crisp frosted white edge highlight
    subtleDivider = Color(0x181E293B),
    glassSheen = Color(0xCCFFFFFF)           // Luminous frosted-white top sheen
)
