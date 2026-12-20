package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.*
import org.junit.Assert.*
import org.junit.Test

class CodexAccessPolicyTest {
    @Test fun nativeReviewIsDistinctFromLegacyAutoAndDoesNotCarryOver() {
        val choices = listOf("default", "approve-for-me", "full", "read-only", "auto")
        val option = SessionOptionDto(id = "mode", choices = choices.map { SessionChoiceDto(it) })
        val context = ChatContextInfoDto(
            permissionMode = "approve-for-me", supportedControls = listOf("mode"), sessionOptions = listOf(option),
        )
        assertEquals(choices.dropLast(1), DaemonUiPolicy.codexPicker(context).sessionOptions.single().choices.map { it.value })
        assertEquals(choices, DaemonUiPolicy.picker(context).sessionOptions.single().choices.map { it.value })
        assertTrue(DaemonUiPolicy.canSelectCodexMode("approve-for-me", option))
        assertTrue(DaemonUiPolicy.canSelectCodexMode("plan", option))
        assertFalse(DaemonUiPolicy.canSelectCodexMode("approve-for-me", option.copy(choices = emptyList())))
        assertFalse(DaemonUiPolicy.canSelectCodexMode("full", option))
        assertFalse(DaemonUiPolicy.canSelectCodexMode("auto", option))
        val live = AiChatSnapshotDto(targetId = "target", source = "codex_app_server", context = context)
        assertEquals("default", SessionResetPolicy.buildResetSnapshot(live, "target", "codex", "/work", "").context.permissionMode)
        for (cmd in listOf("/permissions", "/approvals")) {
            assertEquals(HarnessCommandAction.OpenModeAndPermissions, HarnessCommandAdapter.resolve(AgentHarness.CODEX, cmd))
        }
    }

    @Test fun fullRequiresTheCurrentIdleNativeThreadAndAdvertisedChoice() {
        val option = SessionOptionDto(id = "mode", choices = listOf(SessionChoiceDto("full")))
        val context = ChatContextInfoDto(sessionId = "thread-1", supportedControls = listOf("mode"), sessionOptions = listOf(option))
        val live = AiChatSnapshotDto(targetId = "target", source = "codex_app_server", context = context)
        fun command(s: AiChatSnapshotDto?) = DaemonUiPolicy.fullAccessCommand("target", "thread-1", s)
        assertEquals("/mode full thread-1", command(live))
        val reset = SessionResetPolicy.buildResetSnapshot(
            live.copy(context = context.copy(permissionMode = "full")), "target", "codex", "/work", "full",
        )
        assertEquals("default", reset.context.permissionMode)
        assertTrue(reset.context.sessionOptions.isEmpty())
        assertNull(command(reset))
        assertNull(command(null))
        assertNull(command(live.copy(source = "acp_daemon")))
        assertNull(command(live.copy(targetId = "other")))
        assertNull(command(live.copy(status = "working")))
        assertNull(command(live.copy(pendingApproval = PendingApprovalDto())))
        assertNull(command(live.copy(context = context.copy(sessionId = "thread-2"))))
        assertNull(command(live.copy(context = context.copy(sessionOptions = emptyList()))))
        assertNull(command(live.copy(context = context.copy(supportedControls = emptyList()))))
        assertEquals("default", DaemonUiPolicy.freshSession("codex", "/work").permissionMode)
        assertEquals(AiPermissionMode.DEFAULT, AppPreferences().defaultAiPermissionMode)
    }
}
