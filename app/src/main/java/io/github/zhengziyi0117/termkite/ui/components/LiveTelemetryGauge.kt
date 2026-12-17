package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.platform.LocalResources
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

/**
 * Clean single-ring Context window usage gauge for the chat TopBar.
 *
 * Keeps the TopBar focused on the active conversation's context occupancy; remaining account
 * quota is surfaced in the sheet and only emits a tiny warning dot here when running low (<= 20%).
 */
@Composable
fun LiveContextQuotaGauge(
    contextPercent: Int,
    quotaRemainingPercent: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    windowLabel: String = "",
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val hasContext = contextPercent in 0..100
    val hasQuota = quotaRemainingPercent in 0..100
    val lowQuota = quotaRemainingPercent in 0..20
    val hasWindow = !hasContext && windowLabel.isNotBlank()

    val desc = buildString {
        append(localized.getString(R.string.ai_context_and_usage))
        if (hasContext) append(localized.getString(R.string.ai_of_context_used, contextPercent))
        else if (hasWindow) append(localized.getString(R.string.ai_context_window_tokens_used_not_reported, windowLabel))
        if (hasQuota) append(localized.getString(R.string.ai_of_account_quota_left, quotaRemainingPercent))
    }

    val contextColor = when {
        !hasContext -> cs.onSurfaceVariant.copy(alpha = 0.55f)
        contextPercent >= 85 -> cs.error
        contextPercent >= 60 -> SemanticColors.Amber
        else -> cs.primary
    }

    val lowQuotaColor = if (quotaRemainingPercent <= 10) cs.error else SemanticColors.Amber
    val label = when {
        hasContext -> "$contextPercent%"
        hasWindow -> windowLabel
        else -> "—"
    }

    Box(
        modifier = modifier
            .size(36.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = desc }
            .padding(2.dp),
        contentAlignment = Alignment.Center,
    ) {
        SingleContextRing(
            fraction = if (hasContext) contextPercent / 100f else 0f,
            label = label,
            activeColor = contextColor,
            trackColor = cs.onSurfaceVariant.copy(alpha = 0.16f),
            labelColor = if (hasContext) cs.onSurface else cs.onSurfaceVariant,
            size = 32.dp,
        )
        if (lowQuota) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(lowQuotaColor)
                    .border(1.5.dp, cs.background, CircleShape),
            )
        }
    }
}

@Composable
private fun SingleContextRing(
    fraction: Float,
    label: String,
    activeColor: Color,
    trackColor: Color,
    labelColor: Color,
    size: Dp = 32.dp,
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
            val strokePx = 2.6.dp.toPx()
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
            fontSize = if (label.length >= 4) 7.sp else 8.5.sp,
            color = labelColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}
