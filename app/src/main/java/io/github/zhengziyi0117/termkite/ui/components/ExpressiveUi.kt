package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import com.valentinilk.shimmer.shimmer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.annotation.DrawableRes
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Material 3 Expressive design tokens & reusable primitives shared across every TermKite screen.
 * Enforces strict 16dp horizontal gutters, 56dp top bars, borderless tonal surfaces,
 * grouped list corner geometry (22dp outer / 6dp inner / 2dp gap), and spring morphing.
 */
object ExpressiveTokens {
    val ScreenPadding: Dp = 16.dp
    val TopBarHeight: Dp = 56.dp
    val GroupGap: Dp = 2.dp
    val GroupOuterRadius: Dp = 22.dp
    val GroupInnerRadius: Dp = 6.dp
    val SectionSpacing: Dp = 14.dp

    fun <T> spatialSpring() = spring<T>(
        dampingRatio = 0.8f,
        stiffness = Spring.StiffnessMedium,
    )

    fun <T> effectsSpring() = spring<T>(
        dampingRatio = 1.0f,
        stiffness = 1600f,
    )
}

/**
 * Computes Material 3 Expressive segmented/grouped item shape:
 * outer corners are 22dp, inner adjoining corners are 6dp, paired with 2dp spacing.
 */
fun groupedItemShape(index: Int, count: Int): RoundedCornerShape {
    val outer = ExpressiveTokens.GroupOuterRadius
    val inner = ExpressiveTokens.GroupInnerRadius
    return when {
        count <= 1 -> RoundedCornerShape(outer)
        index == 0 -> RoundedCornerShape(topStart = outer, topEnd = outer, bottomStart = inner, bottomEnd = inner)
        index == count - 1 -> RoundedCornerShape(topStart = inner, topEnd = inner, bottomStart = outer, bottomEnd = outer)
        else -> RoundedCornerShape(inner)
    }
}

/**
 * Unified 56dp borderless M3E top bar with strict 16dp start alignment and clean icon actions.
 */
@Composable
fun ExpressiveTopBar(
    title: String,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    titleExtra: (@Composable RowScope.() -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(ExpressiveTokens.TopBarHeight)
            .padding(
                start = if (leading != null) 4.dp else ExpressiveTokens.ScreenPadding,
                end = 8.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
        }
        Row(
            modifier = Modifier
                .weight(1f)
                .then(
                    if (onTitleClick != null) {
                        Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(onClick = onTitleClick)
                            .padding(horizontal = 4.dp, vertical = 6.dp)
                    } else {
                        Modifier
                    },
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = cs.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (titleExtra != null) {
                titleExtra()
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            content = actions,
        )
    }
}

/**
 * Compact M3E section header aligned strictly with grouped list content.
 */
@Composable
fun ExpressiveSectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    count: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 6.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = cs.primary,
            modifier = Modifier.weight(1f),
        )
        if (count != null) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.labelSmall,
                fontFamily = FontFamily.Monospace,
                color = cs.onSurfaceVariant,
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(8.dp))
            trailing()
        }
    }
}

/** Decorative symbol for a row whose text already names the item. */
@Composable
internal fun ListLeadingIcon(
    icon: ImageVector,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
}

/**
 * M3E borderless grouped row surface with spring-morphed press state.
 */
@Composable
fun ExpressiveGroupedRow(
    shape: Shape,
    modifier: Modifier = Modifier,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = shape,
        color = containerColor,
        tonalElevation = 0.dp,
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
        content = content,
    )
}

/**
 * M3E shape-morphing circular/squircle icon button (40dp visual inside clean touch slot).
 */
@Composable
fun ExpressiveIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    containerColor: Color = Color.Transparent,
    contentColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    size: Dp = 40.dp,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
) {
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val corner by animateDpAsState(
        targetValue = if (pressed) 12.dp else size / 2,
        animationSpec = ExpressiveTokens.spatialSpring(),
        label = "icon_btn_corner",
    )
    val bg by animateColorAsState(
        targetValue = when {
            enabled -> containerColor
            containerColor.alpha == 0f -> Color.Transparent
            else -> containerColor.copy(alpha = containerColor.alpha * 0.45f)
        },
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "icon_btn_bg",
    )
    val fg by animateColorAsState(
        targetValue = if (enabled) contentColor else contentColor.copy(alpha = contentColor.alpha * 0.34f),
        animationSpec = ExpressiveTokens.effectsSpring(),
        label = "icon_btn_fg",
    )

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(bg)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = LocalIndication.current,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = fg,
            modifier = Modifier.size(iconSize),
        )
    }
}

/**
 * M3E Connected Button Group: selected item morphs to full pill (50%), unselected items stay connected
 * with 2dp spacing and small inner corners. Supports optional leading icon per segment.
 */
data class SegmentedOption<T>(
    val value: T,
    val label: String,
    val icon: ImageVector? = null,
    @DrawableRes val drawableRes: Int? = null,
)

