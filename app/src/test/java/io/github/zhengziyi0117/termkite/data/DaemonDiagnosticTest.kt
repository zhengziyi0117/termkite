package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto
import kotlinx.serialization.json.*
import org.junit.Assert.*
import org.junit.Test

class DaemonDiagnosticTest {
    @Test fun schemaNeverEchoesProviderControlledStringsOrPrivateInventory() {
        val secret = "host.example/私有路径/secret:22"
        val probe = AiProbeDto(hostPlatform = secret, probeError = secret, installed = true, acpProviders = listOf(secret), installedHarnesses = listOf(secret))
        val json = Json.parseToJsonElement(daemonDiagnostic(334, 35, true, probe)).jsonObject
        assertEquals(setOf("schema","app_build","android_api","connected","host_platform","last_probe","acp_config_error"), json.keys)
        assertFalse(json.toString().contains(secret))
        assertEquals("unknown", json.getValue("host_platform").jsonPrimitive.content)
        assertEquals("unknown", json.getValue("last_probe").jsonPrimitive.content)
        val ok = Json.parseToJsonElement(daemonDiagnostic(334, 35, false, AiProbeDto(hostPlatform="darwin-aarch64", probeError="needs_deploy"))).jsonObject
        assertEquals("darwin-aarch64", ok.getValue("host_platform").jsonPrimitive.content)
        assertEquals("needs_deploy", ok.getValue("last_probe").jsonPrimitive.content)
        assertFalse(ok.getValue("connected").jsonPrimitive.boolean)
    }
}
