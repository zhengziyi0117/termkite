package io.github.zhengziyi0117.termkite.ui.components

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DataUsage
import androidx.compose.material.icons.outlined.Difference
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.ManageAccounts
import androidx.compose.material.icons.outlined.PendingActions
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.AnnotatedString
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.SessionIdFormatter
import io.github.zhengziyi0117.termkite.nativecore.AiConsultDto

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatControlSheet(
    agentName: String,
    sessionTitle: String,
    sessionSummary: String = "",
    sleeping: Boolean = false,
    consult: AiConsultDto? = null,
    hostLabel: String,
    hostAddress: String,
    connected: Boolean,
    reconnecting: Boolean,
    cwd: String,
    nativeSessionId: String = "",
    modelSummary: String,
    permissionMode: String,
    contextPercent: Int,
    quotaRemainingPercent: Int,
    totalActivities: Int,
    runningActivities: Int,
    onDismiss: () -> Unit,
    onReconnectHost: () -> Unit,
    modelPanelLabel: String?,
    canPickPermissions: Boolean,
    canResume: Boolean,
    onOpenModelPicker: () -> Unit,
    onOpenModeControl: () -> Unit,
    onOpenContextUsage: () -> Unit,
    onAccounts: (() -> Unit)?,
    onHandoff: (() -> Unit)?,
    onConsult: (() -> Unit)?,
    onOpenSlashCommands: () -> Unit,
    onOpenBackgroundActivities: () -> Unit,
    onOpenGitDiff: () -> Unit,
    onOpenResumeHistory: () -> Unit,
    onOpenHostFiles: () -> Unit,
    onOpenProjectTerminal: () -> Unit,
    onKillConversation: () -> Unit,
) {
    val localized = LocalResources.current
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val (permIcon, permLabel, permTint) = if (agentName.equals("codex", ignoreCase = true)) {
        codexAccessBadge(permissionMode)
    } else permissionModeShortBadge(permissionMode)

    val usageSummary = buildString {
        if (contextPercent >= 0) append("${contextPercent}%")
        if (quotaRemainingPercent >= 0) {
            if (isNotEmpty()) append(" · ")
            append(localized.getString(R.string.ai_left, quotaRemainingPercent))
        }
        if (isEmpty()) append(localized.getString(R.string.ai_view_details))
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header aligned to the same 14dp + 36dp + 12dp grid
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AgentBrandAvatar(
                    agentKind = agentName,
                    size = 30.dp,
                    isAgent = true,
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    val displayTitle = stripLeadingHarnessPrefix(sessionTitle, agentName).ifBlank { localized.getString(R.string.ai_current_session) }
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    val cleanSummary = sessionSummary.trim()
                    if (sleeping) {
                        Text(
                            localized.getString(R.string.bot_sleeping),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary,
                        )
                    }
                    if (cleanSummary.isNotEmpty() && cleanSummary != displayTitle) {
                        Text(
                            text = cleanSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = if (sleeping) Int.MAX_VALUE else 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (consult != null) {
                        Text(
                            text = localized.getString(consultStatusLabel(consult.status)),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.primary,
                        )
                        Text(
                            text = localized.getString(R.string.bot_consult_ids, consult.peerId, consult.id),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    if (cwd.isNotBlank()) {
                        Text(
                            text = cwd,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            color = cs.onSurfaceVariant.copy(alpha = 0.85f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (nativeSessionId.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Surface(
                            shape = CircleShape,
                            color = cs.surfaceContainerHigh,
                            modifier = Modifier
                                .defaultMinSize(minHeight = 32.dp)
                                .clip(CircleShape)
                                .clickable {
                                    clipboard.setText(AnnotatedString(nativeSessionId))
                                    Toast.makeText(
                                        context,
                                        localized.getString(R.string.ai_session_id_copied),
                                        Toast.LENGTH_SHORT,
                                    ).show()
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    text = SessionIdFormatter.shorten(nativeSessionId),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = localized.getString(R.string.ai_copy_session_id),
                                    tint = cs.onSurfaceVariant,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                    }
                }
            }

            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (modelPanelLabel != null) QuickStatusTile(
                    icon = Icons.Outlined.Tune,
                    label = modelPanelLabel,
                    value = modelSummary.ifBlank { localized.getString(R.string.ai_default) },
                    onClick = {
                        onDismiss()
                        onOpenModelPicker()
                    },
                    modifier = Modifier.weight(1f),
                )
                if (canPickPermissions) QuickStatusTile(
                    icon = permIcon,
                    iconTint = permTint,
                    label = localized.getString(R.string.ai_permissions),
                    value = permLabel,
                    onClick = {
                        onDismiss()
                        onOpenModeControl()
                    },
                    modifier = Modifier.weight(1f),
                )
                QuickStatusTile(
                    icon = Icons.Outlined.DataUsage,
                    label = localized.getString(R.string.ai_quota),
                    value = usageSummary,
                    onClick = {
                        onDismiss()
                        onOpenContextUsage()
                    },
                    modifier = Modifier.weight(1f),
                )
            }

            if (onHandoff != null) CollaborationActions(onHandoff, onConsult, onDismiss)

            // Section 1: Session tools
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                Text(
                    text = localized.getString(R.string.ai_session_tools),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, bottom = 4.dp),
                )
                val showActivitiesRow = totalActivities > 0
                val toolCount = 2 + (if (showActivitiesRow) 1 else 0) + (if (canResume) 1 else 0)
                var idx = 0
                ControlSheetRow(
                    icon = Icons.Outlined.Code,
                    title = localized.getString(R.string.ai_commands_and_skills_790fec),
                    shape = groupedItemShape(idx++, toolCount),
                    onClick = {
                        onDismiss()
                        onOpenSlashCommands()
                    },
                )
                if (showActivitiesRow) {
                    ControlSheetRow(
                        icon = Icons.Outlined.PendingActions,
                        title = localized.getString(R.string.ai_subagents_background_tasks),
                        subtitle = if (runningActivities > 0) {
                            localized.getString(R.string.ai_running_total_77af22, runningActivities, totalActivities)
                        } else {
                            localized.getString(R.string.ai_activities, totalActivities)
                        },
                        shape = groupedItemShape(idx++, toolCount),
                        onClick = {
                            onDismiss()
                            onOpenBackgroundActivities()
                        },
                    )
                }
                ControlSheetRow(
                    icon = Icons.Outlined.Difference,
                    title = localized.getString(R.string.ai_workspace_changes_diff),
                    shape = groupedItemShape(idx++, toolCount),
                    onClick = {
                        onDismiss()
                        onOpenGitDiff()
                    },
                )
                if (canResume) ControlSheetRow(
                    icon = Icons.Outlined.History,
                    title = localized.getString(R.string.ai_resume_a_previous_session),
                    shape = groupedItemShape(idx, toolCount),
                    onClick = {
                        onDismiss()
                        onOpenResumeHistory()
                    },
                )
            }

            // Section 2: Host & Connection shortcuts
            Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                Text(
                    text = localized.getString(R.string.ai_host_and_connection),
                    style = MaterialTheme.typography.labelMedium,
                    color = cs.onSurfaceVariant,
                    modifier = Modifier.padding(start = 14.dp, bottom = 4.dp),
                )
                val count = if (onAccounts != null) 4 else 3
                if (onAccounts != null) ControlSheetRow(
                    icon = Icons.Outlined.ManageAccounts,
                    title = localized.getString(R.string.accounts_title),
                    shape = groupedItemShape(0, count),
                    onClick = { onDismiss(); onAccounts() },
                )
                ControlSheetRow(
                    icon = if (connected) Icons.Outlined.CloudDone else Icons.Outlined.CloudOff,
                    iconTint = if (!connected && !reconnecting) cs.error else cs.onSurfaceVariant,
                    title = hostLabel.ifBlank { localized.getString(R.string.ai_ssh_host) },
                    subtitle = when {
                        reconnecting -> localized.getString(R.string.ai_reconnecting_e8d087, hostAddress)
                        connected -> localized.getString(R.string.ai_ssh_connected_tap_to_reconnect, hostAddress)
                        else -> localized.getString(R.string.ai_ssh_disconnected_tap_to_reconnect)
                    },
                    shape = groupedItemShape(count - 3, count),
                    onClick = {
                        onDismiss()
                        onReconnectHost()
                    },
                )
                ControlSheetRow(
                    icon = Icons.Outlined.FolderOpen,
                    title = localized.getString(R.string.ai_browse_host_files),
                    shape = groupedItemShape(count - 2, count),
                    onClick = {
                        onDismiss()
                        onOpenHostFiles()
                    },
                )
                ControlSheetRow(
                    icon = Icons.Outlined.Terminal,
                    title = localized.getString(R.string.ai_open_project_terminal),
                    shape = groupedItemShape(count - 1, count),
                    onClick = {
                        onDismiss()
                        onOpenProjectTerminal()
                    },
                )
            }

            Spacer(Modifier.height(2.dp))

            // Danger action
            ControlSheetRow(
                icon = Icons.Rounded.DeleteOutline,
                iconTint = cs.error,
                title = localized.getString(R.string.ai_end_chat),
                titleColor = cs.error,
                subtitle = localized.getString(R.string.ai_stop_the_current_ai_session_process),
                shape = RoundedCornerShape(ExpressiveTokens.GroupOuterRadius),
                containerColor = cs.errorContainer.copy(alpha = 0.22f),
                onClick = {
                    onDismiss()
                    onKillConversation()
                },
            )
        }
    }
}

@Composable
private fun QuickStatusTile(
    icon: ImageVector,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    label: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = cs.surfaceContainerHigh,
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick),
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun ControlSheetRow(
    icon: ImageVector,
    iconTint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    title: String,
    subtitle: String? = null,
    shape: Shape,
    onClick: () -> Unit,
    titleColor: Color = MaterialTheme.colorScheme.onSurface,
    containerColor: Color = MaterialTheme.colorScheme.surfaceContainer,
) {
    val cs = MaterialTheme.colorScheme
    ExpressiveGroupedRow(
        shape = shape,
        containerColor = containerColor,
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ListLeadingIcon(icon, iconTint)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = titleColor,
                )
                if (subtitle != null) Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = cs.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(18.dp),
            )
        }
    }
}
