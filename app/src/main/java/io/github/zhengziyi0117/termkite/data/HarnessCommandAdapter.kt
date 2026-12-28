package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiLaunchRequest
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredCommandDto

enum class AgentHarness(val id: String, val displayName: String) {
    AGY("agy", "Antigravity"),
    CLAUDE("claude", "Claude Code"),
    CODEX("codex", "Codex"),
    CURSOR("cursor", "Grok Build"),
    ACP("acp", "ACP"),
    GENERIC("generic", "AI"),
    ;

    companion object {
        private val acpProvider = Regex("acp:[a-z0-9][a-z0-9._-]{0,47}")

        fun isAcpProvider(id: String): Boolean = acpProvider.matches(id)

        fun displayNameForId(id: String): String =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) }?.displayName ?: id.ifBlank { "Agent" }

        fun fromAgentKind(agentKind: String): AgentHarness {
            val lower = agentKind.trim().lowercase()
            if (lower.startsWith("acp:")) return if (isAcpProvider(agentKind)) ACP else GENERIC
            return when (lower.substringBefore(' ').substringAfterLast('/')) {
                "agy", "antigravity", "antigravity-cli" -> AGY
                "claude", "claude-code", "claude_code" -> CLAUDE
                "codex", "codex-cli", "codex-raw" -> CODEX
                "cursor-agent" -> CURSOR
                "cursor" -> if (lower.startsWith("cursor")) CURSOR else GENERIC
                "openai" -> if (lower == "openai codex") CODEX else GENERIC
                else -> GENERIC
            }
        }
    }
}

enum class CommandExecutionMode {
    /** Opens a dedicated native Material 3 sheet without sending text to the terminal. */
    NATIVE_PANEL,

    /** Dispatches silently to the remote harness with a feedback pill (no fake chat bubble). */
    SILENT_CONTROL,

    /** Prefills `/cmd ` into the composer so the user can type their task before sending. */
    PROMPT_TEMPLATE,

    /** Sends a user prompt through the active adapter. */
    AI_PROMPT,
}

enum class HarnessInfoKind(val queryKey: String, val label: String) {
    AGENTS("agents", "自定义 Agents"),
    MCP("mcp", "MCP 服务器"),
    PLUGINS("plugins", "插件列表"),
    CONFIG("config", "配置详情"),
    CHANGELOG("changelog", "更新日志"),
}

data class HarnessSlashSpec(
    val command: String,
    val title: String,
    val description: String,
    val category: String,
    val mode: CommandExecutionMode,
)

sealed interface HarnessCommandAction {
    data class OpenContextAndUsage(val refreshLive: Boolean = true) : HarnessCommandAction
    data object OpenModelPicker : HarnessCommandAction
    data object InvalidCodexSetting : HarnessCommandAction
    data object OpenEffortPicker : HarnessCommandAction
    data object OpenModeAndPermissions : HarnessCommandAction
    data object OpenGitDiff : HarnessCommandAction
    data object OpenResumeHistory : HarnessCommandAction
    data class OpenSkillsAndCommands(val query: String = "") : HarnessCommandAction
    data class OpenHarnessInfo(val kind: HarnessInfoKind) : HarnessCommandAction
    data class SwitchModelSilent(val commandToSend: String, val displayModel: String) : HarnessCommandAction
    data class SwitchEffortSilent(val commandToSend: String, val effort: String) : HarnessCommandAction
    data class ToggleFastModeSilent(
        val commandToSend: String,
        val explicitEnabled: Boolean?,
        val feedbackText: String,
    ) : HarnessCommandAction
    data class RunSilentControl(
        val commandToSend: String,
        val feedbackText: String,
        val refreshCapabilities: Boolean = false,
    ) : HarnessCommandAction

    data class ResetSession(
        val commandToSend: String,
        val feedbackText: String,
    ) : HarnessCommandAction

    data class PrefillComposer(val prefill: String) : HarnessCommandAction
    data class SendAsAiTurn(val promptText: String) : HarnessCommandAction
}

/**
 * By-harness command router & catalog.
 *
 * Ensures query/config/lifecycle commands are handled natively per harness (`agy`, `claude`, `codex`)
 * instead of blindly typing into the terminal and relying on terminal capture or leaving ghost chat bubbles.
 */
object HarnessCommandAdapter {
    private val validAgyEfforts = setOf("low", "medium", "high", "xhigh", "max")

