package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiLaunchRequest
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.SessionChoiceDto
import io.github.zhengziyi0117.termkite.nativecore.SessionOptionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AcpConfigMemoryTest {
    private fun context(
        model: String = "gemini-pro",
        mode: String = "accept-edits",
        effort: String = "high",
    ) = ChatContextInfoDto(
        model = model,
        permissionMode = mode,
        sessionOptions = listOf(
            SessionOptionDto(
                id = "mode",
                category = "mode",
                currentValue = mode,
                choices = listOf(SessionChoiceDto("default"), SessionChoiceDto(mode)),
            ),
            SessionOptionDto(
                id = "thought_level",
                category = "thought_level",
                currentValue = effort,
                choices = listOf(SessionChoiceDto("low"), SessionChoiceDto("high")),
            ),
        ),
    )

    @Test
    fun isolatesPerHostAndHarnessAndNeverStoresYolo() {
        var map = emptyMap<String, AcpSavedConfig>()
        map = AcpConfigMemory.put(map, "host-a", "agy", context(model = "m-a", mode = "accept-edits", effort = "high"))
        map = AcpConfigMemory.put(map, "host-b", "agy", context(model = "m-b", mode = "plan", effort = "low"))
        map = AcpConfigMemory.put(map, "host-a", "acp:gemini", context(model = "g-1", mode = "Review_Only", effort = "med"))

        // Entering YOLO must keep the previous ordinary permission mode and still save model/options.
        map = AcpConfigMemory.put(map, "host-a", "agy", context(model = "m-a2", mode = "yolo", effort = "xhigh"))

        val hostAAgy = AcpConfigMemory.get(map, "host-a", "agy")
        assertNotNull(hostAAgy)
        assertEquals("m-a2", hostAAgy?.model)
        assertEquals("accept-edits", hostAAgy?.permissionMode)
        assertEquals(mapOf("thought_level" to "xhigh"), hostAAgy?.sessionOptions)

        val hostBAgy = AcpConfigMemory.get(map, "host-b", "agy")
        assertEquals("m-b", hostBAgy?.model)
        assertEquals("plan", hostBAgy?.permissionMode)

        val custom = AcpConfigMemory.get(map, "host-a", "acp:gemini")
        assertEquals("Review_Only", custom?.permissionMode)
        assertEquals("g-1", custom?.model)

        // Native non-ACP harnesses are ignored.
        assertNull(AcpConfigMemory.storageKey("host-a", "codex"))
        assertNull(AcpConfigMemory.storageKey("host-a", "claude"))
        assertTrue(AcpConfigMemory.supportsDangerousMode("agy"))
        assertTrue(AcpConfigMemory.supportsDangerousMode("cursor"))
        assertFalse(AcpConfigMemory.supportsDangerousMode("acp:gemini"))
    }

    @Test
    fun appliesSavedConfigOnlyToFreshSessionsAndPreservesExplicitYolo() {
        val saved = AcpSavedConfig(
            model = "gemini-pro",
            permissionMode = "accept-edits",
            sessionOptions = mapOf("thought_level" to "high"),
        )
        val fresh = AiLaunchRequest("agy", "/proj", "default", "", false)
        val applied = AcpConfigMemory.applyToLaunchRequest(fresh, saved)
        assertEquals("gemini-pro", applied.model)
        assertEquals("accept-edits", applied.permissionMode)
        assertEquals(mapOf("thought_level" to "high"), applied.sessionOptions)

        val freshYolo = AiLaunchRequest("agy", "/proj", "yolo", "", false)
        val appliedYolo = AcpConfigMemory.applyToLaunchRequest(freshYolo, saved)
        assertEquals("gemini-pro", appliedYolo.model)
        assertEquals("yolo", appliedYolo.permissionMode)
        assertEquals(mapOf("thought_level" to "high"), appliedYolo.sessionOptions)

        val resumed = AiLaunchRequest("agy", "/proj", "default", "sid-1", false)
        assertEquals(resumed, AcpConfigMemory.applyToLaunchRequest(resumed, saved))

        val continued = AiLaunchRequest("agy", "/proj", "default", "", true)
        assertEquals(continued, AcpConfigMemory.applyToLaunchRequest(continued, saved))

        // Defensively ignore a corrupted saved YOLO value.
        val poisoned = saved.copy(permissionMode = "yolo")
        assertEquals("default", AcpConfigMemory.applyToLaunchRequest(fresh, poisoned).permissionMode)
    }

    @Test
    fun clearsAndPrunesByHost() {
        var map = emptyMap<String, AcpSavedConfig>()
        map = AcpConfigMemory.put(map, "host-a", "agy", context())
        map = AcpConfigMemory.put(map, "host-a", "cursor", context(model = "composer", mode = "agent"))
        map = AcpConfigMemory.put(map, "host-b", "agy", context())

        map = AcpConfigMemory.clear(map, "host-a", "agy")
        assertNull(AcpConfigMemory.get(map, "host-a", "agy"))
        assertNotNull(AcpConfigMemory.get(map, "host-a", "cursor"))

        map = AcpConfigMemory.pruneHost(map, "host-a")
        assertNull(AcpConfigMemory.get(map, "host-a", "cursor"))
        assertNotNull(AcpConfigMemory.get(map, "host-b", "agy"))
    }
}
