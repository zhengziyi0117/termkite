package io.github.zhengziyi0117.termkite.data

import org.connectbot.terminal.ImeShortcutInputMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalModifierStateTest {

    @Test
    fun singleTapStickyClearedByTransientsWhileDoubleTapLocksAndPersists() {
        var now = 1_000L
        val state = TerminalModifierState(doubleTapWindowMs = 350L, nowMs = { now })

        // OFF -> STICKY on first tap
        state.tapCtrl()
        assertEquals(ModifierKeyState.STICKY, state.ctrlState)
        assertTrue(state.isCtrlActive())
        assertEquals(4, state.toVTermModifierMask())
        assertEquals(ImeShortcutInputMode.FORCE_ASCII, state.toImeShortcutInputMode())

        // Consumed on key press
        state.clearTransients()
        assertEquals(ModifierKeyState.OFF, state.ctrlState)
        assertFalse(state.isCtrlActive())
        assertEquals(ImeShortcutInputMode.DISABLED, state.toImeShortcutInputMode())

        // Double tap within 350ms -> LOCKED
        state.tapCtrl()
        now += 180L
        state.tapCtrl()
        assertEquals(ModifierKeyState.LOCKED, state.ctrlState)
        assertTrue(state.isCtrlActive())

        // LOCKED survives clearTransients()
        state.clearTransients()
        assertEquals(ModifierKeyState.LOCKED, state.ctrlState)

        // Tap again turns OFF
        now += 100L
        state.tapCtrl()
        assertEquals(ModifierKeyState.OFF, state.ctrlState)
    }

    @Test
    fun slowSecondTapTogglesStickyBackToOff() {
        var now = 5_000L
        val state = TerminalModifierState(doubleTapWindowMs = 350L, nowMs = { now })

        state.tapAlt()
        assertEquals(ModifierKeyState.STICKY, state.altState)

        now += 500L
        state.tapAlt()
        assertEquals(ModifierKeyState.OFF, state.altState)
        assertFalse(state.isAltActive())
    }

    @Test
    fun longPressLocksAndCombinedMaskUsesVTermBits() {
        val state = TerminalModifierState()

        state.longPressShift()
        state.tapAlt()
        state.longPressCtrl()

        // 1 (Shift) | 2 (Alt) | 4 (Ctrl) = 7
        assertEquals(7, state.toVTermModifierMask())

        state.clearTransients()
        assertEquals(ModifierKeyState.LOCKED, state.shiftState)
        assertEquals(ModifierKeyState.OFF, state.altState)
        assertEquals(ModifierKeyState.LOCKED, state.ctrlState)
        // 1 (Shift) | 4 (Ctrl) = 5
        assertEquals(5, state.toVTermModifierMask())

        state.longPressCtrl()
        assertEquals(ModifierKeyState.OFF, state.ctrlState)
        state.resetAll()
        assertEquals(0, state.toVTermModifierMask())
    }
}
