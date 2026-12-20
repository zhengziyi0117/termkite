package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.StopCircle
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.nativecore.BackgroundActivityDto
import androidx.compose.ui.platform.LocalResources
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

private val UUID_RE = Regex(
    """^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$""",
)

internal fun isDelegatedActivityTool(toolName: String): Boolean =
    toolName.trim().lowercase() in DELEGATED_ACTIVITY_TOOLS

private val DELEGATED_ACTIVITY_TOOLS = setOf(
    "invoke_subagent",
    "agent",
    "task",
    "dispatch_agent",
    "spawn_agent",
    "subagent",
    "swarm",
    "schedule",
    "run_workflow",
)

/**
 * Compact strip beneath the sticky header showing active or recently completed subagents and background tasks.
 */
@Composable
fun ActiveBackgroundActivityStrip(
    activities: List<BackgroundActivityDto>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val localized = LocalResources.current
    if (activities.isEmpty()) return
    val cs = MaterialTheme.colorScheme

    val runningActivities = remember(activities) { activities.filter { it.status == "running" } }
    val isRunning = runningActivities.isNotEmpty()
    val hasRunningSubagent = runningActivities.any { it.kind == "subagent" || it.kind == "swarm" }
    val hasAnySubagent = activities.any { it.kind == "subagent" || it.kind == "swarm" }

    val headline: String
    val subtitleText: String?
    val trailingBadge: String?
    if (isRunning) {
        val subagentCount = runningActivities.count { it.kind == "subagent" || it.kind == "swarm" }
        val taskCount = runningActivities.size - subagentCount
        headline = when {
            subagentCount > 0 && taskCount > 0 -> localized.getString(R.string.ai_subagents_background_tasks_running, subagentCount, taskCount)
            subagentCount > 1 -> localized.getString(R.string.ai_subagents_running, subagentCount)
            runningActivities.size == 1 -> {
                val only = runningActivities.first()
                val label = activityVisualMeta(only.kind, cs.primary).second
                "$label · ${only.title.ifBlank { only.id }}"
            }
            taskCount > 1 -> localized.getString(R.string.ai_background_tasks_running, taskCount)
            else -> localized.getString(R.string.ai_background_task, runningActivities.first().let { it.title.ifBlank { it.id } })
        }
        subtitleText = if (runningActivities.size == 1) {
            runningActivities.first().subtitle.takeIf { it.isNotBlank() }
        } else null
        trailingBadge = if (activities.size > runningActivities.size) {
            localized.getString(R.string.ai_total, activities.size)
        } else null
    } else if (activities.size == 1) {
        val only = activities.first()
        val label = activityVisualMeta(only.kind, cs.primary).second
        headline = "$label · ${only.title.ifBlank { only.id }}"
        subtitleText = null
        trailingBadge = when (only.status) {
            "error" -> localized.getString(R.string.ai_failed)
            "killed" -> localized.getString(R.string.ai_stopped)
            else -> localized.getString(R.string.ai_completed)
        }
    } else {
        headline = localized.getString(R.string.ai_subagents_background_tasks)
        subtitleText = null
        trailingBadge = localized.getString(R.string.ai_activities, activities.size)
    }

    val containerColor = when {
        isRunning && hasRunningSubagent -> cs.tertiaryContainer.copy(alpha = 0.86f)
        isRunning -> cs.secondaryContainer.copy(alpha = 0.78f)
        else -> cs.surfaceContainerHigh
    }
    val contentColor = when {
        isRunning && hasRunningSubagent -> cs.onTertiaryContainer
        isRunning -> cs.onSecondaryContainer
        else -> cs.onSurface
    }
    val singleStatusError = !isRunning && activities.size == 1 && activities.first().status == "error"

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = containerColor,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (isRunning) {
                CircularProgressIndicator(
                    modifier = Modifier.size(14.dp),
                    strokeWidth = 2.dp,
                    color = if (hasRunningSubagent) cs.tertiary else cs.primary,
                )
            } else {
                Icon(
                    imageVector = if (hasAnySubagent) Icons.Rounded.Hub else Icons.Rounded.Terminal,
                    contentDescription = null,
                    tint = if (hasAnySubagent) SemanticColors.Violet else cs.primary,
                    modifier = Modifier.size(15.dp),
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = headline,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = contentColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitleText != null) {
                    Text(
                        text = subtitleText,
                        fontSize = 10.5.sp,
                        color = contentColor.copy(alpha = 0.76f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailingBadge != null) {
                Text(
                    text = trailingBadge,
                    fontFamily = if (isRunning) FontFamily.Monospace else FontFamily.Default,
                    fontSize = 10.5.sp,
                    fontWeight = if (singleStatusError) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (singleStatusError) cs.error else contentColor.copy(alpha = 0.78f),
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = localized.getString(R.string.ai_view_background_tasks_and_subagents),
                tint = contentColor.copy(alpha = 0.75f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackgroundActivitySheet(
    activities: List<BackgroundActivityDto>,
    codeFont: FontFamily,
    canOpenSubagent: Boolean = false,
    canAskAi: Boolean = false,
    onDismiss: () -> Unit,
    onOpenLogFile: (String) -> Unit,
    onOpenSubagentSession: (id: String, title: String) -> Unit = { _, _ -> },
    onAskAiAboutActivity: (String) -> Unit = {},
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var filter by remember { mutableStateOf("all") }

    val runningCount = remember(activities) { activities.count { it.status == "running" } }
    val hasSubagents = remember(activities) { activities.any { it.kind == "subagent" || it.kind == "swarm" } }
    val hasTasks = remember(activities) { activities.any { it.kind != "subagent" && it.kind != "swarm" } }

    val filtered = remember(activities, filter) {
        when (filter) {
            "running" -> activities.filter { it.status == "running" }
            "subagent" -> activities.filter { it.kind == "subagent" || it.kind == "swarm" }
            "task" -> activities.filter { it.kind != "subagent" && it.kind != "swarm" }
            else -> activities
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Pixel-aligned header (14dp padding + 36dp badge + 12dp gap)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp),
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
                        Icons.Rounded.Hub,
                        contentDescription = null,
                        tint = cs.onPrimaryContainer,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(localized.getString(R.string.ai_subagents_and_background_tasks), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (runningCount > 0) {
                            localized.getString(R.string.ai_running_total, runningCount, activities.size)
                        } else {
                            localized.getString(R.string.ai_activities_all_finished, activities.size)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }
            }

            if (hasSubagents && hasTasks || runningCount > 0) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val chips = buildList {
                        add("all" to localized.getString(R.string.ai_all_f3c07c, activities.size))
                        if (runningCount > 0) add("running" to localized.getString(R.string.ai_running_c219ea, runningCount))
                        if (hasSubagents) add("subagent" to "Subagents")
                        if (hasTasks) add("task" to localized.getString(R.string.ai_background_tasks))
                    }
                    chips.forEach { (key, label) ->
                        val selected = filter == key
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (selected) cs.primaryContainer else cs.surfaceContainerHigh)
                                .clickable { filter = key }
                                .padding(horizontal = 11.dp, vertical = 5.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = localized.getString(R.string.ai_no_activities_match_this_filter),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                ) {
                    itemsIndexed(filtered, key = { idx, a -> "${a.id}_$idx" }) { idx, act ->
                        BackgroundActivityRow(
                            activity = act,
                            shape = groupedItemShape(idx, filtered.size),
                            codeFont = codeFont,
                            canOpenSubagent = canOpenSubagent,
                            canAskAi = canAskAi,
                            onOpenLogFile = { path ->
                                onDismiss()
                                onOpenLogFile(path)
                            },
                            onOpenSubagentSession = { id, title ->
                                onDismiss()
                                onOpenSubagentSession(id, title)
                            },
                            onAskAiAboutActivity = { prompt ->
                                onDismiss()
                                onAskAiAboutActivity(prompt)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackgroundActivityRow(
    activity: BackgroundActivityDto,
    shape: androidx.compose.ui.graphics.Shape,
    codeFont: FontFamily,
    canOpenSubagent: Boolean,
    canAskAi: Boolean,
    onOpenLogFile: (String) -> Unit,
    onOpenSubagentSession: (id: String, title: String) -> Unit,
    onAskAiAboutActivity: (String) -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var expanded by remember(activity.id) { mutableStateOf(false) }
    var copiedId by remember(activity.id) { mutableStateOf(false) }
    val isRunning = activity.status == "running"
    val canExpand = activity.outputPreview.isNotBlank() || activity.id.isNotBlank() || activity.logPath.isNotBlank()
    val showOpenSubagent = canOpenSubagent && activity.kind == "subagent" && UUID_RE.matches(activity.id)
    val showAskActions = canAskAi && isRunning && activity.id.isNotBlank()

    LaunchedEffect(copiedId) {
        if (copiedId) {
            delay(1_800)
            copiedId = false
        }
    }

    val (kindIcon, kindLabel, kindAccent) = activityVisualMeta(activity.kind, cs.primary)
    val (statusLabel, statusColor) = when (activity.status) {
        "running" -> localized.getString(R.string.ai_running) to SemanticColors.Emerald
        "error" -> localized.getString(R.string.ai_failed) to cs.error
        "killed" -> localized.getString(R.string.ai_stopped) to cs.onSurfaceVariant
        else -> localized.getString(R.string.ai_completed) to cs.primary
    }

    ExpressiveGroupedRow(
        shape = shape,
        containerColor = if (isRunning) cs.surfaceContainerHigh else cs.surfaceContainer,
        onClick = {
            if (canExpand) expanded = !expanded
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier.size(36.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(kindAccent.copy(alpha = 0.14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = kindIcon,
                            contentDescription = null,
                            tint = kindAccent,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    if (isRunning) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(36.dp),
                            strokeWidth = 2.dp,
                            color = kindAccent,
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = activity.title.ifBlank { activity.id },
                        style = MaterialTheme.typography.titleSmall,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = kindLabel,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Medium,
                            color = kindAccent,
                        )
                        Text("·", fontSize = 10.5.sp, color = cs.onSurfaceVariant)
                        Text(
                            text = statusLabel,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = statusColor,
                        )
                        if (activity.updatedAt.isNotBlank()) {
                            Text("·", fontSize = 10.5.sp, color = cs.onSurfaceVariant)
                            Text(
                                text = activity.updatedAt,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.5.sp,
                                color = cs.onSurfaceVariant,
                            )
                        }
                    }
                    if (activity.subtitle.isNotBlank()) {
                        Text(
                            text = activity.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                if (activity.logPath.isNotBlank()) {
                    Surface(
                        shape = CircleShape,
                        color = cs.primaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onOpenLogFile(activity.logPath) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Icon(
                                Icons.Rounded.Description,
                                contentDescription = null,
                                tint = cs.onPrimaryContainer,
                                modifier = Modifier.size(13.dp),
                            )
                            Text(
                                text = localized.getString(R.string.ai_log),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = cs.onPrimaryContainer,
                            )
                        }
                    }
                } else if (canExpand) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            AnimatedVisibility(visible = expanded && canExpand) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 48.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (activity.id.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = cs.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = localized.getString(R.string.ai_activity_id_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = cs.onSurfaceVariant,
                                )
                                Text(
                                    text = activity.id,
                                    fontFamily = codeFont,
                                    fontSize = 11.sp,
                                    color = cs.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f),
                                )
                                Surface(
                                    shape = CircleShape,
                                    color = if (copiedId) cs.primaryContainer else cs.surfaceContainerHigh,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            clipboard.setText(AnnotatedString(activity.id))
                                            copiedId = true
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (copiedId) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = localized.getString(R.string.ai_copy_activity_id),
                                            tint = if (copiedId) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                            modifier = Modifier.size(12.dp),
                                        )
                                        Text(
                                            text = if (copiedId) localized.getString(R.string.ai_activity_id_copied) else localized.getString(R.string.ai_copy),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (copiedId) cs.onPrimaryContainer else cs.onSurfaceVariant,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    if (activity.outputPreview.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = cs.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SelectionContainer {
                                Text(
                                    text = activity.outputPreview,
                                    fontFamily = codeFont,
                                    fontSize = 11.sp,
                                    lineHeight = 16.sp,
                                    color = cs.onSurfaceVariant,
                                    modifier = Modifier.padding(10.dp),
                                )
                            }
                        }
                    }

                    if (showOpenSubagent || showAskActions) {
                        val displayName = activity.title.ifBlank { activity.id }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (showOpenSubagent) {
                                Surface(
                                    shape = CircleShape,
                                    color = cs.primaryContainer,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable { onOpenSubagentSession(activity.id, displayName) },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.OpenInNew,
                                            contentDescription = null,
                                            tint = cs.onPrimaryContainer,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = localized.getString(R.string.ai_open_subagent_session),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = cs.onPrimaryContainer,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            if (showAskActions) {
                                Surface(
                                    shape = CircleShape,
                                    color = cs.secondaryContainer,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            onAskAiAboutActivity(
                                                localized.getString(R.string.ai_activity_prompt_check, displayName, activity.id),
                                            )
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.HelpOutline,
                                            contentDescription = null,
                                            tint = cs.onSecondaryContainer,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = localized.getString(R.string.ai_ask_ai_check_activity),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = cs.onSecondaryContainer,
                                            maxLines = 1,
                                        )
                                    }
                                }
                                Surface(
                                    shape = CircleShape,
                                    color = cs.errorContainer,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .clickable {
                                            onAskAiAboutActivity(
                                                localized.getString(R.string.ai_activity_prompt_stop, displayName, activity.id),
                                            )
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Icon(
                                            Icons.Rounded.StopCircle,
                                            contentDescription = null,
                                            tint = cs.onErrorContainer,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text(
                                            text = localized.getString(R.string.ai_ask_ai_stop_activity),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Medium,
                                            color = cs.onErrorContainer,
                                            maxLines = 1,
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
}

@Composable
private fun activityVisualMeta(kind: String, primary: Color): Triple<ImageVector, String, Color> = when (kind.lowercase()) {
    "subagent" -> Triple(Icons.Rounded.Hub, "Subagent", SemanticColors.Violet)
    "swarm" -> Triple(Icons.Rounded.Groups, "Swarm", SemanticColors.Indigo)
    "schedule" -> Triple(Icons.Rounded.Schedule, stringResource(R.string.ai_scheduled_tasks), SemanticColors.Amber)
    "workflow" -> Triple(Icons.Rounded.AccountTree, "Workflow", SemanticColors.Emerald)
    else -> Triple(Icons.Rounded.Terminal, stringResource(R.string.ai_background_tasks), primary)
}
