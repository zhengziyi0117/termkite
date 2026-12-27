package io.github.zhengziyi0117.termkite.ui.screens

import android.graphics.Bitmap
import android.graphics.Typeface
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Psychology
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.zhengziyi0117.termkite.data.DaemonUiPolicy
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AcpConfigMemory
import io.github.zhengziyi0117.termkite.data.AgentHarness
import io.github.zhengziyi0117.termkite.data.CodexChangeResult
import io.github.zhengziyi0117.termkite.data.CodexModelChange
import io.github.zhengziyi0117.termkite.data.CodexModelState
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.ChatAttachment
import io.github.zhengziyi0117.termkite.data.ChatSnapshotRefresh
import io.github.zhengziyi0117.termkite.data.ConversationKeys
import io.github.zhengziyi0117.termkite.data.BotHandoff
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
import io.github.zhengziyi0117.termkite.data.SessionIdFormatter
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.SessionResetGuard
import io.github.zhengziyi0117.termkite.data.SessionResetPolicy
import io.github.zhengziyi0117.termkite.data.SessionResetSendOutcome
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.data.isLegacyCompactionInProgress
import io.github.zhengziyi0117.termkite.data.resolveChatProgressUiState
import io.github.zhengziyi0117.termkite.nativecore.AgentCapabilitiesDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.HistorySessionDto
import io.github.zhengziyi0117.termkite.nativecore.OrchestratorConfigDto
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import io.github.zhengziyi0117.termkite.ui.components.localizeDaemonStatus
import io.github.zhengziyi0117.termkite.ui.components.AcpQuestionCard
import io.github.zhengziyi0117.termkite.ui.components.ActiveBackgroundActivityStrip
import io.github.zhengziyi0117.termkite.ui.components.AgentBrandAvatar
import io.github.zhengziyi0117.termkite.ui.components.AttachmentActionSheet
import io.github.zhengziyi0117.termkite.ui.components.BackgroundActivitySheet
import io.github.zhengziyi0117.termkite.ui.components.BotAction
import io.github.zhengziyi0117.termkite.ui.components.BotSessionStatus
import io.github.zhengziyi0117.termkite.ui.components.ChatAttachmentPendingStrip
import io.github.zhengziyi0117.termkite.ui.components.ChatContextSheet
import io.github.zhengziyi0117.termkite.ui.components.ChatControlSheet
import io.github.zhengziyi0117.termkite.ui.components.ChatRemoteFileViewerSheet
import io.github.zhengziyi0117.termkite.ui.components.ConnectionStateBanner
import io.github.zhengziyi0117.termkite.ui.components.ConnectionStatusPill
import io.github.zhengziyi0117.termkite.ui.components.ConversationStickyHeader
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveEmptyState
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveMiniStat
import io.github.zhengziyi0117.termkite.ui.components.ExpressivePullToRefreshBox
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTopBar
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveWavyProgress
import io.github.zhengziyi0117.termkite.ui.components.FullScreenImagePreviewDialog
import io.github.zhengziyi0117.termkite.ui.components.GitDiffSheet
import io.github.zhengziyi0117.termkite.ui.components.HarnessInfoSheet
import io.github.zhengziyi0117.termkite.ui.components.ImagePreviewRequest
import io.github.zhengziyi0117.termkite.ui.components.LiveContextQuotaGauge
import io.github.zhengziyi0117.termkite.ui.components.MarkdownMessage
import io.github.zhengziyi0117.termkite.ui.components.ModeControlSheet
import io.github.zhengziyi0117.termkite.ui.components.AcpDangerousModeDialog
import io.github.zhengziyi0117.termkite.ui.components.CodexFullAccessDialog
import io.github.zhengziyi0117.termkite.ui.components.codexAccessBadge
import io.github.zhengziyi0117.termkite.ui.components.ModelOption
import io.github.zhengziyi0117.termkite.ui.components.ModelPickerSheet
import io.github.zhengziyi0117.termkite.ui.components.ApprovalCard
import io.github.zhengziyi0117.termkite.ui.components.ParsedFileLink
import io.github.zhengziyi0117.termkite.ui.components.QueuedPromptsStrip
import io.github.zhengziyi0117.termkite.ui.components.RemoteFilePickerSheet
import io.github.zhengziyi0117.termkite.ui.components.ResumeHistorySheet
import io.github.zhengziyi0117.termkite.ui.components.ShimmerChatSkeleton
import io.github.zhengziyi0117.termkite.ui.components.ShimmerListSkeleton
import io.github.zhengziyi0117.termkite.ui.components.SlashCommandSheet
import io.github.zhengziyi0117.termkite.ui.components.ToolCallDetailSheet
import io.github.zhengziyi0117.termkite.ui.components.TurnQuickJumpSheet
import io.github.zhengziyi0117.termkite.ui.components.UserMessageAttachmentParser
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.ListLeadingIcon
import io.github.zhengziyi0117.termkite.ui.components.delegatedActivityKind
import io.github.zhengziyi0117.termkite.ui.components.remoteFileIcon
import io.github.zhengziyi0117.termkite.ui.components.toolIcon
import io.github.zhengziyi0117.termkite.ui.components.looksLikeFilePath
import io.github.zhengziyi0117.termkite.ui.components.mergeSlashCommands
import io.github.zhengziyi0117.termkite.ui.components.effectiveContextPercent
import io.github.zhengziyi0117.termkite.ui.components.formatTokenCount
import io.github.zhengziyi0117.termkite.ui.components.permissionModeShortBadge
import io.github.zhengziyi0117.termkite.ui.components.modelOptionsForAgent
import io.github.zhengziyi0117.termkite.ui.components.pickHeadlineQuota
import io.github.zhengziyi0117.termkite.ui.components.resolveAgentBrand
import io.github.zhengziyi0117.termkite.ui.components.stripLeadingHarnessPrefix
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalResources
import io.github.zhengziyi0117.termkite.BuildConfig
import io.github.zhengziyi0117.termkite.R
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiScreen(
    sessions: List<ActiveSession>,
    selectedSessionId: Long?,
    dashboards: Map<Long, AiDashboardDto>,
    reconnectingHostIds: Set<String>,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onSelectHostSession: (Long) -> Unit,
    onReconnectSession: (ActiveSession) -> Unit,
    onAccountTerminal: (String) -> Unit,
    onOpenProjectTerminal: (ActiveSession, targetId: String?) -> Unit,
    onOpenHostFiles: () -> Unit,
    onOpenHosts: () -> Unit,
) {
    val localized = LocalResources.current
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

    val activeConversationKey by sessionManager.activeAiConversationKey.collectAsStateWithLifecycle()
    var cachedOpenedItem by remember(currentSession?.hostId) { mutableStateOf<AiItemDto?>(null) }
    var loading by remember { mutableStateOf(false) }
    var hostMenuOpen by remember { mutableStateOf(false) }
    var showAccounts by remember(currentSession?.sessionId, currentSession?.connected) { mutableStateOf(false) }
    var showDiagnostic by remember(currentSession?.sessionId) { mutableStateOf(false) }
    var showNewChatSheet by remember(currentSession?.sessionId) { mutableStateOf(false) }
    var prefillNewChatCwd by remember(currentSession?.sessionId) { mutableStateOf("") }
    var prefillNewChatAgent by remember(currentSession?.sessionId) { mutableStateOf<String?>(null) }
    var prefillNewChatPerm by remember(currentSession?.sessionId) { mutableStateOf<AiPermissionMode?>(null) }
    val context = LocalContext.current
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
            sessionManager.setActiveAiConversation(null, null)
        }
    }

    // Only poll the session list while connected and the list view itself is visible.
    LaunchedEffect(currentSession?.sessionId, currentSession?.connected, currentSession?.ai?.installed, openedItem != null) {
        val sess = currentSession ?: return@LaunchedEffect
        if (!sess.connected || !sess.ai.installed || openedItem != null) return@LaunchedEffect
        val sid = sess.sessionId
        loading = dashboards[sid] == null
        sessionManager.refreshAiDashboard(sid, force = false)
        loading = false
        while (isActive) {
            delay(3_500)
            sessionManager.refreshAiDashboard(sid, force = false)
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
                icon = Icons.Outlined.AutoAwesome,
                title = localized.getString(R.string.ai_connect_to_a_host_to_start_an_ai_chat),
                actionLabel = localized.getString(R.string.ai_select_host),
                actionIcon = Icons.Outlined.Dns,
                onAction = onOpenHosts,
            )
        }
        return
    }

    val currentHostLabel = currentSession.label
    val isCurrentReconnecting = reconnectingHostIds.contains(currentSession.hostId)

    val accountsEnabled = currentSession.connected && currentSession.ai.installed && !isCurrentReconnecting
    var accountsVersion by remember(currentSession.sessionId) { mutableStateOf(0) }
    if (showAccounts && accountsEnabled) {
        key(currentSession.sessionId) {
            AiAccountsSheet(
                session = currentSession,
                manager = sessionManager,
                onTerminal = { onAccountTerminal(currentSession.hostId) },
                onChanged = { accountsVersion++ },
                onDismiss = { showAccounts = false },
            )
        }
    }
    if (openedItem != null) {
        val latestItem = dashboards[currentSession.sessionId]?.items?.find { it.id == openedItem.id } ?: openedItem
        var route by remember(currentSession.sessionId) { mutableStateOf<Pair<AiItemDto, AiItemDto>?>(null) }
        val returnTo = route?.takeIf { BotHandoff.sameSession(it.second, latestItem) }?.first
        fun back() {
            val previous = dashboards[currentSession.sessionId]?.items?.singleOrNull {
                returnTo != null && BotHandoff.sameSession(it, returnTo)
            }
            route = null
            cachedOpenedItem = previous
            sessionManager.setActiveAiConversation(currentSession.sessionId, previous?.id)
        }
        BackHandler { back() }
        key(currentSession.hostId, latestItem.id) {
            AiChatView(
                session = currentSession,
                isReconnecting = isCurrentReconnecting,
                item = latestItem,
                preferences = preferences,
                sessionManager = sessionManager,
                onReconnect = { onReconnectSession(currentSession) },
                onBack = { back() },
                returnTo = returnTo,
                onHandoff = { from, recipient ->
                    route = from to recipient
                    cachedOpenedItem = recipient
                    sessionManager.setActiveAiConversation(currentSession.sessionId, recipient.id)
                },
                onOpenHostFiles = onOpenHostFiles,
                onAccounts = if (accountsEnabled) ({ showAccounts = true }) else null,
                accountsVersion = accountsVersion,
                onOpenProjectTerminal = { onOpenProjectTerminal(currentSession, latestItem.id) },
                onKillConversation = {
                    scope.launch {
                        sessionManager.killAiItem(currentSession.sessionId, latestItem.id)
                        cachedOpenedItem = null
                        sessionManager.setActiveAiConversation(null, null)
                    }
                },
                onStartNewSessionWithMode = { agentId, cwd, mode ->
                    cachedOpenedItem = null
                    sessionManager.setActiveAiConversation(null, null)
                    prefillNewChatAgent = agentId
                    prefillNewChatCwd = cwd
                    prefillNewChatPerm = mode
                    showNewChatSheet = true
                },
                onResumeHistorySession = { agentKind, historyItem ->
                    val request = HarnessCommandAdapter.resumeRequest(
                        AgentHarness.fromAgentKind(agentKind), historyItem.id, historyItem.cwd,
                        AiPermissionMode.DEFAULT, agentKind,
                    )
                    if (request == null) {
                        Toast.makeText(context, localized.getString(R.string.ai_session_id_or_project_folder_is_missing_cannot_resume), Toast.LENGTH_LONG).show()
                    } else {
                        scope.launch {
                            sessionManager.createAiSession(currentSession.sessionId, request)
                                .onSuccess { created ->
                                    cachedOpenedItem = created
                                    sessionManager.setActiveAiConversation(currentSession.sessionId, created.id)
                                }
                                .onFailure { err ->
                                    Toast.makeText(context, err.message ?: localized.getString(R.string.ai_could_not_resume), Toast.LENGTH_LONG).show()
                                }
                        }
                    }
                },
            )
        }
        return
    }

    val dashboard = dashboards[currentSession.sessionId]
    val probe = currentSession.ai
    val allItems = dashboard?.items.orEmpty()
    val workingCount = allItems.count { it.status == "working" }
    val waitingCount = allItems.count { it.status == "waiting" }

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
                        contentDescription = localized.getString(R.string.ai_back_to_hosts),
                        size = 36.dp,
                        onClick = onOpenHosts,
                    )
                },
                titleExtra = {
                    Icon(
                        Icons.Rounded.KeyboardArrowDown,
                        contentDescription = localized.getString(R.string.daemon_host_menu),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    ConnectionStatusPill(
                        connected = currentSession.connected,
                        reconnecting = isCurrentReconnecting,
                        hostLabel = localized.getString(R.string.ai_connected),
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
                onTitleClick = { hostMenuOpen = true },
                actions = {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = if (currentSession.connected) localized.getString(R.string.ai_refresh) else localized.getString(R.string.ai_reconnect),
                        onClick = {
                            if (!currentSession.connected) {
                                onReconnectSession(currentSession)
                            } else {
                                scope.launch {
                                    loading = true
                                    sessionManager.refreshAi(currentSession.sessionId)
                                    loading = false
                                }
                            }
                        },
                    )
                    if (DaemonUiPolicy.launchable(probe).isNotEmpty()) {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Add,
                            contentDescription = localized.getString(R.string.ai_new_ai_chat),
                            containerColor = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer,
                            onClick = {
                                if (!currentSession.connected) {
                                    onReconnectSession(currentSession)
                                    statusBanner = localized.getString(R.string.ai_disconnected_reconnecting)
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
                                reconnectingHostIds.contains(s.hostId) -> localized.getString(R.string.ai_reconnecting)
                                s.connected -> ""
                                else -> localized.getString(R.string.ai_disconnected)
                            }
                            Text("${s.label}$stateSuffix")
                        },
                        trailingIcon = {
                            if (s.sessionId == currentSession.sessionId) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        },
                        onClick = {
                            hostMenuOpen = false
                            onSelectHostSession(s.sessionId)
                        },
                    )
                }
                DropdownMenuItem(
                    text = { Text(localized.getString(R.string.accounts_title)) },
                    enabled = accountsEnabled,
                    onClick = { hostMenuOpen = false; showAccounts = true },
                )
                DropdownMenuItem(
                    text = { Text(localized.getString(R.string.daemon_diagnostic)) },
                    onClick = { hostMenuOpen = false; showDiagnostic = true },
                )
            }
            if (showDiagnostic) {
                DaemonDiagnosticDialog(currentSession.connected, currentSession.ai) { showDiagnostic = false }
            }
        }

        // Non-destructive connection state banner (keeps cached AI session list intact on screen-off drop)
        ConnectionStateBanner(
            hostId = currentSession.hostId,
            hostLabel = currentHostLabel,
            connected = currentSession.connected,
            reconnecting = isCurrentReconnecting,
            errorMessage = currentSession.error,
            cachedHint = localized.getString(R.string.ai_the_session_list_is_saved_and_will_sync_after_reconnecti),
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
                            contentDescription = localized.getString(R.string.ai_close),
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        if (DaemonUiPolicy.launchable(probe).isEmpty() && allItems.isEmpty()) {
            AiSetupCard(
                session = currentSession,
                loading = loading,
                onRetry = {
                    scope.launch {
                        loading = true
                        sessionManager.refreshAi(currentSession.sessionId)
                        loading = false
                    }
                },
            )
            return
        }

        ExpressivePullToRefreshBox(
            isRefreshing = loading,
            onRefresh = {
                scope.launch {
                    loading = true
                    sessionManager.refreshAi(currentSession.sessionId)
                    loading = false
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (loading && allItems.isEmpty()) {
                ShimmerListSkeleton(rowCount = 6)
            } else if (allItems.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center,
                ) {
                    ExpressiveEmptyState(
                        icon = Icons.Outlined.AutoAwesome,
                        title = localized.getString(R.string.ai_start_your_first_ai_chat),
                        actionLabel = localized.getString(R.string.ai_start_chat),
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
                    itemsIndexed(allItems, key = { _, it -> it.id }) { idx, item ->
                        ConversationRowItem(
                            item = item,
                            isDark = isDark,
                            shape = groupedItemShape(idx, allItems.size),
                            onOpenChat = {
                                cachedOpenedItem = item
                                sessionManager.setActiveAiConversation(currentSession.sessionId, item.id)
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
                hostId = currentSession.hostId,
                probe = currentSession.ai,
                preferences = preferences,
                sessionManager = sessionManager,
                initialAgent = prefillNewChatAgent,
                initialPermissionMode = prefillNewChatPerm,
                initialCwd = prefillNewChatCwd,
                recentCwds = recentCwds,
                onDismiss = {
                    showNewChatSheet = false
                    prefillNewChatAgent = null
                    prefillNewChatCwd = ""
                    prefillNewChatPerm = null
                },
                onStart = { request ->
                    showNewChatSheet = false
                    prefillNewChatAgent = null
                    prefillNewChatCwd = ""
                    prefillNewChatPerm = null
                    statusBanner = localized.getString(R.string.ai_starting, request.harness)
                    scope.launch {
                        sessionManager.createAiSession(currentSession.sessionId, request)
                            .onSuccess { created ->
                                statusBanner = null
                                cachedOpenedItem = created
                                sessionManager.setActiveAiConversation(currentSession.sessionId, created.id)
                            }
                            .onFailure { err ->
                                statusBanner = localized.getString(R.string.ai_could_not_start, err.message)
                            }
                    }
                },
            )
        }

    }
}

@Composable
private fun ConversationRowItem(
    item: AiItemDto,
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
                    if (item.runningActivities > 0) {
                        Surface(
                            shape = CircleShape,
                            color = cs.primaryContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.PendingActions,
                                    contentDescription = null,
                                    tint = cs.onPrimaryContainer,
                                    modifier = Modifier.size(11.dp),
                                )
                                Text(
                                    text = LocalResources.current.getString(
                                        R.string.ai_running_activities_badge,
                                        item.runningActivities,
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = cs.onPrimaryContainer,
                                    maxLines = 1,
                                )
                            }
                        }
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

                val baseSubline = LocalResources.current.localizeDaemonStatus(item.statusMessage).ifBlank { shortPath(item.cwd) }
                val shortSid = SessionIdFormatter.shorten(item.sessionId)
                val subline = listOfNotNull(
                    if (BuildConfig.VERSION_NAME.endsWith("-preview") && item.sleeping) {
                        LocalResources.current.getString(R.string.bot_sleeping)
                    } else null,
                    baseSubline.takeIf { it.isNotBlank() },
                    shortSid.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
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
                        color = cs.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
// Bound reading and typing line lengths without recreating the chat at a breakpoint.
private val ChatContentMaxWidth = 840.dp

@Composable
private fun OmittedHistoryNotice(count: ULong) {
    Text(
        text = LocalResources.current.getString(R.string.chat_omitted_history, count.toString()),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun TruncatedMessageNotice(msg: ChatMessageDto) {
    val res = LocalResources.current
    val parts = buildList {
        if (msg.textTruncated) add(res.getString(R.string.chat_partial_text))
        if (msg.thinkingTruncated) add(res.getString(R.string.chat_partial_thinking))
        if (msg.toolsTruncated) add(res.getString(R.string.chat_partial_tools))
    }
    Text(
        text = res.getString(R.string.chat_partial_message, parts.joinToString(" · ")),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 4.dp),
    )
}

@Composable
private fun AiChatView(
    session: ActiveSession,
    isReconnecting: Boolean,
    item: AiItemDto,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onReconnect: () -> Unit,
    onBack: () -> Unit,
    returnTo: AiItemDto?,
    onHandoff: (AiItemDto, AiItemDto) -> Unit,
    onOpenHostFiles: () -> Unit,
    onAccounts: (() -> Unit)?,
    accountsVersion: Int,
    onOpenProjectTerminal: () -> Unit,
    onKillConversation: () -> Unit,
    onStartNewSessionWithMode: (agentId: String, cwd: String, mode: AiPermissionMode) -> Unit,
    onResumeHistorySession: (String, HistorySessionDto) -> Unit,
) {
    val localized = LocalResources.current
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
        mutableStateOf<AiChatSnapshotDto?>(sessionManager.getCachedChatSnapshot(session.hostId, item.id))
    }
    var appliedRevision by remember(memKey) {
        mutableStateOf(sessionManager.cachedChatRevision(session.hostId, item.id, session.sessionId))
    }
    var verifiedSnapshot by remember(memKey, session.connected) { mutableStateOf<AiChatSnapshotDto?>(null) }
    val activeMemKey by rememberUpdatedState(memKey)
    val isConnected by rememberUpdatedState(session.connected)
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
    var reloadingPermission by remember(memKey) { mutableStateOf(false) }
    var pendingAcpConfigSave by remember(memKey) { mutableStateOf(false) }
    var lastObservedAcpSessionId by remember(session.hostId, item.id) { mutableStateOf("") }
    var lastObservedAcpSig by remember(session.hostId, item.id) { mutableStateOf<String?>(null) }
    var pendingDangerousSessionId by remember(memKey) { mutableStateOf("") }
    var resetGeneration by remember(memKey) { mutableStateOf(0L) }
    var resetClearedItemMeta by remember(session.hostId, item.id) { mutableStateOf(false) }
    var initialScrollDone by remember(item.id) { mutableStateOf(false) }
    var optimisticModelLabel by remember(session.hostId, item.id) { mutableStateOf<String?>(null) }
    var optimisticEffort by remember(session.hostId, item.id) { mutableStateOf<String?>(null) }
    var optimisticFastMode by remember(session.hostId, item.id) { mutableStateOf<Boolean?>(null) }
    var mentionDirCache by remember(session.hostId, item.id) { mutableStateOf<Map<String, List<SftpEntryDto>>>(emptyMap()) }
    var mentionLoadingDir by remember(session.hostId, item.id) { mutableStateOf<String?>(null) }

    var showControlSheet by remember(memKey) { mutableStateOf(false) }
    var showContextSheet by remember(memKey) { mutableStateOf(false) }
    var submittingApprovalId by remember(item.id) { mutableStateOf<String?>(null) }
    var submittingApprovalDecision by remember(item.id) { mutableStateOf<String?>(null) }
    var showSlashSheet by remember(memKey) { mutableStateOf(false) }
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
    var cancellingQueuedIds by remember(memKey) { mutableStateOf<Set<String>>(emptySet()) }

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
    val isAgyAgent = remember(agentName) { ModelCatalogGrouper.isAgyAgent(agentName) }
    val contextInfo = chatSnapshot?.context ?: ChatContextInfoDto(cwd = item.cwd)
    val liveContext = verifiedSnapshot?.takeIf {
        isConnected && !resettingSession && !reloadingPermission && it.targetId == item.id
    }?.context ?: ChatContextInfoDto()
    val preview = BuildConfig.VERSION_NAME.endsWith("-preview")
    val sleeping = preview && (verifiedSnapshot?.sleeping ?: (item.sleeping || chatSnapshot?.sleeping == true))
    val consult = if (preview) verifiedSnapshot?.consult else null
    val handoffSource = if (preview && liveContext.sessionId.isNotBlank()) {
        BotHandoff.source(item, verifiedSnapshot)
    } else null
    val consultReady = !sending && !compactingActive && !changingCodexModel && canStartConsult(handoffSource, verifiedSnapshot)
    var botAction by remember(memKey, liveContext.sessionId) { mutableStateOf<BotAction?>(null) }
    val picker = remember(liveContext, harness) { DaemonUiPolicy.picker(liveContext, harness) }
    val controls = liveContext.supportedControls
    val negotiatedModeOption = picker.mode
    val modelPanelLabel = when {
        picker.modelChoices.isNotEmpty() -> localized.getString(R.string.ai_model)
        picker.parameters.isNotEmpty() -> localized.getString(R.string.ai_session_parameters)
        else -> null
    }
    var showModelSheet by remember(memKey, liveContext.sessionId, picker.canConfigureModel) { mutableStateOf(false) }
    var showModeSheet by remember(memKey, liveContext.sessionId, negotiatedModeOption != null) { mutableStateOf(false) }
    var confirmFull by remember(memKey, liveContext.sessionId, isConnected, resettingSession) { mutableStateOf(false) }
    var confirmAcpDangerous by remember(memKey, liveContext.sessionId, isConnected, resettingSession) { mutableStateOf(false) }
    val fullCommand = if (isConnected && !resettingSession) {
        DaemonUiPolicy.fullAccessCommand(item.id, liveContext.sessionId, verifiedSnapshot)
    } else null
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
    val effectivePermissionMode = contextInfo.permissionMode
        .ifBlank { capabilities?.defaultPermissionMode.orEmpty() }
    val codexModel = if (harness == AgentHarness.CODEX) CodexModelState.resolve(contextInfo, capabilities) else null
    val safeContextModel = contextInfo.model.takeUnless { ModelCatalogGrouper.isInternalWorkerModel(it) }.orEmpty()
    val activeModel = codexModel?.id ?: optimisticModelLabel?.takeIf { it.isNotBlank() }
        ?: safeContextModel.ifBlank { capabilities?.defaultModel.orEmpty() }
    val activeEffort = when {
        codexModel != null -> codexModel.effort
        else -> optimisticEffort?.takeIf { it.isNotBlank() }
            ?: contextInfo.reasoningEffort?.takeIf { it.isNotBlank() }
            ?: ModelCatalogGrouper.extractEffortFromModel(activeModel)
            ?: capabilities?.defaultEffort.orEmpty()
    }
    val activeFastMode = when {
        codexModel != null -> codexModel.fast
        else -> optimisticFastMode ?: (contextInfo.fastMode || capabilities?.fastMode == true)
    }
    val cursorContextSize = contextInfo.sessionOptions.firstOrNull { it.id == "context" }?.currentValue.orEmpty()
    val displayModelSource = optimisticModelLabel?.takeIf { it.isNotBlank() }
        ?: contextInfo.modelLabel.ifBlank { activeModel }
    val effectiveCliVersion = capabilities?.cliVersion?.ifBlank { null } ?: contextInfo.agentVersion
    val effectiveOrchestratorConfig = remember(capabilities?.orchestrator, effectiveCliVersion) {
        val base = capabilities?.orchestrator ?: OrchestratorConfigDto()
        if (base.supportsRoleConfig || !ModelCatalogGrouper.agyVersionSupportsOrchestratorRoles(effectiveCliVersion)) {
            base
        } else {
            base.copy(supportsRoleConfig = true)
        }
    }
    val modelSummary = when {
        codexModel != null -> codexModel.summary()
        isAgyAgent -> ModelCatalogGrouper.formatCompactHeaderModel(
            displayModelSource, activeEffort, activeFastMode, effectiveOrchestratorConfig.planner,
        )
        harness == AgentHarness.ACP -> displayModelSource
        harness == AgentHarness.CURSOR -> ModelCatalogGrouper.formatCursorModelSummary(
            label = displayModelSource,
            effort = activeEffort,
            contextSize = cursorContextSize,
            fast = activeFastMode,
        )
        else -> ModelCatalogGrouper.formatCompactHeaderModel(
            displayModelSource, activeEffort, activeFastMode, effectiveOrchestratorConfig.planner,
        )
    }
    val resolvedContextPct = effectiveContextPercent(contextInfo)
    val progressUiState = resolveChatProgressUiState(
        liveStatus = liveStatus,
        statusMessage = chatSnapshot?.statusMessage,
        compactingActive = compactingActive,
        compactingBaselinePct = compactingBaselinePct,
        currentContextPct = resolvedContextPct,
        commandFeedback = commandFeedback,
    )

    LaunchedEffect(commandFeedback, changingCodexModel, resettingSession, reloadingPermission) {
        if (commandFeedback != null && !changingCodexModel && !resettingSession && !reloadingPermission) {
            delay(2_800)
            commandFeedback = null
        }
    }

    fun applyChatSnapshot(snap: AiChatSnapshotDto, requestGeneration: Long) {
        if (!ChatSnapshotRefresh.accepts(
                snap,
                item.id,
                // Reopening an unchanged waiting card still needs one live verification.
                if (verifiedSnapshot == null && snap.cacheRevision == appliedRevision) appliedRevision - 1 else appliedRevision,
                isCurrentConnection = isConnected && activeMemKey == memKey,
                isResetSettled = !resettingSession && requestGeneration == resetGeneration,
            )
        ) return
        verifiedSnapshot = snap
        appliedRevision = snap.cacheRevision
        val prevModel = chatSnapshot?.context?.model.orEmpty()
        val prevEffort = chatSnapshot?.context?.reasoningEffort.orEmpty()
        val prevFast = chatSnapshot?.context?.fastMode
        val prevMsgCount = chatSnapshot?.messages?.size ?: 0
        chatSnapshot = snap
        sessionManager.rememberChatSnapshot(session.hostId, session.sessionId, snap)
        if (snap.source == "acp_daemon" && snap.context.sessionId.isNotBlank()) {
            val acpSig = buildString {
                append(snap.context.model)
                append('\u0000')
                append(snap.context.permissionMode)
                snap.context.sessionOptions
                    .sortedBy { it.id }
                    .forEach { opt ->
                        append('\u0001')
                        append(opt.id)
                        append('=')
                        append(opt.currentValue)
                    }
            }
            val sessionConfigChanged = lastObservedAcpSessionId == snap.context.sessionId &&
                lastObservedAcpSig != null &&
                lastObservedAcpSig != acpSig
            if (pendingAcpConfigSave || sessionConfigChanged) {
                sessionManager.rememberAcpConfig(
                    hostId = session.hostId,
                    harness = snap.agentKind.ifBlank { agentName },
                    context = snap.context,
                )
                pendingAcpConfigSave = false
            }
            lastObservedAcpSessionId = snap.context.sessionId
            lastObservedAcpSig = acpSig
        }
        if (snap.messages.isNotEmpty() || snap.sessionTitle.isNotBlank()) {
            resetClearedItemMeta = false
        }
        val nextModel = snap.context.model
        val nextEffort = snap.context.reasoningEffort.orEmpty()
        val lastRole = snap.messages.lastOrNull()?.role.orEmpty()
        val assistantArrived = snap.messages.size > prevMsgCount && lastRole.equals("assistant", ignoreCase = true)
        if (nextModel.isNotBlank() && (nextModel != prevModel || assistantArrived)) {
            optimisticModelLabel = null
            optimisticEffort = null
        } else if (nextEffort.isNotBlank() && nextEffort != prevEffort) {
            optimisticEffort = null
        }
        if (prevFast != null && snap.context.fastMode != prevFast) {
            optimisticFastMode = null
        }
        sessionManager.reconcileOutgoingMessages(
            session.sessionId,
            item.id,
            snap.messages,
            snap.queuedPrompts.map { it.text },
        )
    }

    suspend fun pollChat() {
        if (!isConnected || activeMemKey != memKey || resettingSession) return
        val requestGeneration = resetGeneration
        sessionManager.fetchAiChatSnapshot(session.sessionId, item.id)
            .onSuccess { applyChatSnapshot(it, requestGeneration) }
    }

    suspend fun refreshAfterReload() {
        resetGeneration += 1L
        verifiedSnapshot = null
        pollChat()
    }

    fun reloadAcpPermissionMode(targetMode: String) {
        if (!isConnected || resettingSession || reloadingPermission || activeMemKey != memKey) return
        if (!DaemonUiPolicy.canReloadAcpDangerousMode(item.id, liveContext.sessionId, verifiedSnapshot)) {
            commandFeedback = localized.getString(R.string.ai_dangerous_mode_reload_busy)
            return
        }
        val enteringYolo = AcpConfigMemory.isDangerousPermissionMode(targetMode)
        reloadingPermission = true
        commandFeedback = localized.getString(R.string.ai_reloading_permission_mode)
        scope.launch {
            try {
                val res = sessionManager.reloadAiSession(
                    sessionId = session.sessionId,
                    targetId = item.id,
                    model = "",
                    permissionMode = if (enteringYolo) "yolo" else targetMode,
                )
                if (!isConnected || activeMemKey != memKey) return@launch
                if (res.getOrNull()?.reloaded == true) {
                    if (!enteringYolo) {
                        pendingAcpConfigSave = true
                    }
                    refreshAfterReload()
                    commandFeedback = localized.getString(
                        if (enteringYolo) R.string.ai_dangerous_mode_enabled
                        else R.string.ai_dangerous_mode_disabled,
                    )
                } else {
                    commandFeedback = res.exceptionOrNull()?.message
                        ?: localized.getString(R.string.daemon_control_unavailable)
                }
            } finally {
                reloadingPermission = false
            }
        }
    }

    fun refreshCapabilities(force: Boolean) {
        if (!session.connected) return
        scope.launch {
            loadingCapabilities = true
            sessionManager.discoverAiAgentCapabilities(
                sessionId = session.sessionId,
                agentKind = agentName,
                cwd = effectiveCwd,
                forceRefresh = force,
            ).onSuccess { capabilities = it }
            loadingCapabilities = false
        }
    }

    fun dispatchPrompt(
        promptText: String,
        showOptimistic: Boolean = true,
        pendingFeedback: String? = null,
        successFeedback: String? = null,
        onFailed: () -> Unit = {},
    ) {
        val clean = promptText.trim()
        if (clean.isEmpty()) return
        if (pendingFeedback != null) commandFeedback = pendingFeedback
        sessionManager.sendAiPromptReliable(
            sessionId = session.sessionId,
            hostId = session.hostId,
            targetId = item.id,
            text = clean,
            trackOptimistic = showOptimistic,
            onAccepted = {
                if (successFeedback != null) commandFeedback = successFeedback
                pollChat()
            },
            onUntrackedFailure = { message ->
                onFailed()
                commandFeedback = message
            },
        )
        if (pendingFeedback == null) {
            scope.launch {
                delay(650)
                pollChat()
            }
        }
    }

    fun executeHarnessInput(
        rawText: String,
        fromMenuClick: Boolean = false,
        displayModelOverride: String? = null,
        successFeedbackOverride: String? = null,
    ) {
        if (!picker.permits(rawText)) {
            commandFeedback = localized.getString(R.string.daemon_control_unavailable)
            return
        }
        fun clearSubmittedDraft() {
            if (HarnessCommandAdapter.shouldClearComposerDraft(composerText, rawText, fromMenuClick)) {
                sessionManager.updateChatDraft(session.hostId, item.id, "")
            }
        }
        val nativeAcp = verifiedSnapshot?.source == "acp_daemon"
        when (val action = HarnessCommandAdapter.resolve(harness, rawText, fromMenuClick, nativeAcp)) {
            is HarnessCommandAction.OpenContextAndUsage -> {
                clearSubmittedDraft()
                showContextSheet = true
                if (action.refreshLive) refreshCapabilities(force = true)
            }
            HarnessCommandAction.OpenModelPicker, HarnessCommandAction.OpenEffortPicker -> {
                clearSubmittedDraft()
                showModelSheet = true
            }
            HarnessCommandAction.OpenModeAndPermissions -> {
                clearSubmittedDraft()
                showModeSheet = true
            }
            HarnessCommandAction.OpenGitDiff -> {
                clearSubmittedDraft()
                showGitDiffSheet = true
            }
            HarnessCommandAction.OpenResumeHistory -> {
                clearSubmittedDraft()
                showResumeSheet = true
            }
            is HarnessCommandAction.OpenSkillsAndCommands -> {
                clearSubmittedDraft()
                showSlashSheet = true
            }
            is HarnessCommandAction.OpenHarnessInfo -> {
                clearSubmittedDraft()
                activeHarnessInfo = action.kind
            }
            HarnessCommandAction.InvalidCodexSetting -> {
                commandFeedback = localized.getString(R.string.ai_check_the_codex_model_id_reasoning_effort_or_speed_setti)
            }
            is CodexModelChange -> {
                if (!session.connected || changingCodexModel) {
                    commandFeedback = if (changingCodexModel) localized.getString(R.string.ai_waiting_for_codex_to_confirm) else localized.getString(R.string.ai_disconnected_settings_were_not_sent)
                    return
                }
                clearSubmittedDraft()
                changingCodexModel = true
                commandFeedback = localized.getString(R.string.ai_waiting_for_codex_to_confirm)
                val sent = sessionManager.sendCodexModelChange(session.sessionId, item.id, action)
                scope.launch {
                    try {
                        val updates = snapshotFlow { chatSnapshot?.context }
                        commandFeedback = when (action.checkResult(sent.await(), contextInfo, updates)) {
                            CodexChangeResult.CONFIRMED -> localized.getString(R.string.ai_codex_settings_updated)
                            CodexChangeResult.UNCONFIRMED -> localized.getString(R.string.ai_codex_did_not_confirm_the_settings_refresh_the_session)
                            CodexChangeResult.FAILED -> localized.getString(R.string.ai_could_not_send_settings_to_codex_check_your_connection)
                        }
                    } finally {
                        changingCodexModel = false
                    }
                }
            }
            is HarnessCommandAction.SwitchModelSilent -> {
                clearSubmittedDraft()
                val shown = displayModelOverride?.takeIf { it.isNotBlank() } ?: action.displayModel
                val rawTarget = action.commandToSend.removePrefix("/model ").trim()
                val markAcpSave = chatSnapshot?.source == "acp_daemon"
                if (markAcpSave) pendingAcpConfigSave = true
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
                dispatchPrompt(
                    action.commandToSend,
                    showOptimistic = false,
                    pendingFeedback = localized.getString(R.string.ai_switching_model),
                    successFeedback = successFeedbackOverride
                        ?: localized.getString(R.string.ai_model_switched_to, shown),
                    onFailed = {
                        optimisticModelLabel = null
                        if (markAcpSave) pendingAcpConfigSave = false
                    },
                )
            }
            is HarnessCommandAction.SwitchEffortSilent -> {
                clearSubmittedDraft()
                val previousEffort = optimisticEffort
                val markAcpSave = chatSnapshot?.source == "acp_daemon"
                if (markAcpSave) pendingAcpConfigSave = true
                optimisticEffort = action.effort
                dispatchPrompt(
                    action.commandToSend,
                    showOptimistic = false,
                    pendingFeedback = localized.getString(R.string.ai_setting_reasoning_effort),
                    successFeedback = localized.getString(R.string.ai_reasoning_effort_set_to, ModelCatalogGrouper.effortDisplayLabel(action.effort)),
                    onFailed = {
                        optimisticEffort = previousEffort
                        if (markAcpSave) pendingAcpConfigSave = false
                    },
                )
            }
            is HarnessCommandAction.ToggleFastModeSilent -> {
                clearSubmittedDraft()
                val previousFast = optimisticFastMode
                val markAcpSave = chatSnapshot?.source == "acp_daemon"
                if (markAcpSave) pendingAcpConfigSave = true
                optimisticFastMode = action.explicitEnabled ?: !activeFastMode
                dispatchPrompt(
                    action.commandToSend,
                    showOptimistic = false,
                    pendingFeedback = localized.getString(R.string.ai_updating_fast_mode),
                    successFeedback = action.feedbackText,
                    onFailed = {
                        optimisticFastMode = previousFast
                        if (markAcpSave) pendingAcpConfigSave = false
                    },
                )
            }
            is HarnessCommandAction.RunSilentControl -> {
                val head = action.commandToSend.trim().substringBefore(' ').lowercase()
                if (head == "/mode" && chatSnapshot?.source == "acp_daemon") {
                    val targetMode = action.commandToSend.substringAfter(' ').trim()
                    val currentlyYolo = AcpConfigMemory.isDangerousPermissionMode(effectivePermissionMode) ||
                        AcpConfigMemory.isDangerousPermissionMode(negotiatedModeOption?.currentValue.orEmpty())
                    val targetIsYolo = AcpConfigMemory.isDangerousPermissionMode(targetMode)
                    if (targetIsYolo != currentlyYolo) {
                        if (!AcpConfigMemory.supportsDangerousMode(agentName)) {
                            commandFeedback = localized.getString(R.string.daemon_control_unavailable)
                            return
                        }
                        if (!DaemonUiPolicy.canReloadAcpDangerousMode(item.id, liveContext.sessionId, verifiedSnapshot)) {
                            commandFeedback = localized.getString(R.string.ai_dangerous_mode_reload_busy)
                            return
                        }
                        if (targetIsYolo) {
                            pendingDangerousSessionId = liveContext.sessionId
                            confirmAcpDangerous = true
                        } else {
                            clearSubmittedDraft()
                            reloadAcpPermissionMode(targetMode)
                        }
                        return
                    }
                    if (targetIsYolo) {
                        clearSubmittedDraft()
                        return
                    }
                }
                if (harness == AgentHarness.CODEX && head == "/mode") {
                    val mode = action.commandToSend.substringAfter(' ')
                    if (mode == "full" && fullCommand != null) {
                        confirmFull = true
                    } else if (!DaemonUiPolicy.canSelectCodexMode(mode, negotiatedModeOption)) {
                        commandFeedback = localized.getString(R.string.daemon_control_unavailable)
                    } else {
                        clearSubmittedDraft()
                        dispatchPrompt(action.commandToSend, false, localized.getString(R.string.ai_updating),
                            localized.getString(R.string.codex_mode_next))
                    }
                    return
                }
                clearSubmittedDraft()
                if (head == "/mode" || head == "/option" || head == "/fast" || head == "/effort") {
                    val markAcpSave = chatSnapshot?.source == "acp_daemon"
                    if (markAcpSave) pendingAcpConfigSave = true
                    dispatchPrompt(
                        action.commandToSend,
                        showOptimistic = false,
                        pendingFeedback = localized.getString(R.string.ai_updating),
                        successFeedback = if (nativeAcp) {
                            localized.getString(R.string.acp_settings_updated)
                        } else action.feedbackText,
                        onFailed = {
                            if (markAcpSave) pendingAcpConfigSave = false
                        },
                    )
                    return
                }
                val isCompact = action.commandToSend.trim().startsWith("/compact", ignoreCase = true)
                if (isCompact) {
                    compactingBaselinePct = contextInfo.contextPercent
                    compactingBaselineCompactCount = chatSnapshot?.messages.orEmpty()
                        .count { it.id.startsWith("a-compact-") }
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
                    hasPendingApproval = chatSnapshot?.pendingApproval != null || chatSnapshot?.pendingQuestion != null,
                )
                if (guard is SessionResetGuard.Blocked) {
                    if (guard.shouldReconnect) onReconnect()
                    commandFeedback = guard.message
                    return
                }
                clearSubmittedDraft()
                resettingSession = true
                resetGeneration += 1L
                commandFeedback = localized.getString(R.string.ai_creating_session)
                val sent = sessionManager.sendSessionReset(session.sessionId, item.id, action.commandToSend)
                scope.launch {
                    var refreshAfterReset = false
                    try {
                        val outcome = SessionResetPolicy.classifySendOutcome(sent.await())
                        if (!isConnected || activeMemKey != memKey) return@launch
                        when (outcome) {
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
                                verifiedSnapshot = null
                                chatSnapshot = SessionResetPolicy.buildResetSnapshot(
                                    previous = chatSnapshot,
                                    targetId = item.id,
                                    agentKind = agentName,
                                    cwd = effectiveCwd,
                                    fallbackPermissionMode = effectivePermissionMode,
                                )
                                commandFeedback = action.feedbackText
                                refreshAfterReset = true
                            }
                            SessionResetSendOutcome.Ambiguous -> {
                                commandFeedback = localized.getString(R.string.ai_waiting_to_confirm_the_new_session_refresh_in_a_moment)
                                refreshAfterReset = true
                            }
                            is SessionResetSendOutcome.Failed -> {
                                commandFeedback = localized.getString(R.string.ai_could_not_create_session, outcome.message)
                            }
                        }
                    } finally {
                        resettingSession = false
                    }
                    if (refreshAfterReset) {
                        sessionManager.refreshAiDashboard(session.sessionId, force = true)
                        pollChat()
                    }
                }
            }
            is HarnessCommandAction.PrefillComposer -> {
                sessionManager.updateChatDraft(session.hostId, item.id, action.prefill)
            }
            is HarnessCommandAction.SendAsAiTurn -> {
                clearSubmittedDraft()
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
                    .onFailure { err -> uploadError = localized.getString(R.string.ai_upload_failed, err.message) }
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
                    .onFailure { err -> uploadError = localized.getString(R.string.ai_upload_failed, err.message) }
                uploadingAttachment = false
            }
        }
    }

    val currentLiveStatus by rememberUpdatedState(liveStatus)
    val chatLifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(chatLifecycle, session.sessionId, session.connected, item.id) {
        if (!session.connected) return@LaunchedEffect
        chatLifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            launch {
                while (isActive) {
                    if (!resettingSession) {
                        val requestGeneration = resetGeneration
                        sessionManager.peekAiChatSnapshot(session.sessionId, item.id, appliedRevision)
                            ?.let { applyChatSnapshot(it, requestGeneration) }
                    }
                    delay(ChatSnapshotRefresh.peekIntervalMs(currentLiveStatus == "working"))
                }
            }
            while (isActive) {
                pollChat()
                delay(ChatSnapshotRefresh.RECOVERY_INTERVAL_MS)
            }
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
        chatSnapshot?.activities?.count { it.status == "running" } ?: 0,
        resolvedContextPct,
    ) {
        val bgRunning = chatSnapshot?.activities?.count { it.status == "running" } ?: 0
        val liveStatusMessage = chatSnapshot?.statusMessage.orEmpty().ifBlank {
            if (liveStatus != "working" && bgRunning > 0) {
                localized.getString(R.string.ai_running_activities_live_status, bgRunning)
            } else {
                item.statusMessage
            }
        }
        sessionManager.reportActiveChatLiveState(
            sessionId = session.sessionId,
            hostId = session.hostId,
            itemId = item.id,
            agentKind = agentName,
            title = effectiveTitle.ifBlank { item.name },
            status = liveStatus,
            statusMessage = liveStatusMessage,
            contextPercent = resolvedContextPct,
        )
    }

    DisposableEffect(session.sessionId, item.id) {
        onDispose {
            sessionManager.clearActiveChatLiveState(session.sessionId, item.id)
        }
    }

    LaunchedEffect(session.sessionId, session.connected, item.id, agentName, effectiveCwd, sleeping) {
        if (!session.connected || sleeping) return@LaunchedEffect
        if (capabilities == null) {
            loadingCapabilities = true
            sessionManager.discoverAiAgentCapabilities(
                sessionId = session.sessionId,
                agentKind = agentName,
                cwd = effectiveCwd,
                forceRefresh = false,
            ).onSuccess { capabilities = it }
            loadingCapabilities = false
        }
    }

    val allSlashCommands = remember(agentName, capabilities, picker) {
        mergeSlashCommands(agentName, capabilities?.commands.orEmpty()).filter { picker.permits(it.command) }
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
                .count { it.id.startsWith("a-compact-") }
            val nowPct = snap?.context?.contextPercent ?: -1
            val nowStatus = snap?.status.orEmpty()
            if (nowStatus == "working") sawWorking = true

            val checkpointArrived = nowCompactCount > compactingBaselineCompactCount
            val pctDropped = compactingBaselinePct > 2 && nowPct in 0 until compactingBaselinePct
            val workingFinished = sawWorking && nowStatus == "idle" &&
                !isLegacyCompactionInProgress(snap?.statusMessage)

            if (checkpointArrived || pctDropped || workingFinished) {
                compactingActive = false
                refreshCapabilities(force = true)
                commandFeedback = if (compactingBaselinePct >= 0 && nowPct >= 0) {
                    localized.getString(R.string.ai_context_compacted_7b5fdb, compactingBaselinePct, nowPct)
                } else {
                    localized.getString(R.string.ai_context_compacted_19d4af)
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
    val queuedPrompts = remember(chatSnapshot) {
        chatSnapshot?.queuedPrompts.orEmpty()
    }
    val queuePaused = liveStatus == "error" ||
        chatSnapshot?.pendingApproval != null ||
        chatSnapshot?.pendingQuestion != null
    val runningActivities = remember(activities) {
        activities.filter { it.status == "running" }
    }
    val omittedMessages = chatSnapshot?.omittedMessages ?: 0uL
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
        } else if (isNearBottom && !listState.isScrollInProgress) {
            if (liveStatus == "working") {
                listState.scrollToItem(anchorIdx)
            } else {
                listState.animateScrollToItem(anchorIdx)
            }
        }
    }

    val headlineQuota = remember(capabilities, activeModel) {
        pickHeadlineQuota(capabilities?.quotas.orEmpty(), activeModel)
    }

    val contextPct = resolvedContextPct
    val nextAccess = negotiatedModeOption?.currentValue
        ?.takeIf { it.isNotBlank() && it != effectivePermissionMode }
    val (permIcon, permLabel, permTint) = if (harness == AgentHarness.CODEX) {
        codexAccessBadge(nextAccess ?: effectivePermissionMode, pending = nextAccess != null)
    } else permissionModeShortBadge(effectivePermissionMode)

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
                    contentDescription = localized.getString(R.string.ai_back),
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
                    connectionDotColor = avatarDotColor,
                    modifier = Modifier.padding(start = 2.dp),
                )

                // Tappable Title + Model/Effort subtitle
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .then(if (picker.canConfigureModel) Modifier.clickable { showModelSheet = true } else Modifier)
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stripLeadingHarnessPrefix(effectiveTitle, agentName)
                                .ifBlank { shortPath(effectiveCwd).ifBlank { localized.getString(R.string.ai_chats) } },
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (!session.connected || isReconnecting) {
                            val hostShortLabel = session.label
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
                            contentDescription = localized.getString(R.string.ai_switch_model),
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(14.dp),
                        )
                    }
                }

                // Only 2 clean controls on the right: Live Context/Quota Ring + Unified Control Sheet
                LiveContextQuotaGauge(
                    contextPercent = contextPct,
                    quotaRemainingPercent = headlineQuota?.remainingPercent ?: -1,
                    windowLabel = if (contextPct < 0 && contextInfo.contextWindow > 0L) {
                        formatTokenCount(contextInfo.contextWindow)
                    } else {
                        ""
                    },
                    onClick = { showContextSheet = true },
                )
                ExpressiveIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = localized.getString(R.string.ai_session_settings_and_tools),
                    size = 36.dp,
                    onClick = { showControlSheet = true },
                )
            }
        }

        // Non-destructive SSH connection state banner (keeps cached chat readable during screen-off reconnect)
        ConnectionStateBanner(
            hostId = session.hostId,
            hostLabel = session.label,
            connected = session.connected,
            reconnecting = isReconnecting,
            errorMessage = session.error,
            cachedHint = localized.getString(R.string.ai_chat_history_and_drafts_are_saved_and_will_sync_after_re),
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

        BotSessionStatus(sleeping, effectiveSummary, consult, onOpenDetails = { showControlSheet = true })

        // Subagents & Background Tasks Strip (live while running, summary once finished)
        AnimatedVisibility(visible = activities.isNotEmpty()) {
            ActiveBackgroundActivityStrip(
                activities = activities,
                onClick = { showActivitySheet = true },
            )
        }

        // Borderless native Chat feed with bottom anchor & floating jump-to-bottom FAB
        Box(
            modifier = Modifier
                .weight(1f)
                .align(Alignment.CenterHorizontally)
                .widthIn(max = ChatContentMaxWidth)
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
                    } else if (omittedMessages != 0uL) {
                        item(key = "chat_omitted_only") { OmittedHistoryNotice(omittedMessages) }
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
                                )
                                Text(
                                    text = when {
                                        liveStatus == "exited" -> localized.getString(R.string.ai_session_ended)
                                        liveStatus == "working" -> localized.getString(R.string.ai_initializing_session)
                                        activeModel.isNotBlank() -> modelSummary
                                        else -> localized.getString(R.string.ai_new_session_ready)
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                    color = cs.onSurface,
                                    textAlign = TextAlign.Center,
                                )
                                Text(
                                    text = when {
                                        liveStatus == "exited" -> localized.getString(R.string.ai_start_a_new_session)
                                        liveStatus == "working" -> localized.getString(R.string.ai_the_chat_will_sync_once_the_first_turn_is_ready)
                                        else -> localized.getString(R.string.ai_send_a_message_to_start_the_chat_type_for_commands)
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
                            }
                        }
                    }
                } else {
                    itemsIndexed(messages, key = { _, msg -> msg.id }) { index, msg ->
                        // Keep notices inside the existing keyed item: navigator indices stay
                        // stable and a snapshot update never initiates an extra scroll.
                        Column(modifier = Modifier.fillMaxWidth()) {
                            if (index == 0 && omittedMessages != 0uL) OmittedHistoryNotice(omittedMessages)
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
                                    message = msg,
                                    codeFont = codeFont,
                                    baseCwd = effectiveCwd,
                                    onOpenFileLink = { link -> previewFileLink = link },
                                    onInspectTool = { tool -> selectedToolDetail = tool },
                                    returning = returnTo != null,
                                    onShare = if (handoffSource != null && BotHandoff.canQuote(msg)) {
                                        { botAction = BotAction.Share(msg, returnTo) }
                                    } else null,
                                )
                            }
                            if (msg.hasTruncatedContent) TruncatedMessageNotice(msg)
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
                                    text = localized.localizeDaemonStatus(chatSnapshot?.statusMessage.orEmpty())
                                        .ifBlank { localized.getString(R.string.ai_thinking) },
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
                        contentDescription = localized.getString(R.string.ai_back_to_bottom),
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

        val decisionSnapshot = verifiedSnapshot?.takeIf { isConnected && it.targetId == item.id }
        val activeApproval = decisionSnapshot?.pendingApproval?.takeIf { it.targetId == item.id }
        fun submitApproval(
            requestId: String,
            decision: String,
            message: String = "",
            successFeedback: String,
        ) {
            if (submittingApprovalId != null || !isConnected || activeMemKey != memKey ||
                !DaemonUiPolicy.permitsDecision(item.id, verifiedSnapshot, requestId, decision)) return
            submittingApprovalId = requestId
            submittingApprovalDecision = decision
            scope.launch {
                sessionManager.respondAiApproval(
                    session.sessionId,
                    item.id,
                    requestId,
                    decision,
                    message,
                ).onSuccess { res ->
                    commandFeedback = if (res.delivered) {
                        successFeedback
                    } else {
                        res.message.ifBlank { localized.getString(R.string.ai_this_approval_request_expired_or_was_already_handled) }
                    }
                }.onFailure { err ->
                    commandFeedback = err.message ?: localized.getString(R.string.ai_could_not_send_approval_decision)
                }
                submittingApprovalId = null
                submittingApprovalDecision = null
                delay(300)
                pollChat()
            }
        }
        AnimatedVisibility(visible = activeApproval != null) {
            if (activeApproval != null) {
                val isSubmittingThis = submittingApprovalId == activeApproval.requestId
                ApprovalCard(
                    approval = activeApproval,
                    submittingDecision = if (isSubmittingThis) submittingApprovalDecision else null,
                    onAllow = {
                        submitApproval(
                            requestId = activeApproval.requestId,
                            decision = "allow",
                            successFeedback = if (activeApproval.harness == "codex" && activeApproval.toolName == "Permissions") {
                                localized.getString(R.string.codex_granted_turn)
                            } else localized.getString(R.string.ai_allowed_once, activeApproval.toolName),
                        )
                    },
                    onDeny = {
                        submitApproval(
                            requestId = activeApproval.requestId,
                            decision = "deny",
                            message = "Denied from TermKite",
                            successFeedback = localized.getString(R.string.ai_denied, activeApproval.toolName),
                        )
                    },
                )
            }
        }

        val displayed = chatSnapshot
        val activeQuestion = decisionSnapshot?.pendingQuestion
        AnimatedVisibility(visible = activeApproval == null && activeQuestion != null) {
            if (activeQuestion != null) {
                AcpQuestionCard(
                    question = activeQuestion,
                    submitting = submittingApprovalId == activeQuestion.requestId,
                    onSubmit = { answersJson ->
                        submitApproval(
                            requestId = activeQuestion.requestId,
                            decision = "answer",
                            message = answersJson,
                            successFeedback = localized.getString(R.string.ai_answer_submitted),
                        )
                    },
                    onDismiss = {
                        submitApproval(
                            requestId = activeQuestion.requestId,
                            decision = "cancel",
                            successFeedback = localized.getString(R.string.ai_question_dismissed),
                        )
                    },
                )
            }
        }
        if (activeApproval == null && activeQuestion == null && (liveStatus == "waiting" || liveStatus == "blocked")) {
            // A waiting state alone does not tell us which input the CLI expects.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = localized.localizeDaemonStatus(displayed?.statusMessage.orEmpty())
                        .ifBlank { localized.getString(R.string.ai_waiting_for_input) },
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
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
                                localized.getString(R.string.ai_compacting_context_used, progressUiState.compactingDisplayPercent)
                            } else {
                                localized.getString(R.string.ai_compacting_context)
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
                        Icon(Icons.Rounded.Close, contentDescription = localized.getString(R.string.ai_close), modifier = Modifier.size(15.dp), tint = cs.onErrorContainer)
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
                                Text(localized.getString(R.string.ai_reading_workspace_files), style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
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
                                imageVector = remoteFileIcon(entry.name, entry.isDir),
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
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
                                imageVector = Icons.Outlined.FolderOpen,
                                contentDescription = null,
                                tint = cs.onSecondaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = localized.getString(R.string.ai_browse_all),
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

        AnimatedVisibility(visible = queuedPrompts.isNotEmpty()) {
            QueuedPromptsStrip(
                queuedPrompts = queuedPrompts,
                paused = queuePaused,
                cancellingIds = cancellingQueuedIds,
                onCancel = { queued ->
                    if (!session.connected) {
                        onReconnect()
                        return@QueuedPromptsStrip
                    }
                    cancellingQueuedIds = cancellingQueuedIds + queued.id
                    scope.launch {
                        try {
                            sessionManager.cancelQueuedPrompt(session.sessionId, item.id, queued.id)
                                .onSuccess { res ->
                                    if (res.removed && res.text.isNotBlank()) {
                                        val existing = sessionManager.chatDrafts.value[draftKey].orEmpty()
                                        val restored = if (existing.isBlank()) res.text else "$existing\n${res.text}"
                                        sessionManager.updateChatDraft(session.hostId, item.id, restored)
                                        commandFeedback = localized.getString(R.string.ai_queued_restored_to_draft)
                                    }
                                    pollChat()
                                }
                                .onFailure { err ->
                                    commandFeedback = err.message ?: localized.getString(R.string.ai_could_not_cancel_task)
                                }
                        } finally {
                            cancellingQueuedIds = cancellingQueuedIds - queued.id
                        }
                    }
                },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        }

        // ChatGPT-style Grounded 2-Row Composer Dock:
        // Input sits spaciously on top; bottom toolbar NEVER disappears while typing
        // and smoothly rides down with the keyboard to stay anchored at the bottom.
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = cs.surfaceContainerHigh,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .widthIn(max = ChatContentMaxWidth)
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
                        val isWorkingClean = liveStatus == "working" &&
                            chatSnapshot?.pendingApproval == null &&
                            chatSnapshot?.pendingQuestion == null
                        Text(
                            text = localized.getString(
                                if (isWorkingClean) R.string.ai_message_while_working else R.string.ai_message_file_or_command,
                            ),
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
                        contentDescription = localized.getString(
                            if (consultReady) R.string.bot_consult_actions else R.string.ai_images_and_files,
                        ),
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
                    // Keep elevated access visible even if the live controls are temporarily unavailable.
                    if (negotiatedModeOption != null || AcpConfigMemory.isDangerousPermissionMode(effectivePermissionMode) ||
                        (harness == AgentHarness.CODEX && effectivePermissionMode in setOf("full", "auto", "approve-for-me"))
                    ) Surface(
                        shape = CircleShape,
                        color = permTint.copy(alpha = if (isDark) 0.18f else 0.12f),
                        modifier = Modifier
                            .height(34.dp)
                            .clip(CircleShape)
                            .then(if (negotiatedModeOption != null) Modifier.clickable { showModeSheet = true } else Modifier),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                imageVector = permIcon,
                                contentDescription = localized.getString(R.string.ai_permission_mode),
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
                    val onStopClick: () -> Unit = {
                        scope.launch {
                            sessionManager.cancelAiTurn(session.sessionId, item.id)
                                .onFailure { commandFeedback = it.message ?: localized.getString(R.string.ai_could_not_cancel_task) }
                            delay(300)
                            pollChat()
                        }
                    }
                    if (liveStatus == "working" && composerText.isBlank() && pendingAttachments.isEmpty()) {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Stop,
                            contentDescription = localized.getString(R.string.ai_stop),
                            containerColor = cs.errorContainer,
                            contentColor = cs.onErrorContainer,
                            size = 36.dp,
                            iconSize = 18.dp,
                            onClick = onStopClick,
                        )
                    } else {
                        if (liveStatus == "working") {
                            ExpressiveIconButton(
                                icon = Icons.Rounded.Stop,
                                contentDescription = localized.getString(R.string.ai_stop),
                                containerColor = cs.errorContainer,
                                contentColor = cs.onErrorContainer,
                                size = 34.dp,
                                iconSize = 17.dp,
                                onClick = onStopClick,
                            )
                        }
                        ExpressiveIconButton(
                            icon = Icons.Rounded.ArrowUpward,
                            contentDescription = localized.getString(R.string.ai_send),
                            enabled = canSend,
                            containerColor = if (canSend) cs.primary else cs.surfaceContainerHighest,
                            contentColor = if (canSend) cs.onPrimary else cs.onSurfaceVariant,
                            size = 36.dp,
                            iconSize = 18.dp,
                            onClick = {
                                if (!session.connected) {
                                    onReconnect()
                                    commandFeedback = localized.getString(R.string.ai_reconnecting_your_input_is_saved)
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
            sessionTitle = effectiveTitle.ifBlank { shortPath(effectiveCwd).ifBlank { localized.getString(R.string.ai_chats) } },
            sessionSummary = effectiveSummary,
            sleeping = sleeping,
            consult = consult,
            hostLabel = session.label,
            hostAddress = session.address,
            connected = session.connected,
            reconnecting = isReconnecting,
            cwd = effectiveCwd,
            nativeSessionId = contextInfo.sessionId.ifBlank { item.sessionId },
            modelSummary = if (picker.modelChoices.isNotEmpty()) modelSummary else {
                picker.parameters.joinToString(" · ", limit = 2) { option ->
                    option.choices.firstOrNull { it.value == option.currentValue }?.name.orEmpty()
                        .ifBlank { option.currentValue }.ifBlank { option.name }.ifBlank { option.id }
                }
            },
            permissionMode = effectivePermissionMode,
            modelPanelLabel = modelPanelLabel,
            canPickPermissions = negotiatedModeOption != null,
            canResume = "history" in controls,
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
            onOpenProjectTerminal = onOpenProjectTerminal,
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

    LaunchedEffect(accountsVersion) {
        if (accountsVersion > 0) {
            capabilities = null
            refreshCapabilities(force = true)
        }
    }
    if (showContextSheet) {
        ChatContextSheet(
            onAccounts = onAccounts,
            agentName = agentName,
            source = chatSnapshot?.source ?: "ai",
            modelPanelLabel = modelPanelLabel,
            contextInfo = contextInfo.copy(model = if (codexModel != null) modelSummary else contextInfo.model, supportedControls = controls),
            quotas = capabilities?.quotas.orEmpty(),
            loadingQuotas = loadingCapabilities,
            onRefreshQuotas = { refreshCapabilities(force = true) },
            onDismiss = { showContextSheet = false },
            onRunSlashCommand = { cmd -> executeHarnessInput(cmd, fromMenuClick = false) },
            onOpenGitDiff = { showGitDiffSheet = true },
            onOpenResumeHistory = { showResumeSheet = true },
            onOpenModelPicker = { showModelSheet = true },
        )
    }

    val openModelSheet = showModelSheet && picker.canConfigureModel
    LaunchedEffect(openModelSheet, session.connected, isAgyAgent) {
        if (openModelSheet && session.connected && isAgyAgent && !loadingCapabilities) {
            val missingMeta = capabilities == null ||
                (capabilities?.cliVersion.isNullOrBlank() && capabilities?.orchestrator?.supportsRoleConfig != true)
            if (missingMeta) {
                refreshCapabilities(force = true)
            }
        }
    }

    if (openModelSheet) {
        ModelPickerSheet(
            agentName = agentName,
            activeModel = activeModel,
            activeEffort = activeEffort,
            activeFastMode = activeFastMode,
            codexModel = codexModel,
            cliVersion = effectiveCliVersion,
            orchestratorConfig = effectiveOrchestratorConfig,
            isSessionWorking = liveStatus == "working",
            discoveredLive = emptyList(),
            transcriptModels = emptyList(),
            modelChoices = picker.modelChoices,
            sessionOptions = picker.parameters,
            strictNegotiated = true,
            loadingCapabilities = loadingCapabilities,
            onRefreshCapabilities = {
                scope.launch { pollChat() }
                refreshCapabilities(force = true)
            },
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
            onSelectSessionOption = { id, value ->
                executeHarnessInput("/option $id $value", fromMenuClick = false)
            },
            onApplyOrchestratorConfig = { planner, executor ->
                sessionManager.setAgyOrchestratorConfig(
                    sessionId = session.sessionId,
                    planner = planner.id,
                    executor = executor.id,
                ).map { saved ->
                    capabilities = (capabilities ?: AgentCapabilitiesDto(agentKind = agentName))
                        .copy(orchestrator = saved)
                    if (liveStatus == "working") {
                        commandFeedback = localized.getString(R.string.ai_orchestrator_saved_next_turn)
                        return@map
                    }
                    val allOpts = picker.modelChoices.map { choice ->
                        ModelOption(
                            id = choice.id,
                            label = choice.label.ifBlank { choice.id },
                            hint = "",
                            commandValue = choice.id,
                        )
                    }
                    val orchFam = ModelCatalogGrouper.groupModels(allOpts, agentName)
                        .firstOrNull { it.isOrchestrator }
                    val (cmd, label) = ModelCatalogGrouper.resolveOrchestratorCommand(
                        orchestratorFamily = orchFam,
                        plannerOption = planner,
                        executorOption = executor,
                    )
                    val isSingleModelPair = planner.id.equals(executor.id, ignoreCase = true)
                    if (isSingleModelPair) {
                        val effortOpt = if (planner.hint.isNotBlank() && !planner.id.equals(planner.commandValue, ignoreCase = true)) {
                            picker.parameters.firstOrNull {
                                it.id.equals("thought_level", ignoreCase = true) ||
                                    it.category.equals("thought_level", ignoreCase = true) ||
                                    it.id.equals("reasoning_effort", ignoreCase = true) ||
                                    it.category.equals("reasoning_effort", ignoreCase = true) ||
                                    it.id.equals("effort", ignoreCase = true)
                            }
                        } else {
                            null
                        }
                        if (effortOpt != null) {
                            commandFeedback = localized.getString(R.string.ai_switching_model)
                            val modelCmd = "/model ${planner.commandValue}"
                            val optionCmd = "/option ${effortOpt.id} ${planner.hint}"
                            val modelRes = sessionManager.sendAiInput(session.sessionId, item.id, modelCmd)
                            if (modelRes.isFailure) {
                                commandFeedback = modelRes.exceptionOrNull()?.message
                                    ?: localized.getString(R.string.ai_could_not_save_orchestrator_settings)
                                return@map
                            }
                            val optRes = sessionManager.sendAiInput(session.sessionId, item.id, optionCmd)
                            if (optRes.isSuccess) pendingAcpConfigSave = true
                            optimisticModelLabel = null
                            optimisticEffort = null
                            pollChat()
                            commandFeedback = if (optRes.isSuccess) {
                                localized.getString(R.string.ai_switched_to_one_model, planner.label)
                            } else {
                                optRes.exceptionOrNull()?.message
                                    ?: localized.getString(R.string.ai_could_not_save_orchestrator_settings)
                            }
                        } else {
                            executeHarnessInput(
                                "/model ${planner.commandValue}",
                                fromMenuClick = false,
                                displayModelOverride = planner.label,
                                successFeedbackOverride = localized.getString(R.string.ai_switched_to_one_model, planner.label),
                            )
                        }
                    } else {
                        val targetModelId = cmd.removePrefix("/model ").trim()
                        commandFeedback = localized.getString(R.string.ai_reloading_orchestrator_session)
                        val reloadRes = sessionManager.reloadAiSession(
                            sessionId = session.sessionId,
                            targetId = item.id,
                            model = targetModelId,
                        )
                        if (!isConnected || activeMemKey != memKey) return@map
                        if (reloadRes.getOrNull()?.reloaded == true) {
                            pendingAcpConfigSave = true
                            optimisticModelLabel = null
                            optimisticEffort = null
                            refreshAfterReload()
                            commandFeedback = localized.getString(
                                R.string.ai_orchestrator_updated,
                                planner.label,
                                executor.label,
                            )
                        } else {
                            executeHarnessInput(
                                cmd,
                                fromMenuClick = false,
                                displayModelOverride = label,
                                successFeedbackOverride = localized.getString(
                                    R.string.ai_orchestrator_saved_next_session,
                                    planner.label,
                                    executor.label,
                                ),
                            )
                        }
                    }
                }
            },
        )
    }

    if (confirmFull && fullCommand != null) {
        CodexFullAccessDialog(
            host = session.address,
            cwd = effectiveCwd,
            onDismiss = { confirmFull = false },
            onConfirm = {
                confirmFull = false
                if (!isConnected || resettingSession || activeMemKey != memKey ||
                    DaemonUiPolicy.fullAccessCommand(item.id, liveContext.sessionId, verifiedSnapshot) != fullCommand
                ) return@CodexFullAccessDialog
                if (composerText.trim().equals("/mode full", ignoreCase = true)) {
                    sessionManager.updateChatDraft(session.hostId, item.id, "")
                }
                dispatchPrompt(fullCommand, false, localized.getString(R.string.ai_updating),
                    localized.getString(R.string.codex_mode_next))
            },
        )
    }
    if (confirmAcpDangerous) {
        val flagName = if (agentName.equals("cursor", ignoreCase = true)) "--force" else "--dangerously-skip-permissions"
        val agentLabel = resolveAgentBrand(agentName).shortTag
        AcpDangerousModeDialog(
            agentLabel = agentLabel,
            flagName = flagName,
            host = session.address,
            cwd = effectiveCwd,
            onDismiss = { confirmAcpDangerous = false },
            onConfirm = {
                confirmAcpDangerous = false
                if (!isConnected || resettingSession || reloadingPermission || activeMemKey != memKey ||
                    liveContext.sessionId != pendingDangerousSessionId ||
                    !DaemonUiPolicy.canReloadAcpDangerousMode(item.id, liveContext.sessionId, verifiedSnapshot)
                ) {
                    commandFeedback = localized.getString(R.string.ai_dangerous_mode_reload_busy)
                    return@AcpDangerousModeDialog
                }
                if (composerText.trim().equals("/mode yolo", ignoreCase = true)) {
                    sessionManager.updateChatDraft(session.hostId, item.id, "")
                }
                reloadAcpPermissionMode("yolo")
            },
        )
    }
    if (showModeSheet && negotiatedModeOption != null) {
        val supportsDangerousFallback = AcpConfigMemory.supportsDangerousMode(agentName) &&
            !("reload" in controls && "yolo" in controls)
        ModeControlSheet(
            agentName = agentName,
            currentPermissionMode = effectivePermissionMode,
            executionMode = negotiatedModeOption.currentValue.ifBlank { effectivePermissionMode },
            negotiatedModeOption = negotiatedModeOption,
            onDismiss = { showModeSheet = false },
            onSendCommand = { cmd -> executeHarnessInput(cmd, fromMenuClick = false) },
            onPrefillCommand = { prefill ->
                sessionManager.updateChatDraft(session.hostId, item.id, prefill)
            },
            onStartNewSessionWithMode = if (supportsDangerousFallback) {
                { mode -> onStartNewSessionWithMode(agentName, effectiveCwd, mode) }
            } else null,
        )
    }

    if (showActivitySheet && activities.isNotEmpty()) {
        BackgroundActivitySheet(
            activities = activities,
            codeFont = codeFont,
            canOpenSubagent = isAgyAgent && ("history" in controls),
            canAskAi = session.connected &&
                chatSnapshot?.pendingApproval == null &&
                chatSnapshot?.pendingQuestion == null,
            onDismiss = { showActivitySheet = false },
            onOpenLogFile = { logPath ->
                previewFileLink = ParsedFileLink(path = logPath)
            },
            onOpenSubagentSession = { convId, title ->
                onResumeHistorySession(
                    agentName,
                    HistorySessionDto(
                        id = convId,
                        title = title,
                        cwd = effectiveCwd,
                    ),
                )
            },
            onAskAiAboutActivity = { prompt ->
                dispatchPrompt(prompt, showOptimistic = true)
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

    if (showGitDiffSheet) {
        GitDiffSheet(
            sessionId = session.sessionId,
            cwd = effectiveCwd,
            codeFont = codeFont,
            sessionManager = sessionManager,
            onDismiss = { showGitDiffSheet = false },
        )
    }

    if (showResumeSheet && "history" in controls) {
        ResumeHistorySheet(
            sessionId = session.sessionId,
            agentName = agentName,
            currentCwd = effectiveCwd,
            sessionManager = sessionManager,
            onDismiss = { showResumeSheet = false },
            onResumeSession = { historyItem ->
                onResumeHistorySession(agentName, historyItem)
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
            onConsult = if (consultReady) ({ botAction = BotAction.Consult }) else null,
        )
    }

    if (handoffSource != null) {
        botAction?.let { action ->
            ChatHandoff(
                manager = sessionManager,
                session = session,
                source = handoffSource,
                action = action,
                consultReady = consultReady,
                onSent = { target ->
                    botAction = null
                    when (action) {
                        is BotAction.Share -> onHandoff(handoffSource, target)
                        BotAction.Consult -> scope.launch { pollChat() }
                    }
                },
                onDismiss = { botAction = null },
            )
        }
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
}

@Composable
private fun UserChatBubble(
    message: ChatMessageDto,
    sessionId: Long,
    sessionManager: SessionManager,
    onOpenImagePreview: (ImagePreviewRequest) -> Unit,
    onOpenFileLink: (ParsedFileLink) -> Unit,
) {
    val localized = LocalResources.current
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
                            ListLeadingIcon(remoteFileIcon(displayName, isDirectory = false))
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
                                    text = localized.getString(R.string.ai_tap_to_preview_file),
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
                    ListLeadingIcon(Icons.Outlined.PhotoLibrary)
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
    val localized = LocalResources.current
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
                        text = localized.getString(R.string.ai_sending),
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
                        text = localized.getString(R.string.ai_sent),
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
                            text = localized.getString(R.string.ai_request_timed_out_check_whether_it_took_effect),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSecondaryContainer,
                        )
                        Text(
                            text = localized.getString(R.string.ai_resend),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.primary,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Text(
                            text = localized.getString(R.string.ai_move_back_to_draft),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRestoreDraft)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = localized.getString(R.string.ai_ignore),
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
                            text = localized.getString(R.string.ai_could_not_send),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onErrorContainer,
                        )
                        Text(
                            text = localized.getString(R.string.ai_try_again),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cs.error,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRetry)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Text(
                            text = localized.getString(R.string.ai_restore_draft),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier
                                .clip(CircleShape)
                                .clickable(onClick = onRestoreDraft)
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = localized.getString(R.string.ai_ignore),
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
    message: ChatMessageDto,
    codeFont: FontFamily,
    baseCwd: String,
    onOpenFileLink: (ParsedFileLink) -> Unit,
    onInspectTool: (ChatToolCallDto) -> Unit,
    returning: Boolean,
    onShare: (() -> Unit)?,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var thinkingExpanded by remember(message.id) { mutableStateOf(false) }
    var copiedReply by remember(message.id) { mutableStateOf(false) }
    var telemetryExpanded by remember(message.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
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
                            Icons.Outlined.Psychology,
                            contentDescription = null,
                            tint = cs.tertiary,
                            modifier = Modifier.size(15.dp),
                        )
                        Text(
                            text = localized.getString(R.string.ai_reasoning_characters, charCount),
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
                            contentDescription = localized.getString(R.string.ai_copy_reply),
                            tint = if (copiedReply) SemanticColors.Emerald else cs.onSurfaceVariant,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = if (copiedReply) localized.getString(R.string.ai_copied) else localized.getString(R.string.ai_copy),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (copiedReply) SemanticColors.Emerald else cs.onSurfaceVariant,
                        )
                    }
                }
                if (onShare != null) {
                    Row(
                        modifier = Modifier.clip(CircleShape).clickable(onClick = onShare)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(Icons.Outlined.SwapHoriz, contentDescription = null, tint = cs.primary, modifier = Modifier.size(16.dp))
                        Text(
                            localized.getString(if (returning) R.string.bot_reply else R.string.bot_share),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary,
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
    val localized = LocalResources.current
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
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = localized.getString(R.string.ai_steps_executed, tools.size),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                )
                Text(
                    text = if (expanded) "" else distinctNames,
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
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val hasFile = remember(tool.summary, baseCwd) { looksLikeFilePath(tool.summary) }
    val isError = tool.status.equals("error", ignoreCase = true)
    val isRunning = tool.status.equals("running", ignoreCase = true)
    val isDelegatedActivity = remember(tool.name) { delegatedActivityKind(tool.name) != null }
    val icon = remember(tool.name, hasFile) { toolIcon(tool.name, hasFile) }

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
            modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (isError) cs.error else cs.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = tool.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isError) cs.error else cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (tool.summary.isNotBlank()) {
                    Text(
                        text = tool.summary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = if (hasFile) cs.primary else cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (isRunning) {
                CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 1.8.dp, color = cs.primary)
            } else if (isError && !isDelegatedActivity) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = localized.getString(R.string.ai_failed),
                    tint = cs.error,
                    modifier = Modifier.size(16.dp),
                )
            }
            if (isDelegatedActivity) {
                val stText = when {
                    isError -> localized.getString(R.string.ai_failed)
                    isRunning -> localized.getString(R.string.ai_running)
                    else -> localized.getString(R.string.ai_completed)
                }
                val stColor = when {
                    isError -> cs.error
                    isRunning -> cs.onSecondaryContainer
                    else -> cs.onSurfaceVariant
                }
                Text(
                    text = stText,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = stColor,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = localized.getString(R.string.ai_view_tool_details),
                tint = cs.onSurfaceVariant.copy(alpha = 0.65f),
                modifier = Modifier.size(15.dp),
            )
        }
    }
}

internal fun shortPath(path: String): String {
    if (path.isBlank()) return ""
    val homeNorm = path.replace(Regex("^/home/[^/]+"), "~")
    return if (homeNorm.length <= 36) homeNorm else "…/" + homeNorm.trimEnd('/').substringAfterLast('/')
}
