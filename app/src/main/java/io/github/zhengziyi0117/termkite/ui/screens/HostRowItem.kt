package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.LinkOff
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AuthMode
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ListLeadingIcon

// Padding, leading icon and overflow take 120 dp. Reserve seven title characters before adding shortcuts.
internal fun inlineHostActions(width: Dp, titleSize: Dp): Int {
    val remaining = width - 120.dp - titleSize * 7
    return when {
        remaining >= 96.dp -> 2
        remaining >= 48.dp -> 1
        else -> 0
    }
}

@Composable
internal fun HostRowItem(
    host: HostProfile,
    liveSession: ActiveSession?,
    aiItemCount: Int,
    connecting: Boolean,
    shape: Shape,
    onConnect: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenSftp: () -> Unit,
    onOpenTerminal: () -> Unit,
    onEdit: () -> Unit,
    onDisconnect: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val online = liveSession != null
    val aiFirst = liveSession?.ai?.installed == true
    val primary = when {
        !online -> onConnect
        aiFirst -> onOpenAi
        else -> onOpenTerminal
    }
    val primaryLabel = stringResource(when {
        !online -> R.string.home_connect
        aiFirst -> R.string.home_ai_chats
        else -> R.string.home_terminal
    })
    val alternate = if (aiFirst) onOpenTerminal else onOpenAi
    val alternateIcon = if (aiFirst) Icons.Outlined.Terminal else Icons.Outlined.AutoAwesome
    val alternateLabel = stringResource(if (aiFirst) R.string.home_terminal else R.string.home_ai_chats)
    val files = stringResource(R.string.home_files)
    var menuOpen by remember(host.id, liveSession?.sessionId) { mutableStateOf(false) }

    ExpressiveGroupedRow(
        shape = shape,
        modifier = Modifier.semantics { if (!connecting) onClick(label = primaryLabel, action = null) },
        onClick = if (connecting) null else primary,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val titleSize = MaterialTheme.typography.titleMedium.fontSize
            val slots = inlineHostActions(maxWidth, with(LocalDensity.current) { titleSize.toDp() })
            val showAlternate = online && slots >= 1
            val showFiles = online && slots == 2
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BadgedBox(badge = {
                    if (aiFirst && aiItemCount > 0) {
                        Badge(containerColor = cs.primary) { Text(if (aiItemCount > 99) "99+" else "$aiItemCount") }
                    }
                }) {
                    Surface(
                        shape = CircleShape,
                        color = if (online) cs.primaryContainer else cs.surfaceContainerHigh,
                        modifier = Modifier.size(40.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            when {
                                connecting -> ExpressiveLoadingIndicator(size = 24.dp)
                                aiFirst -> Icon(Icons.Rounded.AutoAwesome, null)
                                online -> Icon(Icons.Outlined.Terminal, null)
                                else -> ListLeadingIcon(Icons.Outlined.Dns)
                            }
                        }
                    }
                }
                Column(Modifier.weight(1f).padding(start = 12.dp, end = 4.dp).heightIn(min = 48.dp),
                    verticalArrangement = Arrangement.Center) {
                    Text(host.displayTitle, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (host.isTailscale) Icon(painterResource(R.drawable.ic_tailscale), "Tailscale",
                            modifier = Modifier.size(14.dp), tint = cs.onSurfaceVariant)
                        Text(
                            if (connecting) stringResource(R.string.home_connecting) else host.addressLine,
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                            maxLines = 1, overflow = TextOverflow.MiddleEllipsis,
                        )
                    }
                }
                if (showFiles) ExpressiveIconButton(Icons.Outlined.FolderOpen, files, onOpenSftp, size = 48.dp)
                if (showAlternate) ExpressiveIconButton(alternateIcon, alternateLabel, alternate, size = 48.dp)
                Box {
                    ExpressiveIconButton(
                        Icons.Rounded.MoreVert, stringResource(R.string.host_tools_for, host.displayTitle),
                        onClick = { menuOpen = true }, size = 48.dp,
                    )
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        Row(
                            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val useKey = host.authMode == AuthMode.KEY
                            Icon(
                                if (useKey) Icons.Outlined.Key else Icons.Outlined.Lock,
                                stringResource(if (useKey) R.string.home_ssh_key else R.string.home_ssh_password),
                                modifier = Modifier.size(18.dp), tint = cs.onSurfaceVariant,
                            )
                            Text(host.addressLine, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant)
                        }
                        @Composable
                        fun MenuAction(icon: ImageVector, label: String, onSelect: () -> Unit) {
                            DropdownMenuItem(
                                text = { Text(label) },
                                leadingIcon = { ListLeadingIcon(icon) },
                                onClick = { menuOpen = false; onSelect() },
                            )
                        }
                        if (online) {
                            if (!showFiles) MenuAction(Icons.Outlined.FolderOpen, files, onOpenSftp)
                            if (!showAlternate) MenuAction(alternateIcon, alternateLabel, alternate)
                            if (!connecting) MenuAction(Icons.Outlined.Terminal, stringResource(R.string.home_new_terminal), onConnect)
                            MenuAction(Icons.Outlined.LinkOff, stringResource(R.string.home_disconnect), onDisconnect)
                        }
                        MenuAction(Icons.Outlined.Edit, stringResource(R.string.home_edit), onEdit)
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_delete), color = cs.error) },
                            leadingIcon = { ListLeadingIcon(Icons.Rounded.DeleteOutline, tint = cs.error) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}