    /**
     * Returns true only when [draft] itself is the command being submitted (or an inline `/prefix`
     * completed via menu click), so switching models/effort/mode from sheets never wipes a user's
     * in-progress prompt draft.
     */
    fun shouldClearComposerDraft(
        draft: String,
        command: String,
        fromMenuClick: Boolean,
    ): Boolean {
        val cleanDraft = draft.trim()
        val cleanCmd = command.trim()
        if (cleanDraft.isEmpty() || cleanCmd.isEmpty()) return false
        if (cleanDraft == cleanCmd) return true
        return fromMenuClick &&
            cleanDraft.startsWith("/") &&
            cleanDraft.none { it.isWhitespace() } &&
            cleanCmd.startsWith(cleanDraft, ignoreCase = true)
    }

    fun resolve(
        harness: AgentHarness,
        rawInput: String,
        fromMenuClick: Boolean = false,
        nativeAcp: Boolean = harness == AgentHarness.ACP,
    ): HarnessCommandAction {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("/")) {
            return HarnessCommandAction.SendAsAiTurn(trimmed)
        }

        val firstSpace = trimmed.indexOfFirst { it.isWhitespace() }
        val cmd = (if (firstSpace < 0) trimmed else trimmed.substring(0, firstSpace)).lowercase()
        val args = if (firstSpace < 0) "" else trimmed.substring(firstSpace + 1).trim()

        // ACP option IDs and values are opaque, including on Agy and Cursor.
        if (nativeAcp && (cmd == "/option" || cmd == "/effort" || cmd == "/fast")) {
            return if (args.isEmpty()) HarnessCommandAction.OpenModelPicker
            else HarnessCommandAction.RunSilentControl("$cmd $args", "")
        }

        // 1. Cross-harness native query & control commands
        when (cmd) {
            "/usage", "/quota", "/credits", "/context", "/status", "/cost" ->
                return HarnessCommandAction.OpenContextAndUsage(refreshLive = true)

            "/model" -> return if (args.isEmpty()) {
                HarnessCommandAction.OpenModelPicker
            } else if (harness == AgentHarness.CODEX) {
                CodexModelChange.parse(args) ?: HarnessCommandAction.InvalidCodexSetting
            } else {
                HarnessCommandAction.SwitchModelSilent(
                    commandToSend = "/model $args",
                    displayModel = args,
                )
            }

            "/permissions", "/approvals" ->
                return HarnessCommandAction.OpenModeAndPermissions

            "/mode" -> return if (args.isEmpty()) {
                HarnessCommandAction.OpenModeAndPermissions
            } else {
                val norm = if (nativeAcp) args else args.lowercase().replace("_", "-")
                HarnessCommandAction.RunSilentControl(
                    commandToSend = "/mode $norm",
                    feedbackText = "已切换权限模式 → $norm",
                )
            }

            "/diff" ->
                return HarnessCommandAction.OpenGitDiff

            "/resume", "/history", "/conversations" ->
                return HarnessCommandAction.OpenResumeHistory

            "/skills", "/help", "/commands" ->
                return HarnessCommandAction.OpenSkillsAndCommands()

            "/compact" ->
                return if (harness == AgentHarness.ACP) HarnessCommandAction.SendAsAiTurn(trimmed)
                else HarnessCommandAction.RunSilentControl(
                    commandToSend = if (args.isEmpty()) "/compact" else "/compact $args",
                    feedbackText = "已发送 /compact，正在压缩上下文…",
                )

            "/clear", "/new", "/reset" ->
                return resolveResetCommand(harness, cmd, args)
        }

