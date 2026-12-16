package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto
import io.github.zhengziyi0117.termkite.nativecore.AiLaunchRequest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DaemonDtoTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun sessionLaunchKeepsPermissionSeparateFromSessionId() {
        val request = AiLaunchRequest("codex", "/work space", "plan", "abc --yolo", false)
        val payload = json.parseToJsonElement(json.encodeToString(request)).jsonObject
        assertEquals("abc --yolo", payload.getValue("resume_session_id").jsonPrimitive.content)
        assertEquals("plan", payload.getValue("permission_mode").jsonPrimitive.content)
        assertEquals("false", payload.getValue("continue_last").jsonPrimitive.content)
        assertEquals("/work space", payload.getValue("cwd").jsonPrimitive.content)
        assertFalse(payload.containsKey("command"))
    }

    @Test
    fun decodesDaemonProbeDto() {
        val raw = """
            {
              "installed": true
            }
        """.trimIndent()
        val dto = json.decodeFromString<AiProbeDto>(raw)
        assertTrue(dto.installed)
    }

    @Test
    fun decodesDaemonSnapshotWithNativePendingApproval() {
        val raw = """
            {
              "target_id": "agy-1-abc123",
              "source": "acp_daemon",
              "agent_kind": "Agy",
              "status": "waiting",
              "status_message": "等待审批 · Bash",
              "session_title": "Stage 1 Test",
              "messages": [
                {"id": "u1", "role": "user", "text": "run check"},
                {"id": "a1", "role": "assistant", "text": "running", "output_tokens": 42, "duration_ms": 1000, "tokens_per_second": 42.0}
              ],
              "context": {
                "model": "gemini-4-neon",
                "session_id": "conv-1",
                "cwd": "/tmp/proj",
                "context_tokens": 1200,
                "context_window": 1000000,
                "context_percent": 0
              },
              "pending_approval": {
                "request_id": "acp:agy-1-abc123:perm-1",
                "harness": "agy",
                "target_id": "agy-1-abc123",
                "session_id": "conv-1",
                "cwd": "/tmp/proj",
                "tool_name": "Bash",
                "summary": "echo ok",
                "input_detail": "command: echo ok",
                "created_at_ms": 100,
                "expires_at_ms": 600100
              }
            }
        """.trimIndent()
        val snap = json.decodeFromString<AiChatSnapshotDto>(raw)
        assertEquals("acp_daemon", snap.source)
        assertEquals("waiting", snap.status)
        assertEquals(2, snap.messages.size)
        assertEquals(42L, snap.messages[1].outputTokens)
        assertNotNull(snap.pendingApproval)
        assertEquals("acp:agy-1-abc123:perm-1", snap.pendingApproval?.requestId)
        assertNull(snap.pendingQuestion)
    }

    @Test
    fun decodesDaemonSnapshotWithPendingQuestion() {
        val raw = """
            {
              "target_id": "agy-1-abc123",
              "source": "acp_daemon",
              "agent_kind": "Agy",
              "status": "waiting",
              "status_message": "等待回答问题",
              "pending_question": {
                "request_id": "acp:q:agy-1-abc123:call-1",
                "harness": "agy",
                "title": "请回答以下问题",
                "questions": [
                  {
                    "id": "q1",
                    "header": "Mode",
                    "question": "Pick one",
                    "options": [
                      {"label": "Alpha", "description": "Fast", "recommended": true},
                      {"label": "Beta"}
                    ],
                    "multi_select": false,
                    "allow_other": true,
                    "is_secret": false
                  },
                  {
                    "id": "q2",
                    "question": "Pick any",
                    "options": [{"label": "X"}, {"label": "Y"}],
                    "multi_select": true,
                    "allow_other": true
                  }
                ]
              }
            }
        """.trimIndent()
        val snap = json.decodeFromString<AiChatSnapshotDto>(raw)
        val pq = snap.pendingQuestion
        assertNotNull(pq)
        assertEquals("acp:q:agy-1-abc123:call-1", pq?.requestId)
        assertEquals(2, pq?.questions?.size)
        assertTrue(pq!!.questions[0].options[0].recommended)
        assertFalse(pq.questions[0].multiSelect)
        assertTrue(pq.questions[1].multiSelect)
        assertTrue(pq.questions[1].allowOther)
    }

    @Test
    fun liveIslandSelectorRoutesDaemonWaitingItem() {
        val session = ActiveSession(
            sessionId = 7L,
            hostId = "host-1",
            label = "devbox",
            address = "u@devbox",
            connected = true,
            ai = AiProbeDto(installed = true),
        )
        val dash = AiDashboardDto(
            version = "daemon-3",
            running = true,
            items = listOf(
                AiItemDto(
                    id = "agy-1-abc123",
                    name = "agy",
                    title = "Stage 1 Test",
                    workspace = "TermKite",
                    cwd = "/tmp/proj",
                    isAgent = true,
                    agentKind = "Agy",
                    status = "waiting",
                    statusMessage = "等待审批 · Bash",
                ),
            ),
        )
        val state = LiveIslandSelector.select(
            liveSessions = listOf(session),
            activeSessionId = 7L,
            dashboards = mapOf(7L to dash),
            activeChat = null,
        )
        assertNotNull(state)
        assertEquals("agy-1-abc123", state?.sourceItemId)
        assertEquals("waiting", state?.agentStatus)
    }
}
