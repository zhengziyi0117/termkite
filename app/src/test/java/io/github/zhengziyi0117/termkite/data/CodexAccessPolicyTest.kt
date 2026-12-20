package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.*
import org.junit.Assert.*
import org.junit.Test

class CodexAccessPolicyTest {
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
