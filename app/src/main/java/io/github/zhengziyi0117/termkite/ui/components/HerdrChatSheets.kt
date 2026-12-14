package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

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

fun slashCommandsForAgent(agentKind: String): List<SlashCommandSpec> {
    val kind = agentKind.lowercase()
    return when {
        kind.contains("agy") || kind.contains("antigravity") -> listOf(
            SlashCommandSpec("/compact", "压缩上下文", "总结当前会话以释放上下文窗口", "上下文", immediate = true),
            SlashCommandSpec("/plan", "规划模式", "复杂任务先制定分步计划再执行", "协作", immediate = false),
            SlashCommandSpec("/boost", "深度思考", "开启多视角深度分析与严格验证", "协作", immediate = false),
            SlashCommandSpec("/goal", "目标模式", "持续推进直到目标完全达成", "协作", immediate = false),
            SlashCommandSpec("/grill-me", "方案对齐", "通过问答澄清关键设计决策", "协作", immediate = false),
            SlashCommandSpec("/teamwork", "多 Agent 团队", "启用多智能体协同处理大型任务", "协作", immediate = false),
            SlashCommandSpec("/learn", "持久化经验", "记住当前纠正或复杂配置偏好", "偏好", immediate = false),
            SlashCommandSpec("/schedule", "定时任务", "设置周期任务或一次性提醒", "工具", immediate = false),
            SlashCommandSpec("/browser", "浏览器模式", "网页检索与页面交互", "工具", immediate = false),
            SlashCommandSpec("/model", "切换模型", "打开模型选择或指定模型名", "模型", immediate = true),
            SlashCommandSpec("/clear", "清空对话", "清空当前会话上下文重新开始", "上下文", immediate = true),
        )

        kind.contains("claude") -> listOf(
            SlashCommandSpec("/compact", "压缩上下文", "自动摘要历史消息，节省 Token", "上下文", immediate = true),
            SlashCommandSpec("/clear", "清空上下文", "清除当前会话历史并重置窗口", "上下文", immediate = true),
            SlashCommandSpec("/context", "上下文占比", "查看当前上下文各部分占用详情", "上下文", immediate = true),
            SlashCommandSpec("/model", "切换模型", "切换 Opus / Sonnet / Haiku", "模型", immediate = true),
            SlashCommandSpec("/cost", "费用统计", "查看本次会话 Token 与费用", "统计", immediate = true),
            SlashCommandSpec("/review", "代码审查", "审查当前改动或 Pull Request", "开发", immediate = false),
            SlashCommandSpec("/diff", "查看改动", "查看当前工作区代码变更", "开发", immediate = true),
            SlashCommandSpec("/init", "初始化 CLAUDE.md", "扫描仓库并生成项目说明", "开发", immediate = true),
            SlashCommandSpec("/memory", "记忆管理", "查看或编辑项目记忆文件", "上下文", immediate = true),
            SlashCommandSpec("/permissions", "权限策略", "查看和调整工具审批规则", "系统", immediate = true),
            SlashCommandSpec("/resume", "恢复会话", "切换到历史对话记录", "上下文", immediate = true),
            SlashCommandSpec("/status", "会话状态", "查看版本、模型和连接状态", "系统", immediate = true),
        )

        kind.contains("codex") -> listOf(
            SlashCommandSpec("/model", "切换模型", "切换当前 Codex 模型与推理强度", "模型", immediate = true),
            SlashCommandSpec("/compact", "压缩上下文", "压缩对话历史释放窗口", "上下文", immediate = true),
            SlashCommandSpec("/new", "新建会话", "开启全新对话上下文", "上下文", immediate = true),
            SlashCommandSpec("/status", "会话状态", "显示模型、目录和 Token 使用", "系统", immediate = true),
            SlashCommandSpec("/diff", "Git Diff", "查看当前工作区所有改动", "开发", immediate = true),
            SlashCommandSpec("/review", "代码审查", "对改动执行自动化 Review", "开发", immediate = false),
            SlashCommandSpec("/approvals", "审批模式", "切换命令执行审批策略", "系统", immediate = true),
            SlashCommandSpec("/init", "初始化 AGENTS.md", "生成项目级 Agent 指南", "开发", immediate = true),
            SlashCommandSpec("/mention", "引用文件", "附加文件到当前对话上下文", "上下文", immediate = false),
        )

        else -> listOf(
            SlashCommandSpec("/model", "切换模型", "选择或切换当前对话模型", "模型", immediate = true),
            SlashCommandSpec("/compact", "压缩上下文", "压缩历史上下文", "上下文", immediate = true),
            SlashCommandSpec("/clear", "清空上下文", "清空当前对话重新开始", "上下文", immediate = true),
            SlashCommandSpec("/new", "新建对话", "开启新的会话上下文", "上下文", immediate = true),
            SlashCommandSpec("/status", "状态信息", "查看当前助手状态", "系统", immediate = true),
            SlashCommandSpec("/diff", "查看改动", "查看工作区 Diff", "开发", immediate = true),
            SlashCommandSpec("/help", "命令帮助", "查看当前助手支持的所有命令", "系统", immediate = true),
        )
    }
}

