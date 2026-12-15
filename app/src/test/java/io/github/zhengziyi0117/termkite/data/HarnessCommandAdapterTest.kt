package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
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
    fun buildsHarnessSpecificResumeCommands() {
        assertEquals(
            "agy --dangerously-skip-permissions --conversation abc-123",
            HarnessCommandAdapter.buildResumeCommand(AgentHarness.AGY, "abc-123", AiPermissionMode.YOLO),
        )
        assertEquals(
            "claude --permission-mode auto --resume sess-9",
            HarnessCommandAdapter.buildResumeCommand(AgentHarness.CLAUDE, "sess-9", AiPermissionMode.AUTO),
        )
        assertEquals(
            "codex resume codex-42 --full-auto",
            HarnessCommandAdapter.buildResumeCommand(AgentHarness.CODEX, "codex-42", AiPermissionMode.AUTO),
        )
    }

    @Test
    fun claudeAndCodexSupportFastAndEffortSilently() {
        val claudeFast = HarnessCommandAdapter.resolve(AgentHarness.CLAUDE, "/fast on")
        assertTrue(claudeFast is HarnessCommandAction.ToggleFastModeSilent)
        assertEquals("/fast on", (claudeFast as HarnessCommandAction.ToggleFastModeSilent).commandToSend)
        assertEquals(true, claudeFast.explicitEnabled)

        val codexFast = HarnessCommandAdapter.resolve(AgentHarness.CODEX, "/fast")
        assertEquals("/fast", (codexFast as CodexModelChange).command)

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
            HarnessCommandAction.PrefillComposer("/plan "),
            HarnessCommandAdapter.resolve(AgentHarness.CURSOR, "/plan", fromMenuClick = true),
        )
        assertEquals(
            "cursor-agent --yolo --resume cur-99",
            HarnessCommandAdapter.buildResumeCommand(AgentHarness.CURSOR, "cur-99", AiPermissionMode.YOLO),
        )
        assertEquals(
            "cursor-agent --auto-review --resume cur-99",
            HarnessCommandAdapter.buildResumeCommand(AgentHarness.CURSOR, "cur-99", AiPermissionMode.AUTO),
        )
    }
}
