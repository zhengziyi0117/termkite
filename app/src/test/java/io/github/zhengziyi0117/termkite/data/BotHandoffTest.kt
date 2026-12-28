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

    @Test fun unfinishedOrCommentaryMessagesAreNotShareable() {
        assertFalse(BotHandoff.canQuote(reply.copy(handoffBlocked = true)))
    }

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

    @Test fun consultationBelongsToCodexAndPreservesTheUnmodifiedInstruction() {
        val text = " 字\r\n🪁  "
        val request = requireNotNull(BotHandoff.consult(a, b.copy(sleeping = true), "", text))
        val wire = Json.parseToJsonElement(Json.encodeToString(request)).jsonObject
        val expected = Json.parseToJsonElement(
            """{
                "target_id":"a", "target_session_id":"s1", "target_agent":"codex", "target_cwd":"/one",
                "peer_id":"b", "peer_session_id":"s2", "peer_agent":"agy", "peer_cwd":"/two",
                "role":"", "text":" 字\r\n🪁  "
            }"""
        ).jsonObject
        assertEquals(expected, wire - "client_msg_id")
        assertTrue("client_msg_id" in wire && request.clientMsgId.isNotBlank())
        assertNotEquals(request.clientMsgId, BotHandoff.consult(a, b, "", text)?.clientMsgId)
        val snapshot = AiChatSnapshotDto(targetId = a.id, agentKind = a.agentKind, status = "done", sleeping = true,
            context = ChatContextInfoDto(sessionId = a.sessionId, cwd = a.cwd))
        val source = requireNotNull(BotHandoff.source(a.copy(status = "working"), snapshot))
        assertTrue(source.sleeping)
        assertNotNull(BotHandoff.consult(source, b, "review", text))
        assertNotNull(BotHandoff.consult(a, b.copy(agentKind = "codex"), "review", text))
    }

    @Test fun consultationRequiresSeparateIdentifiedIdleSessionsAndCodexInitiator() {
        for (bad in listOf(a.copy(status = "waiting"), a.copy(agentKind = "agy"), a.copy(sessionId = ""),
            a.copy(runningActivities = 1), a.copy(status = "working"))) {
            assertNull(BotHandoff.consult(bad, b, "", "x"))
        }
        for (bad in listOf(a, a.copy(id = "alias"), b.copy(status = "working"), b.copy(isAgent = false),
            b.copy(runningActivities = 1), b.copy(cwd = ""), b.copy(sessionId = ""))) {
            assertNull(BotHandoff.consult(a, bad, "", "x"))
        }
    }

    @Test fun consultationValidatesUtf8LengthsSingleLineRoleAndSlashCommands() {
        val maxRole = "界".repeat(85) + "a"
        val maxText = "界".repeat(5_461) + "a"
        assertNotNull(BotHandoff.consult(a, b, maxRole, maxText))
        for (role in listOf(maxRole + "b", "a\nb", "a\rb", "\t", "a\u2028b", "a\u2029b")) {
            assertNull(BotHandoff.consult(a, b, role, "x"))
        }
        for (text in listOf(maxText + "b", "  ", "/reset", "\n  /new")) {
            assertNull(BotHandoff.consult(a, b, "", text))
        }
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
