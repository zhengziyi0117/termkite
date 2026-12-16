package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pure formatting helpers for per-turn and session-level token and TPS telemetry.
 */
object MessageTelemetryFormatter {
    fun formatTokensCompact(tokens: Long): String = when {
        tokens <= 0L -> "0"
        tokens < 1_000L -> tokens.toString()
        tokens < 1_000_000L -> {
            val formatted = String.format(Locale.US, "%.1fk", tokens / 1_000.0)
            if (formatted.endsWith(".0k")) formatted.removeSuffix(".0k") + "k" else formatted
        }
        else -> String.format(Locale.US, "%.2fM", tokens / 1_000_000.0)
    }

    fun formatTps(tps: Double): String {
        if (!tps.isFinite() || tps < 0.5) return ""
        return if (tps < 20.0) {
            String.format(Locale.US, "%.1f t/s", tps)
        } else {
            "${tps.roundToInt()} t/s"
        }
    }

    fun formatDuration(durationMs: Long): String {
        if (durationMs < 1_000L) return ""
        val totalSecs = durationMs / 1_000L
        return if (totalSecs < 60L) {
            String.format(Locale.US, "%.1fs", durationMs / 1_000.0)
        } else {
            val mins = totalSecs / 60L
            val secs = totalSecs % 60L
            "${mins}m ${secs}s"
        }
    }

    fun formatUsd(usd: Double): String {
        if (!usd.isFinite() || usd < 0.005) return ""
        return String.format(Locale.US, "$%.2f", usd)
    }

    fun formatTurnCompact(msg: ChatMessageDto): String {
        val tokenPart = when {
            msg.outputTokens > 0L -> "↓${formatTokensCompact(msg.outputTokens)}"
            msg.inputTokens > 0L -> "↑${formatTokensCompact(msg.inputTokens)}"
            else -> null
        }
        val tpsPart = formatTps(msg.tokensPerSecond).takeIf { it.isNotEmpty() }
        return listOfNotNull(tokenPart, tpsPart).joinToString(" · ")
    }

    fun formatTurnDetail(msg: ChatMessageDto): String {
        val parts = buildList {
            if (msg.inputTokens > 0L) add("输入 ${formatTokensCompact(msg.inputTokens)}")
            if (msg.cacheReadTokens > 0L) add("缓存 ${formatTokensCompact(msg.cacheReadTokens)}")
            if (msg.outputTokens > 0L) add("输出 ${formatTokensCompact(msg.outputTokens)}")
            formatDuration(msg.durationMs).takeIf { it.isNotEmpty() }?.let { add(it) }
            formatTps(msg.tokensPerSecond).takeIf { it.isNotEmpty() }?.let { add(it) }
        }
        return parts.joinToString(" · ")
    }

    fun hasExpandableDetail(msg: ChatMessageDto): Boolean {
        val compact = formatTurnCompact(msg)
        val detail = formatTurnDetail(msg)
        return compact.isNotEmpty() && detail.isNotEmpty() && detail != compact
    }
}
