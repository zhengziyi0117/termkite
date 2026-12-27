package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

internal enum class WorkspaceWindowLayout(val showRail: Boolean, val hostColumns: Int) {
    COMPACT(showRail = false, hostColumns = 1),
    MEDIUM(showRail = true, hostColumns = 1),
    EXPANDED(showRail = true, hostColumns = 2),
}

/** Use app-window bounds, rather than device size or orientation. Ignore the transient IME inset. */
internal fun workspaceWindowLayout(widthDp: Int, heightDp: Int): WorkspaceWindowLayout = when {
    // Keep the phone UI in short landscape windows and cramped split screen.
    heightDp < 480 -> WorkspaceWindowLayout.COMPACT
    widthDp >= 840 -> WorkspaceWindowLayout.EXPANDED
    widthDp >= 600 -> WorkspaceWindowLayout.MEDIUM
    else -> WorkspaceWindowLayout.COMPACT
}

internal data class WorkspaceDestination(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
    val selected: Boolean,
    val onClick: () -> Unit,
    val badgeCount: Int = 0,
    val badgeDot: Boolean = false,
)

@Composable
internal fun AdaptiveWorkspaceScaffold(
    layout: WorkspaceWindowLayout,
    destinations: List<WorkspaceDestination>,
    hideCompactNavigation: Boolean,
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxSize()) {
        if (layout.showRail) {
            NavigationRail(
                modifier = Modifier.fillMaxHeight(),
                containerColor = colors.surfaceContainerLow,
            ) {
                val itemColors = NavigationRailItemDefaults.colors(
                    selectedIconColor = colors.onPrimaryContainer,
                    selectedTextColor = colors.onSurface,
                    indicatorColor = colors.primaryContainer,
                    unselectedIconColor = colors.onSurfaceVariant,
                    unselectedTextColor = colors.onSurfaceVariant,
                )
                destinations.forEach { item ->
                    NavigationRailItem(
                        selected = item.selected,
                        onClick = item.onClick,
                        colors = itemColors,
                        icon = { DestinationIcon(item) },
                        label = { DestinationLabel(item) },
                    )
                }
            }
        }
        // Keep the route at the same composition location across window changes: changing the
        // surrounding navigation must not recreate the terminal view, editor, or conversation.
        Scaffold(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            containerColor = colors.background,
            bottomBar = {
                if (!layout.showRail && !hideCompactNavigation) {
                    NavigationBar(
                        containerColor = colors.surfaceContainerLow,
                        tonalElevation = 0.dp,
                    ) {
                        val itemColors = NavigationBarItemDefaults.colors(
                            selectedIconColor = colors.onPrimaryContainer,
                            selectedTextColor = colors.onSurface,
                            indicatorColor = colors.primaryContainer,
                            unselectedIconColor = colors.onSurfaceVariant,
                            unselectedTextColor = colors.onSurfaceVariant,
                        )
                        destinations.forEach { item ->
                            NavigationBarItem(
                                selected = item.selected,
                                onClick = item.onClick,
                                colors = itemColors,
                                icon = { DestinationIcon(item) },
                                label = { DestinationLabel(item) },
                            )
                        }
                    }
                }
            },
            content = content,
        )
    }
}

@Composable
private fun DestinationIcon(item: WorkspaceDestination) {
    BadgedBox(
        badge = {
            when {
                item.badgeCount > 0 -> Badge { Text(item.badgeCount.toString()) }
                item.badgeDot -> Badge()
                else -> Unit
            }
        },
    ) {
        Icon(if (item.selected) item.selectedIcon else item.icon, contentDescription = null)
    }
}

@Composable
private fun DestinationLabel(item: WorkspaceDestination) {
    Text(item.label, fontWeight = if (item.selected) FontWeight.SemiBold else FontWeight.Normal)
}
