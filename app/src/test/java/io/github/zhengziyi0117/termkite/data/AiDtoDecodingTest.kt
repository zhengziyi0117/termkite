package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AiDtoDecodingTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    @Test
    fun decodesSleepingAndConsultationWithoutEnablingOlderHosts() {
        val wire = Json { ignoreUnknownKeys = true }
        val dashboard = wire.decodeFromString<AiDashboardDto>(
            """{"items":[{"id":"a","sleeping":true},{"id":"b"}]}"""
        )
        assertTrue(dashboard.items[0].sleeping)
        assertFalse(dashboard.items[1].sleeping)
        val snapshot = wire.decodeFromString<AiChatSnapshotDto>(
            """{"target_id":"a","sleeping":true,"can_consult":true,
                "consult":{"id":"c","peer_id":"b","status":"waiting","extra":1}}"""
        )
        assertTrue(snapshot.sleeping)
        assertTrue(snapshot.canConsult)
        val consult = requireNotNull(snapshot.consult)
        assertEquals("c", consult.id)
        assertEquals("b", consult.peerId)
        assertEquals("waiting", consult.status)
        for (raw in listOf("{}", """{"consult":null}""")) {
            val legacy = wire.decodeFromString<AiChatSnapshotDto>(raw)
            assertFalse(legacy.sleeping)
            assertFalse(legacy.canConsult)
            assertEquals(null, legacy.consult)
        }
    }

    @Test
    fun decodesSessionTitleAndSummaryAcrossDashboardAndChatSnapshot() {
        val dashJson = """
            {
              "version": "ai 0.9.5",
              "running": true,
              "workspaces": ["RustProject"],
              "items": [
                {
                  "id": "w1:p1",
                  "name": "w1:p1",
                  "title": "优化会话标题与图标莫奈适配",
                  "summary": "排查 Ai 快照字段并重绘纸鸢图标",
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
                  "id": "claude-test",
                  "title": "Agy · RustProject"
                }
              ],
              "note": ""
            }
        """.trimIndent()

        val dash = json.decodeFromString(AiDashboardDto.serializer(), dashJson)
        assertEquals(2, dash.items.size)
        assertEquals("优化会话标题与图标莫奈适配", dash.items[0].title)
        assertEquals("排查 Ai 快照字段并重绘纸鸢图标", dash.items[0].summary)
        // Missing summary defaults safely to empty string
        assertEquals("", dash.items[1].summary)

        val snapJson = """
            {
              "target_id": "w1:p1",
              "source": "acp_daemon",
              "agent_kind": "Agy",
              "status": "working",
              "status_message": "",
              "session_title": "优化会话标题与图标莫奈适配",
              "session_summary": "排查 Ai 快照字段并重绘纸鸢图标",
              "messages": [],

              "context": { "cwd": "/home/user/termkite" },
              "extra_field": true
            }
        """.trimIndent()
        val snap = json.decodeFromString(AiChatSnapshotDto.serializer(), snapJson)
        assertEquals("优化会话标题与图标莫奈适配", snap.sessionTitle)
        assertEquals("排查 Ai 快照字段并重绘纸鸢图标", snap.sessionSummary)

        val minimalSnap = json.decodeFromString(
            AiChatSnapshotDto.serializer(),
            """{"target_id":"claude-test","status":"idle"}""",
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
