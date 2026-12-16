package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.HerdrChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrItemDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrProbeDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DaemonDtoTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun decodesDaemonProbeDto() {
        val raw = """
            {
              "installed": true,
              "backend": "daemon",
              "binary_path": "/usr/bin/python3",
              "version": "daemon-1 (agy,codex)",
              "running": true,
              "sessions": ["agy", "codex"],
              "attach_command": "",
              "socket_path": "/home/u/.cache/termkite/daemon.sock"
            }
        """.trimIndent()
        val dto = json.decodeFromString<HerdrProbeDto>(raw)
        assertTrue(dto.installed)
        assertEquals("daemon", dto.backend)
        assertTrue(dto.running)
        assertEquals(listOf("agy", "codex"), dto.sessions)
        assertEquals("", dto.attachCommand)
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
                "pane_id": "agy-1-abc123",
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
        val snap = json.decodeFromString<HerdrChatSnapshotDto>(raw)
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
        val snap = json.decodeFromString<HerdrChatSnapshotDto>(raw)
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
            herdr = HerdrProbeDto(installed = true, backend = "daemon", running = true),
        )
        val dash = HerdrDashboardDto(
            version = "daemon-1",
            running = true,
            items = listOf(
                HerdrItemDto(
                    id = "agy-1-abc123",
                    name = "agy",
                    title = "Stage 1 Test",
                    workspace = "Direct ACP",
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
