package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalImeSessionTest {
    @Test
    fun continuousDeleteSurroundingTextEmitsEveryTickAndPingPongsSelection() {
        val session = TerminalImeSession()
        assertEquals(2, session.selectionIndex)
        assertEquals("  ", session.editableText)

        val selections = mutableListOf<Int>()
        var totalBackspaces = 0
        repeat(20) {
            val effects = session.onDeleteSurrounding(1, 0, inCodePoints = false)
            assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), effects)
            totalBackspaces += 1
            selections += session.selectionIndex
            assertTrue(session.editableText.isNotEmpty())
            assertTrue(session.selectionIndex >= 1)
            assertEquals(-1, session.composingStart)
            assertEquals(-1, session.composingEnd)
        }
        assertEquals(20, totalBackspaces)
        assertEquals(List(20) { idx -> if (idx % 2 == 0) 1 else 2 }, selections)
    }

    @Test
    fun continuousDeleteSurroundingTextInCodePointsEmitsEveryTickAndPingPongsSelection() {
        val session = TerminalImeSession()
        val selections = mutableListOf<Int>()
        repeat(20) {
            val effects = session.onDeleteSurrounding(1, 0, inCodePoints = true)
            assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), effects)
            selections += session.selectionIndex
            assertTrue(session.editableText.isNotEmpty())
        }
        assertEquals(List(20) { idx -> if (idx % 2 == 0) 1 else 2 }, selections)
    }

    @Test
    fun repeatedKeycodeDelDownUpPairsEmitExactCountAndNeverDropSelectionToZero() {
        val session = TerminalImeSession()
        var backspaces = 0
        repeat(10) {
            val downEffects = session.onKeyEvent(
                action = TerminalImeSession.ACTION_DOWN,
                keyCode = TerminalImeSession.KEYCODE_DEL,
                repeatCount = it,
                characters = null,
                isModifierKey = false,
                hasShortcutModifiers = false,
            )
            assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), downEffects)
            backspaces += 1
            assertTrue(session.selectionIndex >= 1)

            val upEffects = session.onKeyEvent(
                action = TerminalImeSession.ACTION_UP,
                keyCode = TerminalImeSession.KEYCODE_DEL,
                repeatCount = 0,
                characters = null,
                isModifierKey = false,
                hasShortcutModifiers = false,
            )
            assertTrue(upEffects.isEmpty())
            assertTrue(session.selectionIndex >= 1)
        }
        assertEquals(10, backspaces)
    }

    @Test
    fun actionMultipleKeycodeDelHonorsRepeatCountAndDefaultsZeroToOne() {
        val session = TerminalImeSession()
        val five = session.onKeyEvent(
            action = TerminalImeSession.ACTION_MULTIPLE,
            keyCode = TerminalImeSession.KEYCODE_DEL,
            repeatCount = 5,
            characters = null,
            isModifierKey = false,
            hasShortcutModifiers = false,
        )
        assertEquals(listOf(TerminalImeEffect.SendBackspaces(5)), five)

        val one = session.onKeyEvent(
            action = TerminalImeSession.ACTION_MULTIPLE,
            keyCode = TerminalImeSession.KEYCODE_DEL,
            repeatCount = 0,
            characters = null,
            isModifierKey = false,
            hasShortcutModifiers = false,
        )
        assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), one)
    }

    @Test
    fun deleteSurroundingZeroZeroMapsToSingleBackspace() {
        val session = TerminalImeSession()
        val effects = session.onDeleteSurrounding(0, 0, inCodePoints = false)
        assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), effects)
        assertEquals(1, session.selectionIndex)
    }

    @Test
    fun forwardDeleteViaAfterLengthAndKeycodeForwardDel() {
        val session = TerminalImeSession()
        assertEquals(
            listOf(TerminalImeEffect.SendForwardDeletes(3)),
            session.onDeleteSurrounding(0, 3, inCodePoints = true),
        )
        assertEquals(
            listOf(TerminalImeEffect.SendForwardDeletes(1)),
            session.onKeyEvent(
                action = TerminalImeSession.ACTION_DOWN,
                keyCode = TerminalImeSession.KEYCODE_FORWARD_DEL,
                repeatCount = 0,
                characters = null,
                isModifierKey = false,
                hasShortcutModifiers = false,
            ),
        )
        assertEquals(
            listOf(TerminalImeEffect.SendForwardDeletes(4)),
            session.onKeyEvent(
                action = TerminalImeSession.ACTION_MULTIPLE,
                keyCode = TerminalImeSession.KEYCODE_FORWARD_DEL,
                repeatCount = 4,
                characters = null,
                isModifierKey = false,
                hasShortcutModifiers = false,
            ),
        )
    }

    @Test
    fun clampsOversizedDeleteCountsToMax() {
        val session = TerminalImeSession()
        assertEquals(
            listOf(
                TerminalImeEffect.SendBackspaces(TerminalImeSession.MAX_DELETE_SURROUNDING),
                TerminalImeEffect.SendForwardDeletes(TerminalImeSession.MAX_DELETE_SURROUNDING),
            ),
            session.onDeleteSurrounding(99999, 99999, inCodePoints = false),
        )
    }

    @Test
    fun chinesePinyinComposingDoesNotLeakAnchorSpacesOrPrematureBytes() {
        val session = TerminalImeSession()
        assertTrue(session.onSetComposingText("ni", hasShortcutModifiers = false).isEmpty())
        assertEquals("  ni", session.editableText)
        assertEquals(2, session.composingStart)
        assertEquals(4, session.composingEnd)

        assertTrue(session.onSetComposingText("nihao", hasShortcutModifiers = false).isEmpty())
        assertEquals("nihao", session.activeComposingText)
        assertEquals(7, session.selectionIndex)

        // Deleting inside composing trims locally without sending terminal backspaces.
        assertTrue(session.onDeleteSurrounding(2, 0, inCodePoints = false).isEmpty())
        assertEquals("nih", session.activeComposingText)
        assertEquals("  nih", session.editableText)
        assertEquals(2, session.composingStart)
        assertEquals(5, session.composingEnd)

        // Committing Chinese emits only the committed string, never anchor spaces.
        assertEquals(
            listOf(TerminalImeEffect.SendText("你好")),
            session.onCommitText("你好", hasShortcutModifiers = false),
        )
        assertEquals("", session.activeComposingText)
        assertEquals("  ", session.editableText)
        assertEquals(-1, session.composingStart)
    }

    @Test
    fun emojiSurrogatePairDeletionInComposingHandlesCodePointsAndUtf16Safely() {
        val session = TerminalImeSession()
        session.onSetComposingText("a\uD83D\uDE00", hasShortcutModifiers = false)
        assertTrue(session.onDeleteSurrounding(1, 0, inCodePoints = true).isEmpty())
        assertEquals("a", session.activeComposingText)

        // UTF-16 delete of 1 char inside a surrogate pair drops the whole emoji without leaking a stray surrogate.
        session.onSetComposingText("a\uD83D\uDE00", hasShortcutModifiers = false)
        assertTrue(session.onDeleteSurrounding(1, 0, inCodePoints = false).isEmpty())
        assertEquals("a", session.activeComposingText)

        // Deleting past composing emits remaining terminal backspaces.
        session.onSetComposingText("\uD83D\uDE00", hasShortcutModifiers = false)
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(1)),
            session.onDeleteSurrounding(2, 0, inCodePoints = true),
        )
        assertEquals("", session.activeComposingText)
    }

    @Test
    fun finishComposingFlushesOnlyPendingComposingText() {
        val session = TerminalImeSession()
        assertTrue(session.onFinishComposingText(hasShortcutModifiers = false).isEmpty())

        session.onSetComposingText("git", hasShortcutModifiers = false)
        assertEquals(
            listOf(TerminalImeEffect.SendText("git")),
            session.onFinishComposingText(hasShortcutModifiers = false),
        )
        assertEquals("", session.activeComposingText)
        assertEquals("  ", session.editableText)
    }

    @Test
    fun postEnterReplayIsSuppressedForMatchingCommitOrComposing() {
        val session = TerminalImeSession()
        session.onSetComposingText("ls", hasShortcutModifiers = false)
        val enterEffects = session.onKeyEvent(
            action = TerminalImeSession.ACTION_DOWN,
            keyCode = TerminalImeSession.KEYCODE_ENTER,
            repeatCount = 0,
            characters = null,
            isModifierKey = false,
            hasShortcutModifiers = false,
        )
        assertEquals(listOf(TerminalImeEffect.SendText("ls"), TerminalImeEffect.ForwardRawKey), enterEffects)
        assertEquals(2, session.selectionIndex)
        assertTrue(session.onCommitText("ls", hasShortcutModifiers = false).isEmpty())

        // Repeat test for post-Enter setComposingText replay.
        session.onSetComposingText("pwd", hasShortcutModifiers = false)
        session.onKeyEvent(
            action = TerminalImeSession.ACTION_DOWN,
            keyCode = TerminalImeSession.KEYCODE_NUMPAD_ENTER,
            repeatCount = 0,
            characters = null,
            isModifierKey = false,
            hasShortcutModifiers = false,
        )
        assertTrue(session.onSetComposingText("pwd", hasShortcutModifiers = false).isEmpty())
    }

    @Test
    fun shortcutModifiersCommitImmediatelyAndSuppressDuplicateCommitText() {
        val session = TerminalImeSession()
        val composingEffects = session.onSetComposingText("c", hasShortcutModifiers = true)
        assertEquals(
            listOf(
                TerminalImeEffect.CommitShortcut("c"),
                TerminalImeEffect.FinishShortcutInput(restartInput = true),
            ),
            composingEffects,
        )
        assertTrue(session.onCommitText("c", hasShortcutModifiers = false).isEmpty())
    }

    @Test
    fun replaceTextOverlappingAnchorNeverEmitsAnchorSpaces() {
        val session = TerminalImeSession()
        val effects = session.onReplaceText(0, 2, "hi", hasShortcutModifiers = false)
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(2), TerminalImeEffect.SendText("hi")),
            effects,
        )
        assertEquals(1, session.selectionIndex)
        assertEquals(" ", session.editableText)
    }

    @Test
    fun actionMultipleUnknownKeyFlushesComposingAndSendsCharacters() {
        val session = TerminalImeSession()
        session.onSetComposingText("ab", hasShortcutModifiers = false)
        val effects = session.onKeyEvent(
            action = TerminalImeSession.ACTION_MULTIPLE,
            keyCode = TerminalImeSession.KEYCODE_UNKNOWN,
            repeatCount = 0,
            characters = "cd",
            isModifierKey = false,
            hasShortcutModifiers = false,
        )
        assertEquals(
            listOf(TerminalImeEffect.SendText("ab"), TerminalImeEffect.SendText("cd")),
            effects,
        )
        assertEquals("", session.activeComposingText)
    }
}
