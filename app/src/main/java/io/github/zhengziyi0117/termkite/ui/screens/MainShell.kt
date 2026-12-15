package io.github.zhengziyi0117.termkite.ui.screens

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.data.AppReleaseInfo
import io.github.zhengziyi0117.termkite.data.AppUpdateManager
import io.github.zhengziyi0117.termkite.data.AppUpdateStatus
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.data.PendingHostKeyPrompt
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.ui.components.AppUpdateSheet

enum class RootTab(val label: String) {
    HOSTS("主机"),
    SETTINGS("设置"),
}

enum class HostWorkspaceTab(val label: String) {
    AI("AI"),
    FILES("文件"),
    TERMINAL("终端"),
}

private sealed interface ShellRoute {
    data class Root(val tab: RootTab) : ShellRoute
    data class HostWorkspace(val hostId: String, val tab: HostWorkspaceTab) : ShellRoute
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MainShell(
    sessionManager: SessionManager,
) {
    val hosts by sessionManager.hosts.collectAsStateWithLifecycle()
    val keys by sessionManager.keys.collectAsStateWithLifecycle()
    val preferences by sessionManager.preferences.collectAsStateWithLifecycle()
    val sessions by sessionManager.sessions.collectAsStateWithLifecycle()
    val activeSessionId by sessionManager.activeSessionId.collectAsStateWithLifecycle()
    val connectingHostIds by sessionManager.connectingHostIds.collectAsStateWithLifecycle()
    val reconnectingHostIds by sessionManager.reconnectingHostIds.collectAsStateWithLifecycle()
    val bannerError by sessionManager.bannerError.collectAsStateWithLifecycle()
    val encryptionWarning by sessionManager.encryptionWarning.collectAsStateWithLifecycle()
    val fgsTimeoutNotice by sessionManager.fgsTimeoutNotice.collectAsStateWithLifecycle()
    val pendingHostKeyPrompt by sessionManager.pendingHostKeyPrompt.collectAsStateWithLifecycle()
    val pendingNotificationNav by sessionManager.pendingNotificationNav.collectAsStateWithLifecycle()
    val herdrDashboards by sessionManager.herdrDashboards.collectAsStateWithLifecycle()
    val activeConversationKey by sessionManager.activeHerdrConversationKey.collectAsStateWithLifecycle()
    val updateStatus by sessionManager.updateStatus.collectAsStateWithLifecycle()
    val pendingUpdatePrompt by sessionManager.pendingUpdatePrompt.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var rootTab by remember { mutableStateOf(RootTab.HOSTS) }
    var workspaceHostId by remember { mutableStateOf<String?>(null) }
    var hostTab by remember { mutableStateOf(HostWorkspaceTab.AI) }
    var editingHost by remember { mutableStateOf<HostProfile?>(null) }
    var showKeychain by remember { mutableStateOf(false) }
    var showUpdateSheet by remember { mutableStateOf(false) }
    var lastUpdateRelease by remember { mutableStateOf<AppReleaseInfo?>(null) }
    var pendingInstallApkPath by remember { mutableStateOf<String?>(null) }
    var installPermissionDeniedHint by remember { mutableStateOf(false) }
    var autoLaunchedInstallTag by remember { mutableStateOf<String?>(null) }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val apkPath = pendingInstallApkPath
        if (AppUpdateManager.canInstallPackages(context) && apkPath != null) {
            pendingInstallApkPath = null
            installPermissionDeniedHint = false
            AppUpdateManager.launchApkInstaller(context, apkPath).onFailure {
                installPermissionDeniedHint = true
            }
        } else if (apkPath != null) {
            installPermissionDeniedHint = true
        }
    }

    fun triggerInstall(apkPath: String) {
        if (!AppUpdateManager.canInstallPackages(context)) {
            pendingInstallApkPath = apkPath
            installPermissionDeniedHint = false
            unknownSourcesLauncher.launch(AppUpdateManager.buildUnknownSourcesSettingsIntent(context))
        } else {
            installPermissionDeniedHint = false
            AppUpdateManager.launchApkInstaller(context, apkPath).onFailure {
                installPermissionDeniedHint = true
            }
        }
    }

