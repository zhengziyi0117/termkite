package io.github.zhengziyi0117.termkite.ui.screens

import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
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
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AgentHarness
import io.github.zhengziyi0117.termkite.data.CodexChangeResult
import io.github.zhengziyi0117.termkite.data.CodexModelChange
import io.github.zhengziyi0117.termkite.data.CodexModelState
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.ChatAttachment
import io.github.zhengziyi0117.termkite.data.ConversationKeys
import io.github.zhengziyi0117.termkite.data.ConversationNavigator
import io.github.zhengziyi0117.termkite.data.HarnessCommandAction
import io.github.zhengziyi0117.termkite.data.HarnessCommandAdapter
import io.github.zhengziyi0117.termkite.data.HarnessInfoKind
import io.github.zhengziyi0117.termkite.data.HarnessSlashSpec
import io.github.zhengziyi0117.termkite.data.InlineMentionHelper
import io.github.zhengziyi0117.termkite.data.MessageTelemetryFormatter
import io.github.zhengziyi0117.termkite.data.ModelCatalogGrouper
import io.github.zhengziyi0117.termkite.data.OutgoingMessageState
import io.github.zhengziyi0117.termkite.data.PendingOutgoingMessage
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.SessionResetGuard
import io.github.zhengziyi0117.termkite.data.SessionResetPolicy
import io.github.zhengziyi0117.termkite.data.SessionResetSendOutcome
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.data.resolveChatProgressUiState
import io.github.zhengziyi0117.termkite.data.verifiedMenuKeys
import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrItemDto
import io.github.zhengziyi0117.termkite.nativecore.HistorySessionDto
import io.github.zhengziyi0117.termkite.nativecore.OrchestratorConfigDto
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import io.github.zhengziyi0117.termkite.ui.components.ActiveBackgroundActivityStrip
import io.github.zhengziyi0117.termkite.ui.components.AgentBrandAvatar
import io.github.zhengziyi0117.termkite.ui.components.AttachmentActionSheet
import io.github.zhengziyi0117.termkite.ui.components.BackgroundActivitySheet
import io.github.zhengziyi0117.termkite.ui.components.ChatAttachmentPendingStrip
import io.github.zhengziyi0117.termkite.ui.components.ChatContextSheet
import io.github.zhengziyi0117.termkite.ui.components.ChatControlSheet
import io.github.zhengziyi0117.termkite.ui.components.ChatRemoteFileViewerSheet
import io.github.zhengziyi0117.termkite.ui.components.ConnectionStateBanner
import io.github.zhengziyi0117.termkite.ui.components.ConnectionStatusPill
import io.github.zhengziyi0117.termkite.ui.components.ConversationStickyHeader
import io.github.zhengziyi0117.termkite.ui.components.EffortPickerSheet
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveEmptyState
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveMiniStat
import io.github.zhengziyi0117.termkite.ui.components.ExpressivePullToRefreshBox
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSegmentedGroup
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTopBar
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveWavyProgress
import io.github.zhengziyi0117.termkite.ui.components.FullScreenImagePreviewDialog
import io.github.zhengziyi0117.termkite.ui.components.GitDiffSheet
import io.github.zhengziyi0117.termkite.ui.components.HarnessInfoSheet
import io.github.zhengziyi0117.termkite.ui.components.HostApprovalBridgeSheet
import io.github.zhengziyi0117.termkite.ui.components.ImagePreviewRequest
import io.github.zhengziyi0117.termkite.ui.components.LiveContextQuotaGauge
import io.github.zhengziyi0117.termkite.ui.components.MarkdownMessage
import io.github.zhengziyi0117.termkite.ui.components.ModeControlSheet
import io.github.zhengziyi0117.termkite.ui.components.ModelPickerSheet
import io.github.zhengziyi0117.termkite.ui.components.NativeHookApprovalCard
import io.github.zhengziyi0117.termkite.ui.components.NativeInteractiveMenuCard
import io.github.zhengziyi0117.termkite.ui.components.ParsedFileLink
import io.github.zhengziyi0117.termkite.ui.components.RemoteDirectoryPickerSheet
import io.github.zhengziyi0117.termkite.ui.components.RemoteFilePickerSheet
import io.github.zhengziyi0117.termkite.ui.components.ResumeHistorySheet
import io.github.zhengziyi0117.termkite.ui.components.SegmentedOption
import io.github.zhengziyi0117.termkite.ui.components.ShimmerChatSkeleton
import io.github.zhengziyi0117.termkite.ui.components.ShimmerListSkeleton
import io.github.zhengziyi0117.termkite.ui.components.SlashCommandSheet
import io.github.zhengziyi0117.termkite.ui.components.ToolCallDetailSheet
import io.github.zhengziyi0117.termkite.ui.components.TurnQuickJumpSheet
import io.github.zhengziyi0117.termkite.ui.components.UserMessageAttachmentParser
import io.github.zhengziyi0117.termkite.ui.components.buildAgentLaunchCommand
import io.github.zhengziyi0117.termkite.ui.components.formatByteSize
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.looksLikeFilePath
import io.github.zhengziyi0117.termkite.ui.components.mergeSlashCommands
import io.github.zhengziyi0117.termkite.ui.components.modelOptionsForAgent
import io.github.zhengziyi0117.termkite.ui.components.parseFileLinkTarget
import io.github.zhengziyi0117.termkite.ui.components.pickHeadlineQuota
import io.github.zhengziyi0117.termkite.ui.components.resolveAgentBrand
import io.github.zhengziyi0117.termkite.ui.components.stripLeadingHarnessPrefix
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HerdrScreen(
    sessions: List<ActiveSession>,
    selectedSessionId: Long?,
    dashboards: Map<Long, HerdrDashboardDto>,
    reconnectingHostIds: Set<String>,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onSelectHostSession: (Long) -> Unit,
    onReconnectSession: (ActiveSession) -> Unit,
    onAttachRawTerminal: (ActiveSession, targetId: String?) -> Unit,
    onOpenHostFiles: () -> Unit,
    onInstallHerdr: (ActiveSession) -> Unit,
    onOpenHosts: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val scope = rememberCoroutineScope()

    // Keep one representative session per host (preferring connected), NEVER dropping
    // disconnected sessions so screen-off / network drops never blank out the workspace.
    val sessionsByHost = remember(sessions) {
        sessions
            .sortedByDescending { it.connected }
            .distinctBy { it.hostId }
    }
    val currentSession = remember(sessionsByHost, sessions, selectedSessionId) {
        sessions.find { it.sessionId == selectedSessionId }
            ?: sessionsByHost.firstOrNull()
    }

    val activeConversationKey by sessionManager.activeHerdrConversationKey.collectAsStateWithLifecycle()
    var cachedOpenedItem by remember(currentSession?.hostId) { mutableStateOf<HerdrItemDto?>(null) }
    var loading by remember { mutableStateOf(false) }
    var filterMode by remember { mutableStateOf("agents") }
    var hostMenuOpen by remember { mutableStateOf(false) }
    var showNewChatSheet by remember { mutableStateOf(false) }
    var showApprovalBridgeSheet by remember { mutableStateOf(false) }
    var prefillNewChatCwd by remember { mutableStateOf("") }
    var prefillNewChatAgent by remember { mutableStateOf<String?>(null) }
    var prefillNewChatPerm by remember { mutableStateOf<AiPermissionMode?>(null) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    val expectedPrefix = currentSession?.let { "${it.sessionId}|" }.orEmpty()
    val persistedItemId = if (expectedPrefix.isNotEmpty()) {
        activeConversationKey?.takeIf { it.startsWith(expectedPrefix) }?.removePrefix(expectedPrefix)
    } else null
    val openedItem = remember(persistedItemId, currentSession?.sessionId, dashboards, cachedOpenedItem) {
        val sid = currentSession?.sessionId ?: return@remember null
        if (persistedItemId == null) null
        else dashboards[sid]?.items?.find { it.id == persistedItemId }
            ?: cachedOpenedItem?.takeIf { it.id == persistedItemId }
    }

    // Clear stale conversation key only while connected and dashboard has loaded without this item.
    LaunchedEffect(persistedItemId, currentSession?.sessionId, currentSession?.connected, dashboards, openedItem) {
        val sess = currentSession ?: return@LaunchedEffect
        if (sess.connected && persistedItemId != null && dashboards[sess.sessionId] != null && openedItem == null) {
            sessionManager.setActiveHerdrConversation(null, null)
        }
    }

    // Only poll the session list while connected and the list view itself is visible.
    LaunchedEffect(currentSession?.sessionId, currentSession?.connected, openedItem != null) {
        val sess = currentSession ?: return@LaunchedEffect
        if (!sess.connected || openedItem != null) return@LaunchedEffect
        val sid = sess.sessionId
        loading = dashboards[sid] == null
        sessionManager.refreshHerdrDashboard(sid, force = false)
        loading = false
        while (isActive) {
            delay(3_500)
            sessionManager.refreshHerdrDashboard(sid, force = false)
        }
    }

    if (sessionsByHost.isEmpty() || currentSession == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(cs.background),
            contentAlignment = Alignment.Center,
        ) {
            ExpressiveEmptyState(
                icon = Icons.Rounded.AutoAwesome,
                title = "连接主机开启 Herdr AI",
                actionLabel = "选择主机",
                actionIcon = Icons.Rounded.Dns,
                onAction = onOpenHosts,
            )
        }
        return
    }

    val currentHostLabel = currentSession.label.removeSuffix(" · Herdr")
    val isCurrentReconnecting = reconnectingHostIds.contains(currentSession.hostId)

    if (openedItem != null) {
        val latestItem = dashboards[currentSession.sessionId]?.items?.find { it.id == openedItem.id } ?: openedItem
        BackHandler {
            cachedOpenedItem = null
            sessionManager.setActiveHerdrConversation(null, null)
        }
        HerdrAiChatView(
            session = currentSession,
            isReconnecting = isCurrentReconnecting,
            item = latestItem,
            preferences = preferences,
            sessionManager = sessionManager,
            onReconnect = { onReconnectSession(currentSession) },
            onBack = {
                cachedOpenedItem = null
                sessionManager.setActiveHerdrConversation(null, null)
            },
            onOpenHostFiles = onOpenHostFiles,
            onOpenRawTerminal = { onAttachRawTerminal(currentSession, latestItem.id) },
            onKillConversation = {
                scope.launch {
                    sessionManager.killHerdrItem(currentSession.sessionId, latestItem.id)
                    cachedOpenedItem = null
                    sessionManager.setActiveHerdrConversation(null, null)
                }
            },
            onStartNewYoloSession = { agentId, cwd ->
                cachedOpenedItem = null
                sessionManager.setActiveHerdrConversation(null, null)
                prefillNewChatAgent = agentId
                prefillNewChatCwd = cwd
                prefillNewChatPerm = AiPermissionMode.YOLO
                showNewChatSheet = true
            },
            onResumeHistorySession = { harness, historyItem ->
                val resumeCmd = HarnessCommandAdapter.buildResumeCommand(
                    harness = harness,
                    sessionId = historyItem.id,
                    permissionMode = preferences.defaultAiPermissionMode,
                )
                if (resumeCmd.isNotBlank()) {
                    val targetCwd = historyItem.cwd.ifBlank { latestItem.cwd }.ifBlank { "~" }
                    val tabName = harness.id
                    scope.launch {
                        sessionManager.runHerdrItem(currentSession.sessionId, tabName, resumeCmd, targetCwd)
                            .onSuccess { createdId ->
                                val fresh = sessionManager.refreshHerdrDashboard(currentSession.sessionId, force = true).getOrNull()
                                val found = fresh?.items?.find { it.id == createdId }
                                    ?: createdId.takeIf { it.isNotBlank() }?.let { id ->
                                        HerdrItemDto(
                                            id = id,
                                            name = tabName,
                                            title = historyItem.title.ifBlank { harness.displayName },
                                            command = resumeCmd,
                                            cwd = targetCwd,
                                            isAgent = true,
                                            agentKind = harness.displayName,
                                            status = "idle",
                                        )
                                    }
                                if (found != null) {
                                    cachedOpenedItem = found
                                    sessionManager.setActiveHerdrConversation(currentSession.sessionId, found.id)
                                }
                            }
                    }
                }
            },
        )
        return
    }

    val dashboard = dashboards[currentSession.sessionId]
    val probe = currentSession.herdr
    val allItems = dashboard?.items.orEmpty()
    val agentItems = remember(allItems) { allItems.filter { it.isAgent } }
    val otherItems = remember(allItems) { allItems.filter { !it.isAgent } }
    val agentCount = agentItems.size
    val workingCount = agentItems.count { it.status == "working" }
    val waitingCount = agentItems.count { it.status == "waiting" }

    val visibleItems = remember(agentItems, otherItems, filterMode) {
        when (filterMode) {
            "agents", "all" -> agentItems
            "other" -> otherItems
            else -> agentItems.filter { it.workspace == filterMode }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        // Unified single-line 56dp M3E Top Bar (with leading ← back to Hosts + live connection status)
        Box {
            ExpressiveTopBar(
                title = currentHostLabel,
                leading = {
                    ExpressiveIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "返回主机",
                        size = 36.dp,
                        onClick = onOpenHosts,
                    )
                },
                titleExtra = {
                    if (sessionsByHost.size > 1) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "切换主机",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    ConnectionStatusPill(
                        connected = currentSession.connected,
                        reconnecting = isCurrentReconnecting,
                        hostLabel = "已连接",
                        compact = true,
                        onClick = if (!currentSession.connected && !isCurrentReconnecting) {
                            { onReconnectSession(currentSession) }
                        } else null,
                    )
                    if (workingCount > 0) {
                        ExpressiveMiniStat(SemanticColors.Emerald, "$workingCount")
                    }
                    if (waitingCount > 0) {
                        ExpressiveMiniStat(SemanticColors.Amber, "$waitingCount")
                    }
                },
                onTitleClick = if (sessionsByHost.size > 1) ({ hostMenuOpen = true }) else null,
                actions = {
                    if (currentSession.connected && probe.backend != "daemon") {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Security,
                            contentDescription = "审批桥接",
                            onClick = { showApprovalBridgeSheet = true },
                        )
                    }
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = if (currentSession.connected) "刷新" else "重连",
                        onClick = {
                            if (!currentSession.connected) {
                                onReconnectSession(currentSession)
                            } else {
                                scope.launch {
                                    loading = true
                                    sessionManager.refreshHerdr(currentSession.sessionId)
                                    sessionManager.refreshHerdrDashboard(currentSession.sessionId, force = true)
                                    loading = false
                                }
                            }
                        },
                    )
                    if (probe.installed || dashboard?.running == true) {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = "新建 AI 对话",
                            containerColor = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer,
                            onClick = {
                                if (!currentSession.connected) {
                                    onReconnectSession(currentSession)
                                    statusBanner = "连接已断开，正在为你重新连接…"
                                } else {
                                    showNewChatSheet = true
                                }
                            },
                        )
                    }
                },
            )

            DropdownMenu(
                expanded = hostMenuOpen,
                onDismissRequest = { hostMenuOpen = false },
            ) {
                sessionsByHost.forEach { s ->
                    DropdownMenuItem(
                        text = {
                            val stateSuffix = when {
                                reconnectingHostIds.contains(s.hostId) -> " · 重连中"
                                s.connected -> ""
                                else -> " · 已断开"
                            }
                            Text("${s.label.removeSuffix(" · Herdr")}$stateSuffix")
                        },
                        trailingIcon = {
                            if (s.sessionId == currentSession.sessionId) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        },
                        onClick = {
                            hostMenuOpen = false
                            filterMode = "agents"
                            onSelectHostSession(s.sessionId)
                        },
                    )
                }
            }
        }

        // Non-destructive connection state banner (keeps cached AI session list intact on screen-off drop)
        ConnectionStateBanner(
            hostId = currentSession.hostId,
            hostLabel = currentHostLabel,
            connected = currentSession.connected,
            reconnecting = isCurrentReconnecting,
            errorMessage = currentSession.error,
            cachedHint = "已保留会话列表，恢复连接后自动同步",
            onReconnect = { onReconnectSession(currentSession) },
        )

        AnimatedVisibility(visible = statusBanner != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { statusBanner = null }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(15.dp),
                        )
                    }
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

        // Compact borderless filter pills (only when multiple workspaces or non-agent panes exist)
        val workspaces = remember(agentItems) {
            agentItems.map { it.workspace }.filter { it.isNotBlank() }.distinct()
        }
        if (workspaces.size > 1 || otherItems.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CompactPillChip(
                    label = "AI $agentCount",
                    selected = filterMode == "agents",
                    onClick = { filterMode = "agents" },
                )
                workspaces.forEach { ws ->
                    CompactPillChip(
                        label = ws,
                        selected = filterMode == ws,
                        onClick = { filterMode = ws },
                    )
                }
                if (otherItems.isNotEmpty()) {
                    CompactPillChip(
                        label = "普通终端 ${otherItems.size}",
                        selected = filterMode == "other",
                        onClick = { filterMode = "other" },
                    )
                }
            }
        }

        ExpressivePullToRefreshBox(
            isRefreshing = loading,
            onRefresh = {
                scope.launch {
                    loading = true
                    sessionManager.refreshHerdr(currentSession.sessionId)
                    sessionManager.refreshHerdrDashboard(currentSession.sessionId)
                    loading = false
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (loading && allItems.isEmpty()) {
                ShimmerListSkeleton(rowCount = 6, showAvatar = true)
            } else if (visibleItems.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    ExpressiveEmptyState(
                        icon = Icons.Rounded.AutoAwesome,
                        title = "新建第一个 AI 对话",
                        actionLabel = "开始对话",
                        actionIcon = Icons.Rounded.Add,
                        onAction = { showNewChatSheet = true },
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        horizontal = ExpressiveTokens.ScreenPadding,
                        vertical = 6.dp,
                    ),
                    verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                ) {
                    itemsIndexed(visibleItems, key = { _, it -> it.id }) { idx, item ->
                        ConversationRowItem(
                            item = item,
                            isDark = isDark,
                            shape = groupedItemShape(idx, visibleItems.size),
                            onOpenChat = {
                                cachedOpenedItem = item
                                sessionManager.setActiveHerdrConversation(currentSession.sessionId, item.id)
                            },
                        )
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
        }

        if (showNewChatSheet) {
            val recentCwds = remember(allItems) {
                allItems.mapNotNull { it.cwd.trim().takeIf(String::isNotBlank) }.distinct().take(4)
            }
            NewAiChatSheet(
                sessionId = currentSession.sessionId,
                preferences = preferences,
                sessionManager = sessionManager,
                initialAgent = prefillNewChatAgent,
                initialPermissionMode = prefillNewChatPerm,
                initialCwd = prefillNewChatCwd,
                recentCwds = recentCwds,
                onDismiss = {
                    showNewChatSheet = false
                    prefillNewChatAgent = null
                    prefillNewChatPerm = null
                    prefillNewChatCwd = ""
                },
                onStart = { name, cmd, cwd ->
                    showNewChatSheet = false
                    prefillNewChatAgent = null
                    prefillNewChatPerm = null
                    prefillNewChatCwd = ""
                    statusBanner = "正在启动 $name…"
                    scope.launch {
                        sessionManager.runHerdrItem(currentSession.sessionId, name, cmd, cwd)
                            .onSuccess { createdId ->
                                statusBanner = null
                                val fresh = sessionManager.refreshHerdrDashboard(currentSession.sessionId, force = true).getOrNull()
                                val found = fresh?.items?.find { it.id == createdId }
                                    ?: createdId.takeIf { it.isNotBlank() }?.let { id ->
                                        HerdrItemDto(
                                            id = id,
                                            name = name,
                                            title = name,
                                            command = cmd,
                                            cwd = cwd,
                                            isAgent = true,
                                            agentKind = name,
                                            status = "working",
                                        )
                                    }
                                if (found != null) {
                                    cachedOpenedItem = found
                                    sessionManager.setActiveHerdrConversation(currentSession.sessionId, found.id)
                                } else {
                                    statusBanner = "已启动 $name"
                                }
                            }
                            .onFailure { err ->
                                statusBanner = "启动失败：${err.message}"
                            }
                    }
                },
            )
        }

        if (showApprovalBridgeSheet && currentSession.connected) {
            HostApprovalBridgeSheet(
                sessionId = currentSession.sessionId,
                sessionManager = sessionManager,
                onDismiss = { showApprovalBridgeSheet = false },
            )
        }
    }
}

@Composable
private fun CompactPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}

@Composable
private fun ConversationRowItem(
    item: HerdrItemDto,
    isDark: Boolean,
    shape: Shape,
    onOpenChat: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val statusDotColor = when (item.status) {
        "waiting" -> SemanticColors.Amber
        "working" -> SemanticColors.Emerald
        "done" -> SemanticColors.Indigo
        else -> null
    }

    ExpressiveGroupedRow(
        shape = shape,
        containerColor = if (item.status == "waiting") {
            if (isDark) SemanticColors.AmberDarkBg.copy(alpha = 0.55f) else SemanticColors.AmberLightBg.copy(alpha = 0.65f)
        } else {
            cs.surfaceContainer
        },
        onClick = onOpenChat,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Circular branded Agent avatar with live working ring or waiting accent
            AgentBrandAvatar(
                agentKind = item.agentKind,
                size = 40.dp,
                isAgent = item.isAgent,
                status = item.status,
                isDark = isDark,
            )

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val displayTitle = stripLeadingHarnessPrefix(item.title, item.agentKind).ifBlank { item.id }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (statusDotColor != null) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusDotColor),
                        )
                    }
                }

                val summaryText = item.summary.trim().takeIf { it.isNotEmpty() && it != displayTitle }
                if (summaryText != null) {
                    Text(
                        text = summaryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val subline = item.statusMessage.ifBlank { shortPath(item.cwd) }
                if (subline.isNotBlank()) {
                    Text(
                        text = subline,
                        style = if (summaryText != null) MaterialTheme.typography.labelSmall else MaterialTheme.typography.bodySmall,
                        fontFamily = if (item.statusMessage.isBlank()) FontFamily.Monospace else FontFamily.Default,
                        color = if (summaryText != null) cs.onSurfaceVariant.copy(alpha = 0.8f) else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (item.agentKind.isNotBlank()) {
                val brand = resolveAgentBrand(item.agentKind)
                // Distinctive brand avatar already identifies the harness; only show text tag for unknown agents.
                if (!item.isAgent || !brand.hasDistinctBrandIcon) {
                    Text(
                        text = brand.shortTag,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (isDark) brand.brandDark else brand.brandLight,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HerdrAiChatView(
    session: ActiveSession,
    isReconnecting: Boolean,
    item: HerdrItemDto,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onReconnect: () -> Unit,
    onBack: () -> Unit,
    onOpenHostFiles: () -> Unit,
    onOpenRawTerminal: () -> Unit,
    onKillConversation: () -> Unit,
    onStartNewYoloSession: (agentId: String, cwd: String) -> Unit,
    onResumeHistorySession: (AgentHarness, HistorySessionDto) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    val allDrafts by sessionManager.chatDrafts.collectAsStateWithLifecycle()
    val allPendingAttachments by sessionManager.chatPendingAttachments.collectAsStateWithLifecycle()
    val allOutgoing by sessionManager.outgoingMessages.collectAsStateWithLifecycle()

    val draftKey = remember(session.hostId, item.id) { ConversationKeys.draftKey(session.hostId, item.id) }
    val memKey = remember(session.sessionId, item.id) { ConversationKeys.memoryKey(session.sessionId, item.id) }

    val composerText = allDrafts[draftKey].orEmpty()
    val pendingAttachments = allPendingAttachments[memKey].orEmpty()
    val outgoingForItem = allOutgoing[memKey].orEmpty()
    val sending = outgoingForItem.any { it.state == OutgoingMessageState.SENDING }

    // Key chat state by (hostId, item.id) and seed from SessionManager cache so SSH reconnects
    // with a fresh sessionId NEVER clear or flicker the transcript.
    var chatSnapshot by remember(session.hostId, item.id) {
        mutableStateOf<HerdrChatSnapshotDto?>(sessionManager.getCachedChatSnapshot(session.hostId, item.id))
    }
    var capabilities by remember(session.hostId, item.id) { mutableStateOf<AgentCapabilitiesDto?>(null) }
    var loadingCapabilities by remember(session.hostId, item.id) { mutableStateOf(false) }
    var uploadingAttachment by remember { mutableStateOf(false) }
    var uploadError by remember { mutableStateOf<String?>(null) }
    var commandFeedback by remember(session.sessionId, item.id) { mutableStateOf<String?>(null) }
    var compactingActive by remember(session.hostId, item.id) { mutableStateOf(false) }
    var compactingBaselinePct by remember(session.hostId, item.id) { mutableStateOf(-1) }
    var compactingBaselineCompactCount by remember(session.hostId, item.id) { mutableStateOf(0) }
    var changingCodexModel by remember(session.sessionId, item.id) { mutableStateOf(false) }
    var resettingSession by remember(session.sessionId, item.id) { mutableStateOf(false) }
    var resetClearedItemMeta by remember(session.hostId, item.id) { mutableStateOf(false) }
    var initialScrollDone by remember(item.id) { mutableStateOf(false) }
    var optimisticModelLabel by remember(session.hostId, item.id) { mutableStateOf<String?>(null) }
    var optimisticEffort by remember(session.hostId, item.id) { mutableStateOf<String?>(null) }
    var optimisticFastMode by remember(session.hostId, item.id) { mutableStateOf<Boolean?>(null) }
    var mentionDirCache by remember(session.hostId, item.id) { mutableStateOf<Map<String, List<SftpEntryDto>>>(emptyMap()) }
    var mentionLoadingDir by remember(session.hostId, item.id) { mutableStateOf<String?>(null) }

    var showControlSheet by remember { mutableStateOf(false) }
    var showRawPeek by remember { mutableStateOf(false) }
    var showContextSheet by remember { mutableStateOf(false) }
    var showModelSheet by remember { mutableStateOf(false) }
    var showEffortSheet by remember { mutableStateOf(false) }
    var showModeSheet by remember { mutableStateOf(false) }
    var showApprovalBridgeSheet by remember { mutableStateOf(false) }
    var submittingApprovalId by remember(item.id) { mutableStateOf<String?>(null) }
    var submittingApprovalDecision by remember(item.id) { mutableStateOf<String?>(null) }
    var showSlashSheet by remember { mutableStateOf(false) }
    var showGitDiffSheet by remember { mutableStateOf(false) }
    var showResumeSheet by remember { mutableStateOf(false) }
    var showTurnJumpSheet by remember { mutableStateOf(false) }
    var showActivitySheet by remember { mutableStateOf(false) }
    var activeHarnessInfo by remember { mutableStateOf<HarnessInfoKind?>(null) }
    var showAttachmentSheet by remember { mutableStateOf(false) }
    var showRemoteFileSheet by remember { mutableStateOf(false) }
    var previewFileLink by remember { mutableStateOf<ParsedFileLink?>(null) }
    var previewImageRequest by remember { mutableStateOf<ImagePreviewRequest?>(null) }
    var selectedToolDetail by remember { mutableStateOf<ChatToolCallDto?>(null) }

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

    val liveStatus = chatSnapshot?.status ?: item.status
    val agentName = (chatSnapshot?.agentKind?.ifBlank { null } ?: item.agentKind.ifBlank { null } ?: "AI")
    val harness = remember(agentName) { AgentHarness.fromAgentKind(agentName) }
    val contextInfo = chatSnapshot?.context ?: ChatContextInfoDto(cwd = item.cwd)
    val effectiveCwd = contextInfo.cwd.ifBlank { item.cwd }
    val snapSessionTitle = chatSnapshot?.sessionTitle.orEmpty()
    val effectiveTitle = when {
        snapSessionTitle.isNotBlank() -> snapSessionTitle
        resetClearedItemMeta -> "$agentName · ${shortPath(effectiveCwd).ifBlank { item.workspace }}"
        else -> item.title
    }
    val effectiveSummary = when {
        chatSnapshot?.sessionSummary?.isNotBlank() == true -> chatSnapshot?.sessionSummary.orEmpty()
        resetClearedItemMeta -> ""
        else -> item.summary
    }
    val effectivePermissionMode = contextInfo.permissionMode.ifBlank { capabilities?.defaultPermissionMode.orEmpty() }
    val codexModel = if (harness == AgentHarness.CODEX) CodexModelState.resolve(contextInfo, capabilities) else null
    val safeContextModel = contextInfo.model.takeUnless { ModelCatalogGrouper.isInternalWorkerModel(it) }.orEmpty()
    val activeModel = codexModel?.id ?: optimisticModelLabel?.takeIf { it.isNotBlank() }
        ?: safeContextModel.ifBlank { capabilities?.defaultModel.orEmpty() }
    val activeEffort = codexModel?.effort ?: optimisticEffort?.takeIf { it.isNotBlank() }
        ?: ModelCatalogGrouper.extractEffortFromModel(activeModel)
        ?: capabilities?.defaultEffort.orEmpty()
    val activeFastMode = codexModel?.fast ?: optimisticFastMode ?: (capabilities?.fastMode == true)
    val modelSummary = codexModel?.summary() ?: ModelCatalogGrouper.formatCompactHeaderModel(
        activeModel, activeEffort, activeFastMode, capabilities?.orchestrator?.planner.orEmpty(),
    )
    val progressUiState = resolveChatProgressUiState(
        liveStatus = liveStatus,
        statusMessage = chatSnapshot?.statusMessage,
        compactingActive = compactingActive,
        compactingBaselinePct = compactingBaselinePct,
        currentContextPct = contextInfo.contextPercent,
        commandFeedback = commandFeedback,
    )

    LaunchedEffect(commandFeedback, changingCodexModel, resettingSession) {
        if (commandFeedback != null && !changingCodexModel && !resettingSession) {
            delay(2_800)
            commandFeedback = null
        }
    }

    suspend fun pollChat() {
        if (!session.connected) return
        val prevModel = chatSnapshot?.context?.model.orEmpty()
        val prevMsgCount = chatSnapshot?.messages?.size ?: 0
        sessionManager.fetchHerdrChatSnapshot(session.sessionId, item.id)
            .onSuccess { snap ->
                chatSnapshot = snap
                if (snap.messages.isNotEmpty() || snap.sessionTitle.isNotBlank()) {
                    resetClearedItemMeta = false
                }
                val nextModel = snap.context.model
                val lastRole = snap.messages.lastOrNull()?.role.orEmpty()
                val assistantArrived = snap.messages.size > prevMsgCount &&
                    lastRole.equals("assistant", ignoreCase = true)
                if (nextModel.isNotBlank() && (nextModel != prevModel || assistantArrived)) {
                    optimisticModelLabel = null
                }
                sessionManager.reconcileOutgoingMessages(session.sessionId, item.id, snap.messages)
            }
    }

    fun refreshCapabilities(force: Boolean) {
        if (!session.connected) return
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

    fun dispatchPrompt(promptText: String, showOptimistic: Boolean = true) {
        val clean = promptText.trim()
        if (clean.isEmpty()) return
        sessionManager.sendHerdrPromptReliable(
            sessionId = session.sessionId,
            hostId = session.hostId,
            targetId = item.id,
            text = clean,
            trackOptimistic = showOptimistic,
        )
        scope.launch {
            delay(650)
            pollChat()
        }
    }

    fun executeHarnessInput(
        rawText: String,
        fromMenuClick: Boolean = false,
        displayModelOverride: String? = null,
    ) {
        when (val action = HarnessCommandAdapter.resolve(harness, rawText, fromMenuClick = fromMenuClick)) {
            is HarnessCommandAction.OpenContextAndUsage -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                showContextSheet = true
                if (action.refreshLive) refreshCapabilities(force = true)
            }
            HarnessCommandAction.OpenModelPicker -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                showModelSheet = true
            }
            HarnessCommandAction.OpenEffortPicker -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                showEffortSheet = true
            }
            HarnessCommandAction.OpenModeAndPermissions -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                showModeSheet = true
            }
            HarnessCommandAction.OpenGitDiff -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                showGitDiffSheet = true
            }
            HarnessCommandAction.OpenResumeHistory -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                showResumeSheet = true
            }
            is HarnessCommandAction.OpenSkillsAndCommands -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                showSlashSheet = true
            }
            is HarnessCommandAction.OpenHarnessInfo -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                activeHarnessInfo = action.kind
            }
            HarnessCommandAction.InvalidCodexSetting -> {
                commandFeedback = "请检查 Codex 模型 ID、推理强度或速度参数"
            }
            is CodexModelChange -> {
                if (!session.connected || changingCodexModel) {
                    commandFeedback = if (changingCodexModel) "正在等待 Codex 确认" else "连接已断开，设置未发送"
                    return
                }
                if (composerText.trim() == rawText.trim()) sessionManager.updateChatDraft(session.hostId, item.id, "")
                changingCodexModel = true
                commandFeedback = "正在等待 Codex 确认"
                val sent = sessionManager.sendCodexModelChange(session.sessionId, item.id, action)
                scope.launch {
                    try {
                        val updates = snapshotFlow { chatSnapshot?.context }
                        commandFeedback = when (action.checkResult(sent.await(), contextInfo, updates)) {
                            CodexChangeResult.CONFIRMED -> "Codex 设置已更新"
                            CodexChangeResult.UNCONFIRMED -> "Codex 未确认设置，请查看终端"
                            CodexChangeResult.FAILED -> "Codex 设置发送失败，请检查连接"
                        }
                    } finally {
                        changingCodexModel = false
                    }
                }
            }
            is HarnessCommandAction.SwitchModelSilent -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                val shown = displayModelOverride?.takeIf { it.isNotBlank() } ?: action.displayModel
                val rawTarget = action.commandToSend.removePrefix("/model ").trim()
                optimisticModelLabel = shown
                if (ModelCatalogGrouper.isOrchestratorModel(rawTarget, shown)) {
                    optimisticEffort = ""
                } else {
                    val extractedEffort = ModelCatalogGrouper.extractEffortFromModel(rawTarget)
                        ?: ModelCatalogGrouper.extractEffortFromModel(shown)
                    if (!extractedEffort.isNullOrBlank()) {
                        optimisticEffort = extractedEffort
                    }
                }
                commandFeedback = "已切换模型 → $shown"
                dispatchPrompt(action.commandToSend, showOptimistic = false)
                scope.launch {
                    delay(1_100)
                    pollChat()
                    refreshCapabilities(force = true)
                }
            }
            is HarnessCommandAction.SwitchEffortSilent -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                optimisticEffort = action.effort
                commandFeedback = "已设置推理强度 → ${ModelCatalogGrouper.effortDisplayLabel(action.effort)}"
                dispatchPrompt(action.commandToSend, showOptimistic = false)
                scope.launch {
                    delay(900)
                    refreshCapabilities(force = true)
                }
            }
            is HarnessCommandAction.ToggleFastModeSilent -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                optimisticFastMode = action.explicitEnabled ?: !activeFastMode
                commandFeedback = action.feedbackText
                dispatchPrompt(action.commandToSend, showOptimistic = false)
                scope.launch {
                    delay(900)
                    refreshCapabilities(force = true)
                }
            }
            is HarnessCommandAction.RunSilentControl -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                val isCompact = action.commandToSend.trim().startsWith("/compact", ignoreCase = true)
                if (isCompact) {
                    compactingBaselinePct = contextInfo.contextPercent
                    compactingBaselineCompactCount = chatSnapshot?.messages.orEmpty()
                        .count { it.id.startsWith("a-compact-") || it.text.contains("上下文已压缩") }
                    compactingActive = true
                    commandFeedback = null
                } else {
                    commandFeedback = action.feedbackText
                }
                dispatchPrompt(action.commandToSend, showOptimistic = false)
                scope.launch {
                    delay(900)
                    pollChat()
                    if (action.refreshCapabilities) refreshCapabilities(force = true)
                }
            }
            is HarnessCommandAction.ResetSession -> {
                val guard = SessionResetPolicy.checkGuard(
                    connected = session.connected,
                    resetting = resettingSession,
                    liveStatus = liveStatus,
                    hasPendingApproval = chatSnapshot?.pendingApproval != null,
                )
                if (guard is SessionResetGuard.Blocked) {
                    if (guard.shouldReconnect) onReconnect()
                    commandFeedback = guard.message
                    return
                }
                if (composerText.trim() == rawText.trim()) {
                    sessionManager.updateChatDraft(session.hostId, item.id, "")
                }
                resettingSession = true
                commandFeedback = "正在新建会话…"
                val sent = sessionManager.sendSessionReset(session.sessionId, item.id, action.commandToSend)
                scope.launch {
                    try {
                        when (val outcome = SessionResetPolicy.classifySendOutcome(sent.await())) {
                            SessionResetSendOutcome.Confirmed -> {
                                sessionManager.clearCachedChatSnapshot(session.hostId, item.id)
                                sessionManager.clearOutgoingMessages(session.sessionId, item.id)
                                compactingActive = false
                                compactingBaselinePct = -1
                                compactingBaselineCompactCount = 0
                                optimisticModelLabel = null
                                optimisticEffort = null
                                optimisticFastMode = null
                                initialScrollDone = false
                                resetClearedItemMeta = true
                                chatSnapshot = SessionResetPolicy.buildResetSnapshot(
                                    previous = chatSnapshot,
                                    targetId = item.id,
                                    agentKind = agentName,
                                    cwd = effectiveCwd,
                                    fallbackPermissionMode = effectivePermissionMode,
                                )
                                commandFeedback = action.feedbackText
                                sessionManager.refreshHerdrDashboard(session.sessionId, force = true)
                                pollChat()
                                delay(700)
                                pollChat()
                            }
                            SessionResetSendOutcome.Ambiguous -> {
                                commandFeedback = "新建会话结果待确认，请稍候或查看终端"
                                sessionManager.refreshHerdrDashboard(session.sessionId, force = true)
                                pollChat()
                            }
                            is SessionResetSendOutcome.Failed -> {
                                commandFeedback = "新建会话失败：${outcome.message}"
                            }
                        }
                    } finally {
                        resettingSession = false
                    }
                }
            }
            is HarnessCommandAction.PrefillComposer -> {
                sessionManager.updateChatDraft(session.hostId, item.id, action.prefill)
            }
            is HarnessCommandAction.SendAsAiTurn -> {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
                dispatchPrompt(action.promptText, showOptimistic = true)
            }
        }
    }

    fun applySlashSpec(spec: HarnessSlashSpec) {
        executeHarnessInput(spec.command, fromMenuClick = true)
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                uploadingAttachment = true
                uploadError = null
                sessionManager.sftpUploadChatAttachment(session.sessionId, uri, isImageHint = true)
                    .onSuccess { att -> sessionManager.addChatAttachment(session.sessionId, item.id, att) }
                    .onFailure { err -> uploadError = "上传失败：${err.message}" }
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
                    .onSuccess { att -> sessionManager.addChatAttachment(session.sessionId, item.id, att) }
                    .onFailure { err -> uploadError = "上传失败：${err.message}" }
                uploadingAttachment = false
            }
        }
    }

    val currentLiveStatus by rememberUpdatedState(liveStatus)
    LaunchedEffect(session.sessionId, session.connected, item.id) {
        if (!session.connected) return@LaunchedEffect
        pollChat()
        while (isActive) {
            val pollDelayMs = if (session.herdr.backend == "daemon") {
                if (currentLiveStatus == "working") 450L else 1_500L
            } else {
                1_800L
            }
            delay(pollDelayMs)
            pollChat()
        }
    }

    LaunchedEffect(
        session.sessionId,
        session.hostId,
        item.id,
        agentName,
        effectiveTitle,
        liveStatus,
        chatSnapshot?.statusMessage,
        contextInfo.contextPercent,
    ) {
        sessionManager.reportActiveChatLiveState(
            sessionId = session.sessionId,
            hostId = session.hostId,
            itemId = item.id,
            agentKind = agentName,
            title = effectiveTitle.ifBlank { item.name },
            status = liveStatus,
            statusMessage = chatSnapshot?.statusMessage.orEmpty().ifBlank { item.statusMessage },
            contextPercent = contextInfo.contextPercent,
        )
    }

    DisposableEffect(session.sessionId, item.id) {
        onDispose {
            sessionManager.clearActiveChatLiveState(session.sessionId, item.id)
        }
    }

    LaunchedEffect(session.sessionId, session.connected, item.id, agentName, effectiveCwd) {
        if (!session.connected) return@LaunchedEffect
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

    val activeAtMention = remember(composerText) {
        InlineMentionHelper.findActiveMention(composerText)
    }
    val mentionTargetDir = remember(activeAtMention, effectiveCwd) {
        activeAtMention?.let { InlineMentionHelper.resolveRemoteDir(effectiveCwd, it.subDirRel) }
    }
    LaunchedEffect(session.sessionId, session.connected, mentionTargetDir) {
        if (!session.connected) return@LaunchedEffect
        val dir = mentionTargetDir ?: return@LaunchedEffect
        if (mentionDirCache.containsKey(dir)) return@LaunchedEffect
        mentionLoadingDir = dir
        sessionManager.sftpListDir(session.sessionId, dir).onSuccess { listing ->
            val sorted = listing.entries
                .filterNot { it.name.startsWith(".") }
                .sortedWith(compareByDescending<SftpEntryDto> { it.isDir }.thenBy { it.name.lowercase() })
            mentionDirCache = mentionDirCache + (dir to sorted)
        }
        if (mentionLoadingDir == dir) mentionLoadingDir = null
    }
    val inlineAtMatches = remember(activeAtMention, mentionTargetDir, mentionDirCache) {
        val m = activeAtMention ?: return@remember emptyList<SftpEntryDto>()
        val entries = mentionTargetDir?.let { mentionDirCache[it] }.orEmpty()
        val q = m.nameFilter.trim().lowercase()
        val matched = if (q.isEmpty()) entries else entries.filter { it.name.lowercase().contains(q) }
        matched.take(8)
    }

    // Active /compact lifecycle watcher: polls briskly while compacting and updates Context Ring immediately on done.
    LaunchedEffect(compactingActive) {
        if (!compactingActive) return@LaunchedEffect
        val deadline = System.currentTimeMillis() + 45_000L
        var sawWorking = false
        while (isActive && compactingActive && System.currentTimeMillis() < deadline) {
            delay(1_200)
            pollChat()
            val snap = chatSnapshot
            val nowCompactCount = snap?.messages.orEmpty()
                .count { it.id.startsWith("a-compact-") || it.text.contains("上下文已压缩") }
            val nowPct = snap?.context?.contextPercent ?: -1
            val nowStatus = snap?.status.orEmpty()
            if (nowStatus == "working") sawWorking = true

            val checkpointArrived = nowCompactCount > compactingBaselineCompactCount
            val pctDropped = compactingBaselinePct > 2 && nowPct in 0 until compactingBaselinePct
            val workingFinished = sawWorking && nowStatus == "idle" &&
                (snap?.statusMessage.orEmpty().contains("压缩").not())

            if (checkpointArrived || pctDropped || workingFinished) {
                compactingActive = false
                refreshCapabilities(force = true)
                commandFeedback = if (compactingBaselinePct >= 0 && nowPct >= 0) {
                    "上下文已压缩（${compactingBaselinePct}% → ${nowPct}%）"
                } else {
                    "上下文压缩完成"
                }
                break
            }
        }
        if (compactingActive) {
            compactingActive = false
            pollChat()
            refreshCapabilities(force = true)
        }
    }

    val messages = remember(chatSnapshot) {
        chatSnapshot?.messages.orEmpty()
    }
    val activities = remember(chatSnapshot) {
        chatSnapshot?.activities.orEmpty()
    }
    val runningActivities = remember(activities) {
        activities.filter { it.status == "running" }
    }
    val conversationTurns = remember(messages) {
        ConversationNavigator.buildTurns(messages)
    }

    val isNearBottom by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val total = info.totalItemsCount
            if (total == 0) true
            else {
                val lastVisible = info.visibleItemsInfo.lastOrNull()
                lastVisible != null && lastVisible.index >= total - 2
            }
        }
    }
    val stickyBannerState by remember(conversationTurns, listState, isNearBottom) {
        derivedStateOf {
            ConversationNavigator.resolveStickyState(
                turns = conversationTurns,
                firstVisibleItemIndex = listState.firstVisibleItemIndex,
                isNearBottom = isNearBottom,
            )
        }
    }

    val lastMsgTailLen = messages.lastOrNull()?.let { it.text.length + it.tools.size * 32 + it.thinking.length } ?: 0
    LaunchedEffect(messages.size, outgoingForItem.size, lastMsgTailLen, liveStatus) {
        if (messages.isEmpty() && outgoingForItem.isEmpty()) return@LaunchedEffect
        val totalItems = listState.layoutInfo.totalItemsCount
        val anchorIdx = (totalItems - 1).coerceAtLeast(messages.size + outgoingForItem.size)
        if (!initialScrollDone) {
            listState.scrollToItem(anchorIdx)
            initialScrollDone = true
        } else if (isNearBottom || outgoingForItem.isNotEmpty()) {
            listState.animateScrollToItem(anchorIdx)
        }
    }

    val headlineQuota = remember(capabilities, activeModel) {
        pickHeadlineQuota(capabilities?.quotas.orEmpty(), activeModel)
    }

    val contextPct = contextInfo.contextPercent.coerceIn(-1, 100)
    val (permIcon, permLabel, permTint) = when (effectivePermissionMode.lowercase()) {
        "yolo", "bypass" -> Triple(Icons.Rounded.Bolt, "YOLO", SemanticColors.Coral)
        "plan" -> Triple(Icons.Rounded.Map, "规划", SemanticColors.Indigo)
        "auto", "accept_edits" -> Triple(Icons.Rounded.AutoAwesome, "自动", SemanticColors.Emerald)
        else -> Triple(Icons.Rounded.Security, "默认", cs.onSurfaceVariant)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background)
            .imePadding(),
    ) {
        // Ultra-clean single-row 56dp Chat TopBar (only 2 uncluttered controls on right)
        Surface(
            color = cs.background,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(ExpressiveTokens.TopBarHeight)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ExpressiveIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回",
                    size = 36.dp,
                    onClick = onBack,
                )

                val avatarDotColor = when {
                    isReconnecting -> SemanticColors.Amber
                    session.connected -> SemanticColors.Emerald
                    else -> cs.error
                }
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 30.dp,
                    isAgent = true,
                    status = liveStatus,
                    isDark = isDark,
                    connectionDotColor = avatarDotColor,
                    modifier = Modifier.padding(start = 2.dp),
                )

                // Tappable Title + Model/Effort subtitle
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showModelSheet = true }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stripLeadingHarnessPrefix(effectiveTitle, agentName)
                                .ifBlank { shortPath(effectiveCwd).ifBlank { "对话" } },
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!session.connected || isReconnecting) {
                            val hostShortLabel = session.label.removeSuffix(" · Herdr")
                            ConnectionStatusPill(
                                connected = session.connected,
                                reconnecting = isReconnecting,
                                hostLabel = hostShortLabel,
                                compact = true,
                                onClick = {
                                    if (!session.connected && !isReconnecting) {
                                        onReconnect()
                                    } else {
                                        showControlSheet = true
                                    }
                                },
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = modelSummary,
                            fontSize = 11.5.sp,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "切换模型",
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                // Only 2 clean controls on the right: Live Context/Quota Ring + Unified Control Sheet
                LiveContextQuotaGauge(
                    contextPercent = contextPct,
                    quotaRemainingPercent = headlineQuota?.remainingPercent ?: -1,
                    onClick = { showContextSheet = true },
                )
                ExpressiveIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "会话配置与工具",
                    size = 36.dp,
                    onClick = { showControlSheet = true },
                )
            }
        }

        // Non-destructive SSH connection state banner (keeps cached chat readable during screen-off reconnect)
        ConnectionStateBanner(
            hostId = session.hostId,
            hostLabel = session.label.removeSuffix(" · Herdr"),
            connected = session.connected,
            reconnecting = isReconnecting,
            errorMessage = session.error,
            cachedHint = "已保留聊天记录与草稿，恢复连接后自动同步",
            onReconnect = onReconnect,
        )

        // Sticky Conversation Navigation Header (pinned under TopBar, zero overlap)
        AnimatedVisibility(visible = stickyBannerState != null) {
            val banner = stickyBannerState
            if (banner != null) {
                ConversationStickyHeader(
                    state = banner,
                    onJumpPrev = {
                        val target = banner.prevJumpIndex ?: return@ConversationStickyHeader
                        scope.launch {
                            listState.animateScrollToItem(target.coerceIn(0, (messages.size - 1).coerceAtLeast(0)))
                        }
                    },
                    onJumpNext = {
                        scope.launch {
                            val target = banner.nextJumpIndex
                            if (target != null) {
                                listState.animateScrollToItem(target.coerceIn(0, (messages.size - 1).coerceAtLeast(0)))
                            } else {
                                val anchorIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                listState.animateScrollToItem(anchorIdx)
                            }
                        }
                    },
                    onOpenJumpSheet = { showTurnJumpSheet = true },
                )
            }
        }

        // Live Subagents & Background Tasks Strip (only visible while >= 1 is running)
        AnimatedVisibility(visible = runningActivities.isNotEmpty()) {
            ActiveBackgroundActivityStrip(
                runningActivities = runningActivities,
                totalCount = activities.size,
                onClick = { showActivitySheet = true },
            )
        }

        // Borderless native Chat feed with bottom anchor & floating jump-to-bottom FAB
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (messages.isEmpty() && outgoingForItem.isEmpty()) {
                    if (chatSnapshot == null) {
                        item(key = "chat_shimmer") {
                            ShimmerChatSkeleton()
                        }
                    } else {
                        item(key = "chat_welcome") {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 56.dp, horizontal = 24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                AgentBrandAvatar(
                                    agentKind = agentName,
                                    size = 56.dp,
                                    isAgent = true,
                                    status = liveStatus,
                                    isDark = isDark,
                                )
                                Text(
                                    text = when {
                                        liveStatus == "exited" -> "会话已结束"
                                        liveStatus == "working" -> "正在初始化会话…"
                                        activeModel.isNotBlank() -> modelSummary
                                        else -> "新会话已就绪"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = cs.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = when {
                                        liveStatus == "exited" -> "可查看原始输出或新开会话"
                                        liveStatus == "working" -> "请稍候，首轮消息就绪后将自动同步"
                                        else -> "直接发送消息开始对话，输入 / 调起命令"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    textAlign = TextAlign.Center,
                                )
                                if (effectiveCwd.isNotBlank()) {
                                    Text(
                                        text = shortPath(effectiveCwd),
                                        style = MaterialTheme.typography.labelSmall,
                                        fontFamily = FontFamily.Monospace,
                                        color = cs.onSurfaceVariant.copy(alpha = 0.78f),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (liveStatus == "exited") {
                                    Spacer(Modifier.height(4.dp))
                                    FilledTonalButton(
                                        onClick = { showRawPeek = true },
                                        shape = CircleShape,
                                    ) {
                                        Icon(
                                            Icons.Rounded.Terminal,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text("查看原始输出")
                                    }
                                }
                            }
                        }
                    }
                } else {
                    items(messages, key = { it.id }) { msg ->
                        if (msg.role == "user") {
                            UserChatBubble(
                                message = msg,
                                sessionId = session.sessionId,
                                sessionManager = sessionManager,
                                onOpenImagePreview = { req -> previewImageRequest = req },
                                onOpenFileLink = { link -> previewFileLink = link },
                            )
                        } else {
                            AssistantChatTurn(
                                agentName = agentName,
                                message = msg,
                                codeFont = codeFont,
                                baseCwd = effectiveCwd,
                                onOpenFileLink = { link -> previewFileLink = link },
                                onInspectTool = { tool -> selectedToolDetail = tool },
                            )
                        }
                    }
                    items(outgoingForItem, key = { it.id }) { pending ->
                        PendingUserOutgoingBubble(
                            pending = pending,
                            sessionId = session.sessionId,
                            sessionManager = sessionManager,
                            onOpenImagePreview = { req -> previewImageRequest = req },
                            onOpenFileLink = { link -> previewFileLink = link },
                            onRetry = { sessionManager.retryOutgoingMessage(session.sessionId, session.hostId, item.id, pending.id) },
                            onRestoreDraft = { sessionManager.restoreOutgoingToDraft(session.sessionId, session.hostId, item.id, pending.id) },
                            onDismiss = { sessionManager.dismissOutgoingMessage(session.sessionId, item.id, pending.id) },
                        )
                    }
                }

                if (progressUiState.showThinkingIndicator) {
                    item(key = "thinking_indicator") {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ExpressiveLoadingIndicator(
                                    size = 24.dp,
                                    color = cs.primary,
                                )
                                Text(
                                    text = chatSnapshot?.statusMessage?.ifBlank { null } ?: "思考中…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            ExpressiveWavyProgress(
                                color = cs.primary.copy(alpha = 0.75f),
                                trackColor = cs.surfaceContainerHighest,
                            )
                        }
                    }
                }

                item(key = "bottom_anchor") {
                    Spacer(Modifier.height(4.dp))
                }
            }

            // Floating jump-to-bottom button when user scrolled up
            androidx.compose.animation.AnimatedVisibility(
                visible = !isNearBottom && messages.isNotEmpty(),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 14.dp, bottom = 10.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = cs.secondaryContainer,
                    shadowElevation = 3.dp,
                ) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ArrowDownward,
                        contentDescription = "回到底部",
                        containerColor = cs.secondaryContainer,
                        contentColor = cs.onSecondaryContainer,
                        size = 38.dp,
                        iconSize = 19.dp,
                        onClick = {
                            scope.launch {
                                val anchorIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                                listState.animateScrollToItem(anchorIdx)
                            }
                        },
                    )
                }
            }
        }

        // Native Hook Approval Bridge Card (takes priority over terminal-scraped menus/strips)
        val activeHookApproval = chatSnapshot?.pendingApproval
        fun submitHookApproval(
            requestId: String,
            decision: String,
            message: String = "",
            successFeedback: String,
        ) {
            if (submittingApprovalId != null) return
            submittingApprovalId = requestId
            submittingApprovalDecision = decision
            scope.launch {
                sessionManager.respondHerdrApproval(
                    session.sessionId,
                    requestId,
                    decision,
                    message,
                ).onSuccess { res ->
                    commandFeedback = if (res.delivered) {
                        successFeedback
                    } else {
                        res.message.ifBlank { "审批请求已过期或已在终端处理" }
                    }
                }.onFailure { err ->
                    commandFeedback = err.message ?: "发送审批失败"
                }
                submittingApprovalId = null
                submittingApprovalDecision = null
                delay(300)
                pollChat()
            }
        }
        AnimatedVisibility(visible = activeHookApproval != null) {
            if (activeHookApproval != null) {
                val isSubmittingThis = submittingApprovalId == activeHookApproval.requestId
                NativeHookApprovalCard(
                    approval = activeHookApproval,
                    submittingDecision = if (isSubmittingThis) submittingApprovalDecision else null,
                    onAllow = {
                        submitHookApproval(
                            requestId = activeHookApproval.requestId,
                            decision = "allow",
                            successFeedback = "已允许 ${activeHookApproval.toolName}",
                        )
                    },
                    onDeny = {
                        submitHookApproval(
                            requestId = activeHookApproval.requestId,
                            decision = "deny",
                            message = "Denied from TermKite",
                            successFeedback = "已拒绝 ${activeHookApproval.toolName}",
                        )
                    },
                    onPassthrough = if (session.herdr.backend == "daemon") {
                        null
                    } else {
                        {
                            submitHookApproval(
                                requestId = activeHookApproval.requestId,
                                decision = "passthrough",
                                successFeedback = "已转交电脑终端处理",
                            )
                        }
                    },
                )
            }
        }

        val displayed = chatSnapshot
        val activeInteractive = displayed?.interactivePrompt
        var checkingMenu by remember(memKey) { mutableStateOf(false) }
        if (activeHookApproval == null && displayed != null && activeInteractive != null) {
            fun submitMenu(selection: Int?) {
                if (checkingMenu || !session.connected) return
                checkingMenu = true
                scope.launch {
                    try {
                        val fresh = sessionManager.fetchHerdrChatSnapshot(session.sessionId, item.id).getOrNull()
                        if (sessionManager.activeHerdrConversationKey.value != memKey) return@launch
                        val keys = fresh?.let { verifiedMenuKeys(displayed, it, item.id, selection) }
                        if (keys == null) {
                            commandFeedback = "无法确认当前菜单，未发送按键，请在终端核对"
                        } else {
                            sessionManager.sendHerdrKeys(session.sessionId, item.id, keys)
                                .onFailure { commandFeedback = "按键发送未确认，请在终端核对" }
                            delay(350)
                        }
                        if (sessionManager.activeHerdrConversationKey.value == memKey) pollChat()
                    } finally {
                        checkingMenu = false
                    }
                }
            }
            NativeInteractiveMenuCard(
                prompt = activeInteractive,
                onSelectOption = { submitMenu(it) },
                onCancelEsc = { submitMenu(null) },
            )
        } else if (activeHookApproval == null && (liveStatus == "waiting" || liveStatus == "blocked")) {
            // A waiting state alone does not tell us which input the CLI expects.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = displayed?.statusMessage?.takeIf { it.isNotBlank() } ?: "等待输入",
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onOpenRawTerminal, enabled = session.connected) {
                    Text("在终端确认")
                }
            }
        }

        // Live Compaction Progress Banner (single source of truth while /compact is running)
        AnimatedVisibility(visible = progressUiState.showCompactingBanner) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cs.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Compress,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (progressUiState.compactingDisplayPercent >= 0) {
                                "正在压缩上下文（当前 ${progressUiState.compactingDisplayPercent}%）…"
                            } else {
                                "正在压缩上下文…"
                            },
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = cs.onPrimaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    ExpressiveWavyProgress(
                        color = cs.primary,
                        trackColor = cs.onPrimaryContainer.copy(alpha = 0.16f),
                    )
                }
            }
        }

        // Inline Native Command Feedback Pill (auto-dismissing, zero ghost bubbles)
        AnimatedVisibility(visible = progressUiState.showCommandFeedback) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .clickable { commandFeedback = null },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        if (changingCodexModel) Icons.Rounded.Schedule else Icons.Rounded.Info,
                        contentDescription = null,
                        tint = cs.onSecondaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = commandFeedback.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // Inline Upload/Send Error Banner
        AnimatedVisibility(visible = uploadError != null) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = uploadError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { uploadError = null }, modifier = Modifier.size(26.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "关闭", modifier = Modifier.size(15.dp), tint = cs.onErrorContainer)
                    }
                }
            }
        }

        // Live Inline Slash Command Suggestions
        AnimatedVisibility(visible = inlineSlashMatches.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                items(inlineSlashMatches, key = { it.command }) { spec ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable { applySlashSpec(spec) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Live Inline @File Mention Suggestions
        AnimatedVisibility(visible = activeAtMention != null && inlineSlashMatches.isEmpty()) {
            val mention = activeAtMention
            LazyRow(
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (mentionLoadingDir != null && inlineAtMatches.isEmpty()) {
                    item(key = "mention_loading") {
                        Surface(shape = RoundedCornerShape(14.dp), color = cs.surfaceContainerHigh) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(13.dp), strokeWidth = 1.8.dp)
                                Text("读取工作区文件…", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                }
                items(inlineAtMatches, key = { it.path }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (mention != null) {
                                    val nextText = InlineMentionHelper.applySelection(
                                        currentText = composerText,
                                        mention = mention,
                                        entryName = entry.name,
                                        isDir = entry.isDir,
                                    )
                                    sessionManager.updateChatDraft(session.hostId, item.id, nextText)
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = if (entry.isDir) Icons.Rounded.Folder else Icons.Rounded.Description,
                                contentDescription = null,
                                tint = if (entry.isDir) cs.primary else cs.onSurfaceVariant,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = if (entry.isDir) "${entry.name}/" else entry.name,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = cs.onSurface,
                                maxLines = 1,
                            )
                        }
                    }
                }
                item(key = "mention_browse_all") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.secondaryContainer,
                        modifier = Modifier
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (mention != null) {
                                    val trimmed = composerText.substring(0, mention.startIndex).trimEnd()
                                    sessionManager.updateChatDraft(session.hostId, item.id, trimmed)
                                }
                                showRemoteFileSheet = true
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = cs.onSecondaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = "浏览全部…",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondaryContainer,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        // Pending Attachments Preview Strip (tappable full-screen image zoom & remote file viewer)
        AnimatedVisibility(visible = uploadingAttachment || pendingAttachments.isNotEmpty()) {
            ChatAttachmentPendingStrip(
                uploading = uploadingAttachment,
                attachments = pendingAttachments,
                onPreviewImage = { att ->
                    previewImageRequest = ImagePreviewRequest(
                        title = att.displayName,
                        remotePath = att.remotePath,
                        localPreviewPath = att.localPreviewPath,
                        fallbackThumbnail = att.thumbnail,
                        sizeBytes = att.sizeBytes,
                        pendingAttachmentId = att.id,
                    )
                },
                onPreviewFile = { att ->
                    if (UserMessageAttachmentParser.isImagePath(att.remotePath)) {
                        previewImageRequest = ImagePreviewRequest(
                            title = att.displayName,
                            remotePath = att.remotePath,
                            localPreviewPath = att.localPreviewPath,
                            fallbackThumbnail = att.thumbnail,
                            sizeBytes = att.sizeBytes,
                            pendingAttachmentId = att.id,
                        )
                    } else {
                        previewFileLink = ParsedFileLink(path = att.remotePath)
                    }
                },
                onRemove = { att ->
                    sessionManager.removeChatAttachment(session.sessionId, item.id, att.id)
                },
            )
        }

        // ChatGPT-style Grounded 2-Row Composer Dock:
        // Input sits spaciously on top; bottom toolbar NEVER disappears while typing
        // and smoothly rides down with the keyboard to stay anchored at the bottom.
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 10.dp, top = 12.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 26.dp, max = 148.dp)
                        .padding(end = 4.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (composerText.isEmpty()) {
                        Text(
                            text = "输入消息、@ 文件或 / 命令…",
                            style = MaterialTheme.typography.bodyLarge,
                            color = cs.onSurfaceVariant.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = composerText,
                        onValueChange = { sessionManager.updateChatDraft(session.hostId, item.id, it) },
                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = cs.onSurface),
                        cursorBrush = SolidColor(cs.primary),
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                // Persistent bottom action row inside the composer dock (all uploads unified under '+')
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Add,
                        contentDescription = "图片与文件",
                        containerColor = cs.surfaceContainerHighest,
                        contentColor = cs.onSurface,
                        size = 34.dp,
                        iconSize = 18.dp,
                        onClick = { showAttachmentSheet = true },
                    )
                    // Clean '@' pill to quote remote project files (or trigger inline @ autocomplete)
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainerHighest,
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .clickable { showRemoteFileSheet = true },
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "@",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    // Clean '/' pill for slash commands (no duplicate lightning bolt icon)
                    Surface(
                        shape = CircleShape,
                        color = cs.surfaceContainerHighest,
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .clickable { showSlashSheet = true },
                    ) {
                        Box(
                            modifier = Modifier.padding(horizontal = 11.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = "/",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    // Compact Permission Mode pill right in the composer dock
                    Surface(
                        shape = CircleShape,
                        color = permTint.copy(alpha = if (isDark) 0.18f else 0.12f),
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .clickable { showModeSheet = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = permIcon,
                                contentDescription = "权限模式",
                                tint = permTint,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = permLabel,
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Medium,
                                color = permTint,
                                maxLines = 1,
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    val canSend = !sending && !uploadingAttachment && (composerText.isNotBlank() || pendingAttachments.isNotEmpty())
                    if (liveStatus == "working" && composerText.isBlank() && pendingAttachments.isEmpty()) {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Stop,
                            contentDescription = "停止",
                            containerColor = cs.errorContainer,
                            contentColor = cs.onErrorContainer,
                            size = 36.dp,
                            iconSize = 18.dp,
                            onClick = {
                                scope.launch {
                                    sessionManager.sendHerdrKeys(session.sessionId, item.id, listOf("C-c"))
                                    delay(300)
                                    pollChat()
                                }
                            },
                        )
                    } else {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.ArrowUpward,
                            contentDescription = "发送",
                            enabled = canSend,
                            containerColor = if (canSend) cs.primary else cs.surfaceContainerHighest,
                            contentColor = if (canSend) cs.onPrimary else cs.onSurfaceVariant,
                            size = 36.dp,
                            iconSize = 18.dp,
                            onClick = {
                                if (!session.connected) {
                                    onReconnect()
                                    commandFeedback = "连接已断开，正在重连，输入内容已保留"
                                    return@ExpressiveIconButton
                                }
                                val rawText = composerText.trim()
                                val atts = pendingAttachments
                                // Route pure slash commands through the by-harness native adapter
                                // so query/config/lifecycle commands never leak as dead terminal turns.
                                if (atts.isEmpty() && rawText.startsWith("/")) {
                                    executeHarnessInput(rawText, fromMenuClick = false)
                                    return@ExpressiveIconButton
                                }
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

                                if (composed.isEmpty()) return@ExpressiveIconButton
                                sessionManager.updateChatDraft(session.hostId, item.id, "")
                                sessionManager.clearChatAttachments(session.sessionId, item.id)
                                dispatchPrompt(composed, showOptimistic = true)
                            },
                        )
                    }
                }
            }
        }
    }

    if (showControlSheet) {
        ChatControlSheet(
            agentName = agentName,
            sessionTitle = effectiveTitle.ifBlank { shortPath(effectiveCwd).ifBlank { "对话" } },
            sessionSummary = effectiveSummary,
            hostLabel = session.label.removeSuffix(" · Herdr"),
            hostAddress = session.address,
            connected = session.connected,
            reconnecting = isReconnecting,
            cwd = effectiveCwd,
            modelSummary = modelSummary,
            permissionMode = effectivePermissionMode,
            contextPercent = contextPct,
            quotaRemainingPercent = headlineQuota?.remainingPercent ?: -1,
            totalActivities = activities.size,
            runningActivities = runningActivities.size,
            onDismiss = { showControlSheet = false },
            onReconnectHost = onReconnect,
            onOpenModelPicker = { showModelSheet = true },
            onOpenModeControl = { showModeSheet = true },
            onOpenContextUsage = { showContextSheet = true },
            onOpenSlashCommands = { showSlashSheet = true },
            onOpenBackgroundActivities = { showActivitySheet = true },
            onOpenGitDiff = { showGitDiffSheet = true },
            onOpenResumeHistory = { showResumeSheet = true },
            onOpenHostFiles = onOpenHostFiles,
            onOpenRawTerminal = onOpenRawTerminal,
            onOpenRawOutput = { showRawPeek = true },
            onKillConversation = onKillConversation,
        )
    }

    previewImageRequest?.let { req ->
        FullScreenImagePreviewDialog(
            request = req,
            sessionId = session.sessionId,
            sessionManager = sessionManager,
            onDismiss = { previewImageRequest = null },
            onRemovePending = req.pendingAttachmentId?.let { attId ->
                { sessionManager.removeChatAttachment(session.sessionId, item.id, attId) }
            },
        )
    }

    if (showContextSheet) {
        ChatContextSheet(
            agentName = agentName,
            source = chatSnapshot?.source ?: "herdr",
            contextInfo = if (codexModel != null) contextInfo.copy(model = modelSummary) else contextInfo,
            quotas = capabilities?.quotas.orEmpty(),
            creditsSummary = capabilities?.creditsSummary.orEmpty(),
            loadingQuotas = loadingCapabilities,
            onRefreshQuotas = { refreshCapabilities(force = true) },
            onDismiss = { showContextSheet = false },
            onRunSlashCommand = { cmd -> executeHarnessInput(cmd, fromMenuClick = false) },
            onOpenGitDiff = { showGitDiffSheet = true },
            onOpenResumeHistory = { showResumeSheet = true },
            onOpenModelPicker = { showModelSheet = true },
        )
    }

    if (showModelSheet) {
        ModelPickerSheet(
            agentName = agentName,
            activeModel = activeModel,
            activeEffort = activeEffort,
            activeFastMode = activeFastMode,
            codexModel = codexModel,
            cliVersion = capabilities?.cliVersion.orEmpty(),
            orchestratorConfig = capabilities?.orchestrator ?: OrchestratorConfigDto(),
            discoveredLive = capabilities?.models.orEmpty(),
            transcriptModels = contextInfo.availableModels,
            loadingCapabilities = loadingCapabilities,
            onRefreshCapabilities = { refreshCapabilities(force = true) },
            onDismiss = { showModelSheet = false },
            onSelectModelCommand = { cmd, label ->
                executeHarnessInput(cmd, fromMenuClick = false, displayModelOverride = label)
            },
            onSelectEffort = { level ->
                executeHarnessInput("/effort $level", fromMenuClick = false)
            },
            onToggleFastMode = { enabled ->
                executeHarnessInput(if (enabled) "/fast on" else "/fast off", fromMenuClick = false)
            },
            onApplyOrchestratorConfig = { planner, executor ->
                sessionManager.setAgyOrchestratorConfig(
                    sessionId = session.sessionId,
                    planner = planner.id,
                    executor = executor.id,
                ).map { saved ->
                    capabilities = capabilities?.copy(orchestrator = saved)
                    val allOpts = modelOptionsForAgent(
                        agentKind = agentName,
                        activeModel = activeModel,
                        discoveredLive = capabilities?.models.orEmpty(),
                        transcriptModels = contextInfo.availableModels,
                    )
                    val orchFam = ModelCatalogGrouper.groupModels(allOpts, agentName)
                        .firstOrNull { it.isOrchestrator }
                    val (cmd, label) = ModelCatalogGrouper.resolveOrchestratorCommand(
                        orchestratorFamily = orchFam,
                        plannerOption = planner,
                        executorOption = executor,
                    )
                    executeHarnessInput(cmd, fromMenuClick = false, displayModelOverride = label)
                    commandFeedback = if (planner.id.equals(executor.id, ignoreCase = true)) {
                        "已切换为单模型 → ${planner.label}"
                    } else {
                        "已更新 Orchestrator：${planner.label} → ${executor.label}"
                    }
                }
            },
        )
    }

    if (showEffortSheet) {
        EffortPickerSheet(
            agentName = agentName,
            activeEffort = activeEffort,
            onDismiss = { showEffortSheet = false },
            onSelectEffort = { level ->
                executeHarnessInput("/effort $level", fromMenuClick = false)
            },
        )
    }

    if (showActivitySheet && activities.isNotEmpty()) {
        BackgroundActivitySheet(
            activities = activities,
            codeFont = codeFont,
            onDismiss = { showActivitySheet = false },
            onOpenLogFile = { logPath ->
                previewFileLink = ParsedFileLink(path = logPath)
            },
        )
    }

    if (showTurnJumpSheet && conversationTurns.isNotEmpty()) {
        TurnQuickJumpSheet(
            turns = conversationTurns,
            activeTurnIndex = stickyBannerState?.activeTurnIndex ?: conversationTurns.lastIndex,
            latestReplyTurn = stickyBannerState?.latestReplyTurn,
            onDismiss = { showTurnJumpSheet = false },
            onJumpToItemIndex = { targetIdx ->
                scope.launch {
                    listState.animateScrollToItem(targetIdx.coerceIn(0, (messages.size - 1).coerceAtLeast(0)))
                }
            },
            onJumpToBottom = {
                scope.launch {
                    val anchorIdx = (listState.layoutInfo.totalItemsCount - 1).coerceAtLeast(0)
                    listState.animateScrollToItem(anchorIdx)
                }
            },
        )
    }

    if (showModeSheet) {
        ModeControlSheet(
            agentName = agentName,
            currentPermissionMode = effectivePermissionMode,
            onDismiss = { showModeSheet = false },
            onSendKeys = { keys ->
                commandFeedback = "已切换审批模式 (Shift+Tab)"
                scope.launch {
                    sessionManager.sendHerdrKeys(session.sessionId, item.id, keys)
                    delay(400)
                    pollChat()
                }
            },
            onSendCommand = { cmd -> executeHarnessInput(cmd, fromMenuClick = false) },
            onPrefillCommand = { prefill ->
                sessionManager.updateChatDraft(session.hostId, item.id, prefill)
            },
            onStartNewYoloSession = {
                val normalized = when {
                    agentName.contains("claude", ignoreCase = true) -> "claude"
                    agentName.contains("codex", ignoreCase = true) -> "codex"
                    agentName.contains("cursor", ignoreCase = true) -> "cursor"
                    else -> "agy"
                }
                onStartNewYoloSession(normalized, effectiveCwd)
            },
            onOpenApprovalBridge = if (session.herdr.backend == "daemon") null else ({ showApprovalBridgeSheet = true }),
        )
    }

    if (showApprovalBridgeSheet) {
        HostApprovalBridgeSheet(
            sessionId = session.sessionId,
            sessionManager = sessionManager,
            onDismiss = { showApprovalBridgeSheet = false },
        )
    }

    if (showGitDiffSheet) {
        GitDiffSheet(
            sessionId = session.sessionId,
            cwd = effectiveCwd,
            codeFont = codeFont,
            sessionManager = sessionManager,
            onDismiss = { showGitDiffSheet = false },
        )
    }

    if (showResumeSheet) {
        ResumeHistorySheet(
            sessionId = session.sessionId,
            agentName = agentName,
            currentCwd = effectiveCwd,
            sessionManager = sessionManager,
            onDismiss = { showResumeSheet = false },
            onResumeSession = { historyItem ->
                onResumeHistorySession(harness, historyItem)
            },
        )
    }

    activeHarnessInfo?.let { infoKind ->
        HarnessInfoSheet(
            sessionId = session.sessionId,
            agentName = agentName,
            kind = infoKind,
            cwd = effectiveCwd,
            codeFont = codeFont,
            sessionManager = sessionManager,
            onDismiss = { activeHarnessInfo = null },
        )
    }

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

    if (showAttachmentSheet) {
        AttachmentActionSheet(
            onDismiss = { showAttachmentSheet = false },
            onPickImage = { imagePickerLauncher.launch("image/*") },
            onPickLocalFile = { localFileLauncher.launch(arrayOf("*/*")) },
            onPickRemoteFile = { showRemoteFileSheet = true },
        )
    }

    if (showRemoteFileSheet) {
        RemoteFilePickerSheet(
            sessionId = session.sessionId,
            baseCwd = effectiveCwd,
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
                    sessionManager.addChatAttachment(session.sessionId, item.id, ref)
                }
            },
        )
    }

    previewFileLink?.let { fileLink ->
        ChatRemoteFileViewerSheet(
            sessionId = session.sessionId,
            fileLink = fileLink,
            baseCwd = effectiveCwd,
            codeFont = codeFont,
            preferences = preferences,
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
                    sessionManager.addChatAttachment(session.sessionId, item.id, ref)
                }
            },
        )
    }

    selectedToolDetail?.let { tool ->
        ToolCallDetailSheet(
            tool = tool,
            baseCwd = effectiveCwd,
            codeFont = codeFont,
            onDismiss = { selectedToolDetail = null },
            onOpenFileLink = { link -> previewFileLink = link },
        )
    }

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
                    Text("原始输出", style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(
                        onClick = {
                            showRawPeek = false
                            onOpenRawTerminal()
                        },
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("终端", fontSize = 12.sp)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(16.dp),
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
private fun UserChatBubble(
    message: ChatMessageDto,
    sessionId: Long,
    sessionManager: SessionManager,
    onOpenImagePreview: (ImagePreviewRequest) -> Unit,
    onOpenFileLink: (ParsedFileLink) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val parsed = remember(message.text) {
        UserMessageAttachmentParser.parse(message.text)
    }
    val cleanText = parsed.cleanText
    val imagePaths = parsed.imagePaths
    val filePaths = parsed.filePaths

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (imagePaths.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                items(imagePaths, key = { it }) { remotePath ->
                    RemoteChatImageThumb(
                        sessionId = sessionId,
                        remotePath = remotePath,
                        sessionManager = sessionManager,
                        onClick = { loadedBmp ->
                            onOpenImagePreview(
                                ImagePreviewRequest(
                                    title = UserMessageAttachmentParser.displayFileName(remotePath),
                                    remotePath = remotePath,
                                    fallbackThumbnail = loadedBmp,
                                ),
                            )
                        },
                    )
                }
            }
        }
        if (filePaths.isNotEmpty()) {
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                filePaths.forEach { remotePath ->
                    val displayName = UserMessageAttachmentParser.displayFileName(remotePath)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier
                            .widthIn(max = 280.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .clickable {
                                if (UserMessageAttachmentParser.isImagePath(remotePath)) {
                                    onOpenImagePreview(
                                        ImagePreviewRequest(
                                            title = displayName,
                                            remotePath = remotePath,
                                        ),
                                    )
                                } else {
                                    onOpenFileLink(ParsedFileLink(path = remotePath))
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(RoundedCornerShape(9.dp))
                                    .background(cs.secondaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Description,
                                    contentDescription = null,
                                    tint = cs.onSecondaryContainer,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f, fill = false)) {
                                Text(
                                    text = displayName,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "点击预览文件",
                                    fontSize = 10.5.sp,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }
        if (cleanText.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(
                    topStart = 22.dp,
                    topEnd = 22.dp,
                    bottomStart = 22.dp,
                    bottomEnd = 6.dp,
                ),
                color = cs.primaryContainer,
                modifier = Modifier.widthIn(max = 310.dp),
            ) {
                SelectionContainer {
                    Text(
                        text = cleanText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onPrimaryContainer,
                        lineHeight = 21.sp,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteChatImageThumb(
    sessionId: Long,
    remotePath: String,
    sessionManager: SessionManager,
    onClick: (Bitmap?) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var bmp by remember(sessionId, remotePath) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(sessionId, remotePath) { mutableStateOf(false) }

    LaunchedEffect(sessionId, remotePath) {
        sessionManager.sftpLoadImagePreview(sessionId, remotePath)
            .onSuccess { bmp = it }
            .onFailure { failed = true }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerHigh,
        modifier = Modifier
            .size(width = 140.dp, height = 104.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { onClick(bmp) },
    ) {
        val loaded = bmp
        when {
            loaded != null -> Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = UserMessageAttachmentParser.displayFileName(remotePath),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            failed -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(Icons.Rounded.PhotoLibrary, contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp))
                    Text(
                        text = UserMessageAttachmentParser.displayFileName(remotePath),
                        fontSize = 10.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            else -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
            }
        }
    }
}

@Composable
private fun PendingUserOutgoingBubble(
    pending: PendingOutgoingMessage,
    sessionId: Long,
    sessionManager: SessionManager,
    onOpenImagePreview: (ImagePreviewRequest) -> Unit,
    onOpenFileLink: (ParsedFileLink) -> Unit,
    onRetry: () -> Unit,
    onRestoreDraft: () -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.End,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        UserChatBubble(
            message = ChatMessageDto(id = pending.id, role = "user", text = pending.text),
            sessionId = sessionId,
            sessionManager = sessionManager,
            onOpenImagePreview = onOpenImagePreview,
            onOpenFileLink = onOpenFileLink,
        )
        when (pending.state) {
            OutgoingMessageState.SENDING -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(11.dp),
                        strokeWidth = 1.6.dp,
                        color = cs.primary,
                    )
                    Text(
                        text = "正在发送…",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            OutgoingMessageState.SENT_PENDING_SYNC -> {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        tint = SemanticColors.Emerald,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = "已发送",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }
            OutgoingMessageState.AMBIGUOUS_NEED_RECONCILE -> {
                Surface(
                    shape = CircleShape,
                    color = cs.secondaryContainer,
                    modifier = Modifier.padding(end = 2.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = SemanticColors.Amber,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "响应超时，请核对是否已执行",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSecondaryContainer,
                        )
                        Text(
                            text = "重发",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Text(
                            text = "改回草稿",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRestoreDraft)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "忽略",
                            tint = cs.onSecondaryContainer,
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss),
                        )
                    }
                }
            }
            OutgoingMessageState.FAILED -> {
                Surface(
                    shape = CircleShape,
                    color = cs.errorContainer,
                    modifier = Modifier.padding(end = 2.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = cs.onErrorContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "发送失败",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onErrorContainer,
                        )
                        Text(
                            text = "重试",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.error,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Text(
                            text = "恢复草稿",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRestoreDraft)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "忽略",
                            tint = cs.onErrorContainer,
                            modifier = Modifier
                                .size(14.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onDismiss),
                        )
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
    onOpenFileLink: (ParsedFileLink) -> Unit,
    onInspectTool: (ChatToolCallDto) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var thinkingExpanded by remember(message.id) { mutableStateOf(false) }
    var copiedReply by remember(message.id) { mutableStateOf(false) }
    var telemetryExpanded by remember(message.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val brand = resolveAgentBrand(agentName)
            AgentBrandAvatar(
                agentKind = agentName,
                size = 24.dp,
                isAgent = true,
                status = "idle",
            )
            // When the branded harness icon is shown, omit redundant harness text.
            if (!brand.hasDistinctBrandIcon) {
                Text(
                    text = brand.displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = cs.onSurface,
                )
            }
        }

        if (message.thinking.isNotBlank()) {
            val charCount = message.thinking.length
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = cs.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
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
                            tint = cs.tertiary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = "思考过程 · $charCount 字",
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
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .width(2.dp)
                                    .heightIn(min = 24.dp)
                                    .clip(CircleShape)
                                    .background(cs.tertiary.copy(alpha = 0.5f)),
                            )
                            Text(
                                text = message.thinking,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                lineHeight = 18.sp,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }

        if (message.tools.isNotEmpty()) {
            ToolCallsTimeline(
                messageId = message.id,
                tools = message.tools,
                baseCwd = baseCwd,
                onInspectTool = onInspectTool,
            )
        }

        if (message.text.isNotBlank()) {
            MarkdownMessage(
                markdown = message.text,
                codeFontFamily = codeFont,
                baseCwd = baseCwd,
                onOpenFileLink = onOpenFileLink,
                modifier = Modifier.fillMaxWidth(),
            )

            // Lightweight borderless reply action bar
            val compactTelemetry = remember(message.inputTokens, message.outputTokens, message.tokensPerSecond) {
                MessageTelemetryFormatter.formatTurnCompact(message)
            }
            val canExpandTelemetry = remember(message.inputTokens, message.cacheReadTokens, message.outputTokens, message.durationMs, message.tokensPerSecond) {
                MessageTelemetryFormatter.hasExpandableDetail(message)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (copiedReply) cs.secondaryContainer else Color.Transparent,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable {
                            clipboard.setText(AnnotatedString(message.text))
                            copiedReply = true
                        },
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (copiedReply) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "复制回复",
                            tint = if (copiedReply) SemanticColors.Emerald else cs.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (copiedReply) "已复制" else "复制",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copiedReply) SemanticColors.Emerald else cs.onSurfaceVariant,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (compactTelemetry.isNotEmpty()) {
                    Text(
                        text = compactTelemetry,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant.copy(alpha = 0.8f),
                        maxLines = 1,
                        modifier = Modifier
                            .clip(CircleShape)
                            .then(
                                if (canExpandTelemetry) {
                                    Modifier.clickable { telemetryExpanded = !telemetryExpanded }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }
            AnimatedVisibility(visible = telemetryExpanded && canExpandTelemetry) {
                val detailText = remember(message.inputTokens, message.cacheReadTokens, message.outputTokens, message.durationMs, message.tokensPerSecond) {
                    MessageTelemetryFormatter.formatTurnDetail(message)
                }
                if (detailText.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = cs.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = detailText,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolCallsTimeline(
    messageId: String,
    tools: List<ChatToolCallDto>,
    baseCwd: String,
    onInspectTool: (ChatToolCallDto) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    // Single tool displays directly; >=2 tools collapse into a compact expandable timeline summary
    var expanded by remember(messageId, tools.size) { mutableStateOf(tools.size <= 1) }

    if (tools.size == 1) {
        SingleToolRow(
            tool = tools[0],
            shape = RoundedCornerShape(14.dp),
            baseCwd = baseCwd,
            onInspectTool = onInspectTool,
        )
        return
    }

    val distinctNames = remember(tools) {
        tools.map { it.name.ifBlank { "Tool" } }.distinct().take(3).joinToString(" · ")
    }

    Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
        Surface(
            shape = if (expanded) groupedItemShape(0, tools.size + 1) else RoundedCornerShape(14.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier
                .fillMaxWidth()
                .clip(if (expanded) groupedItemShape(0, tools.size + 1) else RoundedCornerShape(14.dp))
                .clickable { expanded = !expanded },
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Build,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "已执行 ${tools.size} 步",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                )
                Text(
                    text = distinctNames,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                tools.forEachIndexed { idx, tool ->
                    SingleToolRow(
                        tool = tool,
                        shape = groupedItemShape(idx + 1, tools.size + 1),
                        baseCwd = baseCwd,
                        onInspectTool = onInspectTool,
                    )
                }
            }
        }
    }
}

@Composable
private fun SingleToolRow(
    tool: ChatToolCallDto,
    shape: Shape,
    baseCwd: String,
    onInspectTool: (ChatToolCallDto) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val hasFile = remember(tool.summary, baseCwd) { looksLikeFilePath(tool.summary) }
    val isError = tool.status.equals("error", ignoreCase = true)
    val isRunning = tool.status.equals("running", ignoreCase = true)
    val (icon, tint) = toolVisualMeta(tool.name, hasFile, cs.primary, cs.onSurfaceVariant)

    Surface(
        shape = shape,
        color = when {
            isError -> cs.errorContainer.copy(alpha = 0.45f)
            isRunning -> cs.secondaryContainer.copy(alpha = 0.55f)
            else -> cs.surfaceContainer
        },
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable { onInspectTool(tool) },
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            if (isRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 1.8.dp,
                    color = cs.primary,
                )
            } else {
                Icon(
                    imageVector = if (isError) Icons.Rounded.ErrorOutline else icon,
                    contentDescription = null,
                    tint = if (isError) cs.error else tint,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = tool.name,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = if (isError) cs.error else cs.onSurface,
            )
            if (tool.summary.isNotBlank()) {
                Text(
                    text = tool.summary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                    color = if (hasFile) cs.primary else cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            } else {
                Spacer(Modifier.weight(1f))
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "查看工具详情",
                tint = cs.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

private fun toolVisualMeta(
    name: String,
    hasFileLink: Boolean,
    primary: Color,
    muted: Color,
): Pair<ImageVector, Color> {
    val n = name.lowercase()
    return when {
        n.contains("subagent") || n == "agent" || n == "task" || n.contains("swarm") || n.contains("spawn_agent") ->
            Icons.Rounded.Hub to SemanticColors.Violet
        n.contains("schedule") || n.contains("manage_task") || n.contains("workflow") || n.contains("taskoutput") ->
            Icons.Rounded.Schedule to SemanticColors.Indigo
        n.contains("bash") || n.contains("shell") || n.contains("command") || n.contains("exec") || n.contains("term") ->
            Icons.Rounded.Terminal to SemanticColors.Indigo
        n.contains("edit") || n.contains("write") || n.contains("patch") || n.contains("replace") ->
            Icons.Rounded.Edit to SemanticColors.Emerald
        n.contains("search") || n.contains("grep") || n.contains("glob") || n.contains("find") ->
            Icons.Rounded.Search to SemanticColors.Amber
        n.contains("web") || n.contains("http") || n.contains("browser") || n.contains("fetch") ->
            Icons.Rounded.Language to SemanticColors.Violet
        hasFileLink || n.contains("read") || n.contains("file") || n.contains("view") ->
            Icons.Rounded.Description to primary
        else -> Icons.Rounded.Build to muted
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewAiChatSheet(
    sessionId: Long,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    initialAgent: String?,
    initialPermissionMode: AiPermissionMode?,
    initialCwd: String,
    recentCwds: List<String>,
    onDismiss: () -> Unit,
    onStart: (name: String, command: String, cwd: String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedAgent by remember { mutableStateOf(initialAgent ?: preferences.defaultAiAgent) }
    var permissionMode by remember { mutableStateOf(initialPermissionMode ?: preferences.defaultAiPermissionMode) }
    var customCmd by remember { mutableStateOf("") }
    var continueLast by remember { mutableStateOf(preferences.defaultAiContinueLast) }
    var cwd by remember { mutableStateOf(initialCwd) }
    var showDirPicker by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }

    val launchCmd = remember(selectedAgent, permissionMode, continueLast, customCmd) {
        buildAgentLaunchCommand(
            agent = selectedAgent,
            permissionMode = permissionMode,
            model = "",
            continueLast = continueLast,
            customCmd = customCmd,
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("新建对话", style = MaterialTheme.typography.titleLarge)
                Button(
                    enabled = !submitting && launchCmd.isNotBlank(),
                    shape = CircleShape,
                    onClick = {
                        if (submitting) return@Button
                        submitting = true
                        val title = if (selectedAgent == "custom") launchCmd.ifBlank { "AI" } else selectedAgent
                        onStart(title, launchCmd, cwd.trim())
                    },
                ) {
                    Text("启动")
                }
            }

            // Horizontal scrollable agent pills (never truncates Claude / OpenCode)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val agents = listOf(
                    Triple("agy", "Agy", R.drawable.ic_agent_agy_color),
                    Triple("claude", "Claude", R.drawable.ic_agent_claude),
                    Triple("codex", "Codex", R.drawable.ic_agent_codex),
                    Triple("cursor", "Cursor", R.drawable.ic_agent_cursor),
                    Triple("custom", "自定义", null),
                )
                agents.forEach { (id, label, resId) ->
                    val selected = selectedAgent == id
                    val bg = if (selected) cs.primaryContainer else cs.surfaceContainerHigh
                    val fg = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant
                    Surface(
                        shape = CircleShape,
                        color = bg,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { selectedAgent = id },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (resId != null) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(resId),
                                    contentDescription = null,
                                    tint = if (id == "agy") Color.Unspecified else fg,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Terminal,
                                    contentDescription = null,
                                    tint = fg,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = fg,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (selectedAgent == "custom") {
                OutlinedTextField(
                    value = customCmd,
                    onValueChange = { customCmd = it },
                    placeholder = { Text("自定义启动命令…") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                ExpressiveSegmentedGroup(
                    options = listOf(
                        SegmentedOption(AiPermissionMode.DEFAULT, "默认", Icons.Rounded.Security),
                        SegmentedOption(AiPermissionMode.AUTO, "自动", Icons.Rounded.AutoAwesome),
                        SegmentedOption(AiPermissionMode.PLAN, "规划", Icons.Rounded.Map),
                        SegmentedOption(AiPermissionMode.YOLO, "YOLO", Icons.Rounded.Bolt),
                    ),
                    selected = permissionMode,
                    onSelect = { permissionMode = it },
                )
            }

            // SFTP Directory Picker Row (1-tap remote folder browser, aligned to 14dp + 36dp + 12dp grid)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { showDirPicker = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "项目目录",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            text = cwd.trim().ifBlank { "~（默认主目录）" },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (cwd.isNotBlank()) {
                        IconButton(
                            onClick = { cwd = "" },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "恢复默认目录",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "选择目录",
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (recentCwds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    recentCwds.forEach { recent ->
                        CompactPillChip(
                            label = shortPath(recent),
                            selected = cwd.trim() == recent,
                            onClick = { cwd = recent },
                        )
                    }
                }
            }

            if (selectedAgent == "agy" || selectedAgent == "claude" || selectedAgent == "codex" || selectedAgent == "cursor") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { continueLast = !continueLast },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(cs.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = "续接上次会话",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = continueLast, onCheckedChange = { continueLast = it })
                    }
                }
            }
        }
    }

    if (showDirPicker) {
        RemoteDirectoryPickerSheet(
            sessionId = sessionId,
            initialPath = cwd.trim().ifBlank { "~" },
            sessionManager = sessionManager,
            onDismiss = { showDirPicker = false },
            onSelectDirectory = { selectedPath -> cwd = selectedPath },
        )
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
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(cs.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = cs.onTertiaryContainer,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = "${session.label.removeSuffix(" · Herdr")} 未检测到可用的 AI CLI 或 Herdr",
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
            Text(
                text = "在远端安装 agy、codex、claude 或 cursor-agent（需 Python 3），或安装 Herdr 后点击重测。",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onInstall, shape = CircleShape) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("安装 Herdr")
                }
                OutlinedButton(onClick = onRetry, shape = CircleShape) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("重测")
                }
            }
        }
    }
}

private fun shortPath(path: String): String {
    if (path.isBlank()) return ""
    val homeNorm = path.replace(Regex("^/home/[^/]+"), "~")
    return if (homeNorm.length <= 36) homeNorm else "…/" + homeNorm.trimEnd('/').substringAfterLast('/')
}