        // 2. Harness-specialized commands
        when (harness) {
            AgentHarness.AGY -> {
                when (cmd) {
                    "/effort" -> {
                        val normEffort = args.lowercase()
                        return if (normEffort.isEmpty()) {
                            HarnessCommandAction.OpenEffortPicker
                        } else if (normEffort in validAgyEfforts) {
                            HarnessCommandAction.SwitchEffortSilent(
                                commandToSend = "/effort $normEffort",
                                effort = normEffort,
                            )
                        } else {
                            HarnessCommandAction.OpenEffortPicker
                        }
                    }
                    "/config", "/settings" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.CONFIG)
                    "/mcp" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.MCP)
                    "/plugin", "/plugins" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.PLUGINS)
                    "/agents", "/agent" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.AGENTS)
                    "/changelog" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.CHANGELOG)
                    "/plan", "/boost", "/goal", "/grill-me", "/teamwork", "/learn", "/schedule", "/browser" -> {
                        if (args.isEmpty() && fromMenuClick) {
                            return HarnessCommandAction.PrefillComposer("$cmd ")
                        }
                        return HarnessCommandAction.SendAsAiTurn(trimmed)
                    }
                }
            }

            AgentHarness.CLAUDE -> {
                when (cmd) {
                    "/effort" -> {
                        val normEffort = args.lowercase()
                        return if (normEffort.isEmpty()) {
                            HarnessCommandAction.OpenEffortPicker
                        } else if (normEffort in validAgyEfforts) {
                            HarnessCommandAction.SwitchEffortSilent(
                                commandToSend = "/effort $normEffort",
                                effort = normEffort,
                            )
                        } else {
                            HarnessCommandAction.OpenEffortPicker
                        }
                    }
                    "/fast" -> return resolveFastCommand(args)
                    "/config", "/settings" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.CONFIG)
                    "/review" -> {
                        if (args.isEmpty() && fromMenuClick) {
                            return HarnessCommandAction.PrefillComposer("$cmd ")
                        }
                        return HarnessCommandAction.SendAsAiTurn(trimmed)
                    }
                }
            }

            AgentHarness.CODEX -> {
                when (cmd) {
                    "/plan" -> return HarnessCommandAction.RunSilentControl(
                        if (args.equals("off", ignoreCase = true)) "/plan off" else "/plan on", "",
                    )
                    "/effort" -> return if (args.isBlank()) {
                        HarnessCommandAction.OpenModelPicker
                    } else {
                        CodexModelChange.forEffort(args)
                            ?: HarnessCommandAction.InvalidCodexSetting
                    }
                    "/fast" -> return when (args.lowercase()) {
                        "" -> HarnessCommandAction.OpenModelPicker
                        "on", "true", "enable", "1" -> CodexModelChange(speed = "fast")
                        "off", "false", "disable", "0" -> CodexModelChange(speed = "standard")
                        else -> HarnessCommandAction.InvalidCodexSetting
                    }
                    "/config", "/settings" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.CONFIG)
                    "/review" -> {
                        if (args.isEmpty() && fromMenuClick) {
                            return HarnessCommandAction.PrefillComposer("$cmd ")
                        }
                        return HarnessCommandAction.SendAsAiTurn(trimmed)
                    }
                }
            }

            AgentHarness.CURSOR -> {
                when (cmd) {
                    "/fast" -> return resolveFastCommand(args)
                    "/option" -> return if (args.isBlank()) {
                        HarnessCommandAction.OpenModelPicker
                    } else {
                        HarnessCommandAction.RunSilentControl(
                            commandToSend = "/option $args",
                            feedbackText = "已更新会话设置",
                        )
                    }
                    "/plan" -> return if (args.isEmpty()) {
                        HarnessCommandAction.OpenModeAndPermissions
                    } else {
                        HarnessCommandAction.SendAsAiTurn(trimmed)
                    }
                    "/config", "/settings" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.CONFIG)
                    "/mcp" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.MCP)
                    "/plugin", "/plugins" ->
                        return HarnessCommandAction.OpenHarnessInfo(HarnessInfoKind.PLUGINS)
                    "/compress" ->
                        return HarnessCommandAction.RunSilentControl(
                            commandToSend = if (args.isEmpty()) "/compress" else "/compress $args",
                            feedbackText = "已发送 /compress，正在压缩上下文…",
                        )
                }
            }

            AgentHarness.ACP, AgentHarness.GENERIC -> Unit
        }

        // 3. Custom / remote skill or command: if clicked from menu without args, prefill so user can add context.
        if (fromMenuClick && args.isEmpty()) {
            return HarnessCommandAction.PrefillComposer("$cmd ")
        }
        return HarnessCommandAction.SendAsAiTurn(trimmed)
    }

    fun primaryResetCommand(harness: AgentHarness): String = when (harness) {
        AgentHarness.CODEX, AgentHarness.CURSOR, AgentHarness.ACP -> "/new"
        AgentHarness.AGY, AgentHarness.CLAUDE, AgentHarness.GENERIC -> "/clear"
    }

    private fun resolveResetCommand(
        harness: AgentHarness,
        cmd: String,
        args: String,
    ): HarnessCommandAction.ResetSession {
        val commandToSend = when (harness) {
            AgentHarness.AGY -> "/clear"
            AgentHarness.CLAUDE -> if (args.isEmpty()) "/clear" else "/clear $args"
            AgentHarness.CODEX -> {
                val base = if (cmd == "/clear") "/clear" else "/new"
                if (args.isEmpty()) base else "$base $args"
            }
            AgentHarness.CURSOR, AgentHarness.ACP -> "/new"
            AgentHarness.GENERIC -> if (cmd == "/new") "/new" else "/clear"
        }
        return HarnessCommandAction.ResetSession(
            commandToSend = commandToSend,
            feedbackText = "已开启新会话",
        )
    }

    private fun resolveFastCommand(args: String): HarnessCommandAction.ToggleFastModeSilent {
        return when (args.lowercase()) {
            "on", "true", "enable", "1" -> HarnessCommandAction.ToggleFastModeSilent(
                commandToSend = "/fast on",
                explicitEnabled = true,
                feedbackText = "已开启 Fast 快速模式",
            )
            "off", "false", "disable", "0" -> HarnessCommandAction.ToggleFastModeSilent(
                commandToSend = "/fast off",
                explicitEnabled = false,
                feedbackText = "已关闭 Fast 快速模式",
            )
            else -> HarnessCommandAction.ToggleFastModeSilent(
                commandToSend = "/fast",
                explicitEnabled = null,
                feedbackText = "已切换 Fast 快速模式",
            )
        }
    }

    fun resumeRequest(
        harness: AgentHarness,
        sessionId: String,
        cwd: String,
        permissionMode: AiPermissionMode,
        agentKind: String = harness.id,
    ): AiLaunchRequest? {
        if (harness == AgentHarness.GENERIC || sessionId.isBlank() || cwd.isBlank()) return null
        if (harness == AgentHarness.ACP) {
            if (!AgentHarness.isAcpProvider(agentKind)) return null
            return AiLaunchRequest(agentKind, cwd, "default", sessionId, false)
        }
        return AiLaunchRequest(harness.id, cwd, permissionMode.name.lowercase(), sessionId, false)
    }

    private val optionSpec = HarnessSlashSpec("/option", "会话参数", "查看客户端提供的选项", "原生面板", CommandExecutionMode.NATIVE_PANEL)

    fun builtinCatalog(harness: AgentHarness): List<HarnessSlashSpec> = when (harness) {
        AgentHarness.AGY -> listOf(
            HarnessSlashSpec("/usage", "用量与额度", "查看模型用量和剩余额度", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/context", "上下文占用", "查看 Token 占比、模型与会话信息", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/model", "切换模型", "打开 Agy 实时模型列表与推理强度", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            optionSpec,
            HarnessSlashSpec("/effort", "推理强度", "原生切换 Low / Med / High / xHigh / Max", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/diff", "查看 Git 变更", "原生彩色 Diff 面板查看工作区改动", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/resume", "历史会话", "从 Agy 历史记录一键恢复对话", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/permissions", "权限与模式", "切换审批模式或新建 YOLO 会话", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/config", "Agy 配置", "查看 settings.json 配置详情", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/mcp", "MCP 服务器", "查看已配置的 MCP 服务状态", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/plugins", "已装插件", "查看 Agy 已安装插件", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/agents", "自定义 Agents", "查看可用子 Agent 列表", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/compact", "压缩上下文", "静默总结历史释放上下文窗口", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/new", "新建会话", "清空上下文并开启新对话（映射到 /clear）", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/clear", "清空对话", "静默重置当前会话上下文", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/plan", "规划模式", "分步规划后再执行（写入对话）", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
            HarnessSlashSpec("/boost", "深度思考", "多视角分析与严格验证", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
            HarnessSlashSpec("/goal", "目标模式", "持续推进直到任务彻底完成", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
            HarnessSlashSpec("/grill-me", "方案对齐", "交互澄清关键设计决策", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
            HarnessSlashSpec("/teamwork", "多 Agent 团队", "多智能体并行协同处理任务", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
            HarnessSlashSpec("/learn", "持久化经验", "记住当前配置或修正偏好", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
            HarnessSlashSpec("/schedule", "定时任务", "设置周期或一次性提醒任务", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
            HarnessSlashSpec("/browser", "浏览器", "网页检索与页面交互", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
        )

        AgentHarness.CLAUDE -> listOf(
            HarnessSlashSpec("/usage", "额度与状态", "打开原生上下文与额度面板", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/context", "上下文占比", "查看 Token 占用与模型信息", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/model", "切换模型", "打开原生模型选择器与速度设置", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/effort", "推理强度", "切换 Low / Med / High / xHigh / Max", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/fast", "Fast 模式", "静默开关 Claude Fast 极速输出", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/diff", "查看 Git 变更", "原生彩色 Diff 面板查看工作区改动", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/permissions", "权限策略", "查看或切换审批模式", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/config", "Claude 配置", "查看脱敏后的 settings.json", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/compact", "压缩上下文", "静默摘要历史节省 Token", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/new", "新建会话", "开启空白上下文的新对话（映射到 /clear）", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/clear", "清空上下文", "清除历史并重置会话窗口", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/review", "代码审查", "让 Claude 审查当前改动", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
        )

        AgentHarness.CODEX -> listOf(
            HarnessSlashSpec("/status", "状态与上下文", "打开原生上下文与模型状态面板", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/model", "切换模型", "选择 Codex 模型、推理强度与 Fast 模式", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/effort", "推理强度", "切换 Low / Med / High / xHigh 深度", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/fast", "Fast 模式", "选择 Codex 响应速度", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/diff", "查看 Git 变更", "原生彩色 Diff 面板查看改动", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/resume", "历史会话", "从 Codex 历史记录一键恢复", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/permissions", "Codex 权限", "查看或切换当前会话的权限", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/config", "Codex 配置", "查看脱敏后的 config.toml", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/plan", "规划模式", "开启原生 Plan，输入 /plan off 退出", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/compact", "压缩上下文", "立即压缩，或用 /compact 80 设置自动压缩百分比", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/new", "新建会话", "开启全新对话，可选附带会话名称", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/clear", "新建对话", "在当前项目开启新对话", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/review", "代码审查", "执行自动化 Code Review", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
        )

        AgentHarness.CURSOR -> listOf(
            HarnessSlashSpec("/status", "状态与上下文", "查看当前会话上下文状态", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/model", "切换模型", "查看并切换可用模型", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            optionSpec,
            HarnessSlashSpec("/diff", "查看 Git 变更", "原生彩色 Diff 面板查看改动", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/resume", "历史会话", "从历史对话一键恢复", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/permissions", "权限模式", "切换 Agent / Plan / Ask，或新建 YOLO 会话", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/config", "${harness.displayName} 配置", "查看脱敏后的 cli-config.json", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/mcp", "MCP 服务器", "查看 MCP 服务列表", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/plugins", "已装插件", "查看已安装的插件", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/compact", "压缩上下文", "静默压缩当前对话上下文", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/new", "新建会话", "在当前项目开启新对话", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/clear", "清空对话", "重置当前会话上下文（映射到 /new）", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/fast", "Fast 模式", "选择响应速度", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/plan", "规划模式", "打开 Agent / Plan / Ask 模式", "原生面板", CommandExecutionMode.NATIVE_PANEL),
        )

        AgentHarness.ACP -> builtinCatalog(AgentHarness.GENERIC).filterNot { it.command == "/compact" } + listOf(
            optionSpec,
            HarnessSlashSpec("/resume", "历史会话", "仅恢复当前项目的会话", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/permissions", "权限与模式", "查看会话提供的权限选项", "原生面板", CommandExecutionMode.NATIVE_PANEL),
        )

        AgentHarness.GENERIC -> listOf(
            HarnessSlashSpec("/status", "状态与上下文", "查看当前会话状态", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/model", "切换模型", "打开模型选择器", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/diff", "查看 Git 变更", "查看工作区代码变更", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/compact", "压缩上下文", "压缩历史上下文", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/new", "新建会话", "重置并开启新对话", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/clear", "清空上下文", "清空对话重来", "会话控制", CommandExecutionMode.SILENT_CONTROL),
        )
    }

    fun mergeCatalog(
        harness: AgentHarness,
        discovered: List<DiscoveredCommandDto>,
    ): List<HarnessSlashSpec> {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<HarnessSlashSpec>()

        // 1. Built-in harness-adapted commands first so native panels are immediately discoverable.
        for (b in builtinCatalog(harness)) {
            if (seen.add(b.command.lowercase())) {
                result += b
            }
        }

        // 2. Discovered project & user custom commands / skills.
        for (d in discovered) {
            val cmd = d.command.trim()
            if (cmd.isBlank() || !seen.add(cmd.lowercase())) continue
            val cat = when (d.source) {
                "project_command" -> "项目命令"
                "project_skill" -> "项目 Skill"
                "user_command" -> "用户命令"
                "user_skill" -> "用户 Skill"
                "builtin_skill" -> "内置 Skill"
                else -> "远端"
            }
            result += HarnessSlashSpec(
                command = cmd,
                title = d.title.ifBlank { cmd.removePrefix("/") },
                description = d.description,
                category = cat,
                mode = if (d.immediate) CommandExecutionMode.AI_PROMPT else CommandExecutionMode.PROMPT_TEMPLATE,
            )
        }
        return result
    }
}