    LaunchedEffect(Unit) {
        sessionManager.checkForUpdatesIfDue()
    }

    LaunchedEffect(pendingUpdatePrompt) {
        if (pendingUpdatePrompt != null) {
            lastUpdateRelease = pendingUpdatePrompt
            installPermissionDeniedHint = false
            showUpdateSheet = true
        }
    }

    LaunchedEffect(updateStatus, showUpdateSheet) {
        when (val st = updateStatus) {
            is AppUpdateStatus.UpdateAvailable -> lastUpdateRelease = st.release
            is AppUpdateStatus.Downloading -> lastUpdateRelease = st.release
            is AppUpdateStatus.Verifying -> lastUpdateRelease = st.release
            is AppUpdateStatus.ReadyToInstall -> {
                lastUpdateRelease = st.release
                if (showUpdateSheet && autoLaunchedInstallTag != st.release.tagName) {
                    autoLaunchedInstallTag = st.release.tagName
                    triggerInstall(st.apkPath)
                }
            }
            is AppUpdateStatus.Error -> if (st.release != null) lastUpdateRelease = st.release
            else -> Unit
        }
    }

    fun enterHostWorkspace(sessionId: Long, targetTab: HostWorkspaceTab) {
        val targetSession = sessions.find { it.sessionId == sessionId }
        sessionManager.selectSession(sessionId)
        if (targetSession != null) {
            workspaceHostId = targetSession.hostId
            hostTab = targetTab
        }
    }

    fun exitHostWorkspace() {
        sessionManager.setActiveHerdrConversation(null, null)
        workspaceHostId = null
        rootTab = RootTab.HOSTS
    }

    // Automatically return to Hosts if all sessions for the currently open host were closed.
    LaunchedEffect(workspaceHostId, sessions) {
        val hid = workspaceHostId ?: return@LaunchedEffect
        if (sessions.none { it.hostId == hid }) {
            sessionManager.setActiveHerdrConversation(null, null)
            workspaceHostId = null
        }
    }

    LaunchedEffect(pendingNotificationNav, sessions, herdrDashboards) {
        val nav = pendingNotificationNav ?: return@LaunchedEffect
        val resolved = sessionManager.resolveValidNotificationTarget(nav)
        if (resolved != null) {
            val (targetSessionId, targetItemId) = resolved
            val targetSession = sessions.find { it.sessionId == targetSessionId }
            sessionManager.selectSession(targetSessionId)
            if (targetSession != null) {
                workspaceHostId = targetSession.hostId
                if (nav.openAi) {
                    hostTab = HostWorkspaceTab.AI
                    if (!targetItemId.isNullOrBlank()) {
                        sessionManager.setActiveHerdrConversation(targetSessionId, targetItemId)
                    }
                } else {
                    hostTab = HostWorkspaceTab.TERMINAL
                }
            }
        }
        sessionManager.consumeNotificationNav()
    }

    val onlineHostsCount = remember(sessions) {
        sessions.filter { it.connected }.distinctBy { it.hostId }.size
    }

    val workspaceSessions = remember(sessions, workspaceHostId) {
        val hid = workspaceHostId
        if (hid == null) emptyList() else sessions.filter { it.hostId == hid }
    }
    val workspacePrimarySession = remember(workspaceSessions, activeSessionId) {
        workspaceSessions.find { it.sessionId == activeSessionId && it.connected }
            ?: workspaceSessions.firstOrNull { it.connected }
            ?: workspaceSessions.find { it.sessionId == activeSessionId }
            ?: workspaceSessions.firstOrNull()
    }
    val workspaceActiveSessionId = remember(workspacePrimarySession) {
        workspacePrimarySession?.sessionId
    }
    val workspaceHerdrBadge = remember(workspacePrimarySession, herdrDashboards) {
        val s = workspacePrimarySession ?: return@remember 0
        val count = herdrDashboards[s.sessionId]?.items?.size ?: 0
        if (count > 0) count else if (s.herdr.installed) 1 else 0
    }
    val workspaceTerminalBadge = remember(workspaceSessions) {
        workspaceSessions.count { it.connected }
    }

