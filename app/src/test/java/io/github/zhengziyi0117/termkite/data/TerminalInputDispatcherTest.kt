package io.github.zhengziyi0117.termkite.data

import org.connectbot.terminal.VTermKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalInputDispatcherTest {
    private class RecordingSink {
        val events = mutableListOf<String>()
        val onKey: (Int, Int) -> Unit = { mods, key -> events += "key:$mods:$key" }
        val onChar: (Int, Int) -> Unit = { mods, cp -> events += "char:$mods:${String(Character.toChars(cp))}" }
    }

    @Test
    fun backspaceSendsVTermBackspaceNormallyAndDeletesCodePointInComposeBuffer() {
        val sink = RecordingSink()
        val mods = TerminalModifierState()
        val compose = TerminalComposeBuffer()
        val dispatcher = TerminalInputDispatcher(sink.onKey, sink.onChar, mods, compose)

        dispatcher.dispatchBackspace()
        assertEquals(listOf("key:0:${VTermKey.BACKSPACE}"), sink.events)

        sink.events.clear()
        compose.activate()
        dispatcher.dispatchTextInput("你\uD83D\uDE00")
        assertTrue(sink.events.isEmpty())
        assertEquals("你\uD83D\uDE00", compose.buffer)

        dispatcher.dispatchBackspace()
        assertTrue(sink.events.isEmpty())
        assertEquals("你", compose.buffer)

        dispatcher.dispatchBackspace()
        assertTrue(sink.events.isEmpty())
        assertEquals("", compose.buffer)

        dispatcher.dispatchBackspace()
        assertEquals(listOf("key:0:${VTermKey.BACKSPACE}"), sink.events)
    }

    @Test
    fun textInputHandlesAsciiCjkLineBreaksAndComposeBuffering() {
        val sink = RecordingSink()
        val mods = TerminalModifierState()
        val compose = TerminalComposeBuffer()
        val dispatcher = TerminalInputDispatcher(sink.onKey, sink.onChar, mods, compose)

        dispatcher.dispatchCommittedText("hi\r\n中\n")
        assertEquals(
            listOf(
                "char:0:h",
                "char:0:i",
                "key:0:${VTermKey.ENTER}",
                "char:0:中",
                "key:0:${VTermKey.ENTER}",
            ),
            sink.events,
        )

        sink.events.clear()
        compose.activate()
        dispatcher.dispatchTextInput("你好")
        assertTrue(sink.events.isEmpty())
        assertEquals("你好", compose.buffer)
    }

    @Test
    fun ctrlCShortcutClearsStickyModifierAndFlushesComposeBufferWithoutCtrl() {
        val sink = RecordingSink()
        val mods = TerminalModifierState()
        val compose = TerminalComposeBuffer()
        val dispatcher = TerminalInputDispatcher(sink.onKey, sink.onChar, mods, compose)

        compose.activate()
        dispatcher.dispatchTextInput("ab")
        mods.tapCtrl()
        assertTrue(dispatcher.hasShortcutModifiers())

        dispatcher.dispatchCommittedText("c")
        assertEquals(
            listOf("char:0:a", "char:0:b", "char:4:c"),
            sink.events,
        )
        assertEquals(ModifierKeyState.OFF, mods.ctrlState)
        assertEquals("", compose.buffer)
    }

    @Test
    fun dispatchRawKeyHandlesArrowsEnterEscapeAndCtrlLetter() {
        val sink = RecordingSink()
        val mods = TerminalModifierState()
        val compose = TerminalComposeBuffer()
        val dispatcher = TerminalInputDispatcher(sink.onKey, sink.onChar, mods, compose)

        assertTrue(
            dispatcher.dispatchRawKey(
                keyCode = TerminalInputDispatcher.KEYCODE_DPAD_UP,
                unicodeChar = 0,
                baseUnicodeChar = 0,
                shiftPressed = false,
                altPressed = false,
                ctrlPressed = false,
                isCombiningAccent = false,
            ),
        )
        assertEquals(listOf("key:0:${VTermKey.UP}"), sink.events)

        sink.events.clear()
        compose.activate()
        dispatcher.dispatchTextInput("ls")
        assertTrue(
            dispatcher.dispatchRawKey(
                keyCode = TerminalInputDispatcher.KEYCODE_ESCAPE,
                unicodeChar = 0,
                baseUnicodeChar = 0,
                shiftPressed = false,
                altPressed = false,
                ctrlPressed = false,
                isCombiningAccent = false,
            ),
        )
        assertTrue(sink.events.isEmpty())
        assertEquals("", compose.buffer)

        // With empty compose buffer, Escape reaches the terminal.
        assertTrue(
            dispatcher.dispatchRawKey(
                keyCode = TerminalInputDispatcher.KEYCODE_ESCAPE,
                unicodeChar = 0,
                baseUnicodeChar = 0,
                shiftPressed = false,
                altPressed = false,
                ctrlPressed = false,
                isCombiningAccent = false,
            ),
        )
        assertEquals(listOf("key:0:${VTermKey.ESCAPE}"), sink.events)

        // Enter flushes active compose buffer and dispatches ENTER.
        sink.events.clear()
        dispatcher.dispatchTextInput("ok")
        assertTrue(
            dispatcher.dispatchRawKey(
                keyCode = TerminalInputDispatcher.KEYCODE_ENTER,
                unicodeChar = '\n'.code,
                baseUnicodeChar = '\n'.code,
                shiftPressed = false,
                altPressed = false,
                ctrlPressed = false,
                isCombiningAccent = false,
            ),
        )
        assertEquals(
            listOf("char:0:o", "char:0:k", "key:0:${VTermKey.ENTER}"),
            sink.events,
        )

        // Ctrl+letter sends base unicode char with Ctrl bitmask (4).
        sink.events.clear()
        assertTrue(
            dispatcher.dispatchRawKey(
                keyCode = 31, // KEYCODE_C
                unicodeChar = 3,
                baseUnicodeChar = 'c'.code,
                shiftPressed = false,
                altPressed = false,
                ctrlPressed = true,
                isCombiningAccent = false,
            ),
        )
        assertEquals(listOf("char:4:c"), sink.events)

        // Combining accents are not dispatched directly.
        assertFalse(
            dispatcher.dispatchRawKey(
                keyCode = 0,
                unicodeChar = 0,
                baseUnicodeChar = 0,
                shiftPressed = false,
                altPressed = false,
                ctrlPressed = false,
                isCombiningAccent = true,
            ),
        )
    }
}
