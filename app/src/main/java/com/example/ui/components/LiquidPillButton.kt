package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.ui.theme.GitDeckTheme

enum class LiquidPillVariant {
    Primary,
    Secondary,
    Ghost,
    Danger,
    Chip,
    IconCircle
}

/**
 * Core signature tactile pill button used across GitDeck.
 * Features:
 * - Fully rounded pill silhouette
 * - Spring press scale-down (~0.95) with dampingRatio 0.55, stiffness 500
 * - Animated liquid gradient shimmer on primary, selected, and loading states
 * - Animated liquid progress fill while loading (no spinner)
 * - Soft rim glow on press/focus
 * - Minimum 48dp accessible touch target
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LiquidPillButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    variant: LiquidPillVariant = LiquidPillVariant.Primary,
    enabled: Boolean = true,
    loading: Boolean = false,
    loadingProgress: Float? = null,
    selected: Boolean = false,
    contentDescriptionText: String? = null,
    onLongClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = when (variant) {
        LiquidPillVariant.IconCircle -> PaddingValues(0.dp)
        LiquidPillVariant.Chip -> PaddingValues(horizontal = 16.dp, vertical = 10.dp)
        else -> PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    },
    minHeight: Dp = 48.dp,
    tintOverride: Color? = null
) {
    val colors = GitDeckTheme.colors
    val haptics = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val isInteractive = enabled && !loading

    val scale by animateFloatAsState(
        targetValue = when {
            !enabled -> 1f
            isPressed -> 0.95f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 500f),
        label = "pill_scale"
    )

    val needsShimmer = enabled && (
        variant == LiquidPillVariant.Primary ||
            loading ||
            (variant == LiquidPillVariant.Chip && selected)
        )

    val shimmerOffset = if (needsShimmer) {
        val transition = rememberInfiniteTransition(label = "liquid_shimmer")
        val value by transition.animateFloat(
            initialValue = -0.6f,
            targetValue = 1.6f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (loading) 1250 else 2800,
                    easing = if (loading) FastOutSlowInEasing else LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "shimmer_offset"
        )
        value
    } else 0f

    val targetContainerColor = when (variant) {
        LiquidPillVariant.Primary -> if (enabled) colors.accent else colors.bgSurface2
        LiquidPillVariant.Secondary -> if (selected) colors.accentSoft else colors.glassSurfaceElevated
        LiquidPillVariant.Ghost -> if (selected) colors.bgSurface2 else Color.Transparent
        LiquidPillVariant.Danger -> if (enabled) colors.dangerSoft else colors.bgSurface2
        LiquidPillVariant.Chip -> if (selected) colors.accentSoft else colors.glassSurface
        LiquidPillVariant.IconCircle -> if (selected) colors.accentSoft else colors.glassSurfaceElevated
    }
    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "pill_bg"
    )

    val targetBorderColor = when {
        !enabled -> colors.borderSubtle.copy(alpha = 0.5f)
        isPressed || isFocused -> when (variant) {
            LiquidPillVariant.Danger -> colors.danger
            LiquidPillVariant.Primary -> colors.textPrimary.copy(alpha = 0.55f)
            else -> colors.cyan.copy(alpha = 0.8f)
        }
        variant == LiquidPillVariant.Primary -> colors.accent.copy(alpha = 0.65f)
        variant == LiquidPillVariant.Danger -> colors.danger.copy(alpha = 0.65f)
        selected -> colors.accent.copy(alpha = 0.85f)
        variant == LiquidPillVariant.Ghost -> colors.borderStrong
        else -> colors.borderSubtle
    }
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(180),
        label = "pill_border"
    )

    val contentColor by animateColorAsState(
        targetValue = tintOverride ?: when {
            !enabled -> colors.textMuted
            variant == LiquidPillVariant.Primary -> colors.textPrimary
            variant == LiquidPillVariant.Danger -> colors.danger
            selected -> colors.accent
            variant == LiquidPillVariant.Chip -> colors.textSecondary
            else -> colors.textPrimary
        },
        animationSpec = tween(180),
        label = "pill_fg"
    )

    val glowColor = when {
        !enabled -> Color.Transparent
        variant == LiquidPillVariant.Primary -> colors.accentGlow
        variant == LiquidPillVariant.Danger && isPressed -> colors.danger.copy(alpha = 0.35f)
        selected -> colors.accent.copy(alpha = 0.25f)
        isPressed -> colors.cyan.copy(alpha = 0.22f)
        else -> Color.Transparent
    }

    val shadowModifier = if (variant == LiquidPillVariant.Primary && enabled) {
        Modifier.shadow(
            elevation = if (isPressed) 4.dp else 10.dp,
            shape = CircleShape,
            ambientColor = colors.accent,
            spotColor = colors.accent
        )
    } else {
        Modifier
    }

    val minWidth = if (variant == LiquidPillVariant.IconCircle) 48.dp else 0.dp

    Box(
        modifier = modifier
            .scale(scale)
            .then(shadowModifier)
            .defaultMinSize(minWidth = minWidth, minHeight = minHeight)
            .clip(CircleShape)
            .background(containerColor)
            .drawBehind {
                // Soft rim glow on press / focus
                if (glowColor != Color.Transparent) {
                    drawRoundRect(
                        color = glowColor,
                        cornerRadius = CornerRadius(size.height / 2f, size.height / 2f),
                        style = Stroke(width = if (isPressed) 4.dp.toPx() else 2.dp.toPx())
                    )
                }
            }
            .drawWithContent {
                // Liquid fill / progress shimmer behind content
                if (loading) {
                    val widthPx = size.width
                    if (loadingProgress != null) {
                        val fillW = (widthPx * loadingProgress.coerceIn(0f, 1f))
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    colors.accent.copy(alpha = 0.45f),
                                    colors.violet.copy(alpha = 0.55f),
                                    colors.cyan.copy(alpha = 0.45f)
                                ),
                                startX = 0f,
                                endX = fillW.coerceAtLeast(1f)
                            ),
                            size = size.copy(width = fillW)
                        )
                    } else {
                        val bandWidth = widthPx * 0.55f
                        val startX = shimmerOffset * widthPx - bandWidth / 2f
                        drawRect(
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    colors.textPrimary.copy(alpha = 0.22f),
                                    colors.cyan.copy(alpha = 0.25f),
                                    Color.Transparent
                                ),
                                start = Offset(startX, 0f),
                                end = Offset(startX + bandWidth, size.height)
                            )
                        )
                    }
                } else if (needsShimmer && (isPressed || variant == LiquidPillVariant.Primary || selected)) {
                    val w = size.width
                    val startX = (shimmerOffset - 0.35f) * w
                    drawRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.Transparent,
                                Color.White.copy(alpha = if (isPressed) 0.24f else 0.13f),
                                Color.Transparent
                            ),
                            start = Offset(startX, 0f),
                            end = Offset(startX + w * 0.5f, size.height)
                        )
                    )
                }
                drawContent()
            }
            .border(
                width = if (variant == LiquidPillVariant.Primary) 1.dp else 1.dp,
                brush = if (variant == LiquidPillVariant.Primary && enabled) {
                    Brush.linearGradient(
                        colors = listOf(
                            colors.textPrimary.copy(alpha = 0.42f),
                            colors.violet.copy(alpha = 0.55f),
                            borderColor
                        ),
                        start = Offset(shimmerOffset * 240f, 0f),
                        end = Offset(shimmerOffset * 240f + 160f, 80f)
                    )
                } else {
                    Brush.linearGradient(listOf(borderColor, borderColor))
                },
                shape = CircleShape
            )
            .semantics {
                if (contentDescriptionText != null) {
                    contentDescription = contentDescriptionText
                }
            }
            .combinedClickable(
                enabled = isInteractive,
                role = Role.Button,
                interactionSource = interactionSource,
                indication = ripple(color = colors.textPrimary.copy(alpha = 0.2f)),
                onClick = onClick,
                onLongClick = onLongClick?.let { callback ->
                    {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        callback()
                    }
                }
            )
            .padding(contentPadding),
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (leadingIcon != null) {
                    Icon(
                        imageVector = leadingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(if (variant == LiquidPillVariant.IconCircle) 21.dp else 18.dp),
                        tint = contentColor
                    )
                    if (!text.isNullOrEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                }
                if (!text.isNullOrEmpty()) {
                    Text(
                        text = text,
                        style = if (variant == LiquidPillVariant.Chip) {
                            MaterialTheme.typography.labelMedium
                        } else {
                            MaterialTheme.typography.labelLarge
                        },
                        fontWeight = if (variant == LiquidPillVariant.Primary || selected) {
                            FontWeight.SemiBold
                        } else {
                            FontWeight.Medium
                        },
                        color = contentColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (trailingIcon != null) {
                    if (!text.isNullOrEmpty() || leadingIcon != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Icon(
                        imageVector = trailingIcon,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = contentColor
                    )
                }
            }
        }
    }
}
