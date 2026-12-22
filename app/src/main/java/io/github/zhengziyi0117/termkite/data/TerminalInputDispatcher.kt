package io.github.zhengziyi0117.termkite.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.VTermKey
import java.text.Normalizer

/**
 * TermKite-owned Compose mode buffer for Chinese Pinyin and voice input, replacing `termlib`'s
 * internal `ComposeMode` class while staying strictly on public `termlib` APIs.
 */
class TerminalComposeBuffer {
    var isActive: Boolean by mutableStateOf(false)
        private set

    var buffer: String by mutableStateOf("")
        private set

    fun activate() {
        buffer = ""
        isActive = true
    }

    fun deactivate() {
        buffer = ""
        isActive = false
    }

    fun appendText(text: String) {
        if (isActive && text.isNotEmpty()) {
            buffer += text
        }
    }

    fun deleteLastCodePoint(): Boolean {
        if (!isActive || buffer.isEmpty()) return false
        val cp = Character.codePointBefore(buffer, buffer.length)
        buffer = buffer.substring(0, buffer.length - Character.charCount(cp))
        return true
    }

    fun commit(): String? {
        if (!isActive || buffer.isEmpty()) return null
        val flushed = buffer
        buffer = ""
        return flushed
    }

    fun cancel() {
        if (isActive) {
            buffer = ""
        }
    }
}

/**
 * Thin keyboard/IME input dispatcher targeting only public [TerminalEmulator] and [VTermKey] APIs.
 */
