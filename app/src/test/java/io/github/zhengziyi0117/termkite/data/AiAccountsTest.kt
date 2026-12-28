package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiAccountsDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiAccountsTest {
    @Test fun accountsUseStableIdsAndKeepThePreviousSelection() {
        val tool = Json.decodeFromString<AiAccountsDto>(
            """{"state":"ok","tools":[{"tool":"agy","active":"account-1","available":true,"applied":false,
                "profiles":[{"name":"account-1","label":"","oauth":true},{"name":"account-3","label":"Example","oauth":true}]}]}"""
        ).tools.single()
        assertEquals("account-2", tool.nextName())
        assertEquals("account-1", tool.profiles.first().displayName)
        val profile = tool.profiles.last()
        assertEquals("Example · account-3", profile.displayName)
        val req = Json.parseToJsonElement(tool.switchRequest(profile)).jsonObject
        assertEquals("account-1", req.getValue("previous").jsonPrimitive.content)
        assertEquals("account-3", req.getValue("name").jsonPrimitive.content)
    }

    @Test fun quickSaveImportsTheNextFreeAccountOnSupportedToolsOnly() {
        val source = Json.decodeFromString<AiAccountsDto>(
            """{"state":"ok","tools":[{"tool":"codex","active":"","available":true,"applied":false,
                "profiles":[{"name":"account-1","label":"Example","oauth":true}]}]}"""
        ).tools.single()
        for (id in listOf("codex", "agy", "claude")) {
            val tool = source.copy(tool = id)
            assertTrue(tool.canSaveCurrent)
            val req = Json.parseToJsonElement(tool.newLogin().importRequest()).jsonObject
            assertEquals("import", req.getValue("action").jsonPrimitive.content)
            assertEquals(id, req.getValue("tool").jsonPrimitive.content)
            assertEquals("account-2", req.getValue("name").jsonPrimitive.content)
            assertEquals("account-2", req.getValue("label").jsonPrimitive.content)
            assertFalse(tool.copy(applied = true).canSaveCurrent)
            assertFalse(tool.copy(available = false).canSaveCurrent)
        }
        assertFalse(source.copy(tool = "gemini").canSaveCurrent)
        assertFalse(source.copy(tool = "unknown").supportsLogin)
    }

    @Test fun terminalLoginOnlyUsesKnownToolsAndSafeArguments() {
        val login = AccountLogin("agy", "account-2", "示例+2@example.org")
        assertEquals(listOf("login", "agy", "account-2", "示例+2@example.org"), login.arguments())
        assertEquals(listOf("login", "codex", "account-2", ""), login.copy(tool = "codex", label = "").arguments())
        assertNull(login.copy(tool = "install").arguments())
        for (invalid in listOf("x;id", "--set-active", "test\nwhoami", "a b", "\$(id)", "'")) {
            assertNull(login.copy(label = invalid).arguments())
            assertNull(login.copy(name = invalid).arguments())
            assertNull(login.copy(tool = invalid).arguments())
        }
        assertNull(login.copy(tool = "gemini").arguments())
    }

    @Test fun accountTerminalRequiresTheSameSessionUserRouteAndKey() {
        val host = HostProfile(id = "a", host = "studio.example", username = "dev")
        val source = ActiveSession(9, host.id, "Studio", host.addressLine, "key-a", "studio.example:22")
        fun matches(live: ActiveSession = source, profile: HostProfile = host, scope: String = source.hostKeyScope,
                    key: String? = source.verifiedFingerprint) =
            source.canOpenAccountTerminal(profile, listOf(live), scope, key)
        assertTrue(matches())
        assertFalse(matches(source.copy(connected = false)))
        assertFalse(matches(source.copy(sessionId = 10)))
        assertFalse(matches(source.copy(verifiedFingerprint = "key-b")))
        assertFalse(matches(profile = host.copy(username = "other")))
        assertFalse(matches(scope = "jump:other"))
        assertFalse(matches(key = null))
        assertFalse(matches(key = "key-b"))
    }
}
