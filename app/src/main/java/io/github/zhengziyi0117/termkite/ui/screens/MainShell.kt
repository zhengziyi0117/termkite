package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.data.PendingHostKeyPrompt
import io.github.zhengziyi0117.termkite.data.SessionManager

enum class MainTab(val label: String) {
    HOSTS("主机"),
    HERDR("AI"),
    FILES("文件"),
    TERMINAL("终端"),
    SETTINGS("设置"),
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
    val bannerError by sessionManager.bannerError.collectAsStateWithLifecycle()
    val encryptionWarning by sessionManager.encryptionWarning.collectAsStateWithLifecycle()
    val fgsTimeoutNotice by sessionManager.fgsTimeoutNotice.collectAsStateWithLifecycle()
    val pendingHostKeyPrompt by sessionManager.pendingHostKeyPrompt.collectAsStateWithLifecycle()
    val pendingNotificationNav by sessionManager.pendingNotificationNav.collectAsStateWithLifecycle()
    val herdrDashboards by sessionManager.herdrDashboards.collectAsStateWithLifecycle()

    var currentTab by remember { mutableStateOf(MainTab.HOSTS) }
    var editingHost by remember { mutableStateOf<HostProfile?>(null) }
    var showKeychain by remember { mutableStateOf(false) }

    LaunchedEffect(pendingNotificationNav, sessions, herdrDashboards) {
        val nav = pendingNotificationNav ?: return@LaunchedEffect
        val resolved = sessionManager.resolveValidNotificationTarget(nav)
        if (resolved != null) {
            val (targetSessionId, targetItemId) = resolved
            sessionManager.selectSession(targetSessionId)
            if (nav.openAi) {
                currentTab = MainTab.HERDR
                if (!targetItemId.isNullOrBlank()) {
                    sessionManager.setActiveHerdrConversation(targetSessionId, targetItemId)
                }
            } else {
                currentTab = MainTab.TERMINAL
            }
        }
        sessionManager.consumeNotificationNav()
    }

