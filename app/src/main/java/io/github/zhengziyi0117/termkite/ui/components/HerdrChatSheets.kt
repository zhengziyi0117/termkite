package io.github.zhengziyi0117.termkite.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredCommandDto
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredModelDto
import io.github.zhengziyi0117.termkite.nativecore.InteractivePromptDto
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import kotlinx.coroutines.launch

data class SlashCommandSpec(
    val command: String,
    val title: String,
    val description: String,
    val category: String,
    val immediate: Boolean = true,
)

data class ModelOption(
    val id: String,
    val label: String,
    val hint: String,
    val commandValue: String = id,
)

fun buildAgentLaunchCommand(
    agent: String,
    permissionMode: AiPermissionMode,
    model: String,
    continueLast: Boolean,
    customCmd: String,
): String {
    val m = model.trim()
    return when (agent) {
        "custom" -> customCmd.trim()
        "agy" -> buildString {
            append("agy")
            if (permissionMode == AiPermissionMode.YOLO) append(" --dangerously-skip-permissions")
            if (continueLast) append(" --continue")
            if (m.isNotEmpty()) append(" --model $m")
        }
        "claude" -> buildString {
            append("claude")
            when (permissionMode) {
                AiPermissionMode.YOLO -> append(" --dangerously-skip-permissions")
                AiPermissionMode.AUTO -> append(" --permission-mode auto")
                AiPermissionMode.PLAN -> append(" --permission-mode plan")
                AiPermissionMode.DEFAULT -> Unit
            }
            if (continueLast) append(" --continue")
            if (m.isNotEmpty()) append(" --model $m")
        }
        "codex" -> buildString {
            append("codex")
            if (continueLast) append(" resume --last")
            when (permissionMode) {
                AiPermissionMode.YOLO -> append(" --dangerously-bypass-approvals-and-sandbox")
                AiPermissionMode.AUTO -> append(" --full-auto")
                AiPermissionMode.PLAN -> append(" -s read-only")
                AiPermissionMode.DEFAULT -> Unit
            }
            if (m.isNotEmpty()) append(" -m $m")
        }
        else -> buildString {
            append(agent)
            if (m.isNotEmpty()) append(" --model $m")
        }
    }
}

fun permissionModeDisplay(rawMode: String): Triple<String, String, Color> = when (rawMode.lowercase()) {
    "yolo", "bypass", "bypasspermissions", "never" ->
        Triple("⚡ 全放开", "权限全放开 (YOLO) · 自动放行工具与命令执行", SemanticColors.Amber)
    "auto", "full-auto" ->
        Triple("🤖 自动审批", "自动批准常规编辑与安全命令", SemanticColors.Emerald)
    "plan" ->
        Triple("📋 规划模式", "仅规划不改代码，确认后再执行", SemanticColors.Indigo)
    "accept_edits", "acceptedits" ->
        Triple("✎ 自动改文件", "自动批准文件修改，终端命令仍需确认", SemanticColors.Violet)
    else ->
        Triple("🔒 标准审批", "按 CLI 默认权限规则逐步确认", Color(0xFF94A3B8))
}

