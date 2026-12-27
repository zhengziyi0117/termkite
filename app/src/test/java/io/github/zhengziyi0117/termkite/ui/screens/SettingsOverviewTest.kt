package io.github.zhengziyi0117.termkite.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsOverviewTest {
    @Test
    fun everyPageHasOneEntryWithADistinctIcon() {
        val pages = settingsGroups.flatten()
        assertEquals(SettingsPage.entries.toList(), pages)
        assertEquals(pages.size, pages.map { it.icon }.distinct().size)
    }

    @Test
    fun fontSizeKeepsHalfStepsInTheOverviewAndSlider() {
        assertEquals("8.5", terminalSizeLabel(8.5f))
        assertEquals("13.5", terminalSizeLabel(13.5f))
        assertEquals("24", terminalSizeLabel(24f))
    }
}
