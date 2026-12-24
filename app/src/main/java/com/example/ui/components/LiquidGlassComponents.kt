package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.GitDeckRadii
import com.example.ui.theme.GitDeckTheme

/**
 * Ambient dark liquid glass backdrop drawn efficiently on Canvas (no heavy blurs/shaders).
 */
@Composable
fun AmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val colors = GitDeckTheme.colors
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bgBase)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.accent.copy(alpha = 0.13f), Color.Transparent),
                    center = Offset(size.width * 0.1f, size.height * 0.08f),
                    radius = size.width * 0.72f
                ),
                center = Offset(size.width * 0.1f, size.height * 0.08f),
                radius = size.width * 0.72f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.violet.copy(alpha = 0.11f), Color.Transparent),
                    center = Offset(size.width * 0.92f, size.height * 0.28f),
                    radius = size.width * 0.65f
                ),
                center = Offset(size.width * 0.92f, size.height * 0.28f),
                radius = size.width * 0.65f
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(colors.cyan.copy(alpha = 0.08f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.95f),
                    radius = size.width * 0.78f
                ),
                center = Offset(size.width * 0.5f, size.height * 0.95f),
                radius = size.width * 0.78f
            )
        }
        content()
    }
}

/**
 * Elevated glassmorphic surface card with subtle gradient border.
 */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = GitDeckRadii.Lg,
    borderColor: Color = GitDeckTheme.colors.borderSubtle,
    backgroundColor: Color = GitDeckTheme.colors.glassSurface,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = GitDeckTheme.colors
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .clip(shape)
            .background(backgroundColor)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        colors.textPrimary.copy(alpha = 0.10f),
                        borderColor,
                        borderColor.copy(alpha = 0.6f)
                    )
                ),
                shape = shape
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * Tactile pressable GlassCard with spring scale (~0.98) and subtle highlight border on press.
 */
@Composable
fun PressableGlassCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = GitDeckRadii.Lg,
    borderColor: Color = GitDeckTheme.colors.borderSubtle,
    backgroundColor: Color = GitDeckTheme.colors.glassSurface,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = GitDeckTheme.colors
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.98f else 1f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 480f),
        label = "card_press_scale"
    )
    val activeBorder by animateColorAsState(
        targetValue = if (isPressed) colors.cyan.copy(alpha = 0.65f) else borderColor,
        animationSpec = tween(140),
        label = "card_press_border"
    )
    val shape = RoundedCornerShape(cornerRadius)
    Column(
        modifier = modifier
            .scale(scale)
            .clip(shape)
            .background(backgroundColor)
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        colors.textPrimary.copy(alpha = if (isPressed) 0.18f else 0.10f),
                        activeBorder,
                        activeBorder.copy(alpha = 0.65f)
                    )
                ),
                shape = shape
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(color = colors.accent.copy(alpha = 0.14f)),
                onClick = onClick
            )
            .padding(contentPadding),
        content = content
    )
}

/**
 * Smooth indeterminate liquid bar for in-progress CI runs (60fps, zero heavy blur).
 */
@Composable
fun LiquidIndeterminateBar(
    modifier: Modifier = Modifier,
    height: Dp = 4.dp
) {
    val colors = GitDeckTheme.colors
    val transition = rememberInfiniteTransition(label = "indeterminate_liquid")
    val progress by transition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec = infiniteRepeatable(tween(1550, easing = LinearEasing)),
        label = "indeterminate_x"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(CircleShape)
            .background(colors.bgBase.copy(alpha = 0.8f))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val bandW = size.width * 0.45f
            val startX = progress * size.width - bandW / 2f
            drawRect(
                brush = Brush.horizontalGradient(
                    colors = listOf(
                        Color.Transparent,
                        colors.accent,
                        colors.violet,
                        colors.cyan,
                        Color.Transparent
                    ),
                    startX = startX,
                    endX = startX + bandW
                )
            )
        }
    }
}

/**
 * Sleek pill search input bar.
 */
