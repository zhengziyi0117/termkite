package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HarnessCommandAdapterTest {
    @Test fun agentNamesDoNotMatchArbitraryArguments() {
        assertEquals(AgentHarness.GENERIC, AgentHarness.fromAgentKind("cat codex-notes.md"))
        assertEquals(AgentHarness.GENERIC, AgentHarness.fromAgentKind("not-claude"))
        assertEquals(AgentHarness.CODEX, AgentHarness.fromAgentKind("/usr/local/bin/codex"))
        assertEquals(AgentHarness.CLAUDE, AgentHarness.fromAgentKind("Claude Code"))
    }


    @Test
    fun agyQueryCommandsRouteToNativePanelsNeverRawTerminal() {
        assertEquals(
            HarnessCommandAction.OpenContextAndUsage(refreshLive = true),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/usage"),
        )
        assertEquals(
            HarnessCommandAction.OpenContextAndUsage(refreshLive = true),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/quota"),
        )
        assertEquals(
            HarnessCommandAction.OpenContextAndUsage(refreshLive = true),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/context"),
        )
        assertEquals(
            HarnessCommandAction.OpenGitDiff,
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/diff"),
        )
        assertEquals(
            HarnessCommandAction.OpenResumeHistory,
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/resume"),
        )
        assertEquals(
            HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.MCP),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/mcp"),
        )
        assertEquals(
            HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.CONFIG),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/settings"),
        )
        assertEquals(
            HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.PLUGINS),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/plugins"),
        )
        assertEquals(
            HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.AGENTS),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/agents"),
        )
    }

    @Test
    fun agyModelAndEffortSwitchSilentlyWithoutGhostBubbles() {
        assertEquals(
            HarnessCommandAction.OpenModelPicker,
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/model"),
        )
        assertEquals(
            HarnessCommandAction.SwitchModelSilent("/model claude-opus-5-5-high", "claude-opus-5-5-high"),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/model claude-opus-5-5-high"),
        )
        assertEquals(
            HarnessCommandAction.OpenEffortPicker,
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/effort"),
        )
        assertEquals(
            HarnessCommandAction.SwitchEffortSilent("/effort xhigh", "xhigh"),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/effort XHIGH"),
        )
    }

    @Test
    fun agyLifecycleAndWorkflowCommandsRouteProperly() {
        val compact = HarnessCommandAdapter.resolve(AgentHarness.AGY, "/compact")
        assertTrue(compact is HarnessCommandAction.RunSilentControl)
        assertEquals("/compact", (compact as HarnessCommandAction.RunSilentControl).commandToSend)

        // Clicking `/plan` from menu prefills composer; sending `/plan fix bug` sends an AI turn.
        assertEquals(
            HarnessCommandAction.PrefillComposer("/plan "),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/plan", fromMenuClick = true),
        )
        assertEquals(
            HarnessCommandAction.SendAsAiTurn("/plan fix bug"),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/plan fix bug", fromMenuClick = false),
        )
    }

    @Test
    fun resumePreservesModeAndOpaqueSessionId() {
        for (harness in AgentHarness.entries.filterNot { it == AgentHarness.GENERIC }) {
            for (mode in AiPermissionMode.entries) {
                val kind = if (harness == AgentHarness.ACP) "acp:codex-acp" else harness.id
                val request = HarnessCommandAdapter.resumeRequest(harness, "abc --yolo", "/work space", mode, kind)!!
                assertEquals(kind, request.harness)
                assertEquals("abc --yolo", request.resumeSessionId)
                assertEquals(if (harness == AgentHarness.ACP) "default" else mode.name.lowercase(), request.permissionMode)
                assertEquals("/work space", request.cwd)
                assertEquals(false, request.continueLast)
            }
        }
        assertEquals(null, HarnessCommandAdapter.resumeRequest(AgentHarness.CODEX, "", "/work", AiPermissionMode.DEFAULT))
    }

    @Test
    fun modeCommandOpensPanelWithoutArgsAndRunsSilentlyWithArg() {
        assertEquals(
            HarnessCommandAction.OpenModeAndPermissions,
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/mode"),
        )
        val autoMode = HarnessCommandAdapter.resolve(AgentHarness.AGY, "/mode auto")
        assertTrue(autoMode is HarnessCommandAction.RunSilentControl)
        assertEquals("/mode auto", (autoMode as HarnessCommandAction.RunSilentControl).commandToSend)

        val acceptEdits = HarnessCommandAdapter.resolve(AgentHarness.AGY, "/mode accept_edits")
        assertTrue(acceptEdits is HarnessCommandAction.RunSilentControl)
        assertEquals("/mode accept-edits", (acceptEdits as HarnessCommandAction.RunSilentControl).commandToSend)
    }

    @Test
    fun claudeAndCodexSupportFastAndEffortSilently() {
        val claudeFast = HarnessCommandAdapter.resolve(AgentHarness.CLAUDE, "/fast on")
        assertTrue(claudeFast is HarnessCommandAction.ToggleFastModeSilent)
        assertEquals("/fast on", (claudeFast as HarnessCommandAction.ToggleFastModeSilent).commandToSend)
        assertEquals(true, claudeFast.explicitEnabled)

        val codexFast = HarnessCommandAdapter.resolve(AgentHarness.CODEX, "/fast")
        assertEquals(HarnessCommandAction.OpenModelPicker, codexFast)

        assertEquals(
            HarnessCommandAction.SwitchEffortSilent("/effort high", "high"),
            HarnessCommandAdapter.resolve(AgentHarness.CLAUDE, "/effort high"),
        )
        assertEquals(
            CodexModelChange(effort = "xhigh"),
            HarnessCommandAdapter.resolve(AgentHarness.CODEX, "/effort xhigh"),
        )
    }

    @Test
    fun cursorHarnessCommandsAndResumeBuildProperly() {
        assertEquals("Grok Build", AgentHarness.displayNameForId("cursor"))
        assertEquals("cursor", AgentHarness.CURSOR.id)
        assertEquals("acp:grok-build", AgentHarness.displayNameForId("acp:grok-build"))
        assertEquals(AgentHarness.ACP, AgentHarness.fromAgentKind("acp:grok-build"))
        assertEquals(AgentHarness.CURSOR, AgentHarness.fromAgentKind("Cursor"))
        assertEquals(AgentHarness.CURSOR, AgentHarness.fromAgentKind("cursor-agent"))
        assertEquals(
            HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.MCP),
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/mcp"),
        )
        assertEquals(
            HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.PLUGINS),
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/plugins"),
        )
        assertEquals(
            HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.CONFIG),
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/config"),
        )
        assertEquals(
            HarnessCommandAction.OpenModeAndPermissions,
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/plan", fromMenuClick = true),
        )
        assertEquals(
            HarnessCommandAction.SendAsAiTurn("/plan fix the tests"),
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/plan fix the tests", fromMenuClick = false),
        )
    }

    @Test
    fun resetSessionCommandsRoutePerHarnessAndExposeBothSlashEntries() {
        assertEquals("/clear", HarnessCommandAdapter.primaryResetCommand(AgentHarness.AGY))
        assertEquals("/clear", HarnessCommandAdapter.primaryResetCommand(AgentHarness.CLAUDE))
        assertEquals("/new", HarnessCommandAdapter.primaryResetCommand(AgentHarness.CODEX))
        assertEquals("/new", HarnessCommandAdapter.primaryResetCommand(AgentHarness.CURSOR))
        assertEquals("/clear", HarnessCommandAdapter.primaryResetCommand(AgentHarness.GENERIC))

        // Agy: /new, /clear, /reset all canonicalize to bare /clear
        assertEquals(
            HarnessCommandAction.ResetSession("/clear", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/new"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/clear", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/clear extra-arg"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/clear", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.AGY, "/reset"),
        )

        // Claude: canonicalizes /new and /reset to /clear while preserving optional session label
        assertEquals(
            HarnessCommandAction.ResetSession("/clear", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CLAUDE, "/new"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/clear sprint-1", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CLAUDE, "/new sprint-1"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/clear", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CLAUDE, "/reset"),
        )

        // Codex: preserves /new vs /clear and optional name, maps /reset to /new
        assertEquals(
            HarnessCommandAction.ResetSession("/new bug bash", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CODEX, "/new bug bash"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/clear release prep", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CODEX, "/clear release prep"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/new", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CODEX, "/reset"),
        )

        // Cursor: canonicalizes /clear and /reset to bare /new
        assertEquals(
            HarnessCommandAction.ResetSession("/new", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/new"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/new", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/clear something"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/new", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/reset"),
        )

        // Generic: keeps /new vs /clear, maps /reset to /clear
        assertEquals(
            HarnessCommandAction.ResetSession("/new", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.GENERIC, "/new"),
        )
        assertEquals(
            HarnessCommandAction.ResetSession("/clear", "已开启新会话"),
            HarnessCommandAdapter.resolve(AgentHarness.GENERIC, "/reset"),
        )

        // Every harness catalog exposes both /new and /clear without duplicates
        for (harness in AgentHarness.entries) {
            val cmds = HarnessCommandAdapter.builtinCatalog(harness).map { it.command }
            assertTrue("${harness.id} missing /new", "/new" in cmds)
            assertTrue("${harness.id} missing /clear", "/clear" in cmds)
            assertEquals("${harness.id} has duplicate commands", cmds.size, cmds.toSet().size)
        }
    }

    @Test
    fun clearsComposerDraftOnlyWhenDraftMatchesSubmittedCommandOrMenuPrefix() {
        // Switching model / effort / mode / fast / option from sheets must preserve user drafts
        assertFalse(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "帮我重构一下登录模块",
                command = "/model Gemini Neon (High)",
                fromMenuClick = false,
            ),
        )
        assertFalse(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "帮我重构一下登录模块",
                command = "/effort xhigh",
                fromMenuClick = false,
            ),
        )
        assertFalse(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "帮我重构一下登录模块",
                command = "/mode accept-edits",
                fromMenuClick = false,
            ),
        )
        assertFalse(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "帮我重构一下登录模块",
                command = "/option context 1m",
                fromMenuClick = false,
            ),
        )
        assertFalse(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "帮我重构一下登录模块",
                command = "/model",
                fromMenuClick = true,
            ),
        )

        // Exact slash command typed & submitted in composer IS cleared
        assertTrue(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "  /model Gemini Neon (High)  ",
                command = "/model Gemini Neon (High)",
                fromMenuClick = false,
            ),
        )
        assertTrue(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "/compact",
                command = "/compact",
                fromMenuClick = false,
            ),
        )

        // Partial inline slash prefix completed via menu click IS cleared
        assertTrue(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "/mod",
                command = "/model",
                fromMenuClick = true,
            ),
        )
        assertFalse(
            HarnessCommandAdapter.shouldClearComposerDraft(
                draft = "/mod",
                command = "/diff",
                fromMenuClick = true,
            ),
        )
    }
}
