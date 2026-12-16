package io.github.zhengziyi0117.termkite.ui.components

import android.graphics.Bitmap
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.data.AgentHarness
import io.github.zhengziyi0117.termkite.data.CodexModelChange
import io.github.zhengziyi0117.termkite.data.CodexModelState
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.CommandExecutionMode
import io.github.zhengziyi0117.termkite.data.GroupedModelFamily
import io.github.zhengziyi0117.termkite.data.HarnessCommandAdapter
import io.github.zhengziyi0117.termkite.data.HarnessSlashSpec
import io.github.zhengziyi0117.termkite.data.MessageTelemetryFormatter
import io.github.zhengziyi0117.termkite.data.ModelCatalogGrouper
import io.github.zhengziyi0117.termkite.data.RemoteFileEditorController
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.ApprovalBridgeStatusDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredCommandDto
import io.github.zhengziyi0117.termkite.nativecore.DiscoveredModelDto
import io.github.zhengziyi0117.termkite.nativecore.InteractivePromptDto
import io.github.zhengziyi0117.termkite.nativecore.OrchestratorConfigDto
import io.github.zhengziyi0117.termkite.nativecore.PendingApprovalDto
import io.github.zhengziyi0117.termkite.nativecore.QuotaBucketDto
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import kotlinx.coroutines.launch
import net.engawapg.lib.zoomable.rememberZoomState
import net.engawapg.lib.zoomable.zoomable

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
        "cursor" -> buildString {
            append("cursor-agent")
            when (permissionMode) {
                AiPermissionMode.YOLO -> append(" --yolo")
                AiPermissionMode.AUTO -> append(" --auto-review")
                AiPermissionMode.PLAN -> append(" --plan")
                AiPermissionMode.DEFAULT -> Unit
            }
            if (continueLast) append(" --continue")
            if (m.isNotEmpty()) append(" --model $m")
        }
        else -> buildString {
            append(agent)
            if (m.isNotEmpty()) append(" --model $m")
        }
    }
}

fun permissionModeDisplay(rawMode: String): Triple<String, String, Color> = when (rawMode.lowercase()) {
    "yolo", "bypass", "bypasspermissions", "never" ->
        Triple("YOLO 全放开", "自动放行所有工具与命令", SemanticColors.Coral)
    "auto", "full-auto" ->
        Triple("自动审批", "自动批准常规编辑与安全命令", SemanticColors.Emerald)
    "plan" ->
        Triple("规划模式", "仅规划不改代码", SemanticColors.Indigo)
    "accept_edits", "acceptedits" ->
        Triple("自动改文件", "自动批准文件修改", SemanticColors.Violet)
    else ->
        Triple("标准审批", "执行前逐步确认", Color(0xFF94A3B8))
}

fun mergeSlashCommands(
    agentKind: String,
    discovered: List<DiscoveredCommandDto>,
): List<HarnessSlashSpec> =
    HarnessCommandAdapter.mergeCatalog(AgentHarness.fromAgentKind(agentKind), discovered)