@Composable
fun <T> ExpressiveSegmentedGroup(
    options: List<SegmentedOption<T>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 38.dp,
) {
    val cs = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { idx, opt ->
            val isSelected = opt.value == selected
            val outerCorner = 20.dp
            val innerCorner = 6.dp
            val startCorner by animateDpAsState(
                targetValue = when {
                    isSelected -> 20.dp
                    idx == 0 -> outerCorner
                    else -> innerCorner
                },
                animationSpec = ExpressiveTokens.spatialSpring(),
                label = "seg_start_$idx",
            )
            val endCorner by animateDpAsState(
                targetValue = when {
                    isSelected -> 20.dp
                    idx == options.lastIndex -> outerCorner
                    else -> innerCorner
                },
                animationSpec = ExpressiveTokens.spatialSpring(),
                label = "seg_end_$idx",
            )
            val bg by animateColorAsState(
                targetValue = if (isSelected) cs.primaryContainer else cs.surfaceContainerHigh,
                animationSpec = ExpressiveTokens.effectsSpring(),
                label = "seg_bg_$idx",
            )
            val fg by animateColorAsState(
                targetValue = if (isSelected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                animationSpec = ExpressiveTokens.effectsSpring(),
                label = "seg_fg_$idx",
            )
            val shape = RoundedCornerShape(
                topStart = startCorner,
                bottomStart = startCorner,
                topEnd = endCorner,
                bottomEnd = endCorner,
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(height)
                    .clip(shape)
                    .background(bg)
                    .clickable {
                        if (!isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onSelect(opt.value)
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(horizontal = 6.dp),
                ) {
                    if (opt.drawableRes != null) {
                        Icon(
                            painter = painterResource(opt.drawableRes),
                            contentDescription = opt.label,
                            tint = fg,
                            modifier = Modifier.size(15.dp),
                        )
                    } else if (opt.icon != null) {
                        Icon(
                            imageVector = opt.icon,
                            contentDescription = opt.label,
                            tint = fg,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    if (opt.label.isNotEmpty()) {
                        Text(
                            text = opt.label,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = fg,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Tiny M3E status dot + count indicator for top bars (replaces bulky metric dashboards).
 */
@Composable
fun ExpressiveMiniStat(
    dotColor: Color,
    text: String,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(cs.surfaceContainerHigh)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(6.dp)
                .clip(CircleShape)
                .background(dotColor),
        )
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = FontFamily.Monospace,
            color = cs.onSurface,
            maxLines = 1,
        )
    }
}

/**
 * Ultra-clean borderless empty state: one expressive icon tile, one concise title, one pill CTA.
 */
@Composable
fun ExpressiveEmptyState(
    icon: ImageVector,
    title: String,
    actionLabel: String? = null,
    actionIcon: ImageVector? = null,
    onAction: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(22.dp))
                .background(cs.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.onPrimaryContainer,
                modifier = Modifier.size(30.dp),
            )
        }
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = cs.onSurface,
        )
        if (actionLabel != null && onAction != null) {
            Button(
                onClick = onAction,
                shape = CircleShape,
            ) {
                if (actionIcon != null) {
                    Icon(actionIcon, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                Text(actionLabel)
            }
        }
    }
}

/**
 * Official Material 3 Expressive morphing polygon LoadingIndicator wrapper.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveLoadingIndicator(
    modifier: Modifier = Modifier,
    size: Dp = 36.dp,
    color: Color = MaterialTheme.colorScheme.primary,
) {
    LoadingIndicator(
        modifier = modifier.size(size),
        color = color,
    )
}

/**
 * Official Material 3 Expressive wavy progress indicator (determinate or indeterminate).
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressiveWavyProgress(
    progress: Float? = null,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
) {
    if (progress != null) {
        val clamped = progress.coerceIn(0f, 1f)
        LinearWavyProgressIndicator(
            progress = { clamped },
            modifier = modifier.fillMaxWidth(),
            color = color,
            trackColor = trackColor,
        )
    } else {
        LinearWavyProgressIndicator(
            modifier = modifier.fillMaxWidth(),
            color = color,
            trackColor = trackColor,
        )
    }
}

/**
 * Material 3 Expressive PullToRefreshBox with morphing polygon LoadingIndicator.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ExpressivePullToRefreshBox(
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val state = rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = isRefreshing,
        onRefresh = onRefresh,
        state = state,
        modifier = modifier,
        indicator = {
            PullToRefreshDefaults.LoadingIndicator(
                state = state,
                isRefreshing = isRefreshing,
                modifier = Modifier.align(Alignment.TopCenter),
            )
        },
        content = content,
    )
}

/**
 * Shimmering grouped-row skeleton loader for lists (Ai conversations, SFTP directories, quotas).
 */
@Composable
fun ShimmerListSkeleton(
    rowCount: Int = 6,
    iconSize: Dp = 40.dp,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shimmer()
            .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
    ) {
        repeat(rowCount) { idx ->
            Surface(
                shape = groupedItemShape(idx, rowCount),
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(iconSize)
                            .clip(CircleShape)
                            .background(cs.surfaceContainerHighest),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(if (idx % 2 == 0) 0.56f else 0.72f)
                                .height(13.dp)
                                .clip(CircleShape)
                                .background(cs.surfaceContainerHighest),
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(if (idx % 2 == 0) 0.38f else 0.48f)
                                .height(10.dp)
                                .clip(CircleShape)
                                .background(cs.surfaceContainerHigh),
                        )
                    }
                }
            }
        }
    }
}

/**
 * Shimmering chat message skeleton displayed while initial transcript snapshot is loading.
 */
@Composable
fun ShimmerChatSkeleton(
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .fillMaxWidth()
            .shimmer()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // User bubble skeleton
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.58f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(cs.primaryContainer.copy(alpha = 0.55f)),
            )
        }
        // Assistant message skeleton
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(22.dp)
                        .clip(CircleShape)
                        .background(cs.surfaceContainerHighest),
                )
                Box(
                    modifier = Modifier
                        .width(64.dp)
                        .height(12.dp)
                        .clip(CircleShape)
                        .background(cs.surfaceContainerHighest),
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .height(13.dp)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerHighest),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.78f)
                    .height(13.dp)
                    .clip(CircleShape)
                    .background(cs.surfaceContainerHighest),
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(74.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(cs.surfaceContainerHigh),
            )
        }
    }
}
