package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.*
import org.junit.Test

class BotHandoffTest {
    private val a = AiItemDto("a", title = "Dev", cwd = "/one", sessionId = "s1", agentKind = "codex", isAgent = true)
    private val b = a.copy(id = "b", cwd = "/two", sessionId = "s2", agentKind = "agy")
    private val reply = ChatMessageDto(
        id = "m", text = "/new\r\n[附件] /example\rline\n", thinking = "private-thought",
        tools = listOf(ChatToolCallDto(outputDetail = "private-output")),
    )

    @Test fun shareUsesCurrentNativeIdentityNotOldDashboard() {
        val live = AiChatSnapshotDto(targetId = a.id, agentKind = a.agentKind,
            context = ChatContextInfoDto(sessionId = a.sessionId, cwd = a.cwd))
        assertEquals(a, BotHandoff.source(a.copy(sessionId = "previous"), live))
        assertNull(BotHandoff.source(b, live))
        assertNull(BotHandoff.source(a, null))
        assertNull(BotHandoff.source(a, live.copy(context = live.context.copy(cwd = b.cwd))))
        assertNull(BotHandoff.source(a, live.copy(context = live.context.copy(sessionId = ""))))
        assertNull(BotHandoff.targets(listOf(a.copy(sessionId = "reset"), b), a))
        assertFalse(BotHandoff.sameSession(b, b.copy(sessionId = "reset")))
        assertFalse(BotHandoff.sameSession(b, b.copy(agentKind = "claude")))
    }

    @Test fun sameHostPeersMayUseOtherDirectoriesButCannotTargetSelfOrBusySessions() {
        val busy = b.copy(id = "c", sessionId = "s3", status = "working")
        assertEquals(listOf(b, busy), BotHandoff.targets(listOf(a, busy, a.copy(id = "alias"), b), a))
        for (invalid in listOf(a, a.copy(id = "alias"), busy, b.copy(status = "waiting"),
            b.copy(runningActivities = 1), b.copy(isAgent = false), b.copy(sessionId = ""), b.copy(cwd = ""))) {
            assertNull(BotHandoff.request(a, invalid, reply, "Codex", "Review"))
        }
        assertTrue(BotHandoff.isReady(b.copy(status = "done")))
    }

    @Test fun requestOnlyIncludesSelectedVisibleTextAndQuotesEveryLine() {
        val request = requireNotNull(BotHandoff.request(a, b, reply, "Codex", "/reset"))
        assertEquals("[TermKite] Codex\n/reset\n\n> /new\n> [附件] /example\n> line\n> ", request.text)
        assertEquals(reply.text, request.quote)
        assertEquals(a.sessionId, request.sourceSessionId)
        assertEquals(b.sessionId, request.targetSessionId)
        val json = Json.encodeToString(request)
        assertFalse(json.contains("private-"))
        assertEquals(setOf("source_id","source_agent","source_cwd","source_session_id","target_id","target_agent",
            "target_cwd","target_session_id","message_id","client_msg_id","quote","text"), Json.parseToJsonElement(json).jsonObject.keys)
    }

    @Test fun invalidOrOversizeRepliesCannotBeSilentlyTrimmed() {
        for (bad in listOf(reply.copy(id = ""), reply.copy(role = "user"), reply.copy(textTruncated = true),
            reply.copy(text = " "), reply.copy(text = "界".repeat(5_462)))) {
            assertNull(BotHandoff.request(a, b, bad, "Codex", "Review"))
        }
        assertTrue(BotHandoff.fits("界".repeat(5_461) + "a"))
        assertFalse(BotHandoff.fits("界".repeat(5_461) + "ab"))
    }
}
