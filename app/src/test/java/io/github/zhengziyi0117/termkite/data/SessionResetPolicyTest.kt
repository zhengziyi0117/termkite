package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.BackgroundActivityDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.PendingApprovalDto
import io.github.zhengziyi0117.termkite.nativecore.PendingQuestionDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionResetPolicyTest {
    @Test
    fun checkGuardBlocksUnsafeStatesAndAllowsIdleOrDone() {
        val disconnected = SessionResetPolicy.checkGuard(
            connected = false,
            resetting = false,
            liveStatus = "idle",
            hasPendingApproval = false,
        )
        assertTrue(disconnected is SessionResetGuard.Blocked)
        assertTrue((disconnected as SessionResetGuard.Blocked).shouldReconnect)

        val resetting = SessionResetPolicy.checkGuard(
            connected = true,
            resetting = true,
            liveStatus = "idle",
            hasPendingApproval = false,
        )
        assertTrue(resetting is SessionResetGuard.Blocked)

        val exited = SessionResetPolicy.checkGuard(
            connected = true,
            resetting = false,
            liveStatus = "exited",
            hasPendingApproval = false,
        )
        assertTrue(exited is SessionResetGuard.Blocked)

        val working = SessionResetPolicy.checkGuard(
            connected = true,
            resetting = false,
            liveStatus = "working",
            hasPendingApproval = false,
        )
        assertTrue(working is SessionResetGuard.Blocked)

        val waiting = SessionResetPolicy.checkGuard(
            connected = true,
            resetting = false,
            liveStatus = "waiting",
            hasPendingApproval = false,
        )
        assertTrue(waiting is SessionResetGuard.Blocked)

        val approval = SessionResetPolicy.checkGuard(
            connected = true,
            resetting = false,
            liveStatus = "idle",
            hasPendingApproval = true,
        )
        assertTrue(approval is SessionResetGuard.Blocked)

        assertEquals(
            SessionResetGuard.Allowed,
            SessionResetPolicy.checkGuard(
                connected = true,
                resetting = false,
                liveStatus = "idle",
                hasPendingApproval = false,
            ),
        )
        assertEquals(
            SessionResetGuard.Allowed,
            SessionResetPolicy.checkGuard(
                connected = true,
                resetting = false,
                liveStatus = "done",
                hasPendingApproval = false,
            ),
        )
    }

    @Test
    fun classifySendOutcomeDistinguishesConfirmedAmbiguousAndFailed() {
        assertEquals(
            SessionResetSendOutcome.Confirmed,
            SessionResetPolicy.classifySendOutcome(Result.success(Unit)),
        )
        assertEquals(
            SessionResetSendOutcome.Ambiguous,
            SessionResetPolicy.classifySendOutcome(
                Result.failure(IllegalStateException("${RustBridge.SEND_AMBIGUOUS_PREFIX}Ai RPC `agent.prompt` timed out")),
            ),
        )
        assertEquals(
            SessionResetSendOutcome.Ambiguous,
            SessionResetPolicy.classifySendOutcome(
                Result.failure(RuntimeException("SSH command timed out")),
            ),
        )
        val failed = SessionResetPolicy.classifySendOutcome(
            Result.failure(IllegalStateException("pane closed")),
        )
        assertEquals(SessionResetSendOutcome.Failed("pane closed"), failed)
    }

    @Test
    fun buildResetSnapshotPreservesModelButResetsCodexAutoAccess() {
        val previous = AiChatSnapshotDto(
            targetId = "w1:p1",
            source = "codex_app_server",
            agentKind = "Codex",
            status = "done",
            statusMessage = "完成",
            sessionTitle = "Old conversation",
            sessionSummary = "Old summary",
            messages = listOf(ChatMessageDto(id = "u1", role = "user", text = "hello")),

            context = ChatContextInfoDto(
                model = "gpt-5.4",
                reasoningEffort = "high",
                serviceTier = "fast",
                sessionId = "old-sess-id",
                cwd = "/repo",
                contextTokens = 12_000,
                contextWindow = 272_000,
                contextPercent = 4,
                outputTokens = 800,
                totalInputTokens = 1_500,
                cacheReadTokens = 40_000,
                avgTokensPerSecond = 88.5,
                lastTokensPerSecond = 92.0,
                totalCostUsd = 0.25,
                turnCount = 2,
                permissionMode = "auto",
                availableModels = listOf("gpt-5.4"),
            ),
            pendingQuestion = PendingQuestionDto(requestId = "acp:q:1", title = "Old question"),
            pendingApproval = PendingApprovalDto(requestId = "req-1"),
            activities = listOf(BackgroundActivityDto(id = "a1", title = "task")),
        )

        val reset = SessionResetPolicy.buildResetSnapshot(
            previous = previous,
            targetId = "w1:p1",
            agentKind = "Codex",
            cwd = "/repo",
            fallbackPermissionMode = "default",
        )

        assertEquals("new_session", reset.source)
        assertEquals("idle", reset.status)
        assertEquals("", reset.statusMessage)
        assertEquals("", reset.sessionTitle)
        assertEquals("", reset.sessionSummary)
        assertTrue(reset.messages.isEmpty())
        assertTrue(reset.activities.isEmpty())
        assertNull(reset.pendingQuestion)
        assertNull(reset.pendingApproval)
        assertEquals("", reset.context.sessionId)
        assertEquals(0L, reset.context.contextTokens)
        assertEquals(-1, reset.context.contextPercent)
        assertEquals(0L, reset.context.outputTokens)
        assertEquals(0L, reset.context.totalInputTokens)
        assertEquals(0L, reset.context.cacheReadTokens)
        assertEquals(0.0, reset.context.avgTokensPerSecond, 1e-6)
        assertEquals(0.0, reset.context.lastTokensPerSecond, 1e-6)
        assertEquals(0.0, reset.context.totalCostUsd, 1e-6)
        assertEquals(0, reset.context.turnCount)
        assertEquals("gpt-5.4", reset.context.model)
        assertEquals("high", reset.context.reasoningEffort)
        assertEquals("fast", reset.context.serviceTier)
        assertEquals("/repo", reset.context.cwd)
        assertEquals("default", reset.context.permissionMode)
        assertEquals(listOf("gpt-5.4"), reset.context.availableModels)
    }

    @Test
    fun buildResetSnapshotDropsAcpYoloWhilePreservingOrdinaryModeAndModel() {
        val yoloSnap = AiChatSnapshotDto(
            targetId = "agy-1",
            source = "acp_daemon",
            agentKind = "agy",
            status = "done",
            context = ChatContextInfoDto(
                model = "gemini-pro",
                permissionMode = "yolo",
                sessionOptions = listOf(
                    io.github.zhengziyi0117.termkite.nativecore.SessionOptionDto(
                        id = "mode",
                        category = "mode",
                        currentValue = "yolo",
                    ),
                    io.github.zhengziyi0117.termkite.nativecore.SessionOptionDto(
                        id = "thought_level",
                        category = "thought_level",
                        currentValue = "high",
                    ),
                ),
            ),
        )
        val resetYolo = SessionResetPolicy.buildResetSnapshot(yoloSnap, "agy-1", "agy", "/repo", "yolo")
        assertEquals("default", resetYolo.context.permissionMode)
        assertEquals("gemini-pro", resetYolo.context.model)
        assertEquals("default", resetYolo.context.sessionOptions.first { it.id == "mode" }.currentValue)
        assertEquals("high", resetYolo.context.sessionOptions.first { it.id == "thought_level" }.currentValue)

        val safeSnap = yoloSnap.copy(context = yoloSnap.context.copy(permissionMode = "accept-edits"))
        val resetSafe = SessionResetPolicy.buildResetSnapshot(safeSnap, "agy-1", "agy", "/repo", "accept-edits")
        assertEquals("accept-edits", resetSafe.context.permissionMode)
    }
}
