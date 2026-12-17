package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Terminal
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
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
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

@Composable
internal fun HostRowItem(
    host: HostProfile,
    liveSession: ActiveSession?,
    aiItemCount: Int,
    connecting: Boolean,
    isDark: Boolean,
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
    val connected = liveSession != null
    var menuOpen by remember { mutableStateOf(false) }

    ExpressiveGroupedRow(
        shape = shape,
        containerColor = if (connected) cs.surfaceContainerHigh else cs.surfaceContainer,
        onClick = if (!connecting) onPrimaryTap else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Leading circular avatar with live status dot
            Box(modifier = Modifier.size(40.dp)) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                connected -> if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg
                                else -> cs.surfaceContainerHighest
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (connecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = cs.primary,
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                liveSession?.ai?.installed == true -> Icons.Rounded.AutoAwesome
                                host.isTailscale -> Icons.Rounded.Hub
                                else -> Icons.Rounded.Dns
                            },
                            contentDescription = null,
                            tint = if (connected) SemanticColors.Emerald else cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                if (connected) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .align(Alignment.BottomEnd)
                            .clip(CircleShape)
                            .background(cs.surfaceContainerHigh)
                            .padding(1.5.dp)
                            .clip(CircleShape)
                            .background(SemanticColors.Emerald),
                    )
                }
            }

            // Center two clean lines — iconized metadata, zero badge soup
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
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

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = if (host.authMode == AuthMode.KEY) Icons.Rounded.Key else Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant.copy(alpha = 0.75f),
                        modifier = Modifier.size(12.dp),
                    )
                    if (host.isTailscale) {
                        Icon(
                            imageVector = Icons.Rounded.Hub,
                            contentDescription = "Tailscale",
                            tint = cs.primary.copy(alpha = 0.85f),
                            modifier = Modifier.size(12.dp),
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

            // Compact inline icon quick-actions for live hosts (saves 50dp vertical height per card!)
            if (connected) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Box {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.AutoAwesome,
                            contentDescription = stringResource(R.string.home_ai_chats),
                            containerColor = if (liveSession?.ai?.installed == true) cs.tertiaryContainer else cs.surfaceContainerHighest,
                            contentColor = if (liveSession?.ai?.installed == true) cs.onTertiaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 17.dp,
                            onClick = onOpenAi,
                        )
                        if (aiItemCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .clip(CircleShape)
                                    .background(cs.primary)
                                    .padding(horizontal = 4.dp),
                            ) {
                                Text(
                                    text = "$aiItemCount",
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = cs.onPrimary,
                                    lineHeight = 12.sp,
                                )
                            }
                        }
                    }
                    ExpressiveIconButton(
                        icon = Icons.Rounded.FolderOpen,
                        contentDescription = stringResource(R.string.home_files),
                        containerColor = cs.surfaceContainerHighest,
                        contentColor = cs.onSurfaceVariant,
                        size = 34.dp,
                        iconSize = 17.dp,
                        onClick = onOpenSftp,
                    )
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Terminal,
                        contentDescription = stringResource(R.string.home_terminal),
                        containerColor = cs.surfaceContainerHighest,
                        contentColor = cs.onSurfaceVariant,
                        size = 34.dp,
                        iconSize = 17.dp,
                        onClick = onOpenTerminal,
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(36.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.home_more),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                ) {
                    if (connected) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_new_terminal)) },
                            leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onNewShell()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.home_disconnect)) },
                            leadingIcon = { Icon(Icons.Rounded.LinkOff, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onDisconnect()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_edit)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.home_delete), color = cs.error) },
                        leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = cs.error) },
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