    val liveSessionsCount = remember(sessions) { sessions.count { it.connected } }
    val herdrBadgeCount = remember(sessions, herdrDashboards) {
        val itemSum = sessions.filter { it.connected }.distinctBy { it.hostId }
            .sumOf { s -> herdrDashboards[s.sessionId]?.items?.size ?: 0 }
        if (itemSum > 0) itemSum else sessions.filter { it.connected && it.herdr.installed }.distinctBy { it.hostId }.size
    }
    val hideBottomBar = (currentTab == MainTab.TERMINAL || currentTab == MainTab.HERDR) && WindowInsets.isImeVisible
    val cs = MaterialTheme.colorScheme
    val navItemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = cs.onSecondaryContainer,
        selectedTextColor = cs.onSurface,
        indicatorColor = cs.secondaryContainer,
        unselectedIconColor = cs.onSurfaceVariant,
        unselectedTextColor = cs.onSurfaceVariant,
    )

    Scaffold(
        containerColor = cs.background,
        bottomBar = {
            if (!hideBottomBar) {
                NavigationBar(
                    containerColor = cs.surfaceContainerLow,
                    tonalElevation = 0.dp,
                ) {
                    NavigationBarItem(
                        selected = currentTab == MainTab.HOSTS,
                        onClick = { currentTab = MainTab.HOSTS },
                        colors = navItemColors,
                        icon = { Icon(Icons.Rounded.Dns, contentDescription = MainTab.HOSTS.label) },
                        label = {
                            Text(
                                MainTab.HOSTS.label,
                                fontWeight = if (currentTab == MainTab.HOSTS) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = currentTab == MainTab.HERDR,
                        onClick = { currentTab = MainTab.HERDR },
                        colors = navItemColors,
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (herdrBadgeCount > 0) {
                                        Badge { Text("$herdrBadgeCount") }
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = MainTab.HERDR.label)
                            }
                        },
                        label = {
                            Text(
                                MainTab.HERDR.label,
                                fontWeight = if (currentTab == MainTab.HERDR) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = currentTab == MainTab.FILES,
                        onClick = { currentTab = MainTab.FILES },
                        colors = navItemColors,
                        icon = { Icon(Icons.Rounded.FolderOpen, contentDescription = MainTab.FILES.label) },
                        label = {
                            Text(
                                MainTab.FILES.label,
                                fontWeight = if (currentTab == MainTab.FILES) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = currentTab == MainTab.TERMINAL,
                        onClick = { currentTab = MainTab.TERMINAL },
                        colors = navItemColors,
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (liveSessionsCount > 0) {
                                        Badge { Text("$liveSessionsCount") }
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Terminal, contentDescription = MainTab.TERMINAL.label)
                            }
                        },
                        label = {
                            Text(
                                MainTab.TERMINAL.label,
                                fontWeight = if (currentTab == MainTab.TERMINAL) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                    )
                    NavigationBarItem(
                        selected = currentTab == MainTab.SETTINGS,
                        onClick = { currentTab = MainTab.SETTINGS },
                        colors = navItemColors,
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = MainTab.SETTINGS.label) },
                        label = {
                            Text(
                                MainTab.SETTINGS.label,
                                fontWeight = if (currentTab == MainTab.SETTINGS) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        },
                    )
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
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
                targetState = currentTab,
                animationSpec = tween(durationMillis = 160),
                label = "main_tab_fade",
            ) { tab ->
                when (tab) {
                    MainTab.HOSTS -> HostsScreen(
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
                                currentTab = if (connected.herdr.installed) MainTab.HERDR else MainTab.TERMINAL
                            }
                        },
                        onDisconnectHost = { hostId ->
                            sessions.filter { it.hostId == hostId }.forEach {
                                sessionManager.disconnect(it.sessionId)
                            }
                        },
                        onOpenHerdr = { sessionId ->
                            sessionManager.selectSession(sessionId)
                            currentTab = MainTab.HERDR
                        },
                        onOpenSftp = { sessionId ->
                            sessionManager.selectSession(sessionId)
                            currentTab = MainTab.FILES
                        },
                        onOpenTerminal = { sessionId ->
                            sessionManager.selectSession(sessionId)
                            currentTab = MainTab.TERMINAL
                        },
                        onOpenKeychain = { showKeychain = true },
                    )

                    MainTab.HERDR -> HerdrScreen(
                        sessions = sessions,
                        selectedSessionId = activeSessionId,
                        dashboards = herdrDashboards,
                        preferences = preferences,
                        sessionManager = sessionManager,
                        onSelectHostSession = sessionManager::selectSession,
                        onAttachRawTerminal = { session, targetId ->
                            sessionManager.attachHerdrInNewTab(session, targetId) {
                                currentTab = MainTab.TERMINAL
                            }
                        },
                        onInstallHerdr = { session ->
                            val cmd = session.herdr.attachCommand.ifBlank {
                                "curl -fsSL https://herdr.dev/install.sh | sh"
                            }
                            sessionManager.selectSession(session.sessionId)
                            sessionManager.runCommandInSession(session.sessionId, cmd)
                            currentTab = MainTab.TERMINAL
                        },
                        onOpenHosts = { currentTab = MainTab.HOSTS },
                    )

                    MainTab.FILES -> SftpScreen(
                        sessions = sessions,
                        selectedSessionId = activeSessionId,
                        preferences = preferences,
                        sessionManager = sessionManager,
                        onSelectHostSession = sessionManager::selectSession,
                        onOpenHosts = { currentTab = MainTab.HOSTS },
                    )

                    MainTab.TERMINAL -> TerminalScreen(
                        sessions = sessions,
                        activeSessionId = activeSessionId,
                        preferences = preferences,
                        onSelectSession = sessionManager::selectSession,
                        onCloseSession = sessionManager::disconnect,
                        onReconnectSession = { deadSession ->
                            val host = hosts.find { it.id == deadSession.hostId }
                            if (host != null) {
                                sessionManager.disconnect(deadSession.sessionId)
                                sessionManager.connect(host)
                            }
                        },
                        onOpenHosts = { currentTab = MainTab.HOSTS },
                        onOpenHerdr = { currentTab = MainTab.HERDR },
                        onUpdateFontSize = { nextSize ->
                            sessionManager.updatePreferences { it.copy(terminalFontSizeSp = nextSize) }
                        },
                    )

                    MainTab.SETTINGS -> SettingsScreen(
                        preferences = preferences,
                        onUpdatePreferences = sessionManager::updatePreferences,
                        onImportCustomFont = sessionManager::importCustomTerminalFont,
                    )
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
                        currentTab = if (connected.herdr.installed) MainTab.HERDR else MainTab.TERMINAL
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
