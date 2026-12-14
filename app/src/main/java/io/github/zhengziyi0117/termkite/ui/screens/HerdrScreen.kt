package io.github.zhengziyi0117.termkite.ui.screens

import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AttachFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.ChatAttachment
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrItemDto
import io.github.zhengziyi0117.termkite.ui.components.AttachmentActionSheet
import io.github.zhengziyi0117.termkite.ui.components.ChatContextSheet
import io.github.zhengziyi0117.termkite.ui.components.ChatRemoteFileViewerSheet
import io.github.zhengziyi0117.termkite.ui.components.MarkdownMessage
import io.github.zhengziyi0117.termkite.ui.components.ModeControlSheet
import io.github.zhengziyi0117.termkite.ui.components.ModelPickerSheet
import io.github.zhengziyi0117.termkite.ui.components.NativeInteractiveMenuCard
import io.github.zhengziyi0117.termkite.ui.components.ParsedFileLink
import io.github.zhengziyi0117.termkite.ui.components.RemoteFilePickerSheet
import io.github.zhengziyi0117.termkite.ui.components.SlashCommandSheet
import io.github.zhengziyi0117.termkite.ui.components.SlashCommandSpec
import io.github.zhengziyi0117.termkite.ui.components.buildAgentLaunchCommand
import io.github.zhengziyi0117.termkite.ui.components.formatByteSize
import io.github.zhengziyi0117.termkite.ui.components.formatTokenCount
import io.github.zhengziyi0117.termkite.ui.components.looksLikeFilePath
import io.github.zhengziyi0117.termkite.ui.components.mergeSlashCommands
import io.github.zhengziyi0117.termkite.ui.components.parseFileLinkTarget
import io.github.zhengziyi0117.termkite.ui.components.permissionModeDisplay
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun HerdrScreen(
    sessions: List<ActiveSession>,
    selectedSessionId: Long?,
    dashboards: Map<Long, HerdrDashboardDto>,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onSelectHostSession: (Long) -> Unit,
    onAttachRawTerminal: (ActiveSession, targetId: String?) -> Unit,
    onInstallHerdr: (ActiveSession) -> Unit,
    onOpenHosts: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val scope = rememberCoroutineScope()

    val liveByHost = remember(sessions) {
        sessions.filter { it.connected }.distinctBy { it.hostId }
    }
    val currentSession = remember(liveByHost, selectedSessionId) {
        liveByHost.find { it.sessionId == selectedSessionId } ?: liveByHost.firstOrNull()
    }

    var activeChatItem by remember(currentSession?.sessionId) { mutableStateOf<HerdrItemDto?>(null) }
    var loading by remember { mutableStateOf(false) }
    var filterMode by remember { mutableStateOf("all") }
    var showNewChatDialog by remember { mutableStateOf(false) }
    var prefillNewChatCwd by remember { mutableStateOf("") }
    var prefillNewChatAgent by remember { mutableStateOf<String?>(null) }
    var prefillNewChatPerm by remember { mutableStateOf<AiPermissionMode?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Keep Herdr Core dashboard synced automatically in the background.
    LaunchedEffect(currentSession?.sessionId) {
        val sid = currentSession?.sessionId ?: return@LaunchedEffect
        loading = true
        sessionManager.refreshHerdrDashboard(sid)
        loading = false
        while (isActive) {
            delay(3_000)
            sessionManager.refreshHerdrDashboard(sid)
        }
    }

    if (liveByHost.isEmpty() || currentSession == null) {
        EmptyHerdrNoHostCard(onOpenHosts = onOpenHosts)
        return
    }

    // If user opened a conversation, show full-screen ChatGPT-like AI Chat view!
    val openedItem = activeChatItem
    if (openedItem != null) {
        val latestItem = dashboards[currentSession.sessionId]?.items?.find { it.id == openedItem.id } ?: openedItem
        BackHandler { activeChatItem = null }
        HerdrAiChatView(
            session = currentSession,
            item = latestItem,
            preferences = preferences,
            sessionManager = sessionManager,
            onBack = { activeChatItem = null },
            onOpenRawTerminal = { onAttachRawTerminal(currentSession, latestItem.id) },
            onKillConversation = {
                scope.launch {
                    sessionManager.killHerdrItem(currentSession.sessionId, latestItem.id)
                    activeChatItem = null
                }
            },
            onStartNewYoloSession = { agentId, cwd ->
                activeChatItem = null
                prefillNewChatAgent = agentId
                prefillNewChatCwd = cwd
                prefillNewChatPerm = AiPermissionMode.YOLO
                showNewChatDialog = true
            },
        )
        return
    }

    val dashboard = dashboards[currentSession.sessionId]
    val probe = currentSession.herdr

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(cs.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = cs.onTertiaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Herdr AI",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onBackground,
                )
                Text(
                    text = "原生对话式 AI 协作 · 免看终端直连 Herdr / Core",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            IconButton(
                onClick = {
                    scope.launch {
                        loading = true
                        sessionManager.refreshHerdr(currentSession.sessionId)
                        sessionManager.refreshHerdrDashboard(currentSession.sessionId)
                        loading = false
                    }
                },
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = cs.onSurfaceVariant)
                }
            }
            if (probe.installed || dashboard?.running == true) {
                FilledTonalIconButton(onClick = { showNewChatDialog = true }) {
                    Icon(Icons.Rounded.Add, contentDescription = "New AI Chat")
                }
            }
        }

        if (liveByHost.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                items(liveByHost, key = { it.sessionId }) { s ->
                    FilterChip(
                        selected = s.sessionId == currentSession.sessionId,
                        onClick = {
                            filterMode = "all"
                            onSelectHostSession(s.sessionId)
                        },
                        label = { Text(s.label.removeSuffix(" · Herdr")) },
                    )
                }
            }
        }

        AnimatedVisibility(visible = statusBanner != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { statusBanner = null }) { Text("关闭", fontSize = 12.sp) }
                }
            }
        }

        if (!probe.installed && dashboard?.running != true) {
            HerdrCoreInstallCard(
                session = currentSession,
                onInstall = { onInstallHerdr(currentSession) },
                onRetry = {
                    scope.launch {
                        loading = true
                        sessionManager.refreshHerdr(currentSession.sessionId)
                        sessionManager.refreshHerdrDashboard(currentSession.sessionId)
                        loading = false
                    }
                },
            )
            return
        }

        val allItems = dashboard?.items.orEmpty()
        val agentCount = allItems.count { it.isAgent }
        val workingCount = allItems.count { it.status == "working" }
        val waitingCount = allItems.count { it.status == "waiting" }

        val visibleItems = remember(allItems, filterMode) {
            when (filterMode) {
                "all" -> allItems
                "agents" -> allItems.filter { it.isAgent }
                else -> allItems.filter { it.workspace == filterMode }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Compact Telemetry Strip
            item(key = "telemetry") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainer,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (dashboard?.running == true) SemanticColors.Emerald else SemanticColors.Amber),
                            )
                            Text(
                                text = currentSession.label.removeSuffix(" · Herdr"),
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            BadgePill(
                                text = dashboard?.version?.ifBlank { null } ?: probe.version.ifBlank { "Herdr" },
                                containerColor = cs.tertiaryContainer,
                                contentColor = cs.onTertiaryContainer,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricTile("AI 对话", "$agentCount", SemanticColors.Violet, Modifier.weight(1f))
                            MetricTile("思考中", "$workingCount", SemanticColors.Emerald, Modifier.weight(1f))
                            MetricTile("待确认", "$waitingCount", SemanticColors.Amber, Modifier.weight(1f))
                            MetricTile("总会话", "${allItems.size}", cs.primary, Modifier.weight(1f))
                        }
                        if (!dashboard?.note.isNullOrBlank()) {
                            Text(
                                text = dashboard?.note.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Filter Pills
            if (allItems.isNotEmpty()) {
                item(key = "filters") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = filterMode == "all",
                            onClick = { filterMode = "all" },
                            label = { Text("全部 (${allItems.size})") },
                        )
                        if (agentCount > 0) {
                            FilterChip(
                                selected = filterMode == "agents",
                                onClick = { filterMode = "agents" },
                                leadingIcon = {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                },
                                label = { Text("仅 AI ($agentCount)") },
                            )
                        }
                        dashboard?.workspaces.orEmpty().forEach { ws ->
                            FilterChip(
                                selected = filterMode == ws,
                                onClick = { filterMode = ws },
                                label = { Text(ws) },
                            )
                        }
                    }
                }
            }

            if (visibleItems.isEmpty()) {
                item(key = "empty_chats") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(cs.tertiaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = cs.onTertiaryContainer,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Text("开始你的第一个 AI 对话", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "直接启动远端 Claude Code / Codex / OpenCode，像使用 ChatGPT 一样自然对话、查看代码与审批操作，全程不用看终端。",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            Button(
                                onClick = { showNewChatDialog = true },
                                shape = RoundedCornerShape(12.dp),
                            ) {
                                Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("新建 AI 对话")
                            }
                        }
                    }
                }
            } else {
                items(visibleItems, key = { it.id }) { item ->
                    ConversationListCard(
                        item = item,
                        isDark = isDark,
                        onOpenChat = { activeChatItem = item },
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }

        if (showNewChatDialog) {
            NewAiChatDialog(
                sessionId = currentSession.sessionId,
                preferences = preferences,
                sessionManager = sessionManager,
                initialAgent = prefillNewChatAgent,
                initialPermissionMode = prefillNewChatPerm,
                initialCwd = prefillNewChatCwd,
                onDismiss = {
                    showNewChatDialog = false
                    prefillNewChatAgent = null
                    prefillNewChatPerm = null
                    prefillNewChatCwd = ""
                },
                onStart = { name, cmd, cwd, openingPrompt ->
                    showNewChatDialog = false
                    prefillNewChatAgent = null
                    prefillNewChatPerm = null
                    prefillNewChatCwd = ""
                    scope.launch {
                        sessionManager.runHerdrItem(currentSession.sessionId, name, cmd, cwd)
                            .onSuccess { createdId ->
                                val fresh = sessionManager.refreshHerdrDashboard(currentSession.sessionId).getOrNull()
                                val found = fresh?.items?.find { it.id == createdId }
                                if (found != null) {
                                    activeChatItem = found
                                    if (openingPrompt.isNotBlank()) {
                                        delay(1_200)
                                        sessionManager.sendHerdrInput(currentSession.sessionId, found.id, openingPrompt, true)
                                    }
                                } else {
                                    statusBanner = "已启动 $name ($createdId)"
                                }
                            }
                            .onFailure { err ->
                                statusBanner = "启动失败：${err.message}"
                            }
                    }
                },
            )
        }
    }
}

