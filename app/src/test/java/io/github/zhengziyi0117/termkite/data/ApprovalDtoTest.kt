package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ApprovalDecisionResultDto
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.PendingApprovalDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ApprovalDtoTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun decodesPendingApprovalInsideChatSnapshotAndHandlesOmittedFields() {
        val withApproval = """
            {
              "target_id": "claude-test",
              "source": "claude_stream_json",
              "agent_kind": "Claude",
              "status": "waiting",
              "status_message": "等待审批 · Bash",
              "messages": [],

              "context": { "cwd": "/repo/app" },
              "pending_approval": {
                "request_id": "claude_1700000000000_42_abcd1234",
                "harness": "claude",
                "target_id": "claude-test",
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

        val snap = json.decodeFromString(AiChatSnapshotDto.serializer(), withApproval)
        val approval = snap.pendingApproval
        assertNotNull(approval)
        assertEquals("claude_1700000000000_42_abcd1234", approval?.requestId)
        assertEquals("claude", approval?.harness)
        assertEquals("Bash", approval?.toolName)
        assertEquals("cargo test --locked", approval?.summary)

        val withoutApproval = json.decodeFromString(
            AiChatSnapshotDto.serializer(),
            """{"target_id":"claude-test","status":"idle"}""",
        )
        assertNull(withoutApproval.pendingApproval)
    }

    @Test
    fun decodesDecisionResultsSafely() {
        val agyApproval = json.decodeFromString(
            PendingApprovalDto.serializer(),
            """{"request_id":"agy_1","harness":"agy","tool_name":"run_command","summary":"cargo test"}""",
        )
        assertEquals("agy", agyApproval.harness)
        assertEquals("run_command", agyApproval.toolName)

        val decision = json.decodeFromString(
            ApprovalDecisionResultDto.serializer(),
            """{"delivered":false,"status":"not_found","message":"审批请求已过期或已处理"}""",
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