fun slashCommandsForAgent(agentKind: String): List<SlashCommandSpec> {
    val kind = agentKind.lowercase()
    return when {
        kind.contains("agy") || kind.contains("antigravity") -> listOf(
            SlashCommandSpec("/compact", "压缩上下文", "总结当前会话以释放上下文窗口", "内置", immediate = true),
            SlashCommandSpec("/plan", "规划模式", "复杂任务先制定分步计划再执行", "内置", immediate = false),
            SlashCommandSpec("/boost", "深度思考", "开启多视角深度分析与严格验证", "内置", immediate = false),
            SlashCommandSpec("/goal", "目标模式", "持续推进直到目标完全达成", "内置", immediate = false),
            SlashCommandSpec("/grill-me", "方案对齐", "通过问答澄清关键设计决策", "内置", immediate = false),
            SlashCommandSpec("/teamwork", "多 Agent 团队", "启用多智能体协同处理大型任务", "内置", immediate = false),
            SlashCommandSpec("/learn", "持久化经验", "记住当前纠正或复杂配置偏好", "内置", immediate = false),
            SlashCommandSpec("/schedule", "定时任务", "设置周期任务或一次性提醒", "内置", immediate = false),
            SlashCommandSpec("/browser", "浏览器模式", "网页检索与页面交互", "内置", immediate = false),
            SlashCommandSpec("/model", "切换模型", "打开模型选择或指定模型名", "内置", immediate = true),
            SlashCommandSpec("/clear", "清空对话", "清空当前会话上下文重新开始", "内置", immediate = true),
        )

        kind.contains("claude") -> listOf(
            SlashCommandSpec("/compact", "压缩上下文", "自动摘要历史消息，节省 Token", "内置", immediate = true),
            SlashCommandSpec("/clear", "清空上下文", "清除当前会话历史并重置窗口", "内置", immediate = true),
            SlashCommandSpec("/context", "上下文占比", "查看当前上下文各部分占用详情", "内置", immediate = true),
            SlashCommandSpec("/model", "切换模型", "切换 Opus / Sonnet / Haiku", "内置", immediate = true),
            SlashCommandSpec("/permissions", "权限策略", "查看和调整工具审批规则", "内置", immediate = true),
            SlashCommandSpec("/cost", "费用统计", "查看本次会话 Token 与费用", "内置", immediate = true),
            SlashCommandSpec("/review", "代码审查", "审查当前改动或 Pull Request", "内置", immediate = false),
            SlashCommandSpec("/diff", "查看改动", "查看当前工作区代码变更", "内置", immediate = true),
            SlashCommandSpec("/init", "初始化 CLAUDE.md", "扫描仓库并生成项目说明", "内置", immediate = true),
            SlashCommandSpec("/memory", "记忆管理", "查看或编辑项目记忆文件", "内置", immediate = true),
            SlashCommandSpec("/resume", "恢复会话", "切换到历史对话记录", "内置", immediate = true),
            SlashCommandSpec("/status", "会话状态", "查看版本、模型和连接状态", "内置", immediate = true),
        )

        kind.contains("codex") -> listOf(
            SlashCommandSpec("/model", "切换模型", "切换当前 Codex 模型与推理强度", "内置", immediate = true),
            SlashCommandSpec("/approvals", "审批模式", "切换命令执行审批策略", "内置", immediate = true),
            SlashCommandSpec("/compact", "压缩上下文", "压缩对话历史释放窗口", "内置", immediate = true),
            SlashCommandSpec("/new", "新建会话", "开启全新对话上下文", "内置", immediate = true),
            SlashCommandSpec("/status", "会话状态", "显示模型、目录和 Token 使用", "内置", immediate = true),
            SlashCommandSpec("/diff", "Git Diff", "查看当前工作区所有改动", "内置", immediate = true),
            SlashCommandSpec("/review", "代码审查", "对改动执行自动化 Review", "内置", immediate = false),
            SlashCommandSpec("/init", "初始化 AGENTS.md", "生成项目级 Agent 指南", "内置", immediate = true),
            SlashCommandSpec("/mention", "引用文件", "附加文件到当前对话上下文", "内置", immediate = false),
        )

        else -> listOf(
            SlashCommandSpec("/model", "切换模型", "选择或切换当前对话模型", "内置", immediate = true),
            SlashCommandSpec("/compact", "压缩上下文", "压缩历史上下文", "内置", immediate = true),
            SlashCommandSpec("/clear", "清空上下文", "清空当前对话重新开始", "内置", immediate = true),
            SlashCommandSpec("/new", "新建对话", "开启新的会话上下文", "内置", immediate = true),
            SlashCommandSpec("/status", "状态信息", "查看当前助手状态", "内置", immediate = true),
            SlashCommandSpec("/diff", "查看改动", "查看工作区 Diff", "内置", immediate = true),
            SlashCommandSpec("/help", "命令帮助", "查看当前助手支持的所有命令", "内置", immediate = true),
        )
    }
}

