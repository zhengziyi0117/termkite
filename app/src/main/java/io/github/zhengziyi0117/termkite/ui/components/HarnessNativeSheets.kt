package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.HarnessInfoKind
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.GitDiffSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.HarnessQueryResultDto
import io.github.zhengziyi0117.termkite.nativecore.HistorySessionDto
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GitDiffSheet(
    sessionId: Long,
    cwd: String,
    codeFont: FontFamily,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var snapshot by remember { mutableStateOf<GitDiffSnapshotDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var selectedFileIndex by remember { mutableIntStateOf(0) }

    fun load() {
        scope.launch {
            loading = true
            errorMsg = null
            sessionManager.fetchHerdrGitDiff(sessionId, cwd)
                .onSuccess { snap ->
                    snapshot = snap
                    selectedFileIndex = selectedFileIndex.coerceIn(0, (snap.files.size - 1).coerceAtLeast(0))
                }
                .onFailure { err ->
                    errorMsg = err.message ?: "读取 Git Diff 失败"
                }
            loading = false
        }
    }

    LaunchedEffect(sessionId, cwd) { load() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(cs.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Code, contentDescription = null, tint = cs.onPrimaryContainer, modifier = Modifier.size(20.dp))
                }
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("工作区改动", style = MaterialTheme.typography.titleMedium)
                        val branch = snapshot?.branch.orEmpty()
                        if (branch.isNotBlank()) {
                            Surface(
                                shape = CircleShape,
                                color = cs.secondaryContainer,
                            ) {
                                Text(
                                    text = branch,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.sp,
                                    color = cs.onSecondaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = snapshot?.summary?.ifBlank { null } ?: cwd.ifBlank { "~" },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    enabled = !loading,
                    onClick = { load() },
                )
            }

            when {
                loading && snapshot == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                errorMsg != null -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                snapshot?.isRepo == false -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "当前目录不是 Git 仓库",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                snapshot?.files.isNullOrEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Icon(
                            Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = SemanticColors.Emerald,
                            modifier = Modifier.size(40.dp),
                        )
                        Spacer(Modifier.height(10.dp))
                        Text("工作区干净，无未提交改动", style = MaterialTheme.typography.titleSmall)
                    }
                }

                else -> {
                    val files = snapshot?.files.orEmpty()
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(vertical = 2.dp),
                    ) {
                        itemsIndexed(files, key = { idx, f -> "${f.path}_$idx" }) { idx, file ->
                            val selected = idx == selectedFileIndex
                            val shortName = file.path.substringAfterLast('/')
                            val statusColor = when (file.status) {
                                "A", "??" -> SemanticColors.Emerald
                                "D" -> SemanticColors.Coral
                                else -> SemanticColors.Amber
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = if (selected) cs.primaryContainer else cs.surfaceContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(14.dp))
                                    .clickable { selectedFileIndex = idx },
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = file.status,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 11.sp,
                                        color = statusColor,
                                    )
                                    Text(
                                        text = shortName,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                        maxLines = 1,
                                    )
                                    if (file.additions > 0 || file.deletions > 0) {
                                        Text(
                                            text = "+${file.additions}/-${file.deletions}",
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.5.sp,
                                            color = if (selected) cs.onPrimaryContainer.copy(alpha = 0.75f) else cs.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val active = files.getOrNull(selectedFileIndex)
                    if (active != null) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (active.diff.isNotBlank()) {
                                DiffCodeCard(
                                    code = active.diff,
                                    codeFontFamily = codeFont,
                                    isDark = isDark,
                                    headerLabel = "${active.status} · ${active.path}",
                                )
                            } else {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = cs.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = if (active.status == "??") {
                                            "未跟踪新文件：${active.path}\n（尚未 git add，无 HEAD diff）"
                                        } else {
                                            "二进制文件或无文本差异：${active.path}"
                                        },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        color = cs.onSurfaceVariant,
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResumeHistorySheet(
    sessionId: Long,
    agentName: String,
    currentCwd: String,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onResumeSession: (HistorySessionDto) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var sessions by remember { mutableStateOf<List<HistorySessionDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var query by remember { mutableStateOf("") }
    var onlyCurrentCwd by remember { mutableStateOf(false) }

    fun load() {
        scope.launch {
            loading = true
            errorMsg = null
            sessionManager.listHerdrHistorySessions(sessionId, agentName, currentCwd)
                .onSuccess { sessions = it }
                .onFailure { errorMsg = it.message ?: "读取历史会话失败" }
            loading = false
        }
    }

    LaunchedEffect(sessionId, agentName) { load() }

    val normCurrent = remember(currentCwd) { currentCwd.trimEnd('/') }
    val filtered = remember(sessions, query, onlyCurrentCwd, normCurrent) {
        val q = query.trim().lowercase()
        sessions.filter { item ->
            val cwdMatch = !onlyCurrentCwd || normCurrent.isBlank() || item.cwd.trimEnd('/') == normCurrent
            val textMatch = q.isEmpty() ||
                item.title.lowercase().contains(q) ||
                item.cwd.lowercase().contains(q) ||
                item.id.lowercase().contains(q)
            cwdMatch && textMatch
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 38.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text("恢复历史会话", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "点击将在新标签页继续对话",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    enabled = !loading,
                    onClick = { load() },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("搜索标题或目录…") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                )
                if (normCurrent.isNotBlank()) {
                    FilterChip(
                        selected = onlyCurrentCwd,
                        onClick = { onlyCurrentCwd = !onlyCurrentCwd },
                        label = { Text("当前目录", maxLines = 1) },
                    )
                }
            }

            when {
                loading && sessions.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                errorMsg != null -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                filtered.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = if (onlyCurrentCwd) "当前目录下暂无历史会话" else "未发现可恢复的历史会话",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                        )
                    }
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                    ) {
                        itemsIndexed(filtered, key = { _, item -> item.id }) { idx, item ->
                            ExpressiveGroupedRow(
                                shape = groupedItemShape(idx, filtered.size),
                                onClick = {
                                    onDismiss()
                                    onResumeSession(item)
                                },
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(3.dp),
                                    ) {
                                        Text(
                                            text = item.title.ifBlank { item.id },
                                            style = MaterialTheme.typography.titleSmall,
                                            color = cs.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            if (item.updatedAt.isNotBlank()) {
                                                Text(
                                                    text = item.updatedAt.removePrefix("20").take(14),
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    color = cs.onSurfaceVariant,
                                                )
                                            }
                                            if (item.stepCount > 0) {
                                                Text(
                                                    text = "${item.stepCount} 步",
                                                    fontSize = 11.sp,
                                                    color = cs.primary,
                                                )
                                            }
                                            if (item.cwd.isNotBlank()) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                                    modifier = Modifier.weight(1f, fill = false),
                                                ) {
                                                    Icon(
                                                        Icons.Rounded.Folder,
                                                        contentDescription = null,
                                                        tint = cs.onSurfaceVariant,
                                                        modifier = Modifier.size(12.dp),
                                                    )
                                                    Text(
                                                        text = item.cwd.substringAfterLast('/').ifBlank { item.cwd },
                                                        fontFamily = FontFamily.Monospace,
                                                        fontSize = 11.sp,
                                                        color = cs.onSurfaceVariant,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                    Icon(
                                        Icons.Rounded.PlayArrow,
                                        contentDescription = "恢复",
                                        tint = cs.primary,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HarnessInfoSheet(
    sessionId: Long,
    agentName: String,
    kind: HarnessInfoKind,
    cwd: String,
    codeFont: FontFamily,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var result by remember { mutableStateOf<HarnessQueryResultDto?>(null) }
    var loading by remember { mutableStateOf(true) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    fun load() {
        scope.launch {
            loading = true
            errorMsg = null
            sessionManager.runHerdrHarnessQuery(sessionId, agentName, kind.queryKey, cwd)
                .onSuccess { result = it }
                .onFailure { errorMsg = it.message ?: "查询失败" }
            loading = false
        }
    }

    LaunchedEffect(sessionId, agentName, kind) { load() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 38.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(result?.title?.ifBlank { null } ?: kind.label, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = result?.subtitle?.ifBlank { null } ?: "/${kind.queryKey}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.5.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (!result?.content.isNullOrBlank()) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = "复制",
                        onClick = { clipboard.setText(AnnotatedString(result?.content.orEmpty())) },
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = "刷新",
                    enabled = !loading,
                    onClick = { load() },
                )
            }

            when {
                loading && result == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator()
                    }
                }

                errorMsg != null -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = errorMsg.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }

                else -> {
                    val res = result ?: return@Column
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                    ) {
                        if (res.isCode) {
                            RichCodeBlockCard(
                                language = res.language,
                                code = res.content,
                                codeFontFamily = codeFont,
                                isDark = isDark,
                                headerLabel = res.subtitle.ifBlank { res.language },
                            )
                        } else {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = cs.surfaceContainerLow,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                SelectionContainer {
                                    Text(
                                        text = res.content,
                                        fontFamily = codeFont,
                                        fontSize = 12.5.sp,
                                        lineHeight = 19.sp,
                                        color = cs.onSurface,
                                        modifier = Modifier.padding(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EffortPickerSheet(
    agentName: String,
    activeEffort: String = "",
    onDismiss: () -> Unit,
    onSelectEffort: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val levels = remember {
        listOf(
            Triple("low", "Low · 极速响应", "简单问答与快速编辑"),
            Triple("medium", "Medium · 均衡模式", "日常开发推荐档位"),
            Triple("high", "High · 深度推理", "复杂排错与架构实现"),
            Triple("xhigh", "XHigh · 极限思考", "高难度疑难问题与大型重构"),
            Triple("max", "Max · 最大算力", "不限深度全力推理"),
        )
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 26.dp),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 36.dp,
                    isAgent = true,
                    status = "idle",
                )
                Column {
                    Text("推理强度 (/effort)", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = "静默切换，不产生多余对话气泡",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            levels.forEachIndexed { idx, (level, title, desc) ->
                val isSelected = activeEffort.equals(level, ignoreCase = true)
                val levelTint = when (level) {
                    "max", "xhigh" -> SemanticColors.Coral
                    "high" -> SemanticColors.Indigo
                    "medium" -> SemanticColors.Emerald
                    else -> cs.onSurfaceVariant
                }
                ExpressiveGroupedRow(
                    shape = groupedItemShape(idx, levels.size),
                    containerColor = if (isSelected) cs.primaryContainer else cs.surfaceContainer,
                    onClick = {
                        onDismiss()
                        onSelectEffort(level)
                    },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isSelected) cs.primary.copy(alpha = 0.16f) else levelTint.copy(alpha = 0.14f),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                tint = if (isSelected) cs.onPrimaryContainer else levelTint,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                title,
                                style = MaterialTheme.typography.titleSmall,
                                color = if (isSelected) cs.onPrimaryContainer else cs.onSurface,
                            )
                            Text(
                                desc,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isSelected) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant,
                            )
                        }
                        if (isSelected) {
                            Icon(
                                Icons.Rounded.Check,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
