package io.github.zhengziyi0117.termkite.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.connectbot.terminal.ImeShortcutInputMode
import org.connectbot.terminal.ModifierManager

enum class ModifierKeyState {
    OFF,
    STICKY,
    LOCKED,
}

/**
 * Three-state sticky/locked modifier controller implementing termlib's [ModifierManager].
 *
 * Tap behavior per modifier:
 * - OFF -> STICKY (one-shot, cleared by [clearTransients])
 * - STICKY (within [doubleTapWindowMs]) -> LOCKED (persists across key presses)
 * - STICKY (after [doubleTapWindowMs]) -> OFF
 * - LOCKED -> OFF
 *
 * Long-press toggles LOCKED directly (OFF/STICKY -> LOCKED, LOCKED -> OFF).
 */
class TerminalModifierState(
    private val doubleTapWindowMs: Long = 350L,
    private val nowMs: () -> Long = { System.currentTimeMillis() },
) : ModifierManager {
    var ctrlState by mutableStateOf(ModifierKeyState.OFF)
        private set
    var altState by mutableStateOf(ModifierKeyState.OFF)
        private set
    var shiftState by mutableStateOf(ModifierKeyState.OFF)
        private set

    private var lastCtrlTapMs: Long = Long.MIN_VALUE / 4
    private var lastAltTapMs: Long = Long.MIN_VALUE / 4
    private var lastShiftTapMs: Long = Long.MIN_VALUE / 4

    override fun isCtrlActive(): Boolean = ctrlState != ModifierKeyState.OFF

    override fun isAltActive(): Boolean = altState != ModifierKeyState.OFF

    override fun isShiftActive(): Boolean = shiftState != ModifierKeyState.OFF

    override fun clearTransients() {
        if (ctrlState == ModifierKeyState.STICKY) ctrlState = ModifierKeyState.OFF
        if (altState == ModifierKeyState.STICKY) altState = ModifierKeyState.OFF
        if (shiftState == ModifierKeyState.STICKY) shiftState = ModifierKeyState.OFF
    }

    fun tapCtrl() {
        val (next, ts) = nextTapState(ctrlState, lastCtrlTapMs)
        ctrlState = next
        lastCtrlTapMs = ts
    }

    fun tapAlt() {
        val (next, ts) = nextTapState(altState, lastAltTapMs)
        altState = next
        lastAltTapMs = ts
    }

    fun tapShift() {
        val (next, ts) = nextTapState(shiftState, lastShiftTapMs)
        shiftState = next
        lastShiftTapMs = ts
    }

    fun longPressCtrl() {
        ctrlState = nextLongPressState(ctrlState)
        lastCtrlTapMs = Long.MIN_VALUE / 4
    }

    fun longPressAlt() {
        altState = nextLongPressState(altState)
        lastAltTapMs = Long.MIN_VALUE / 4
    }

    fun longPressShift() {
        shiftState = nextLongPressState(shiftState)
        lastShiftTapMs = Long.MIN_VALUE / 4
    }

    fun resetAll() {
        ctrlState = ModifierKeyState.OFF
        altState = ModifierKeyState.OFF
        shiftState = ModifierKeyState.OFF
    }

    /** VTermModifier bitmask matching libvterm: 1=Shift, 2=Alt, 4=Ctrl. */
    fun toVTermModifierMask(): Int =
        (if (isShiftActive()) 1 else 0) or
            (if (isAltActive()) 2 else 0) or
            (if (isCtrlActive()) 4 else 0)

    fun toImeShortcutInputMode(): ImeShortcutInputMode =
        if (isCtrlActive() || isAltActive()) {
            ImeShortcutInputMode.FORCE_ASCII
        } else {
            ImeShortcutInputMode.DISABLED
        }

    private fun nextTapState(current: ModifierKeyState, lastTapMs: Long): Pair<ModifierKeyState, Long> {
        val now = nowMs()
        return when (current) {
            ModifierKeyState.OFF -> ModifierKeyState.STICKY to now
            ModifierKeyState.STICKY -> {
                if (now - lastTapMs <= doubleTapWindowMs) {
                    ModifierKeyState.LOCKED to (Long.MIN_VALUE / 4)
                } else {
                    ModifierKeyState.OFF to (Long.MIN_VALUE / 4)
                }
            }
            ModifierKeyState.LOCKED -> ModifierKeyState.OFF to (Long.MIN_VALUE / 4)
        }
    }

    private fun nextLongPressState(current: ModifierKeyState): ModifierKeyState =
        if (current == ModifierKeyState.LOCKED) ModifierKeyState.OFF else ModifierKeyState.LOCKED
}
