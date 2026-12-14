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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Hub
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors

/**
 * Compact live banner shown beneath the sticky header whenever >= 1 subagent or background task is running.
 */
@Composable
fun ActiveBackgroundActivityStrip(
    runningActivities: List<BackgroundActivityDto>,
    totalCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (runningActivities.isEmpty()) return
    val cs = MaterialTheme.colorScheme

    val subagentCount = runningActivities.count { it.kind == "subagent" || it.kind == "swarm" }
    val taskCount = runningActivities.size - subagentCount
    val headline = when {
        subagentCount > 0 && taskCount > 0 -> "$subagentCount 个 Subagent · $taskCount 个后台任务运行中"
        subagentCount > 1 -> "$subagentCount 个 Subagent 运行中"
        subagentCount == 1 -> "Subagent · ${runningActivities.first().title}"
        taskCount > 1 -> "$taskCount 个后台任务运行中"
        else -> "后台任务 · ${runningActivities.first().title}"
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.secondaryContainer.copy(alpha = 0.78f),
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
            CircularProgressIndicator(
                modifier = Modifier.size(14.dp),
                strokeWidth = 2.dp,
                color = cs.primary,
            )
            Text(
                text = headline,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = cs.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            if (totalCount > runningActivities.size) {
                Text(
                    text = "共 $totalCount",
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    color = cs.onSecondaryContainer.copy(alpha = 0.75f),
                )
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = "查看后台任务与子智能体",
                tint = cs.onSecondaryContainer.copy(alpha = 0.75f),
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
    onDismiss: () -> Unit,
    onOpenLogFile: (String) -> Unit,
) {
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
                    Text("Subagents 与后台任务", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (runningCount > 0) {
                            "$runningCount 项运行中 · 共 ${activities.size} 项记录"
                        } else {
                            "共 ${activities.size} 项记录 · 全部已结束"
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
                        add("all" to "全部 ${activities.size}")
                        if (runningCount > 0) add("running" to "运行中 $runningCount")
                        if (hasSubagents) add("subagent" to "Subagents")
                        if (hasTasks) add("task" to "后台任务")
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
                        text = "当前筛选下暂无活动记录",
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
                            onOpenLogFile = { path ->
                                onDismiss()
                                onOpenLogFile(path)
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
    onOpenLogFile: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    var expanded by remember(activity.id) { mutableStateOf(false) }
    val isRunning = activity.status == "running"

    val (kindIcon, kindLabel, kindAccent) = activityVisualMeta(activity.kind, cs.primary)
    val (statusLabel, statusColor) = when (activity.status) {
        "running" -> "运行中" to SemanticColors.Emerald
        "error" -> "失败" to cs.error
        "killed" -> "已终止" to cs.onSurfaceVariant
        else -> "已完成" to cs.primary
    }

    ExpressiveGroupedRow(
        shape = shape,
        containerColor = if (isRunning) cs.surfaceContainerHigh else cs.surfaceContainer,
        onClick = {
            if (activity.outputPreview.isNotBlank()) expanded = !expanded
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
                                text = "日志",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                color = cs.onPrimaryContainer,
                            )
                        }
                    }
                } else if (activity.outputPreview.isNotBlank()) {
                    Icon(
                        imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            AnimatedVisibility(visible = expanded && activity.outputPreview.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = cs.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 48.dp),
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
        }
    }
}

private fun activityVisualMeta(kind: String, primary: Color): Triple<ImageVector, String, Color> = when (kind.lowercase()) {
    "subagent" -> Triple(Icons.Rounded.Hub, "Subagent", SemanticColors.Violet)
    "swarm" -> Triple(Icons.Rounded.Groups, "Swarm", SemanticColors.Indigo)
    "schedule" -> Triple(Icons.Rounded.Schedule, "定时任务", SemanticColors.Amber)
    "workflow" -> Triple(Icons.Rounded.AccountTree, "Workflow", SemanticColors.Emerald)
    else -> Triple(Icons.Rounded.Terminal, "后台任务", primary)
}
