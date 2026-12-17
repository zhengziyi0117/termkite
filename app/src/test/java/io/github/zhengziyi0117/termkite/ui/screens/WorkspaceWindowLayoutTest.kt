package io.github.zhengziyi0117.termkite.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkspaceWindowLayoutTest {
    @Test
    fun widthBoundariesSwitchNavigationAndHostColumnsIndependently() {
        val phone = workspaceWindowLayout(599, 800)
        val medium = workspaceWindowLayout(600, 800)
        val almostExpanded = workspaceWindowLayout(839, 800)
        val expanded = workspaceWindowLayout(840, 800)

        assertEquals(WorkspaceWindowLayout.COMPACT, phone)
        assertFalse(phone.showRail)
        assertEquals(1, phone.hostColumns)
        assertEquals(WorkspaceWindowLayout.MEDIUM, medium)
        assertTrue(medium.showRail)
        assertEquals(1, medium.hostColumns)
        assertEquals(medium, almostExpanded)
        assertEquals(WorkspaceWindowLayout.EXPANDED, expanded)
        assertTrue(expanded.showRail)
        assertEquals(2, expanded.hostColumns)
    }

    @Test
    fun shortLandscapeAndSplitScreenWindowsKeepCompactNavigation() {
        assertEquals(WorkspaceWindowLayout.COMPACT, workspaceWindowLayout(900, 479))
        assertEquals(WorkspaceWindowLayout.EXPANDED, workspaceWindowLayout(900, 480))
        assertEquals(WorkspaceWindowLayout.COMPACT, workspaceWindowLayout(420, 1000))
    }
}
