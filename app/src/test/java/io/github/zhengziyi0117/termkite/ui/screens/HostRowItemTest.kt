package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

class HostRowItemTest {
    @Test fun secondaryActionsMoveToOverflowBeforeTheNameIsSqueezed() {
        // Cell widths exclude the two 16 dp screen margins.
        assertEquals(2, inlineHostActions(328.dp, 16.dp))
        assertEquals(1, inlineHostActions(327.dp, 16.dp))
        assertEquals(1, inlineHostActions(288.dp, 16.dp))
        assertEquals(0, inlineHostActions(288.dp, 28.dp))
        assertEquals(2, inlineHostActions(420.dp, 28.dp))
    }
}
