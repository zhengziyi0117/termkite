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
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.QuestionAnswer
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.AiPermissionMode
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSegmentedGroup
import io.github.zhengziyi0117.termkite.ui.components.RemoteDirectoryPickerSheet
import io.github.zhengziyi0117.termkite.ui.components.SegmentedOption

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun NewAiChatSheet(
    sessionId: Long,
    preferences: AppPreferences,
    sessionManager: SessionManager,
    initialAgent: String?,
    initialPermissionMode: AiPermissionMode?,
    initialCwd: String,
    recentCwds: List<String>,
    onDismiss: () -> Unit,
    onStart: (AiLaunchRequest) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedAgent by remember { mutableStateOf(initialAgent ?: preferences.defaultAiAgent) }
    var permissionMode by remember { mutableStateOf(initialPermissionMode ?: preferences.defaultAiPermissionMode) }
    var continueLast by remember { mutableStateOf(preferences.defaultAiContinueLast) }
    var cwd by remember { mutableStateOf(initialCwd) }
    var showDirPicker by remember { mutableStateOf(false) }
    var submitting by remember { mutableStateOf(false) }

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
                Text("新建对话", style = MaterialTheme.typography.titleLarge)
                Button(
                    enabled = !submitting && selectedAgent in setOf("agy", "claude", "codex", "cursor"),
                    shape = CircleShape,
                    onClick = {
                        if (submitting) return@Button
                        submitting = true
                        onStart(AiLaunchRequest(
                            harness = selectedAgent,
                            cwd = cwd.trim().ifBlank { "~" },
                            permissionMode = launchPermission(selectedAgent, permissionMode).name.lowercase(),
                            resumeSessionId = "",
                            continueLast = continueLast,
                        ))
                    },
                ) {
                    Text("启动")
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
                agents.forEach { (id, label, resId) ->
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
                                if (id == "cursor" && permissionMode == AiPermissionMode.AUTO) {
                                    permissionMode = AiPermissionMode.DEFAULT
                                }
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

            val modeOptions = if (selectedAgent == "cursor") {
                listOf(
                    SegmentedOption(AiPermissionMode.DEFAULT, "Agent", Icons.Rounded.Terminal),
                    SegmentedOption(AiPermissionMode.PLAN, "规划", Icons.Rounded.Map),
                    SegmentedOption(AiPermissionMode.ASK, "提问", Icons.Rounded.QuestionAnswer),
                    SegmentedOption(AiPermissionMode.YOLO, "YOLO", Icons.Rounded.Bolt),
                )
            } else {
                listOf(
                    SegmentedOption(AiPermissionMode.DEFAULT, "默认", Icons.Rounded.Security),
                    SegmentedOption(AiPermissionMode.AUTO, "自动", Icons.Rounded.AutoAwesome),
                    SegmentedOption(AiPermissionMode.PLAN, "规划", Icons.Rounded.Map),
                    SegmentedOption(AiPermissionMode.YOLO, "YOLO", Icons.Rounded.Bolt),
                )
            }
            ExpressiveSegmentedGroup(
                options = modeOptions,
                selected = launchPermission(selectedAgent, permissionMode),
                onSelect = { permissionMode = it },
            )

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
                            text = "项目目录",
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                        )
                        Text(
                            text = cwd.trim().ifBlank { "~（默认主目录）" },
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
                                contentDescription = "恢复默认目录",
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = "选择目录",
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

            if (selectedAgent == "agy" || selectedAgent == "claude" || selectedAgent == "codex" || selectedAgent == "cursor") {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = cs.surfaceContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { continueLast = !continueLast },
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
                                .background(cs.surfaceContainerHighest),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.History,
                                contentDescription = null,
                                tint = cs.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                        Text(
                            text = "续接上次会话",
                            style = MaterialTheme.typography.bodyMedium,
                            color = cs.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Switch(checked = continueLast, onCheckedChange = { continueLast = it })
                    }
                }
            }
        }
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
    onRetry: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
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
                text = "${session.label} 未检测到 AI 环境",
                style = MaterialTheme.typography.titleMedium,
                color = cs.onSurface,
            )
            Text(
                text = "请在远端安装 Python 3.8 或更高版本，并配置 agy、codex、claude 或 cursor-agent 中的任意一个，然后重新检测。",
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
                OutlinedButton(onClick = onRetry, shape = CircleShape) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("重测")
                }
        }
    }
}

private fun launchPermission(agent: String, mode: AiPermissionMode): AiPermissionMode {
    val allowed = if (agent == "cursor") {
        setOf(AiPermissionMode.DEFAULT, AiPermissionMode.PLAN, AiPermissionMode.ASK, AiPermissionMode.YOLO)
    } else {
        setOf(AiPermissionMode.DEFAULT, AiPermissionMode.AUTO, AiPermissionMode.PLAN, AiPermissionMode.YOLO)
    }
    return if (mode in allowed) mode else AiPermissionMode.DEFAULT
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
