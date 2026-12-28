package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTopBar

@Composable
internal fun AiWorkspaceBar(
    current: ActiveSession,
    sessions: List<ActiveSession>,
    reconnecting: Set<String>,
    onHosts: () -> Unit,
    onSelect: (Long) -> Unit,
    onRefresh: () -> Unit,
    onAccounts: (() -> Unit)?,
    onNewChat: (() -> Unit)?,
) {
    var menu by remember(current.sessionId) { mutableStateOf(false) }
    var diagnostic by remember(current.sessionId) { mutableStateOf(false) }
    Box {
        ExpressiveTopBar(
            title = current.label,
            leading = {
                ExpressiveIconButton(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.ai_back_to_hosts),
                    onClick = onHosts, size = 48.dp)
            },
            titleExtra = {
                Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.daemon_host_menu))
            },
            onTitleClick = { menu = true },
            actions = {
                ExpressiveIconButton(
                    Icons.Rounded.Refresh, stringResource(if (current.connected) R.string.ai_refresh else R.string.ai_reconnect),
                    onClick = onRefresh, size = 48.dp,
                )
            },
        )
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            sessions.forEach { session ->
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(session.label)
                            val suffix = when {
                                session.hostId in reconnecting -> stringResource(R.string.ai_reconnecting)
                                !session.connected -> stringResource(R.string.ai_disconnected)
                                else -> ""
                            }
                            Text(session.address + suffix, style = MaterialTheme.typography.bodyMedium)
                        }
                    },
                    trailingIcon = {
                        if (session.sessionId == current.sessionId) Icon(Icons.Rounded.Check, null)
                    },
                    onClick = { menu = false; onSelect(session.sessionId) },
                )
            }
            DropdownMenuItem(
                text = { Text(stringResource(R.string.daemon_diagnostic)) },
                onClick = { menu = false; diagnostic = true },
            )
        }
    }
    if (diagnostic) DaemonDiagnosticDialog(current.connected, current.ai) { diagnostic = false }
    if (onAccounts == null && onNewChat == null) return
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 6.dp)) {
        val fontSize = MaterialTheme.typography.labelLarge.fontSize
        val minButton = 52.dp + with(LocalDensity.current) { fontSize.toDp() * 6 }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            maxItemsInEachRow = if (maxWidth >= minButton * 2 + 12.dp) 2 else 1,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val padding = PaddingValues(horizontal = 12.dp, vertical = 10.dp)
            if (onAccounts != null) FilledTonalButton(
                onClick = onAccounts, contentPadding = padding, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(Icons.Outlined.ManageAccounts, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.accounts_title))
            }
            if (onNewChat != null) Button(
                onClick = onNewChat, contentPadding = padding, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            ) {
                Icon(Icons.Rounded.Add, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.ai_new_chat))
            }
        }
    }
}
