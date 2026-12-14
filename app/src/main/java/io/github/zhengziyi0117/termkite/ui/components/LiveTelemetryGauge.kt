package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

/**
 * Live animated circular progress gauge(s) for the chat TopBar, replacing the static DataUsage icon.
 *
 * - Ring 1 (when contextPercent >= 0, or placeholder when both are unknown): Context window usage %
 *   (primary -> amber -> error as usage climbs).
 * - Ring 2 (when quotaRemainingPercent >= 0): Remaining model quota %
 *   (emerald -> amber -> error as remaining drops).
 */
@Composable
fun LiveContextQuotaGauge(
    contextPercent: Int,
    quotaRemainingPercent: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val hasContext = contextPercent in 0..100
    val hasQuota = quotaRemainingPercent in 0..100

    val desc = buildString {
        append("额度与上下文")
        if (hasContext) append("，上下文已用 $contextPercent%")
        if (hasQuota) append("，剩余额度 $quotaRemainingPercent%")
    }

    val contextColor = when {
        !hasContext -> cs.onSurfaceVariant.copy(alpha = 0.55f)
        contextPercent >= 85 -> cs.error
        contextPercent >= 60 -> SemanticColors.Amber
        else -> cs.primary
    }

    val quotaColor = when {
        quotaRemainingPercent <= 15 -> cs.error
        quotaRemainingPercent <= 35 -> SemanticColors.Amber
        else -> SemanticColors.Emerald
    }

    val showBoth = hasContext && hasQuota
    val capsuleBg = if (showBoth) cs.surfaceContainerHigh.copy(alpha = 0.72f) else Color.Transparent

    Box(
        modifier = modifier
            .height(34.dp)
            .clip(CircleShape)
            .background(capsuleBg)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = desc }
            .padding(horizontal = if (showBoth) 4.dp else 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (hasContext || !hasQuota) {
                MiniLiveRingGauge(
                    fraction = if (hasContext) contextPercent / 100f else 0f,
                    label = if (hasContext) "$contextPercent" else "—",
                    activeColor = contextColor,
                    trackColor = cs.onSurfaceVariant.copy(alpha = 0.16f),
                    labelColor = if (hasContext) cs.onSurface else cs.onSurfaceVariant,
                    size = 26.dp,
                )
            }
            if (hasQuota) {
                MiniLiveRingGauge(
                    fraction = quotaRemainingPercent / 100f,
                    label = "$quotaRemainingPercent",
                    activeColor = quotaColor,
                    trackColor = quotaColor.copy(alpha = 0.16f),
                    labelColor = quotaColor,
                    size = 26.dp,
                )
            }
        }
    }
}

@Composable
private fun MiniLiveRingGauge(
    fraction: Float,
    label: String,
    activeColor: Color,
    trackColor: Color,
    labelColor: Color,
    size: Dp = 26.dp,
) {
    val animatedFraction by animateFloatAsState(
        targetValue = fraction.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
        label = "liveRingFraction",
    )

    Box(
        modifier = Modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val strokePx = 2.4.dp.toPx()
            val inset = strokePx / 2f
            val arcSize = Size(this.size.width - strokePx, this.size.height - strokePx)
            val topLeft = Offset(inset, inset)

            drawArc(
                color = trackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            if (animatedFraction > 0.005f) {
                drawArc(
                    color = activeColor,
                    startAngle = -90f,
                    sweepAngle = (animatedFraction * 360f).coerceAtLeast(10f),
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width = strokePx, cap = StrokeCap.Round),
                )
            }
        }
        Text(
            text = label,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            fontSize = if (label.length >= 3) 7.5.sp else 9.sp,
            color = labelColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}
