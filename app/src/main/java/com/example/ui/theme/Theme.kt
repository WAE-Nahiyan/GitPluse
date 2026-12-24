package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

object GitDeckRadii {
    val Sm: Dp = 8.dp
    val Md: Dp = 14.dp
    val Lg: Dp = 20.dp
    val Pill: Dp = 999.dp
}

val GitDeckShapes = Shapes(
    extraSmall = RoundedCornerShape(GitDeckRadii.Sm),
    small = RoundedCornerShape(GitDeckRadii.Sm),
    medium = RoundedCornerShape(GitDeckRadii.Md),
    large = RoundedCornerShape(GitDeckRadii.Lg),
    extraLarge = RoundedCornerShape(GitDeckRadii.Pill)
)

@Immutable
data class GitDeckColors(
    val bgBase: Color = GitDeckPalette.BgBase,
    val bgSurface: Color = GitDeckPalette.BgSurface,
    val bgSurface2: Color = GitDeckPalette.BgSurface2,
    val glassSurface: Color = GitDeckPalette.GlassSurface,
    val glassSurfaceElevated: Color = GitDeckPalette.GlassSurfaceElevated,
    val borderSubtle: Color = GitDeckPalette.BorderSubtle,
    val borderStrong: Color = GitDeckPalette.BorderStrong,
    val textPrimary: Color = GitDeckPalette.TextPrimary,
    val textSecondary: Color = GitDeckPalette.TextSecondary,
    val textMuted: Color = GitDeckPalette.TextMuted,
    val accent: Color = GitDeckPalette.Accent,
    val accentSoft: Color = GitDeckPalette.AccentSoft,
    val accentGlow: Color = GitDeckPalette.AccentGlow,
    val violet: Color = GitDeckPalette.Violet,
    val violetSoft: Color = GitDeckPalette.VioletSoft,
    val gold: Color = GitDeckPalette.Gold,
    val goldSoft: Color = GitDeckPalette.GoldSoft,
    val cyan: Color = GitDeckPalette.Cyan,
    val cyanSoft: Color = GitDeckPalette.CyanSoft,
    val success: Color = GitDeckPalette.Success,
    val successSoft: Color = GitDeckPalette.SuccessSoft,
    val warning: Color = GitDeckPalette.Warning,
    val warningSoft: Color = GitDeckPalette.WarningSoft,
    val danger: Color = GitDeckPalette.Danger,
    val dangerSoft: Color = GitDeckPalette.DangerSoft,
    val shimmerBase: Color = GitDeckPalette.ShimmerBase,
    val shimmerHighlight: Color = GitDeckPalette.ShimmerHighlight,
    val scrim: Color = GitDeckPalette.Scrim
)

val LocalGitDeckColors = staticCompositionLocalOf { GitDeckColors() }

private val GitDeckDarkColorScheme = darkColorScheme(
    primary = GitDeckPalette.Accent,
    onPrimary = GitDeckPalette.TextPrimary,
    primaryContainer = GitDeckPalette.AccentSoft,
    onPrimaryContainer = GitDeckPalette.TextPrimary,
    secondary = GitDeckPalette.Violet,
    onSecondary = GitDeckPalette.TextPrimary,
    secondaryContainer = GitDeckPalette.VioletSoft,
    onSecondaryContainer = GitDeckPalette.TextPrimary,
    tertiary = GitDeckPalette.Cyan,
    onTertiary = GitDeckPalette.BgBase,
    tertiaryContainer = GitDeckPalette.CyanSoft,
    onTertiaryContainer = GitDeckPalette.TextPrimary,
    background = GitDeckPalette.BgBase,
    onBackground = GitDeckPalette.TextPrimary,
    surface = GitDeckPalette.BgSurface,
    onSurface = GitDeckPalette.TextPrimary,
    surfaceVariant = GitDeckPalette.BgSurface2,
    onSurfaceVariant = GitDeckPalette.TextSecondary,
    outline = GitDeckPalette.BorderStrong,
    outlineVariant = GitDeckPalette.BorderSubtle,
    error = GitDeckPalette.Danger,
    onError = GitDeckPalette.TextPrimary,
    errorContainer = GitDeckPalette.DangerSoft,
    onErrorContainer = GitDeckPalette.TextPrimary,
    scrim = GitDeckPalette.Scrim
)

object GitDeckTheme {
    val colors: GitDeckColors
        @Composable get() = LocalGitDeckColors.current
}

@Composable
fun GitDeckTheme(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGitDeckColors provides GitDeckColors()) {
        MaterialTheme(
            colorScheme = GitDeckDarkColorScheme,
            typography = GitDeckTypography,
            shapes = GitDeckShapes,
            content = content
        )
    }
}
