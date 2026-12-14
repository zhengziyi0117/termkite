package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveEmptyState
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExtraKeysBar
import io.github.zhengziyi0117.termkite.ui.components.NativeTerminalSurface
import io.github.zhengziyi0117.termkite.ui.components.TerminalCanvasView
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TerminalScreen(
    sessions: List<ActiveSession>,
    activeSessionId: Long?,
    preferences: AppPreferences,
    onSelectSession: (Long) -> Unit,
    onCloseSession: (Long) -> Unit,
    onReconnectSession: (ActiveSession) -> Unit,
    onOpenHosts: () -> Unit,
    onOpenHerdr: () -> Unit,
    onUpdateFontSize: (Float) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val activeSession = remember(sessions, activeSessionId) {
        sessions.find { it.sessionId == activeSessionId } ?: sessions.lastOrNull()
    }

    if (activeSession == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(cs.background),
            contentAlignment = Alignment.Center,
        ) {
            ExpressiveEmptyState(
                icon = Icons.Rounded.Terminal,
                title = "无活跃终端",
                actionLabel = "选择主机",
                actionIcon = Icons.Rounded.Dns,
                onAction = onOpenHosts,
            )
        }
        return
    }

    var ctrlActive by remember { mutableStateOf(false) }
    var altActive by remember { mutableStateOf(false) }
    val imeVisible = WindowInsets.isImeVisible
    var terminalViewRef by remember { mutableStateOf<TerminalCanvasView?>(null) }
    val terminalTheme = remember(preferences.terminalThemeId) {
        TerminalThemes.byId(preferences.terminalThemeId)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(terminalTheme.background))
            .imePadding(),
    ) {
        // Compact Pill Tab Bar (strictly aligned 48dp height)
        Surface(
            color = cs.surfaceContainerLowest,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(sessions, key = { it.sessionId }) { session ->
                        SessionTabPill(
                            session = session,
                            selected = session.sessionId == activeSession.sessionId,
                            onSelect = { onSelectSession(session.sessionId) },
                            onClose = { onCloseSession(session.sessionId) },
                        )
                    }
                }

                if (activeSession.herdr.installed) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = "Herdr AI",
                        containerColor = cs.tertiaryContainer,
                        contentColor = cs.onTertiaryContainer,
                        size = 34.dp,
                        iconSize = 17.dp,
                        onClick = onOpenHerdr,
                    )
                }

                ExpressiveIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "新建连接",
                    containerColor = cs.surfaceContainerHigh,
                    contentColor = cs.onSurfaceVariant,
                    size = 34.dp,
                    iconSize = 18.dp,
                    onClick = onOpenHosts,
                )
            }
        }

        // Disconnected banner if session dropped
        if (!activeSession.connected) {
            Surface(
                color = cs.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = activeSession.error?.ifBlank { "连接已断开" } ?: "连接已断开",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { onReconnectSession(activeSession) },
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Refresh,
                            contentDescription = null,
                            tint = cs.onErrorContainer,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text("重连", color = cs.onErrorContainer, fontSize = 12.sp)
                    }
                }
            }
        }

        // Native 60fps Hardware-Accelerated Canvas Terminal
        NativeTerminalSurface(
            sessionId = activeSession.sessionId,
            preferences = preferences,
            ctrlActive = ctrlActive,
            altActive = altActive,
            onConsumeModifiers = {
                ctrlActive = false
                altActive = false
            },
            onPinchFontSize = onUpdateFontSize,
            onViewReady = { terminalViewRef = it },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        )

        ExtraKeysBar(
            ctrlActive = ctrlActive,
            altActive = altActive,
            onToggleCtrl = { ctrlActive = !ctrlActive },
            onToggleAlt = { altActive = !altActive },
            onSendBytes = { bytes ->
                RustBridge.sendInput(activeSession.sessionId, bytes)
                if (ctrlActive || altActive) {
                    ctrlActive = false
                    altActive = false
                }
            },
            onPaste = {
                val clip = clipboard.getText()?.text.orEmpty()
                if (clip.isNotEmpty()) {
                    RustBridge.sendText(activeSession.sessionId, clip)
                }
            },
            onToggleKeyboard = {
                val view = terminalViewRef
                if (view != null) {
                    if (imeVisible) {
                        view.hideKeyboard()
                    } else {
                        view.showKeyboard()
                    }
                }
            },
        )
    }
}

@Composable
private fun SessionTabPill(
    session: ActiveSession,
    selected: Boolean,
    onSelect: () -> Unit,
    onClose: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (selected) cs.primaryContainer else cs.surfaceContainerHigh,
        modifier = Modifier
            .height(34.dp)
            .clip(CircleShape)
            .clickable(onClick = onSelect),
    ) {
        Row(
            modifier = Modifier.padding(start = 10.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (session.connected) SemanticColors.Emerald else cs.error),
            )
            Text(
                text = session.label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            session.latencyMs?.let { rtt ->
                if (session.connected) {
                    Text(
                        text = "${rtt}ms",
                        fontSize = 10.5.sp,
                        fontFamily = FontFamily.Monospace,
                        color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.72f) else cs.onSurfaceVariant,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "关闭",
                    tint = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}