@Composable
private fun ConversationListCard(
    item: HerdrItemDto,
    isDark: Boolean,
    onOpenChat: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val (statusLabel, statusColor, statusBg) = statusBadgeStyle(item.status, item.exitCode, isDark, cs.onSurfaceVariant, cs.surfaceContainerHigh)
    val borderColor = when (item.status) {
        "waiting" -> SemanticColors.Amber.copy(alpha = 0.7f)
        "working" -> SemanticColors.Emerald.copy(alpha = 0.45f)
        else -> cs.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenChat),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (item.isAgent) {
                            if (isDark) SemanticColors.VioletDarkBg else SemanticColors.VioletLightBg
                        } else {
                            cs.surfaceContainerHigh
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (item.isAgent) Icons.Rounded.AutoAwesome else Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = if (item.isAgent) SemanticColors.Violet else cs.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = item.title.ifBlank { item.id },
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    BadgePill(statusLabel, statusBg, statusColor)
                }

                if (item.statusMessage.isNotBlank()) {
                    Text(
                        text = item.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (item.agentKind.isNotBlank()) {
                        BadgePill(
                            text = item.agentKind,
                            containerColor = if (isDark) SemanticColors.VioletDarkBg else SemanticColors.VioletLightBg,
                            contentColor = SemanticColors.Violet,
                        )
                    }
                    if (item.cwd.isNotBlank()) {
                        Icon(
                            Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = item.cwd,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HerdrAiChatView(
    session: ActiveSession,
    item: HerdrItemDto,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onBack: () -> Unit,
    onOpenRawTerminal: () -> Unit,
    onKillConversation: () -> Unit,
    onStartNewYoloSession: (agentId: String, cwd: String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    var chatSnapshot by remember(item.id) { mutableStateOf<HerdrChatSnapshotDto?>(null) }
    var capabilities by remember(item.id) { mutableStateOf<AgentCapabilitiesDto?>(null) }
    var loadingCapabilities by remember(item.id) { mutableStateOf(false) }
    var optimisticUserMsg by remember(item.id) { mutableStateOf<String?>(null) }
    var composerText by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var uploadingAttachment by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var pendingAttachments by remember(item.id) { mutableStateOf<List<ChatAttachment>>(emptyList()) }

    var showRawPeek by remember { mutableStateOf(false) }
    var showContextSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showModeSheet by remember { mutableStateOf(false) }
    var showSlashSheet by remember { mutableStateOf(false) }
    var showAttachmentSheet by remember { mutableStateOf(false) }
    var showRemoteFileSheet by remember { mutableStateOf(false) }
    var previewFileLink by remember { mutableStateOf<ParsedFileLink?>(null) }

    val codeFont = remember(preferences.terminalFontFamily, preferences.customFontPath) {
        when (preferences.terminalFontFamily) {
            TerminalFontFamily.JETBRAINS_MONO -> runCatching {
                FontFamily(Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf"))
            }.getOrElse { FontFamily.Monospace }
            TerminalFontFamily.CUSTOM -> preferences.customFontPath
                ?.takeIf { File(it).isFile }
                ?.let { runCatching { FontFamily(Typeface.createFromFile(it)) }.getOrNull() }
                ?: FontFamily.Monospace
            TerminalFontFamily.SYSTEM_MONO -> FontFamily.Monospace
        }
    }

    suspend fun pollChat() {
        sessionManager.fetchHerdrChatSnapshot(session.sessionId, item.id)
            .onSuccess { snap ->
                chatSnapshot = snap
                val pending = optimisticUserMsg
                if (pending != null && snap.messages.any { it.role == "user" && it.text.contains(pending.take(24)) }) {
                    optimisticUserMsg = null
                }
            }
    }

    fun dispatchPrompt(promptText: String, showOptimistic: Boolean = true) {
        val clean = promptText.trim()
        if (clean.isEmpty()) return
        if (showOptimistic) {
            optimisticUserMsg = clean
        }
        scope.launch {
            sending = true
            sessionManager.sendHerdrInput(session.sessionId, item.id, clean, true)
                .onFailure { err ->
                    uploadError = "发送失败：${err.message}"
                }
            delay(500)
            pollChat()
            sending = false
        }
    }

    fun applySlashSpec(spec: SlashCommandSpec) {
        if (spec.command == "/model") {
            showModelSheet = true
            return
        }
        if (spec.immediate) {
            composerText = ""
            dispatchPrompt(spec.command, showOptimistic = true)
        } else {
            composerText = "${spec.command} "
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                uploadingAttachment = true
                uploadError = null
                sessionManager.sftpUploadChatAttachment(session.sessionId, uri, isImageHint = true)
                    .onSuccess { att -> pendingAttachments = pendingAttachments + att }
                    .onFailure { err -> uploadError = "图片上传失败：${err.message}" }
                uploadingAttachment = false
            }
        }
    }

    val localFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                uploadingAttachment = true
                uploadError = null
                sessionManager.sftpUploadChatAttachment(session.sessionId, uri, isImageHint = false)
                    .onSuccess { att -> pendingAttachments = pendingAttachments + att }
                    .onFailure { err -> uploadError = "文件上传失败：${err.message}" }
                uploadingAttachment = false
            }
        }
    }

    LaunchedEffect(item.id) {
        pollChat()
        while (isActive) {
            delay(1_500)
            pollChat()
        }
    }

    val liveStatus = chatSnapshot?.status ?: item.status
    val agentName = (chatSnapshot?.agentKind?.ifBlank { null } ?: item.agentKind.ifBlank { null } ?: "AI 助手")
    val contextInfo = chatSnapshot?.context ?: ChatContextInfoDto(cwd = item.cwd)
    val effectiveCwd = contextInfo.cwd.ifBlank { item.cwd }
    val effectivePermissionMode = contextInfo.permissionMode.ifBlank { capabilities?.defaultPermissionMode.orEmpty() }
    val (permBadge, _, permAccent) = permissionModeDisplay(effectivePermissionMode)

    fun refreshCapabilities(force: Boolean) {
        scope.launch {
            loadingCapabilities = true
            sessionManager.discoverHerdrAgentCapabilities(
                sessionId = session.sessionId,
                agentKind = agentName,
                cwd = effectiveCwd,
                forceRefresh = force,
            ).onSuccess { capabilities = it }
            loadingCapabilities = false
        }
    }

    LaunchedEffect(item.id, agentName, effectiveCwd) {
        if (capabilities == null) {
            loadingCapabilities = true
            sessionManager.discoverHerdrAgentCapabilities(
                sessionId = session.sessionId,
                agentKind = agentName,
                cwd = effectiveCwd,
                forceRefresh = false,
            ).onSuccess { capabilities = it }
            loadingCapabilities = false
        }
    }

    val allSlashCommands = remember(agentName, capabilities) {
        mergeSlashCommands(agentName, capabilities?.commands.orEmpty())
    }
    val inlineSlashMatches = remember(composerText, allSlashCommands) {
        val trimmed = composerText.trimStart()
        if (trimmed.startsWith("/") && !trimmed.contains('\n') && !trimmed.contains(' ')) {
            val q = trimmed.lowercase()
            allSlashCommands.filter { it.command.lowercase().startsWith(q) || it.command.lowercase().contains(q) }.take(6)
        } else {
            emptyList()
        }
    }

    val messages = remember(chatSnapshot, optimisticUserMsg) {
        val base = chatSnapshot?.messages.orEmpty()
        val pending = optimisticUserMsg
        if (pending != null) {
            base + ChatMessageDto(id = "optimistic-user", role = "user", text = pending)
        } else {
            base
        }
    }

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    val (statusLabel, statusColor, statusBg) = statusBadgeStyle(liveStatus, item.exitCode, isDark, cs.onSurfaceVariant, cs.surfaceContainerHigh)
    val contextPct = contextInfo.contextPercent.coerceIn(-1, 100)
    val contextAccent = when {
        contextPct >= 85 -> cs.error
        contextPct >= 60 -> SemanticColors.Amber
        contextPct >= 0 -> SemanticColors.Emerald
        else -> cs.onSurfaceVariant
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background)
            .imePadding(),
    ) {
        // ChatGPT-style Top Bar
        Surface(
            color = cs.surfaceContainerLow,
            tonalElevation = 1.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = item.title.ifBlank { agentName },
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false),
                            )
                            BadgePill(statusLabel, statusBg, statusColor)
                        }
                        Text(
                            text = item.cwd.ifBlank { "$agentName · ${item.id}" },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { showRawPeek = true }) {
                        Icon(
                            Icons.Rounded.Code,
                            contentDescription = "Raw output peek",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    IconButton(onClick = onKillConversation) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "End conversation",
                            tint = cs.error,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }

                // Compact Model + Context + Slash Command Telemetry Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(start = 12.dp, end = 12.dp, bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Model Selector Pill
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.clickable { showModelSheet = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Tune,
                                contentDescription = null,
                                tint = SemanticColors.Violet,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = contextInfo.model.ifBlank { "选择模型" },
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Icon(
                                Icons.Rounded.KeyboardArrowDown,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }

                    // Context Window Pill
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (contextPct >= 60) contextAccent.copy(alpha = 0.6f) else cs.outlineVariant,
                        ),
                        modifier = Modifier.clickable { showContextSheet = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Memory,
                                contentDescription = null,
                                tint = contextAccent,
                                modifier = Modifier.size(13.dp),
                            )
                            val ctxLabel = when {
                                contextPct >= 0 && contextInfo.contextTokens > 0 ->
                                    "上下文 $contextPct% · ${formatTokenCount(contextInfo.contextTokens)}"
                                contextPct >= 0 -> "上下文 $contextPct%"
                                contextInfo.contextTokens > 0 -> "上下文 ${formatTokenCount(contextInfo.contextTokens)}"
                                else -> "上下文"
                            }
                            Text(
                                text = ctxLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurface,
                            )
                        }
                    }

                    // Permission / Mode Pill
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(
                            1.dp,
                            if (effectivePermissionMode.isNotBlank()) permAccent.copy(alpha = 0.6f) else cs.outlineVariant,
                        ),
                        modifier = Modifier.clickable { showModeSheet = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Security,
                                contentDescription = null,
                                tint = permAccent,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = permBadge,
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurface,
                            )
                        }
                    }

                    // Slash Command Palette Pill
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = cs.primaryContainer.copy(alpha = 0.65f),
                        modifier = Modifier.clickable { showSlashSheet = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Bolt,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = "/ 命令",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onPrimaryContainer,
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))

        // Message Feed (Pure ChatGPT / Claude Style!)
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (messages.isEmpty()) {
                item(key = "chat_welcome") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(cs.tertiaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = cs.onTertiaryContainer,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Text(
                            text = "已连接到 $agentName",
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                        )
                        Text(
                            text = "在下方直接发送问题或开发任务，对话内容会以原生格式实时呈现在这里。",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            } else {
                items(messages, key = { it.id }) { msg ->
                    if (msg.role == "user") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(
                                    topStart = 20.dp,
                                    topEnd = 20.dp,
                                    bottomStart = 20.dp,
                                    bottomEnd = 6.dp,
                                ),
                                color = cs.primaryContainer,
                                modifier = Modifier.widthIn(max = 310.dp),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = msg.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onPrimaryContainer,
                                        lineHeight = 21.sp,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                    } else {
                        AssistantChatTurn(
                            agentName = agentName,
                            message = msg,
                            codeFont = codeFont,
                            baseCwd = effectiveCwd,
                            isDark = isDark,
                            onOpenFileLink = { link -> previewFileLink = link },
                        )
                    }
                }
            }

            if (liveStatus == "working") {
                item(key = "thinking_indicator") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(vertical = 4.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = SemanticColors.Emerald,
                        )
                        Text(
                            text = chatSnapshot?.statusMessage?.ifBlank { null } ?: "$agentName 正在思考与执行…",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Native Interactive TUI Menu Card (for /model, /resume, ask_question, approval menus!)
        val activeInteractive = chatSnapshot?.interactivePrompt
        AnimatedVisibility(visible = activeInteractive != null) {
            if (activeInteractive != null) {
                NativeInteractiveMenuCard(
                    prompt = activeInteractive,
                    onSelectOption = { targetIdx ->
                        scope.launch {
                            val delta = targetIdx - activeInteractive.selectedIndex
                            val keys = buildList {
                                if (delta > 0) repeat(delta) { add("down") }
                                else if (delta < 0) repeat(-delta) { add("up") }
                                add("enter")
                            }
                            sessionManager.sendHerdrKeys(session.sessionId, item.id, keys)
                            delay(350)
                            pollChat()
                        }
                    },
                    onCancelEsc = {
                        scope.launch {
                            sessionManager.sendHerdrKeys(session.sessionId, item.id, listOf("esc"))
                            delay(250)
                            pollChat()
                        }
                    },
                )
            }
        }

        // One-Tap Approval Card when Agent asks for permission (only if no richer TUI menu detected)!
        AnimatedVisibility(visible = liveStatus == "waiting" && activeInteractive == null) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg,
                border = BorderStroke(1.dp, SemanticColors.Amber.copy(alpha = 0.6f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = chatSnapshot?.statusMessage?.ifBlank { null } ?: "$agentName 正在等待你的确认或授权",
                        style = MaterialTheme.typography.labelLarge,
                        color = SemanticColors.Amber,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    sessionManager.sendHerdrKeys(session.sessionId, item.id, listOf("y", "Enter"))
                                    delay(300)
                                    pollChat()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("允许 (y)", fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    sessionManager.sendHerdrKeys(session.sessionId, item.id, listOf("n", "Enter"))
                                    delay(300)
                                    pollChat()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("拒绝 (n)", fontSize = 12.5.sp)
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    sessionManager.sendHerdrKeys(session.sessionId, item.id, listOf("Enter"))
                                    delay(300)
                                    pollChat()
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("回车", fontSize = 12.5.sp)
                        }
                    }
                }
            }
        }

        // Inline Upload/Send Error Banner
        AnimatedVisibility(visible = uploadError != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = uploadError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { uploadError = null }, modifier = Modifier.size(24.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", modifier = Modifier.size(15.dp), tint = cs.onErrorContainer)
                    }
                }
            }
        }

        // Live Inline Slash Command Suggestions when typing "/"
        AnimatedVisibility(visible = inlineSlashMatches.isNotEmpty()) {
            Surface(
                color = cs.surfaceContainer,
                tonalElevation = 3.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.6f))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(inlineSlashMatches, key = { it.command }) { spec ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = cs.surfaceContainerHigh,
                                border = BorderStroke(1.dp, cs.outlineVariant),
                                modifier = Modifier.clickable { applySlashSpec(spec) },
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                                    ) {
                                        Text(
                                            text = spec.command,
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.SemiBold,
                                            fontSize = 12.sp,
                                            color = cs.primary,
                                        )
                                        Text(
                                            text = spec.title,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurface,
                                        )
                                    }
                                    Text(
                                        text = spec.description,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Pending Attachments Preview Strip (Images with real thumbnails, uploaded files, @remote refs)
        AnimatedVisibility(visible = uploadingAttachment || pendingAttachments.isNotEmpty()) {
            Surface(
                color = cs.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (uploadingAttachment) {
                            item(key = "uploading_spinner") {
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = cs.primaryContainer,
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = cs.onPrimaryContainer,
                                        )
                                        Text(
                                            text = "正在上传到远端主机…",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onPrimaryContainer,
                                        )
                                    }
                                }
                            }
                        }
                        items(pendingAttachments, key = { it.id }) { att ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = cs.surfaceContainerHigh,
                                border = BorderStroke(1.dp, cs.outlineVariant),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                ) {
                                    val thumb = att.thumbnail
                                    if (att.isImage && thumb != null) {
                                        Image(
                                            bitmap = thumb.asImageBitmap(),
                                            contentDescription = att.displayName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(RoundedCornerShape(8.dp)),
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (att.isRemoteRef) cs.tertiaryContainer else cs.secondaryContainer),
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                imageVector = if (att.isRemoteRef) Icons.Rounded.Code else Icons.Rounded.Description,
                                                contentDescription = null,
                                                tint = if (att.isRemoteRef) cs.onTertiaryContainer else cs.onSecondaryContainer,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.widthIn(max = 150.dp)) {
                                        Text(
                                            text = if (att.isRemoteRef) "@${att.displayName}" else att.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = if (att.isRemoteRef) "项目文件" else formatByteSize(att.sizeBytes),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontSize = 10.sp,
                                            color = cs.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(
                                        onClick = { pendingAttachments = pendingAttachments.filterNot { it.id == att.id } },
                                        modifier = Modifier.size(22.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Remove attachment",
                                            modifier = Modifier.size(14.dp),
                                            tint = cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // ChatGPT-style Bottom Composer with Image Upload, Attachments & Slash Commands
        Surface(
            color = cs.surfaceContainerLow,
            tonalElevation = 2.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                IconButton(
                    onClick = { showAttachmentSheet = true },
                    modifier = Modifier.size(42.dp),
                ) {
                    Icon(
                        Icons.Rounded.Add,
                        contentDescription = "Add attachment",
                        tint = cs.onSurfaceVariant,
                    )
                }

                IconButton(
                    onClick = { imagePickerLauncher.launch("image/*") },
                    modifier = Modifier.size(40.dp),
                ) {
                    Icon(
                        Icons.Rounded.PhotoLibrary,
                        contentDescription = "Upload image",
                        tint = cs.primary,
                        modifier = Modifier.size(21.dp),
                    )
                }

                OutlinedTextField(
                    value = composerText,
                    onValueChange = { composerText = it },
                    placeholder = { Text("给 $agentName 发消息，或输入 / 命令…") },
                    maxLines = 5,
                    shape = RoundedCornerShape(22.dp),
                    modifier = Modifier.weight(1f),
                )

                val canSend = !sending && !uploadingAttachment && (composerText.isNotBlank() || pendingAttachments.isNotEmpty())
                if (liveStatus == "working" && composerText.isBlank() && pendingAttachments.isEmpty()) {
                    FilledIconButton(
                        onClick = {
                            scope.launch {
                                sessionManager.sendHerdrKeys(session.sessionId, item.id, listOf("C-c"))
                                delay(300)
                                pollChat()
                            }
                        },
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = cs.errorContainer,
                            contentColor = cs.onErrorContainer,
                        ),
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = "Stop")
                    }
                } else {
                    FilledIconButton(
                        enabled = canSend,
                        onClick = {
                            val rawText = composerText.trim()
                            val atts = pendingAttachments
                            val composed = buildString {
                                val remoteRefs = atts.filter { it.isRemoteRef }
                                val uploaded = atts.filterNot { it.isRemoteRef }
                                if (remoteRefs.isNotEmpty()) {
                                    append(remoteRefs.joinToString(" ") { "@${it.displayName}" })
                                    append("\n")
                                }
                                if (rawText.isNotEmpty()) {
                                    append(rawText)
                                } else if (uploaded.any { it.isImage }) {
                                    append("请查看以下图片并分析：")
                                } else if (uploaded.isNotEmpty()) {
                                    append("请查看以下附件文件：")
                                }
                                if (uploaded.isNotEmpty()) {
                                    append("\n")
                                    uploaded.forEach { u ->
                                        val tag = if (u.isImage) "[图片]" else "[附件]"
                                        append("$tag ${u.remotePath}\n")
                                    }
                                }
                            }.trim()

                            if (composed.isEmpty()) return@FilledIconButton
                            composerText = ""
                            pendingAttachments = emptyList()
                            dispatchPrompt(composed, showOptimistic = true)
                        },
                        modifier = Modifier.size(44.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send")
                    }
                }
            }
        }
    }

    // Context Window & Session Telemetry Sheet
    if (showContextSheet) {
        ChatContextSheet(
            agentName = agentName,
            source = chatSnapshot?.source ?: "herdr",
            contextInfo = contextInfo,
            onDismiss = { showContextSheet = false },
            onRunSlashCommand = { cmd -> dispatchPrompt(cmd, showOptimistic = true) },
            onOpenRemoteFilePicker = { showRemoteFileSheet = true },
            onOpenModelPicker = { showModelSheet = true },
        )
    }

    // Model Switcher Sheet (with live discovered remote host models!)
    if (showModelSheet) {
        ModelPickerSheet(
            agentName = agentName,
            activeModel = contextInfo.model.ifBlank { capabilities?.defaultModel.orEmpty() },
            discoveredLive = capabilities?.models.orEmpty(),
            transcriptModels = contextInfo.availableModels,
            loadingCapabilities = loadingCapabilities,
            onRefreshCapabilities = { refreshCapabilities(force = true) },
            onDismiss = { showModelSheet = false },
            onSelectModelCommand = { cmd -> dispatchPrompt(cmd, showOptimistic = true) },
        )
    }

    // Permission & Collaboration Mode Control Sheet
    if (showModeSheet) {
        ModeControlSheet(
            agentName = agentName,
            currentPermissionMode = effectivePermissionMode,
            onDismiss = { showModeSheet = false },
            onSendKeys = { keys ->
                scope.launch {
                    sessionManager.sendHerdrKeys(session.sessionId, item.id, keys)
                    delay(350)
                    pollChat()
                }
            },
            onSendCommand = { cmd -> dispatchPrompt(cmd, showOptimistic = true) },
            onStartNewYoloSession = {
                val normalized = when {
                    agentName.contains("claude", ignoreCase = true) -> "claude"
                    agentName.contains("codex", ignoreCase = true) -> "codex"
                    agentName.contains("opencode", ignoreCase = true) -> "opencode"
                    else -> "agy"
                }
                onStartNewYoloSession(normalized, effectiveCwd)
            },
        )
    }

    // Slash Command Palette Sheet (merged remote commands/skills + built-in CLI commands!)
    if (showSlashSheet) {
        SlashCommandSheet(
            agentName = agentName,
            commands = allSlashCommands,
            loadingCapabilities = loadingCapabilities,
            onRefreshCapabilities = { refreshCapabilities(force = true) },
            onDismiss = { showSlashSheet = false },
            onSelectCommand = { spec -> applySlashSpec(spec) },
        )
    }

    // Attachment Action Sheet (+ button)
    if (showAttachmentSheet) {
        AttachmentActionSheet(
            onDismiss = { showAttachmentSheet = false },
            onPickImage = { imagePickerLauncher.launch("image/*") },
            onPickLocalFile = { localFileLauncher.launch(arrayOf("*/*")) },
            onPickRemoteFile = { showRemoteFileSheet = true },
        )
    }

    // Remote Project File Picker Sheet (@file context reference)
    if (showRemoteFileSheet) {
        RemoteFilePickerSheet(
            sessionId = session.sessionId,
            baseCwd = contextInfo.cwd.ifBlank { item.cwd },
            sessionManager = sessionManager,
            onDismiss = { showRemoteFileSheet = false },
            onSelectRemoteFile = { relPath, fullPath, size ->
                val ref = ChatAttachment(
                    id = "ref_${System.currentTimeMillis()}_${relPath.hashCode()}",
                    displayName = relPath,
                    remotePath = fullPath,
                    sizeBytes = size,
                    isImage = false,
                    isRemoteRef = true,
                )
                if (pendingAttachments.none { it.remotePath == fullPath }) {
                    pendingAttachments = pendingAttachments + ref
                }
            },
        )
    }

    // Native SFTP Remote File / Image Viewer (opened when tapping any file:// link, file path, or tool chip!)
    previewFileLink?.let { fileLink ->
        ChatRemoteFileViewerSheet(
            sessionId = session.sessionId,
            fileLink = fileLink,
            baseCwd = effectiveCwd,
            codeFont = codeFont,
            sessionManager = sessionManager,
            onDismiss = { previewFileLink = null },
            onAttachToChat = { relPath, fullPath, size ->
                val ref = ChatAttachment(
                    id = "ref_${System.currentTimeMillis()}_${relPath.hashCode()}",
                    displayName = relPath,
                    remotePath = fullPath,
                    sizeBytes = size,
                    isImage = false,
                    isRemoteRef = true,
                )
                if (pendingAttachments.none { it.remotePath == fullPath }) {
                    pendingAttachments = pendingAttachments + ref
                }
            },
        )
    }

    // Optional Raw Output Peek Sheet (only opened if user explicitly taps the `</>` icon!)
    if (showRawPeek) {
        val termTheme = remember(preferences.terminalThemeId) { TerminalThemes.byId(preferences.terminalThemeId) }
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showRawPeek = false },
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column {
                        Text("原始输出快照", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "数据源：${chatSnapshot?.source ?: "herdr-core"}",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            showRawPeek = false
                            onOpenRawTerminal()
                        },
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("原始终端", fontSize = 12.sp)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(termTheme.background),
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(bottom = 16.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                    ) {
                        SelectionContainer {
                            Text(
                                text = chatSnapshot?.rawTail?.ifBlank { "(暂无输出)" } ?: "(暂无输出)",
                                fontFamily = codeFont,
                                fontSize = 11.5.sp,
                                lineHeight = 17.sp,
                                color = Color(termTheme.foreground),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AssistantChatTurn(
    agentName: String,
    message: ChatMessageDto,
    codeFont: FontFamily,
    baseCwd: String,
    isDark: Boolean,
    onOpenFileLink: (ParsedFileLink) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var thinkingExpanded by remember(message.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Assistant Header
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (isDark) SemanticColors.VioletDarkBg else SemanticColors.VioletLightBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = SemanticColors.Violet,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = agentName,
                style = MaterialTheme.typography.labelLarge,
                color = cs.onSurface,
            )
        }

        // Collapsible Thinking Pill (like ChatGPT / Claude reasoning)
        if (message.thinking.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.surfaceContainer,
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { thinkingExpanded = !thinkingExpanded },
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Psychology,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "思考过程",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.weight(1f),
                        )
                        Icon(
                            imageVector = if (thinkingExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                    AnimatedVisibility(visible = thinkingExpanded) {
                        Text(
                            text = message.thinking,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(top = 6.dp),
                        )
                    }
                }
            }
        }

        // Compact Tool Calls Strip (e.g. Bash · cargo test, Read · Theme.kt — file paths open in SFTP viewer!)
        if (message.tools.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                message.tools.forEach { tool ->
                    val toolFileLink = remember(tool.summary, baseCwd) {
                        if (looksLikeFilePath(tool.summary)) parseFileLinkTarget(tool.summary, baseCwd) else null
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .then(
                                if (toolFileLink != null) {
                                    Modifier.clickable { onOpenFileLink(toolFileLink) }
                                } else {
                                    Modifier
                                },
                            ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = if (toolFileLink != null) Icons.Rounded.Description else Icons.Rounded.Build,
                                contentDescription = null,
                                tint = if (toolFileLink != null) cs.tertiary else cs.primary,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = tool.name,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.primary,
                            )
                            if (tool.summary.isNotBlank()) {
                                Text(
                                    text = tool.summary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = if (toolFileLink != null) cs.tertiary else cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Main Markdown Prose + Copyable Code Blocks + Clickable Hyperlinks & SFTP File Links
        if (message.text.isNotBlank()) {
            MarkdownMessage(
                markdown = message.text,
                codeFontFamily = codeFont,
                baseCwd = baseCwd,
                onOpenFileLink = onOpenFileLink,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun NewAiChatDialog(
    sessionId: Long,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    initialAgent: String?,
    initialPermissionMode: AiPermissionMode?,
    initialCwd: String,
    onDismiss: () -> Unit,
    onStart: (name: String, command: String, cwd: String, openingPrompt: String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var selectedAgent by remember { mutableStateOf(initialAgent ?: preferences.defaultAiAgent) }
    var permissionMode by remember { mutableStateOf(initialPermissionMode ?: preferences.defaultAiPermissionMode) }
    var customCmd by remember { mutableStateOf("") }
    var modelOverride by remember { mutableStateOf("") }
    var continueLast by remember { mutableStateOf(preferences.defaultAiContinueLast) }
    var cwd by remember { mutableStateOf(initialCwd) }
    var openingPrompt by remember { mutableStateOf("") }
    var discoveredModels by remember(selectedAgent) { mutableStateOf<List<String>>(emptyList()) }
    var loadingModels by remember(selectedAgent) { mutableStateOf(false) }

    LaunchedEffect(sessionId, selectedAgent) {
        if (selectedAgent == "custom") return@LaunchedEffect
        loadingModels = true
        sessionManager.discoverHerdrAgentCapabilities(sessionId, selectedAgent, cwd)
            .onSuccess { caps ->
                discoveredModels = caps.models.map { it.id }.take(12)
            }
        loadingModels = false
    }

    val previewCmd = remember(selectedAgent, permissionMode, modelOverride, continueLast, customCmd) {
        buildAgentLaunchCommand(
            agent = selectedAgent,
            permissionMode = permissionMode,
            model = modelOverride,
            continueLast = continueLast,
            customCmd = customCmd,
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建 Herdr AI 对话") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("选择 AI 助手", style = MaterialTheme.typography.labelMedium)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf(
                        "agy" to "Agy",
                        "claude" to "Claude Code",
                        "codex" to "Codex",
                        "opencode" to "OpenCode",
                        "custom" to "自定义",
                    ).forEach { (cmd, label) ->
                        FilterChip(
                            selected = selectedAgent == cmd,
                            onClick = {
                                selectedAgent = cmd
                                modelOverride = ""
                            },
                            label = { Text(label) },
                        )
                    }
                }

                if (selectedAgent == "custom") {
                    OutlinedTextField(
                        value = customCmd,
                        onValueChange = { customCmd = it },
                        label = { Text("启动命令") },
                        placeholder = { Text("例如：claude --dangerously-skip-permissions") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else {
                    Text("权限与运行模式", style = MaterialTheme.typography.labelMedium)
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AiPermissionMode.entries.forEach { mode ->
                            FilterChip(
                                selected = permissionMode == mode,
                                onClick = { permissionMode = mode },
                                label = { Text(mode.badge, fontSize = 12.sp) },
                            )
                        }
                    }
                    Text(
                        text = permissionMode.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text("指定模型（可选）", style = MaterialTheme.typography.labelMedium)
                        if (loadingModels) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.5.dp)
                        }
                    }
                    if (discoveredModels.isNotEmpty()) {
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            FilterChip(
                                selected = modelOverride.isBlank(),
                                onClick = { modelOverride = "" },
                                label = { Text("默认", fontSize = 11.5.sp) },
                            )
                            discoveredModels.forEach { m ->
                                FilterChip(
                                    selected = modelOverride == m,
                                    onClick = { modelOverride = if (modelOverride == m) "" else m },
                                    label = { Text(m, fontSize = 11.5.sp) },
                                )
                            }
                        }
                    }
                    OutlinedTextField(
                        value = modelOverride,
                        onValueChange = { modelOverride = it },
                        placeholder = { Text("手动输入模型 ID 或从上方点选…") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (selectedAgent == "agy" || selectedAgent == "claude" || selectedAgent == "codex") {
                        FilterChip(
                            selected = continueLast,
                            onClick = { continueLast = !continueLast },
                            label = {
                                Text(
                                    if (selectedAgent == "codex") "恢复上次会话 (resume --last)"
                                    else "继续上次会话 (--continue)",
                                )
                            },
                        )
                    }
                }

                OutlinedTextField(
                    value = cwd,
                    onValueChange = { cwd = it },
                    label = { Text("项目目录（可选）") },
                    placeholder = { Text("例如：~/RustProject") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = openingPrompt,
                    onValueChange = { openingPrompt = it },
                    label = { Text("首条消息（可选）") },
                    placeholder = { Text("例如：帮我看看最新报错并修复") },
                    maxLines = 3,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )

                if (previewCmd.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "$ $previewCmd",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = previewCmd.isNotBlank(),
                onClick = {
                    val title = if (selectedAgent == "custom") previewCmd.ifBlank { "AI" } else selectedAgent
                    onStart(title, previewCmd, cwd, openingPrompt.trim())
                },
            ) {
                Text("开始对话")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = accent,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

private fun statusBadgeStyle(
    status: String,
    exitCode: Int?,
    isDark: Boolean,
    mutedFg: Color,
    mutedBg: Color,
): Triple<String, Color, Color> = when (status) {
    "waiting" -> Triple(
        "等待确认",
        SemanticColors.Amber,
        if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg,
    )
    "working" -> Triple(
        "思考中",
        SemanticColors.Emerald,
        if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
    )
    "done" -> Triple(
        "已完成",
        SemanticColors.Indigo,
        if (isDark) SemanticColors.IndigoDarkBg else SemanticColors.IndigoLightBg,
    )
    "exited" -> Triple(
        if (exitCode != null && exitCode != 0) "异常退出" else "已结束",
        mutedFg,
        mutedBg,
    )
    else -> Triple("空闲", mutedFg, mutedBg)
}

@Composable
private fun EmptyHerdrNoHostCard(onOpenHosts: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = cs.surfaceContainerLow,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(cs.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = cs.onTertiaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Text("连接主机以开启 Herdr AI", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                Text(
                    "支持 Herdr (0.9+) 与 Herdr Core (hc)，连接后直接以 ChatGPT 风格的原生气泡界面与远端 Agy / Claude / Codex / OpenCode 对话，完全不需要看终端。",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Button(onClick = onOpenHosts, shape = RoundedCornerShape(12.dp)) {
                    Text("前往连接主机")
                }
            }
        }
    }
}

@Composable
private fun HerdrCoreInstallCard(
    session: ActiveSession,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = cs.surfaceContainer,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "${session.label.removeSuffix(" · Herdr")} 未检测到 Herdr",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Text(
                    text = "已自动扫描 herdr 与 hc（涵盖 /usr/bin、/usr/local/bin、~/.local/bin、~/.cargo/bin、~/.herdr/bin、Homebrew 与 Nix 路径）。",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onInstall,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("一键安装 Herdr")
                    }
                    OutlinedButton(onClick = onRetry, shape = RoundedCornerShape(12.dp)) {
                        Text("重新探测")
                    }
                }
            }
        }
    }
}