fun modelOptionsForAgent(
    agentKind: String,
    activeModel: String,
    discoveredModels: List<String>,
): List<ModelOption> {
    val kind = agentKind.lowercase()
    val presets = when {
        kind.contains("agy") || kind.contains("antigravity") -> listOf(
            ModelOption("gemini-4-neon-high", "Gemini 4 Neon High", "旗舰深度推理 · 1M 上下文"),
            ModelOption("gemini-4-neon-medium", "Gemini 4 Neon Medium", "均衡速度与质量 · 1M 上下文"),
            ModelOption("gemini-3.1-pro", "Gemini 3.1 Pro", "长上下文代码与架构分析"),
            ModelOption("claude-opus-4-6", "Claude Opus 4.6", "高难重构与复杂架构"),
            ModelOption("claude-sonnet-4-6", "Claude Sonnet 4.6", "高效日常编码"),
        )

        kind.contains("claude") -> listOf(
            ModelOption("opus", "Claude Opus 4.6", "最强深度推理与架构设计", "opus"),
            ModelOption("sonnet", "Claude Sonnet 4.6", "高性价比主力编码模型", "sonnet"),
            ModelOption("sonnet[1m]", "Claude Sonnet (1M)", "百万级超长上下文窗口", "sonnet[1m]"),
            ModelOption("opus[1m]", "Claude Opus (1M)", "旗舰推理 + 1M 上下文", "opus[1m]"),
            ModelOption("haiku", "Claude Haiku 4.5", "极速响应 · 轻量问答", "haiku"),
        )

        kind.contains("codex") -> listOf(
            ModelOption("gpt-6.2-sol", "GPT-6.2 Sol", "主力推理编码模型"),
            ModelOption("gpt-5.4", "GPT-5.4", "通用旗舰推理"),
            ModelOption("gpt-5.3-codex", "GPT-5.3 Codex", "专注软件工程与重构"),
            ModelOption("o3", "OpenAI o3", "深度分析与疑难排查"),
        )

        else -> listOf(
            ModelOption("claude-sonnet-4-6", "Claude Sonnet 4.6", "主力编码模型"),
            ModelOption("claude-opus-4-6", "Claude Opus 4.6", "深度推理模型"),
            ModelOption("gemini-4-neon-high", "Gemini 4 Neon High", "长上下文推理"),
            ModelOption("gpt-5.4", "GPT-5.4", "通用编码推理"),
        )
    }

    val seen = LinkedHashSet<String>()
    val result = mutableListOf<ModelOption>()

    // Always put active model & remote-discovered models first so user's custom configs shine.
    val prioritized = buildList {
        if (activeModel.isNotBlank()) add(activeModel)
        addAll(discoveredModels)
    }
    for (m in prioritized) {
        val norm = m.trim()
        if (norm.isBlank() || !seen.add(norm.lowercase())) continue
        val matched = presets.find {
            it.id.equals(norm, ignoreCase = true) || it.commandValue.equals(norm, ignoreCase = true)
        }
        result += matched ?: ModelOption(norm, norm, "当前主机已配置模型", norm)
    }
    for (p in presets) {
        if (seen.add(p.id.lowercase())) {
            result += p
        }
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

            // Context Window Meter Card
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

            // Metadata rows
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainerLow,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ContextMetaRow("当前模型", contextInfo.model.ifBlank { "默认模型" })
                    ContextMetaRow("对话消息数", "${contextInfo.turnCount} 条")
                    if (contextInfo.permissionMode.isNotBlank()) {
                        ContextMetaRow("审批策略", contextInfo.permissionMode)
                    }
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

            // Quick Context Actions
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
    discoveredModels: List<String>,
    onDismiss: () -> Unit,
    onSelectModelCommand: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val options = remember(agentName, activeModel, discoveredModels) {
        modelOptionsForAgent(agentName, activeModel, discoveredModels)
    }
    var customModel by remember { mutableStateOf("") }
    var reasoningEffort by remember { mutableStateOf("") }
    val isCodex = agentName.equals("Codex", ignoreCase = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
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
                        .background(cs.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = cs.onTertiaryContainer,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("选择模型 · $agentName", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (activeModel.isNotBlank()) "当前使用：$activeModel" else "点击直接发送 /model 切换",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                OutlinedButton(
                    onClick = {
                        onDismiss()
                        onSelectModelCommand("/model")
                    },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text("/model 菜单", fontSize = 12.sp)
                }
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

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                options.forEach { opt ->
                    val isSelected = activeModel.equals(opt.id, ignoreCase = true) ||
                        activeModel.equals(opt.commandValue, ignoreCase = true)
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
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = opt.label,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = opt.hint,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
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
                    placeholder = { Text("自定义模型名称，如 claude-opus-4-6") },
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
    onDismiss: () -> Unit,
    onSelectCommand: (SlashCommandSpec) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val allCommands = remember(agentName) { slashCommandsForAgent(agentName) }
    var query by remember { mutableStateOf("") }
    val filtered = remember(allCommands, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) allCommands else allCommands.filter {
            it.command.lowercase().contains(q) ||
                it.title.lowercase().contains(q) ||
                it.description.lowercase().contains(q)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = cs.primary)
                Column {
                    Text("斜杠命令 · $agentName", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "已根据当前助手自动适配常用命令（⚡立即执行 / ✎填入补充）",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索命令，如 /compact /model /plan…") },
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
                                color = cs.primaryContainer,
                            ) {
                                Text(
                                    text = spec.command,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.5.sp,
                                    color = cs.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(spec.title, style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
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