fun mergeSlashCommands(
    agentKind: String,
    discovered: List<DiscoveredCommandDto>,
): List<SlashCommandSpec> {
    val seen = LinkedHashSet<String>()
    val result = mutableListOf<SlashCommandSpec>()

    // 1. Project & user custom commands/skills first (true remote-native discovery!)
    for (d in discovered) {
        if (d.command.isBlank() || !seen.add(d.command.lowercase())) continue
        val cat = when (d.source) {
            "project_command" -> "项目命令"
            "project_skill" -> "项目 Skill"
            "user_command" -> "用户命令"
            "user_skill" -> "用户 Skill"
            "builtin_skill" -> "远端 Skill"
            else -> "远端发现"
        }
        result += SlashCommandSpec(
            command = d.command,
            title = d.title.ifBlank { d.command.removePrefix("/") },
            description = d.description,
            category = cat,
            immediate = d.immediate,
        )
    }

    // 2. Built-in CLI slash commands
    for (b in slashCommandsForAgent(agentKind)) {
        if (seen.add(b.command.lowercase())) {
            result += b
        }
    }
    return result
}

fun modelOptionsForAgent(
    agentKind: String,
    activeModel: String,
    discoveredLive: List<DiscoveredModelDto>,
    transcriptModels: List<String>,
): List<ModelOption> {
    val seen = LinkedHashSet<String>()
    val result = mutableListOf<ModelOption>()

    fun sourceHint(src: String): String = when (src) {
        "agy_cli" -> "本机 agy models 实时拉取"
        "codex_catalog" -> "本机 Codex 模型目录"
        "claude_settings" -> "本机 ~/.claude/settings.json"
        "proxy_api" -> "远端 API /v1/models 实时拉取"
        else -> "远端已发现模型"
    }

    // 1. Real live remote models FIRST (zero hardcoding when remote responds!)
    for (m in discoveredLive) {
        if (m.id.isBlank() || !seen.add(m.id.lowercase())) continue
        result += ModelOption(
            id = m.id,
            label = m.label.ifBlank { m.id },
            hint = sourceHint(m.source),
            commandValue = m.id,
        )
    }

    // 2. Active model & models seen in transcript
    for (m in buildList {
        if (activeModel.isNotBlank()) add(activeModel)
        addAll(transcriptModels)
    }) {
        val norm = m.trim()
        if (norm.isBlank() || !seen.add(norm.lowercase())) continue
        result.add(0, ModelOption(norm, norm, "当前会话活跃模型", norm))
    }

    // 3. Fallback presets ONLY if remote discovery returned nothing
    if (result.isEmpty()) {
        val kind = agentKind.lowercase()
        val fallbacks = when {
            kind.contains("agy") -> listOf(
                ModelOption("gemini-4-neon-high", "Gemini 4 Neon (High)", "默认预设"),
                ModelOption("claude-opus-5-5-high", "Claude Opus 5.5 (High)", "默认预设"),
                ModelOption("claude-sonnet-5-5-high", "Claude Sonnet 5.5 (High)", "默认预设"),
            )
            kind.contains("claude") -> listOf(
                ModelOption("opus", "Claude Opus", "默认预设", "opus"),
                ModelOption("sonnet", "Claude Sonnet", "默认预设", "sonnet"),
                ModelOption("haiku", "Claude Haiku", "默认预设", "haiku"),
            )
            kind.contains("codex") -> listOf(
                ModelOption("gpt-6.2-sol", "GPT-6.2 Sol", "默认预设"),
                ModelOption("gpt-5.4", "GPT-5.4", "默认预设"),
            )
            else -> listOf(
                ModelOption("sonnet", "Sonnet", "默认预设"),
                ModelOption("opus", "Opus", "默认预设"),
            )
        }
        result.addAll(fallbacks)
    }
    return result
}

fun formatTokenCount(tokens: Long): String = when {
    tokens <= 0L -> "0"
    tokens >= 1_000_000L -> String.format("%.2fM", tokens / 1_000_000.0)
    tokens >= 1_000L -> String.format("%.1fk", tokens / 1_000.0)
    else -> tokens.toString()
}

fun formatByteSize(bytes: Long): String = when {
    bytes < 1024L -> "${bytes}B"
    bytes < 1024L * 1024L -> String.format("%.1fKB", bytes / 1024.0)
    else -> String.format("%.1fMB", bytes / (1024.0 * 1024.0))
}

