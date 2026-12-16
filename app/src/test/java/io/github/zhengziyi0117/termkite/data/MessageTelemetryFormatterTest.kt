package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageTelemetryFormatterTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun formatsCompactTokensTpsDurationAndUsd() {
        assertEquals("0", MessageTelemetryFormatter.formatTokensCompact(0))
        assertEquals("670", MessageTelemetryFormatter.formatTokensCompact(670))
        assertEquals("1.2k", MessageTelemetryFormatter.formatTokensCompact(1_240))
        assertEquals("2k", MessageTelemetryFormatter.formatTokensCompact(2_000))
        assertEquals("1.50M", MessageTelemetryFormatter.formatTokensCompact(1_500_000))

        assertEquals("", MessageTelemetryFormatter.formatTps(0.0))
        assertEquals("", MessageTelemetryFormatter.formatTps(0.4))
        assertEquals("14.6 t/s", MessageTelemetryFormatter.formatTps(14.6))
        assertEquals("68 t/s", MessageTelemetryFormatter.formatTps(68.4))

        assertEquals("", MessageTelemetryFormatter.formatDuration(900))
        assertEquals("2.5s", MessageTelemetryFormatter.formatDuration(2_500))
        assertEquals("1m 15s", MessageTelemetryFormatter.formatDuration(75_000))

        assertEquals("", MessageTelemetryFormatter.formatUsd(0.002))
        assertEquals("$0.42", MessageTelemetryFormatter.formatUsd(0.42))
    }

    @Test
    fun formatsTurnCompactAndDetailAcrossHarnessShapes() {
        val agyTurn = ChatMessageDto(
            id = "a-2",
            role = "assistant",
            text = "Done.",
            inputTokens = 8_500,
            cacheReadTokens = 604_000,
            outputTokens = 1_800,
            durationMs = 16_000,
            tokensPerSecond = 112.5,
        )
        assertEquals("↓1.8k · 113 t/s", MessageTelemetryFormatter.formatTurnCompact(agyTurn))
        assertEquals(
            "输入 8.5k · 缓存 604k · 输出 1.8k · 16.0s · 113 t/s",
            MessageTelemetryFormatter.formatTurnDetail(agyTurn),
        )
        assertTrue(MessageTelemetryFormatter.hasExpandableDetail(agyTurn))

        val cursorTurn = ChatMessageDto(
            id = "cur-2",
            role = "assistant",
            text = "Hello",
            inputTokens = 120,
            cacheReadTokens = 8_000,
            outputTokens = 340,
            durationMs = 0,
            tokensPerSecond = 0.0,
        )
        assertEquals("↓340", MessageTelemetryFormatter.formatTurnCompact(cursorTurn))
        assertEquals("输入 120 · 缓存 8k · 输出 340", MessageTelemetryFormatter.formatTurnDetail(cursorTurn))
        assertTrue(MessageTelemetryFormatter.hasExpandableDetail(cursorTurn))

        val emptyTurn = ChatMessageDto(id = "a-1", role = "assistant", text = "hi")
        assertEquals("", MessageTelemetryFormatter.formatTurnCompact(emptyTurn))
        assertEquals("", MessageTelemetryFormatter.formatTurnDetail(emptyTurn))
        assertFalse(MessageTelemetryFormatter.hasExpandableDetail(emptyTurn))
    }

    @Test
    fun decodesLegacyAndTelemetryPayloadsSafely() {
        val legacyMsg = json.decodeFromString<ChatMessageDto>("""{"id":"a-1","role":"assistant","text":"ok"}""")
        assertEquals(0L, legacyMsg.inputTokens)
        assertEquals(0L, legacyMsg.outputTokens)
        assertEquals(0.0, legacyMsg.tokensPerSecond, 1e-6)

        val fullCtx = json.decodeFromString<ChatContextInfoDto>(
            """{"model":"claude-sonnet-4-6","output_tokens":500,"total_input_tokens":1200,"cache_read_tokens":50000,"avg_tokens_per_second":84.2,"last_tokens_per_second":91.0,"total_cost_usd":0.37}""",
        )
        assertEquals(500L, fullCtx.outputTokens)
        assertEquals(1200L, fullCtx.totalInputTokens)
        assertEquals(50000L, fullCtx.cacheReadTokens)
        assertEquals(84.2, fullCtx.avgTokensPerSecond, 1e-6)
        assertEquals(91.0, fullCtx.lastTokensPerSecond, 1e-6)
        assertEquals(0.37, fullCtx.totalCostUsd, 1e-6)
    }
}
