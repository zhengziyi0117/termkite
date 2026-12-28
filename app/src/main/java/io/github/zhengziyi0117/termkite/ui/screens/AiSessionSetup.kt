package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.ManageHistory
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AcpConfigMemory
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AgentHarness
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.DaemonUiPolicy
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.AiLaunchRequest
import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto
import io.github.zhengziyi0117.termkite.nativecore.HistorySessionDto
import io.github.zhengziyi0117.termkite.ui.components.AcpDangerousModeDialog
import io.github.zhengziyi0117.termkite.ui.components.AgentBrandGlyph
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ListLeadingIcon
import io.github.zhengziyi0117.termkite.ui.components.RemoteDirectoryPickerSheet
import io.github.zhengziyi0117.termkite.ui.components.ResumeHistorySheet
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.permissionModeDisplay
import io.github.zhengziyi0117.termkite.ui.components.resolveAgentBrand

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewAiChatSheet(
    hostAddress: String,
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
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val available = remember(probe) { DaemonUiPolicy.launchable(probe) }
    val (providers, nativeAgents) = available.partition(AgentHarness::isAcpProvider)
    var selectedAgent by remember(sessionId, available, initialAgent) {
        mutableStateOf(initialAgent ?: preferences.defaultAiAgent.takeIf { it in available } ?: available.firstOrNull().orEmpty())
    }
    val canLaunch = selectedAgent in available
    val supportsContinue = DaemonUiPolicy.supportsContinueLast(selectedAgent)
    val supportsDangerous = AcpConfigMemory.supportsDangerousMode(selectedAgent)
    val savedAcpConfig = remember(preferences.acpSavedConfigs, hostId, selectedAgent) {
        AcpConfigMemory.get(preferences.acpSavedConfigs, hostId, selectedAgent)
    }
    var useInheritedConfig by remember(sessionId, hostId, selectedAgent) { mutableStateOf(true) }
    var yoloAgent by remember(sessionId, hostId, initialAgent, initialPermissionMode) {
        mutableStateOf(initialAgent.takeIf { initialPermissionMode == AiPermissionMode.YOLO })
    }
    val dangerousMode = supportsDangerous && selectedAgent == yoloAgent
    var cwd by remember(sessionId) { mutableStateOf(initialCwd) }
    var showHistoryPicker by remember(sessionId, hostId, selectedAgent, cwd) { mutableStateOf(false) }
    var showDirPicker by remember(sessionId, hostId) { mutableStateOf(false) }
    var submitting by remember(sessionId, hostId) { mutableStateOf(false) }

    var pendingStart by remember(sessionId, hostId, selectedAgent, dangerousMode) { mutableStateOf<AiLaunchRequest?>(null) }

    fun selectAgent(agent: String) {
        if (selectedAgent != agent) yoloAgent = null
        selectedAgent = agent
    }

    fun launch(request: AiLaunchRequest) {
        if (submitting || !canLaunch || selectedAgent != request.harness) return
        submitting = true
        onStart(request)
    }

    fun start(history: HistorySessionDto? = null, continueLast: Boolean = false) {
        if (submitting || !canLaunch || history?.id?.isBlank() == true) return
        val request = DaemonUiPolicy.launchRequest(
            harness = selectedAgent,
            cwd = history?.cwd?.takeIf { it.isNotBlank() } ?: cwd,
            permissionMode = if (dangerousMode) "yolo" else "default",
            continueLast = continueLast,
            resumeSessionId = history?.id.orEmpty(),
        )
        val ready = if (useInheritedConfig) AcpConfigMemory.applyToLaunchRequest(request, savedAcpConfig) else request
        if (AcpConfigMemory.isDangerousPermissionMode(ready.permissionMode)) pendingStart = ready else launch(ready)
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
                .padding(horizontal = ExpressiveTokens.ScreenPadding)
                .padding(bottom = ExpressiveTokens.ScreenPadding),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.SectionSpacing),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    localized.getString(R.string.ai_new_chat),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                ExpressiveIconButton(
                    Icons.Rounded.Close, localized.getString(R.string.ai_close), onClick = onDismiss, size = 48.dp,
                )
            }

            if (nativeAgents.isNotEmpty()) {
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    val fontSize = MaterialTheme.typography.labelLarge.fontSize
                    val minCell = 48.dp + with(LocalDensity.current) { fontSize.toDp() * if ("cursor" in nativeAgents) 5 else 4 }
                    val columns = when {
                        maxWidth >= minCell * nativeAgents.size + 8.dp * (nativeAgents.size - 1) -> nativeAgents.size
                        maxWidth >= minCell * 2 + 8.dp -> 2
                        else -> 1
                    }
                    FlowRow(
                        modifier = Modifier.fillMaxWidth().selectableGroup(),
                        maxItemsInEachRow = columns,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        nativeAgents.forEach { id ->
                            val selected = selectedAgent == id
                            val bg = if (selected) cs.primaryContainer else cs.surfaceContainerHigh
                            val fg = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant
                            Surface(
                                shape = CircleShape,
                                color = bg,
                                modifier = Modifier.weight(1f).clip(CircleShape).selectable(
                                    selected = selected,
                                    role = Role.RadioButton,
                                    onClick = { selectAgent(id) },
                                ),
                            ) {
                                Row(
                                    modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                                ) {
                                    AgentBrandGlyph(
                                        agentKind = id, size = 18.dp, containerColor = bg, fallbackTint = fg,
                                        modifier = Modifier.clearAndSetSemantics { },
                                    )
                                    Text(
                                        text = resolveAgentBrand(id).shortTag,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        color = fg,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            AcpProviderPicker(
                providers = providers,
                selected = selectedAgent,
                configError = probe.acpConfigError,
                onSelect = ::selectAgent,
            )

            if (available.isEmpty()) {
                Text(localized.getString(R.string.daemon_no_agents), style = MaterialTheme.typography.bodySmall)
            }

            val optionCount = when {
                !canLaunch -> 1
                supportsDangerous -> 3
                else -> 2
            }
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                ExpressiveGroupedRow(shape = groupedItemShape(0, optionCount)) {
                    Column {
                        SetupOption(
                            icon = Icons.Outlined.FolderOpen,
                            title = localized.getString(R.string.ai_project_folder),
                            subtitle = cwd.trim().ifBlank { localized.getString(R.string.ai_default_home_folder) },
                            modifier = Modifier.clickable { showDirPicker = true },
                        ) {
                            if (cwd.isNotBlank()) {
                                ExpressiveIconButton(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = localized.getString(R.string.ai_use_default_folder),
                                    onClick = { cwd = "" },
                                    iconSize = 18.dp,
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                        }
                        if (recentCwds.isNotEmpty()) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp).padding(bottom = 8.dp)
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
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
                    }
                }
                if (canLaunch) {
                    ExpressiveGroupedRow(shape = groupedItemShape(1, optionCount), onClick = { showHistoryPicker = true }) {
                        SetupOption(
                            icon = Icons.Outlined.ManageHistory,
                            title = localized.getString(R.string.ai_pick_from_history),
                            subtitle = localized.getString(R.string.ai_pick_from_history_subtitle),
                        ) {
                            Icon(Icons.Rounded.ChevronRight, null, Modifier.size(18.dp))
                        }
                    }
                }
                if (canLaunch && supportsDangerous) {
                    ExpressiveGroupedRow(
                        shape = groupedItemShape(2, optionCount),
                        containerColor = if (dangerousMode) cs.errorContainer.copy(alpha = 0.22f) else cs.surfaceContainer,
                    ) {
                        SetupOption(
                            icon = Icons.Outlined.Bolt,
                            title = localized.getString(R.string.ai_dangerous_mode_title),
                            warning = dangerousMode,
                            modifier = Modifier.toggleable(dangerousMode, role = Role.Switch) {
                                yoloAgent = if (it) selectedAgent else null
                            },
                        ) {
                            Switch(
                                checked = dangerousMode,
                                onCheckedChange = null,
                                colors = SwitchDefaults.colors(checkedTrackColor = cs.error, checkedThumbColor = cs.onError),
                            )
                        }
                    }
                }
            }

            if (canLaunch && AcpConfigMemory.isAcpHarness(selectedAgent) && savedAcpConfig != null && useInheritedConfig) {
                val modeLabel = savedAcpConfig.permissionMode.takeIf(String::isNotBlank)?.let {
                    permissionModeDisplay(it).first
                }.orEmpty()
                val inherited = if (dangerousMode) savedAcpConfig.copy(permissionMode = "") else savedAcpConfig
                val summary = AcpConfigMemory.summaryParts(inherited) { raw ->
                    if (raw == savedAcpConfig.permissionMode && modeLabel.isNotBlank()) modeLabel else raw
                }
                if (summary.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ListLeadingIcon(Icons.Rounded.Tune)
                        Text(
                            text = localized.getString(R.string.ai_inherits_last_config, summary.joinToString(" · ")),
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            sessionManager.clearAcpConfig(hostId, selectedAgent)
                            useInheritedConfig = false
                        }) {
                            Text(localized.getString(R.string.ai_reset_inherited_config))
                        }
                    }
                }
            }
            Button(
                enabled = !submitting && canLaunch,
                onClick = { start() },
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            ) {
                Text(localized.getString(if (dangerousMode) R.string.ai_start_yolo else R.string.ai_start))
            }
        }
    }

    pendingStart?.let { request ->
        AcpDangerousModeDialog(
            agentLabel = resolveAgentBrand(request.harness).shortTag,
            host = hostAddress,
            cwd = request.cwd,
            reloading = false,
            onDismiss = { pendingStart = null },
            onConfirm = {
                if (pendingStart == request) {
                    pendingStart = null
                    launch(request)
                }
            },
        )
    }
    if (showHistoryPicker && canLaunch) {
        ResumeHistorySheet(
            sessionId = sessionId,
            agentName = selectedAgent,
            currentCwd = cwd.trim().ifBlank { "~" },
            sessionManager = sessionManager,
            onDismiss = { showHistoryPicker = false },
            onContinueLast = if (supportsContinue) ({ start(continueLast = true) }) else null,
            onResumeSession = { start(history = it) },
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
private fun SetupOption(
    icon: ImageVector,
    title: String,
    subtitle: String? = null,
    modifier: Modifier = Modifier,
    warning: Boolean = false,
    trailing: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = modifier.fillMaxWidth().heightIn(min = 60.dp).padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ListLeadingIcon(icon, if (warning) colors.error else colors.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title, style = MaterialTheme.typography.titleSmall,
                color = if (warning) colors.error else colors.onSurface,
            )
            if (subtitle != null) Text(
                subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, content = { trailing() })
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
                text = localized.getString(R.string.ai_setup_on_host, session.label),
                style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center,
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
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = cs.onSurfaceVariant,
            )
            if (session.ai.acpConfigError || session.ai.probeError == "no_agents") {
                Text(
                    localized.getString(if (session.ai.acpConfigError) R.string.acp_config_error else R.string.acp_setup),
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                    color = if (session.ai.acpConfigError) cs.error else cs.onSurfaceVariant,
                )
            }
            Button(onClick = onRetry, enabled = !loading && session.connected, modifier = Modifier.heightIn(min = 48.dp)) {
                if (loading) {
                    ExpressiveLoadingIndicator(size = 20.dp)
                    Spacer(Modifier.width(8.dp))
                }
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
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            modifier = Modifier.background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh, CircleShape)
                .padding(horizontal = 12.dp, vertical = 8.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
            maxLines = 1,
        )
    }
}
