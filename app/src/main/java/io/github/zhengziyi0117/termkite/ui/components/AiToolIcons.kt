package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.ui.graphics.vector.ImageVector

internal fun activityIcon(kind: String): ImageVector = when (kind.lowercase()) {
    "subagent" -> Icons.Outlined.SmartToy
    "swarm" -> Icons.Outlined.Groups
    "schedule" -> Icons.Outlined.Schedule
    "workflow" -> Icons.Outlined.AccountTree
    else -> Icons.Outlined.Terminal
}

// The CLI tool "Task" delegates to an agent. A daemon activity of kind "task" is a background command.
internal fun delegatedActivityKind(toolName: String): String? = when (toolName.trim().lowercase()) {
    "invoke_subagent", "agent", "task", "dispatch_agent", "spawn_agent", "subagent" -> "subagent"
    "swarm" -> "swarm"
    "schedule" -> "schedule"
    "run_workflow" -> "workflow"
    else -> null
}

internal fun toolIcon(name: String, hasFileLink: Boolean): ImageVector {
    delegatedActivityKind(name)?.let { return activityIcon(it) }
    val key = name.trim().lowercase()
    return when {
        "subagent" in key || "spawn_agent" in key -> activityIcon("subagent")
        "swarm" in key -> activityIcon("swarm")
        "workflow" in key -> activityIcon("workflow")
        "schedule" in key -> activityIcon("schedule")
        "manage_task" in key || "taskoutput" in key || "terminal" in key -> Icons.Outlined.Terminal
        "web" in key || "http" in key || "browser" in key || "fetch" in key -> Icons.Outlined.Language
        else -> when (toolCategory(key)) {
            ToolCategory.COMMAND -> Icons.Outlined.Terminal
            ToolCategory.EDIT, ToolCategory.WRITE -> Icons.Outlined.Edit
            ToolCategory.READ -> Icons.Outlined.Description
            ToolCategory.SEARCH -> Icons.Outlined.Search
            ToolCategory.GENERIC -> when {
                "mcp" in key -> Icons.Outlined.Extension
                hasFileLink || "file" in key || "view" in key -> Icons.Outlined.Description
                else -> Icons.Outlined.Build
            }
        }
    }
}
