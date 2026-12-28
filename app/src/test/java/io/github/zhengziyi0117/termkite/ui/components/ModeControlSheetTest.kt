package io.github.zhengziyi0117.termkite.ui.components

import io.github.zhengziyi0117.termkite.nativecore.SessionChoiceDto
import io.github.zhengziyi0117.termkite.nativecore.SessionOptionDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModeControlSheetTest {
    private fun option(vararg values: String) = SessionOptionDto(
        id = "mode", choices = values.map { SessionChoiceDto(it) },
    )

    @Test fun negotiatedChoiceTakesPrecedenceWhileCodexChangeIsPending() {
        val mode = option("default", "full")
        assertEquals("full", selectedModeValue(mode.copy(currentValue = "full"), "default"))
        assertNull(selectedModeValue(mode.copy(currentValue = "unsupported"), "default"))
    }

    @Test fun fallbackMatchesOnlyAnExactValueOrOneUnambiguousAlias() {
        assertEquals("bypass", selectedModeValue(option("default", "bypass"), "yolo"))
        assertNull(selectedModeValue(option("never", "bypass"), "yolo"))
        assertEquals("custom-1", selectedModeValue(option("custom-1", "custom-2"), "custom-1"))
        assertNull(selectedModeValue(option("custom-1"), "custom-2"))
        assertNull(selectedModeValue(option("default"), ""))
    }
}
