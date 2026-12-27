package io.github.zhengziyi0117.termkite.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

data class AgentBrandMeta(
    val key: String,
    val displayName: String,
    val shortTag: String,
    @DrawableRes val monoDrawableRes: Int?,
    @DrawableRes val colorDrawableRes: Int? = null,
    val brandDark: Color,
    val containerDark: Color,
    val accentHex: String,
) {
    val hasDistinctBrandIcon: Boolean get() = monoDrawableRes != null || colorDrawableRes != null
}

fun resolveAgentBrand(rawKind: String?): AgentBrandMeta {
    val raw = rawKind.orEmpty().trim().lowercase()
    // ACP provider IDs are host-controlled identifiers, not native brand aliases.
    val lower = raw.takeUnless { it.startsWith("acp:") }.orEmpty()
    return when {
        lower.contains("agy") || lower.contains("antigravity") -> AgentBrandMeta(
            key = "agy",
            displayName = "Antigravity",
            shortTag = "Agy",
            monoDrawableRes = R.drawable.ic_agent_agy,
            colorDrawableRes = R.drawable.ic_agent_agy_color,
            brandDark = Color(0xFF8AB4F8),
            containerDark = Color(0xFF172840),
            accentHex = "#3186FF",
        )
        lower.contains("claude") -> AgentBrandMeta(
            key = "claude",
            displayName = "Claude",
            shortTag = "Claude",
            monoDrawableRes = R.drawable.ic_agent_claude,
            brandDark = Color(0xFFF09A7B),
            containerDark = Color(0xFF3A221A),
            accentHex = "#D97757",
        )
        lower.contains("codex") || lower.contains("openai") || lower.contains("gpt") -> AgentBrandMeta(
            key = "codex",
            displayName = "Codex",
            shortTag = "Codex",
            monoDrawableRes = R.drawable.ic_agent_codex,
            brandDark = Color(0xFF34D399),
            containerDark = Color(0xFF14322A),
            accentHex = "#10A37F",
        )
        lower.contains("gemini") -> AgentBrandMeta(
            key = "gemini",
            displayName = "Gemini",
            shortTag = "Gemini",
            monoDrawableRes = R.drawable.ic_agent_gemini,
            colorDrawableRes = R.drawable.ic_agent_gemini_color,
            brandDark = Color(0xFF93C5FD),
            containerDark = Color(0xFF182847),
            accentHex = "#4E7BF5",
        )
        lower.contains("cursor") -> AgentBrandMeta(
            key = "cursor",
            displayName = "Cursor",
            shortTag = "Cursor",
            monoDrawableRes = R.drawable.ic_agent_cursor,
            brandDark = Color(0xFF5EEAD4),
            containerDark = Color(0xFF132E2B),
            accentHex = "#14B8A6",
        )
        lower.contains("deepseek") -> AgentBrandMeta(
            key = "deepseek",
            displayName = "DeepSeek",
            shortTag = "DeepSeek",
            monoDrawableRes = R.drawable.ic_agent_deepseek,
            brandDark = Color(0xFF8CA4FF),
            containerDark = Color(0xFF1C2447),
            accentHex = "#4D6BFE",
        )
        else -> AgentBrandMeta(
            key = raw.ifBlank { "ai" },
            displayName = rawKind?.trim()?.ifBlank { "AI" } ?: "AI",
            shortTag = rawKind?.trim()?.take(8)?.ifBlank { "AI" } ?: "AI",
            monoDrawableRes = null,
            brandDark = Color(0xFFA5B4FC),
            containerDark = Color(0xFF232248),
            accentHex = "#6366F1",
        )
    }
}

private val LEADING_HARNESS_PREFIX_RE = Regex(
    """^(?:agy|antigravity|claude(?:\s+code)?|codex|cursor(?:\s+agent)?|gemini|deepseek)\s*[·•:\-|/]\s*""",
    RegexOption.IGNORE_CASE,
)

