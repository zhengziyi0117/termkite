package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalImeSessionTest {
    @Test
    fun continuousDeleteSurroundingTextMonotonicallyDecrementsAndRefillsAtWatermark() {
        val session = TerminalImeSession()
        val initial = TerminalImeSession.INITIAL_ANCHOR_LENGTH
        assertEquals(initial, session.selectionStart)
        assertEquals(initial, session.selectionEnd)
        assertEquals(initial, session.editableText.length)

        var prevSel = initial
        var totalBackspaces = 0
        val monotonicSteps = initial - TerminalImeSession.MIN_ANCHOR_LENGTH - 1
        repeat(monotonicSteps) {
            val effects = session.onDeleteSurrounding(1, 0, inCodePoints = false)
            assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), effects)
            totalBackspaces += 1
            assertEquals(prevSel - 1, session.selectionStart)
            assertEquals(prevSel - 1, session.selectionEnd)
            prevSel = session.selectionEnd
            assertTrue(session.editableText.isNotEmpty())
            assertTrue(session.selectionIndex > TerminalImeSession.MIN_ANCHOR_LENGTH)
            assertEquals(-1, session.composingStart)
            assertEquals(-1, session.composingEnd)
        }
        assertEquals(monotonicSteps, totalBackspaces)

        // Crossing the low watermark refills the virtual runway without ever hitting 0.
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(1)),
            session.onDeleteSurrounding(1, 0, inCodePoints = false),
        )
        assertEquals(initial, session.selectionStart)
        assertEquals(initial, session.selectionEnd)
    }

    @Test
    fun continuousDeleteSurroundingTextInCodePointsMonotonicallyDecrements() {
        val session = TerminalImeSession()
        val initial = TerminalImeSession.INITIAL_ANCHOR_LENGTH
        val selections = mutableListOf<Int>()
        repeat(20) {
            val effects = session.onDeleteSurrounding(1, 0, inCodePoints = true)
            assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), effects)
            selections += session.selectionIndex
            assertTrue(session.editableText.isNotEmpty())
        }
        assertEquals(List(20) { idx -> initial - idx - 1 }, selections)
    }

    @Test
    fun setSelectionPlusEmptyCommitTextEmitsContinuousBackspaces() {
        val session = TerminalImeSession()
        val initial = TerminalImeSession.INITIAL_ANCHOR_LENGTH
        repeat(20) { idx ->
            val cur = initial - idx
            session.onSetSelection(cur - 1, cur)
            assertTrue(session.hasSelection)
            assertEquals(cur - 1, session.selectionStart)
            assertEquals(cur, session.selectionEnd)

            val effects = session.onCommitText("", hasShortcutModifiers = false)
            assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), effects)
            assertEquals(cur - 1, session.selectionStart)
            assertEquals(cur - 1, session.selectionEnd)
        }

        // Empty commitText without an active selection or composing anchor stays a no-op.
        assertTrue(session.onCommitText("", hasShortcutModifiers = false).isEmpty())
    }

    @Test
    fun setSelectionWithZeroStartPreservesRangeForDeletionButClampsCollapsedZero() {
        val session = TerminalImeSession()
        session.onSetSelection(0, 0)
        assertEquals(1, session.selectionStart)
        assertEquals(1, session.selectionEnd)

        // Multi-char selection starting at 0 deletes the full selected range.
        session.onSetSelection(0, 3)
        assertEquals(0, session.selectionStart)
        assertEquals(3, session.selectionEnd)
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(3)),
            session.onCommitText("", hasShortcutModifiers = false),
        )
    }

    @Test
    fun setSelectionPlusZeroDeleteSurroundingOrKeycodeDelDeletesSelection() {
        val session = TerminalImeSession()
        val cur = session.selectionEnd
        session.onSetSelection(cur - 4, cur)
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(4)),
            session.onDeleteSurrounding(0, 0, inCodePoints = false),
        )
        assertEquals(cur - 4, session.selectionEnd)

        val cur2 = session.selectionEnd
        session.onSetSelection(cur2 - 3, cur2)
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(3)),
            session.onKeyEvent(
                action = TerminalImeSession.ACTION_DOWN,
                keyCode = TerminalImeSession.KEYCODE_DEL,
                repeatCount = 0,
                characters = null,
                isModifierKey = false,
                hasShortcutModifiers = false,
            ),
        )
        assertEquals(cur2 - 3, session.selectionEnd)
    }

    @Test
    fun setComposingRegionPlusEmptyComposingOrCommitEmitsContinuousBackspaces() {
        val session = TerminalImeSession()
        val initial = TerminalImeSession.INITIAL_ANCHOR_LENGTH
        repeat(15) { idx ->
            val cur = initial - idx
            assertTrue(session.onSetComposingRegion(cur - 1, cur, hasShortcutModifiers = false).isEmpty())
            assertEquals(cur - 1, session.composingStart)
            assertEquals(cur, session.composingEnd)
            assertEquals("", session.activeComposingText)

            val effects = if (idx % 2 == 0) {
                session.onSetComposingText("", hasShortcutModifiers = false)
            } else {
                session.onCommitText("", hasShortcutModifiers = false)
            }
            assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), effects)
            assertEquals(-1, session.composingStart)
            assertEquals(-1, session.composingEnd)
            assertEquals(cur - 1, session.selectionEnd)
        }
    }

    @Test
    fun setComposingRegionOverAnchorNeverLeaksAnchorSpacesOnComposeCommitOrFinish() {
        val session = TerminalImeSession()
        val cur = session.selectionEnd

        // IME captures 1 anchor space then replaces with " ni" -> no spurious backspace, no space leak.
        session.onSetComposingRegion(cur - 1, cur, hasShortcutModifiers = false)
        assertTrue(session.onSetComposingText(" ni", hasShortcutModifiers = false).isEmpty())
        assertEquals("ni", session.activeComposingText)
        assertEquals(
            listOf(TerminalImeEffect.SendText("你")),
            session.onCommitText("你", hasShortcutModifiers = false),
        )

        // IME captures 1 anchor space then finishes composing -> emits nothing.
        val cur2 = session.selectionEnd
        session.onSetComposingRegion(cur2 - 1, cur2, hasShortcutModifiers = false)
        assertTrue(session.onFinishComposingText(hasShortcutModifiers = false).isEmpty())
        assertEquals(-1, session.composingStart)
    }

    @Test
    fun typingAfterDeletesReplenishesAnchorRunway() {
        val session = TerminalImeSession()
        repeat(30) {
            session.onDeleteSurrounding(1, 0, inCodePoints = false)
        }
        assertEquals(TerminalImeSession.INITIAL_ANCHOR_LENGTH - 30, session.selectionEnd)

        assertEquals(
            listOf(TerminalImeEffect.SendText("a")),
            session.onCommitText("a", hasShortcutModifiers = false),
        )
        assertEquals(TerminalImeSession.INITIAL_ANCHOR_LENGTH, session.selectionEnd)
    }

    @Test
    fun repeatedKeycodeDelDownUpPairsEmitExactCountAndNeverDropSelectionToZero() {
        val session = TerminalImeSession()
        val initial = TerminalImeSession.INITIAL_ANCHOR_LENGTH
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
            assertEquals(initial - it - 1, session.selectionIndex)

            val upEffects = session.onKeyEvent(
                action = TerminalImeSession.ACTION_UP,
                keyCode = TerminalImeSession.KEYCODE_DEL,
                repeatCount = 0,
                characters = null,
                isModifierKey = false,
                hasShortcutModifiers = false,
            )
            assertTrue(upEffects.isEmpty())
            assertEquals(initial - it - 1, session.selectionIndex)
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
        assertEquals(TerminalImeSession.INITIAL_ANCHOR_LENGTH - 1, session.selectionIndex)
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
        val anchor = TerminalImeSession.INITIAL_ANCHOR_LENGTH
        val anchorPrefix = " ".repeat(anchor)

        assertTrue(session.onSetComposingText("ni", hasShortcutModifiers = false).isEmpty())
        assertEquals(anchorPrefix + "ni", session.editableText)
        assertEquals(anchor, session.composingStart)
        assertEquals(anchor + 2, session.composingEnd)

        assertTrue(session.onSetComposingText("nihao", hasShortcutModifiers = false).isEmpty())
        assertEquals("nihao", session.activeComposingText)
        assertEquals(anchor + 5, session.selectionIndex)

        // Deleting inside composing trims locally without sending terminal backspaces.
        assertTrue(session.onDeleteSurrounding(2, 0, inCodePoints = false).isEmpty())
        assertEquals("nih", session.activeComposingText)
        assertEquals(anchorPrefix + "nih", session.editableText)
        assertEquals(anchor, session.composingStart)
        assertEquals(anchor + 3, session.composingEnd)

        // Committing Chinese emits only the committed string, never anchor spaces.
        assertEquals(
            listOf(TerminalImeEffect.SendText("你好")),
            session.onCommitText("你好", hasShortcutModifiers = false),
        )
        assertEquals("", session.activeComposingText)
        assertEquals(anchorPrefix, session.editableText)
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
        val anchorPrefix = " ".repeat(TerminalImeSession.INITIAL_ANCHOR_LENGTH)
        assertTrue(session.onFinishComposingText(hasShortcutModifiers = false).isEmpty())

        session.onSetComposingText("git", hasShortcutModifiers = false)
        assertEquals(
            listOf(TerminalImeEffect.SendText("git")),
            session.onFinishComposingText(hasShortcutModifiers = false),
        )
        assertEquals("", session.activeComposingText)
        assertEquals(anchorPrefix, session.editableText)
    }

    @Test
    fun postEnterReplayIsSuppressedForMatchingCommitOrComposing() {
        val session = TerminalImeSession()
        val anchor = TerminalImeSession.INITIAL_ANCHOR_LENGTH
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
        assertEquals(anchor, session.selectionIndex)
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
    fun replaceTextOverlappingAnchorNeverEmitsAnchorSpacesAndSupportsContinuousDelete() {
        val session = TerminalImeSession()
        val initial = TerminalImeSession.INITIAL_ANCHOR_LENGTH
        val effects = session.onReplaceText(initial - 2, initial, "hi", hasShortcutModifiers = false)
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(2), TerminalImeEffect.SendText("hi")),
            effects,
        )
        assertEquals(initial - 2, session.selectionIndex)

        // API 34+ replaceText("", ...) continuous deletion shrinks cursor monotonically.
        repeat(10) { idx ->
            val cur = session.selectionEnd
            val del = session.onReplaceText(cur - 1, cur, "", hasShortcutModifiers = false)
            assertEquals(listOf(TerminalImeEffect.SendBackspaces(1)), del)
            assertEquals(cur - 1, session.selectionEnd)
            assertEquals(initial - 2 - idx - 1, session.selectionEnd)
        }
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

    @Test
    fun directComposingEmitsIncrementalDiffsWithoutDuplicateCommitOrFinish() {
        val session = TerminalImeSession(directComposing = true)

        assertEquals(
            listOf(TerminalImeEffect.SendText("l")),
            session.onSetComposingText("l", hasShortcutModifiers = false),
        )
        assertEquals(
            listOf(TerminalImeEffect.SendText("s")),
            session.onSetComposingText("ls", hasShortcutModifiers = false),
        )
        // Committing the identical text emits nothing; appending a space emits only the space.
        assertTrue(session.onCommitText("ls", hasShortcutModifiers = false).isEmpty())
        assertEquals("", session.activeComposingText)

        assertEquals(
            listOf(TerminalImeEffect.SendText("g")),
            session.onSetComposingText("g", hasShortcutModifiers = false),
        )
        assertEquals(
            listOf(TerminalImeEffect.SendText("it")),
            session.onSetComposingText("git", hasShortcutModifiers = false),
        )
        assertEquals(
            listOf(TerminalImeEffect.SendText(" ")),
            session.onCommitText("git ", hasShortcutModifiers = false),
        )

        // finishComposingText emits nothing extra because text is already synced.
        assertEquals(
            listOf(TerminalImeEffect.SendText("q")),
            session.onSetComposingText("q", hasShortcutModifiers = false),
        )
        assertTrue(session.onFinishComposingText(hasShortcutModifiers = false).isEmpty())
    }

    @Test
    fun directComposingHandlesPinyinReplacementEmojiSurrogatesAndContinuousDelete() {
        val session = TerminalImeSession(directComposing = true)

        // Pinyin composing replaced by Chinese candidate emits exact backspaces + Chinese text.
        assertEquals(
            listOf(TerminalImeEffect.SendText("ni'hao")),
            session.onSetComposingText("ni'hao", hasShortcutModifiers = false),
        )
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(6), TerminalImeEffect.SendText("你好")),
            session.onCommitText("你好", hasShortcutModifiers = false),
        )

        // Emoji sharing the same UTF-16 high surrogate diffs on whole code points, never half a pair.
        assertEquals(
            listOf(TerminalImeEffect.SendText("a\uD83D\uDE00")),
            session.onSetComposingText("a\uD83D\uDE00", hasShortcutModifiers = false),
        )
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(1), TerminalImeEffect.SendText("\uD83D\uDE01")),
            session.onSetComposingText("a\uD83D\uDE01", hasShortcutModifiers = false),
        )
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(1)),
            session.onDeleteSurrounding(1, 0, inCodePoints = true),
        )
        assertEquals("a", session.activeComposingText)

        // Deleting across the composing boundary into the virtual anchor emits every backspace cleanly.
        assertEquals(
            listOf(TerminalImeEffect.SendBackspaces(2)),
            session.onDeleteSurrounding(2, 0, inCodePoints = false),
        )
        assertEquals("", session.activeComposingText)
        assertEquals(TerminalImeSession.INITIAL_ANCHOR_LENGTH - 1, session.selectionEnd)

        // Continued hold-to-repeat delete shrinks monotonically.
        repeat(10) { idx ->
            assertEquals(
                listOf(TerminalImeEffect.SendBackspaces(1)),
                session.onDeleteSurrounding(1, 0, inCodePoints = false),
            )
            assertEquals(TerminalImeSession.INITIAL_ANCHOR_LENGTH - 2 - idx, session.selectionEnd)
        }
    }

    @Test
    fun directComposingEnterAndClearDirectComposingDoNotDuplicateOrEraseSentText() {
        val session = TerminalImeSession(directComposing = true)
        assertEquals(
            listOf(TerminalImeEffect.SendText("pwd")),
            session.onSetComposingText("pwd", hasShortcutModifiers = false),
        )

        // Enter does not re-emit already-synced composing text and suppresses late commitText replay.
        assertEquals(
            listOf(TerminalImeEffect.ForwardRawKey),
            session.onKeyEvent(
                action = TerminalImeSession.ACTION_DOWN,
                keyCode = TerminalImeSession.KEYCODE_ENTER,
                repeatCount = 0,
                characters = null,
                isModifierKey = false,
                hasShortcutModifiers = false,
            ),
        )
        assertTrue(session.onCommitText("pwd", hasShortcutModifiers = false).isEmpty())

        // External ExtraKeysBar Tab clears residual composing without emitting backspaces.
        assertEquals(
            listOf(TerminalImeEffect.SendText("cd")),
            session.onSetComposingText("cd", hasShortcutModifiers = false),
        )
        assertTrue(session.clearDirectComposing())
        assertEquals("", session.activeComposingText)
        assertEquals(-1, session.composingStart)
        assertEquals(
            listOf(TerminalImeEffect.SendText(" /tmp")),
            session.onCommitText(" /tmp", hasShortcutModifiers = false),
        )
    }
}