@Composable
fun LiquidSearchBar(
    query: String,
    onQueryChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    testTag: String = "search_input"
) {
    val colors = GitDeckTheme.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(CircleShape)
            .background(colors.glassSurfaceElevated)
            .border(
                1.dp,
                if (query.isNotEmpty()) colors.accent.copy(alpha = 0.55f) else colors.borderSubtle,
                CircleShape
            )
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = Icons.Filled.Search,
            contentDescription = null,
            tint = if (query.isNotEmpty()) colors.accent else colors.textMuted,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f)) {
            if (query.isEmpty()) {
                Text(
                    text = placeholder,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.textPrimary),
                cursorBrush = SolidColor(colors.accent),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag(testTag)
            )
        }
        if (query.isNotEmpty()) {
            IconButton(
                onClick = { onQueryChange("") },
                modifier = Modifier.testTag("${testTag}_clear")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Clear search",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Tactile glass input field (pill for single line, rounded card for multiline).
 */
@Composable
fun LiquidTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    label: String? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    leadingIcon: ImageVector? = null,
    trailingContent: (@Composable () -> Unit)? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    monospace: Boolean = false,
    testTag: String? = null
) {
    val colors = GitDeckTheme.colors
    val shape = if (singleLine) CircleShape else RoundedCornerShape(GitDeckRadii.Md)
    Column(modifier = modifier.fillMaxWidth()) {
        if (!label.isNullOrBlank()) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .defaultMinSize(minHeight = if (singleLine) 52.dp else 96.dp)
                .clip(shape)
                .background(colors.bgSurface2.copy(alpha = 0.85f))
                .border(1.dp, colors.borderStrong, shape)
                .padding(horizontal = 16.dp, vertical = if (singleLine) 6.dp else 12.dp),
            verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = colors.textMuted,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
            }
            Box(modifier = Modifier.weight(1f)) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = if (monospace) com.example.ui.theme.MonoCodeStyle else MaterialTheme.typography.bodyMedium,
                        color = colors.textMuted
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    minLines = minLines,
                    visualTransformation = visualTransformation,
                    keyboardOptions = keyboardOptions,
                    keyboardActions = keyboardActions,
                    textStyle = (if (monospace) com.example.ui.theme.MonoCodeStyle else MaterialTheme.typography.bodyMedium)
                        .copy(color = colors.textPrimary),
                    cursorBrush = SolidColor(colors.accent),
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (testTag != null) Modifier.testTag(testTag) else Modifier)
                )
            }
            if (trailingContent != null) {
                Spacer(modifier = Modifier.width(4.dp))
                trailingContent()
            }
        }
    }
}

enum class StatusTone { Neutral, Success, Warning, Danger, Info, Accent, Violet, Gold }

@Composable
fun StatusPill(
    label: String,
    tone: StatusTone = StatusTone.Neutral,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    pulse: Boolean = false
) {
    val colors = GitDeckTheme.colors
    val (bg, fg, border) = when (tone) {
        StatusTone.Success -> Triple(colors.successSoft, colors.success, colors.success.copy(alpha = 0.45f))
        StatusTone.Warning -> Triple(colors.warningSoft, colors.warning, colors.warning.copy(alpha = 0.45f))
        StatusTone.Danger -> Triple(colors.dangerSoft, colors.danger, colors.danger.copy(alpha = 0.45f))
        StatusTone.Info -> Triple(colors.cyanSoft, colors.cyan, colors.cyan.copy(alpha = 0.45f))
        StatusTone.Accent -> Triple(colors.accentSoft, colors.accent, colors.accent.copy(alpha = 0.45f))
        StatusTone.Violet -> Triple(colors.violetSoft, colors.violet, colors.violet.copy(alpha = 0.45f))
        StatusTone.Gold -> Triple(colors.goldSoft, colors.gold, colors.gold.copy(alpha = 0.45f))
        StatusTone.Neutral -> Triple(colors.bgSurface2, colors.textSecondary, colors.borderSubtle)
    }

    val pulseAlpha = if (pulse) {
        val transition = rememberInfiniteTransition(label = "status_pulse")
        val a by transition.animateFloat(
            initialValue = 0.45f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(750), RepeatMode.Reverse),
            label = "pulse_alpha"
        )
        a
    } else 1f

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (pulse) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(fg.copy(alpha = pulseAlpha))
            )
            Spacer(modifier = Modifier.width(6.dp))
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(12.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            maxLines = 1
        )
    }
}

/**
 * Animated liquid progress pill for APK downloads and batch deletions.
 */
