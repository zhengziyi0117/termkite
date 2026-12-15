package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ApprovalBridgeStatusDto
import io.github.zhengziyi0117.termkite.nativecore.ApprovalDecisionResultDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.PendingApprovalDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalBridgeDtoTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun decodesPendingApprovalInsideChatSnapshotAndHandlesOmittedFields() {
        val withApproval = """
            {
              "target_id": "w1:p2",
              "source": "claude_jsonl",
              "agent_kind": "Claude",
              "status": "waiting",
              "status_message": "等待审批 · Bash",
              "messages": [],
              "raw_tail": "",
              "context": { "cwd": "/repo/app" },
              "pending_approval": {
                "request_id": "claude_1700000000000_42_abcd1234",
                "harness": "claude",
                "pane_id": "w1:p2",
                "session_id": "sess-9",
                "cwd": "/repo/app",
                "tool_name": "Bash",
                "summary": "cargo test --locked",
                "input_detail": "command: cargo test --locked",
                "created_at_ms": 1700000000000,
                "expires_at_ms": 1700000060000,
                "unknown_future_field": "ignored"
              },
              "extra_snapshot_field": 1
            }
        """.trimIndent()

        val snap = json.decodeFromString(HerdrChatSnapshotDto.serializer(), withApproval)
        val approval = snap.pendingApproval
        assertNotNull(approval)
        assertEquals("claude_1700000000000_42_abcd1234", approval?.requestId)
        assertEquals("claude", approval?.harness)
        assertEquals("Bash", approval?.toolName)
        assertEquals("cargo test --locked", approval?.summary)

        val withoutApproval = json.decodeFromString(
            HerdrChatSnapshotDto.serializer(),
            """{"target_id":"w1:p2","status":"idle"}""",
        )
        assertNull(withoutApproval.pendingApproval)
    }

    @Test
    fun decodesBridgeStatusAndDecisionResultsSafely() {
        val statusRaw = """
            {
              "script_installed": true,
              "script_path": "/home/u/.local/share/termkite/hooks/approval-bridge.sh",
              "script_version": 2,
              "python3_available": true,
              "harnesses": [
                {
                  "harness": "claude",
                  "display_name": "Claude Code",
                  "cli_detected": true,
                  "installed": true,
                  "config_path": "/home/u/.claude/settings.json",
                  "hook_version": 2,
                  "note": "",
                  "extra": 123
                },
                {
                  "harness": "codex"
                },
                {
                  "harness": "agy",
                  "display_name": "Antigravity",
                  "cli_detected": true,
                  "installed": true,
                  "config_path": "/home/u/.gemini/config/hooks.json",
                  "hook_version": 2
                }
              ]
            }
        """.trimIndent()
        val status = json.decodeFromString(ApprovalBridgeStatusDto.serializer(), statusRaw)
        assertTrue(status.scriptInstalled)
        assertEquals(2, status.scriptVersion)
        assertEquals(3, status.harnesses.size)
        assertTrue(status.harnesses[0].installed)
        assertFalse(status.harnesses[1].installed)
        assertEquals("agy", status.harnesses[2].harness)
        assertTrue(status.harnesses[2].installed)

        val agyApproval = json.decodeFromString(
            PendingApprovalDto.serializer(),
            """{"request_id":"agy_1","harness":"agy","tool_name":"run_command","summary":"cargo test"}""",
        )
        assertEquals("agy", agyApproval.harness)
        assertEquals("run_command", agyApproval.toolName)

        val decision = json.decodeFromString(
            ApprovalDecisionResultDto.serializer(),
            """{"delivered":false,"status":"not_found","message":"审批请求已过期或已在终端处理"}""",
        )
        assertFalse(decision.delivered)
        assertEquals("not_found", decision.status)

        val direct = json.decodeFromString(
            PendingApprovalDto.serializer(),
            """{"request_id":"req_1","tool_name":"Write"}""",
        )
        assertEquals("req_1", direct.requestId)
        assertEquals("Write", direct.toolName)
    }
}
