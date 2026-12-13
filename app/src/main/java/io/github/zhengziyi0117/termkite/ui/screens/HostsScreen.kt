package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AuthMode
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

@Composable
fun HostsScreen(
    hosts: List<HostProfile>,
    sessions: List<ActiveSession>,
    herdrDashboards: Map<Long, HerdrDashboardDto>,
    connectingHostIds: Set<String>,
    bannerError: String?,
    onClearError: () -> Unit,
    onAddHost: (prefillHost: String?, tailscale: Boolean) -> Unit,
    onEditHost: (HostProfile) -> Unit,
    onDeleteHost: (HostProfile) -> Unit,
    onConnectHost: (HostProfile) -> Unit,
    onDisconnectHost: (String) -> Unit,
    onOpenHerdr: (Long) -> Unit,
    onOpenSftp: (Long) -> Unit,
    onOpenTerminal: (Long) -> Unit,
    onOpenKeychain: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var tailscaleQuickOpen by remember { mutableStateOf(false) }
    var tailscaleInput by remember { mutableStateOf("") }

    val liveSessionsByHost = remember(sessions) {
        sessions.filter { it.connected }.groupBy { it.hostId }
    }
    val onlineCount = liveSessionsByHost.size

    val filteredHosts = remember(hosts, searchQuery, liveSessionsByHost) {
        val q = searchQuery.trim().lowercase()
        val matched = if (q.isEmpty()) hosts else hosts.filter {
            it.displayTitle.lowercase().contains(q) ||
                it.host.lowercase().contains(q) ||
                it.username.lowercase().contains(q)
        }
        matched.sortedWith(
            compareByDescending<HostProfile> { liveSessionsByHost.containsKey(it.id) }
                .thenByDescending { it.lastConnectedAt },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        // Sleek Top App Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "TermKite",
                        style = MaterialTheme.typography.titleLarge,
                        color = cs.onBackground,
                    )
                    if (onlineCount > 0) {
                        BadgePill(
                            text = "$onlineCount 台在线",
                            containerColor = if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
                            contentColor = SemanticColors.Emerald,
                        )
                    }
                }
            }
            IconButton(onClick = {
                searchOpen = !searchOpen
                if (!searchOpen) searchQuery = ""
            }) {
                Icon(
                    imageVector = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "Search",
                    tint = cs.onSurfaceVariant,
                )
            }
            IconButton(onClick = onOpenKeychain) {
                Icon(
                    imageVector = Icons.Rounded.Key,
                    contentDescription = "SSH Keys",
                    tint = cs.onSurfaceVariant,
                )
            }
            FilledTonalIconButton(onClick = { onAddHost(null, false) }) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add Host",
                )
            }
        }

        AnimatedVisibility(visible = searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索主机名、IP 或用户名…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        AnimatedVisibility(visible = bannerError != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                shape = RoundedCornerShape(14.dp),
                color = cs.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = cs.onErrorContainer, modifier = Modifier.size(18.dp))
                    Text(
                        text = bannerError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onClearError, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Rounded.Close, contentDescription = "Dismiss", tint = cs.onErrorContainer, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Quick Actions Row
            item(key = "quick_actions") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onAddHost(null, false) },
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("添加主机", fontSize = 13.sp)
                        }
                        OutlinedButton(
                            onClick = { tailscaleQuickOpen = !tailscaleQuickOpen },
                            modifier = Modifier
                                .weight(1f)
                                .height(42.dp),
                            shape = RoundedCornerShape(12.dp),
                        ) {
                            Icon(Icons.Rounded.Hub, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Tailscale 直连", fontSize = 13.sp)
                        }
                    }

                    AnimatedVisibility(visible = tailscaleQuickOpen) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = cs.surfaceContainer,
                            border = BorderStroke(1.dp, cs.outlineVariant),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = "复用本机已连接的 Tailscale 网络，输入 MagicDNS 主机名或 100.x IP：",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = tailscaleInput,
                                        onValueChange = { tailscaleInput = it },
                                        placeholder = { Text("devbox.tailnet.ts.net") },
                                        singleLine = true,
                                        shape = RoundedCornerShape(12.dp),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = {
                                            val target = tailscaleInput.trim()
                                            tailscaleInput = ""
                                            tailscaleQuickOpen = false
                                            onAddHost(target, true)
                                        }),
                                        modifier = Modifier.weight(1f),
                                    )
                                    FilledTonalIconButton(
                                        onClick = {
                                            val target = tailscaleInput.trim()
                                            tailscaleInput = ""
                                            tailscaleQuickOpen = false
                                            onAddHost(target, true)
                                        },
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Continue")
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Section Header
            item(key = "section_title") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "主机列表",
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(8.dp))
                    BadgePill(
                        text = "${hosts.size}",
                        containerColor = cs.surfaceContainerHigh,
                        contentColor = cs.onSurfaceVariant,
                    )
                }
            }

            if (filteredHosts.isEmpty()) {
                item(key = "empty") {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 34.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(50.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(cs.primaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Dns,
                                    contentDescription = null,
                                    tint = cs.onPrimaryContainer,
                                    modifier = Modifier.size(26.dp),
                                )
                            }
                            Text(
                                text = if (searchQuery.isNotBlank()) "未找到匹配的主机" else "还没有保存任何主机",
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "支持密码、Ed25519 密钥与 Tailscale MagicDNS；连接后自动捕捉 Herdr 实时数据，并可直接浏览 SFTP 文件。",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            if (searchQuery.isBlank()) {
                                Spacer(Modifier.height(4.dp))
                                Button(
                                    onClick = { onAddHost(null, false) },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("添加第一台主机")
                                }
                            }
                        }
                    }
                }
            } else {
                items(filteredHosts, key = { it.id }) { host ->
                    val hostSessions = liveSessionsByHost[host.id].orEmpty()
                    val firstLive = hostSessions.firstOrNull()
                    val connecting = connectingHostIds.contains(host.id)
                    val herdrCount = firstLive?.let { herdrDashboards[it.sessionId]?.items?.size } ?: 0
                    HostCardItem(
                        host = host,
                        liveSession = firstLive,
                        herdrItemCount = herdrCount,
                        connecting = connecting,
                        isDark = isDark,
                        onPrimaryTap = {
                            if (firstLive != null) {
                                if (firstLive.herdr.installed) onOpenHerdr(firstLive.sessionId)
                                else onOpenTerminal(firstLive.sessionId)
                            } else {
                                onConnectHost(host)
                            }
                        },
                        onOpenHerdr = { firstLive?.let { onOpenHerdr(it.sessionId) } },
                        onOpenSftp = { firstLive?.let { onOpenSftp(it.sessionId) } },
                        onOpenTerminal = { firstLive?.let { onOpenTerminal(it.sessionId) } },
                        onNewShell = { onConnectHost(host) },
                        onEdit = { onEditHost(host) },
                        onDisconnect = { onDisconnectHost(host.id) },
                        onDelete = { onDeleteHost(host) },
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun HostCardItem(
    host: HostProfile,
    liveSession: ActiveSession?,
    herdrItemCount: Int,
    connecting: Boolean,
    isDark: Boolean,
    onPrimaryTap: () -> Unit,
    onOpenHerdr: () -> Unit,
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

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(
            width = 1.dp,
            color = if (connected) SemanticColors.Emerald.copy(alpha = 0.45f) else cs.outlineVariant,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !connecting, onClick = onPrimaryTap),
    ) {
        Column {
            Row(
                modifier = Modifier.padding(start = 14.dp, top = 13.dp, bottom = 12.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(
                            if (connected) {
                                if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg
                            } else {
                                cs.surfaceContainerHigh
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (connecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = cs.primary,
                        )
                    } else {
                        Icon(
                            imageVector = when {
                                liveSession?.herdr?.installed == true -> Icons.Rounded.Layers
                                host.isTailscale -> Icons.Rounded.Hub
                                else -> Icons.Rounded.Dns
                            },
                            contentDescription = null,
                            tint = if (connected) SemanticColors.Emerald else cs.onSurfaceVariant,
                            modifier = Modifier.size(21.dp),
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (connected) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(SemanticColors.Emerald),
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
                        if (connected) {
                            val rttText = liveSession?.latencyMs?.let { "${it}ms" } ?: "在线"
                            BadgePill(
                                text = rttText,
                                containerColor = if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
                                contentColor = SemanticColors.Emerald,
                            )
                        } else if (connecting) {
                            BadgePill(
                                text = "连接中…",
                                containerColor = cs.primaryContainer,
                                contentColor = cs.onPrimaryContainer,
                            )
                        }
                    }

                    Text(
                        text = host.addressLine,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BadgePill(
                            text = if (host.authMode == AuthMode.KEY) "密钥" else "密码",
                            containerColor = cs.surfaceContainerHigh,
                            contentColor = cs.onSurfaceVariant,
                        )
                        if (host.isTailscale) {
                            BadgePill(
                                text = "Tailscale",
                                containerColor = cs.primaryContainer.copy(alpha = 0.75f),
                                contentColor = cs.onPrimaryContainer,
                            )
                        }
                        if (liveSession?.herdr?.installed == true) {
                            BadgePill(
                                text = if (herdrItemCount > 0) "Herdr · $herdrItemCount" else "Herdr",
                                containerColor = cs.tertiaryContainer,
                                contentColor = cs.onTertiaryContainer,
                            )
                        }
                    }
                }

                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Host actions",
                            tint = cs.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(
                        expanded = menuOpen,
                        onDismissRequest = { menuOpen = false },
                    ) {
                        if (connected) {
                            DropdownMenuItem(
                                text = { Text("新建终端标签") },
                                leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onNewShell()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("断开连接") },
                                leadingIcon = { Icon(Icons.Rounded.LinkOff, contentDescription = null) },
                                onClick = {
                                    menuOpen = false
                                    onDisconnect()
                                },
                            )
                        }
                        DropdownMenuItem(
                            text = { Text("编辑主机") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onEdit()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = cs.error) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteOutline, contentDescription = null, tint = cs.error) },
                            onClick = {
                                menuOpen = false
                                onDelete()
                            },
                        )
                    }
                }
            }

            // Direct Native Workspace Action Strip on Connected Hosts (Jump straight to Herdr / Files / Terminal!)
            if (connected) {
                HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.7f))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    HostQuickPill(
                        icon = Icons.Rounded.Layers,
                        label = if (herdrItemCount > 0) "Herdr ($herdrItemCount)" else "Herdr",
                        highlight = liveSession?.herdr?.installed == true,
                        onClick = onOpenHerdr,
                        modifier = Modifier.weight(1f),
                    )
                    HostQuickPill(
                        icon = Icons.Rounded.FolderOpen,
                        label = "文件",
                        highlight = false,
                        onClick = onOpenSftp,
                        modifier = Modifier.weight(1f),
                    )
                    HostQuickPill(
                        icon = Icons.Rounded.Terminal,
                        label = "终端",
                        highlight = false,
                        onClick = onOpenTerminal,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HostQuickPill(
    icon: ImageVector,
    label: String,
    highlight: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (highlight) cs.tertiaryContainer else cs.surfaceContainerHigh,
        modifier = modifier
            .height(34.dp)
            .clickable(onClick = onClick),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (highlight) cs.onTertiaryContainer else cs.onSurfaceVariant,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (highlight) cs.onTertiaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun BadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(containerColor)
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
        )
    }
}
