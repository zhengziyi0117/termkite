package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiAccountsDto
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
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

    @Test fun terminalLoginOnlyUsesKnownToolsAndSafeArguments() {
        val login = AccountLogin("agy", "account-2", "示例+2@example.org")
        assertEquals("aisw add antigravity account-2 --credential-backend system-keyring --label 示例+2@example.org", login.command())
        assertTrue(login.copy(tool = "codex", label = "").command()!!.endsWith("system-keyring"))
        for (invalid in listOf("x;id", "--set-active", "test\nwhoami", "a b", "\$(id)", "'")) {
            assertNull(login.copy(label = invalid).command())
            assertNull(login.copy(name = invalid).command())
            assertNull(login.copy(tool = invalid).command())
        }
        assertNull(login.copy(tool = "gemini").command())
    }
}
