package io.github.zhengziyi0117.termkite.ui.screens

import io.github.zhengziyi0117.termkite.nativecore.AiLaunchRequest
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.ManageHistory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AcpConfigMemory
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AgentHarness
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.DaemonUiPolicy
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.RemoteDirectoryPickerSheet
import io.github.zhengziyi0117.termkite.ui.components.ResumeHistorySheet
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.permissionModeDisplay
import androidx.compose.ui.platform.LocalResources

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewAiChatSheet(
    sessionId: Long,
    hostId: String,
    probe: AiProbeDto,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    initialAgent: String?,
    initialPermissionMode: AiPermissionMode? = null,
    initialCwd: String,
    recentCwds: List<String>,
    onDismiss: () -> Unit,
    onStart: (AiLaunchRequest) -> Unit,
) {
    val localized = LocalResources.current
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val available = remember(probe) { DaemonUiPolicy.launchable(probe) }
    val providers = available.filter { AgentHarness.isAcpProvider(it) }
    var selectedAgent by remember(sessionId, available, initialAgent) {
        mutableStateOf(initialAgent ?: preferences.defaultAiAgent.takeIf { it in available } ?: available.firstOrNull().orEmpty())
    }
    val canLaunch = selectedAgent in available
    val supportsContinue = DaemonUiPolicy.supportsContinueLast(selectedAgent)
    val supportsDangerous = AcpConfigMemory.supportsDangerousMode(selectedAgent)
    val isAcp = AcpConfigMemory.isAcpHarness(selectedAgent)
    val savedAcpConfig = remember(preferences.acpSavedConfigs, hostId, selectedAgent) {
        AcpConfigMemory.get(preferences.acpSavedConfigs, hostId, selectedAgent)
    }
    var useInheritedConfig by remember(sessionId, hostId, selectedAgent) { mutableStateOf(true) }
    var dangerousMode by remember(sessionId, selectedAgent, initialPermissionMode) {
        mutableStateOf(initialPermissionMode == AiPermissionMode.YOLO && supportsDangerous)
    }
    var cwd by remember(sessionId) { mutableStateOf(initialCwd) }
    var continueLast by remember(sessionId) { mutableStateOf(false) }
    var resumeSessionId by remember(sessionId) { mutableStateOf("") }
    var showManualIdField by remember(sessionId) { mutableStateOf(false) }
    var showHistoryPicker by remember { mutableStateOf(false) }
    var showDirPicker by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }

    LaunchedEffect(selectedAgent) {
        if (!DaemonUiPolicy.supportsContinueLast(selectedAgent) && continueLast) {
            continueLast = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(localized.getString(R.string.ai_new_chat), style = MaterialTheme.typography.titleLarge)
                Button(
                    enabled = !submitting && canLaunch,
                    shape = CircleShape,
                    onClick = {
                        if (submitting) return@Button
                        submitting = true
                        val base = DaemonUiPolicy.launchRequest(
                            harness = selectedAgent,
                            cwd = cwd,
                            permissionMode = if (supportsDangerous && dangerousMode) "yolo" else "default",
                            continueLast = continueLast,
                            resumeSessionId = resumeSessionId,
                        )
                        val finalRequest = if (useInheritedConfig) {
                            AcpConfigMemory.applyToLaunchRequest(base, savedAcpConfig)
                        } else {
                            base
                        }
                        onStart(finalRequest)
                    },
                ) {
                    Text(
                        localized.getString(
                            if (continueLast || resumeSessionId.isNotBlank()) R.string.ai_resume else R.string.ai_start,
                        ),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val agents = listOf(
                    Triple("agy", "Agy", R.drawable.ic_agent_agy_color),
                    Triple("claude", "Claude", R.drawable.ic_agent_claude),
                    Triple("codex", "Codex", R.drawable.ic_agent_codex),
                    Triple("cursor", "Cursor", R.drawable.ic_agent_cursor),
                )
                agents.filter { it.first in available }.forEach { (id, label, resId) ->
                    val selected = selectedAgent == id
                    val bg = if (selected) cs.primaryContainer else cs.surfaceContainerHigh
                    val fg = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant
                    Surface(
                        shape = CircleShape,
                        color = bg,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                selectedAgent = id
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                painter = androidx.compose.ui.res.painterResource(resId),
                                contentDescription = null,
                                tint = if (id == "agy") Color.Unspecified else fg,
                                modifier = Modifier.size(16.dp),
                            )
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = fg,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            AcpProviderPicker(
                providers = providers,
                selected = selectedAgent,
                configError = probe.acpConfigError,
                onSelect = { selectedAgent = it },
            )

            if (available.isEmpty()) {
                Text(localized.getString(R.string.daemon_no_agents), style = MaterialTheme.typography.bodySmall)
            }

            // SFTP Directory Picker Row (1-tap remote folder browser, aligned to 14dp + 36dp + 12dp grid)
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = cs.surfaceContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .clickable { showDirPicker = true },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(cs.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderOpen,
                            contentDescription = null,
                            tint = cs.onPrimaryContainer,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = localized.getString(R.string.ai_project_folder),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            text = cwd.trim().ifBlank { localized.getString(R.string.ai_default_home_folder) },
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = cs.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (cwd.isNotBlank()) {
                        IconButton(
                            onClick = { cwd = "" },
                            modifier = Modifier.size(28.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = localized.getString(R.string.ai_use_default_folder),
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = localized.getString(R.string.ai_choose_folder),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (recentCwds.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    recentCwds.forEach { recent ->
                        CompactPillChip(
                            label = shortPath(recent),
                            selected = cwd.trim() == recent,
                            onClick = { cwd = recent },
                        )
                    }
                }
            }


            if (canLaunch) {
                if (isAcp && savedAcpConfig != null && useInheritedConfig && !continueLast && resumeSessionId.isBlank()) {
                    val modeLabel = savedAcpConfig.permissionMode.takeIf { it.isNotBlank() }?.let {
                        permissionModeDisplay(it).first
                    }.orEmpty()
                    val summaryParts = AcpConfigMemory.summaryParts(savedAcpConfig) { raw ->
                        if (raw == savedAcpConfig.permissionMode && modeLabel.isNotBlank()) modeLabel else raw
                    }
                    val bannerText = when {
                        supportsDangerous && dangerousMode -> localized.getString(R.string.ai_inherits_last_model_for_yolo)
                        summaryParts.isNotEmpty() -> localized.getString(R.string.ai_inherits_last_config, summaryParts.joinToString(" · "))
                        else -> ""
                    }
                    if (bannerText.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = cs.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = null,
                                    tint = cs.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = bannerText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                TextButton(
                                    onClick = {
                                        sessionManager.clearAcpConfig(hostId, selectedAgent)
                                        useInheritedConfig = false
                                    },
                                ) {
                                    Text(localized.getString(R.string.ai_reset_inherited_config))
                                }
                            }
                        }
                    }
                }

                if (supportsDangerous) {
                    val subtitleRes = if (selectedAgent.equals("cursor", ignoreCase = true)) {
                        R.string.ai_dangerous_mode_subtitle_cursor
                    } else {
                        R.string.ai_dangerous_mode_subtitle_agy
                    }
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (dangerousMode) cs.errorContainer.copy(alpha = 0.22f) else cs.surfaceContainer,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .clickable { dangerousMode = !dangerousMode },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(if (dangerousMode) cs.errorContainer else cs.surfaceContainerHighest),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = if (dangerousMode) cs.onErrorContainer else cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = localized.getString(R.string.ai_dangerous_mode_title),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (dangerousMode) cs.error else cs.onSurface,
                                )
                                Text(
                                    text = localized.getString(subtitleRes),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Switch(
                                checked = dangerousMode,
                                onCheckedChange = { dangerousMode = it },
                            )
                        }
                    }
                }

                val totalRows = (if (supportsContinue) 1 else 0) + 2
                var rowIdx = 0
                Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                    if (supportsContinue) {
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(rowIdx++, totalRows),
                            containerColor = cs.surfaceContainer,
                            onClick = {
                                val next = !continueLast
                                continueLast = next
                                if (next) {
                                    resumeSessionId = ""
                                    showManualIdField = false
                                }
                            },
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(if (continueLast) cs.primaryContainer else cs.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.History,
                                        contentDescription = null,
                                        tint = if (continueLast) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = localized.getString(R.string.ai_resume_previous_session),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = localized.getString(R.string.ai_continue_previous_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Switch(
                                    checked = continueLast,
                                    onCheckedChange = { checked ->
                                        continueLast = checked
                                        if (checked) {
                                            resumeSessionId = ""
                                            showManualIdField = false
                                        }
                                    },
                                )
                            }
                        }
                    }

                    ExpressiveGroupedRow(
                        shape = groupedItemShape(rowIdx++, totalRows),
                        containerColor = cs.surfaceContainer,
                        onClick = { showHistoryPicker = true },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(CircleShape)
                                    .background(cs.surfaceContainerHighest),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ManageHistory,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = localized.getString(R.string.ai_pick_from_history),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = cs.onSurface,
                                )
                                Text(
                                    text = localized.getString(R.string.ai_pick_from_history_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }

                    val manualExpanded = showManualIdField || resumeSessionId.isNotBlank()
                    ExpressiveGroupedRow(
                        shape = groupedItemShape(rowIdx, totalRows),
                        containerColor = cs.surfaceContainer,
                        onClick = {
                            if (resumeSessionId.isBlank()) {
                                showManualIdField = !showManualIdField
                            }
                        },
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(if (resumeSessionId.isNotBlank()) cs.primaryContainer else cs.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tag,
                                        contentDescription = null,
                                        tint = if (resumeSessionId.isNotBlank()) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = localized.getString(R.string.ai_resume_by_session_id),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurface,
                                    )
                                    Text(
                                        text = localized.getString(R.string.ai_resume_by_session_id_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = if (manualExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                    contentDescription = null,
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            if (manualExpanded) {
                                OutlinedTextField(
                                    value = resumeSessionId,
                                    onValueChange = { next ->
                                        resumeSessionId = next
                                        if (next.isNotBlank()) continueLast = false
                                    },
                                    placeholder = {
                                        Text(localized.getString(R.string.ai_resume_by_session_id_placeholder))
                                    },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                    shape = RoundedCornerShape(14.dp),
                                    trailingIcon = {
                                        if (resumeSessionId.isNotBlank()) {
                                            IconButton(onClick = { resumeSessionId = "" }) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Close,
                                                    contentDescription = localized.getString(R.string.ai_clear_input),
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                        } else {
                                            TextButton(
                                                onClick = {
                                                    val pasted = clipboard.getText()?.text?.trim().orEmpty()
                                                    if (pasted.isNotEmpty()) {
                                                        resumeSessionId = pasted
                                                        continueLast = false
                                                    }
                                                },
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.ContentPaste,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp),
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(localized.getString(R.string.ai_paste))
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showHistoryPicker) {
        ResumeHistorySheet(
            sessionId = sessionId,
            agentName = selectedAgent,
            currentCwd = cwd.trim().ifBlank { "~" },
            sessionManager = sessionManager,
            onDismiss = { showHistoryPicker = false },
            onResumeSession = { historyItem ->
                showHistoryPicker = false
                if (!submitting) {
                    submitting = true
                    onStart(
                        DaemonUiPolicy.launchRequest(
                            harness = selectedAgent,
                            cwd = historyItem.cwd.ifBlank { cwd },
                            permissionMode = if (supportsDangerous && dangerousMode) "yolo" else "default",
                            resumeSessionId = historyItem.id,
                        ),
                    )
                }
            },
        )
    }

    if (showDirPicker) {
        RemoteDirectoryPickerSheet(
            sessionId = sessionId,
            initialPath = cwd.trim().ifBlank { "~" },
            sessionManager = sessionManager,
            onDismiss = { showDirPicker = false },
            onSelectDirectory = { selectedPath -> cwd = selectedPath },
        )
    }
}

@Composable
internal fun AiSetupCard(
    session: ActiveSession,
    loading: Boolean,
    onRetry: () -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(cs.tertiaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = cs.onTertiaryContainer,
                    modifier = Modifier.size(30.dp),
                )
            }
            Text(
                text = localized.getString(R.string.ai_no_ai_environment_detected_on, session.label),
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
            Text(
                text = localized.getString(when (session.ai.probeError) {
                    "needs_deploy" -> R.string.daemon_needs_deploy
                    "unsupported_platform" -> R.string.daemon_unsupported
                    "bundle_unavailable" -> R.string.daemon_no_bundle
                    "untrusted_install" -> R.string.daemon_untrusted
                    "no_agents" -> R.string.daemon_no_agents
                    else -> R.string.daemon_probe_failed
                }),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Text(
                text = localized.getString(if (session.ai.acpConfigError) R.string.acp_config_error else R.string.acp_setup),
                style = MaterialTheme.typography.bodySmall,
                color = if (session.ai.acpConfigError) cs.error else cs.onSurfaceVariant,
            )
            OutlinedButton(onClick = onRetry, enabled = !loading && session.connected, shape = CircleShape) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(localized.getString(if (session.ai.probeError == "needs_deploy") R.string.daemon_deploy else R.string.ai_detect_again))
                }
        }
    }
}

@Composable
private fun CompactPillChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
