package com.example.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Centralized "Liquid Glass Dark" design tokens for GitDeck.
 * All composables MUST reference these tokens or MaterialTheme.colorScheme.
 */
object GitDeckPalette {
    val BgBase = Color(0xFF0A0D14)
    val BgSurface = Color(0xFF121826)
    val BgSurface2 = Color(0xFF1A2233)
    val GlassSurface = Color(0xCC151B29) // 80% alpha
    val GlassSurfaceElevated = Color(0xE01A2233)
    val BorderSubtle = Color(0xFF242E44)
    val BorderStrong = Color(0xFF33405C)

    val TextPrimary = Color(0xFFF4F7FB)
    val TextSecondary = Color(0xFF9AA6BD)
    val TextMuted = Color(0xFF6B7690)

    val Accent = Color(0xFFFF2E63)
    val AccentSoft = Color(0x26FF2E63) // ~15% alpha
    val AccentGlow = Color(0x55FF2E63)

    val Violet = Color(0xFFA855F7)
    val VioletSoft = Color(0x26A855F7)
    val Gold = Color(0xFFF5B942)
    val GoldSoft = Color(0x26F5B942)
    val Cyan = Color(0xFF38BDF8)
    val CyanSoft = Color(0x2638BDF8)

    val Success = Color(0xFF22C55E)
    val SuccessSoft = Color(0x2422C55E)
    val Warning = Color(0xFFF59E0B)
    val WarningSoft = Color(0x24F59E0B)
    val Danger = Color(0xFFEF4444)
    val DangerSoft = Color(0x26EF4444)

    val ShimmerBase = Color(0xFF151C2C)
    val ShimmerHighlight = Color(0xFF26324B)
    val Scrim = Color(0xB305070C)
}
