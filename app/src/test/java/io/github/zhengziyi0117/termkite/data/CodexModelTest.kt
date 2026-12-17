package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredModelDto
import io.github.zhengziyi0117.termkite.ui.components.modelOptionsForAgent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodexModelTest {
    private val json = Json { ignoreUnknownKeys = true }
    private val defaults = AgentCapabilitiesDto(defaultModel = "gpt-6.3-astra", defaultEffort = "medium")
    private val live = json.decodeFromString<ChatContextInfoDto>(
        """{"model":"gpt-6.3-astra","reasoning_effort":"xhigh","service_tier":"fast","extra":true}""",
    )

    @Test
    fun liveSettingsDriveHeaderSwitchAndOneSelectedRow() {
        val state = CodexModelState.resolve(live, defaults)
        assertEquals("GPT 6.3 Astra · xHigh · Fast", state.summary())
        assertEquals("xhigh", state.effort)
        assertTrue(state.fast)
        val options = modelOptionsForAgent(
            "Codex", state.id,
            listOf(DiscoveredModelDto("gpt-6.3-astra", "gpt-6.3-astra (默认)", "codex_catalog")),
            listOf("gpt-6.3-astra", "gpt-6.2-sol"),
            stringValue = { id -> if (id == R.string.ai_codex_folder) "Codex catalog" else "Active" },
        )
        val rows = ModelCatalogGrouper.groupModels(options, "Codex")
        assertEquals(2, rows.size)
        val active = rows.single { ModelCatalogGrouper.isFamilySelected(it, state.id) }
        assertEquals("gpt-6.3-astra", active.standaloneOption?.commandValue)
        assertEquals("Codex catalog", active.standaloneOption?.hint)
    }

    @Test
    fun missingSettingsFallBackButExplicitStandardAndDefaultWin() {
        val caps = defaults.copy(fastMode = true)
        for (sample in listOf("{}", """{"reasoning_effort":null,"service_tier":null}""")) {
            val context = json.decodeFromString<ChatContextInfoDto>(sample)
            assertEquals("GPT 6.3 Astra · Med · Fast", CodexModelState.resolve(context, caps).summary())
        }
        val standard = live.copy(reasoningEffort = "default", serviceTier = "standard")
        assertEquals("GPT 6.3 Astra", CodexModelState.resolve(standard, caps).summary())
        assertFalse(CodexModelState.resolve(standard, caps).fast)
        assertEquals("GPT 6.3 Astra · xHigh · Ultrafast", CodexModelState.resolve(live.copy(serviceTier = "ultrafast"), caps).summary())
    }

    @Test
    fun codexRoutesUseSessionOptionsAndNeverUseDisplayLabels() {
        fun route(raw: String) = HarnessCommandAdapter.resolve(AgentHarness.CODEX, raw)
        val commands = mapOf(
            "/fast off" to "/model --speed=standard",
            "/fast on" to "/model --speed=fast",
            "/effort XHIGH" to "/model --reasoning=xhigh",
            "/model gpt-6.3-astra xhigh" to "/model gpt-6.3-astra --reasoning=xhigh",
            "/model gpt-6.3-astra" to "/model gpt-6.3-astra",
            "/model --reasoning high --speed=standard" to "/model --reasoning=high --speed=standard",
        )
        for ((raw, expected) in commands) {
            val change = route(raw) as CodexModelChange
            assertEquals(expected, change.command)
            assertEquals(change, route(change.command))
        }
        for (raw in listOf("/fast invalid", "/effort xxx", "/model GPT 6.3 Astra xhigh fast", "/model a\n/fast")) {
            assertEquals(HarnessCommandAction.InvalidCodexSetting, route(raw))
        }
    }

    @Test
    fun confirmationNeedsNewEvidenceForTheRequestedChangeAndSameConversation() {
        val before = live.copy(sessionId = "one")
        val off = CodexModelChange(speed = "standard")
        assertFalse(off.confirmed(before, before))
        assertFalse(off.confirmed(before, before.copy(serviceTier = null)))
        assertFalse(off.confirmed(before, before.copy(sessionId = "two", serviceTier = "standard")))
        assertTrue(off.confirmed(before, before.copy(serviceTier = "standard")))
        val change = CodexModelChange(model = "gpt-6.2-sol", effort = "high")
        assertFalse(change.confirmed(before, before.copy(model = "gpt-6.2-sol")))
        assertTrue(change.confirmed(before, before.copy(model = "gpt-6.2-sol", reasoningEffort = "high")))
    }

    @Test
    fun failedAndAmbiguousWritesAndTimeoutsDoNotClaimSuccess() = runTest {
        val off = CodexModelChange(speed = "standard")
        val updated = live.copy(serviceTier = "standard")
        val failure = Result.failure<Unit>(IllegalStateException("disconnected"))
        assertEquals(CodexChangeResult.FAILED, off.checkResult(failure, live, flowOf(updated)))
        val timeout = Result.failure<Unit>(IllegalStateException("SEND_AMBIGUOUS:timeout"))
        assertEquals(CodexChangeResult.CONFIRMED, off.checkResult(timeout, live, flowOf(null, live, updated)))
        assertEquals(CodexChangeResult.UNCONFIRMED, off.checkResult(Result.success(Unit), live, MutableStateFlow(live)))
    }

    @Test
    fun codexModelIdsDoNotImplySettings() {
        val options = modelOptionsForAgent(
            "Codex", "gpt-4o-mini-high", emptyList(), listOf("gpt-4o-mini-low"),
            stringValue = { "Active" },
        )
        val rows = ModelCatalogGrouper.groupModels(options, "Codex")
        assertEquals(2, rows.size)
        assertTrue(rows.none { it.isFastModel || it.hasEffortVariants })
    }
}
