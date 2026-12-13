package io.github.zhengziyi0117.termkite.ui.screens

import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SftpSort(val label: String) {
    NAME("名称"),
    MODIFIED("时间"),
    SIZE("大小"),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SftpScreen(
    sessions: List<ActiveSession>,
    selectedSessionId: Long?,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onSelectHostSession: (Long) -> Unit,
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

    var currentPath by remember(currentSession?.sessionId) { mutableStateOf("~") }
    var entries by remember(currentSession?.sessionId) { mutableStateOf<List<SftpEntryDto>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var toastMsg by remember { mutableStateOf<String?>(null) }

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf(SftpSort.NAME) }
    var showHidden by remember { mutableStateOf(false) }

    var previewEntry by remember { mutableStateOf<SftpEntryDto?>(null) }
    var pendingDownloadEntry by remember { mutableStateOf<SftpEntryDto?>(null) }
    var showMkdirDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<SftpEntryDto?>(null) }
    var deleteTarget by remember { mutableStateOf<SftpEntryDto?>(null) }

    fun loadDirectory(path: String) {
        val sid = currentSession?.sessionId ?: return
        scope.launch {
            loading = true
            errorMsg = null
            sessionManager.sftpListDir(sid, path)
                .onSuccess { listing ->
                    currentPath = listing.path
                    entries = listing.entries
                }
                .onFailure { err ->
                    errorMsg = err.message ?: "无法读取目录"
                }
            loading = false
        }
    }

    LaunchedEffect(currentSession?.sessionId) {
        if (currentSession != null) {
            loadDirectory("~")
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val sid = currentSession?.sessionId ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch {
                loading = true
                toastMsg = "正在上传文件…"
                sessionManager.sftpUploadFromUri(sid, uri, currentPath)
                    .onSuccess { (name, bytes) ->
                        toastMsg = "已上传 $name (${formatFileSize(bytes)})"
                        loadDirectory(currentPath)
                    }
                    .onFailure { err ->
                        toastMsg = "上传失败：${err.message}"
                        loading = false
                    }
            }
        }
    }

    val downloadSaver = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*"),
    ) { destUri ->
        val sid = currentSession?.sessionId ?: return@rememberLauncherForActivityResult
        val entry = pendingDownloadEntry
        pendingDownloadEntry = null
        if (destUri != null && entry != null) {
            scope.launch {
                toastMsg = "正在下载 ${entry.name}…"
                sessionManager.sftpDownloadToUri(sid, entry.path, destUri)
                    .onSuccess { bytes ->
                        toastMsg = "已下载 ${entry.name} (${formatFileSize(bytes)})"
                    }
                    .onFailure { err ->
                        toastMsg = "下载失败：${err.message}"
                    }
            }
        }
    }

    val visibleEntries = remember(entries, searchQuery, sortBy, showHidden) {
        val q = searchQuery.trim().lowercase()
        val filtered = entries.filter { e ->
            (showHidden || !e.name.startsWith(".")) &&
                (q.isEmpty() || e.name.lowercase().contains(q))
        }
        val comparator = when (sortBy) {
            SftpSort.NAME -> compareByDescending<SftpEntryDto> { it.isDir }
                .thenBy { it.name.lowercase() }
            SftpSort.MODIFIED -> compareByDescending<SftpEntryDto> { it.isDir }
                .thenByDescending { it.modifiedSec }
            SftpSort.SIZE -> compareByDescending<SftpEntryDto> { it.isDir }
                .thenByDescending { it.size }
        }
        filtered.sortedWith(comparator)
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
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(cs.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = cs.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text("SFTP 文件", style = MaterialTheme.typography.titleLarge, color = cs.onBackground)
                Text(
                    text = currentSession?.label?.removeSuffix(" · Herdr") ?: "安全文件浏览、编辑与传输",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (currentSession != null) {
                IconButton(onClick = {
                    searchOpen = !searchOpen
                    if (!searchOpen) searchQuery = ""
                }) {
                    Icon(
                        if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                        contentDescription = "Search",
                        tint = cs.onSurfaceVariant,
                    )
                }
                IconButton(onClick = { showMkdirDialog = true }) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New Folder", tint = cs.onSurfaceVariant)
                }
                FilledTonalIconButton(onClick = { uploadPicker.launch(arrayOf("*/*")) }) {
                    Icon(Icons.Rounded.UploadFile, contentDescription = "Upload")
                }
            }
        }

        if (liveByHost.isEmpty() || currentSession == null) {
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
                                .background(cs.primaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Rounded.FolderOpen,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(28.dp),
                            )
                        }
                        Text("尚未连接任何主机", style = MaterialTheme.typography.titleLarge, color = cs.onSurface)
                        Text(
                            "连接 SSH 后直接复用加密通道启用原生 SFTP，支持目录浏览、代码/日志查看编辑、以及手机与服务器间双向传输。",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(4.dp))
                        Button(onClick = onOpenHosts, shape = RoundedCornerShape(12.dp)) {
                            Text("前往主机列表")
                        }
                    }
                }
            }
            return
        }

        // Host switcher pills
        if (liveByHost.size > 1) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 6.dp),
            ) {
                items(liveByHost, key = { it.sessionId }) { s ->
                    FilterChip(
                        selected = s.sessionId == currentSession.sessionId,
                        onClick = { onSelectHostSession(s.sessionId) },
                        label = { Text(s.label.removeSuffix(" · Herdr")) },
                    )
                }
            }
        }

        AnimatedVisibility(visible = searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("过滤当前目录文件…") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        // Interactive Breadcrumb Bar
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = cs.surfaceContainer,
            border = BorderStroke(1.dp, cs.outlineVariant),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { loadDirectory("~") }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Home, contentDescription = "Home", tint = cs.primary, modifier = Modifier.size(18.dp))
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val segments = currentPath.split('/').filter { it.isNotEmpty() }
                    BreadcrumbChip(text = "/") { loadDirectory("/") }
                    var acc = ""
                    segments.forEach { seg ->
                        acc = "$acc/$seg"
                        val targetPath = acc
                        Icon(
                            Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(15.dp),
                        )
                        BreadcrumbChip(text = seg) { loadDirectory(targetPath) }
                    }
                }
                IconButton(onClick = { loadDirectory(currentPath) }, modifier = Modifier.size(32.dp)) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // Filter & Sort Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SftpSort.entries.forEach { mode ->
                FilterChip(
                    selected = sortBy == mode,
                    onClick = { sortBy = mode },
                    label = { Text(mode.label, fontSize = 12.sp) },
                )
            }
            FilterChip(
                selected = showHidden,
                onClick = { showHidden = !showHidden },
                label = { Text(if (showHidden) "隐藏文件：开" else "隐藏文件：关", fontSize = 12.sp) },
            )
        }

        AnimatedVisibility(visible = toastMsg != null || errorMsg != null) {
            val isError = errorMsg != null
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isError) cs.errorContainer else cs.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = errorMsg ?: toastMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) cs.onErrorContainer else cs.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            errorMsg = null
                            toastMsg = null
                        },
                        modifier = Modifier.size(24.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Dismiss",
                            tint = if (isError) cs.onErrorContainer else cs.onSecondaryContainer,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        // File List
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (currentPath != "/" && currentPath != "~") {
                item(key = "parent_dir") {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val parent = currentPath.substringBeforeLast('/').ifEmpty { "/" }
                                loadDirectory(parent)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Icon(Icons.Rounded.Folder, contentDescription = null, tint = SemanticColors.Amber, modifier = Modifier.size(20.dp))
                            Text("..", fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                            Text("返回上一级目录", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                        }
                    }
                }
            }

            if (visibleEntries.isEmpty() && !loading) {
                item(key = "empty_dir") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerLow,
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = if (searchQuery.isNotBlank()) "当前目录没有匹配的文件" else "此目录为空",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
            } else {
                items(visibleEntries, key = { it.path }) { entry ->
                    SftpEntryRow(
                        entry = entry,
                        isDark = isDark,
                        onOpen = {
                            if (entry.isDir) loadDirectory(entry.path)
                            else previewEntry = entry
                        },
                        onDownload = {
                            pendingDownloadEntry = entry
                            downloadSaver.launch(entry.name)
                        },
                        onRename = { renameTarget = entry },
                        onDelete = { deleteTarget = entry },
                    )
                }
            }

            item { Spacer(Modifier.height(16.dp)) }
        }

        // File Viewer & Inline Editor Sheet
        previewEntry?.let { entry ->
            SftpFileViewerSheet(
                sessionId = currentSession.sessionId,
                entry = entry,
                preferences = preferences,
                sessionManager = sessionManager,
                onDismiss = { previewEntry = null },
                onDownload = {
                    pendingDownloadEntry = entry
                    downloadSaver.launch(entry.name)
                },
                onSaved = {
                    toastMsg = "已保存 ${entry.name}"
                    loadDirectory(currentPath)
                },
            )
        }

        if (showMkdirDialog) {
            var folderName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showMkdirDialog = false },
                title = { Text("新建文件夹") },
                text = {
                    OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it },
                        label = { Text("文件夹名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    Button(
                        enabled = folderName.isNotBlank(),
                        onClick = {
                            val name = folderName.trim()
                            val newPath = if (currentPath == "/") "/$name" else "${currentPath.trimEnd('/')}/$name"
                            showMkdirDialog = false
                            scope.launch {
                                sessionManager.sftpMkdir(currentSession.sessionId, newPath)
                                    .onSuccess {
                                        toastMsg = "已创建 $name"
                                        loadDirectory(currentPath)
                                    }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                    ) { Text("创建") }
                },
                dismissButton = { TextButton(onClick = { showMkdirDialog = false }) { Text("取消") } },
            )
        }

        renameTarget?.let { target ->
            var nextName by remember(target.path) { mutableStateOf(target.name) }
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                title = { Text("重命名") },
                text = {
                    OutlinedTextField(
                        value = nextName,
                        onValueChange = { nextName = it },
                        label = { Text("新名称") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                },
                confirmButton = {
                    Button(
                        enabled = nextName.isNotBlank() && nextName.trim() != target.name,
                        onClick = {
                            val parent = target.path.substringBeforeLast('/').ifEmpty { "/" }
                            val newPath = if (parent == "/") "/${nextName.trim()}" else "$parent/${nextName.trim()}"
                            renameTarget = null
                            scope.launch {
                                sessionManager.sftpRename(currentSession.sessionId, target.path, newPath)
                                    .onSuccess {
                                        toastMsg = "已重命名为 ${nextName.trim()}"
                                        loadDirectory(currentPath)
                                    }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                    ) { Text("确定") }
                },
                dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("取消") } },
            )
        }

        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text("确认删除") },
                text = {
                    Text(
                        if (target.isDir) "将删除空目录 ${target.name}（若目录非空会拒绝删除）。"
                        else "确定要永久删除远端文件 ${target.name} 吗？",
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            deleteTarget = null
                            scope.launch {
                                sessionManager.sftpDelete(currentSession.sessionId, target.path, target.isDir)
                                    .onSuccess {
                                        toastMsg = "已删除 ${target.name}"
                                        loadDirectory(currentPath)
                                    }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                    ) { Text("删除") }
                },
                dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
            )
        }
    }
}