    // Inside a specific AI chat conversation: never show any bottom navigation bar
    // (ChatGPT Android pattern — only the grounded composer dock sits at the bottom).
    // Uses workspacePrimarySession (not only connected) so screen-off disconnects never
    // kick the user out of their chat or flash the bottom bar.
    val inAiChat = workspaceHostId != null &&
        hostTab == HostWorkspaceTab.AI &&
        workspacePrimarySession != null &&
        activeConversationKey?.startsWith("${workspacePrimarySession.sessionId}|") == true

    // System back from a host workspace hub returns cleanly to the Hosts root screen.
    BackHandler(enabled = workspaceHostId != null && !inAiChat) {
        exitHostWorkspace()
    }

    val hideBottomBar = inAiChat ||
        (workspaceHostId != null && hostTab == HostWorkspaceTab.TERMINAL && WindowInsets.isImeVisible)

    val cs = MaterialTheme.colorScheme
    val navItemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = cs.onSecondaryContainer,
        selectedTextColor = cs.onSurface,
        indicatorColor = cs.secondaryContainer,
        unselectedIconColor = cs.onSurfaceVariant,
        unselectedTextColor = cs.onSurfaceVariant,
    )

    val currentRoute: ShellRoute = remember(workspaceHostId, hostTab, rootTab) {
        val hid = workspaceHostId
        if (hid != null) ShellRoute.HostWorkspace(hid, hostTab) else ShellRoute.Root(rootTab)
    }

    Scaffold(
        containerColor = cs.background,
        bottomBar = {
            if (!hideBottomBar) {
                NavigationBar(
                    containerColor = cs.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    if (workspaceHostId == null) {
                        // Layer 1 (Root): Clean 2-tab bar — Hosts first, Settings second
                        NavigationBarItem(
                            selected = rootTab == RootTab.HOSTS,
                            onClick = { rootTab = RootTab.HOSTS },
                            colors = navItemColors,
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (onlineHostsCount > 0) {
                                            Badge { Text("$onlineHostsCount") }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Rounded.Dns, contentDescription = RootTab.HOSTS.label)
                                }
                            },
                            label = {
                                Text(
                                    RootTab.HOSTS.label,
                                    fontWeight = if (rootTab == RootTab.HOSTS) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                        )
                        val hasUpdateBadge = updateStatus is AppUpdateStatus.UpdateAvailable ||
                            updateStatus is AppUpdateStatus.ReadyToInstall
                        NavigationBarItem(
                            selected = rootTab == RootTab.SETTINGS,
                            onClick = { rootTab = RootTab.SETTINGS },
                            colors = navItemColors,
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (hasUpdateBadge) {
                                            Badge()
                                        }
                                    },
                                ) {
                                    Icon(Icons.Rounded.Settings, contentDescription = RootTab.SETTINGS.label)
                                }
                            },
                            label = {
                                Text(
                                    RootTab.SETTINGS.label,
                                    fontWeight = if (rootTab == RootTab.SETTINGS) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                        )
                    } else {
                        // Layer 2 (Inside a connected machine): Clean 3-tab per-host workspace bar
                        NavigationBarItem(
                            selected = hostTab == HostWorkspaceTab.AI,
                            onClick = { hostTab = HostWorkspaceTab.AI },
                            colors = navItemColors,
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (workspaceHerdrBadge > 0) {
                                            Badge { Text("$workspaceHerdrBadge") }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = HostWorkspaceTab.AI.label)
                                }
                            },
                            label = {
                                Text(
                                    HostWorkspaceTab.AI.label,
                                    fontWeight = if (hostTab == HostWorkspaceTab.AI) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                        )
                        NavigationBarItem(
                            selected = hostTab == HostWorkspaceTab.FILES,
                            onClick = { hostTab = HostWorkspaceTab.FILES },
                            colors = navItemColors,
                            icon = { Icon(Icons.Rounded.FolderOpen, contentDescription = HostWorkspaceTab.FILES.label) },
                            label = {
                                Text(
                                    HostWorkspaceTab.FILES.label,
                                    fontWeight = if (hostTab == HostWorkspaceTab.FILES) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                        )
                        NavigationBarItem(
                            selected = hostTab == HostWorkspaceTab.TERMINAL,
                            onClick = { hostTab = HostWorkspaceTab.TERMINAL },
                            colors = navItemColors,
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (workspaceTerminalBadge > 0) {
                                            Badge { Text("$workspaceTerminalBadge") }
                                        }
                                    },
                                ) {
                                    Icon(Icons.Rounded.Terminal, contentDescription = HostWorkspaceTab.TERMINAL.label)
                                }
                            },
                            label = {
                                Text(
                                    HostWorkspaceTab.TERMINAL.label,
                                    fontWeight = if (hostTab == HostWorkspaceTab.TERMINAL) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding),
        ) {
            if (!encryptionWarning.isNullOrBlank()) {
                Surface(
                    color = cs.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = cs.onErrorContainer,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = encryptionWarning.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            if (!fgsTimeoutNotice.isNullOrBlank()) {
                Surface(
                    color = cs.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = fgsTimeoutNotice.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = sessionManager::clearFgsTimeoutNotice,
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "关闭提示",
                                tint = cs.onSecondaryContainer,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Crossfade(
                    targetState = currentRoute,
                    animationSpec = tween(durationMillis = 160),
                    label = "shell_route_fade",
                ) { route ->
                    when (route) {
                        is ShellRoute.Root -> when (route.tab) {
                            RootTab.HOSTS -> HostsScreen(
                                hosts = hosts,
                                sessions = sessions,
                                herdrDashboards = herdrDashboards,
                                connectingHostIds = connectingHostIds,
                                bannerError = bannerError,
                                onClearError = sessionManager::clearError,
                                onAddHost = { prefillHost, tailscale ->
                                    editingHost = HostProfile(
                                        host = prefillHost.orEmpty(),
                                        isTailscale = tailscale,
                                    )
                                },
                                onEditHost = { editingHost = it },
                                onDeleteHost = { sessionManager.deleteHost(it.id) },
                                onConnectHost = { host ->
                                    sessionManager.connect(host) { connected ->
                                        workspaceHostId = connected.hostId
                                        hostTab = if (connected.herdr.installed) HostWorkspaceTab.AI else HostWorkspaceTab.TERMINAL
                                    }
                                },
                                onDisconnectHost = { hostId ->
                                    sessions.filter { it.hostId == hostId }.forEach {
                                        sessionManager.disconnect(it.sessionId)
                                    }
                                },
                                onOpenHerdr = { sessionId ->
                                    enterHostWorkspace(sessionId, HostWorkspaceTab.AI)
                                },
                                onOpenSftp = { sessionId ->
                                    enterHostWorkspace(sessionId, HostWorkspaceTab.FILES)
                                },
                                onOpenTerminal = { sessionId ->
                                    enterHostWorkspace(sessionId, HostWorkspaceTab.TERMINAL)
                                },
                                onOpenKeychain = { showKeychain = true },
                            )

                            RootTab.SETTINGS -> SettingsScreen(
                                preferences = preferences,
                                updateStatus = updateStatus,
                                onUpdatePreferences = sessionManager::updatePreferences,
                                onImportCustomFont = sessionManager::importCustomTerminalFont,
                                onCheckUpdates = sessionManager::checkForUpdatesManual,
                                onOpenUpdateSheet = {
                                    installPermissionDeniedHint = false
                                    showUpdateSheet = true
                                },
                                onCancelUpdateDownload = sessionManager::cancelUpdateDownload,
                                onInstallUpdate = ::triggerInstall,
                            )
                        }

                        is ShellRoute.HostWorkspace -> when (route.tab) {
                            HostWorkspaceTab.AI -> HerdrScreen(
                                sessions = sessions,
                                selectedSessionId = workspaceActiveSessionId,
                                dashboards = herdrDashboards,
                                reconnectingHostIds = reconnectingHostIds,
                                preferences = preferences,
                                sessionManager = sessionManager,
                                onSelectHostSession = { sid ->
                                    sessionManager.selectSession(sid)
                                    sessions.find { it.sessionId == sid }?.let { workspaceHostId = it.hostId }
                                },
                                onReconnectSession = { deadSession ->
                                    sessionManager.reconnectSession(deadSession.sessionId, silent = false, isAuto = false)
                                },
                                onAttachRawTerminal = { session, targetId ->
                                    sessionManager.setActiveHerdrConversation(null, null)
                                    sessionManager.attachHerdrInNewTab(session, targetId) {
                                        workspaceHostId = session.hostId
                                        hostTab = HostWorkspaceTab.TERMINAL
                                    }
                                },
                                onOpenHostFiles = {
                                    sessionManager.setActiveHerdrConversation(null, null)
                                    hostTab = HostWorkspaceTab.FILES
                                },
                                onInstallHerdr = { session ->
                                    val cmd = session.herdr.attachCommand.ifBlank {
                                        "curl -fsSL https://herdr.dev/install.sh | sh"
                                    }
                                    sessionManager.selectSession(session.sessionId)
                                    sessionManager.runCommandInSession(session.sessionId, cmd)
                                    hostTab = HostWorkspaceTab.TERMINAL
                                },
                                onOpenHosts = ::exitHostWorkspace,
                            )

                            HostWorkspaceTab.FILES -> SftpScreen(
                                sessions = sessions,
                                selectedSessionId = workspaceActiveSessionId,
                                reconnectingHostIds = reconnectingHostIds,
                                preferences = preferences,
                                sessionManager = sessionManager,
                                onSelectHostSession = { sid ->
                                    sessionManager.selectSession(sid)
                                    sessions.find { it.sessionId == sid }?.let { workspaceHostId = it.hostId }
                                },
                                onReconnectSession = { deadSession ->
                                    sessionManager.reconnectSession(deadSession.sessionId, silent = false, isAuto = false)
                                },
                                onOpenHosts = ::exitHostWorkspace,
                            )

                            HostWorkspaceTab.TERMINAL -> TerminalScreen(
                                sessions = workspaceSessions.ifEmpty { sessions },
                                activeSessionId = workspaceActiveSessionId,
                                reconnectingHostIds = reconnectingHostIds,
                                preferences = preferences,
                                sessionManager = sessionManager,
                                onSelectSession = { sid ->
                                    sessionManager.selectSession(sid)
                                    sessions.find { it.sessionId == sid }?.let { workspaceHostId = it.hostId }
                                },
                                onCloseSession = sessionManager::disconnect,
                                onReconnectSession = { deadSession ->
                                    sessionManager.reconnectSession(deadSession.sessionId, silent = false, isAuto = false)
                                },
                                onNewTabOnCurrentHost = {
                                    val hostId = workspaceHostId ?: workspacePrimarySession?.hostId
                                    if (hostId != null) {
                                        sessionManager.openNewShellOnHost(hostId)
                                    }
                                },
                                onOpenHosts = ::exitHostWorkspace,
                                onOpenHerdr = { hostTab = HostWorkspaceTab.AI },
                                onUpdateFontSize = { nextSize ->
                                    sessionManager.updatePreferences { it.copy(terminalFontSizeSp = nextSize) }
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    pendingHostKeyPrompt?.let { prompt ->
        HostKeyVerifyDialog(
            prompt = prompt,
            onTrust = sessionManager::trustPendingHostKeyAndReconnect,
            onReject = sessionManager::rejectPendingHostKey,
        )
    }

    editingHost?.let { draft ->
        HostEditorSheet(
            initial = draft,
            keys = keys,
            onDismiss = { editingHost = null },
            onSave = { saved, connectNow ->
                sessionManager.saveHost(saved)
                editingHost = null
                if (connectNow) {
                    sessionManager.connect(saved) { connected ->
                        workspaceHostId = connected.hostId
                        hostTab = if (connected.herdr.installed) HostWorkspaceTab.AI else HostWorkspaceTab.TERMINAL
                    }
                }
            },
        )
    }

    if (showKeychain) {
        KeychainSheet(
            keys = keys,
            onDismiss = { showKeychain = false },
            onGenerateEd25519 = { name ->
                sessionManager.generateEd25519Key(name) {}
            },
            onImportKey = { name, pem, pass ->
                sessionManager.importKey(name, pem, pass)
            },
            onDeleteKey = sessionManager::deleteKey,
        )
    }

    if (showUpdateSheet) {
        AppUpdateSheet(
            status = updateStatus,
            fallbackRelease = lastUpdateRelease,
            installPermissionDeniedHint = installPermissionDeniedHint,
            onStartDownload = { release ->
                installPermissionDeniedHint = false
                autoLaunchedInstallTag = null
                sessionManager.downloadUpdate(release)
            },
            onCancelDownload = sessionManager::cancelUpdateDownload,
            onInstallApk = ::triggerInstall,
            onOpenReleasesPage = { url ->
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
                }
            },
            onRetryCheck = sessionManager::checkForUpdatesManual,
            onIgnoreVersion = { tag ->
                sessionManager.ignoreUpdateRelease(tag)
                showUpdateSheet = false
            },
            onDismiss = {
                showUpdateSheet = false
                sessionManager.dismissUpdatePrompt()
            },
        )
    }
}

@Composable
private fun HostKeyVerifyDialog(
    prompt: PendingHostKeyPrompt,
    onTrust: () -> Unit,
    onReject: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isMismatch = prompt.isMismatch
    AlertDialog(
        onDismissRequest = onReject,
        icon = {
            Icon(
                imageVector = if (isMismatch) Icons.Rounded.GppMaybe else Icons.Rounded.VerifiedUser,
                contentDescription = null,
                tint = if (isMismatch) cs.error else cs.primary,
            )
        },
        title = {
            Text(
                text = if (isMismatch) "主机密钥已变更（高风险）" else "核验首次连接的 SSH 主机指纹",
                color = if (isMismatch) cs.error else cs.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isMismatch) {
                        "目标主机 ${prompt.payload.host}:${prompt.payload.port} 的服务端密钥与已保存指纹不一致。可能是重装系统，也可能是中间人攻击。在您确认前已阻止发送任何密码或私钥。"
                    } else {
                        "首次连接到 ${prompt.payload.host}:${prompt.payload.port}，请核对服务端 SHA-256 指纹。确认信任后后续重连将自动校验。"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isMismatch) cs.errorContainer.copy(alpha = 0.55f) else cs.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = "服务端新指纹 (${prompt.payload.keyType.ifBlank { "SSH" }})",
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            text = prompt.payload.fingerprint,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = cs.onSurface,
                        )
                        if (isMismatch && !prompt.payload.expectedFingerprint.isNullOrBlank()) {
                            Text(
                                text = "已信任的旧指纹",
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSurfaceVariant,
                                modifier = Modifier.padding(top = 4.dp),
                            )
                            Text(
                                text = prompt.payload.expectedFingerprint,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onTrust,
                colors = if (isMismatch) {
                    ButtonDefaults.buttonColors(
                        containerColor = cs.error,
                        contentColor = cs.onError,
                    )
                } else {
                    ButtonDefaults.buttonColors()
                },
            ) {
                Text(if (isMismatch) "确认更新并连接" else "信任并连接")
            }
        },
        dismissButton = {
            TextButton(onClick = onReject) {
                Text("取消")
            }
        },
    )
}
