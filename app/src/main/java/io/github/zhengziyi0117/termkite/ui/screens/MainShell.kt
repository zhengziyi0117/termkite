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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AppUpdateManager
import io.github.zhengziyi0117.termkite.data.AppUpdateStatus
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.data.PendingHostKeyPrompt
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.ui.components.AppUpdateSheet

private enum class RootTab { HOSTS, SETTINGS }

private enum class HostWorkspaceTab { AI, FILES, TERMINAL }

private sealed interface ShellRoute {
    data class Root(val tab: RootTab) : ShellRoute
    data class HostWorkspace(val hostId: String, val tab: HostWorkspaceTab) : ShellRoute
}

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
    val aiDashboards by sessionManager.aiDashboards.collectAsStateWithLifecycle()
    val activeConversationKey by sessionManager.activeAiConversationKey.collectAsStateWithLifecycle()
    val updateStatus by sessionManager.updateStatus.collectAsStateWithLifecycle()
    val pendingUpdatePrompt by sessionManager.pendingUpdatePrompt.collectAsStateWithLifecycle()

    val context = LocalContext.current
    var rootTab by rememberSaveable { mutableStateOf(RootTab.HOSTS) }
    var settingsPage by rememberSaveable { mutableStateOf<SettingsPage?>(null) }
    var workspaceHostId by rememberSaveable { mutableStateOf<String?>(null) }
    var hostTab by rememberSaveable { mutableStateOf(HostWorkspaceTab.AI) }
    var editingHost by remember { mutableStateOf<HostProfile?>(null) }
    var showKeychain by remember { mutableStateOf(false) }
    var showUpdateSheet by remember(preferences.previewUpdates) { mutableStateOf(false) }
    var pendingInstallApkPath by remember(preferences.previewUpdates) { mutableStateOf<String?>(null) }
    var installPermissionDeniedHint by remember(preferences.previewUpdates) { mutableStateOf(false) }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val apkPath = pendingInstallApkPath
        if (AppUpdateManager.canInstallPackages(context) && apkPath != null &&
            (sessionManager.updateStatus.value as? AppUpdateStatus.ReadyToInstall)?.apkPath == apkPath) {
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
        if ((sessionManager.updateStatus.value as? AppUpdateStatus.ReadyToInstall)?.apkPath != apkPath) return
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

    LaunchedEffect(pendingUpdatePrompt, workspaceHostId) {
        if (pendingUpdatePrompt != null && workspaceHostId == null) {
            installPermissionDeniedHint = false
            showUpdateSheet = true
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
        sessionManager.setActiveAiConversation(null, null)
        workspaceHostId = null
        rootTab = RootTab.HOSTS
    }

    // Automatically return to Hosts if all sessions for the currently open host were closed.
    LaunchedEffect(workspaceHostId, sessions) {
        val hid = workspaceHostId ?: return@LaunchedEffect
        if (sessions.none { it.hostId == hid }) {
            sessionManager.setActiveAiConversation(null, null)
            workspaceHostId = null
        }
    }

    LaunchedEffect(pendingNotificationNav, sessions, aiDashboards) {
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
                        sessionManager.setActiveAiConversation(targetSessionId, targetItemId)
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
    val workspaceAiBadge = remember(workspacePrimarySession, aiDashboards) {
        val s = workspacePrimarySession ?: return@remember 0
        val count = aiDashboards[s.sessionId]?.items?.count { it.isAgent } ?: 0
        if (count > 0) count else if (s.ai.installed) 1 else 0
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

    val cs = MaterialTheme.colorScheme
    val window = LocalConfiguration.current
    val layout = workspaceWindowLayout(window.screenWidthDp, window.screenHeightDp)

    val currentRoute: ShellRoute = remember(workspaceHostId, hostTab, rootTab) {
        val hid = workspaceHostId
        if (hid != null) ShellRoute.HostWorkspace(hid, hostTab) else ShellRoute.Root(rootTab)
    }
    val navigationItems = if (workspaceHostId == null) {
        listOf(
            WorkspaceDestination(
                label = stringResource(R.string.home_hosts),
                icon = Icons.Outlined.Dns,
                selectedIcon = Icons.Rounded.Dns,
                selected = rootTab == RootTab.HOSTS,
                badgeCount = onlineHostsCount,
                onClick = { rootTab = RootTab.HOSTS },
            ),
            WorkspaceDestination(
                label = stringResource(R.string.home_settings),
                icon = Icons.Outlined.Settings,
                selectedIcon = Icons.Rounded.Settings,
                selected = rootTab == RootTab.SETTINGS,
                badgeDot = updateStatus is AppUpdateStatus.UpdateAvailable ||
                    updateStatus is AppUpdateStatus.ReadyToInstall,
                onClick = {
                    settingsPage = null
                    rootTab = RootTab.SETTINGS
                },
            ),
        )
    } else {
        listOf(
            WorkspaceDestination(
                label = stringResource(R.string.shell_ai),
                icon = Icons.Outlined.AutoAwesome,
                selectedIcon = Icons.Rounded.AutoAwesome,
                selected = hostTab == HostWorkspaceTab.AI,
                badgeCount = workspaceAiBadge,
                onClick = { hostTab = HostWorkspaceTab.AI },
            ),
            WorkspaceDestination(
                label = stringResource(R.string.home_files),
                icon = Icons.Outlined.FolderOpen,
                selectedIcon = Icons.Rounded.Folder,
                selected = hostTab == HostWorkspaceTab.FILES,
                onClick = { hostTab = HostWorkspaceTab.FILES },
            ),
            WorkspaceDestination(
                label = stringResource(R.string.home_terminal),
                icon = Icons.Outlined.Terminal,
                selectedIcon = Icons.Rounded.Terminal,
                selected = hostTab == HostWorkspaceTab.TERMINAL,
                badgeCount = workspaceTerminalBadge,
                onClick = { hostTab = HostWorkspaceTab.TERMINAL },
            ),
        )
    }

    var shortcutPanelOpen by remember(workspaceHostId, hostTab) { mutableStateOf(false) }
    AdaptiveWorkspaceScaffold(
        layout = layout,
        destinations = navigationItems,
        hideCompactNavigation = inAiChat || shortcutPanelOpen,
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
                                contentDescription = stringResource(R.string.shell_dismiss_notice),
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
                                columnCount = layout.hostColumns,
                                savedHostOrder = preferences.hostOrderIds,
                                onSaveHostOrder = sessionManager::setHostOrder,
                                sessions = sessions,
                                aiDashboards = aiDashboards,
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
                                        hostTab = if (connected.ai.installed) HostWorkspaceTab.AI else HostWorkspaceTab.TERMINAL
                                    }
                                },
                                onDisconnectHost = { hostId ->
                                    sessions.filter { it.hostId == hostId }.forEach {
                                        sessionManager.disconnect(it.sessionId)
                                    }
                                },
                                onOpenAi = { sessionId ->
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
                                page = settingsPage,
                                onNavigate = { settingsPage = it },
                                preferences = preferences,
                                updateStatus = updateStatus,
                                onUpdatePreferences = sessionManager::updatePreferences,
                                onImportCustomFont = sessionManager::importCustomTerminalFont,
                                onCheckUpdates = sessionManager::checkForUpdatesManual,
                                onPreviewUpdates = sessionManager::setPreviewUpdates,
                                onOpenUpdateSheet = {
                                    installPermissionDeniedHint = false
                                    showUpdateSheet = true
                                },
                                onCancelUpdateDownload = sessionManager::cancelUpdateDownload,
                                onInstallUpdate = ::triggerInstall,
                            )
                        }

                        is ShellRoute.HostWorkspace -> when (route.tab) {
                            HostWorkspaceTab.AI -> AiScreen(
                                sessions = sessions,
                                selectedSessionId = workspaceActiveSessionId,
                                dashboards = aiDashboards,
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
                                onAccountTerminal = { hostId ->
                                    if (workspaceHostId == hostId && hostTab == HostWorkspaceTab.AI) {
                                        sessionManager.setActiveAiConversation(null, null)
                                        hostTab = HostWorkspaceTab.TERMINAL
                                    }
                                },
                                onOpenProjectTerminal = { session, targetId ->
                                    sessionManager.setActiveAiConversation(null, null)
                                    sessionManager.openProjectTerminal(session, targetId) {
                                        workspaceHostId = session.hostId
                                        hostTab = HostWorkspaceTab.TERMINAL
                                    }
                                },
                                onOpenHostFiles = {
                                    sessionManager.setActiveAiConversation(null, null)
                                    hostTab = HostWorkspaceTab.FILES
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
                                shortcutPanelOpen = shortcutPanelOpen,
                                onShortcutPanelChange = { shortcutPanelOpen = it },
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
            jumpCandidates = hosts,
            onDismiss = { editingHost = null },
            onSave = { saved, connectNow ->
                sessionManager.saveHost(saved)
                editingHost = null
                if (connectNow) {
                    sessionManager.connect(saved) { connected ->
                        workspaceHostId = connected.hostId
                        hostTab = if (connected.ai.installed) HostWorkspaceTab.AI else HostWorkspaceTab.TERMINAL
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
            previewChannel = preferences.previewUpdates,
            installPermissionDeniedHint = installPermissionDeniedHint,
            onStartDownload = { release ->
                installPermissionDeniedHint = false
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
                text = if (isMismatch) stringResource(R.string.shell_host_key_mismatch_title)
                    else stringResource(R.string.shell_host_key_verify_title),
                color = if (isMismatch) cs.error else cs.onSurface,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (isMismatch) {
                        stringResource(
                            R.string.shell_host_key_mismatch_body,
                            prompt.payload.host,
                            prompt.payload.port,
                        )
                    } else {
                        stringResource(
                            R.string.shell_host_key_verify_body,
                            prompt.payload.host,
                            prompt.payload.port,
                        )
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
                            text = stringResource(R.string.shell_server_fingerprint, prompt.payload.keyType.ifBlank { "SSH" }),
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
                                text = stringResource(R.string.shell_saved_fingerprint),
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
                Text(
                    stringResource(
                        if (isMismatch) R.string.shell_confirm_key_change else R.string.shell_trust_key,
                    ),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onReject) {
                Text(stringResource(android.R.string.cancel))
            }
        },
    )
}
