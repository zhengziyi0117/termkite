package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatProgressPolicyTest {

    @Test
    fun genericWorkingShowsOnlyThinkingIndicator() {
        val state = resolveChatProgressUiState(
            liveStatus = "working",
            statusMessage = "正在思考并执行任务…",
            compactingActive = false,
            compactingBaselinePct = -1,
            currentContextPct = 31,
            commandFeedback = null,
        )
        assertFalse(state.showCompactingBanner)
        assertTrue(state.showThinkingIndicator)
        assertFalse(state.showCommandFeedback)
    }

    @Test
    fun localCompactingSuppressesDuplicateThinkingIndicator() {
        val state = resolveChatProgressUiState(
            liveStatus = "working",
            statusMessage = "正在压缩上下文…",
            compactingActive = true,
            compactingBaselinePct = 42,
            currentContextPct = 31,
            commandFeedback = "上下文已压缩",
        )
        assertTrue(state.showCompactingBanner)
        assertFalse(state.showThinkingIndicator)
        assertFalse(state.showCommandFeedback)
        assertEquals(42, state.compactingDisplayPercent)
    }

    @Test
    fun remoteCompactingFallsBackToCurrentContextPercentWithoutDuplicate() {
        val state = resolveChatProgressUiState(
            liveStatus = "working",
            statusMessage = "正在压缩上下文…",
            compactingActive = false,
            compactingBaselinePct = -1,
            currentContextPct = 31,
            commandFeedback = null,
        )
        assertTrue(state.showCompactingBanner)
        assertFalse(state.showThinkingIndicator)
        assertEquals(31, state.compactingDisplayPercent)
    }

    @Test
    fun providerProseIsNotACompactionSignal() {
        val state = resolveChatProgressUiState(
            liveStatus = "working",
            statusMessage = "正在计算压缩文件大小…",
            compactingActive = false,
            compactingBaselinePct = -1,
            currentContextPct = 31,
            commandFeedback = null,
        )
        assertFalse(state.showCompactingBanner)
        assertTrue(state.showThinkingIndicator)
    }

    @Test
    fun idleStatusNeverShowsStaleCompactingBannerEvenIfStatusMessageMentionsCompact() {
        val state = resolveChatProgressUiState(
            liveStatus = "idle",
            statusMessage = "上下文已压缩",
            compactingActive = false,
            compactingBaselinePct = -1,
            currentContextPct = 4,
            commandFeedback = "上下文已压缩（31% → 4%）",
        )
        assertFalse(state.showCompactingBanner)
        assertFalse(state.showThinkingIndicator)
        assertTrue(state.showCommandFeedback)
    }
}