@Composable
fun NativeInteractiveMenuCard(
    prompt: InteractivePromptDto,
    onSelectOption: (targetIndex: Int) -> Unit,
    onCancelEsc: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.2.dp, cs.primary.copy(alpha = 0.65f)),
        tonalElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = prompt.title.ifBlank { "远端交互式选择" },
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                TextButton(
                    onClick = onCancelEsc,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(2.dp))
                    Text("Esc", fontSize = 12.sp)
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                prompt.options.take(10).forEach { opt ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (opt.selected) cs.primaryContainer else cs.surfaceContainerHigh,
                        border = if (opt.selected) BorderStroke(1.dp, cs.primary) else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectOption(opt.index) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (opt.numberKey.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (opt.selected) cs.primary else cs.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = opt.numberKey,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (opt.selected) cs.onPrimary else cs.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                            }
                            Text(
                                text = opt.label,
                                style = MaterialTheme.typography.bodyMedium,
                                color = if (opt.selected) cs.onPrimaryContainer else cs.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (opt.selected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
            }

            if (prompt.hint.isNotBlank()) {
                Text(
                    text = prompt.hint,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModeControlSheet(
    agentName: String,
    currentPermissionMode: String,
    onDismiss: () -> Unit,
    onSendKeys: (List<String>) -> Unit,
    onSendCommand: (String) -> Unit,
    onStartNewYoloSession: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val (badge, desc, accent) = permissionModeDisplay(currentPermissionMode)
    val lower = agentName.lowercase()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Security,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("权限与运行模式 · $agentName", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "$badge · $desc",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            when {
                lower.contains("claude") -> {
                    Button(
                        onClick = {
                            onDismiss()
                            onSendKeys(listOf("shift+tab"))
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("切换模式 (Shift+Tab：常规 / 自动编辑 / Plan / 全放开)")
                    }
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onSendCommand("/permissions")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("打开 /permissions 权限菜单")
                    }
                }

                lower.contains("codex") -> {
                    Button(
                        onClick = {
                            onDismiss()
                            onSendCommand("/approvals")
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("打开 /approvals 切换审批与沙箱模式")
                    }
                }

                lower.contains("agy") -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilledTonalButton(
                            onClick = {
                                onDismiss()
                                onSendCommand("/plan")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text("📋 /plan") }
                        FilledTonalButton(
                            onClick = {
                                onDismiss()
                                onSendCommand("/boost")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text("⚡ /boost") }
                        FilledTonalButton(
                            onClick = {
                                onDismiss()
                                onSendCommand("/goal")
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f),
                        ) { Text("🎯 /goal") }
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainer,
                border = BorderStroke(1.dp, SemanticColors.Amber.copy(alpha = 0.5f)),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("想直接以「权限全放开」启动新会话？", style = MaterialTheme.typography.labelLarge)
                        Text(
                            "自动附带 --dangerously-skip-permissions / --dangerously-bypass-approvals-and-sandbox",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            onDismiss()
                            onStartNewYoloSession()
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(3.dp))
                        Text("YOLO 新开", fontSize = 12.sp)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatContextSheet(
    agentName: String,
    source: String,
    contextInfo: ChatContextInfoDto,
    onDismiss: () -> Unit,
    onRunSlashCommand: (String) -> Unit,
    onOpenRemoteFilePicker: () -> Unit,
    onOpenModelPicker: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val pct = contextInfo.contextPercent.coerceIn(-1, 100)
    val meterColor = when {
        pct >= 85 -> cs.error
        pct >= 60 -> SemanticColors.Amber
        else -> SemanticColors.Emerald
    }
    val resetCommand = if (agentName.equals("Codex", ignoreCase = true)) "/new" else "/clear"
    val (permBadge, _, _) = permissionModeDisplay(contextInfo.permissionMode)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.Memory,
                        contentDescription = null,
                        tint = cs.onPrimaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("会话上下文", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "$agentName · 数据源 $source",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onOpenModelPicker()
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("切换模型", fontSize = 12.sp)
                }
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cs.surfaceContainer,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("上下文窗口占用", style = MaterialTheme.typography.labelLarge)
                        Text(
                            text = if (pct >= 0) "$pct%" else "待采集",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = if (pct >= 0) meterColor else cs.onSurfaceVariant,
                        )
                    }
                    LinearProgressIndicator(
                        progress = { if (pct >= 0) pct / 100f else 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = meterColor,
                        trackColor = cs.surfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        ContextStatChip(
                            label = "上下文 Token",
                            value = if (contextInfo.contextTokens > 0) formatTokenCount(contextInfo.contextTokens) else "—",
                            modifier = Modifier.weight(1f),
                        )
                        ContextStatChip(
                            label = "窗口上限",
                            value = if (contextInfo.contextWindow > 0) formatTokenCount(contextInfo.contextWindow) else "—",
                            modifier = Modifier.weight(1f),
                        )
                        ContextStatChip(
                            label = "累计输出",
                            value = if (contextInfo.outputTokens > 0) formatTokenCount(contextInfo.outputTokens) else "—",
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainerLow,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContextMetaRow("当前模型", contextInfo.model.ifBlank { "默认模型" })
                    ContextMetaRow("权限模式", permBadge)
                    ContextMetaRow("对话消息数", "${contextInfo.turnCount} 条")
                    if (contextInfo.cwd.isNotBlank()) {
                        ContextMetaRow("工作目录", contextInfo.cwd, monospace = true)
                    }
                    if (contextInfo.sessionId.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "会话 ID",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.width(84.dp),
                            )
                            Text(
                                text = contextInfo.sessionId,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            IconButton(
                                onClick = { clipboard.setText(AnnotatedString(contextInfo.sessionId)) },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy", modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            Text("上下文管理操作", style = MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        onDismiss()
                        onRunSlashCommand("/compact")
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Compress, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("压缩 /compact", fontSize = 12.5.sp)
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onRunSlashCommand(resetCommand)
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.DeleteSweep, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("重置 $resetCommand", fontSize = 12.5.sp)
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onOpenRemoteFilePicker()
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("引用项目文件 @", fontSize = 12.5.sp)
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onRunSlashCommand("/status")
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("状态 /status", fontSize = 12.5.sp)
                }
            }
        }
    }
}

@Composable
private fun ContextStatChip(label: String, value: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                color = cs.onSurface,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ContextMetaRow(label: String, value: String, monospace: Boolean = false) {
    val cs = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = cs.onSurfaceVariant,
            modifier = Modifier.width(84.dp),
        )
        Text(
            text = value,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            fontSize = if (monospace) 11.5.sp else 13.sp,
            color = cs.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPickerSheet(
    agentName: String,
    activeModel: String,
    discoveredLive: List<DiscoveredModelDto>,
    transcriptModels: List<String>,
    loadingCapabilities: Boolean,
    onRefreshCapabilities: () -> Unit,
    onDismiss: () -> Unit,
    onSelectModelCommand: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val options = remember(agentName, activeModel, discoveredLive, transcriptModels) {
        modelOptionsForAgent(agentName, activeModel, discoveredLive, transcriptModels)
    }
    var customModel by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var reasoningEffort by remember { mutableStateOf("") }
    val isCodex = agentName.equals("Codex", ignoreCase = true)

    val filtered = remember(options, search) {
        val q = search.trim().lowercase()
        if (q.isEmpty()) options else options.filter {
            it.id.lowercase().contains(q) || it.label.lowercase().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.8f)
                .padding(horizontal = 18.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(cs.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = cs.onTertiaryContainer,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("选择模型 · $agentName", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (discoveredLive.isNotEmpty()) {
                            "已从远端实时发现 ${discoveredLive.size} 个可用模型"
                        } else if (activeModel.isNotBlank()) {
                            "当前：$activeModel"
                        } else {
                            "点击直接切换模型"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRefreshCapabilities, enabled = !loadingCapabilities) {
                    if (loadingCapabilities) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh models")
                    }
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onSelectModelCommand("/model")
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("原生 /model", fontSize = 11.5.sp)
                }
            }

            if (options.size > 6) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("搜索远端模型…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (isCodex) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("推理强度:", style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
                    listOf("" to "默认", "low" to "Low", "medium" to "Medium", "high" to "High", "xhigh" to "xHigh")
                        .forEach { (valKey, label) ->
                            FilterChip(
                                selected = reasoningEffort == valKey,
                                onClick = { reasoningEffort = valKey },
                                label = { Text(label, fontSize = 12.sp) },
                            )
                        }
                }
            }

            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                items(filtered, key = { it.id }) { opt ->
                    val isSelected = activeModel.equals(opt.id, ignoreCase = true) ||
                        activeModel.equals(opt.commandValue, ignoreCase = true) ||
                        activeModel.equals(opt.label, ignoreCase = true)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (isSelected) cs.primaryContainer.copy(alpha = 0.55f) else cs.surfaceContainer,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) cs.primary else cs.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val cmd = if (isCodex && reasoningEffort.isNotBlank()) {
                                    "/model ${opt.commandValue} $reasoningEffort"
                                } else {
                                    "/model ${opt.commandValue}"
                                }
                                onDismiss()
                                onSelectModelCommand(cmd)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${opt.id} · ${opt.hint}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (isSelected) {
                                Icon(
                                    Icons.Rounded.Check,
                                    contentDescription = "Active",
                                    tint = cs.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = customModel,
                    onValueChange = { customModel = it },
                    placeholder = { Text("自定义模型 ID…") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = customModel.isNotBlank(),
                    onClick = {
                        val target = customModel.trim()
                        onDismiss()
                        onSelectModelCommand("/model $target")
                    },
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text("应用")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlashCommandSheet(
    agentName: String,
    commands: List<SlashCommandSpec>,
    loadingCapabilities: Boolean,
    onRefreshCapabilities: () -> Unit,
    onDismiss: () -> Unit,
    onSelectCommand: (SlashCommandSpec) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val filtered = remember(commands, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) commands else commands.filter {
            it.command.lowercase().contains(q) ||
                it.title.lowercase().contains(q) ||
                it.description.lowercase().contains(q) ||
                it.category.lowercase().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = cs.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("斜杠命令 & Skills · $agentName", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "已合并远端项目自定义命令、Skills 与 CLI 原生命令（共 ${commands.size} 项）",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onRefreshCapabilities, enabled = !loadingCapabilities) {
                    if (loadingCapabilities) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh commands")
                    }
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索命令或远端 Skill…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(filtered, key = { it.command }) { spec ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainer,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                onSelectCommand(spec)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (spec.category == "内置") cs.primaryContainer else cs.tertiaryContainer,
                            ) {
                                Text(
                                    text = spec.command,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = if (spec.category == "内置") cs.onPrimaryContainer else cs.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(spec.title, style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
                                    Text(
                                        text = spec.category,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                Text(
                                    spec.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Text(
                                text = if (spec.immediate) "⚡发送" else "✎填入",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (spec.immediate) SemanticColors.Emerald else cs.primary,
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AttachmentActionSheet(
    onDismiss: () -> Unit,
    onPickImage: () -> Unit,
    onPickLocalFile: () -> Unit,
    onPickRemoteFile: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("添加附件到对话", style = MaterialTheme.typography.titleMedium)
            Text(
                "图片和本地文件会自动通过 SFTP 上传到远端 /tmp/termkite-uploads 并附加路径供 AI 直接读取。",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )

            AttachmentOptionRow(
                icon = Icons.Rounded.PhotoLibrary,
                iconBg = cs.primaryContainer,
                iconTint = cs.onPrimaryContainer,
                title = "上传图片 / 截图",
                subtitle = "从手机相册选择报错截图或设计稿发给 AI 分析",
                onClick = {
                    onDismiss()
                    onPickImage()
                },
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.UploadFile,
                iconBg = cs.secondaryContainer,
                iconTint = cs.onSecondaryContainer,
                title = "上传本地文件",
                subtitle = "上传手机中的日志、文档、PDF 或代码文件",
                onClick = {
                    onDismiss()
                    onPickLocalFile()
                },
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.Code,
                iconBg = cs.tertiaryContainer,
                iconTint = cs.onTertiaryContainer,
                title = "引用远端项目文件 (@path)",
                subtitle = "直接浏览远端项目目录，精确把文件加入上下文",
                onClick = {
                    onDismiss()
                    onPickRemoteFile()
                },
            )
        }
    }
}

@Composable
private fun AttachmentOptionRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteFilePickerSheet(
    sessionId: Long,
    baseCwd: String,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onSelectRemoteFile: (displayRelPath: String, fullPath: String, sizeBytes: Long) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var currentPath by remember(baseCwd) { mutableStateOf(baseCwd.ifBlank { "~" }) }
    var entries by remember { mutableStateOf<List<SftpEntryDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var filter by remember { mutableStateOf("") }

    LaunchedEffect(sessionId, currentPath) {
        loading = true
        errorMsg = null
        sessionManager.sftpListDir(sessionId, currentPath)
            .onSuccess { listing ->
                currentPath = listing.path
                entries = listing.entries
            }
            .onFailure { err ->
                errorMsg = err.message ?: "无法读取远端目录"
            }
        loading = false
    }

    val visibleEntries = remember(entries, filter) {
        val q = filter.trim().lowercase()
        entries.filter {
            !it.name.startsWith(".") && (q.isEmpty() || it.name.lowercase().contains(q))
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = cs.primary)
                Column(modifier = Modifier.weight(1f)) {
                    Text("引用远端项目文件", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = currentPath,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (currentPath != "/" && currentPath.contains('/')) {
                    IconButton(
                        onClick = {
                            val parent = currentPath.trimEnd('/').substringBeforeLast('/', "/")
                            currentPath = parent.ifEmpty { "/" }
                        },
                    ) {
                        Icon(Icons.Rounded.ArrowUpward, contentDescription = "Parent folder")
                    }
                }
            }

            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("过滤文件名…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                errorMsg != null -> {
                    Text(errorMsg.orEmpty(), color = cs.error, style = MaterialTheme.typography.bodySmall)
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(bottom = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(visibleEntries, key = { it.path }) { entry ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = cs.surfaceContainer,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (entry.isDir) {
                                            filter = ""
                                            currentPath = entry.path
                                        } else {
                                            val cleanBase = baseCwd.trimEnd('/')
                                            val rel = if (cleanBase.isNotEmpty() && entry.path.startsWith("$cleanBase/")) {
                                                entry.path.removePrefix("$cleanBase/")
                                            } else {
                                                entry.path
                                            }
                                            onDismiss()
                                            onSelectRemoteFile(rel, entry.path, entry.size)
                                        }
                                    },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isDir) Icons.Rounded.Folder else Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = if (entry.isDir) SemanticColors.Amber else cs.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    if (!entry.isDir) {
                                        Text(
                                            text = formatByteSize(entry.size),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatRemoteFileViewerSheet(
    sessionId: Long,
    fileLink: ParsedFileLink,
    baseCwd: String,
    codeFont: FontFamily,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onAttachToChat: (relPath: String, fullPath: String, sizeBytes: Long) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()

    val isImageExt = remember(fileLink.path) {
        val ext = fileLink.path.substringAfterLast('.', "").lowercase()
        ext in setOf("png", "jpg", "jpeg", "webp", "gif")
    }

    var loading by remember(fileLink.path) { mutableStateOf(true) }
    var errorMsg by remember(fileLink.path) { mutableStateOf<String?>(null) }
    var textContent by remember(fileLink.path) { mutableStateOf("") }
    var fileSize by remember(fileLink.path) { mutableStateOf(0L) }
    var truncated by remember(fileLink.path) { mutableStateOf(false) }
    var isBinary by remember(fileLink.path) { mutableStateOf(false) }
    var previewBitmap by remember(fileLink.path) { mutableStateOf<Bitmap?>(null) }

    var editMode by remember(fileLink.path) { mutableStateOf(false) }
    var editDraft by remember(fileLink.path) { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var statusToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sessionId, fileLink.path) {
        loading = true
        errorMsg = null
        statusToast = null
        if (isImageExt) {
            sessionManager.sftpLoadImagePreview(sessionId, fileLink.path)
                .onSuccess { bmp ->
                    previewBitmap = bmp
                    isBinary = true
                }
                .onFailure { err -> errorMsg = err.message ?: "无法加载远端图片" }
        } else {
            sessionManager.sftpReadText(sessionId, fileLink.path)
                .onSuccess { res ->
                    textContent = res.content
                    editDraft = res.content
                    fileSize = res.size
                    truncated = res.truncated
                    isBinary = res.isBinary
                }
                .onFailure { err -> errorMsg = err.message ?: "无法通过 SFTP 读取文件" }
        }
        loading = false
    }

    val lines = remember(textContent) { textContent.lines() }
    val targetStart = fileLink.startLine
    val targetEnd = fileLink.endLine ?: fileLink.startLine

    LaunchedEffect(lines.size, targetStart, editMode) {
        if (!editMode && targetStart != null && lines.isNotEmpty()) {
            val scrollIdx = (targetStart - 4).coerceIn(0, lines.lastIndex)
            listState.scrollToItem(scrollIdx)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (isImageExt) Icons.Rounded.PhotoLibrary else Icons.Rounded.Description,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = fileLink.fileName,
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (fileLink.lineBadge.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = cs.primaryContainer,
                            ) {
                                Text(
                                    text = fileLink.lineBadge,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = cs.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = fileLink.path + if (fileSize > 0) " · ${formatByteSize(fileSize)}" else "",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Action bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = {
                        val cleanBase = baseCwd.trimEnd('/')
                        val rel = if (cleanBase.isNotEmpty() && fileLink.path.startsWith("$cleanBase/")) {
                            fileLink.path.removePrefix("$cleanBase/")
                        } else {
                            fileLink.path
                        }
                        onAttachToChat(rel, fileLink.path, fileSize)
                        onDismiss()
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("引用到对话 @", fontSize = 12.sp)
                }
                if (!isImageExt && !isBinary && textContent.isNotEmpty()) {
                    OutlinedButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(textContent))
                            statusToast = "已复制文件内容"
                        },
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("复制", fontSize = 12.sp)
                    }
                    if (!truncated) {
                        if (editMode) {
                            Button(
                                enabled = !saving,
                                onClick = {
                                    scope.launch {
                                        saving = true
                                        sessionManager.sftpWriteText(sessionId, fileLink.path, editDraft)
                                            .onSuccess {
                                                textContent = editDraft
                                                editMode = false
                                                statusToast = "已保存回远端主机"
                                            }
                                            .onFailure { err ->
                                                statusToast = "保存失败：${err.message}"
                                            }
                                        saving = false
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (saving) "保存中…" else "保存", fontSize = 12.sp)
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    editDraft = textContent
                                    editMode = true
                                },
                                shape = RoundedCornerShape(10.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("编辑", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            if (statusToast != null) {
                Text(
                    text = statusToast.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = SemanticColors.Emerald,
                )
            }

            // Content body
            when {
                loading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                errorMsg != null -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                previewBitmap != null -> {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = cs.surfaceContainerLowest,
                            border = BorderStroke(1.dp, cs.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = fileLink.fileName,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(8.dp),
                            )
                        }
                    }
                }

                isBinary -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "这是一个二进制文件（${formatByteSize(fileSize)}），请前往「文件」页下载查看。",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                editMode -> {
                    OutlinedTextField(
                        value = editDraft,
                        onValueChange = { editDraft = it },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = codeFont,
                            fontSize = 12.sp,
                            lineHeight = 18.sp,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }

                else -> {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainerLowest,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        SelectionContainer {
                            LazyColumn(
                                state = listState,
                                contentPadding = PaddingValues(vertical = 8.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                itemsIndexed(lines) { idx, lineText ->
                                    val lineNo = idx + 1
                                    val highlighted = targetStart != null && targetEnd != null && lineNo in targetStart..targetEnd
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(
                                                if (highlighted) cs.primaryContainer.copy(alpha = 0.45f) else Color.Transparent,
                                            )
                                            .padding(horizontal = 10.dp, vertical = 1.5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Text(
                                            text = lineNo.toString().padStart(4, ' '),
                                            fontFamily = codeFont,
                                            fontSize = 11.sp,
                                            lineHeight = 17.sp,
                                            color = if (highlighted) cs.primary else cs.onSurfaceVariant.copy(alpha = 0.65f),
                                        )
                                        Text(
                                            text = lineText,
                                            fontFamily = codeFont,
                                            fontSize = 11.5.sp,
                                            lineHeight = 17.sp,
                                            color = cs.onSurface,
                                            modifier = Modifier.weight(1f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
