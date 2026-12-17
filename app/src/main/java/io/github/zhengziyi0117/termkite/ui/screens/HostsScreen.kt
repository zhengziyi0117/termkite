package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.ErrorOutline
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
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.HostListOrder
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.nativecore.AiDashboardDto
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveEmptyState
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
    aiDashboards: Map<Long, AiDashboardDto>,
    connectingHostIds: Set<String>,
    bannerError: String?,
    onClearError: () -> Unit,
    onAddHost: (prefillHost: String?, tailscale: Boolean) -> Unit,
    onEditHost: (HostProfile) -> Unit,
    onDeleteHost: (HostProfile) -> Unit,
    onConnectHost: (HostProfile) -> Unit,
    onDisconnectHost: (String) -> Unit,
    onOpenAi: (Long) -> Unit,
    onOpenSftp: (Long) -> Unit,
    onOpenTerminal: (Long) -> Unit,
    onOpenKeychain: () -> Unit,
    columnCount: Int = 1,
    savedHostOrder: List<String>? = null,
    onSaveHostOrder: (List<String>?) -> Unit = {},
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var tailscaleQuickOpen by rememberSaveable { mutableStateOf(false) }
    var orderOpen by rememberSaveable { mutableStateOf(false) }

    val liveSessionsByHost = remember(sessions) {
        sessions.filter { it.connected }.groupBy { it.hostId }
    }
    val onlineCount = liveSessionsByHost.size

    val sortedHosts = remember(hosts, savedHostOrder) { HostListOrder.sorted(hosts, savedHostOrder) }
    val filteredHosts = remember(sortedHosts, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) sortedHosts else sortedHosts.filter {
            it.displayTitle.lowercase().contains(q) ||
                it.host.lowercase().contains(q) ||
                it.username.lowercase().contains(q)
        }
    }

    val onlineHosts = remember(filteredHosts, liveSessionsByHost) {
        filteredHosts.filter { liveSessionsByHost.containsKey(it.id) }
    }
    val offlineHosts = remember(filteredHosts, liveSessionsByHost) {
        filteredHosts.filterNot { liveSessionsByHost.containsKey(it.id) }
    }

    if (orderOpen) {
        HostOrderSheet(hosts, savedHostOrder, onSave = { ids ->
            onSaveHostOrder(ids)
            orderOpen = false
        }, onDismiss = { orderOpen = false })
    }
    if (tailscaleQuickOpen) {
        TailscaleAddressDialog(onDismiss = { tailscaleQuickOpen = false }) { address ->
            tailscaleQuickOpen = false
            onAddHost(address, true)
        }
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
                HostListActions(
                    searchOpen = searchOpen,
                    onSearch = {
                        searchOpen = !searchOpen
                        if (!searchOpen) searchQuery = ""
                    },
                    onAdd = { onAddHost(null, false) },
                    onKeychain = onOpenKeychain,
                    onTailscale = { tailscaleQuickOpen = true },
                    onOrder = { orderOpen = true },
                    orderEnabled = hosts.size > 1 || savedHostOrder != null,
                )
            },
        )

        AnimatedVisibility(visible = searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.home_search_hosts)) },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
            )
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
                            contentDescription = stringResource(R.string.home_close),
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
                    title = if (searchQuery.isNotBlank()) stringResource(R.string.home_no_host_match) else stringResource(R.string.home_first_host),
                    actionLabel = if (searchQuery.isBlank()) stringResource(R.string.home_new_host) else null,
                    actionIcon = Icons.Rounded.Add,
                    onAction = if (searchQuery.isBlank()) ({ onAddHost(null, false) }) else null,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(columnCount),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = ExpressiveTokens.ScreenPadding,
                    vertical = 6.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(
                    if (columnCount == 1) ExpressiveTokens.GroupGap else 12.dp,
                ),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (onlineHosts.isNotEmpty()) {
                    item(key = "sec_online", span = { GridItemSpan(maxLineSpan) }) {
                        ExpressiveSectionHeader(title = stringResource(R.string.home_online), count = onlineHosts.size)
                    }
                    itemsIndexed(onlineHosts, key = { _, h -> h.id }) { idx, host ->
                        val firstLive = liveSessionsByHost[host.id]?.firstOrNull()
                        val aiCount = firstLive?.let { aiDashboards[it.sessionId]?.items?.count { item -> item.isAgent } } ?: 0
                        HostRowItem(
                            host = host,
                            liveSession = firstLive,
                            aiItemCount = aiCount,
                            connecting = connectingHostIds.contains(host.id),
                            isDark = isDark,
                            shape = hostRowShape(idx, onlineHosts.size, columnCount),
                            onPrimaryTap = {
                                if (firstLive != null) {
                                    if (firstLive.ai.installed) onOpenAi(firstLive.sessionId)
                                    else onOpenTerminal(firstLive.sessionId)
                                } else {
                                    onConnectHost(host)
                                }
                            },
                            onOpenAi = { firstLive?.let { onOpenAi(it.sessionId) } },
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
                    item(key = "sec_offline", span = { GridItemSpan(maxLineSpan) }) {
                        if (onlineHosts.isNotEmpty()) {
                            Spacer(Modifier.height(ExpressiveTokens.SectionSpacing))
                        }
                        ExpressiveSectionHeader(
                            title = if (onlineHosts.isNotEmpty()) stringResource(R.string.home_saved) else stringResource(R.string.home_hosts),
                            count = offlineHosts.size,
                        )
                    }
                    itemsIndexed(offlineHosts, key = { _, h -> h.id }) { idx, host ->
                        HostRowItem(
                            host = host,
                            liveSession = null,
                            aiItemCount = 0,
                            connecting = connectingHostIds.contains(host.id),
                            isDark = isDark,
                            shape = hostRowShape(idx, offlineHosts.size, columnCount),
                            onPrimaryTap = { onConnectHost(host) },
                            onOpenAi = {},
                            onOpenSftp = {},
                            onOpenTerminal = {},
                            onNewShell = { onConnectHost(host) },
                            onEdit = { onEditHost(host) },
                            onDisconnect = {},
                            onDelete = { onDeleteHost(host) },
                        )
                    }
                }

                item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

private fun hostRowShape(index: Int, total: Int, columns: Int): Shape =
    if (columns == 1) groupedItemShape(index, total) else groupedItemShape(0, 1)

@Composable
fun BadgePill(
    text: String,
    containerColor: Color,
    contentColor: Color,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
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