@Composable
fun LiquidProgressPill(
    label: String,
    detail: String,
    progress: Float,
    modifier: Modifier = Modifier,
    stageTone: StatusTone = StatusTone.Accent,
    onCancel: (() -> Unit)? = null
) {
    val colors = GitDeckTheme.colors
    val borderAccent = when (stageTone) {
        StatusTone.Warning -> colors.warning
        StatusTone.Danger -> colors.danger
        StatusTone.Success -> colors.success
        StatusTone.Info -> colors.cyan
        StatusTone.Violet -> colors.violet
        else -> colors.accent
    }
    val barColors = when (stageTone) {
        StatusTone.Warning -> listOf(colors.warning, colors.gold, colors.accent)
        StatusTone.Danger -> listOf(colors.danger, colors.accent, colors.danger)
        StatusTone.Success -> listOf(colors.success, colors.cyan, colors.success)
        StatusTone.Info -> listOf(colors.cyan, colors.violet, colors.cyan)
        else -> listOf(colors.accent, colors.violet, colors.cyan)
    }
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessLow),
        label = "liquid_progress"
    )
    val transition = rememberInfiniteTransition(label = "progress_shimmer")
    val shimmer by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = LinearEasing)),
        label = "shimmer_x"
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .defaultMinSize(minHeight = 56.dp)
            .clip(CircleShape)
            .background(colors.bgSurface2)
            .border(1.dp, borderAccent.copy(alpha = 0.6f), CircleShape),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.weight(1f).padding(start = 18.dp, top = 10.dp, bottom = 10.dp, end = 8.dp)) {
            // Track
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .align(Alignment.BottomStart)
                    .clip(CircleShape)
                    .background(colors.bgBase)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(animatedProgress.coerceAtLeast(0.04f))
                        .height(6.dp)
                        .clip(CircleShape)
                        .background(
                            Brush.horizontalGradient(
                                colors = barColors,
                                startX = -100f + shimmer * 300f,
                                endX = 250f + shimmer * 300f
                            )
                        )
                )
            }
            Column(modifier = Modifier.padding(bottom = 12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.cyan,
                        maxLines = 1
                    )
                }
            }
        }
        if (onCancel != null) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("cancel_progress_button")
            ) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = "Cancel download",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Animated shimmer loading placeholders for lists.
 */
@Composable
fun ShimmerListPlaceholder(
    count: Int = 5,
    cardHeight: Dp = 84.dp,
    modifier: Modifier = Modifier
) {
    val colors = GitDeckTheme.colors
    val transition = rememberInfiniteTransition(label = "list_shimmer")
    val shift by transition.animateFloat(
        initialValue = -200f,
        targetValue = 900f,
        animationSpec = infiniteRepeatable(tween(1350, easing = LinearEasing)),
        label = "shimmer_shift"
    )
    val brush = Brush.linearGradient(
        colors = listOf(colors.shimmerBase, colors.shimmerHighlight, colors.shimmerBase),
        start = Offset(shift, 0f),
        end = Offset(shift + 320f, 120f)
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        repeat(count) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(cardHeight)
                    .clip(RoundedCornerShape(GitDeckRadii.Lg))
                    .background(brush)
                    .border(1.dp, colors.borderSubtle.copy(alpha = 0.5f), RoundedCornerShape(GitDeckRadii.Lg))
            )
        }
    }
}

/**
 * Friendly empty state card with icon, explanation, and optional CTA pill.
 */
@Composable
fun EmptyStateGlassCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val colors = GitDeckTheme.colors
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        contentPadding = 24.dp
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(colors.accentSoft)
                    .border(1.dp, colors.accent.copy(alpha = 0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.textSecondary
            )
            if (actionLabel != null && onAction != null) {
                Spacer(modifier = Modifier.height(16.dp))
                LiquidPillButton(
                    text = actionLabel,
                    onClick = onAction,
                    variant = LiquidPillVariant.Primary
                )
            }
        }
    }
}

enum class SnackTone { Info, Success, Error, Warning }

