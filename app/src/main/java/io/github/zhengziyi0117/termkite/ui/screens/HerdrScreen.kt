package io.github.zhengziyi0117.termkite.ui.screens

import android.graphics.Typeface
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrItemDto
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HerdrScreen(
    sessions: List<ActiveSession>,
    selectedSessionId: Long?,
    dashboards: Map<Long, HerdrDashboardDto>,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onSelectHostSession: (Long) -> Unit,
    onAttachRawTerminal: (ActiveSession, targetId: String?) -> Unit,
    onInstallHerdr: (ActiveSession) -> Unit,
    onOpenHosts: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val scope = rememberCoroutineScope()

    val liveByHost = remember(sessions) {
        sessions.filter { it.connected }.distinctBy { it.hostId }
    }
    val currentSession = remember(liveByHost, selectedSessionId) {
        liveByHost.find { it.sessionId == selectedSessionId } ?: liveByHost.firstOrNull()
    }

    var loading by remember { mutableStateOf(false) }
    var filterMode by remember { mutableStateOf("all") } // "all" | "agents" | workspace name
    var inspectingItem by remember { mutableStateOf<HerdrItemDto?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Auto-capture live Herdr data every 3s while viewing this screen (zero terminal needed!).
    LaunchedEffect(currentSession?.sessionId) {
        val sid = currentSession?.sessionId ?: return@LaunchedEffect
        loading = true
        sessionManager.refreshHerdrDashboard(sid)
        loading = false
        while (isActive) {
            delay(3_000)
            sessionManager.refreshHerdrDashboard(sid)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(cs.background),
    ) {
        // Top Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(cs.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Layers,
                    contentDescription = null,
                    tint = cs.onTertiaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Herdr 控制台",
                    style = MaterialTheme.typography.titleLarge,
                    color = cs.onBackground,
                )
                Text(
                    text = "原生捕捉实时数据与输出，无需进入终端",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            }
            if (currentSession != null) {
                IconButton(
                    onClick = {
                        scope.launch {
                            loading = true
                            sessionManager.refreshHerdr(currentSession.sessionId)
                            sessionManager.refreshHerdrDashboard(currentSession.sessionId)
                            loading = false
                        }
                    },
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = cs.onSurfaceVariant)
                    }
                }
                if (currentSession.herdr.installed) {
                    FilledTonalIconButton(onClick = { showCreateDialog = true }) {
                        Icon(Icons.Rounded.Add, contentDescription = "New Herdr task")
                    }
                }
            }
        }

        if (liveByHost.isEmpty() || currentSession == null) {
            EmptyHerdrNoHostCard(onOpenHosts = onOpenHosts)
            return
        }

        // Host switcher pills (if multiple hosts connected)
        if (liveByHost.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp),
            ) {
                items(liveByHost, key = { it.sessionId }) { s ->
                    FilterChip(
                        selected = s.sessionId == currentSession.sessionId,
                        onClick = {
                            filterMode = "all"
                            onSelectHostSession(s.sessionId)
                        },
                        label = { Text(s.label.removeSuffix(" · Herdr")) },
                    )
                }
            }
        }

        val dashboard = dashboards[currentSession.sessionId]
        val probe = currentSession.herdr

        AnimatedVisibility(visible = statusBanner != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = cs.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = statusBanner.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = { statusBanner = null }) {
                        Text("关闭", fontSize = 12.sp)
                    }
                }
            }
        }

        if (!probe.installed && dashboard?.running != true) {
            HerdrNotInstalledCard(
                session = currentSession,
                onInstall = { onInstallHerdr(currentSession) },
                onRetry = {
                    scope.launch {
                        loading = true
                        sessionManager.refreshHerdr(currentSession.sessionId)
                        sessionManager.refreshHerdrDashboard(currentSession.sessionId)
                        loading = false
                    }
                },
            )
            return
        }

        val allItems = dashboard?.items.orEmpty()
        val waitingCount = allItems.count { it.status == "waiting" || it.status == "blocked" }
        val workingCount = allItems.count { it.status == "working" }
        val agentCount = allItems.count { it.isAgent }

        val visibleItems = remember(allItems, filterMode) {
            when (filterMode) {
                "all" -> allItems
                "agents" -> allItems.filter { it.isAgent }
                else -> allItems.filter { it.workspace == filterMode }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Compact Live Telemetry Card
            item(key = "summary") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = cs.surfaceContainer,
                    border = BorderStroke(1.dp, cs.outlineVariant),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(if (dashboard?.running == true) SemanticColors.Emerald else SemanticColors.Amber),
                            )
                            Text(
                                text = currentSession.label.removeSuffix(" · Herdr"),
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            BadgePill(
                                text = if ((dashboard?.backend ?: probe.backend) == "core") "Herdr Core" else "Legacy",
                                containerColor = cs.tertiaryContainer,
                                contentColor = cs.onTertiaryContainer,
                            )
                            if (dashboard?.running == true) {
                                BadgePill(
                                    text = "实时捕捉",
                                    containerColor = if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
                                    contentColor = SemanticColors.Emerald,
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            MetricTile(
                                label = "总实例",
                                value = "${allItems.size}",
                                accent = cs.primary,
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                label = "Agent",
                                value = "$agentCount",
                                accent = SemanticColors.Violet,
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                label = "运行中",
                                value = "$workingCount",
                                accent = SemanticColors.Emerald,
                                modifier = Modifier.weight(1f),
                            )
                            MetricTile(
                                label = "待确认",
                                value = "$waitingCount",
                                accent = SemanticColors.Amber,
                                modifier = Modifier.weight(1f),
                            )
                        }

                        if (!dashboard?.note.isNullOrBlank()) {
                            Text(
                                text = dashboard?.note.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            // Filter Chips Row
            if (allItems.isNotEmpty()) {
                item(key = "filters") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        FilterChip(
                            selected = filterMode == "all",
                            onClick = { filterMode = "all" },
                            label = { Text("全部 (${allItems.size})") },
                        )
                        if (agentCount > 0) {
                            FilterChip(
                                selected = filterMode == "agents",
                                onClick = { filterMode = "agents" },
                                leadingIcon = {
                                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(15.dp))
                                },
                                label = { Text("Agent ($agentCount)") },
                            )
                        }
                        dashboard?.workspaces.orEmpty().forEach { ws ->
                            FilterChip(
                                selected = filterMode == ws,
                                onClick = { filterMode = ws },
                                label = { Text(ws) },
                            )
                        }
                    }
                }
            }

            if (visibleItems.isEmpty()) {
                item(key = "empty_items") {
                    Surface(
                        shape = RoundedCornerShape(18.dp),
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(30.dp),
                            )
                            Text(
                                text = if (dashboard?.running == true) "当前没有活跃的 Herdr 会话或任务" else "Herdr 守护进程尚未启动",
                                style = MaterialTheme.typography.titleMedium,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "可以直接点击下方按钮新建一个受管任务或 Agent（无需打开终端），也可以在服务器启动后点右上角刷新。",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = { showCreateDialog = true },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("新建 Herdr 任务")
                                }
                                OutlinedButton(
                                    onClick = { onAttachRawTerminal(currentSession, null) },
                                    shape = RoundedCornerShape(12.dp),
                                ) {
                                    Icon(Icons.Rounded.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("原始终端")
                                }
                            }
                        }
                    }
                }
            } else {
                items(visibleItems, key = { it.id }) { item ->
                    HerdrItemCard(
                        item = item,
                        isDark = isDark,
                        onInspect = { inspectingItem = item },
                        onInterrupt = {
                            scope.launch {
                                sessionManager.sendHerdrKeys(currentSession.sessionId, item.id, listOf("C-c"))
                                    .onSuccess { statusBanner = "已向 ${item.title} 发送 Ctrl+C" }
                                    .onFailure { statusBanner = "中断失败：${it.message}" }
                            }
                        },
                        onKill = {
                            scope.launch {
                                sessionManager.killHerdrItem(currentSession.sessionId, item.id)
                                    .onSuccess { statusBanner = "已结束 ${item.title}" }
                                    .onFailure { statusBanner = "结束失败：${it.message}" }
                            }
                        },
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }

        // Native Live Output Inspector Bottom Sheet (NO TERMINAL NEEDED!)
        inspectingItem?.let { target ->
            HerdrLiveInspectorSheet(
                session = currentSession,
                item = target,
                preferences = preferences,
                sessionManager = sessionManager,
                onDismiss = { inspectingItem = null },
                onOpenRawTerminal = {
                    inspectingItem = null
                    onAttachRawTerminal(currentSession, target.id)
                },
            )
        }

        if (showCreateDialog) {
            CreateHerdrTaskDialog(
                onDismiss = { showCreateDialog = false },
                onCreate = { name, cmd, cwd ->
                    showCreateDialog = false
                    scope.launch {
                        sessionManager.runHerdrItem(currentSession.sessionId, name, cmd, cwd)
                            .onSuccess { id ->
                                statusBanner = if (id.isNotBlank()) "已启动 Herdr 实例 $id" else "已启动新任务"
                            }
                            .onFailure { err ->
                                statusBanner = "启动失败：${err.message}"
                            }
                    }
                },
            )
        }
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = value,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace,
                color = accent,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = cs.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun HerdrItemCard(
    item: HerdrItemDto,
    isDark: Boolean,
    onInspect: () -> Unit,
    onInterrupt: () -> Unit,
    onKill: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val (statusLabel, statusColor, statusBg) = when (item.status) {
        "waiting", "blocked" -> Triple(
            "等待确认",
            SemanticColors.Amber,
            if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg,
        )
        "working" -> Triple(
            "运行中",
            SemanticColors.Emerald,
            if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
        )
        "done" -> Triple(
            "已完成",
            SemanticColors.Indigo,
            if (isDark) SemanticColors.IndigoDarkBg else SemanticColors.IndigoLightBg,
        )
        "exited" -> Triple(
            if (item.exitCode != null && item.exitCode != 0) "异常退出 (${item.exitCode})" else "已退出",
            cs.onSurfaceVariant,
            cs.surfaceContainerHigh,
        )
        else -> Triple("空闲", cs.onSurfaceVariant, cs.surfaceContainerHigh)
    }

    val highlightBorder = when (item.status) {
        "waiting", "blocked" -> SemanticColors.Amber.copy(alpha = 0.65f)
        "working" -> SemanticColors.Emerald.copy(alpha = 0.45f)
        else -> cs.outlineVariant
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, highlightBorder),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onInspect),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(
                            if (item.isAgent) {
                                if (isDark) SemanticColors.VioletDarkBg else SemanticColors.VioletLightBg
                            } else {
                                cs.surfaceContainerHigh
                            },
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (item.isAgent) Icons.Rounded.AutoAwesome else Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = if (item.isAgent) SemanticColors.Violet else cs.onSurfaceVariant,
                        modifier = Modifier.size(19.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = item.title.ifBlank { item.id },
                            style = MaterialTheme.typography.titleMedium,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        BadgePill(
                            text = statusLabel,
                            containerColor = statusBg,
                            contentColor = statusColor,
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        if (item.isAgent && item.agentKind.isNotBlank()) {
                            Text(
                                text = item.agentKind,
                                style = MaterialTheme.typography.labelSmall,
                                color = SemanticColors.Violet,
                            )
                            Text("·", style = MaterialTheme.typography.labelSmall, color = cs.onSurfaceVariant)
                        }
                        Text(
                            text = item.command.ifBlank { item.id },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (item.statusMessage.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = cs.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = item.statusMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    )
                }
            }

            item.progress?.let { pct ->
                LinearProgressIndicator(
                    progress = { (pct.coerceIn(0, 100)) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (item.cwd.isNotBlank()) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = item.cwd,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Spacer(Modifier.weight(1f))
                }

                FilledTonalButton(
                    onClick = onInspect,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.height(32.dp),
                ) {
                    Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("实时输出", fontSize = 12.sp)
                }

                if (item.status != "exited") {
                    IconButton(onClick = onInterrupt, modifier = Modifier.size(32.dp)) {
                        Icon(
                            Icons.Rounded.StopCircle,
                            contentDescription = "Interrupt",
                            tint = SemanticColors.Amber,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                IconButton(onClick = onKill, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = "Close",
                        tint = cs.error,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HerdrLiveInspectorSheet(
    session: ActiveSession,
    item: HerdrItemDto,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onOpenRawTerminal: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var outputText by remember { mutableStateOf("正在捕捉实时输出…") }
    var livePolling by remember { mutableStateOf(true) }
    var promptInput by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var copied by remember { mutableStateOf(false) }

    val scrollState = rememberScrollState()
    val termTheme = remember(preferences.terminalThemeId) {
        TerminalThemes.byId(preferences.terminalThemeId)
    }
    val monoFont = remember(preferences.terminalFontFamily, preferences.customFontPath) {
        when (preferences.terminalFontFamily) {
            TerminalFontFamily.JETBRAINS_MONO -> runCatching {
                FontFamily(Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf"))
            }.getOrElse { FontFamily.Monospace }
            TerminalFontFamily.CUSTOM -> preferences.customFontPath
                ?.takeIf { File(it).isFile }
                ?.let { runCatching { FontFamily(Typeface.createFromFile(it)) }.getOrNull() }
                ?: FontFamily.Monospace
            TerminalFontFamily.SYSTEM_MONO -> FontFamily.Monospace
        }
    }

    suspend fun fetchOnce() {
        sessionManager.readHerdrOutput(session.sessionId, item.id, 280)
            .onSuccess { res ->
                outputText = res.plainText.ifBlank { "(当前暂无输出内容)" }
            }
            .onFailure { err ->
                outputText = "捕捉失败：${err.message}"
            }
    }

    LaunchedEffect(item.id, livePolling) {
        fetchOnce()
        while (isActive && livePolling) {
            delay(1_500)
            fetchOnce()
        }
    }

    LaunchedEffect(outputText) {
        if (livePolling) {
            scrollState.scrollTo(scrollState.maxValue)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.88f)
                .imePadding()
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // Inspector Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title.ifBlank { item.id },
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${item.id} · ${item.cwd.ifBlank { item.command }}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(onClick = { livePolling = !livePolling }) {
                    Icon(
                        imageVector = if (livePolling) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (livePolling) "Pause live capture" else "Resume live capture",
                        tint = if (livePolling) SemanticColors.Emerald else cs.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(outputText))
                        copied = true
                    },
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = "Copy output",
                        tint = if (copied) SemanticColors.Emerald else cs.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onOpenRawTerminal) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = "Open raw terminal",
                        tint = cs.onSurfaceVariant,
                    )
                }
            }

            // Native Selectable Live Output Viewport
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color(termTheme.background),
                border = BorderStroke(1.dp, cs.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(scrollState)
                        .padding(12.dp),
                ) {
                    SelectionContainer {
                        Text(
                            text = outputText,
                            fontFamily = monoFont,
                            fontSize = (preferences.terminalFontSizeSp - 1f).coerceIn(10f, 18f).sp,
                            lineHeight = ((preferences.terminalFontSizeSp - 1f).coerceIn(10f, 18f) * preferences.terminalLineHeight).sp,
                            color = Color(termTheme.foreground),
                        )
                    }
                }
            }

            // Quick Native Control Keys (approve / reject / interrupt without opening terminal!)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(
                    "Enter" to listOf("Enter"),
                    "同意 (y)" to listOf("y", "Enter"),
                    "拒绝 (n)" to listOf("n", "Enter"),
                    "Ctrl+C" to listOf("C-c"),
                    "Esc" to listOf("Escape"),
                    "Tab" to listOf("Tab"),
                ).forEach { (label, keys) ->
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = cs.surfaceContainerHigh,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.clickable {
                            scope.launch {
                                sessionManager.sendHerdrKeys(session.sessionId, item.id, keys)
                                delay(250)
                                fetchOnce()
                            }
                        },
                    ) {
                        Text(
                            text = label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = cs.onSurface,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            // Native Prompt / Command Sender
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = promptInput,
                    onValueChange = { promptInput = it },
                    placeholder = { Text("发送指令或回复给 ${item.title.ifBlank { item.id }}…") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = {
                        val text = promptInput
                        if (text.isNotBlank() && !sending) {
                            promptInput = ""
                            scope.launch {
                                sending = true
                                sessionManager.sendHerdrInput(session.sessionId, item.id, text, true)
                                delay(300)
                                fetchOnce()
                                sending = false
                            }
                        }
                    }),
                    modifier = Modifier.weight(1f),
                )
                FilledTonalIconButton(
                    enabled = !sending && promptInput.isNotBlank(),
                    onClick = {
                        val text = promptInput
                        promptInput = ""
                        scope.launch {
                            sending = true
                            sessionManager.sendHerdrInput(session.sessionId, item.id, text, true)
                            delay(300)
                            fetchOnce()
                            sending = false
                        }
                    },
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send")
                }
            }
        }
    }
}

@Composable
private fun CreateHerdrTaskDialog(
    onDismiss: () -> Unit,
    onCreate: (name: String, command: String, cwd: String) -> Unit,
) {
    var name by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var cwd by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("新建 Herdr 任务 / Agent") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("claude", "codex", "opencode", "bash", "htop").forEach { preset ->
                        FilterChip(
                            selected = command == preset,
                            onClick = {
                                command = preset
                                if (name.isBlank()) name = preset
                            },
                            label = { Text(preset) },
                        )
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("名称（可选）") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = command,
                    onValueChange = { command = it },
                    label = { Text("运行命令（留空则启动默认 Shell）") },
                    placeholder = { Text("例如：claude / codex / npm run dev") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = cwd,
                    onValueChange = { cwd = it },
                    label = { Text("工作目录（可选）") },
                    placeholder = { Text("例如：~/projects/app") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Button(onClick = { onCreate(name, command, cwd) }) {
                Text("启动")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

@Composable
private fun EmptyHerdrNoHostCard(onOpenHosts: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = cs.surfaceContainerLow,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(cs.tertiaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Layers,
                        contentDescription = null,
                        tint = cs.onTertiaryContainer,
                        modifier = Modifier.size(28.dp),
                    )
                }
                Text("尚未连接任何主机", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                Text(
                    "连接 SSH 主机后，TermKite 会直接通过 Herdr Core / Legacy 协议捕捉所有 Agent 与工作区数据，直接在原生卡片里查看输出与交互，无需进入终端。",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                Button(onClick = onOpenHosts, shape = RoundedCornerShape(12.dp)) {
                    Text("前往连接主机")
                }
            }
        }
    }
}

@Composable
private fun HerdrNotInstalledCard(
    session: ActiveSession,
    onInstall: () -> Unit,
    onRetry: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = cs.surfaceContainer,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "${session.label.removeSuffix(" · Herdr")} 未检测到 Herdr",
                    style = MaterialTheme.typography.titleMedium,
                    color = cs.onSurface,
                )
                Text(
                    text = "已自动扫描默认 PATH、~/.local/bin、~/.cargo/bin、~/.herdr/bin、Homebrew 与 Nix 路径，未发现 hc 或 herdr。",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = onInstall,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("安装 Herdr Core")
                    }
                    OutlinedButton(onClick = onRetry, shape = RoundedCornerShape(12.dp)) {
                        Text("重新探测")
                    }
                }
            }
        }
    }
}
