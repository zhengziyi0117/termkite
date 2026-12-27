package io.github.zhengziyi0117.termkite.ui.components

import io.github.zhengziyi0117.termkite.nativecore.HistorySessionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryChoicesTest {
    private val project = HistorySessionDto("Thread-42", "Release notes", "/work/App/")
    private val other = HistorySessionDto("other", "Thread-42 release notes", "/archive")
    private val history = listOf(other, project, HistorySessionDto(title = "No ID"))

    @Test
    fun searchesTitleFolderAndIdAndPrefersTheExactIdWithoutChangingItsFolder() {
        assertEquals(listOf(other, project), historyChoices(history, "NOTES", "/work", false).matches)
        assertEquals(listOf(project), historyChoices(history, "app", "/work", false).matches)
        assertEquals(listOf(project), historyChoices(history, "thread-4", "/work/App", true).matches)
        val exact = historyChoices(history, "  Thread-42  ", "/archive", false)
        assertEquals(listOf(project, other), exact.matches)
        assertNull(exact.manual)
    }

    @Test
    fun hiddenIdCannotBeResubmittedInAnotherProjectUsingTheManualAction() {
        val choices = historyChoices(history, project.id, "/archive/", true)
        assertEquals(listOf(other), choices.matches)
        assertNull(choices.manual)
        val root = HistorySessionDto(id = "root", cwd = "/")
        assertEquals(listOf(root), historyChoices(history + root, "", "/", true).matches)
    }

    @Test
    fun unlistedOpaqueIdUsesTheChosenFolderEvenIfHistoryIsUnavailable() {
        val id = "alpha:AbC_4-21"
        val result = historyChoices(emptyList(), "  $id\n", "/my repo", true)
        assertTrue(result.matches.isEmpty())
        assertEquals(HistorySessionDto(id = id, cwd = "/my repo"), result.manual)
        assertNull(historyChoices(emptyList(), id, "", false).manual)
    }

    @Test
    fun rejectsBlankMultilineOrOversizedManualIdsBeforeLaunching() {
        for (invalid in listOf("  ", "a\nb", "a\tb", "a\u0000b", "x".repeat(1025), "界".repeat(342))) {
            assertNull(historyChoices(emptyList(), invalid, "~", false).manual)
        }
        val boundary = "x".repeat(1024)
        assertEquals(boundary, historyChoices(emptyList(), boundary, "~", false).manual?.id)
    }
}
