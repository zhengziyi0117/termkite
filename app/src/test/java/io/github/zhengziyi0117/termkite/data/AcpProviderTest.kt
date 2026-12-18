package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpProviderTest {
    @Test
    fun probeAcceptsBothLegacyAndHostScopedResults() {
        val old = Json.decodeFromString<AiProbeDto>("""{"installed":true}""")
        assertTrue(old.acpProviders.isEmpty())
        assertFalse(old.acpConfigError)
        val result = Json.decodeFromString<AiProbeDto>(
            """{"installed":true,"acp_providers":["acp:local","acp:codex-acp"],"acp_config_error":true}""",
        )
        assertEquals(listOf("acp:local", "acp:codex-acp"), result.acpProviders)
        assertTrue(result.acpConfigError)
    }

    @Test
    fun providerIdentityCannotBecomeANativeHarnessOrInheritYolo() {
        assertEquals(AgentHarness.ACP, AgentHarness.fromAgentKind("acp:codex-acp"))
        assertEquals(AgentHarness.ACP, AgentHarness.fromAgentKind("acp:claude-acp"))
        assertEquals(AgentHarness.CODEX, AgentHarness.fromAgentKind("Codex"))
        val fresh = DaemonUiPolicy.freshSession("acp:custom", "/project")
        assertEquals("default", fresh.permissionMode)
        assertEquals("acp:custom", fresh.harness)
        assertFalse(fresh.continueLast)
        for (bad in listOf("acp:", "acp:../codex", "acp:abc --force", "acp:Test", "acp:" + "x".repeat(49))) {
            assertEquals(AgentHarness.GENERIC, AgentHarness.fromAgentKind(bad))
            assertNull(HarnessCommandAdapter.resumeRequest(AgentHarness.ACP, "id", "/work", AiPermissionMode.YOLO, bad))
        }
    }

    @Test
    fun acpOptionsKeepTheOriginalCaseAndAreNotChatPrompts() {
        for (command in listOf("/mode Review_Only", "/option Speed High_Mode")) {
            val action = HarnessCommandAdapter.resolve(AgentHarness.ACP, command)
            assertTrue(action is HarnessCommandAction.RunSilentControl)
            assertEquals(command, (action as HarnessCommandAction.RunSilentControl).commandToSend)
        }
        assertEquals(HarnessCommandAction.OpenModelPicker, HarnessCommandAdapter.resolve(AgentHarness.ACP, "/option"))
    }
}