data class LiquidSnackMessage(
    val id: Long = System.nanoTime(),
    val text: String,
    val tone: SnackTone = SnackTone.Info,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

@Composable
fun LiquidSnackbarBanner(
    message: LiquidSnackMessage?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GitDeckTheme.colors
    AnimatedVisibility(
        visible = message != null,
        enter = slideInVertically(initialOffsetY = { it / 2 }) + fadeIn(tween(220)),
        exit = slideOutVertically(targetOffsetY = { it / 2 }) + fadeOut(tween(180)),
        modifier = modifier
    ) {
        if (message != null) {
            val (icon, tint) = when (message.tone) {
                SnackTone.Success -> Icons.Filled.CheckCircle to colors.success
                SnackTone.Error -> Icons.Filled.Error to colors.danger
                SnackTone.Warning -> Icons.Filled.Warning to colors.warning
                SnackTone.Info -> Icons.Filled.Info to colors.cyan
            }
            Surface(
                shape = CircleShape,
                color = colors.glassSurfaceElevated,
                border = BorderStroke(1.dp, tint.copy(alpha = 0.55f)),
                shadowElevation = 12.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
            ) {
                Row(
                    modifier = Modifier
                        .defaultMinSize(minHeight = 52.dp)
                        .padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.textPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (message.actionLabel != null && message.onAction != null) {
                        Spacer(modifier = Modifier.width(6.dp))
                        LiquidPillButton(
                            text = message.actionLabel,
                            onClick = {
                                message.onAction.invoke()
                                onDismiss()
                            },
                            variant = LiquidPillVariant.Primary,
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                            modifier = Modifier.testTag("snackbar_action_button")
                        )
                    } else {
                        IconButton(onClick = onDismiss) {
                            Icon(
                                imageVector = Icons.Filled.Close,
                                contentDescription = "Dismiss",
                                tint = colors.textSecondary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

data class BottomNavItem(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
)

/**
 * Floating pill-style Liquid Glass bottom navigation bar respecting WindowInsets.navigationBars.
 */
@Composable
fun LiquidBottomNavBar(
    items: List<BottomNavItem>,
    selectedRoute: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = GitDeckTheme.colors
    Box(
        modifier = modifier
            .fillMaxWidth()
            .windowInsetsPadding(WindowInsets.navigationBars)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(colors.glassSurfaceElevated)
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(
                        listOf(colors.textPrimary.copy(alpha = 0.14f), colors.borderStrong, colors.borderSubtle)
                    ),
                    shape = CircleShape
                )
                .padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEach { item ->
                val isSelected = selectedRoute == item.route
                val bgColor by animateColorAsState(
                    targetValue = if (isSelected) colors.accentSoft else Color.Transparent,
                    animationSpec = spring(stiffness = Spring.StiffnessMedium),
                    label = "nav_bg"
                )
                val fgColor by animateColorAsState(
                    targetValue = if (isSelected) colors.accent else colors.textSecondary,
                    animationSpec = tween(180),
                    label = "nav_fg"
                )
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .defaultMinSize(minHeight = 48.dp)
                        .clip(CircleShape)
                        .background(bgColor)
                        .border(
                            width = 1.dp,
                            color = if (isSelected) colors.accent.copy(alpha = 0.45f) else Color.Transparent,
                            shape = CircleShape
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = ripple(color = colors.accent.copy(alpha = 0.25f)),
                            onClick = { onSelect(item.route) }
                        )
                        .padding(horizontal = 6.dp, vertical = 8.dp)
                        .testTag("nav_${item.route}"),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (isSelected) item.selectedIcon else item.unselectedIcon,
                        contentDescription = item.label,
                        tint = fgColor,
                        modifier = Modifier.size(20.dp)
                    )
                    AnimatedVisibility(visible = isSelected) {
                        Row {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = fgColor,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Spring scale-in dialog container for Liquid Glass modals and confirmations.
 */
@Composable
fun SpringGlassDialog(
    onDismiss: () -> Unit,
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = GitDeckTheme.colors
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        AnimatedVisibility(
            visible = true,
            enter = scaleIn(initialScale = 0.90f, animationSpec = spring(dampingRatio = 0.72f, stiffness = 420f)) + fadeIn(tween(150)),
            exit = scaleOut(targetScale = 0.92f) + fadeOut(tween(120))
        ) {
            GlassCard(
                modifier = modifier
                    .fillMaxWidth()
                    .imePadding()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                backgroundColor = colors.bgSurface,
                borderColor = colors.borderStrong,
                contentPadding = 20.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = colors.textPrimary
                    )
                    if (!subtitle.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.textSecondary
                        )
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                    content()
                }
            }
        }
    }
}

/**
 * Reusable confirmation dialog for destructive actions (optionally requiring typing a confirmation string).
 */
@Composable
fun ConfirmDestructiveDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    requiredTypeText: String? = null,
    isBusy: Boolean = false
) {
    var typed by remember { mutableStateOf("") }
    val confirmEnabled = !isBusy && (requiredTypeText == null || typed.trim() == requiredTypeText.trim())

    SpringGlassDialog(onDismiss = onDismiss, title = title, subtitle = message) {
        if (requiredTypeText != null) {
            LiquidTextField(
                value = typed,
                onValueChange = { typed = it },
                placeholder = requiredTypeText,
                label = "Type '$requiredTypeText' to confirm",
                monospace = true,
                testTag = "confirm_type_input"
            )
            Spacer(modifier = Modifier.height(16.dp))
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            LiquidPillButton(
                text = "Cancel",
                onClick = onDismiss,
                variant = LiquidPillVariant.Ghost,
                enabled = !isBusy,
                modifier = Modifier.weight(1f).testTag("confirm_cancel_button")
            )
            LiquidPillButton(
                text = if (isBusy) "Working..." else confirmLabel,
                onClick = onConfirm,
                variant = LiquidPillVariant.Danger,
                enabled = confirmEnabled,
                loading = isBusy,
                modifier = Modifier.weight(1f).testTag("confirm_destructive_button")
            )
        }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val colors = GitDeckTheme.colors
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = colors.textSecondary
        )
        if (trailing != null) {
            trailing()
        }
    }
}
