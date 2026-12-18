package io.github.zhengziyi0117.termkite.ui.screens

import android.graphics.Bitmap
import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SubdirectoryArrowLeft
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.BatchAction
import io.github.zhengziyi0117.termkite.data.BatchOwner
import io.github.zhengziyi0117.termkite.data.BatchPlan
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.RemoteFileEditorController
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import io.github.zhengziyi0117.termkite.ui.components.ConnectionStateBanner
import io.github.zhengziyi0117.termkite.ui.components.ConnectionStatusPill
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveEmptyState
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ExpressivePullToRefreshBox
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTopBar
import io.github.zhengziyi0117.termkite.ui.components.MarkdownMessage
import io.github.zhengziyi0117.termkite.ui.components.ShimmerListSkeleton
import io.github.zhengziyi0117.termkite.ui.components.SoraCodeViewerEditor
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.rememberSoraEditorController
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.launch
import net.engawapg.lib.zoomable.rememberZoomState
import net.engawapg.lib.zoomable.zoomable
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SftpSort(val labelRes: Int) {
    NAME(R.string.workspace_sort_name),
    MODIFIED(R.string.workspace_sort_time),
    SIZE(R.string.workspace_sort_size),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SftpScreen(
    sessions: List<ActiveSession>,
    selectedSessionId: Long?,
    reconnectingHostIds: Set<String>,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onSelectHostSession: (Long) -> Unit,
    onReconnectSession: (ActiveSession) -> Unit,
    onOpenHosts: () -> Unit,
) {
    val resources = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val isDark = cs.background.luminance() < 0.5f
    val scope = rememberCoroutineScope()

    val sessionsByHost = remember(sessions) {
        sessions
            .sortedByDescending { it.connected }
            .distinctBy { it.hostId }
    }
    val currentSession = remember(sessionsByHost, sessions, selectedSessionId) {
        sessions.find { it.sessionId == selectedSessionId }
            ?: sessionsByHost.firstOrNull()
    }

    val owner = currentSession?.let { BatchOwner(it.hostId,it.sessionId) }
    var currentPath by remember(owner) { mutableStateOf("~") }
    var entries by remember(owner) { mutableStateOf<List<SftpEntryDto>>(emptyList()) }
    var loading by remember(owner) { mutableStateOf(false) }
    var errorMsg by remember(owner) { mutableStateOf<String?>(null) }
    var toastMsg by remember(owner) { mutableStateOf<String?>(null) }

    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var sortBy by remember { mutableStateOf(SftpSort.NAME) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var hostMenuOpen by remember { mutableStateOf(false) }
    var showHidden by remember { mutableStateOf(false) }

    var previewEntry by remember(owner) { mutableStateOf<SftpEntryDto?>(null) }
    var pendingDownloadEntry by remember(owner) { mutableStateOf<SftpEntryDto?>(null) }
    var showMkdirDialog by remember(owner) { mutableStateOf(false) }
    var renameTarget by remember(owner) { mutableStateOf<SftpEntryDto?>(null) }
    var deleteTarget by remember(owner) { mutableStateOf<SftpEntryDto?>(null) }

    var selected by remember(owner,currentPath){mutableStateOf(emptyMap<String,SftpEntryDto>())}
    var confirmation by remember(owner,currentPath){mutableStateOf<BatchPlan?>(null)}
    var treePlan by remember(owner){mutableStateOf<BatchPlan?>(null)}
    val controller=sessionManager.sftpBatches
    val batches by controller.state.collectAsStateWithLifecycle()
    val report=batches[owner]
    val pendingBusy=batches.values.any { it.running }
    val destinationPicker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()){uri->
        val plan=treePlan;treePlan=null
        if(uri!=null && plan!=null && plan.owner==owner){
            if(controller.start(plan,uri)){selected=emptyMap()}else{toastMsg=resources.getString(R.string.batch_busy)}
        }
    }
    fun toggle(entry:SftpEntryDto){
        if(selected.containsKey(entry.path)){selected=selected-entry.path;return}
        if(selected.size>=BatchPlan.MAX_ITEMS){toastMsg=resources.getString(R.string.batch_limit,BatchPlan.MAX_ITEMS);return}
        selected=selected+(entry.path to entry)
    }
    fun review(action:BatchAction){
        val source=owner ?: return
        val plan=BatchPlan.create(source,currentPath,action,selected.values.toList())
        if(plan==null){toastMsg=resources.getString(R.string.batch_invalid);return}
        confirmation=plan
    }
    var listingGeneration by remember(owner){mutableStateOf(0L)}
    fun loadDirectory(path: String) {
        val sess = currentSession ?: return
        if (!sess.connected) return
        val sid = sess.sessionId
        val generation=++listingGeneration
        scope.launch {
            loading = true
            errorMsg = null
            sessionManager.sftpListDir(sid, path)
                .onSuccess { listing ->
                    if(generation!=listingGeneration)return@onSuccess
                    currentPath = listing.path
                    entries = listing.entries
                }
                .onFailure { err ->
                    if(generation==listingGeneration)errorMsg = err.message ?: resources.getString(R.string.workspace_read_dir_failed)
                }
            if(generation==listingGeneration)loading = false
        }
    }

    LaunchedEffect(report?.plan,report?.running){
        if(report?.running==false && report.plan.action==BatchAction.DELETE && report.plan.folder==currentPath)loadDirectory(currentPath)
    }
    LaunchedEffect(currentSession?.sessionId, currentSession?.connected) {
        val sess = currentSession ?: return@LaunchedEffect
        if (sess.connected) {
            loadDirectory(currentPath.ifBlank { "~" })
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        val sid = currentSession?.sessionId ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch {
                loading = true
                toastMsg = resources.getString(R.string.workspace_uploading)
                sessionManager.sftpUploadFromUri(sid, uri, currentPath)
                    .onSuccess { (name, bytes) ->
                        toastMsg = resources.getString(R.string.workspace_uploaded, name, formatFileSize(bytes))
                        loadDirectory(currentPath)
                    }
                    .onFailure { err ->
                        toastMsg = resources.getString(R.string.workspace_upload_failed, err.message)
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
                toastMsg = resources.getString(R.string.workspace_downloading, entry.name)
                sessionManager.sftpDownloadToUri(sid, entry.path, destUri)
                    .onSuccess { bytes ->
                        toastMsg = resources.getString(R.string.workspace_downloaded, entry.name, formatFileSize(bytes))
                    }
                    .onFailure { err ->
                        toastMsg = resources.getString(R.string.workspace_download_failed, err.message)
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
        // Unified single-line 56dp M3E Top Bar (host switcher in title, all tools as icons)
        Box {
            ExpressiveTopBar(
                title = currentSession?.label ?: stringResource(R.string.workspace_files),
                leading = {
                    ExpressiveIconButton(
                        icon = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.workspace_back_hosts),
                        size = 36.dp,
                        onClick = onOpenHosts,
                    )
                },
                titleExtra = {
                    if (sessionsByHost.size > 1) {
                        Icon(
                            Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.workspace_switch_host),
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (currentSession != null) {
                        val isReconnecting = reconnectingHostIds.contains(currentSession.hostId)
                        ConnectionStatusPill(
                            connected = currentSession.connected,
                            reconnecting = isReconnecting,
                            hostLabel = stringResource(R.string.workspace_connected),
                            compact = true,
                            onClick = if (!currentSession.connected && !isReconnecting) {
                                { onReconnectSession(currentSession) }
                            } else null,
                        )
                    }
                },
                onTitleClick = if (sessionsByHost.size > 1) ({ hostMenuOpen = true }) else null,
                actions = {
                    if (currentSession != null) {
                        ExpressiveIconButton(
                            icon = if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.workspace_search),
                            onClick = {
                                searchOpen = !searchOpen
                                if (!searchOpen) searchQuery = ""
                            },
                        )
                        ExpressiveIconButton(
                            icon = if (showHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                            contentDescription = stringResource(R.string.workspace_hidden_files),
                            containerColor = if (showHidden) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (showHidden) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            onClick = { showHidden = !showHidden },
                        )
                        Box {
                            ExpressiveIconButton(
                                icon = Icons.AutoMirrored.Rounded.Sort,
                                contentDescription = stringResource(R.string.workspace_sort),
                                onClick = { sortMenuOpen = true },
                            )
                            DropdownMenu(
                                expanded = sortMenuOpen,
                                onDismissRequest = { sortMenuOpen = false },
                            ) {
                                SftpSort.entries.forEach { mode ->
                                    DropdownMenuItem(
                                        text = { Text(stringResource(mode.labelRes)) },
                                        trailingIcon = {
                                            if (sortBy == mode) {
                                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                            }
                                        },
                                        onClick = {
                                            sortBy = mode
                                            sortMenuOpen = false
                                        },
                                    )
                                }
                            }
                        }
                        ExpressiveIconButton(
                            icon = Icons.Rounded.CreateNewFolder,
                            contentDescription = stringResource(R.string.workspace_new_directory),
                            onClick = { showMkdirDialog = true },
                        )
                        ExpressiveIconButton(
                            icon = Icons.Rounded.UploadFile,
                            contentDescription = stringResource(R.string.workspace_upload),
                            containerColor = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer,
                            onClick = { uploadPicker.launch(arrayOf("*/*")) },
                        )
                    }
                },
            )

            DropdownMenu(
                expanded = hostMenuOpen,
                onDismissRequest = { hostMenuOpen = false },
            ) {
                sessionsByHost.forEach { s ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                when {
                                    reconnectingHostIds.contains(s.hostId) ->
                                        stringResource(R.string.workspace_reconnect_suffix, s.label)
                                    s.connected -> s.label
                                    else -> stringResource(R.string.workspace_disconnect_suffix, s.label)
                                },
                            )
                        },
                        trailingIcon = {
                            if (s.sessionId == currentSession?.sessionId) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                        },
                        onClick = {
                            hostMenuOpen = false
                            onSelectHostSession(s.sessionId)
                        },
                    )
                }
            }
        }

        if (currentSession != null) {
            ConnectionStateBanner(
                hostId = currentSession.hostId,
                hostLabel = currentSession.label,
                connected = currentSession.connected,
                reconnecting = reconnectingHostIds.contains(currentSession.hostId),
                errorMessage = currentSession.error,
                cachedHint = stringResource(R.string.workspace_directory_cached),
                onReconnect = { onReconnectSession(currentSession) },
            )
        }

        if (sessionsByHost.isEmpty() || currentSession == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.FolderOpen,
                    title = stringResource(R.string.workspace_no_connected_host),
                    actionLabel = stringResource(R.string.workspace_choose_host),
                    actionIcon = Icons.Rounded.Dns,
                    onAction = onOpenHosts,
                )
            }
            return
        }

        AnimatedVisibility(visible = searchOpen) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text(stringResource(R.string.workspace_filter_directory)) },
                singleLine = true,
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
            )
        }

        // Borderless slim pill breadcrumb bar (40dp)
        Surface(
            shape = CircleShape,
            color = cs.surfaceContainer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { loadDirectory("~") }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Home, contentDescription = stringResource(R.string.workspace_home_directory), tint = cs.primary, modifier = Modifier.size(17.dp))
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
                            modifier = Modifier.size(14.dp),
                        )
                        BreadcrumbChip(text = seg) { loadDirectory(targetPath) }
                    }
                }
                IconButton(onClick = { loadDirectory(currentPath) }, modifier = Modifier.size(32.dp)) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(15.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Refresh, contentDescription = stringResource(R.string.workspace_refresh), tint = cs.onSurfaceVariant, modifier = Modifier.size(17.dp))
                    }
                }
            }
        }

        AnimatedVisibility(visible = toastMsg != null || errorMsg != null) {
            val isError = errorMsg != null
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (isError) cs.errorContainer else cs.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = errorMsg ?: toastMsg.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isError) cs.onErrorContainer else cs.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    IconButton(
                        onClick = {
                            errorMsg = null
                            toastMsg = null
                        },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.workspace_close),
                            tint = if (isError) cs.onErrorContainer else cs.onSecondaryContainer,
                            modifier = Modifier.size(15.dp),
                        )
                    }
                }
            }
        }

        if(selected.isNotEmpty() && !pendingBusy){
            SftpSelectionActions(selected.size,selected.values.none{it.isDir||it.isSymlink},
                clear={selected=emptyMap()},download={review(BatchAction.DOWNLOAD)},delete={review(BatchAction.DELETE)})
        }
        if(report!=null && owner!=null)SftpBatchStatus(report,stop={controller.cancel(owner)},clear={controller.clear(owner)})
        confirmation?.let{plan-> SftpBatchConfirm(plan,listOfNotNull(currentSession?.label,currentSession?.address).distinct().joinToString(" · "),accept={
            confirmation=null
            if(owner==plan.owner && currentPath==plan.folder){
                if(plan.action==BatchAction.DOWNLOAD){treePlan=plan;destinationPicker.launch(null)}
                else if(controller.start(plan))selected=emptyMap() else toastMsg=resources.getString(R.string.batch_busy)
            }
        },dismiss={confirmation=null}) }
        val hasParent = currentPath != "/" && currentPath != "~"
        val totalRows = visibleEntries.size + if (hasParent) 1 else 0

        ExpressivePullToRefreshBox(
            isRefreshing = loading,
            onRefresh = { loadDirectory(currentPath) },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            if (loading && entries.isEmpty()) {
                ShimmerListSkeleton(rowCount = 8, showAvatar = true)
            } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = ExpressiveTokens.ScreenPadding,
                    vertical = 6.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
            ) {
            if (hasParent) {
                item(key = "parent_dir") {
                    ExpressiveGroupedRow(
                        shape = groupedItemShape(0, totalRows.coerceAtLeast(1)),
                        onClick = {
                            val parent = currentPath.substringBeforeLast('/').ifEmpty { "/" }
                            loadDirectory(parent)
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
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(cs.surfaceContainerHigh),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    Icons.Rounded.SubdirectoryArrowLeft,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(17.dp),
                                )
                            }
                            Text(
                                "..",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.SemiBold,
                                color = cs.onSurface,
                            )
                        }
                    }
                }
            }

            if (visibleEntries.isEmpty() && !loading) {
                item(key = "empty_dir") {
                    ExpressiveEmptyState(
                        icon = Icons.Rounded.FolderOpen,
                        title = if (searchQuery.isNotBlank()) stringResource(R.string.workspace_no_matching_files) else stringResource(R.string.workspace_empty_directory),
                    )
                }
            } else {
                itemsIndexed(visibleEntries, key = { _, e -> e.path }) { idx, entry ->
                    val groupIdx = idx + if (hasParent) 1 else 0
                    SftpEntryRow(
                        entry = entry,
                        isDark = isDark,
                        shape = groupedItemShape(groupIdx, totalRows),
                        selecting=selected.isNotEmpty() && !pendingBusy, selected=entry.path in selected, canSelect=!pendingBusy,
                        onSelect={toggle(entry)},
                        onOpen = {
                            if(selected.isNotEmpty()&&!pendingBusy) toggle(entry)
                            else if (entry.isDir) loadDirectory(entry.path)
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
            }
        }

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
                    toastMsg = resources.getString(R.string.workspace_saved_file, entry.name)
                    loadDirectory(currentPath)
                },
            )
        }

        if (showMkdirDialog) {
            var folderName by remember { mutableStateOf("") }
            AlertDialog(
                onDismissRequest = { showMkdirDialog = false },
                title = { Text(stringResource(R.string.workspace_new_folder)) },
                text = {
                    OutlinedTextField(
                        value = folderName,
                        onValueChange = { folderName = it },
                        placeholder = { Text(stringResource(R.string.workspace_directory_name)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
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
                                        toastMsg = resources.getString(R.string.workspace_created, name)
                                        loadDirectory(currentPath)
                                    }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                    ) { Text(stringResource(R.string.workspace_create)) }
                },
                dismissButton = { TextButton(onClick = { showMkdirDialog = false }) { Text(stringResource(R.string.workspace_cancel)) } },
            )
        }

        renameTarget?.let { target ->
            var nextName by remember(target.path) { mutableStateOf(target.name) }
            AlertDialog(
                onDismissRequest = { renameTarget = null },
                title = { Text(stringResource(R.string.workspace_rename)) },
                text = {
                    OutlinedTextField(
                        value = nextName,
                        onValueChange = { nextName = it },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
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
                                        toastMsg = resources.getString(R.string.workspace_renamed)
                                        loadDirectory(currentPath)
                                    }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                    ) { Text(stringResource(R.string.workspace_confirm)) }
                },
                dismissButton = { TextButton(onClick = { renameTarget = null }) { Text(stringResource(R.string.workspace_cancel)) } },
            )
        }

        deleteTarget?.let { target ->
            AlertDialog(
                onDismissRequest = { deleteTarget = null },
                title = { Text(stringResource(R.string.workspace_delete_question, target.name)) },
                confirmButton = {
                    Button(
                        onClick = {
                            deleteTarget = null
                            scope.launch {
                                sessionManager.sftpDelete(currentSession.sessionId, target.path, target.isDir)
                                    .onSuccess {
                                        toastMsg = resources.getString(R.string.workspace_deleted, target.name)
                                        loadDirectory(currentPath)
                                    }
                                    .onFailure { errorMsg = it.message }
                            }
                        },
                    ) { Text(stringResource(R.string.workspace_delete)) }
                },
                dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.workspace_cancel)) } },
            )
        }
    }
}