fun modelOptionsForAgent(
    agentKind: String,
    activeModel: String,
    discoveredLive: List<DiscoveredModelDto>,
    transcriptModels: List<String>,
): List<ModelOption> {
    val seenIds = LinkedHashSet<String>()
    val seenLabels = LinkedHashSet<String>()
    val seenCanonical = LinkedHashSet<String>()
    val result = mutableListOf<ModelOption>()

    fun sourceHint(src: String): String = when (src) {
        "agy_cli" -> "agy models"
        "cursor_cli" -> "Cursor CLI"
        "cursor_acp" -> "Cursor 账号"
        "codex_catalog" -> "Codex 目录"
        "claude_settings" -> "Claude 配置"
        "proxy_api" -> "远端 API"
        else -> "远端"
    }

    for (m in discoveredLive) {
        val rawId = m.id.trim()
        val normId = rawId.lowercase()
        if (normId.isBlank() || !seenIds.add(normId)) continue
        val label = m.label.trim().ifBlank { rawId }
        seenLabels.add(label.lowercase())
        ModelCatalogGrouper.canonicalModelKey(rawId).takeIf { it.isNotEmpty() }?.let(seenCanonical::add)
        ModelCatalogGrouper.canonicalModelKey(label).takeIf { it.isNotEmpty() }?.let(seenCanonical::add)
        result += ModelOption(
            id = rawId,
            label = label,
            hint = sourceHint(m.source),
            commandValue = rawId,
        )
    }

    val isAgy = AgentHarness.fromAgentKind(agentKind) == AgentHarness.AGY
    val hasDiscoveredOrchestrator = discoveredLive.any {
        ModelCatalogGrouper.isOrchestratorModel(it.id, it.label)
    }
    val extraCandidates = buildList {
        if (activeModel.isNotBlank()) add(activeModel)
        if (!(isAgy && discoveredLive.isNotEmpty())) {
            addAll(transcriptModels)
        }
    }

    for (m in extraCandidates) {
        val norm = m.trim()
        val lower = norm.lowercase()
        if (norm.isBlank()) continue
        if (ModelCatalogGrouper.isInternalWorkerModel(norm)) continue
        if (hasDiscoveredOrchestrator && ModelCatalogGrouper.isOrchestratorModel(norm, norm)) continue
        val canon = ModelCatalogGrouper.canonicalModelKey(norm)
        if (lower in seenIds || lower in seenLabels || (canon.isNotEmpty() && canon in seenCanonical)) continue
        seenIds.add(lower)
        seenLabels.add(lower)
        if (canon.isNotEmpty()) seenCanonical.add(canon)
        result.add(0, ModelOption(norm, norm, "当前活跃", norm))
    }

    if (result.isEmpty()) {
        val kind = agentKind.lowercase()
        val fallbacks = when {
            kind.contains("agy") -> listOf(
                ModelOption("gemini-4-neon-high", "Gemini 4 Neon (High)", "预设"),
                ModelOption("claude-opus-5-5-high", "Claude Opus 5.5 (High)", "预设"),
                ModelOption("claude-sonnet-5-5-high", "Claude Sonnet 5.5 (High)", "预设"),
            )
            kind.contains("claude") -> listOf(
                ModelOption("opus", "Claude Opus", "预设", "opus"),
                ModelOption("sonnet", "Claude Sonnet", "预设", "sonnet"),
                ModelOption("haiku", "Claude Haiku", "预设", "haiku"),
            )
            kind.contains("codex") -> listOf(
                ModelOption("gpt-6.2-sol", "GPT-6.2 Sol", "预设"),
                ModelOption("gpt-5.4", "GPT-5.4", "预设"),
            )
            kind.contains("cursor") -> listOf(
                ModelOption("auto", "Auto (default)", "预设"),
                ModelOption("composer-2.5", "Composer 2.5", "预设"),
                ModelOption("claude-sonnet-5-thinking-high", "Claude Sonnet 5 1M Thinking", "预设"),
                ModelOption("gpt-5.3-codex-high", "Codex 5.3 High", "预设"),
            )
            else -> listOf(
                ModelOption("sonnet", "Sonnet", "预设"),
                ModelOption("opus", "Opus", "预设"),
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

/**
 * Picks the primary quota bucket relevant to the current active model (e.g. Gemini 5h or Claude 5h)
 * for compact top-bar display.
 */
fun pickHeadlineQuota(quotas: List<QuotaBucketDto>, activeModel: String): QuotaBucketDto? {
    if (quotas.isEmpty()) return null
    val lowerModel = activeModel.lowercase()
    val preferredGroup = when {
        lowerModel.contains("claude") || lowerModel.contains("gpt") -> "claude"
        else -> "gemini"
    }
    return quotas.firstOrNull {
        it.group.lowercase().contains(preferredGroup) && it.window == "5h"
    } ?: quotas.firstOrNull {
        it.group.lowercase().contains(preferredGroup)
    } ?: quotas.firstOrNull()
}

@Composable
fun NativeHookApprovalCard(
    approval: PendingApprovalDto,
    submittingDecision: String?,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
    onPassthrough: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    var detailExpanded by remember(approval.requestId) { mutableStateOf(false) }
    val harnessLabel = when (approval.harness.lowercase()) {
        "claude" -> "Claude Code"
        "codex" -> "Codex"
        "agy" -> "Antigravity"
        "cursor" -> "Cursor"
        else -> approval.harness.ifBlank { "Agent" }
    }
    val busy = submittingDecision != null

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SheetLeadingIconBadge(
                    icon = Icons.Rounded.Security,
                    containerColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "权限审批 · ${approval.toolName.ifBlank { "Tool" }}",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(cs.secondaryContainer)
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        ) {
                            Text(
                                text = harnessLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondaryContainer,
                                maxLines = 1,
                            )
                        }
                    }
                    if (approval.cwd.isNotBlank()) {
                        Text(
                            text = approval.cwd,
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (onPassthrough != null) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Terminal,
                        contentDescription = "交给终端处理",
                        size = 36.dp,
                        iconSize = 18.dp,
                        enabled = !busy,
                        onClick = onPassthrough,
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = approval.summary.ifBlank { approval.toolName },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        color = cs.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (approval.inputDetail.isNotBlank() && approval.inputDetail != approval.summary) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { detailExpanded = !detailExpanded }
                                .padding(vertical = 2.dp, horizontal = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = if (detailExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = if (detailExpanded) "收起参数详情" else "展开参数详情",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.primary,
                            )
                        }
                        if (detailExpanded) {
                            SelectionContainer {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(max = 180.dp)
                                        .verticalScroll(rememberScrollState()),
                                ) {
                                    Text(
                                        text = approval.inputDetail,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        lineHeight = 16.sp,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onDeny,
                    enabled = !busy,
                    shape = CircleShape,
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.error),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (submittingDecision == "deny") "拒绝中…" else "拒绝", maxLines = 1)
                }
                Button(
                    onClick = onAllow,
                    enabled = !busy,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp),
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (submittingDecision == "allow") "发送中…" else "允许执行", maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun HostApprovalBridgeSheet(
    sessionId: Long,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var status by remember(sessionId) { mutableStateOf<ApprovalBridgeStatusDto?>(null) }
    var loading by remember(sessionId) { mutableStateOf(true) }
    var mutatingHarness by remember(sessionId) { mutableStateOf<String?>(null) }
    var errorMessage by remember(sessionId) { mutableStateOf<String?>(null) }

    fun refreshStatus() {
        scope.launch {
            loading = true
            errorMessage = null
            sessionManager.fetchHerdrApprovalBridgeStatus(sessionId)
                .onSuccess { status = it }
                .onFailure { errorMessage = it.message ?: "读取审批桥接状态失败" }
            loading = false
        }
    }

    LaunchedEffect(sessionId) {
        refreshStatus()
    }

    ApprovalBridgeSheet(
        status = status,
        loading = loading,
        mutatingHarness = mutatingHarness,
        errorMessage = errorMessage,
        onDismiss = onDismiss,
        onRefresh = { refreshStatus() },
        onToggleHarness = { harness, enable ->
            if (mutatingHarness != null) return@ApprovalBridgeSheet
            mutatingHarness = harness
            errorMessage = null
            scope.launch {
                val res = if (enable) {
                    sessionManager.installHerdrApprovalBridge(sessionId, listOf(harness))
                } else {
                    sessionManager.uninstallHerdrApprovalBridge(sessionId, listOf(harness))
                }
                res.onSuccess { status = it }
                    .onFailure { errorMessage = it.message ?: "更新审批桥接失败" }
                mutatingHarness = null
            }
        },
        onInstallAllDetected = {
            val detected = status?.harnesses.orEmpty()
                .filter { it.cliDetected && !it.installed }
                .map { it.harness }
                .ifEmpty { listOf("claude", "codex", "agy", "cursor") }
            if (mutatingHarness != null) return@ApprovalBridgeSheet
            mutatingHarness = "all"
            errorMessage = null
            scope.launch {
                sessionManager.installHerdrApprovalBridge(sessionId, detected)
                    .onSuccess { status = it }
                    .onFailure { errorMessage = it.message ?: "安装审批桥接失败" }
                mutatingHarness = null
            }
        },
        onUninstallAll = {
            if (mutatingHarness != null) return@ApprovalBridgeSheet
            mutatingHarness = "all"
            errorMessage = null
            scope.launch {
                val targets = status?.harnesses
                    ?.map { it.harness }
                    ?.filter { it.isNotBlank() }
                    ?.ifEmpty { null }
                    ?: listOf("claude", "codex", "agy", "cursor")
                sessionManager.uninstallHerdrApprovalBridge(sessionId, targets)
                    .onSuccess { status = it }
                    .onFailure { errorMessage = it.message ?: "卸载审批桥接失败" }
                mutatingHarness = null
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ApprovalBridgeSheet(
    status: ApprovalBridgeStatusDto?,
    loading: Boolean,
    mutatingHarness: String?,
    errorMessage: String?,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onToggleHarness: (harness: String, enable: Boolean) -> Unit,
    onInstallAllDetected: () -> Unit,
    onUninstallAll: () -> Unit,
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
                .padding(horizontal = ExpressiveTokens.ScreenPadding)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetLeadingIconBadge(
                    icon = Icons.Rounded.Security,
                    containerColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Hook 审批桥接",
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                    )
                    Text(
                        text = "手机连接时拦截权限审批；断开或超时自动 0 延迟回退电脑终端，保留现有 Herdr 钩子。",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "刷新状态",
                    size = 36.dp,
                    enabled = !loading && mutatingHarness == null,
                    onClick = onRefresh,
                )
            }

            if (loading && status == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    ExpressiveLoadingIndicator(size = 36.dp)
                    ExpressiveWavyProgress()
                    Text(
                        text = "正在检查远端 Hook 配置…",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            } else {
                if (!errorMessage.isNullOrBlank()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = errorMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onRefresh) {
                                Text("重试")
                            }
                        }
                    }
                }

                if (status != null && !status.python3Available) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "远端主机未检测到 python3，无法启用 Hook 审批桥接。",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        )
                    }
                }

                val harnesses = status?.harnesses.orEmpty()
                if (harnesses.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                        harnesses.forEachIndexed { idx, item ->
                            val rowBusy = mutatingHarness != null || status?.python3Available == false
                            ExpressiveGroupedRow(
                                shape = groupedItemShape(idx, harnesses.size),
                                containerColor = cs.surfaceContainer,
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    AgentBrandAvatar(
                                        agentKind = item.harness,
                                        size = 36.dp,
                                        isAgent = true,
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp),
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = item.displayName.ifBlank { item.harness },
                                                style = MaterialTheme.typography.titleSmall,
                                                color = cs.onSurface,
                                            )
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (item.cliDetected) cs.secondaryContainer
                                                        else cs.surfaceContainerHighest,
                                                    )
                                                    .padding(horizontal = 7.dp, vertical = 1.dp),
                                            ) {
                                                Text(
                                                    text = if (item.cliDetected) "已检测 CLI" else "未检测",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = if (item.cliDetected) cs.onSecondaryContainer else cs.onSurfaceVariant,
                                                )
                                            }
                                        }
                                        if (item.configPath.isNotBlank()) {
                                            Text(
                                                text = item.configPath,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontFamily = FontFamily.Monospace,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (item.harness == "agy") {
                                            Text(
                                                text = "PreToolUse · 拦截命令与写文件（YOLO 自动跳过）",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (item.harness == "cursor") {
                                            Text(
                                                text = "命令与 MCP 审批（--yolo 自动放行，写文件仍走终端）",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.onSurfaceVariant,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (item.note.isNotBlank()) {
                                            Text(
                                                text = item.note,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = cs.error,
                                                maxLines = 2,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = item.installed,
                                        enabled = !rowBusy,
                                        onCheckedChange = { next -> onToggleHarness(item.harness, next) },
                                    )
                                }
                            }
                        }
                    }
                }

                if (status != null && status.python3Available) {
                    val anyInstalled = harnesses.any { it.installed }
                    val allDetectedInstalled = harnesses.filter { it.cliDetected }.all { it.installed } && anyInstalled
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (anyInstalled) {
                            OutlinedButton(
                                onClick = onUninstallAll,
                                enabled = mutatingHarness == null,
                                shape = CircleShape,
                                modifier = Modifier.heightIn(min = 48.dp),
                            ) {
                                Text("全部卸载", maxLines = 1)
                            }
                        }
                        if (!allDetectedInstalled) {
                            Button(
                                onClick = onInstallAllDetected,
                                enabled = mutatingHarness == null,
                                shape = CircleShape,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp),
                            ) {
                                Text(
                                    text = if (mutatingHarness != null) "正在配置…" else "一键启用已检测项",
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "手机在线时转到这里批准或拒绝。没有租约、超时或交回终端时，仍由各自 CLI 确认。Cursor 的写文件继续用终端菜单。",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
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
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainerHigh,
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
                    text = prompt.title.ifBlank { "选择一项" },
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                ExpressiveIconButton(
                    icon = Icons.Rounded.Close,
                    contentDescription = "Esc",
                    size = 32.dp,
                    iconSize = 16.dp,
                    onClick = onCancelEsc,
                )
            }

            val items = prompt.options.take(10)
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                items.forEachIndexed { idx, opt ->
                    ExpressiveGroupedRow(
                        shape = groupedItemShape(idx, items.size),
                        containerColor = if (opt.selected) cs.primaryContainer else cs.surfaceContainer,
                        onClick = { onSelectOption(opt.index) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (opt.numberKey.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (opt.selected) cs.primary else cs.surfaceContainerHighest)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = opt.numberKey,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = if (opt.selected) cs.onPrimary else cs.onSurfaceVariant,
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
    onPrefillCommand: (String) -> Unit,
    onStartNewYoloSession: () -> Unit,
    onOpenApprovalBridge: (() -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val (badge, desc, accent) = permissionModeDisplay(currentPermissionMode)
    val lower = agentName.lowercase()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        val isYoloNow = currentPermissionMode.equals("yolo", ignoreCase = true)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Pixel-aligned header matching the exact 14dp + 36dp + 12dp grid of every card row below
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SheetLeadingIconBadge(
                    icon = if (isYoloNow) Icons.Rounded.Bolt else Icons.Rounded.Security,
                    containerColor = accent.copy(alpha = 0.16f),
                    contentColor = accent,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                    )
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Agent-specific mode actions (uniform 14dp + 36dp badge + 12dp gap alignment)
            when {
                lower.contains("claude") -> {
                    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(0, 2),
                            onClick = {
                                onDismiss()
                                onSendKeys(listOf("shift+tab"))
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SheetLeadingIconBadge(
                                    icon = Icons.Rounded.Tune,
                                    containerColor = cs.primaryContainer,
                                    contentColor = cs.onPrimaryContainer,
                                )
                                Text("切换审批模式 (Shift+Tab)", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            }
                        }
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(1, 2),
                            onClick = {
                                onDismiss()
                                onSendCommand("/permissions")
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SheetLeadingIconBadge(
                                    icon = Icons.Rounded.Security,
                                    containerColor = cs.surfaceContainerHighest,
                                    contentColor = cs.onSurfaceVariant,
                                )
                                Text("/permissions 权限菜单", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            }
                        }
                    }
                }

                lower.contains("codex") -> {
                    ExpressiveGroupedRow(
                        shape = groupedItemShape(0, 1),
                        onClick = {
                            onDismiss()
                            onSendCommand("/approvals")
                        },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            SheetLeadingIconBadge(
                                icon = Icons.Rounded.Security,
                                containerColor = cs.primaryContainer,
                                contentColor = cs.onPrimaryContainer,
                            )
                            Text("/approvals 审批与沙箱模式", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                        }
                    }
                }

                lower.contains("cursor") -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(0, 1),
                            onClick = {
                                onDismiss()
                                onSendKeys(listOf("shift+tab"))
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SheetLeadingIconBadge(
                                    icon = Icons.Rounded.Tune,
                                    containerColor = cs.primaryContainer,
                                    contentColor = cs.onPrimaryContainer,
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("切换执行模式 (Shift+Tab)", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                    Text(
                                        text = "切换 Agent / Plan / Ask 模式",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ModeActionPill(
                                icon = Icons.Rounded.Map,
                                label = "/plan",
                                onClick = {
                                    onDismiss()
                                    onPrefillCommand("/plan ")
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }

                lower.contains("agy") || lower.contains("antigravity") -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(0, 1),
                            onClick = {
                                onDismiss()
                                onSendKeys(listOf("shift+tab"))
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                SheetLeadingIconBadge(
                                    icon = Icons.Rounded.Tune,
                                    containerColor = cs.primaryContainer,
                                    contentColor = cs.onPrimaryContainer,
                                )
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text("循环切换审批模式 (Shift+Tab)", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                                    Text(
                                        text = "在 Auto / Accept Edits / Plan 间原地切换",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        // Workflow prompt prefills (fills composer so user can type the task!)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ModeActionPill(
                                icon = Icons.Rounded.Map,
                                label = "/plan",
                                onClick = {
                                    onDismiss()
                                    onPrefillCommand("/plan ")
                                },
                                modifier = Modifier.weight(1f),
                            )
                            ModeActionPill(
                                icon = Icons.Rounded.Bolt,
                                label = "/boost",
                                onClick = {
                                    onDismiss()
                                    onPrefillCommand("/boost ")
                                },
                                modifier = Modifier.weight(1f),
                            )
                            ModeActionPill(
                                icon = Icons.Rounded.Flag,
                                label = "/goal",
                                onClick = {
                                    onDismiss()
                                    onPrefillCommand("/goal ")
                                },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // Optional Hook Approval Bridge entry
            if (onOpenApprovalBridge != null) {
                ExpressiveGroupedRow(
                    shape = groupedItemShape(0, 1),
                    onClick = {
                        onDismiss()
                        onOpenApprovalBridge()
                    },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        SheetLeadingIconBadge(
                            icon = Icons.Rounded.Security,
                            containerColor = cs.secondaryContainer,
                            contentColor = cs.onSecondaryContainer,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("Hook 审批桥接", style = MaterialTheme.typography.titleSmall, maxLines = 1)
                            Text(
                                text = "结构化远程审批（Claude / Codex / Agy）",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }

            // Borderless compact YOLO launch row (aligned to exact same 14dp + 36dp + 12dp grid!)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    SheetLeadingIconBadge(
                        icon = if (isYoloNow) Icons.Rounded.Add else Icons.Rounded.Bolt,
                        containerColor = if (isYoloNow) cs.secondaryContainer else SemanticColors.Coral.copy(alpha = 0.16f),
                        contentColor = if (isYoloNow) cs.onSecondaryContainer else SemanticColors.Coral,
                    )
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "YOLO 全放开新会话",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            text = "自动跳过所有审批确认",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            onDismiss()
                            onStartNewYoloSession()
                        },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
                        modifier = Modifier.height(36.dp),
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("新开", maxLines = 1, softWrap = false, fontSize = 12.5.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetLeadingIconBadge(
    icon: ImageVector,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(containerColor),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(19.dp),
        )
    }
}

@Composable
private fun ModeActionPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = cs.secondaryContainer,
        modifier = modifier
            .height(40.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = cs.onSecondaryContainer,
                modifier = Modifier.size(16.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSecondaryContainer,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatContextSheet(
    agentName: String,
    source: String,
    contextInfo: ChatContextInfoDto,
    quotas: List<QuotaBucketDto>,
    creditsSummary: String = "",
    loadingQuotas: Boolean,
    onRefreshQuotas: () -> Unit,
    onDismiss: () -> Unit,
    onRunSlashCommand: (String) -> Unit,
    onOpenGitDiff: () -> Unit,
    onOpenResumeHistory: () -> Unit,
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
    val resetCommand = HarnessCommandAdapter.primaryResetCommand(AgentHarness.fromAgentKind(agentName))
    val (permBadge, _, _) = permissionModeDisplay(contextInfo.permissionMode)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 40.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("上下文与用量", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = contextInfo.model.ifBlank { "当前会话" },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "刷新额度",
                    enabled = !loadingQuotas,
                    onClick = onRefreshQuotas,
                )
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onOpenModelPicker()
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier.height(36.dp),
                ) {
                    Icon(Icons.Rounded.Tune, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("模型", fontSize = 12.sp, maxLines = 1, softWrap = false)
                }
            }

            // 1. Current Session: Context Window + Tokens + TPS
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("当前会话 · 上下文", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                            if (contextInfo.contextWindow > 0L) {
                                Text(
                                    text = "${formatTokenCount(contextInfo.contextTokens)} / ${formatTokenCount(contextInfo.contextWindow)}",
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                        }
                        Text(
                            text = if (pct >= 0) "$pct%" else "—",
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = if (pct >= 0) meterColor else cs.onSurfaceVariant,
                        )
                    }
                    ExpressiveWavyProgress(
                        progress = if (pct >= 0) pct / 100f else 0f,
                        color = meterColor,
                        trackColor = cs.surfaceContainerHighest,
                    )
                    val avgTpsText = MessageTelemetryFormatter.formatTps(contextInfo.avgTokensPerSecond)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        ContextStatChip(
                            label = "上下文",
                            value = if (contextInfo.contextTokens > 0) formatTokenCount(contextInfo.contextTokens) else "—",
                            modifier = Modifier.weight(1f),
                        )
                        ContextStatChip(
                            label = "累计输出",
                            value = if (contextInfo.outputTokens > 0) formatTokenCount(contextInfo.outputTokens) else "—",
                            modifier = Modifier.weight(1f),
                        )
                        ContextStatChip(
                            label = "平均速度",
                            value = avgTpsText.ifBlank { "—" },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    val costText = MessageTelemetryFormatter.formatUsd(contextInfo.totalCostUsd)
                    val lastTpsText = MessageTelemetryFormatter.formatTps(contextInfo.lastTokensPerSecond)
                    if (contextInfo.totalInputTokens > 0L ||
                        contextInfo.cacheReadTokens > 0L ||
                        costText.isNotEmpty() ||
                        lastTpsText.isNotEmpty()
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            ContextStatChip(
                                label = "累计输入",
                                value = if (contextInfo.totalInputTokens > 0) formatTokenCount(contextInfo.totalInputTokens) else "—",
                                modifier = Modifier.weight(1f),
                            )
                            ContextStatChip(
                                label = "缓存读取",
                                value = if (contextInfo.cacheReadTokens > 0) formatTokenCount(contextInfo.cacheReadTokens) else "—",
                                modifier = Modifier.weight(1f),
                            )
                            ContextStatChip(
                                label = if (costText.isNotEmpty()) "估算费用" else "最近速度",
                                value = costText.ifBlank { lastTpsText.ifBlank { "—" } },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }

            // 2. Account Quota Section (separated from current session)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text("账号剩余额度", style = MaterialTheme.typography.titleSmall, color = cs.onSurface)
                        if (loadingQuotas) {
                            ExpressiveLoadingIndicator(size = 20.dp, color = cs.primary)
                        } else if (quotas.isEmpty()) {
                            Text(
                                text = "点击 /usage 查询",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.primary,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable {
                                        onDismiss()
                                        onRunSlashCommand("/usage")
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }

                    if (quotas.isEmpty() && !loadingQuotas) {
                        Text(
                            text = "暂无缓存额度，可点右上角刷新或运行 /usage",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    } else {
                        quotas.forEach { q ->
                            QuotaProgressRow(q)
                        }
                    }
                    if (creditsSummary.isNotBlank()) {
                        ContextMetaRow("积分", "$creditsSummary G1 Credits")
                    }
                }
            }

            // 3. Compact Meta Info
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    ContextMetaRow("权限", permBadge)
                    val sourceLabel = when (source) {
                        "agy_jsonl" -> "Agy 结构化记录"
                        "claude_jsonl" -> "Claude 结构化记录"
                        "codex_jsonl" -> "Codex 结构化记录"
                        "cursor_jsonl" -> "Cursor 结构化记录"
                        "awaiting_transcript" -> "新会话 · 等待首条对话"
                        "terminal_parsed" -> "终端输出"
                        else -> source
                    }
                    ContextMetaRow("消息", "${contextInfo.turnCount} 条 · $sourceLabel")
                    if (contextInfo.cwd.isNotBlank()) {
                        ContextMetaRow("目录", contextInfo.cwd, monospace = true)
                    }
                    if (contextInfo.sessionId.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "会话",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.width(52.dp),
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
                                Icon(Icons.Rounded.ContentCopy, contentDescription = "复制", modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                }
            }

            // 4. Clean single-line action row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ModeActionPill(
                    icon = Icons.Rounded.Compress,
                    label = "压缩",
                    onClick = {
                        onDismiss()
                        onRunSlashCommand("/compact")
                    },
                    modifier = Modifier.weight(1f),
                )
                ModeActionPill(
                    icon = Icons.Rounded.DeleteSweep,
                    label = "新会话",
                    onClick = {
                        onDismiss()
                        onRunSlashCommand(resetCommand)
                    },
                    modifier = Modifier.weight(1f),
                )
                ModeActionPill(
                    icon = Icons.Rounded.Code,
                    label = "Diff",
                    onClick = {
                        onDismiss()
                        onOpenGitDiff()
                    },
                    modifier = Modifier.weight(1f),
                )
                ModeActionPill(
                    icon = Icons.Rounded.History,
                    label = "历史",
                    onClick = {
                        onDismiss()
                        onOpenResumeHistory()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun QuotaProgressRow(quota: QuotaBucketDto) {
    val cs = MaterialTheme.colorScheme
    val rem = quota.remainingPercent.coerceIn(0, 100)
    val barColor = when {
        rem <= 15 -> cs.error
        rem <= 35 -> SemanticColors.Amber
        else -> SemanticColors.Emerald
    }
    val winLabel = when (quota.window.lowercase()) {
        "5h" -> "5小时"
        "weekly" -> "周额度"
        "daily" -> "日额度"
        "cycle" -> "本周期"
        else -> quota.window
    }
    val resetText = if (quota.resetAt.isBlank()) "满额" else "${quota.resetAt} 重置"

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "${quota.group} · $winLabel",
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = resetText,
                fontFamily = FontFamily.Monospace,
                fontSize = 10.5.sp,
                color = cs.onSurfaceVariant,
                maxLines = 1,
            )
            Text(
                text = "$rem%",
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                color = barColor,
                maxLines = 1,
            )
        }
        ExpressiveWavyProgress(
            progress = rem / 100f,
            color = barColor,
            trackColor = cs.surfaceContainerHighest,
        )
    }
}

@Composable
private fun ContextStatChip(label: String, value: String, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.5.sp,
                color = cs.onSurface,
                maxLines = 1,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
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
            modifier = Modifier.width(52.dp),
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
    activeEffort: String = "",
    activeFastMode: Boolean = false,
    codexModel: CodexModelState? = null,
    cliVersion: String = "",
    orchestratorConfig: OrchestratorConfigDto = OrchestratorConfigDto(),
    discoveredLive: List<DiscoveredModelDto>,
    transcriptModels: List<String>,
    loadingCapabilities: Boolean,
    onRefreshCapabilities: () -> Unit,
    onDismiss: () -> Unit,
    onSelectModelCommand: (command: String, displayLabel: String) -> Unit,
    onSelectEffort: (String) -> Unit = {},
    onToggleFastMode: (Boolean) -> Unit = {},
    onApplyOrchestratorConfig: suspend (planner: ModelOption, executor: ModelOption) -> Result<Unit> = { _, _ ->
        Result.failure(IllegalStateException("Orchestrator role config not supported"))
    },
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val options = remember(agentName, activeModel, discoveredLive, transcriptModels) {
        modelOptionsForAgent(agentName, activeModel, discoveredLive, transcriptModels)
    }
    val families = remember(options, agentName) {
        ModelCatalogGrouper.groupModels(options, agentName)
    }
    val detectedEffort = codexModel?.effort ?: remember(activeEffort, activeModel) {
        activeEffort.ifBlank { ModelCatalogGrouper.extractEffortFromModel(activeModel).orEmpty() }
    }

    var customModel by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    var reasoningEffort by remember(activeModel, detectedEffort) { mutableStateOf(detectedEffort) }
    val fastEnabled = activeFastMode
    var familyFilter by remember { mutableStateOf("all") }

    val harness = remember(agentName) { AgentHarness.fromAgentKind(agentName) }
    val isCodex = harness == AgentHarness.CODEX
    val isAgy = harness == AgentHarness.AGY
    val isClaude = harness == AgentHarness.CLAUDE
    val supportsFastToggle = isClaude || isCodex

    val activeFamily = remember(families, activeModel) {
        families.firstOrNull { ModelCatalogGrouper.isFamilySelected(it, activeModel) }
    }
    val roleCandidates = remember(families, orchestratorConfig.planner, orchestratorConfig.executor) {
        ModelCatalogGrouper.resolveOrchestratorRoles(
            families = families,
            configuredPlanner = orchestratorConfig.planner,
            configuredExecutor = orchestratorConfig.executor,
        )
    }
    val supportsAgyRoleEditor = isAgy &&
        orchestratorConfig.supportsRoleConfig &&
        roleCandidates.plannerFamilies.isNotEmpty() &&
        roleCandidates.executorFamilies.isNotEmpty()

    var editingOrchestrator by remember(activeFamily?.isOrchestrator, supportsAgyRoleEditor) {
        mutableStateOf(supportsAgyRoleEditor && activeFamily?.isOrchestrator == true)
    }
    var selectedPlanner by remember(roleCandidates.activePlanner?.id) {
        mutableStateOf(roleCandidates.activePlanner)
    }
    var selectedExecutor by remember(roleCandidates.activeExecutor?.id) {
        mutableStateOf(roleCandidates.activeExecutor)
    }
    var savingOrchestrator by remember { mutableStateOf(false) }
    var orchestratorError by remember { mutableStateOf<String?>(null) }

    val filteredFamilies = remember(families, search, familyFilter) {
        val q = search.trim().lowercase()
        families.filter { fam ->
            val filterMatch = when (familyFilter) {
                "gemini" -> fam.brandKey == "gemini" && !fam.isOrchestrator
                "orchestrator" -> fam.isOrchestrator
                "claude" -> fam.brandKey == "claude"
                else -> true
            }
            val queryMatch = q.isEmpty() ||
                fam.displayName.lowercase().contains(q) ||
                fam.familyKey.lowercase().contains(q) ||
                fam.variants.any { it.option.id.lowercase().contains(q) || it.option.label.lowercase().contains(q) } ||
                (fam.standaloneOption?.id?.lowercase()?.contains(q) == true)
            filterMatch && queryMatch
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 36.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("模型与推理", style = MaterialTheme.typography.titleLarge)
                    val summary = codexModel?.summary() ?: ModelCatalogGrouper.formatCompactHeaderModel(
                        activeModel = activeModel,
                        activeEffort = reasoningEffort,
                        fastMode = fastEnabled,
                        orchestratorPlanner = orchestratorConfig.planner,
                    )
                    Text(
                        text = summary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    enabled = !loadingCapabilities,
                    onClick = onRefreshCapabilities,
                )
            }

            // Context-aware Reasoning Effort & Fast Mode controls for harnesses with separate options.
            // Agy effort is encoded per model card (`Low / Med / High / xHigh`) rather than `/effort`.
            val showTopControlCard = isClaude || isCodex
            if (showTopControlCard) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "推理强度 (Effort)",
                                style = MaterialTheme.typography.labelMedium,
                                color = cs.onSurfaceVariant,
                            )
                            if (isCodex && reasoningEffort != detectedEffort && activeModel.isNotBlank()) {
                                Surface(
                                    shape = CircleShape,
                                    color = cs.primaryContainer,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            val cmd = if (reasoningEffort.isBlank()) {
                                                "/model $activeModel"
                                            } else {
                                                CodexModelChange(effort = reasoningEffort).command
                                            }
                                            onDismiss()
                                            onSelectModelCommand(cmd, activeModel)
                                        },
                                ) {
                                    Text(
                                        text = "应用到当前模型",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                    )
                                }
                            } else if (reasoningEffort.isNotBlank()) {
                                Text(
                                    text = ModelCatalogGrouper.effortDisplayLabel(reasoningEffort),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.sp,
                                    color = cs.primary,
                                )
                            }
                        }

                        val effortOptions = if (isCodex) {
                            listOf(
                                SegmentedOption("", "默认"),
                                SegmentedOption("low", "Low"),
                                SegmentedOption("medium", "Med"),
                                SegmentedOption("high", "High"),
                                SegmentedOption("xhigh", "xHigh"),
                            )
                        } else {
                            listOf(
                                SegmentedOption("low", "Low"),
                                SegmentedOption("medium", "Med"),
                                SegmentedOption("high", "High"),
                                SegmentedOption("xhigh", "xHigh"),
                                SegmentedOption("max", "Max"),
                            )
                        }

                        if (effortOptions.isNotEmpty()) {
                            ExpressiveSegmentedGroup(
                                options = effortOptions,
                                selected = reasoningEffort,
                                onSelect = { level ->
                                    when {
                                        isClaude -> {
                                            reasoningEffort = level
                                            onDismiss()
                                            onSelectEffort(level)
                                        }
                                        isCodex -> {
                                            reasoningEffort = level
                                        }
                                    }
                                },
                                height = 34.dp,
                            )
                        }

                        if (supportsFastToggle) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        val next = !fastEnabled
                                        onDismiss()
                                        onToggleFastMode(next)
                                    }
                                    .padding(horizontal = 4.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(SemanticColors.Amber.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Rounded.Bolt,
                                        contentDescription = null,
                                        tint = SemanticColors.Amber,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "Fast 极速模式",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = if (isCodex) "优先低延迟输出" else "优先低延迟输出 (/fast)",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                    )
                                }
                                Switch(
                                    checked = fastEnabled,
                                    onCheckedChange = { next ->
                                        onDismiss()
                                        onToggleFastMode(next)
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (isAgy) {
                val hasGemini = families.any { it.brandKey == "gemini" && !it.isOrchestrator }
                val hasOrch = families.any { it.isOrchestrator }
                val hasClaude = families.any { it.brandKey == "claude" }
                val filterItems = buildList {
                    add("all" to "全部")
                    if (hasGemini) add("gemini" to "Gemini")
                    if (hasOrch) add("orchestrator" to "Orchestrator")
                    if (hasClaude) add("claude" to "Claude")
                }
                if (filterItems.size > 2) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        filterItems.forEach { (key, label) ->
                            val selected = familyFilter == key
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh)
                                    .clickable {
                                        familyFilter = key
                                        if (key == "orchestrator" && supportsAgyRoleEditor) {
                                            editingOrchestrator = true
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                    color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }

            if (families.size > 8) {
                OutlinedTextField(
                    value = search,
                    onValueChange = { search = it },
                    placeholder = { Text("搜索模型…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
            ) {
                if (supportsAgyRoleEditor && editingOrchestrator) {
                    item(key = "agy_orchestrator_role_editor") {
                        AgyOrchestratorConfigCard(
                            cliVersion = cliVersion,
                            plannerFamilies = roleCandidates.plannerFamilies,
                            executorFamilies = roleCandidates.executorFamilies,
                            selectedPlanner = selectedPlanner,
                            selectedExecutor = selectedExecutor,
                            saving = savingOrchestrator,
                            errorMessage = orchestratorError,
                            onSelectPlanner = { opt ->
                                orchestratorError = null
                                selectedPlanner = opt
                            },
                            onSelectExecutor = { opt ->
                                orchestratorError = null
                                selectedExecutor = opt
                            },
                            onCollapse = if (familyFilter != "orchestrator") {
                                { editingOrchestrator = false }
                            } else {
                                null
                            },
                            onApply = {
                                val plannerOpt = selectedPlanner ?: return@AgyOrchestratorConfigCard
                                val executorOpt = selectedExecutor ?: return@AgyOrchestratorConfigCard
                                if (savingOrchestrator) return@AgyOrchestratorConfigCard
                                savingOrchestrator = true
                                orchestratorError = null
                                scope.launch {
                                    val result = onApplyOrchestratorConfig(plannerOpt, executorOpt)
                                    savingOrchestrator = false
                                    if (result.isSuccess) {
                                        onDismiss()
                                    } else {
                                        orchestratorError = result.exceptionOrNull()?.message
                                            ?.takeIf { it.isNotBlank() }
                                            ?: "保存 Orchestrator 配置失败"
                                    }
                                }
                            },
                        )
                        Spacer(Modifier.height(6.dp))
                    }
                }

                itemsIndexed(filteredFamilies, key = { _, f -> f.familyKey }) { idx, family ->
                    val isSelected = ModelCatalogGrouper.isFamilySelected(family, activeModel)
                    val activeVariant = ModelCatalogGrouper.findActiveVariant(family, activeModel)
                    val defaultOption = ModelCatalogGrouper.pickBestVariant(family, reasoningEffort)
                    val isRoleConfigurableOrch = family.isOrchestrator && supportsAgyRoleEditor
                    val rowSubtitle = if (isRoleConfigurableOrch) {
                        val pLabel = selectedPlanner?.label ?: roleCandidates.activePlanner?.label
                        val eLabel = selectedExecutor?.label ?: roleCandidates.activeExecutor?.label
                        if (!pLabel.isNullOrBlank() && !eLabel.isNullOrBlank()) {
                            "规划 $pLabel · 执行 $eLabel"
                        } else {
                            "Planner + Executor 双模型调度"
                        }
                    } else if (family.isOrchestrator && isAgy && !supportsAgyRoleEditor) {
                        if (cliVersion.isNotBlank()) "预设别名（agy v$cliVersion）" else "预设别名（来自 agy models）"
                    } else {
                        family.subtitle
                    }

                    ExpressiveGroupedRow(
                        shape = groupedItemShape(idx, filteredFamilies.size),
                        containerColor = if (isSelected) cs.primaryContainer else cs.surfaceContainer,
                        onClick = {
                            if (isRoleConfigurableOrch) {
                                editingOrchestrator = true
                                scope.launch { listState.animateScrollToItem(0) }
                                return@ExpressiveGroupedRow
                            }
                            val chosen = defaultOption ?: return@ExpressiveGroupedRow
                            val cmd = if (isCodex) {
                                CodexModelChange(model = chosen.commandValue, effort = reasoningEffort).command
                            } else {
                                "/model ${chosen.commandValue}"
                            }
                            onDismiss()
                            onSelectModelCommand(cmd, chosen.label)
                        },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Box(
                                    modifier = Modifier.size(28.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    AgentBrandGlyph(
                                        agentKind = family.brandKey,
                                        size = 20.dp,
                                        preferColor = !isSelected,
                                        tintOverride = if (isSelected) cs.onPrimaryContainer else null,
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = family.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = if (isSelected) cs.onPrimaryContainer else cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false),
                                        )
                                        if (family.isFastModel) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(SemanticColors.Amber.copy(alpha = 0.16f))
                                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                                            ) {
                                                Text(
                                                    text = "Fast",
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    color = SemanticColors.Amber,
                                                )
                                            }
                                        }
                                    }
                                    if (rowSubtitle.isNotBlank()) {
                                        Text(
                                            text = rowSubtitle,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) cs.onPrimaryContainer.copy(alpha = 0.8f) else cs.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    } else if (!family.hasEffortVariants) {
                                        val singleId = family.standaloneOption?.id.orEmpty()
                                        if (singleId.isNotBlank() && !singleId.equals(family.displayName, ignoreCase = true)) {
                                            Text(
                                                text = singleId,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 11.sp,
                                                color = if (isSelected) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }
                                if (isRoleConfigurableOrch) {
                                    Surface(
                                        shape = CircleShape,
                                        color = if (isSelected) cs.surface.copy(alpha = 0.55f) else cs.surfaceContainerHighest,
                                    ) {
                                        Text(
                                            text = if (editingOrchestrator) "编辑中" else "配置",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isSelected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                        )
                                    }
                                } else if (isSelected) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = "当前模型",
                                        tint = cs.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                            }

                            if (family.hasEffortVariants && !isRoleConfigurableOrch) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 38.dp)
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    family.variants.forEach { variant ->
                                        val variantActive = activeVariant?.effortKey == variant.effortKey
                                        val pillBg = when {
                                            variantActive -> cs.primary
                                            isSelected -> cs.surface.copy(alpha = 0.55f)
                                            else -> cs.surfaceContainerHighest
                                        }
                                        val pillFg = when {
                                            variantActive -> cs.onPrimary
                                            isSelected -> cs.onPrimaryContainer
                                            else -> cs.onSurfaceVariant
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(pillBg)
                                                .clickable {
                                                    onDismiss()
                                                    onSelectModelCommand(
                                                        "/model ${variant.option.commandValue}",
                                                        variant.option.label,
                                                    )
                                                }
                                                .padding(horizontal = 10.dp, vertical = 4.dp),
                                        ) {
                                            Text(
                                                text = variant.effortLabel,
                                                fontFamily = FontFamily.Monospace,
                                                fontWeight = if (variantActive) FontWeight.Bold else FontWeight.Medium,
                                                fontSize = 11.sp,
                                                color = pillFg,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                }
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
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    enabled = if (isCodex) CodexModelChange.validModelId(customModel.trim()) else customModel.isNotBlank(),
                    onClick = {
                        val target = customModel.trim()
                        val cmd = if (isCodex) {
                            CodexModelChange(model = target, effort = reasoningEffort).command
                        } else {
                            "/model $target"
                        }
                        onDismiss()
                        onSelectModelCommand(cmd, target)
                    },
                    shape = CircleShape,
                ) {
                    Text("应用", maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun AgyOrchestratorConfigCard(
    cliVersion: String,
    plannerFamilies: List<GroupedModelFamily>,
    executorFamilies: List<GroupedModelFamily>,
    selectedPlanner: ModelOption?,
    selectedExecutor: ModelOption?,
    saving: Boolean,
    errorMessage: String?,
    onSelectPlanner: (ModelOption) -> Unit,
    onSelectExecutor: (ModelOption) -> Unit,
    onCollapse: (() -> Unit)?,
    onApply: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isSingleModelPair = selectedPlanner != null &&
        selectedExecutor != null &&
        selectedPlanner.id.equals(selectedExecutor.id, ignoreCase = true)

    Surface(
        shape = RoundedCornerShape(22.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Rounded.Tune,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Orchestrator 双模型调度",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (cliVersion.isNotBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainerHighest,
                    ) {
                        Text(
                            text = "agy $cliVersion",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                if (onCollapse != null) {
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(enabled = !saving, onClick = onCollapse),
                    ) {
                        Text(
                            text = "收起",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
            }

            OrchestratorRoleSelectorBlock(
                roleTitle = "Planner · 规划与评审",
                families = plannerFamilies,
                selectedOption = selectedPlanner,
                enabled = !saving,
                onSelect = onSelectPlanner,
            )

            OrchestratorRoleSelectorBlock(
                roleTitle = "Executor · 搜索与执行",
                families = executorFamilies,
                selectedOption = selectedExecutor,
                enabled = !saving,
                onSelect = onSelectExecutor,
            )

            if (selectedPlanner != null && selectedExecutor != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = if (isSingleModelPair) {
                            "相同模型与强度：将直接以 ${selectedPlanner.label} 单模型运行"
                        } else {
                            "规划 ${selectedPlanner.label} → 执行 ${selectedExecutor.label}"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.error,
                )
            }

            Button(
                enabled = !saving && selectedPlanner != null && selectedExecutor != null,
                onClick = onApply,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (saving) {
                    ExpressiveLoadingIndicator(size = 18.dp, color = cs.onPrimary)
                    Spacer(Modifier.width(8.dp))
                    Text("正在写入远端配置…", maxLines = 1, softWrap = false)
                } else {
                    Text(
                        text = if (isSingleModelPair) "切换为单模型运行" else "应用 Orchestrator 调度",
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@Composable
private fun OrchestratorRoleSelectorBlock(
    roleTitle: String,
    families: List<GroupedModelFamily>,
    selectedOption: ModelOption?,
    enabled: Boolean,
    onSelect: (ModelOption) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val activeFamily = remember(families, selectedOption?.id) {
        val target = selectedOption?.id.orEmpty()
        families.firstOrNull { fam ->
            target.isNotBlank() && (
                fam.variants.any { ModelCatalogGrouper.matchesActiveModel(it.option, target) } ||
                    fam.standaloneOption?.let { ModelCatalogGrouper.matchesActiveModel(it, target) } == true
                )
        } ?: families.firstOrNull()
    }
    val activeVariant = remember(activeFamily, selectedOption?.id) {
        val target = selectedOption?.id.orEmpty()
        activeFamily?.variants?.firstOrNull { ModelCatalogGrouper.matchesActiveModel(it.option, target) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = roleTitle,
                style = MaterialTheme.typography.labelMedium,
                color = cs.onSurfaceVariant,
            )
            if (activeVariant != null) {
                Text(
                    text = activeVariant.effortLabel,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = cs.primary,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            families.forEach { fam ->
                val famSelected = activeFamily?.familyKey == fam.familyKey
                Surface(
                    shape = CircleShape,
                    color = if (famSelected) cs.primaryContainer else cs.surfaceContainer,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(enabled = enabled) {
                            val currentEffort = activeVariant?.effortKey.orEmpty()
                            val nextOpt = fam.variants.firstOrNull { it.effortKey == currentEffort }?.option
                                ?: ModelCatalogGrouper.pickOrchestratorRoleDefaultVariant(fam)
                            if (nextOpt != null) {
                                onSelect(nextOpt)
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AgentBrandGlyph(
                            agentKind = fam.brandKey,
                            size = 15.dp,
                            preferColor = !famSelected,
                            tintOverride = if (famSelected) cs.onPrimaryContainer else null,
                        )
                        Text(
                            text = fam.displayName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (famSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (famSelected) cs.onPrimaryContainer else cs.onSurface,
                            maxLines = 1,
                        )
                    }
                }
            }
        }

        if (activeFamily != null && activeFamily.hasEffortVariants) {
            ExpressiveSegmentedGroup(
                options = activeFamily.variants.map { SegmentedOption(it.effortKey, it.effortLabel) },
                selected = activeVariant?.effortKey.orEmpty(),
                onSelect = { effortKey ->
                    if (!enabled) return@ExpressiveSegmentedGroup
                    val matched = activeFamily.variants.firstOrNull { it.effortKey == effortKey }?.option
                    if (matched != null) {
                        onSelect(matched)
                    }
                },
                height = 32.dp,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SlashCommandSheet(
    agentName: String,
    commands: List<HarnessSlashSpec>,
    loadingCapabilities: Boolean,
    onRefreshCapabilities: () -> Unit,
    onDismiss: () -> Unit,
    onSelectCommand: (HarnessSlashSpec) -> Unit,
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
                .fillMaxHeight(0.8f)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 36.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("命令与 Skills", style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = "原生适配面板与 AI 技能",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    enabled = !loadingCapabilities,
                    onClick = onRefreshCapabilities,
                )
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("搜索命令或 Skill…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier.fillMaxWidth(),
            )

            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
            ) {
                itemsIndexed(filtered, key = { _, s -> s.command }) { idx, spec ->
                    val badgeBg = when (spec.mode) {
                        CommandExecutionMode.NATIVE_PANEL -> cs.primaryContainer
                        CommandExecutionMode.SILENT_CONTROL -> cs.secondaryContainer
                        CommandExecutionMode.PROMPT_TEMPLATE, CommandExecutionMode.AI_PROMPT -> cs.tertiaryContainer
                    }
                    val badgeFg = when (spec.mode) {
                        CommandExecutionMode.NATIVE_PANEL -> cs.onPrimaryContainer
                        CommandExecutionMode.SILENT_CONTROL -> cs.onSecondaryContainer
                        CommandExecutionMode.PROMPT_TEMPLATE, CommandExecutionMode.AI_PROMPT -> cs.onTertiaryContainer
                    }
                    val actionIcon = when (spec.mode) {
                        CommandExecutionMode.NATIVE_PANEL -> Icons.Rounded.Tune
                        CommandExecutionMode.SILENT_CONTROL -> Icons.Rounded.Bolt
                        CommandExecutionMode.PROMPT_TEMPLATE -> Icons.Rounded.Edit
                        CommandExecutionMode.AI_PROMPT -> Icons.Rounded.AutoAwesome
                    }
                    val actionTint = when (spec.mode) {
                        CommandExecutionMode.NATIVE_PANEL -> cs.primary
                        CommandExecutionMode.SILENT_CONTROL -> SemanticColors.Emerald
                        CommandExecutionMode.PROMPT_TEMPLATE -> cs.onSurfaceVariant
                        CommandExecutionMode.AI_PROMPT -> SemanticColors.Indigo
                    }

                    ExpressiveGroupedRow(
                        shape = groupedItemShape(idx, filtered.size),
                        onClick = {
                            onDismiss()
                            onSelectCommand(spec)
                        },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(badgeBg)
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                            ) {
                                Text(
                                    text = spec.command,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 12.sp,
                                    color = badgeFg,
                                    maxLines = 1,
                                )
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = spec.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false),
                                    )
                                    Text(
                                        text = spec.category,
                                        fontSize = 10.sp,
                                        color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                                        maxLines = 1,
                                    )
                                }
                                if (spec.description.isNotBlank()) {
                                    Text(
                                        text = spec.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            Icon(
                                imageVector = actionIcon,
                                contentDescription = null,
                                tint = actionTint,
                                modifier = Modifier.size(16.dp),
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
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        ) {
            Text(
                text = "添加附件",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(bottom = 10.dp),
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.PhotoLibrary,
                iconBg = cs.primaryContainer,
                iconTint = cs.onPrimaryContainer,
                title = "图片 / 截图",
                subtitle = "上传到远端供 AI 分析",
                shape = groupedItemShape(0, 3),
                onClick = {
                    onDismiss()
                    onPickImage()
                },
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.UploadFile,
                iconBg = cs.secondaryContainer,
                iconTint = cs.onSecondaryContainer,
                title = "本地文件",
                subtitle = "上传日志、文档或代码",
                shape = groupedItemShape(1, 3),
                onClick = {
                    onDismiss()
                    onPickLocalFile()
                },
            )
            AttachmentOptionRow(
                icon = Icons.Rounded.Code,
                iconBg = cs.tertiaryContainer,
                iconTint = cs.onTertiaryContainer,
                title = "项目文件 (@path)",
                subtitle = "浏览远端目录并引用",
                shape = groupedItemShape(2, 3),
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
    shape: RoundedCornerShape,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    ExpressiveGroupedRow(shape = shape, onClick = onClick) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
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
fun RemoteDirectoryPickerSheet(
    sessionId: Long,
    initialPath: String,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onSelectDirectory: (fullPath: String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var currentPath by remember(initialPath) { mutableStateOf(initialPath.ifBlank { "~" }) }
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
                errorMsg = err.message ?: "无法读取目录"
            }
        loading = false
    }

    val visibleDirs = remember(entries, filter) {
        val q = filter.trim().lowercase()
        entries.filter {
            it.isDir && !it.name.startsWith(".") && (q.isEmpty() || it.name.lowercase().contains(q))
        }.sortedBy { it.name.lowercase() }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("选择项目目录", style = MaterialTheme.typography.titleMedium)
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
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ArrowUpward,
                        contentDescription = "上级目录",
                        size = 36.dp,
                        onClick = {
                            val parent = currentPath.trimEnd('/').substringBeforeLast('/', "/")
                            currentPath = parent.ifEmpty { "/" }
                        },
                    )
                }
                Button(
                    shape = CircleShape,
                    onClick = {
                        onSelectDirectory(currentPath)
                        onDismiss()
                    },
                ) {
                    Text("选此目录")
                }
            }

            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("搜索文件夹…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = CircleShape,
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
                        ExpressiveLoadingIndicator(size = 36.dp)
                    }
                }

                errorMsg != null -> {
                    Text(errorMsg.orEmpty(), color = cs.error, style = MaterialTheme.typography.bodySmall)
                }

                visibleDirs.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (filter.isNotBlank()) "无匹配子目录" else "当前目录下无子文件夹，可直接点击右上角「选此目录」",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                    ) {
                        itemsIndexed(visibleDirs, key = { _, e -> e.path }) { idx, dir ->
                            ExpressiveGroupedRow(
                                shape = groupedItemShape(idx, visibleDirs.size),
                                onClick = {
                                    filter = ""
                                    currentPath = dir.path
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(36.dp)
                                            .clip(CircleShape)
                                            .background(cs.primaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.FolderOpen,
                                            contentDescription = null,
                                            tint = cs.onPrimaryContainer,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Text(
                                        text = dir.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.ChevronRight,
                                        contentDescription = null,
                                        tint = cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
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
                errorMsg = err.message ?: "读取失败"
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
                Column(modifier = Modifier.weight(1f)) {
                    Text("引用项目文件", style = MaterialTheme.typography.titleMedium)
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
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ArrowUpward,
                        contentDescription = "上级目录",
                        onClick = {
                            val parent = currentPath.trimEnd('/').substringBeforeLast('/', "/")
                            currentPath = parent.ifEmpty { "/" }
                        },
                    )
                }
            }

            OutlinedTextField(
                value = filter,
                onValueChange = { filter = it },
                placeholder = { Text("过滤文件名…") },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                singleLine = true,
                shape = CircleShape,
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
                        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                    ) {
                        itemsIndexed(visibleEntries, key = { _, e -> e.path }) { idx, entry ->
                            ExpressiveGroupedRow(
                                shape = groupedItemShape(idx, visibleEntries.size),
                                onClick = {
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
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = if (entry.isDir) Icons.Rounded.Folder else Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = if (entry.isDir) SemanticColors.Amber else cs.primary,
                                        modifier = Modifier.size(19.dp),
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
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onAttachToChat: ((relPath: String, fullPath: String, sizeBytes: Long) -> Unit)? = null,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val editorController = rememberSoraEditorController()

    val fileExt = remember(fileLink.path) {
        fileLink.path.substringAfterLast('.', "").lowercase()
    }
    val isImageExt = remember(fileExt) {
        fileExt in setOf("png", "jpg", "jpeg", "webp", "gif")
    }
    val isMarkdownExt = remember(fileExt) {
        fileExt in setOf("md", "markdown", "mdx")
    }

    val fileEditor = remember(sessionId, fileLink.path) {
        RemoteFileEditorController(
            readFile = { sessionManager.sftpReadText(sessionId, fileLink.path) },
            writeFile = { content, expectedMtime, expectedSize ->
                sessionManager.sftpWriteText(sessionId, fileLink.path, content, expectedMtime, expectedSize)
            },
        )
    }
    val editorUi by fileEditor.state.collectAsStateWithLifecycle()

    var imageLoading by remember(fileLink.path) { mutableStateOf(isImageExt) }
    var imageError by remember(fileLink.path) { mutableStateOf<String?>(null) }
    var previewBitmap by remember(fileLink.path) { mutableStateOf<Bitmap?>(null) }
    var markdownPreview by remember(fileLink.path) { mutableStateOf(isMarkdownExt && fileLink.startLine == null) }
    var searchOpen by remember(fileLink.path) { mutableStateOf(false) }
    var wordWrap by remember(fileLink.path) { mutableStateOf(false) }
    var copyToast by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(sessionId, fileLink.path) {
        copyToast = null
        if (isImageExt) {
            imageLoading = true
            imageError = null
            previewBitmap = null
            sessionManager.sftpLoadImagePreview(sessionId, fileLink.path)
                .onSuccess { bmp -> previewBitmap = bmp }
                .onFailure { err -> imageError = err.message ?: "无法加载图片" }
            imageLoading = false
        } else {
            fileEditor.load()
        }
    }

    val isLoading = if (isImageExt) imageLoading else editorUi.loading
    val readError = if (isImageExt) imageError else editorUi.readError
    val loadedContent = editorUi.content
    val isBinary = isImageExt || loadedContent?.isBinary == true
    val fileSize = loadedContent?.size ?: 0L
    val editMode = editorUi.editMode
    val saving = editorUi.saving
    val textContent = if (editMode) editorUi.draftText else loadedContent?.content.orEmpty()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Single-row Header + Icon Actions (zero overflow / wrap)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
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
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(cs.primaryContainer)
                                    .padding(horizontal = 7.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    text = fileLink.lineBadge,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.5.sp,
                                    color = cs.onPrimaryContainer,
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

                if (!isImageExt && !isBinary && loadedContent != null) {
                    if (isMarkdownExt && !editMode) {
                        ExpressiveIconButton(
                            icon = if (markdownPreview) Icons.Rounded.Code else Icons.Rounded.Visibility,
                            contentDescription = if (markdownPreview) "查看源码" else "Markdown 预览",
                            containerColor = if (markdownPreview) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (markdownPreview) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { markdownPreview = !markdownPreview },
                        )
                    }
                    if (!markdownPreview) {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Search,
                            contentDescription = "查找",
                            containerColor = if (searchOpen) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (searchOpen) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { searchOpen = !searchOpen },
                        )
                        ExpressiveIconButton(
                            icon = Icons.Rounded.WrapText,
                            contentDescription = "换行",
                            containerColor = if (wordWrap) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (wordWrap) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { wordWrap = !wordWrap },
                        )
                    }
                    if (editMode) {
                        ExpressiveIconButton(
                            icon = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = "撤销",
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { editorController.undo() },
                        )
                        ExpressiveIconButton(
                            icon = Icons.AutoMirrored.Rounded.Redo,
                            contentDescription = "重做",
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { editorController.redo() },
                        )
                    }
                }

                if (onAttachToChat != null) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Code,
                        contentDescription = "引用 @",
                        size = 34.dp,
                        iconSize = 18.dp,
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
                    )
                }
                if (!isImageExt && !isBinary && loadedContent != null) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = "复制",
                        size = 34.dp,
                        iconSize = 18.dp,
                        onClick = {
                            val latest = if (editMode) {
                                editorController.readTextOrNull() ?: editorUi.draftText
                            } else {
                                loadedContent.content
                            }
                            clipboard.setText(AnnotatedString(latest))
                            copyToast = "已复制"
                        },
                    )
                    if (editorUi.canEdit) {
                        if (editMode) {
                            ExpressiveIconButton(
                                icon = Icons.Rounded.Save,
                                contentDescription = "保存",
                                enabled = !saving && editorController.isAttached,
                                containerColor = cs.primaryContainer,
                                contentColor = cs.onPrimaryContainer,
                                size = 34.dp,
                                iconSize = 18.dp,
                                onClick = {
                                    val snapshot = editorController.readTextOrNull()
                                    scope.launch {
                                        copyToast = null
                                        fileEditor.save(snapshot)
                                    }
                                },
                            )
                        } else {
                            ExpressiveIconButton(
                                icon = Icons.Rounded.Edit,
                                contentDescription = "编辑",
                                size = 34.dp,
                                iconSize = 18.dp,
                                onClick = {
                                    markdownPreview = false
                                    copyToast = null
                                    fileEditor.enterEditMode()
                                },
                            )
                        }
                    }
                }
            }

            if (!editorUi.saveError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = editorUi.saveError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = fileEditor::clearSaveError) {
                            Text("知道了")
                        }
                    }
                }
            } else {
                val toastText = copyToast ?: editorUi.statusNotice
                if (!toastText.isNullOrBlank()) {
                    Text(
                        text = toastText,
                        style = MaterialTheme.typography.labelSmall,
                        color = SemanticColors.Emerald,
                    )
                }
            }

            when {
                isLoading -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        ExpressiveLoadingIndicator(size = 42.dp)
                    }
                }

                readError != null -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = readError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                previewBitmap != null -> {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        val zoomState = rememberZoomState()
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = cs.surfaceContainerLowest,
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
                                    .zoomable(zoomState)
                                    .padding(8.dp),
                            )
                        }
                    }
                }

                isBinary -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "二进制文件 (${formatByteSize(fileSize)})",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                markdownPreview && !editMode -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                        ) {
                            MarkdownMessage(
                                markdown = textContent,
                                codeFontFamily = codeFont,
                                baseCwd = baseCwd,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }

                else -> {
                    if (editorUi.readOnlyReason != null) {
                        Text(
                            text = editorUi.readOnlyReason.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = SemanticColors.Amber,
                        )
                    }
                    SoraCodeViewerEditor(
                        text = textContent,
                        fileNameOrLang = fileLink.fileName,
                        editable = editMode,
                        wordWrap = wordWrap,
                        searchVisible = searchOpen,
                        onCloseSearch = { searchOpen = false },
                        controller = editorController,
                        targetStartLine = fileLink.startLine,
                        targetEndLine = fileLink.endLine,
                        terminalFontFamily = preferences.terminalFontFamily,
                        customFontPath = preferences.customFontPath,
                        backgroundColor = cs.surfaceContainerLowest,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolCallDetailSheet(
    tool: ChatToolCallDto,
    baseCwd: String,
    codeFont: FontFamily,
    onDismiss: () -> Unit,
    onOpenFileLink: (ParsedFileLink) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var copiedMeta by remember(tool) { mutableStateOf(false) }
    var copiedOutput by remember(tool) { mutableStateOf(false) }
    var fullscreenTerminalOutput by remember(tool) { mutableStateOf<Pair<String, String>?>(null) }

    val presentation = remember(tool) { classifyToolPresentation(tool) }

    val fileLink = remember(presentation, baseCwd) {
        presentation.filePath?.let { rawPath ->
            val withRange = when {
                presentation.lineRangeStart != null && presentation.lineRangeEnd != null ->
                    "$rawPath#L${presentation.lineRangeStart}-L${presentation.lineRangeEnd}"
                presentation.lineRangeStart != null ->
                    "$rawPath#L${presentation.lineRangeStart}"
                else -> rawPath
            }
            parseFileLinkTarget(withRange, baseCwd)
        }
    }

    val isError = tool.status.equals("error", ignoreCase = true)
    val headerIcon = when (presentation.category) {
        ToolCategory.COMMAND -> Icons.Rounded.Terminal
        ToolCategory.EDIT -> Icons.Rounded.Edit
        ToolCategory.WRITE -> Icons.Rounded.Edit
        ToolCategory.READ -> Icons.Rounded.Description
        ToolCategory.SEARCH -> Icons.Rounded.Search
        ToolCategory.GENERIC -> Icons.Rounded.Build
    }
    val fileBaseName = presentation.filePath?.substringAfterLast('/')

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.86f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (isError) cs.errorContainer else cs.secondaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = headerIcon,
                        contentDescription = null,
                        tint = if (isError) cs.onErrorContainer else cs.onSecondaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = tool.name.ifBlank { "Tool" },
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (tool.status.isNotBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = if (isError) cs.errorContainer else cs.primaryContainer,
                            ) {
                                Text(
                                    text = when (tool.status.lowercase()) {
                                        "error" -> "异常"
                                        "running" -> "运行中"
                                        "done" -> "已完成"
                                        else -> "状态未知"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isError) cs.onErrorContainer else cs.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    if (tool.summary.isNotBlank()) {
                        Text(
                            text = tool.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                if (fileLink != null) {
                    FilledTonalButton(
                        onClick = {
                            onDismiss()
                            onOpenFileLink(fileLink)
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Icon(
                            Icons.Rounded.OpenInNew,
                            contentDescription = "打开文件",
                            modifier = Modifier.size(14.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("打开文件", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                // 1. Highlighted Command block (run_command / Bash / exec_command)
                if (!presentation.commandCode.isNullOrBlank()) {
                    RichCodeBlockCard(
                        code = presentation.commandCode,
                        language = "bash",
                        codeFontFamily = codeFont,
                        isDark = isDark,
                        headerLabel = "bash · 指令",
                    )
                }

                // 2. Highlighted GitHub-style Diff block (edit_file / Edit / patch)
                if (!presentation.diffText.isNullOrBlank()) {
                    DiffCodeCard(
                        code = presentation.diffText,
                        codeFontFamily = codeFont,
                        isDark = isDark,
                        headerLabel = if (!fileBaseName.isNullOrBlank()) "diff · $fileBaseName" else "diff",
                    )
                }

                // 3. Highlighted written file content (write_file / Write)
                if (!presentation.writtenCode.isNullOrBlank()) {
                    RichCodeBlockCard(
                        code = presentation.writtenCode,
                        language = presentation.fileLanguage,
                        codeFontFamily = codeFont,
                        isDark = isDark,
                        headerLabel = fileBaseName ?: presentation.fileLanguage ?: "write",
                    )
                }

                // 4. Structured metadata key/value rows (Path, StartLine, EndLine, query, pattern, etc.)
                if (presentation.metaPairs.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "参数详情",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.primary,
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = cs.surfaceContainerHigh,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            val raw = tool.inputDetail.ifBlank { tool.summary }
                                            clipboard.setText(AnnotatedString(raw))
                                            copiedMeta = true
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (copiedMeta) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = "复制参数",
                                            tint = if (copiedMeta) SemanticColors.Emerald else cs.onSurfaceVariant,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = if (copiedMeta) "已复制" else "复制",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (copiedMeta) SemanticColors.Emerald else cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                            SelectionContainer {
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    presentation.metaPairs.forEach { (k, v) ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.Top,
                                        ) {
                                            Text(
                                                text = k,
                                                fontFamily = codeFont,
                                                fontWeight = FontWeight.SemiBold,
                                                fontSize = 11.5.sp,
                                                color = cs.primary,
                                                modifier = Modifier.width(86.dp),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = v,
                                                fontFamily = codeFont,
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.5.sp,
                                                color = cs.onSurface,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (!presentation.fallbackRawInput.isNullOrBlank()) {
                    val fallbackText = presentation.fallbackRawInput
                    RichCodeBlockCard(
                        code = fallbackText,
                        language = if (fallbackText.trimStart().startsWith("{")) "json" else presentation.fileLanguage,
                        codeFontFamily = codeFont,
                        isDark = isDark,
                        headerLabel = "调用参数",
                    )
                }

                // 5. Highlighted Execution Output (syntax-highlighted code for read_file, DiffCard for diffs, semantic terminal highlight for commands)
                when (val out = presentation.output) {
                    is ToolOutputPresentation.Diff -> {
                        DiffCodeCard(
                            code = out.diffText,
                            codeFontFamily = codeFont,
                            isDark = isDark,
                            headerLabel = out.label,
                        )
                    }

                    is ToolOutputPresentation.HighlightedCode -> {
                        RichCodeBlockCard(
                            code = out.code,
                            language = out.language,
                            codeFontFamily = codeFont,
                            isDark = isDark,
                            startLineNumber = out.startLine,
                            headerLabel = out.label ?: out.language ?: "输出",
                        )
                    }

                    is ToolOutputPresentation.Terminal -> {
                        val highlightedOut = remember(out.text, isDark) {
                            highlightTerminalOutput(out.text, isDark)
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isError) cs.errorContainer.copy(alpha = 0.35f) else cs.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(
                                            if (isError) cs.errorContainer.copy(alpha = 0.55f)
                                            else cs.surfaceContainerLow.copy(alpha = 0.7f),
                                        )
                                        .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = if (isError) "执行输出（异常）" else "执行输出",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = if (isError) cs.error else cs.onSurfaceVariant,
                                    )
                                    out.exitCode?.let { code ->
                                        val okExit = code == 0
                                        Surface(
                                            shape = CircleShape,
                                            color = if (okExit) {
                                                if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg
                                            } else {
                                                cs.errorContainer
                                            },
                                        ) {
                                            Text(
                                                text = "exit $code",
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = if (okExit) SemanticColors.Emerald else cs.error,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    Spacer(Modifier.weight(1f))
                                    IconButton(
                                        onClick = {
                                            fullscreenTerminalOutput = (tool.name.ifBlank { "输出" }) to out.text
                                        },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.OpenInFull,
                                            contentDescription = "全屏查看输出",
                                            tint = cs.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(out.text))
                                            copiedOutput = true
                                        },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (copiedOutput) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = "复制输出",
                                            tint = if (copiedOutput) SemanticColors.Emerald else cs.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                ) {
                                    SelectionContainer {
                                        Text(
                                            text = highlightedOut,
                                            fontFamily = codeFont,
                                            fontSize = 11.5.sp,
                                            lineHeight = 16.8.sp,
                                            color = cs.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    null -> {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = cs.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "该步骤暂无捕获到输出内容（部分历史或精简日志不含返回体）",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    fullscreenTerminalOutput?.let { (title, content) ->
        FullscreenCodeDialog(
            title = title,
            code = content,
            language = presentation.fileLanguage ?: "bash",
            onDismiss = { fullscreenTerminalOutput = null },
        )
    }
}
