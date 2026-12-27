package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ModelChoiceDto
import io.github.zhengziyi0117.termkite.nativecore.SessionChoiceDto
import io.github.zhengziyi0117.termkite.nativecore.SessionOptionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionControlsTest {
    private val permission = SessionOptionDto(
        id = "permissionPolicy", category = "mode", choices = listOf(SessionChoiceDto("Review_Only")),
    )
    private val effort = SessionOptionDto(
        id = "reasoningLevel", category = "thought_level", choices = listOf(SessionChoiceDto("Extra High")),
    )

    private fun menu(harness: AgentHarness, picker: SessionControls) =
        HarnessCommandAdapter.mergeCatalog(harness, emptyList()).map { it.command }.filter(picker::permits)

    @Test
    fun onlyParametersExposeSettingsWithoutGrantingPermissionOrModelControls() {
        val context = ChatContextInfoDto(
            supportedControls = listOf("effort", "option"),
            sessionOptions = listOf(effort, permission, permission.copy(id = "model", category = "other")),
        )
        for (harness in listOf(AgentHarness.ACP, AgentHarness.AGY, AgentHarness.CURSOR)) {
            val picker = DaemonUiPolicy.picker(context, harness)
            assertTrue(picker.canConfigureModel)
            assertEquals(listOf(effort), picker.parameters)
            assertNull(picker.mode)
            val commands = menu(harness, picker)
            assertTrue("/option" in commands)
            for (command in listOf("/permissions", "/approvals", "/mode", "/model")) {
                assertFalse(command in commands)
                assertFalse(picker.permits(command))
            }
            assertFalse(picker.permits("/mode Review_Only"))
            assertFalse(picker.permits("/option permissionPolicy Review_Only"))
            assertFalse(picker.permits("/option model Review_Only"))
            assertTrue(picker.permits("/option reasoningLevel Extra High"))
            assertFalse(picker.permits("/option reasoningLevel extra high"))
            assertTrue(picker.permits("/effort Extra High"))
            val action = HarnessCommandAdapter.resolve(harness, "/EFFORT Extra High", nativeAcp = true)
            assertEquals("/effort Extra High", (action as HarnessCommandAction.RunSilentControl).commandToSend)
            assertEquals(harness != AgentHarness.CURSOR, picker.permits("/plan"))
            assertTrue(picker.permits("/plan describe the work"))
        }
    }

    @Test
    fun modeOnlyUsesTheExactAdvertisedValueAndDoesNotOpenTheModelPanel() {
        val context = ChatContextInfoDto(
            supportedControls = listOf("mode", "option"), sessionOptions = listOf(permission),
        )
        val picker = DaemonUiPolicy.picker(context, AgentHarness.ACP)
        assertEquals(permission, picker.mode)
        assertFalse(picker.canConfigureModel)
        assertTrue(picker.parameters.isEmpty())
        assertTrue("/permissions" in menu(AgentHarness.ACP, picker))
        assertTrue(picker.permits("/approvals"))
        assertTrue(picker.permits("/mode Review_Only"))
        assertFalse(picker.permits("/mode review-only"))
        assertFalse(picker.permits("/option permissionPolicy Review_Only"))
        assertFalse(picker.permits("/option"))
        assertFalse(picker.permits("/model"))
        for (command in listOf("/MODE\tReview_Only", "/OPTION\treasoningLevel Extra High")) {
            val result = HarnessCommandAdapter.resolve(AgentHarness.ACP, command)
            assertEquals(command.substringBefore('\t').lowercase() + " " + command.substringAfter('\t'),
                (result as HarnessCommandAction.RunSilentControl).commandToSend)
        }
    }

    @Test
    fun missingEmptyAndAmbiguousModesFailClosed() {
        for (options in listOf(
            emptyList(), listOf(permission.copy(choices = emptyList())),
            listOf(permission.copy(id = "mode", category = "other")),
            listOf(permission, permission.copy(id = "second")),
            listOf(permission, permission.copy(category = "other")),
        )) {
            val picker = DaemonUiPolicy.picker(
                ChatContextInfoDto(supportedControls = listOf("mode", "option", "reload", "yolo"), sessionOptions = options),
                AgentHarness.AGY,
            )
            assertNull(picker.mode)
            assertFalse(picker.canConfigureModel)
            assertFalse(picker.permits("/mode yolo"))
        }
    }

    @Test
    fun speedControlsRespectTheNativeProtocolAndAdvertisedChoices() {
        val fast = SessionOptionDto(id = "fast", choices = listOf(SessionChoiceDto("true")))
        val acp = DaemonUiPolicy.picker(
            ChatContextInfoDto(supportedControls = listOf("option", "fast"), sessionOptions = listOf(fast)),
            AgentHarness.CURSOR,
        )
        assertTrue("/fast" in menu(AgentHarness.CURSOR, acp))
        assertTrue(acp.permits("/fast on"))
        assertFalse(acp.permits("/fast off"))
        assertFalse(acp.permits("/fast invalid"))
        assertTrue(acp.permits("/option fast true"))
        assertEquals(HarnessCommandAction.OpenModelPicker,
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/fast", nativeAcp = true))

        fun codex(tier: String) = DaemonUiPolicy.picker(
            ChatContextInfoDto(
                supportedControls = listOf("service_tier"),
                sessionOptions = listOf(SessionOptionDto(id = "service_tier", choices = listOf(SessionChoiceDto(tier)))),
            ), AgentHarness.CODEX,
        )
        assertFalse(codex("standard").permits("/fast"))
        val picker = codex("fast")
        assertTrue(picker.permits("/fast"))
        assertTrue(picker.permits("/model --speed=standard"))
        assertTrue(picker.permits("/model --speed=fast"))
        assertFalse(picker.permits("/model --speed=custom"))
    }

    @Test
    fun changingChoicesWithoutChangingControlsRefreshesTheMenu() {
        val empty = ChatContextInfoDto(supportedControls = listOf("model", "mode", "option"))
        val live = empty.copy(modelChoices = listOf(ModelChoiceDto("opaque model")), sessionOptions = listOf(permission, effort))
        val picker = DaemonUiPolicy.picker(live, AgentHarness.ACP)
        assertTrue(picker.permits("/model opaque model"))
        assertFalse(picker.permits("/model Other"))
        val commands = listOf("/model", "/permissions", "/option")
        assertTrue(commands.all { it in menu(AgentHarness.ACP, picker) })
        val reloaded = DaemonUiPolicy.picker(empty, AgentHarness.ACP)
        assertTrue(commands.none { it in menu(AgentHarness.ACP, reloaded) })
        assertFalse(reloaded.permits("/model opaque model"))
        assertFalse(reloaded.permits("/option reasoningLevel Extra High"))
    }

    @Test
    fun codexSupportsExplicitModelIdsAndKeepsApprovalOnTheDedicatedRoute() {
        val mode = permission.copy(id = "mode", choices = listOf(SessionChoiceDto("read-only"), SessionChoiceDto("full")))
        val context = ChatContextInfoDto(supportedControls = listOf("mode", "model"), sessionOptions = listOf(mode))
        val picker = DaemonUiPolicy.picker(context, AgentHarness.CODEX)
        assertTrue(picker.permits("/model custom-model"))
        assertFalse(picker.permits("/model"))
        assertTrue(picker.permits("/mode plan"))
        assertTrue(picker.permits("/mode full"))
        assertFalse(picker.permits("/mode full other-thread"))
        assertFalse(picker.permits("/option mode full"))
        assertFalse(picker.permits("/fast"))
        assertFalse(picker.permits("/model custom-model --speed=fast"))
        assertFalse(picker.permits("/model custom-model high"))
    }
}
