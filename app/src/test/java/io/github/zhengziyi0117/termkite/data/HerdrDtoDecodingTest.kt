package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrItemDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HerdrDtoDecodingTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun decodesSessionTitleAndSummaryAcrossDashboardAndChatSnapshot() {
        val dashJson = """
            {
              "version": "herdr 0.9.5",
              "running": true,
              "workspaces": ["RustProject"],
              "items": [
                {
                  "id": "w1:p1",
                  "name": "w1:p1",
                  "title": "优化会话标题与图标莫奈适配",
                  "summary": "排查 Herdr 快照字段并重绘纸鸢图标",
                  "workspace": "RustProject",
                  "command": "agy --dangerously-skip-permissions",
                  "cwd": "/home/user/termkite",
                  "is_agent": true,
                  "agent_kind": "Agy",
                  "status": "working",
                  "status_message": "",
                  "created_ms": 1000,
                  "unknown_future_field": 123
                },
                {
                  "id": "w1:p2",
                  "title": "Agy · RustProject"
                }
              ],
              "note": ""
            }
        """.trimIndent()

        val dash = json.decodeFromString(HerdrDashboardDto.serializer(), dashJson)
        assertEquals(2, dash.items.size)
        assertEquals("优化会话标题与图标莫奈适配", dash.items[0].title)
        assertEquals("排查 Herdr 快照字段并重绘纸鸢图标", dash.items[0].summary)
        // Missing summary defaults safely to empty string
        assertEquals("", dash.items[1].summary)

        val snapJson = """
            {
              "target_id": "w1:p1",
              "source": "agy_jsonl",
              "agent_kind": "Agy",
              "status": "working",
              "status_message": "",
              "session_title": "优化会话标题与图标莫奈适配",
              "session_summary": "排查 Herdr 快照字段并重绘纸鸢图标",
              "messages": [],
              "raw_tail": "",
              "context": { "cwd": "/home/user/termkite" },
              "extra_field": true
            }
        """.trimIndent()
        val snap = json.decodeFromString(HerdrChatSnapshotDto.serializer(), snapJson)
        assertEquals("优化会话标题与图标莫奈适配", snap.sessionTitle)
        assertEquals("排查 Herdr 快照字段并重绘纸鸢图标", snap.sessionSummary)

        val minimalSnap = json.decodeFromString(
            HerdrChatSnapshotDto.serializer(),
            """{"target_id":"w1:p2","status":"idle"}""",
        )
        assertEquals("", minimalSnap.sessionTitle)
        assertEquals("", minimalSnap.sessionSummary)
    }

    @Test
    fun decodesAgentCapabilitiesOrchestratorAndMissingFieldsSafely() {
        val fullCapsJson = """
            {
              "agent_kind": "Agy",
              "default_model": "Orchestrator (Neon)",
              "default_permission_mode": "auto",
              "default_effort": "high",
              "fast_mode": false,
              "credits_summary": "42",
              "cli_version": "1.5.30",
              "orchestrator": {
                "planner": "claude-opus-5-5-high",
                "executor": "gemini-4-hydrogen-medium",
                "supports_role_config": true,
                "future_field": "ignored"
              },
              "models": [],
              "commands": [],
              "quotas": [],
              "unknown_top_level": 99
            }
        """.trimIndent()
        val full = json.decodeFromString(AgentCapabilitiesDto.serializer(), fullCapsJson)
        assertEquals("1.5.30", full.cliVersion)
        assertEquals("claude-opus-5-5-high", full.orchestrator.planner)
        assertEquals("gemini-4-hydrogen-medium", full.orchestrator.executor)
        assertTrue(full.orchestrator.supportsRoleConfig)

        val legacyCaps = json.decodeFromString(
            AgentCapabilitiesDto.serializer(),
            """{"agent_kind":"Agy","default_model":"gemini-4-neon-high"}""",
        )
        assertEquals("", legacyCaps.cliVersion)
        assertEquals("", legacyCaps.orchestrator.planner)
        assertEquals("", legacyCaps.orchestrator.executor)
        assertFalse(legacyCaps.orchestrator.supportsRoleConfig)
    }
}
