package io.github.zhengziyi0117.termkite.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TextDecrease
import androidx.compose.material.icons.rounded.TextIncrease
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.TerminalLinkTarget
import io.github.zhengziyi0117.termkite.data.TerminalModifierState
import io.github.zhengziyi0117.termkite.data.TerminalMouseState
import io.github.zhengziyi0117.termkite.data.TerminalPathExtractor
import io.github.zhengziyi0117.termkite.data.TerminalTargetKind
import io.github.zhengziyi0117.termkite.ui.components.ChatRemoteFileViewerSheet
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveEmptyState
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSectionHeader
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ExtraKeysBar
import io.github.zhengziyi0117.termkite.ui.components.ParsedFileLink
import io.github.zhengziyi0117.termkite.ui.components.TermlibTerminalSurface
import io.github.zhengziyi0117.termkite.ui.components.TerminalShortcutEditorSheet
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.loadTerminalTypeface
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.launch
import org.connectbot.terminal.ComposeController
import org.connectbot.terminal.InlineImages
import org.connectbot.terminal.SelectionController
import org.connectbot.terminal.UrlScanScope
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TerminalScreen(
    sessions: List<ActiveSession>,
    activeSessionId: Long?,
    reconnectingHostIds: Set<String>,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    onSelectSession: (Long) -> Unit,
    onCloseSession: (Long) -> Unit,
    onReconnectSession: (ActiveSession) -> Unit,
    onNewTabOnCurrentHost: () -> Unit,
    onOpenHosts: () -> Unit,
    onOpenHerdr: () -> Unit,
    onUpdateFontSize: (Float) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }

    val activeSession = remember(sessions, activeSessionId) {
        sessions.find { it.sessionId == activeSessionId } ?: sessions.lastOrNull()
    }

    if (activeSession == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(cs.background),
            contentAlignment = Alignment.Center,
        ) {
            ExpressiveEmptyState(
                icon = Icons.Rounded.Terminal,
                title = "无活跃终端",
                actionLabel = "选择主机",
                actionIcon = Icons.Rounded.Dns,
                onAction = onOpenHosts,
            )
        }
        return
    }

    val emulator = remember(activeSession.sessionId) {
        sessionManager.getTerminalEmulator(activeSession.sessionId)
    }
    val mouseState by remember(activeSession.sessionId) {
        sessionManager.observeTerminalMouseState(activeSession.sessionId)
    }.collectAsStateWithLifecycle()
    val modifierState = remember(activeSession.sessionId) { TerminalModifierState() }
    var selectionController by remember(activeSession.sessionId) { mutableStateOf<SelectionController?>(null) }
    var composeController by remember(activeSession.sessionId) { mutableStateOf<ComposeController?>(null) }
    val focusRequester = remember { FocusRequester() }

    var wantSoftKeyboard by remember { mutableStateOf(false) }
    var imeVisible by remember { mutableStateOf(false) }
    var showToolsSheet by remember { mutableStateOf(false) }
    var showShortcutEditor by remember { mutableStateOf(false) }
    var inlineImagesEnabled by remember(activeSession.sessionId) { mutableStateOf(false) }
    var pendingMultiLinePaste by remember { mutableStateOf<String?>(null) }
    var closingSession by remember { mutableStateOf<ActiveSession?>(null) }
    var viewingFileLink by remember { mutableStateOf<ParsedFileLink?>(null) }
    var detectedTargets by remember { mutableStateOf<List<TerminalLinkTarget>>(emptyList()) }

    val terminalNotice by sessionManager.terminalNotice.collectAsStateWithLifecycle()
    val terminalBellNonce by sessionManager.terminalBellNonce.collectAsStateWithLifecycle()

    val terminalTheme = remember(preferences.terminalThemeId) {
        TerminalThemes.byId(preferences.terminalThemeId)
    }
    val codeFont = remember(preferences.terminalFontFamily, preferences.customFontPath) {
        FontFamily(
            loadTerminalTypeface(
                context = context,
                family = preferences.terminalFontFamily,
                customFontPath = preferences.customFontPath,
            ),
        )
    }

    fun showNotice(message: String) {
        scope.launch {
            snackbarHostState.currentSnackbarData?.dismiss()
            snackbarHostState.showSnackbar(message)
        }
    }

    fun copyToClipboard(text: String, notice: String = "已复制到剪贴板") {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("TermKite Terminal", text))
        showNotice(notice)
    }

    fun readClipboardText(): String {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
        val clip = cm.primaryClip ?: return ""
        if (clip.itemCount == 0) return ""
        return clip.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
    }

    fun triggerSafePaste() {
        val clip = readClipboardText()
        if (clip.isEmpty()) {
            showNotice("剪贴板为空")
            return
        }
        if (clip.contains('\n') || clip.contains('\r')) {
            pendingMultiLinePaste = clip
        } else {
            runCatching { emulator.pasteText(clip) }
        }
    }

    fun openExternalUrl(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure {
            showNotice("无法打开链接：$url")
        }
    }

    fun openTarget(target: TerminalLinkTarget) {
        when (target.kind) {
            TerminalTargetKind.URL -> openExternalUrl(target.rawTarget)
            TerminalTargetKind.FILE -> {
                val link = target.fileLink
                if (link != null) {
                    viewingFileLink = link
                } else {
                    copyToClipboard(target.rawTarget)
                }
            }
        }
    }

    fun handleHyperlinkOrPath(raw: String) {
        val classified = TerminalPathExtractor.classifyTarget(raw)
        if (classified != null) {
            openTarget(classified)
        } else if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
            openExternalUrl(raw)
        } else {
            copyToClipboard(raw, "已复制链接")
        }
    }

    fun refreshDetectedTargets() {
        val urls = runCatching { emulator.getUrls(UrlScanScope.CurrentView) }
            .getOrDefault(emptyList())
            .map {
                TerminalLinkTarget(
                    displayText = it.url,
                    rawTarget = it.url,
                    kind = TerminalTargetKind.URL,
                )
            }
        val lastOutput = runCatching { emulator.getLastCommandOutput() }.getOrNull().orEmpty()
        val fromOutput = TerminalPathExtractor.extractTargets(lastOutput)
        val merged = LinkedHashMap<String, TerminalLinkTarget>()
        for (item in urls + fromOutput) {
            val key = "${item.kind}:${item.rawTarget}:${item.fileLink?.startLine ?: 0}"
            merged.putIfAbsent(key, item)
        }
        detectedTargets = merged.values.toList()
    }

    LaunchedEffect(terminalNotice) {
        val msg = terminalNotice
        if (!msg.isNullOrBlank()) {
            showNotice(msg)
            sessionManager.clearTerminalNotice()
        }
    }

    LaunchedEffect(terminalBellNonce) {
        if (terminalBellNonce > 0L) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }

    LaunchedEffect(composeController, modifierState.ctrlState, modifierState.altState) {
        composeController?.syncImeShortcutInputMode(modifierState.toImeShortcutInputMode())
    }

    val selectionActive = selectionController?.isSelectionActive == true
    val composeActive = composeController?.isComposeModeActive == true
    val resizeSuspended = showToolsSheet ||
        showShortcutEditor ||
        pendingMultiLinePaste != null ||
        closingSession != null ||
        viewingFileLink != null

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(terminalTheme.background))
            .imePadding(),
    ) {
        // Compact M3E Top Bar (52dp height)
        Surface(
            color = cs.surfaceContainerLowest,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                ExpressiveIconButton(
                    icon = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "返回主机",
                    size = 38.dp,
                    iconSize = 19.dp,
                    onClick = onOpenHosts,
                )

                LazyRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items(sessions, key = { it.sessionId }) { session ->
                        SessionTabPill(
                            session = session,
                            selected = session.sessionId == activeSession.sessionId,
                            onSelect = { onSelectSession(session.sessionId) },
                            onRequestClose = {
                                if (session.connected) {
                                    closingSession = session
                                } else {
                                    onCloseSession(session.sessionId)
                                }
                            },
                        )
                    }
                }

                if (activeSession.herdr.installed) {
                    ExpressiveIconButton(
                        icon = Icons.Rounded.AutoAwesome,
                        contentDescription = "Herdr AI",
                        containerColor = cs.tertiaryContainer,
                        contentColor = cs.onTertiaryContainer,
                        size = 36.dp,
                        iconSize = 18.dp,
                        onClick = onOpenHerdr,
                    )
                }

                ExpressiveIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "在当前主机新建终端",
                    containerColor = cs.surfaceContainerHigh,
                    contentColor = cs.onSurfaceVariant,
                    size = 36.dp,
                    iconSize = 18.dp,
                    onClick = onNewTabOnCurrentHost,
                )

                ExpressiveIconButton(
                    icon = Icons.Rounded.MoreVert,
                    contentDescription = "终端工具",
                    containerColor = cs.surfaceContainerHigh,
                    contentColor = cs.onSurfaceVariant,
                    size = 36.dp,
                    iconSize = 18.dp,
                    onClick = {
                        refreshDetectedTargets()
                        showToolsSheet = true
                    },
                )
            }
        }

        // Disconnected / reconnecting status banner
        if (!activeSession.connected) {
            val isReconnecting = reconnectingHostIds.contains(activeSession.hostId)
            Surface(
                color = if (isReconnecting) cs.secondaryContainer else cs.errorContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (isReconnecting) {
                        ExpressiveLoadingIndicator(
                            size = 18.dp,
                            color = cs.onSecondaryContainer,
                        )
                        Text(
                            text = "正在重连 ${activeSession.label}...",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSecondaryContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    } else {
                        Text(
                            text = activeSession.error?.ifBlank { "连接已断开" } ?: "连接已断开",
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onErrorContainer,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { onReconnectSession(activeSession) },
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Refresh,
                                contentDescription = null,
                                tint = cs.onErrorContainer,
                                modifier = Modifier.size(15.dp),
                            )
                            Spacer(Modifier.width(4.dp))
                            Text("重连", color = cs.onErrorContainer, fontSize = 12.sp)
                        }
                    }
                }
            }
        }

        // ConnectBot termlib Jetpack Compose surface + snackbar overlay
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
        ) {
            TermlibTerminalSurface(
                emulator = emulator,
                preferences = preferences,
                modifierState = modifierState,
                mouseState = mouseState,
                mouseReportingEnabled = preferences.terminalMouseReporting,
                selectionActive = selectionActive,
                showSoftKeyboard = wantSoftKeyboard,
                focusRequester = focusRequester,
                resizeSuspended = resizeSuspended,
                onTerminalTap = {
                    focusRequester.requestFocus()
                    wantSoftKeyboard = true
                },
                onImeVisibilityChanged = { visible ->
                    imeVisible = visible
                    if (!visible) {
                        wantSoftKeyboard = false
                    }
                },
                onSelectionControllerAvailable = { selectionController = it },
                onComposeControllerAvailable = { composeController = it },
                onHyperlinkClick = ::handleHyperlinkOrPath,
                onPasteRequest = ::triggerSafePaste,
                onSendRawBytes = { bytes ->
                    sessionManager.sendTerminalRawInput(activeSession.sessionId, bytes)
                },
                modifier = Modifier.fillMaxSize(),
            )

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }

        ExtraKeysBar(
            emulator = emulator,
            modifierState = modifierState,
            composeController = composeController,
            imeVisible = imeVisible,
            selectionActive = selectionActive,
            composeActive = composeActive,
            primaryKeys = preferences.terminalPrimaryKeys,
            secondaryKeys = preferences.terminalSecondaryKeys,
            onToggleKeyboard = {
                if (imeVisible) {
                    wantSoftKeyboard = false
                } else {
                    focusRequester.requestFocus()
                    wantSoftKeyboard = true
                }
            },
            onPaste = ::triggerSafePaste,
            onToggleSelection = { selectionController?.toggleSelection() },
            onCopySelection = {
                val copied = runCatching { selectionController?.copySelection().orEmpty() }.getOrDefault("")
                if (copied.isNotEmpty()) {
                    showNotice("已复制 ${copied.length} 个字符")
                }
            },
            onToggleSelectionMode = { selectionController?.toggleSelectionMode() },
            onSelectAllVisible = { selectionController?.selectAllVisible() },
            onOpenSelectedTarget = {
                val copied = runCatching { selectionController?.copySelection().orEmpty() }.getOrDefault("")
                if (copied.isNotBlank()) {
                    val target = TerminalPathExtractor.classifyTarget(copied)
                        ?: TerminalPathExtractor.extractTargets(copied).firstOrNull()
                    if (target != null) {
                        openTarget(target)
                    } else {
                        showNotice("已复制到剪贴板，未识别到链接或文件路径")
                    }
                }
            },
            onClearSelection = { selectionController?.clearSelection() },
            onSendRawBytes = { bytes ->
                sessionManager.sendTerminalRawInput(activeSession.sessionId, bytes)
            },
            onOpenShortcutEditor = { showShortcutEditor = true },
        )
    }

    if (showToolsSheet) {
        val lastCommandOutput = remember(showToolsSheet, activeSession.sessionId) {
            runCatching { emulator.getLastCommandOutput() }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        TerminalToolsSheet(
            session = activeSession,
            fontSizeSp = preferences.terminalFontSizeSp,
            composeActive = composeActive,
            inlineImagesEnabled = inlineImagesEnabled,
            mouseReportingEnabled = preferences.terminalMouseReporting,
            mouseState = mouseState,
            lastCommandOutput = lastCommandOutput,
            detectedTargets = detectedTargets,
            onDismiss = { showToolsSheet = false },
            onAdjustFontSize = { nextSize ->
                onUpdateFontSize(nextSize.coerceIn(8.5f, 24f))
            },
            onToggleSelection = {
                showToolsSheet = false
                selectionController?.toggleSelection()
            },
            onToggleComposeMode = {
                showToolsSheet = false
                composeController?.toggleComposeMode()
            },
            onOpenShortcutEditor = {
                showToolsSheet = false
                showShortcutEditor = true
            },
            onPaste = {
                showToolsSheet = false
                triggerSafePaste()
            },
            onClearScreen = {
                showToolsSheet = false
                runCatching { emulator.clearScreen() }
            },
            onCopyLastCommandOutput = { out ->
                showToolsSheet = false
                copyToClipboard(out, "已复制最近命令输出")
            },
            onToggleInlineImages = { enabled ->
                inlineImagesEnabled = enabled
                runCatching {
                    emulator.setInlineImages(if (enabled) InlineImages.On() else InlineImages.Off)
                }
            },
            onToggleMouseReporting = { enabled ->
                sessionManager.updatePreferences { it.copy(terminalMouseReporting = enabled) }
            },
            onNewTabOnCurrentHost = {
                showToolsSheet = false
                onNewTabOnCurrentHost()
            },
            onOpenHosts = {
                showToolsSheet = false
                onOpenHosts()
            },
            onOpenTarget = { target ->
                showToolsSheet = false
                openTarget(target)
            },
            onCopyTarget = { text ->
                copyToClipboard(text)
            },
        )
    }

    if (showShortcutEditor) {
        TerminalShortcutEditorSheet(
            primaryKeys = preferences.terminalPrimaryKeys,
            secondaryKeys = preferences.terminalSecondaryKeys,
            onSaveKeys = { primary, secondary ->
                sessionManager.updatePreferences {
                    it.copy(
                        terminalPrimaryKeys = primary,
                        terminalSecondaryKeys = secondary,
                    )
                }
            },
            onDismiss = { showShortcutEditor = false },
        )
    }

    pendingMultiLinePaste?.let { clipText ->
        val lines = remember(clipText) { clipText.lines() }
        val preview = remember(clipText) {
            val head = lines.take(4).joinToString("\n")
            if (head.length > 240) head.take(240) + "..." else head
        }
        AlertDialog(
            onDismissRequest = { pendingMultiLinePaste = null },
            icon = { Icon(Icons.Rounded.ContentPaste, contentDescription = null) },
            title = { Text("粘贴多行内容到终端？") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "剪贴板包含 ${lines.size} 行文本（${clipText.length} 个字符），若当前 Shell 未开启 Bracketed Paste，换行可能直接执行命令。",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = cs.surfaceContainerHigh,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = preview,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = cs.onSurface,
                            maxLines = 5,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingMultiLinePaste = null
                        runCatching { emulator.pasteText(clipText) }
                    },
                ) {
                    Text("粘贴")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingMultiLinePaste = null }) {
                    Text("取消")
                }
            },
        )
    }

    closingSession?.let { target ->
        AlertDialog(
            onDismissRequest = { closingSession = null },
            icon = { Icon(Icons.Rounded.Terminal, contentDescription = null, tint = cs.error) },
            title = { Text("关闭终端会话？") },
            text = {
                Text(
                    text = "将断开「${target.label}」(${target.address}) 的当前 Shell 连接，运行中的前台命令可能会终止。",
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        closingSession = null
                        onCloseSession(target.sessionId)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = cs.error,
                        contentColor = cs.onError,
                    ),
                ) {
                    Text("关闭")
                }
            },
            dismissButton = {
                TextButton(onClick = { closingSession = null }) {
                    Text("取消")
                }
            },
        )
    }

    viewingFileLink?.let { link ->
        ChatRemoteFileViewerSheet(
            sessionId = activeSession.sessionId,
            fileLink = link,
            baseCwd = "",
            codeFont = codeFont,
            preferences = preferences,
            sessionManager = sessionManager,
            onDismiss = { viewingFileLink = null },
            onAttachToChat = null,
        )
    }
}

