package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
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
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveEmptyState
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveMiniStat
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSectionHeader
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTopBar
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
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

    val onlineHosts = remember(filteredHosts, liveSessionsByHost) {
        filteredHosts.filter { liveSessionsByHost.containsKey(it.id) }
    }
    val offlineHosts = remember(filteredHosts, liveSessionsByHost) {
        filteredHosts.filterNot { liveSessionsByHost.containsKey(it.id) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        // Unified 56dp M3E Top Bar — zero duplicate buttons, icon-first actions
        ExpressiveTopBar(
            title = "TermKite",
            titleExtra = {
                if (onlineCount > 0) {
                    ExpressiveMiniStat(
                        dotColor = SemanticColors.Emerald,
                        text = "$onlineCount",
                    )
                }
            },
            actions = {
                ExpressiveIconButton(
                    icon = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "搜索",
                    onClick = {
                        searchOpen = !searchOpen
                        if (!searchOpen) searchQuery = ""
                    },
                )
                ExpressiveIconButton(
                    icon = Icons.Rounded.Hub,
                    contentDescription = "Tailscale 直连",
                    containerColor = if (tailscaleQuickOpen) cs.secondaryContainer else Color.Transparent,
                    contentColor = if (tailscaleQuickOpen) cs.onSecondaryContainer else cs.onSurfaceVariant,
                    onClick = { tailscaleQuickOpen = !tailscaleQuickOpen },
                )
                ExpressiveIconButton(
                    icon = Icons.Rounded.Key,
                    contentDescription = "SSH 密钥",
                    onClick = onOpenKeychain,
                )
                ExpressiveIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "添加主机",
                    containerColor = cs.primaryContainer,
                    contentColor = cs.onPrimaryContainer,
                    onClick = { onAddHost(null, false) },
                )
            },
        )

        AnimatedVisibility(visible = searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("搜索主机 / IP / 用户") },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
            )
        }

        AnimatedVisibility(visible = tailscaleQuickOpen) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = cs.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    OutlinedTextField(
                        value = tailscaleInput,
                        onValueChange = { tailscaleInput = it },
                        placeholder = { Text("MagicDNS 或 100.x IP") },
                        singleLine = true,
                        shape = CircleShape,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            val target = tailscaleInput.trim()
                            tailscaleInput = ""
                            tailscaleQuickOpen = false
                            onAddHost(target, true)
                        }),
                        modifier = Modifier.weight(1f),
                    )
                    ExpressiveIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = "连接",
                        containerColor = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer,
                        onClick = {
                            val target = tailscaleInput.trim()
                            tailscaleInput = ""
                            tailscaleQuickOpen = false
                            onAddHost(target, true)
                        },
                    )
                }
            }
        }

        AnimatedVisibility(visible = bannerError != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
                shape = RoundedCornerShape(16.dp),
                color = cs.errorContainer,
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = cs.onErrorContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = bannerError.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onErrorContainer,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(onClick = onClearError, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "关闭",
                            tint = cs.onErrorContainer,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        }

        if (filteredHosts.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.Dns,
                    title = if (searchQuery.isNotBlank()) "无匹配主机" else "添加第一台主机",
                    actionLabel = if (searchQuery.isBlank()) "新建主机" else null,
                    actionIcon = Icons.Rounded.Add,
                    onAction = if (searchQuery.isBlank()) ({ onAddHost(null, false) }) else null,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = ExpressiveTokens.ScreenPadding,
                    vertical = 6.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
            ) {
                if (onlineHosts.isNotEmpty()) {
                    item(key = "sec_online") {
                        ExpressiveSectionHeader(title = "在线", count = onlineHosts.size)
                    }
                    itemsIndexed(onlineHosts, key = { _, h -> h.id }) { idx, host ->
                        val firstLive = liveSessionsByHost[host.id]?.firstOrNull()
                        val herdrCount = firstLive?.let { herdrDashboards[it.sessionId]?.items?.size } ?: 0
                        HostRowItem(
                            host = host,
                            liveSession = firstLive,
                            herdrItemCount = herdrCount,
                            connecting = connectingHostIds.contains(host.id),
                            isDark = isDark,
                            shape = groupedItemShape(idx, onlineHosts.size),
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

                if (offlineHosts.isNotEmpty()) {
                    item(key = "sec_offline") {
                        if (onlineHosts.isNotEmpty()) {
                            Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                        }
                        ExpressiveSectionHeader(
                            title = if (onlineHosts.isNotEmpty()) "已保存" else "主机",
                            count = offlineHosts.size,
                        )
                    }
                    itemsIndexed(offlineHosts, key = { _, h -> h.id }) { idx, host ->
                        HostRowItem(
                            host = host,
                            liveSession = null,
                            herdrItemCount = 0,
                            connecting = connectingHostIds.contains(host.id),
                            isDark = isDark,
                            shape = groupedItemShape(idx, offlineHosts.size),
                            onPrimaryTap = { onConnectHost(host) },
                            onOpenHerdr = {},
                            onOpenSftp = {},
                            onOpenTerminal = {},
                            onNewShell = { onConnectHost(host) },
                            onEdit = { onEditHost(host) },
                            onDisconnect = {},
                            onDelete = { onDeleteHost(host) },
                        )
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

@Composable
private fun HostRowItem(
    host: HostProfile,
    liveSession: ActiveSession?,
    herdrItemCount: Int,
    connecting: Boolean,
    isDark: Boolean,
    shape: Shape,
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
                                liveSession?.herdr?.installed == true -> Icons.Rounded.AutoAwesome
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
                    if (connected) {
                        liveSession?.latencyMs?.let { ms ->
                            Text(
                                text = "${ms}ms",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = SemanticColors.Emerald,
                            )
                        }
                    } else if (connecting) {
                        Text(
                            text = "连接中",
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
                            contentDescription = "Herdr AI",
                            containerColor = if (liveSession?.herdr?.installed == true) cs.tertiaryContainer else cs.surfaceContainerHighest,
                            contentColor = if (liveSession?.herdr?.installed == true) cs.onTertiaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 17.dp,
                            onClick = onOpenHerdr,
                        )
                        if (herdrItemCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .clip(CircleShape)
                                    .background(cs.primary)
                                    .padding(horizontal = 4.dp),
                            ) {
                                Text(
                                    text = "$herdrItemCount",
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
                        contentDescription = "文件",
                        containerColor = cs.surfaceContainerHighest,
                        contentColor = cs.onSurfaceVariant,
                        size = 34.dp,
                        iconSize = 17.dp,
                        onClick = onOpenSftp,
                    )
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Terminal,
                        contentDescription = "终端",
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
                        contentDescription = "更多",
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
                            text = { Text("新建终端") },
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
                        text = { Text("编辑") },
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
            .clip(CircleShape)
            .background(containerColor)
            .padding(horizontal = 7.dp, vertical = 2.dp),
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
