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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AiToolIconsTest {
    @Test
    fun delegatedCallsUseTheSameIconAsTheirActivities() {
        for (name in listOf("invoke_subagent", "Agent", "Task", "dispatch_agent", "spawn_agent", "subagent")) {
            assertEquals("subagent", delegatedActivityKind(name))
            assertEquals(Icons.Outlined.SmartToy, toolIcon(name, false))
        }
        assertEquals(Icons.Outlined.SmartToy, activityIcon("subagent"))
        assertEquals(Icons.Outlined.Terminal, activityIcon("task"))
        assertEquals(Icons.Outlined.Terminal, toolIcon("TaskOutput", false))
        assertNull(delegatedActivityKind("TaskOutput"))
        assertEquals(Icons.Outlined.Groups, toolIcon("swarm", false))
        assertEquals(Icons.Outlined.AccountTree, toolIcon(" RUN_WORKFLOW ", false))
        assertEquals(Icons.Outlined.Schedule, toolIcon("schedule", false))
    }

    @Test
    fun toolActionTakesPrecedenceOverTheFileHint() {
        assertEquals(Icons.Outlined.Search, toolIcon("grep", true))
        assertEquals(Icons.Outlined.Edit, toolIcon("apply_patch", true))
        assertEquals(Icons.Outlined.Terminal, toolIcon("exec_command", true))
        assertEquals(Icons.Outlined.Language, toolIcon("web_search", false))
        assertEquals(Icons.Outlined.Extension, toolIcon("mcp__custom", false))
        assertEquals(Icons.Outlined.Description, toolIcon("other", true))
        assertEquals(Icons.Outlined.Build, toolIcon("other", false))
    }
}
