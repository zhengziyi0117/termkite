package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.data.SessionManager

enum class MainTab(val label: String) {
    HOSTS("主机"),
    TERMINAL("终端"),
    HERDR("Herdr"),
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

    var currentTab by remember { mutableStateOf(MainTab.HOSTS) }
    var editingHost by remember { mutableStateOf<HostProfile?>(null) }
    var showKeychain by remember { mutableStateOf(false) }

    val liveSessionsCount = remember(sessions) { sessions.count { it.connected } }
    val herdrHostsCount = remember(sessions) {
        sessions.filter { it.connected && it.herdr.installed }.distinctBy { it.hostId }.size
    }
    val hideBottomBar = currentTab == MainTab.TERMINAL && WindowInsets.isImeVisible

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!hideBottomBar) {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    NavigationBarItem(
                        selected = currentTab == MainTab.HOSTS,
                        onClick = { currentTab = MainTab.HOSTS },
                        icon = { Icon(Icons.Rounded.Dns, contentDescription = null) },
                        label = { Text(MainTab.HOSTS.label) },
                    )
                    NavigationBarItem(
                        selected = currentTab == MainTab.TERMINAL,
                        onClick = { currentTab = MainTab.TERMINAL },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (liveSessionsCount > 0) {
                                        Badge { Text("$liveSessionsCount") }
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Terminal, contentDescription = null)
                            }
                        },
                        label = { Text(MainTab.TERMINAL.label) },
                    )
                    NavigationBarItem(
                        selected = currentTab == MainTab.HERDR,
                        onClick = { currentTab = MainTab.HERDR },
                        icon = {
                            BadgedBox(
                                badge = {
                                    if (herdrHostsCount > 0) {
                                        Badge { Text("$herdrHostsCount") }
                                    }
                                },
                            ) {
                                Icon(Icons.Rounded.Layers, contentDescription = null)
                            }
                        },
                        label = { Text(MainTab.HERDR.label) },
                    )
                    NavigationBarItem(
                        selected = currentTab == MainTab.SETTINGS,
                        onClick = { currentTab = MainTab.SETTINGS },
                        icon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                        label = { Text(MainTab.SETTINGS.label) },
                    )
                }
            }
        },
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
        ) {
            when (currentTab) {
                MainTab.HOSTS -> HostsScreen(
                    hosts = hosts,
                    sessions = sessions,
                    activeSessionId = activeSessionId,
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
                        sessionManager.connect(host) {
                            currentTab = MainTab.TERMINAL
                        }
                    },
                    onDisconnectHost = { hostId ->
                        sessions.filter { it.hostId == hostId }.forEach {
                            sessionManager.disconnect(it.sessionId)
                        }
                    },
                    onOpenSession = { sessionId ->
                        sessionManager.selectSession(sessionId)
                        currentTab = MainTab.TERMINAL
                    },
                    onOpenKeychain = { showKeychain = true },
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

                MainTab.HERDR -> HerdrScreen(
                    sessions = sessions,
                    onRefreshHerdr = sessionManager::refreshHerdr,
                    onAttachHerdr = { session, sessionName ->
                        sessionManager.attachHerdrInNewTab(session, sessionName) {
                            currentTab = MainTab.TERMINAL
                        }
                    },
                    onInstallHerdr = { session ->
                        val cmd = session.herdr.attachCommand.ifBlank {
                            "curl -fsSL https://get.herdr.sh | sh"
                        }
                        sessionManager.selectSession(session.sessionId)
                        sessionManager.runCommandInSession(session.sessionId, cmd)
                        currentTab = MainTab.TERMINAL
                    },
                    onOpenHosts = { currentTab = MainTab.HOSTS },
                )

                MainTab.SETTINGS -> SettingsScreen(
                    preferences = preferences,
                    onUpdatePreferences = sessionManager::updatePreferences,
                    onImportCustomFont = sessionManager::importCustomTerminalFont,
                )
            }
        }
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
                    sessionManager.connect(saved) {
                        currentTab = MainTab.TERMINAL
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
