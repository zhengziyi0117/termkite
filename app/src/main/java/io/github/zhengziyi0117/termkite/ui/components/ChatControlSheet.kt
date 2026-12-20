package io.github.zhengziyi0117.termkite.ui.components

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DataUsage
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Map
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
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
import androidx.compose.ui.graphics.luminance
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
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

/**
 * Clean, well-organized M3E bottom sheet replacing the cluttered top-right DropdownMenu
 * inside an AI chat conversation. All rows align strictly on the unified
 * 14dp horizontal padding + 36dp circular badge + 12dp gap grid.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatControlSheet(
    agentName: String,
    sessionTitle: String,
    sessionSummary: String = "",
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
    canPickModel: Boolean,
    canPickOptions: Boolean,
    canResume: Boolean,
    onOpenModelPicker: () -> Unit,
    onOpenModeControl: () -> Unit,
    onOpenContextUsage: () -> Unit,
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
    val isDark = cs.background.luminance() < 0.5f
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
                    size = 36.dp,
                    isAgent = true,
                    isDark = isDark,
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
                    if (cleanSummary.isNotEmpty() && cleanSummary != displayTitle) {
                        Text(
                            text = cleanSummary,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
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

            // 3 compact quick-status cards (Model / Mode / Usage)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (canPickModel) QuickStatusTile(
                    icon = Icons.Rounded.Tune,
                    iconTint = cs.primary,
                    label = localized.getString(R.string.ai_model),
                    value = modelSummary.ifBlank { localized.getString(R.string.ai_default) },
                    onClick = {
                        onDismiss()
                        onOpenModelPicker()
                    },
                    modifier = Modifier.weight(1f),
                )
                if (canPickOptions) QuickStatusTile(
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
                    icon = Icons.Rounded.DataUsage,
                    iconTint = SemanticColors.Emerald,
                    label = localized.getString(R.string.ai_quota),
                    value = usageSummary,
                    onClick = {
                        onDismiss()
                        onOpenContextUsage()
                    },
                    modifier = Modifier.weight(1f),
                )
            }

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
                    icon = Icons.Rounded.Code,
                    badgeBg = cs.primaryContainer,
                    badgeTint = cs.onPrimaryContainer,
                    title = localized.getString(R.string.ai_commands_and_skills_790fec),
                    subtitle = localized.getString(R.string.ai_browse_slash_commands_and_skills),
                    shape = groupedItemShape(idx++, toolCount),
                    onClick = {
                        onDismiss()
                        onOpenSlashCommands()
                    },
                )
                if (showActivitiesRow) {
                    ControlSheetRow(
                        icon = Icons.Rounded.Hub,
                        badgeBg = if (runningActivities > 0) {
                            cs.tertiaryContainer
                        } else if (isDark) {
                            SemanticColors.IndigoDarkBg
                        } else {
                            SemanticColors.IndigoLightBg
                        },
                        badgeTint = if (runningActivities > 0) cs.onTertiaryContainer else SemanticColors.Indigo,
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
                    icon = Icons.Rounded.Description,
                    badgeBg = if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg,
                    badgeTint = SemanticColors.Amber,
                    title = localized.getString(R.string.ai_workspace_changes_diff),
                    subtitle = localized.getString(R.string.ai_view_git_changes_in_the_current_folder),
                    shape = groupedItemShape(idx++, toolCount),
                    onClick = {
                        onDismiss()
                        onOpenGitDiff()
                    },
                )
                if (canResume) ControlSheetRow(
                    icon = Icons.Rounded.History,
                    badgeBg = if (isDark) SemanticColors.IndigoDarkBg else SemanticColors.IndigoLightBg,
                    badgeTint = SemanticColors.Indigo,
                    title = localized.getString(R.string.ai_resume_a_previous_session),
                    subtitle = localized.getString(R.string.ai_switch_to_or_resume_an_earlier_chat_in_this_project),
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
                ControlSheetRow(
                    icon = if (connected) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                    badgeBg = when {
                        reconnecting -> if (isDark) SemanticColors.AmberDarkBg else SemanticColors.AmberLightBg
                        connected -> if (isDark) SemanticColors.EmeraldDarkBg else SemanticColors.EmeraldLightBg
                        else -> cs.errorContainer
                    },
                    badgeTint = when {
                        reconnecting -> SemanticColors.Amber
                        connected -> SemanticColors.Emerald
                        else -> cs.onErrorContainer
                    },
                    title = hostLabel.ifBlank { localized.getString(R.string.ai_ssh_host) },
                    subtitle = when {
                        reconnecting -> localized.getString(R.string.ai_reconnecting_e8d087, hostAddress)
                        connected -> localized.getString(R.string.ai_ssh_connected_tap_to_reconnect, hostAddress)
                        else -> localized.getString(R.string.ai_ssh_disconnected_tap_to_reconnect)
                    },
                    shape = groupedItemShape(0, 3),
                    onClick = {
                        onDismiss()
                        onReconnectHost()
                    },
                )
                ControlSheetRow(
                    icon = Icons.Rounded.FolderOpen,
                    badgeBg = cs.secondaryContainer,
                    badgeTint = cs.onSecondaryContainer,
                    title = localized.getString(R.string.ai_browse_host_files),
                    subtitle = localized.getString(R.string.ai_open_sftp_files_on_this_host),
                    shape = groupedItemShape(1, 3),
                    onClick = {
                        onDismiss()
                        onOpenHostFiles()
                    },
                )
                ControlSheetRow(
                    icon = Icons.Rounded.Terminal,
                    badgeBg = if (isDark) SemanticColors.VioletDarkBg else SemanticColors.VioletLightBg,
                    badgeTint = SemanticColors.Violet,
                    title = localized.getString(R.string.ai_open_project_terminal),
                    subtitle = localized.getString(R.string.ai_open_a_new_ssh_terminal_in_the_project_folder),
                    shape = groupedItemShape(2, 3),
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
                badgeBg = cs.errorContainer,
                badgeTint = cs.onErrorContainer,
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
    iconTint: Color,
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
                    maxLines = 1,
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
private fun ControlSheetRow(
    icon: ImageVector,
    badgeBg: Color,
    badgeTint: Color,
    title: String,
    subtitle: String,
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
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(badgeBg),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = badgeTint,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = titleColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = cs.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