@Composable
private fun BreadcrumbChip(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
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
    shape: Shape,
    selecting:Boolean, selected:Boolean, canSelect:Boolean, onSelect:()->Unit,
    onOpen: () -> Unit,
    onDownload: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    val (icon, tint, bg) = fileIconStyle(entry, isDark)

    ExpressiveGroupedRow(
        shape = shape,
        onClick = onOpen,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 6.dp, top = 9.dp, bottom = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if(selecting) Checkbox(checked=selected,onCheckedChange={onSelect()})
            else Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(bg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(18.dp))
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = entry.name + if (entry.isSymlink) " →" else "",
                    style = MaterialTheme.typography.titleSmall,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val meta = buildList {
                    if (!entry.isDir) add(formatFileSize(entry.size))
                    if (entry.modifiedSec > 0L) add(formatEpoch(entry.modifiedSec))
                }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }

            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(34.dp),
                ) {
                    Icon(
                        Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.workspace_more),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(text={Text(stringResource(R.string.batch_select))},enabled=canSelect,onClick={menuOpen=false;onSelect()})
                    if (!entry.isDir) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.workspace_download)) },
                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                            onClick = {
                                menuOpen = false
                                onDownload()
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.workspace_rename)) },
                        leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                        onClick = {
                            menuOpen = false
                            onRename()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.workspace_delete), color = cs.error) },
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
    val resources = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val editorController = rememberSoraEditorController()

    val fileExt = remember(entry.name) {
        entry.name.substringAfterLast('.', "").lowercase()
    }
    val isImageExt = remember(fileExt) {
        fileExt in setOf("png", "jpg", "jpeg", "webp", "gif")
    }
    val isMarkdownExt = remember(fileExt) {
        fileExt in setOf("md", "markdown", "mdx")
    }

    val fileEditor = remember(sessionId, entry.path) {
        RemoteFileEditorController(
            readFile = { sessionManager.sftpReadText(sessionId, entry.path) },
            writeFile = { content, expectedMtime, expectedSize ->
                sessionManager.sftpWriteText(sessionId, entry.path, content, expectedMtime, expectedSize)
            },
        )
    }
    val editorUi by fileEditor.state.collectAsStateWithLifecycle()

    var imageLoading by remember(entry.path) { mutableStateOf(isImageExt) }
    var previewBitmap by remember(entry.path) { mutableStateOf<Bitmap?>(null) }
    var imageError by remember(entry.path) { mutableStateOf<String?>(null) }
    var markdownPreview by remember(entry.path) { mutableStateOf(isMarkdownExt) }
    var searchOpen by remember(entry.path) { mutableStateOf(false) }
    var wordWrap by remember(entry.path) { mutableStateOf(false) }

    val termTheme = remember(preferences.terminalThemeId) { TerminalThemes.byId(preferences.terminalThemeId) }
    val termBg = Color(termTheme.background)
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

    LaunchedEffect(sessionId, entry.path) {
        if (isImageExt) {
            imageLoading = true
            previewBitmap = null
            imageError = null
            sessionManager.sftpLoadImagePreview(sessionId, entry.path)
                .onSuccess { bmp -> previewBitmap = bmp }
                .onFailure { err -> imageError = err.message ?: resources.getString(R.string.workspace_load_image_failed) }
            imageLoading = false
        } else {
            fileEditor.load()
        }
    }

    val isLoading = if (isImageExt) imageLoading else editorUi.loading
    val readError = if (isImageExt) imageError else editorUi.readError
    val fileContent = editorUi.content
    val editMode = editorUi.editMode
    val saving = editorUi.saving
    val rawText = if (editMode) editorUi.draftText else fileContent?.content.orEmpty()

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
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entry.name,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${entry.path} · ${formatFileSize(fileContent?.size ?: entry.size)}",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val content = fileContent
                if (content != null && !content.isBinary) {
                    if (isMarkdownExt && !editMode) {
                        ExpressiveIconButton(
                            icon = if (markdownPreview) Icons.Rounded.Code else Icons.Rounded.Visibility,
                            contentDescription = if (markdownPreview) stringResource(R.string.workspace_view_source) else stringResource(R.string.workspace_markdown_preview),
                            containerColor = if (markdownPreview) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (markdownPreview) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { markdownPreview = !markdownPreview },
                        )
                    }
                    if (!markdownPreview) {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Search,
                            contentDescription = stringResource(R.string.workspace_find),
                            containerColor = if (searchOpen) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (searchOpen) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { searchOpen = !searchOpen },
                        )
                        ExpressiveIconButton(
                            icon = Icons.Rounded.WrapText,
                            contentDescription = stringResource(R.string.workspace_word_wrap),
                            containerColor = if (wordWrap) cs.secondaryContainer else Color.Transparent,
                            contentColor = if (wordWrap) cs.onSecondaryContainer else cs.onSurfaceVariant,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { wordWrap = !wordWrap },
                        )
                    }
                    if (editMode) {
                        ExpressiveIconButton(
                            icon = Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = stringResource(R.string.workspace_undo),
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { editorController.undo() },
                        )
                        ExpressiveIconButton(
                            icon = Icons.AutoMirrored.Rounded.Redo,
                            contentDescription = stringResource(R.string.workspace_redo),
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = { editorController.redo() },
                        )
                    }
                }
                if (editorUi.canEdit) {
                    if (editMode) {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Save,
                            contentDescription = stringResource(R.string.workspace_save),
                            enabled = !saving && editorController.isAttached,
                            containerColor = cs.primaryContainer,
                            contentColor = cs.onPrimaryContainer,
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = {
                                val snapshot = editorController.readTextOrNull()
                                scope.launch {
                                    if (fileEditor.save(snapshot)) {
                                        onSaved()
                                    }
                                }
                            },
                        )
                    } else {
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Edit,
                            contentDescription = stringResource(R.string.workspace_edit),
                            size = 34.dp,
                            iconSize = 18.dp,
                            onClick = {
                                markdownPreview = false
                                fileEditor.enterEditMode()
                            },
                        )
                    }
                }
                if (content != null && !content.isBinary) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.workspace_copy),
                        size = 34.dp,
                        iconSize = 18.dp,
                        onClick = {
                            val latest = if (editMode) {
                                editorController.readTextOrNull() ?: editorUi.draftText
                            } else {
                                content.content
                            }
                            clipboard.setText(AnnotatedString(latest))
                        },
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Download,
                    contentDescription = stringResource(R.string.workspace_download),
                    size = 34.dp,
                    iconSize = 18.dp,
                    onClick = onDownload,
                )
            }

            HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.5f))

            if (!editorUi.saveError.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.errorContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = editorUi.saveError.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = fileEditor::clearSaveError) {
                            Text(stringResource(R.string.workspace_got_it))
                        }
                    }
                }
            } else if (!editorUi.statusNotice.isNullOrBlank()) {
                Text(
                    text = editorUi.statusNotice.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = SemanticColors.Emerald,
                )
            }

            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        ExpressiveLoadingIndicator(size = 42.dp)
                    }
                }
                readError != null -> {
                    Text(readError.orEmpty(), color = cs.error, style = MaterialTheme.typography.bodyMedium)
                }
                previewBitmap != null -> {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        val zoomState = rememberZoomState()
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = termBg,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(bottom = 14.dp),
                        ) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = entry.name,
                                contentScale = ContentScale.Fit,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .zoomable(zoomState)
                                    .padding(8.dp),
                            )
                        }
                    }
                }
                fileContent?.isBinary == true -> {
                    ExpressiveEmptyState(
                        icon = Icons.AutoMirrored.Rounded.InsertDriveFile,
                        title = stringResource(R.string.workspace_binary_file, formatFileSize(entry.size)),
                        actionLabel = stringResource(R.string.workspace_download_local),
                        actionIcon = Icons.Rounded.Download,
                        onAction = onDownload,
                    )
                }
                markdownPreview && !editMode -> {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cs.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(14.dp),
                        ) {
                            MarkdownMessage(
                                markdown = rawText,
                                codeFontFamily = monoFont,
                                baseCwd = entry.path.substringBeforeLast('/', ""),
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                }
                else -> {
                    if (editorUi.readOnlyReason != null) {
                        Text(
                            text = editorUi.readOnlyReason.orEmpty(),
                            style = MaterialTheme.typography.labelSmall,
                            color = SemanticColors.Amber,
                        )
                    }
                    SoraCodeViewerEditor(
                        text = rawText,
                        fileNameOrLang = entry.name,
                        editable = editMode,
                        wordWrap = wordWrap,
                        searchVisible = searchOpen,
                        onCloseSearch = { searchOpen = false },
                        controller = editorController,
                        terminalFontFamily = preferences.terminalFontFamily,
                        customFontPath = preferences.customFontPath,
                        backgroundColor = termBg,
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 14.dp),
                    )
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