class TerminalInputDispatcher(
    private val onDispatchKey: (modifiers: Int, key: Int) -> Unit,
    private val onDispatchCharacter: (modifiers: Int, codePoint: Int) -> Unit,
    private val modifierState: TerminalModifierState,
    val composeBuffer: TerminalComposeBuffer = TerminalComposeBuffer(),
    private val clearSelection: () -> Unit = {},
) {
    constructor(
        emulator: TerminalEmulator,
        modifierState: TerminalModifierState,
        composeBuffer: TerminalComposeBuffer = TerminalComposeBuffer(),
        clearSelection: () -> Unit = {},
    ) : this(
        onDispatchKey = { mods, key -> runCatching { emulator.dispatchKey(mods, key) } },
        onDispatchCharacter = { mods, cp -> runCatching { emulator.dispatchCharacter(mods, cp) } },
        modifierState = modifierState,
        composeBuffer = composeBuffer,
        clearSelection = clearSelection,
    )
    fun hasShortcutModifiers(): Boolean = modifierState.isCtrlActive() || modifierState.isAltActive()

    fun isShiftActive(): Boolean = modifierState.isShiftActive()

    fun dispatchTextInput(text: String) {
        if (text.isEmpty()) return
        val normalized = normalizeNfc(text)
        if (composeBuffer.isActive && !hasShortcutModifiers()) {
            composeBuffer.appendText(normalized)
            return
        }
        if (composeBuffer.isActive) {
            val flushed = composeBuffer.commit()
            if (!flushed.isNullOrEmpty()) {
                sendNormalizedText(flushed, normalizeCr = true, overrideMods = 0, clearModifiers = false)
            }
        }
        sendNormalizedText(normalized, normalizeCr = false)
    }

    fun dispatchCommittedText(text: String) {
        if (text.isEmpty()) return
        val normalized = normalizeNfc(text)
        if (composeBuffer.isActive && hasShortcutModifiers()) {
            val flushed = composeBuffer.commit()
            if (!flushed.isNullOrEmpty()) {
                sendNormalizedText(flushed, normalizeCr = true, overrideMods = 0, clearModifiers = false)
            }
        }
        sendNormalizedText(normalized, normalizeCr = true)
    }

    fun dispatchBackspace() {
        if (composeBuffer.deleteLastCodePoint()) return
        clearSelection()
        val mods = modifierState.toVTermModifierMask()
        onDispatchKey(mods, VTermKey.BACKSPACE)
        modifierState.clearTransients()
    }

    fun dispatchForwardDelete() {
        clearSelection()
        val mods = modifierState.toVTermModifierMask()
        onDispatchKey(mods, VTermKey.DEL)
        modifierState.clearTransients()
    }

    fun dispatchRawKey(
        keyCode: Int,
        unicodeChar: Int,
        baseUnicodeChar: Int,
        shiftPressed: Boolean,
        altPressed: Boolean,
        ctrlPressed: Boolean,
        isCombiningAccent: Boolean,
    ): Boolean {
        val shift = shiftPressed || modifierState.isShiftActive()
        val alt = altPressed || modifierState.isAltActive()
        val ctrl = ctrlPressed || modifierState.isCtrlActive()
        val mods = (if (shift) 1 else 0) or (if (alt) 2 else 0) or (if (ctrl) 4 else 0)

        if (composeBuffer.isActive) {
            when (keyCode) {
                KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER -> {
                    val flushed = composeBuffer.commit()
                    if (!flushed.isNullOrEmpty()) {
                        sendNormalizedText(flushed, normalizeCr = true, overrideMods = 0, clearModifiers = false)
                    }
                    clearSelection()
                    onDispatchKey(mods, VTermKey.ENTER)
                    modifierState.clearTransients()
                    return true
                }
                KEYCODE_ESCAPE -> {
                    if (composeBuffer.buffer.isNotEmpty()) {
                        composeBuffer.cancel()
                        return true
                    }
                }
                KEYCODE_DEL -> {
                    dispatchBackspace()
                    return true
                }
            }
        }

        val vtermKey = mapKeyCodeToVTermKey(keyCode)
        if (vtermKey != null) {
            clearSelection()
            onDispatchKey(mods, vtermKey)
            modifierState.clearTransients()
            return true
        }

        if (isCombiningAccent) return false
        val cp = if (ctrl || alt) baseUnicodeChar else unicodeChar
        if (cp <= 0) return false

        if (composeBuffer.isActive && !ctrl && !alt) {
            composeBuffer.appendText(String(Character.toChars(cp)))
            modifierState.clearTransients()
            return true
        }
        if (composeBuffer.isActive) {
            val flushed = composeBuffer.commit()
            if (!flushed.isNullOrEmpty()) {
                sendNormalizedText(flushed, normalizeCr = true, overrideMods = 0, clearModifiers = false)
            }
        }
        val dispatchMods = if (ctrl || alt) mods else 0
        clearSelection()
        onDispatchCharacter(dispatchMods, cp)
        modifierState.clearTransients()
        return true
    }

    private fun sendNormalizedText(
        text: String,
        normalizeCr: Boolean,
        overrideMods: Int? = null,
        clearModifiers: Boolean = true,
    ) {
        val rawMods = overrideMods ?: modifierState.toVTermModifierMask()
        val effectiveMods = if ((rawMods and 6) != 0) rawMods else 0
        clearSelection()
        var index = 0
        while (index < text.length) {
            val cp = text.codePointAt(index)
            if (cp == '\n'.code || (normalizeCr && cp == '\r'.code)) {
                onDispatchKey(effectiveMods, VTermKey.ENTER)
                if (cp == '\r'.code && index + 1 < text.length && text[index + 1] == '\n') {
                    index++
                }
            } else {
                onDispatchCharacter(effectiveMods, cp)
            }
            index += Character.charCount(cp)
        }
        if (clearModifiers) {
            modifierState.clearTransients()
        }
    }

    private fun normalizeNfc(text: String): String =
        if (Normalizer.isNormalized(text, Normalizer.Form.NFC)) {
            text
        } else {
            Normalizer.normalize(text, Normalizer.Form.NFC)
        }

    private fun mapKeyCodeToVTermKey(keyCode: Int): Int? = when (keyCode) {
        KEYCODE_ENTER -> VTermKey.ENTER
        KEYCODE_NUMPAD_ENTER -> VTermKey.KP_ENTER
        KEYCODE_TAB -> VTermKey.TAB
        KEYCODE_DEL -> VTermKey.BACKSPACE
        KEYCODE_FORWARD_DEL -> VTermKey.DEL
        KEYCODE_ESCAPE -> VTermKey.ESCAPE
        KEYCODE_DPAD_UP -> VTermKey.UP
        KEYCODE_DPAD_DOWN -> VTermKey.DOWN
        KEYCODE_DPAD_LEFT -> VTermKey.LEFT
        KEYCODE_DPAD_RIGHT -> VTermKey.RIGHT
        KEYCODE_INSERT -> VTermKey.INS
        KEYCODE_MOVE_HOME -> VTermKey.HOME
        KEYCODE_MOVE_END -> VTermKey.END
        KEYCODE_PAGE_UP -> VTermKey.PAGEUP
        KEYCODE_PAGE_DOWN -> VTermKey.PAGEDOWN
        KEYCODE_F1 -> VTermKey.FUNCTION_1
        KEYCODE_F2 -> VTermKey.FUNCTION_2
        KEYCODE_F3 -> VTermKey.FUNCTION_3
        KEYCODE_F4 -> VTermKey.FUNCTION_4
        KEYCODE_F5 -> VTermKey.FUNCTION_5
        KEYCODE_F6 -> VTermKey.FUNCTION_6
        KEYCODE_F7 -> VTermKey.FUNCTION_7
        KEYCODE_F8 -> VTermKey.FUNCTION_8
        KEYCODE_F9 -> VTermKey.FUNCTION_9
        KEYCODE_F10 -> VTermKey.FUNCTION_10
        KEYCODE_F11 -> VTermKey.FUNCTION_11
        KEYCODE_F12 -> VTermKey.FUNCTION_12
        else -> null
    }

    companion object {
        const val KEYCODE_DPAD_UP: Int = 19
        const val KEYCODE_DPAD_DOWN: Int = 20
        const val KEYCODE_DPAD_LEFT: Int = 21
        const val KEYCODE_DPAD_RIGHT: Int = 22
        const val KEYCODE_TAB: Int = 61
        const val KEYCODE_ENTER: Int = 66
        const val KEYCODE_DEL: Int = 67
        const val KEYCODE_PAGE_UP: Int = 92
        const val KEYCODE_PAGE_DOWN: Int = 93
        const val KEYCODE_ESCAPE: Int = 111
        const val KEYCODE_FORWARD_DEL: Int = 112
        const val KEYCODE_MOVE_HOME: Int = 122
        const val KEYCODE_MOVE_END: Int = 123
        const val KEYCODE_INSERT: Int = 124
        const val KEYCODE_F1: Int = 131
        const val KEYCODE_F2: Int = 132
        const val KEYCODE_F3: Int = 133
        const val KEYCODE_F4: Int = 134
        const val KEYCODE_F5: Int = 135
        const val KEYCODE_F6: Int = 136
        const val KEYCODE_F7: Int = 137
        const val KEYCODE_F8: Int = 138
        const val KEYCODE_F9: Int = 139
        const val KEYCODE_F10: Int = 140
        const val KEYCODE_F11: Int = 141
        const val KEYCODE_F12: Int = 142
        const val KEYCODE_NUMPAD_ENTER: Int = 160
    }
}