/**
 * Strips redundant harness prefix such as `"Agy · RustProject"` -> `"RustProject"`
 * when a distinctive brand avatar is already rendered alongside the title.
 */
fun stripLeadingHarnessPrefix(title: String, agentKind: String?): String {
    val trimmed = title.trim()
    if (trimmed.isEmpty()) return ""
    val brand = resolveAgentBrand(agentKind)
    if (!brand.hasDistinctBrandIcon) return trimmed
    val stripped = LEADING_HARNESS_PREFIX_RE.replaceFirst(trimmed, "").trim()
    return stripped.ifEmpty { trimmed }
}

@Composable
fun AgentBrandGlyph(
    agentKind: String?,
    modifier: Modifier = Modifier,
    size: Dp = 18.dp,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    val meta = resolveAgentBrand(agentKind)
    if (meta.monoDrawableRes != null) {
        Icon(
            painter = painterResource(meta.monoDrawableRes),
            contentDescription = meta.displayName,
            tint = tint,
            modifier = modifier.size(size),
        )
    } else {
        Icon(
            imageVector = Icons.Outlined.AutoAwesome,
            contentDescription = meta.displayName,
            tint = tint,
            modifier = modifier.size(size),
        )
    }
}

@Composable
fun AgentBrandAvatar(
    agentKind: String?,
    size: Dp = 40.dp,
    isAgent: Boolean = true,
    status: String = "idle",
    connectionDotColor: Color? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val glyphSize = size * 0.72f
    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center,
    ) {
        if (isAgent) {
            AgentBrandGlyph(
                agentKind = agentKind,
                size = glyphSize,
                tint = if (status == "waiting") SemanticColors.Amber else cs.onSurface,
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Layers,
                contentDescription = null,
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(glyphSize),
            )
        }
        if (status == "working") {
            CircularProgressIndicator(
                modifier = Modifier.size(size),
                strokeWidth = 2.dp,
                color = cs.primary,
            )
        }
        if (connectionDotColor != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(connectionDotColor)
                    .border(1.5.dp, cs.background, CircleShape),
            )
        }
    }
}

/**
 * Renders a crisp circular badge Bitmap for system notifications / HyperIsland / Live Updates.
 */
fun renderAgentNotificationBadge(
    context: Context,
    agentKind: String?,
    status: String = "idle",
    sizePx: Int = 96,
): Bitmap {
    val meta = resolveAgentBrand(agentKind)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val radius = sizePx / 2f

    val bgColor = when (status) {
        "waiting" -> 0xFF3D2808.toInt()
        else -> meta.containerDark.toArgb()
    }
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = bgColor
        style = Paint.Style.FILL
    }
    canvas.drawCircle(radius, radius, radius, bgPaint)

    val ringColor = when (status) {
        "waiting" -> 0xFFF59E0B.toInt()
        "working" -> meta.brandDark.toArgb()
        else -> 0x33FFFFFF
    }
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ringColor
        style = Paint.Style.STROKE
        strokeWidth = sizePx * 0.055f
    }
    canvas.drawCircle(radius, radius, radius - ringPaint.strokeWidth / 2f, ringPaint)

    val drawableRes = when {
        status == "waiting" -> meta.monoDrawableRes ?: R.drawable.ic_stat_termkite
        meta.colorDrawableRes != null -> meta.colorDrawableRes
        meta.monoDrawableRes != null -> meta.monoDrawableRes
        else -> R.drawable.ic_stat_termkite
    }
    val drawable = ContextCompat.getDrawable(context, drawableRes)?.mutate()
    if (drawable != null) {
        if (status == "waiting") {
            drawable.setTint(0xFFF59E0B.toInt())
        } else if (meta.colorDrawableRes == null) {
            drawable.setTint(meta.brandDark.toArgb())
        }
        val pad = (sizePx * 0.24f).toInt()
        drawable.setBounds(pad, pad, sizePx - pad, sizePx - pad)
        drawable.draw(canvas)
    }
    return bmp
}