@Composable
private fun BreadcrumbChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

@Composable
private fun SftpEntryRow(
    entry: SftpEntryDto,
    isDark: Boolean,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val (icon, tint, bg) = fileIconStyle(entry, isDark)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainer,
        border = BorderStroke(1.dp, cs.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpen),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, top = 10.dp, bottom = 10.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.name + if (entry.isSymlink) " →" else "",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!entry.isDir) {
                        Text(
                            text = formatFileSize(entry.size),
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (entry.permissions.isNotBlank()) {
                        Text(
                            text = entry.permissions,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.5.sp,
                            color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                        )
                    }
                    if (entry.modifiedSec > 0L) {
                        Text(
                            text = formatEpoch(entry.modifiedSec),
                            fontSize = 11.sp,
                            color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                        )
                    }
                }
            }

            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "More", tint = cs.onSurfaceVariant)
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (!entry.isDir) {
                        DropdownMenuItem(
                            text = { Text("下载到手机") },
                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onDownload()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("重命名") },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onRename()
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SftpFileViewerSheet(
    sessionId: Long,
    entry: SftpEntryDto,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onSaved: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var loading by remember { mutableStateOf(true) }
    var fileContent by remember { mutableStateOf<SftpFileContentDto?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var editMode by remember { mutableStateOf(false) }
    var draftText by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }

    val termTheme = remember(preferences.terminalThemeId) { TerminalThemes.byId(preferences.terminalThemeId) }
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

    LaunchedEffect(entry.path) {
        loading = true
        sessionManager.sftpReadText(sessionId, entry.path)
            .onSuccess { res ->
                fileContent = res
                draftText = res.content
            }
            .onFailure { err ->
                error = err.message ?: "读取文件失败"
            }
        loading = false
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${entry.path} · ${formatFileSize(entry.size)}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val content = fileContent
                if (content != null && !content.isBinary && !content.truncated) {
                    if (editMode) {
                        FilledTonalIconButton(
                            enabled = !saving,
                            onClick = {
                                scope.launch {
                                    saving = true
                                    sessionManager.sftpWriteText(sessionId, entry.path, draftText)
                                        .onSuccess {
                                            fileContent = content.copy(content = draftText)
                                            editMode = false
                                            onSaved()
                                        }
                                        .onFailure { err -> error = err.message }
                                    saving = false
                                }
                            },
                        ) {
                            Icon(Icons.Rounded.Save, contentDescription = "Save")
                        }
                    } else {
                        IconButton(onClick = { editMode = true }) {
                            Icon(Icons.Rounded.Edit, contentDescription = "Edit")
                        }
                    }
                }
                if (content != null && !content.isBinary) {
                    IconButton(onClick = { clipboard.setText(AnnotatedString(content.content)) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy")
                    }
                }
                IconButton(onClick = onDownload) {
                    Icon(Icons.Rounded.Download, contentDescription = "Download")
                }
            }

            HorizontalDivider(color = cs.outlineVariant)

            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                error != null -> {
                    Text(error.orEmpty(), color = cs.error, style = MaterialTheme.typography.bodyMedium)
                }
                fileContent?.isBinary == true -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("二进制文件不支持文本预览", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "大小：${formatFileSize(entry.size)} · 权限：${entry.permissions}",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                        Button(onClick = onDownload, shape = RoundedCornerShape(12.dp)) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("下载到手机本地")
                        }
                    }
                }
                editMode -> {
                    OutlinedTextField(
                        value = draftText,
                        onValueChange = { draftText = it },
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            fontFamily = monoFont,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp,
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 14.dp),
                    )
                }
                else -> {
                    if (fileContent?.truncated == true) {
                        Text(
                            "文件较大，已预览前 512 KB（如需完整内容请点击右上角下载）",
                            style = MaterialTheme.typography.bodySmall,
                            color = SemanticColors.Amber,
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(termTheme.background),
                        border = BorderStroke(1.dp, cs.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .horizontalScroll(rememberScrollState())
                                .padding(12.dp),
                        ) {
                            SelectionContainer {
                                Text(
                                    text = fileContent?.content.orEmpty(),
                                    fontFamily = monoFont,
                                    fontSize = 12.sp,
                                    lineHeight = 17.5.sp,
                                    color = Color(termTheme.foreground),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun fileIconStyle(entry: SftpEntryDto, isDark: Boolean): Triple<ImageVector, Color, Color> {
    if (entry.isDir) {
        return Triple(
            Icons.Rounded.Folder,
            SemanticColors.Amber,
            if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg,
        )
    }
    val ext = entry.name.substringAfterLast('.', "").lowercase()
    return when (ext) {
        "kt", "rs", "ts", "tsx", "js", "py", "go", "java", "c", "cpp", "h", "sh", "zsh", "bash" -> Triple(
            Icons.Rounded.Code,
            SemanticColors.Indigo,
            if (isDark) SemanticColors.IndigoDarkBg else SemanticColors.IndigoLightBg,
        )
        "json", "yaml", "yml", "toml", "xml", "ini", "env", "conf", "cfg" -> Triple(
            Icons.Rounded.DataObject,
            SemanticColors.Violet,
            if (isDark) SemanticColors.VioletDarkBg else SemanticColors.VioletLightBg,
        )
        "md", "txt", "log", "csv" -> Triple(
            Icons.Rounded.Description,
            SemanticColors.Emerald,
            if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg,
        )
        "png", "jpg", "jpeg", "webp", "gif", "svg" -> Triple(
            Icons.Rounded.Image,
            SemanticColors.Coral,
            if (isDark) SemanticColors.CoralDarkBg else SemanticColors.CoralLightBg,
        )
        "zip", "tar", "gz", "xz", "bz2", "7z", "apk" -> Triple(
            Icons.Rounded.Archive,
            SemanticColors.Amber,
            if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg,
        )
        else -> Triple(
            Icons.AutoMirrored.Rounded.InsertDriveFile,
            Color(0xFF8C96B0),
            if (isDark) Color(0xFF1F2434) else Color(0xFFECEFF6),
        )
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
    return String.format(Locale.US, "%.2f GB", mb / 1024.0)
}

private fun formatEpoch(epochSec: Long): String {
    val fmt = SimpleDateFormat("MM-dd HH:mm", Locale.getDefault())
    return fmt.format(Date(epochSec * 1000L))
}
