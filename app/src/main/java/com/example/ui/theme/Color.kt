package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// ==========================================
// AURIS — MATERIAL UI: MINIMAL NOIR AURORA
// ==========================================

// Primary Surfaces
val NoirPitchBlack = Color(0xFF050608)         // Main background
val NoirDarkBackground = Color(0xFF090B10)     // Secondary background
val NoirElevatedSurface = Color(0xFF11141B)    // Elevated surface (cards, sheets)
val NoirSecondarySurface = Color(0xFF171B24)   // Secondary surface (nested items)
val NoirInteractiveSurface = Color(0xFF202530) // Interactive surface (buttons, chips)
val NoirCharcoal = Color(0xFF1E2230)

// Aurora Gradient Palette
val ElectricCyan = Color(0xFF00D9F5)
val AuroraBlue = Color(0xFF287BFF)
val ElectricViolet = Color(0xFF873CFF)

val AuroraColors = listOf(ElectricCyan, AuroraBlue, ElectricViolet)

val AuroraHorizontalBrush = Brush.horizontalGradient(AuroraColors)
val AuroraLinearBrush = Brush.linearGradient(AuroraColors)
val AuroraSubtleBrush = Brush.horizontalGradient(
    listOf(
        ElectricCyan.copy(alpha = 0.25f),
        AuroraBlue.copy(alpha = 0.25f),
        ElectricViolet.copy(alpha = 0.25f)
    )
)

// Text Colors
val TextPrimary = Color(0xFFF5F7FA)
val TextSecondary = Color(0xFFA3AAB8)
val TextTertiary = Color(0xFF737C8B)
val TextDisabled = Color(0xFF505866)

// Status Accents
val BitPerfectEmerald = Color(0xFF10B981)
val BitPerfectEmeraldGlow = Color(0xFF34D399)
val TubeAmber = Color(0xFFF59E0B)
val VacuumTubeAmber = TubeAmber

// Subtle Glass & Elevation
val GlassCardBg = NoirElevatedSurface
val GlassCardElevated = NoirSecondarySurface
val GlassCardPressed = NoirInteractiveSurface
val GlassBorder = Color(0x1F00D9F5)             // ~12% cyan glass refraction
val GlassBorderSubtle = Color(0x14FFFFFF)       // ~8% white edge

// Aliases for compatibility across existing modules
val GlimmeringSilver = ElectricCyan
val GlimmeringSilverGlow = Color(0xFFFFFFFF)
val BrushedPlatinum = Color(0xFFCBD5E1)
val SilverMuted = Color(0xFF94A3B8)
val AurisGold = ElectricCyan
val AurisGoldGlow = Color(0xFF00D9F5)
val HiResGold = ElectricCyan
val HiResGoldGlow = Color(0xFF00D9F5)
val AurisSilver = ElectricCyan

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