@Composable
private fun SessionTabPill(
    session: ActiveSession,
    selected: Boolean,
    onSelect: () -> Unit,
    onRequestClose: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = if (selected) cs.primaryContainer else cs.surfaceContainerHigh,
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .clickable(onClick = onSelect),
    ) {
        Row(
            modifier = Modifier.padding(start = 11.dp, end = if (selected) 5.dp else 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (session.connected) SemanticColors.Emerald else cs.error),
            )
            Text(
                text = session.label,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .semantics { contentDescription = "关闭标签 ${session.label}" }
                        .clickable(onClick = onRequestClose),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = null,
                        tint = cs.onPrimaryContainer,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TerminalToolsSheet(
    session: ActiveSession,
    fontSizeSp: Float,
    composeActive: Boolean,
    inlineImagesEnabled: Boolean,
    mouseReportingEnabled: Boolean,
    mouseState: TerminalMouseState,
    lastCommandOutput: String?,
    detectedTargets: List<TerminalLinkTarget>,
    onDismiss: () -> Unit,
    onAdjustFontSize: (Float) -> Unit,
    onToggleSelection: () -> Unit,
    onToggleComposeMode: () -> Unit,
    onOpenShortcutEditor: () -> Unit,
    onPaste: () -> Unit,
    onClearScreen: () -> Unit,
    onCopyLastCommandOutput: (String) -> Unit,
    onToggleInlineImages: (Boolean) -> Unit,
    onToggleMouseReporting: (Boolean) -> Unit,
    onNewTabOnCurrentHost: () -> Unit,
    onOpenHosts: () -> Unit,
    onOpenTarget: (TerminalLinkTarget) -> Unit,
    onCopyTarget: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    data class QuickAction(
        val icon: ImageVector,
        val title: String,
        val subtitle: String? = null,
        val onClick: () -> Unit,
    )

    val actions = buildList {
        add(QuickAction(Icons.Rounded.Tune, "自定义快捷键栏", "调整常用键顺序、添加命令与符号", onOpenShortcutEditor))
        add(QuickAction(Icons.Rounded.SelectAll, "文本选择模式", "长按也可触发拖选与放大镜", onToggleSelection))
        add(
            QuickAction(
                Icons.Rounded.Keyboard,
                if (composeActive) "关闭中文组合输入" else "开启中文组合输入",
                if (composeActive) "已开启（回车提交、Esc 取消）" else "在光标处缓冲拼音与语音输入",
                onToggleComposeMode,
            ),
        )
        add(QuickAction(Icons.Rounded.ContentPaste, "安全粘贴剪贴板", "支持 Bracketed Paste 与多行确认", onPaste))
        add(QuickAction(Icons.Rounded.CleaningServices, "清屏", "清除当前本地视口内容", onClearScreen))
        if (!lastCommandOutput.isNullOrBlank()) {
            add(
                QuickAction(
                    Icons.Rounded.ContentCopy,
                    "复制最近命令输出",
                    "基于 OSC 133 语义边界提取 (${lastCommandOutput.length} 字符)",
                ) { onCopyLastCommandOutput(lastCommandOutput) },
            )
        }
        add(QuickAction(Icons.Rounded.Add, "在当前主机新建终端", session.address, onNewTabOnCurrentHost))
        add(QuickAction(Icons.Rounded.Dns, "切换主机", "返回主机列表", onOpenHosts))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 620.dp)
                .padding(horizontal = ExpressiveTokens.ScreenPadding)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        ) {
            item(key = "sheet_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "终端工具",
                        style = MaterialTheme.typography.titleLarge,
                        color = cs.onSurface,
                    )
                    Text(
                        text = "${session.label} · ${session.address}",
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            item(key = "font_stepper") {
                ExpressiveGroupedRow(shape = groupedItemShape(0, 3)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "终端字号",
                            style = MaterialTheme.typography.titleSmall,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        ExpressiveIconButton(
                            icon = Icons.Rounded.TextDecrease,
                            contentDescription = "减小字号",
                            containerColor = cs.surfaceContainerHigh,
                            size = 38.dp,
                            enabled = fontSizeSp > 8.5f,
                            onClick = { onAdjustFontSize(fontSizeSp - 1f) },
                        )
                        Text(
                            text = "${fontSizeSp.roundToInt()} sp",
                            fontFamily = FontFamily.Monospace,
                            style = MaterialTheme.typography.labelLarge,
                            color = cs.primary,
                        )
                        ExpressiveIconButton(
                            icon = Icons.Rounded.TextIncrease,
                            contentDescription = "增大字号",
                            containerColor = cs.surfaceContainerHigh,
                            size = 38.dp,
                            enabled = fontSizeSp < 24f,
                            onClick = { onAdjustFontSize(fontSizeSp + 1f) },
                        )
                    }
                }
            }

            item(key = "inline_images_toggle") {
                ExpressiveGroupedRow(shape = groupedItemShape(1, 3)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Image,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "内联图片协议",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                            Text(
                                text = "支持 Kitty 与 iTerm2 imgcat 图片渲染",
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = inlineImagesEnabled,
                            onCheckedChange = onToggleInlineImages,
                        )
                    }
                }
            }

            item(key = "mouse_reporting_toggle") {
                val mouseSubtitle = when {
                    !mouseReportingEnabled -> "已关闭；滑动仅浏览本地终端回滚历史"
                    mouseState.mouseTrackingEnabled -> "远端已开启鼠标模式 (${mouseState.encoding.name})：支持点击与上下滑动"
                    mouseState.alternateScreen -> "全屏应用备选屏幕已激活：上下滑动映射方向键"
                    else -> "进入 tmux / vim / less 等应用时自动启用点击与上下滑动"
                }
                ExpressiveGroupedRow(shape = groupedItemShape(2, 3)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = cs.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "触摸点击与滑动上报",
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                            Text(
                                text = mouseSubtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = mouseReportingEnabled,
                            onCheckedChange = onToggleMouseReporting,
                        )
                    }
                }
            }

            item(key = "actions_header") {
                Spacer(Modifier.height(10.dp))
                ExpressiveSectionHeader("快捷操作")
            }

            itemsIndexed(actions, key = { idx, item -> "action_${idx}_${item.title}" }) { idx, item ->
                ExpressiveGroupedRow(
                    shape = groupedItemShape(idx, actions.size),
                    onClick = item.onClick,
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                            )
                            if (!item.subtitle.isNullOrBlank()) {
                                Text(
                                    text = item.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }

            if (detectedTargets.isNotEmpty()) {
                item(key = "targets_header") {
                    Spacer(Modifier.height(10.dp))
                    ExpressiveSectionHeader("识别到的链接与文件", count = detectedTargets.size)
                }
                itemsIndexed(
                    detectedTargets,
                    key = { idx, t -> "target_${idx}_${t.rawTarget}" },
                ) { idx, target ->
                    ExpressiveGroupedRow(
                        shape = groupedItemShape(idx, detectedTargets.size),
                        onClick = { onOpenTarget(target) },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = if (target.kind == TerminalTargetKind.URL) {
                                    Icons.Rounded.Link
                                } else {
                                    Icons.Rounded.Description
                                },
                                contentDescription = null,
                                tint = cs.primary,
                                modifier = Modifier.size(20.dp),
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = target.displayText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontFamily = FontFamily.Monospace,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = if (target.kind == TerminalTargetKind.URL) "在浏览器中打开" else "在 Sora 编辑器中打开",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            ExpressiveIconButton(
                                icon = Icons.Rounded.ContentCopy,
                                contentDescription = "复制路径或链接",
                                size = 36.dp,
                                iconSize = 17.dp,
                                onClick = { onCopyTarget(target.rawTarget) },
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier
                                    .padding(end = 6.dp)
                                    .size(17.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}
