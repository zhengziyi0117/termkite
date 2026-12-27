package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.rounded.Circle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AuthMode
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ListLeadingIcon
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HostRowItem(
    host: HostProfile,
    liveSession: ActiveSession?,
    aiItemCount: Int,
    connecting: Boolean,
    shape: Shape,
    onPrimaryTap: () -> Unit,
    onOpenAi: () -> Unit,
    onOpenSftp: () -> Unit,
    onOpenTerminal: () -> Unit,
    onNewShell: () -> Unit,
    onEdit: () -> Unit,
    onDisconnect: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }

    ExpressiveGroupedRow(
        shape = shape,
        onClick = if (!connecting) onPrimaryTap else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Box(
                modifier = Modifier.size(width = 36.dp, height = 48.dp).padding(end = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (connecting) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = cs.primary)
                } else {
                    ListLeadingIcon(Icons.Outlined.Dns)
                }
            }

            // Keep all three shortcuts together when a narrow column forces them below the address.
            FlowRow(Modifier.weight(1f)) {
                HostDetails(
                    host = host,
                    connected = liveSession != null,
                    connecting = connecting,
                    modifier = Modifier.weight(1f).widthIn(min = 104.dp).heightIn(min = 48.dp),
                )
                if (liveSession != null) {
                    Row {
                        Box {
                            ExpressiveIconButton(
                                icon = if (liveSession.ai.installed) Icons.Rounded.AutoAwesome else Icons.Outlined.AutoAwesome,
                                contentDescription = stringResource(R.string.home_ai_chats),
                                size = 48.dp,
                                onClick = onOpenAi,
                            )
                            if (aiItemCount > 0) {
                                Text(
                                    text = "$aiItemCount",
                                    modifier = Modifier.align(Alignment.TopEnd)
                                        .background(cs.primary, CircleShape)
                                        .padding(horizontal = 4.dp),
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onPrimary,
                                    lineHeight = 12.sp,
                                )
                            }
                        }
                        ExpressiveIconButton(
                            icon = Icons.Outlined.FolderOpen,
                            contentDescription = stringResource(R.string.home_files),
                            size = 48.dp,
                            onClick = onOpenSftp,
                        )
                        ExpressiveIconButton(
                            icon = Icons.Outlined.Terminal,
                            contentDescription = stringResource(R.string.home_terminal),
                            size = 48.dp,
                            onClick = onOpenTerminal,
                        )
                    }
                }
            }

            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(48.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.home_more),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    if (liveSession != null) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_new_terminal)) },
                            leadingIcon = { ListLeadingIcon(Icons.Outlined.Terminal) },
                            onClick = {
                                menuOpen = false
                                onNewShell()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_disconnect)) },
                            leadingIcon = { ListLeadingIcon(Icons.Outlined.LinkOff) },
                            onClick = {
                                menuOpen = false
                                onDisconnect()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_edit)) },
                        leadingIcon = { ListLeadingIcon(Icons.Outlined.Edit) },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_delete), color = cs.error) },
                        leadingIcon = { ListLeadingIcon(Icons.Rounded.DeleteOutline, tint = cs.error) },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun HostDetails(host: HostProfile, connected: Boolean, connecting: Boolean, modifier: Modifier) {
    val cs = MaterialTheme.colorScheme
    val useKey = host.authMode == AuthMode.KEY
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (connected) {
                Icon(
                    imageVector = Icons.Rounded.Circle,
                    contentDescription = stringResource(R.string.home_online),
                    tint = SemanticColors.Emerald,
                    modifier = Modifier.size(10.dp),
                )
            }
            Text(
                text = host.displayTitle,
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (connecting) {
                Text(
                    text = stringResource(R.string.home_connecting),
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.primary,
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Icon(
                imageVector = if (useKey) Icons.Outlined.Key else Icons.Outlined.Lock,
                contentDescription = stringResource(if (useKey) R.string.home_ssh_key else R.string.home_ssh_password),
                tint = cs.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            if (host.isTailscale) {
                Icon(
                    painter = painterResource(R.drawable.ic_tailscale),
                    contentDescription = "Tailscale",
                    tint = cs.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = host.addressLine,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
