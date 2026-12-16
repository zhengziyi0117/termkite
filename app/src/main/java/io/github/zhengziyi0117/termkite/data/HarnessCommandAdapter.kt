package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.DiscoveredCommandDto

enum class AgentHarness(val id: String, val displayName: String) {
    AGY("agy", "Antigravity"),
    CLAUDE("claude", "Claude Code"),
    CODEX("codex", "Codex"),
    CURSOR("cursor", "Cursor"),
    GENERIC("generic", "AI"),
    ;

    companion object {
        fun fromAgentKind(agentKind: String): AgentHarness {
            val lower = agentKind.trim().lowercase()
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

    /** Sends as a normal AI turn that writes into the structured JSONL transcript. */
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

    fun resolve(
        harness: AgentHarness,
        rawInput: String,
        fromMenuClick: Boolean = false,
    ): HarnessCommandAction {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty() || !trimmed.startsWith("/")) {
            return HarnessCommandAction.SendAsAiTurn(trimmed)
        }

        val firstSpace = trimmed.indexOfFirst { it.isWhitespace() }
        val cmd = (if (firstSpace < 0) trimmed else trimmed.substring(0, firstSpace)).lowercase()
        val args = if (firstSpace < 0) "" else trimmed.substring(firstSpace + 1).trim()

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
                val norm = args.lowercase().replace("_", "-")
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
                return HarnessCommandAction.RunSilentControl(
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
                    "/effort" -> return if (args.isBlank()) {
                        HarnessCommandAction.OpenModelPicker
                    } else {
                        CodexModelChange.forEffort(args)
                            ?: HarnessCommandAction.InvalidCodexSetting
                    }
                    "/fast" -> return when (args.lowercase()) {
                        "" -> CodexModelChange()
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
                    "/plan" -> {
                        if (args.isEmpty() && fromMenuClick) {
                            return HarnessCommandAction.PrefillComposer("$cmd ")
                        }
                        return HarnessCommandAction.SendAsAiTurn(trimmed)
                    }
                }
            }

            AgentHarness.GENERIC -> Unit
        }

        // 3. Custom / remote skill or command: if clicked from menu without args, prefill so user can add context.
        if (fromMenuClick && args.isEmpty()) {
            return HarnessCommandAction.PrefillComposer("$cmd ")
        }
        return HarnessCommandAction.SendAsAiTurn(trimmed)
    }

    fun primaryResetCommand(harness: AgentHarness): String = when (harness) {
        AgentHarness.CODEX, AgentHarness.CURSOR -> "/new"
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
            AgentHarness.CURSOR -> "/new"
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

    fun buildResumeCommand(
        harness: AgentHarness,
        sessionId: String,
        permissionMode: AiPermissionMode,
    ): String {
        val safeId = sessionId.trim().replace("'", "").replace("\"", "")
        return when (harness) {
            AgentHarness.AGY -> buildString {
                append("agy")
                when (permissionMode) {
                    AiPermissionMode.YOLO -> append(" --dangerously-skip-permissions")
                    AiPermissionMode.AUTO -> append(" --mode auto")
                    AiPermissionMode.PLAN -> append(" --mode plan")
                    AiPermissionMode.DEFAULT -> Unit
                }
                append(" --conversation ")
                append(safeId)
            }
            AgentHarness.CLAUDE -> buildString {
                append("claude")
                when (permissionMode) {
                    AiPermissionMode.YOLO -> append(" --dangerously-skip-permissions")
                    AiPermissionMode.AUTO -> append(" --permission-mode auto")
                    AiPermissionMode.PLAN -> append(" --permission-mode plan")
                    AiPermissionMode.DEFAULT -> Unit
                }
                append(" --resume ")
                append(safeId)
            }
            AgentHarness.CODEX -> buildString {
                append("codex resume ")
                append(safeId)
                when (permissionMode) {
                    AiPermissionMode.YOLO -> append(" --dangerously-bypass-approvals-and-sandbox")
                    AiPermissionMode.AUTO -> append(" --full-auto")
                    AiPermissionMode.PLAN, AiPermissionMode.DEFAULT -> Unit
                }
            }
            AgentHarness.CURSOR -> buildString {
                append("cursor-agent")
                when (permissionMode) {
                    AiPermissionMode.YOLO -> append(" --yolo")
                    AiPermissionMode.AUTO -> append(" --auto-review")
                    AiPermissionMode.PLAN -> append(" --plan")
                    AiPermissionMode.DEFAULT -> Unit
                }
                append(" --resume ")
                append(safeId)
            }
            AgentHarness.GENERIC -> ""
        }
    }

    fun builtinCatalog(harness: AgentHarness): List<HarnessSlashSpec> = when (harness) {
        AgentHarness.AGY -> listOf(
            HarnessSlashSpec("/usage", "额度与积分", "查看 5 小时 / 周剩余额度与 G1 积分", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/context", "上下文占用", "查看 Token 占比、模型与会话信息", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/model", "切换模型", "打开 Agy 实时模型列表与推理强度", "原生面板", CommandExecutionMode.NATIVE_PANEL),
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
            HarnessSlashSpec("/resume", "恢复会话", "从 Claude 历史记录一键恢复", "原生面板", CommandExecutionMode.NATIVE_PANEL),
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
            HarnessSlashSpec("/fast", "Fast 模式", "静默开关 Codex Fast 极速模式", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/diff", "查看 Git 变更", "原生彩色 Diff 面板查看改动", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/resume", "历史会话", "从 Codex 历史记录一键恢复", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/approvals", "审批模式", "切换命令审批与沙箱策略", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/config", "Codex 配置", "查看脱敏后的 config.toml", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/compact", "压缩上下文", "静默压缩对话释放窗口", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/new", "新建会话", "开启全新对话，可选附带会话名称", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/clear", "清屏并新建", "清空终端视图并开启新对话", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/review", "代码审查", "执行自动化 Code Review", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
        )

        AgentHarness.CURSOR -> listOf(
            HarnessSlashSpec("/status", "状态与上下文", "查看当前会话上下文状态", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/model", "切换模型", "查看并切换 Cursor 可用模型", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/diff", "查看 Git 变更", "原生彩色 Diff 面板查看改动", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/resume", "历史会话", "从 Cursor 历史对话一键恢复", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/permissions", "权限模式", "切换默认 / Auto-Review / Plan / YOLO", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/config", "Cursor 配置", "查看脱敏后的 cli-config.json", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/mcp", "MCP 服务器", "查看 cursor-agent MCP 服务列表", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/plugins", "已装插件", "查看 cursor-agent 已安装插件", "原生面板", CommandExecutionMode.NATIVE_PANEL),
            HarnessSlashSpec("/compact", "压缩上下文", "静默压缩当前对话上下文", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/new", "新建会话", "开启全新 Cursor 对话", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/clear", "清空对话", "重置当前会话上下文（映射到 /new）", "会话控制", CommandExecutionMode.SILENT_CONTROL),
            HarnessSlashSpec("/plan", "规划模式", "以规划分析启动当前任务", "AI 技能", CommandExecutionMode.PROMPT_TEMPLATE),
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
