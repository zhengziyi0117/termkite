package io.github.zhengziyi0117.termkite.data

sealed interface TerminalImeEffect {
    data class SendText(val text: String) : TerminalImeEffect
    data class CommitShortcut(val text: String) : TerminalImeEffect
    data class SendBackspaces(val count: Int) : TerminalImeEffect
    data class SendForwardDeletes(val count: Int) : TerminalImeEffect
    data object ForwardRawKey : TerminalImeEffect
    data class FinishShortcutInput(val restartInput: Boolean) : TerminalImeEffect
}

/**
 * Pure JVM state machine backing [io.github.zhengziyi0117.termkite.ui.components.TerminalImeInputView].
 *
 * Maintains a deep, monotonically shrinking virtual space anchor (refilled only at a safe low
 * watermark) plus full selection and composing-region tracking so soft-keyboard hold-to-repeat
 * Backspace works continuously across IMEs using `deleteSurroundingText`, `sendKeyEvent`,
 * `replaceText`, `setSelection` + `commitText("")`, or `setComposingRegion` + `setComposingText("")`.
 * Anchor spaces are strictly virtual and are never emitted to the PTY.
 */
class TerminalImeSession {
    private var anchorLength: Int = INITIAL_ANCHOR_LENGTH
    private var composingText: String = ""
    private var anchorComposingStart: Int = -1
    private var anchorComposingEnd: Int = -1
    private var selectionStartIndex: Int = INITIAL_ANCHOR_LENGTH
    private var selectionEndIndex: Int = INITIAL_ANCHOR_LENGTH
    private var shortcutSubmittedText: String? = null
    private var postEnterFlushedText: String? = null

    val editableText: String
        get() = ANCHOR_CHAR.toString().repeat(anchorLength) + composingText

    val selectionStart: Int
        get() = selectionStartIndex

    val selectionEnd: Int
        get() = selectionEndIndex

    val selectionIndex: Int
        get() = selectionEndIndex

    val hasSelection: Boolean
        get() = selectionEndIndex > selectionStartIndex

    private val composingAnchorCount: Int
        get() = if (anchorComposingStart >= 0 && anchorComposingEnd > anchorComposingStart) {
            anchorComposingEnd - anchorComposingStart
        } else {
            0
        }

    val composingStart: Int
        get() = when {
            composingAnchorCount > 0 -> anchorComposingStart
            composingText.isNotEmpty() -> anchorLength
            else -> -1
        }

    val composingEnd: Int
        get() = when {
            composingText.isNotEmpty() -> anchorLength + composingText.length
            composingAnchorCount > 0 -> anchorComposingEnd
            else -> -1
        }

    val activeComposingText: String
        get() = composingText

    fun reset() {
        anchorLength = INITIAL_ANCHOR_LENGTH
        composingText = ""
        clearAnchorComposing()
        collapseSelectionToEnd()
        shortcutSubmittedText = null
        postEnterFlushedText = null
    }

    fun onSetSelection(start: Int, end: Int) {
        shortcutSubmittedText = null
        val len = editableText.length
        val s = minOf(start, end).coerceIn(0, len)
        val e = maxOf(start, end).coerceIn(s, len)
        if (s == e && s == 0 && composingText.isEmpty() && anchorLength > 0) {
            // Keep a collapsed cursor away from index 0 so IMEs do not think the buffer is empty.
            selectionStartIndex = 1
            selectionEndIndex = 1
        } else {
            selectionStartIndex = s
            selectionEndIndex = e
        }
    }

    fun onSetComposingRegion(start: Int, end: Int, hasShortcutModifiers: Boolean): List<TerminalImeEffect> {
        shortcutSubmittedText = null
        postEnterFlushedText = null
        val len = editableText.length
        val s = minOf(start, end).coerceIn(0, len)
        val e = maxOf(start, end).coerceIn(s, len)
        if (s == e) {
            clearAnchorComposing()
            if (composingText.isEmpty()) {
                return emptyList()
            }
            val flushed = composingText
            composingText = ""
            collapseSelectionToEnd()
            return if (hasShortcutModifiers) {
                listOf(
                    TerminalImeEffect.CommitShortcut(flushed),
                    TerminalImeEffect.FinishShortcutInput(restartInput = true),
                )
            } else {
                listOf(TerminalImeEffect.SendText(flushed))
            }
        }
        val aStart = s.coerceIn(0, anchorLength)
        val aEnd = e.coerceIn(aStart, anchorLength)
        if (aEnd > aStart) {
            anchorComposingStart = aStart
            anchorComposingEnd = aEnd
        } else {
            clearAnchorComposing()
        }
        return emptyList()
    }

    fun onSetComposingText(text: String, hasShortcutModifiers: Boolean): List<TerminalImeEffect> {
        shortcutSubmittedText = null
        val pendingPostEnter = postEnterFlushedText
        if (pendingPostEnter != null) {
            if (text.isNotEmpty() && text == pendingPostEnter) {
                postEnterFlushedText = null
                composingText = ""
                clearAnchorComposing()
                collapseSelectionToEnd()
                return emptyList()
            }
            if (text.isNotEmpty()) {
                postEnterFlushedText = null
            }
        }

        val replacedAnchor = takeReplacedAnchorCount()
        val preservedAnchor = if (replacedAnchor > 0 && text.isNotEmpty()) {
            minOf(replacedAnchor, countLeadingAnchors(text))
        } else {
            0
        }
        val netDeletedAnchor = replacedAnchor - preservedAnchor
        val effectiveText = if (preservedAnchor > 0) text.substring(preservedAnchor) else text

        val effects = mutableListOf<TerminalImeEffect>()
        if (netDeletedAnchor > 0) {
            effects += TerminalImeEffect.SendBackspaces(netDeletedAnchor)
            consumeAnchor(netDeletedAnchor)
        }

        if (hasShortcutModifiers && effectiveText.isNotEmpty()) {
            shortcutSubmittedText = effectiveText
            composingText = ""
            collapseSelectionToEnd()
            effects += TerminalImeEffect.CommitShortcut(effectiveText)
            effects += TerminalImeEffect.FinishShortcutInput(restartInput = true)
            return effects
        }

        composingText = effectiveText
        collapseSelectionToEnd()
        return effects
    }

    fun onCommitText(text: String, hasShortcutModifiers: Boolean): List<TerminalImeEffect> {
        val prevShortcut = shortcutSubmittedText
        shortcutSubmittedText = null
        if (prevShortcut != null && text == prevShortcut) {
            composingText = ""
            clearAnchorComposing()
            collapseSelectionToEnd()
            return emptyList()
        }
        val pendingPostEnter = postEnterFlushedText
        postEnterFlushedText = null
        if (pendingPostEnter != null && text == pendingPostEnter) {
            composingText = ""
            clearAnchorComposing()
            collapseSelectionToEnd()
            return emptyList()
        }

        val replacedAnchor = takeReplacedAnchorCount()
        val preservedAnchor = if (replacedAnchor > 0 && text.isNotEmpty()) {
            minOf(replacedAnchor, countLeadingAnchors(text))
        } else {
            0
        }
        val netDeletedAnchor = replacedAnchor - preservedAnchor
        val effectiveText = if (preservedAnchor > 0) text.substring(preservedAnchor) else text

        composingText = ""
        val effects = mutableListOf<TerminalImeEffect>()
        if (netDeletedAnchor > 0) {
            effects += TerminalImeEffect.SendBackspaces(netDeletedAnchor)
            consumeAnchor(netDeletedAnchor)
        }

        if (effectiveText.isEmpty()) {
            collapseSelectionToEnd()
            return effects
        }

        if (netDeletedAnchor == 0 && anchorLength < INITIAL_ANCHOR_LENGTH) {
            // Replenish the virtual runway during forward typing, when IMEs expect cursor growth.
            anchorLength = INITIAL_ANCHOR_LENGTH
        }
        collapseSelectionToEnd()

        if (hasShortcutModifiers) {
            effects += TerminalImeEffect.CommitShortcut(effectiveText)
            effects += TerminalImeEffect.FinishShortcutInput(restartInput = true)
        } else {
            effects += TerminalImeEffect.SendText(effectiveText)
        }
        return effects
    }

    fun onFinishComposingText(hasShortcutModifiers: Boolean): List<TerminalImeEffect> {
        shortcutSubmittedText = null
        postEnterFlushedText = null
        clearAnchorComposing()
        if (composingText.isEmpty()) {
            collapseSelectionToEnd()
            return emptyList()
        }
        val flushed = composingText
        composingText = ""
        collapseSelectionToEnd()
        return if (hasShortcutModifiers) {
            listOf(
                TerminalImeEffect.CommitShortcut(flushed),
                TerminalImeEffect.FinishShortcutInput(restartInput = true),
            )
        } else {
            listOf(TerminalImeEffect.SendText(flushed))
        }
    }

    fun onDeleteSurrounding(
        beforeLength: Int,
        afterLength: Int,
        inCodePoints: Boolean,
    ): List<TerminalImeEffect> {
        shortcutSubmittedText = null
        postEnterFlushedText = null

        if (beforeLength == 0 && afterLength == 0 && hasSelection) {
            return deleteActiveSelection()
        }

        var remainingBefore: Int
        val effectiveAfter: Int
        if (beforeLength == 0 && afterLength == 0) {
            remainingBefore = 1
            effectiveAfter = 0
        } else {
            remainingBefore = beforeLength.coerceIn(0, MAX_DELETE_SURROUNDING)
            effectiveAfter = afterLength.coerceIn(0, MAX_DELETE_SURROUNDING)
        }

        if (remainingBefore > 0 && composingText.isNotEmpty()) {
            if (inCodePoints) {
                var end = composingText.length
                while (remainingBefore > 0 && end > 0) {
                    val cp = Character.codePointBefore(composingText, end)
                    end -= Character.charCount(cp)
                    remainingBefore--
                }
                composingText = composingText.substring(0, end)
            } else {
                var cut = (composingText.length - remainingBefore).coerceAtLeast(0)
                if (cut > 0 &&
                    cut < composingText.length &&
                    Character.isLowSurrogate(composingText[cut]) &&
                    Character.isHighSurrogate(composingText[cut - 1])
                ) {
                    cut--
                }
                val dropped = composingText.length - cut
                composingText = composingText.substring(0, cut)
                remainingBefore = (remainingBefore - dropped).coerceAtLeast(0)
            }
        }

        val effects = mutableListOf<TerminalImeEffect>()
        if (remainingBefore > 0) {
            clearAnchorComposing()
            effects += TerminalImeEffect.SendBackspaces(remainingBefore)
            consumeAnchor(remainingBefore)
        }
        if (effectiveAfter > 0) {
            effects += TerminalImeEffect.SendForwardDeletes(effectiveAfter)
        }
        collapseSelectionToEnd()
        return effects
    }

    fun onReplaceText(
        start: Int,
        end: Int,
        text: String,
        hasShortcutModifiers: Boolean,
    ): List<TerminalImeEffect> {
        shortcutSubmittedText = null
        postEnterFlushedText = null
        clearAnchorComposing()

        val editableLen = editableText.length
        val s = minOf(start, end).coerceIn(0, editableLen)
        val e = maxOf(start, end).coerceIn(s, editableLen)
        val anchorDeleted = (minOf(e, anchorLength) - minOf(s, anchorLength)).coerceAtLeast(0)

        if (text.isNotEmpty()) {
            composingText = ""
        } else if (composingText.isNotEmpty()) {
            val compStart = (s - anchorLength).coerceIn(0, composingText.length)
            val compEnd = (e - anchorLength).coerceIn(compStart, composingText.length)
            if (compEnd > compStart) {
                composingText = composingText.removeRange(compStart, compEnd)
            }
        }

        val effects = mutableListOf<TerminalImeEffect>()
        if (anchorDeleted > 0) {
            effects += TerminalImeEffect.SendBackspaces(anchorDeleted)
            consumeAnchor(anchorDeleted)
        }
        if (text.isNotEmpty()) {
            if (anchorDeleted == 0 && anchorLength < INITIAL_ANCHOR_LENGTH) {
                anchorLength = INITIAL_ANCHOR_LENGTH
            }
            if (hasShortcutModifiers) {
                effects += TerminalImeEffect.CommitShortcut(text)
                effects += TerminalImeEffect.FinishShortcutInput(restartInput = true)
            } else {
                effects += TerminalImeEffect.SendText(text)
            }
        }
        collapseSelectionToEnd()
        return effects
    }

    fun onKeyEvent(
        action: Int,
        keyCode: Int,
        repeatCount: Int,
        characters: String?,
        isModifierKey: Boolean,
        hasShortcutModifiers: Boolean,
    ): List<TerminalImeEffect> = when (action) {
        ACTION_UP -> emptyList()
        ACTION_MULTIPLE -> when {
            keyCode == KEYCODE_UNKNOWN && !characters.isNullOrEmpty() -> {
                shortcutSubmittedText = null
                postEnterFlushedText = null
                clearAnchorComposing()
                val effects = mutableListOf<TerminalImeEffect>()
                if (composingText.isNotEmpty()) {
                    effects += TerminalImeEffect.SendText(composingText)
                    composingText = ""
                }
                effects += TerminalImeEffect.SendText(characters)
                collapseSelectionToEnd()
                effects
            }
            keyCode == KEYCODE_DEL -> onDeleteSurrounding(repeatCount.coerceAtLeast(1), 0, inCodePoints = true)
            keyCode == KEYCODE_FORWARD_DEL -> onDeleteSurrounding(0, repeatCount.coerceAtLeast(1), inCodePoints = true)
            else -> List(repeatCount.coerceAtLeast(1)) { TerminalImeEffect.ForwardRawKey }
        }
        ACTION_DOWN -> when (keyCode) {
            KEYCODE_DEL -> if (hasSelection) {
                deleteActiveSelection()
            } else {
                onDeleteSurrounding(1, 0, inCodePoints = true)
            }
            KEYCODE_FORWARD_DEL -> onDeleteSurrounding(0, 1, inCodePoints = true)
            KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER -> {
                shortcutSubmittedText = null
                clearAnchorComposing()
                if (composingText.isNotEmpty()) {
                    val flushed = composingText
                    composingText = ""
                    postEnterFlushedText = flushed
                    collapseSelectionToEnd()
                    listOf(TerminalImeEffect.SendText(flushed), TerminalImeEffect.ForwardRawKey)
                } else {
                    postEnterFlushedText = null
                    collapseSelectionToEnd()
                    listOf(TerminalImeEffect.ForwardRawKey)
                }
            }
            KEYCODE_ESCAPE -> {
                shortcutSubmittedText = null
                postEnterFlushedText = null
                clearAnchorComposing()
                composingText = ""
                collapseSelectionToEnd()
                listOf(TerminalImeEffect.ForwardRawKey)
            }
            else -> {
                if (isModifierKey) {
                    listOf(TerminalImeEffect.ForwardRawKey)
                } else {
                    shortcutSubmittedText = null
                    postEnterFlushedText = null
                    clearAnchorComposing()
                    if (composingText.isNotEmpty()) {
                        val flushed = composingText
                        composingText = ""
                        collapseSelectionToEnd()
                        listOf(TerminalImeEffect.SendText(flushed), TerminalImeEffect.ForwardRawKey)
                    } else {
                        collapseSelectionToEnd()
                        listOf(TerminalImeEffect.ForwardRawKey)
                    }
                }
            }
        }
        else -> emptyList()
    }

    private fun deleteActiveSelection(): List<TerminalImeEffect> {
        val s = selectionStartIndex.coerceIn(0, editableText.length)
        val e = selectionEndIndex.coerceIn(s, editableText.length)
        val anchorDeleted = (minOf(e, anchorLength) - minOf(s, anchorLength)).coerceAtLeast(0)
        if (composingText.isNotEmpty()) {
            val compStart = (s - anchorLength).coerceIn(0, composingText.length)
            val compEnd = (e - anchorLength).coerceIn(compStart, composingText.length)
            if (compEnd > compStart) {
                composingText = composingText.removeRange(compStart, compEnd)
            }
        }
        clearAnchorComposing()
        val effects = mutableListOf<TerminalImeEffect>()
        if (anchorDeleted > 0) {
            effects += TerminalImeEffect.SendBackspaces(anchorDeleted)
            consumeAnchor(anchorDeleted)
        }
        collapseSelectionToEnd()
        return effects
    }

    private fun takeReplacedAnchorCount(): Int {
        val fromComposing = composingAnchorCount
        if (fromComposing > 0) {
            clearAnchorComposing()
            return fromComposing
        }
        if (composingText.isEmpty() && hasSelection) {
            val s = selectionStartIndex.coerceIn(0, anchorLength)
            val e = selectionEndIndex.coerceIn(s, anchorLength)
            return (e - s).coerceAtLeast(0)
        }
        return 0
    }

    private fun countLeadingAnchors(text: String): Int {
        var count = 0
        while (count < text.length && text[count] == ANCHOR_CHAR) {
            count++
        }
        return count
    }

    private fun consumeAnchor(count: Int) {
        val next = anchorLength - count
        anchorLength = if (next <= MIN_ANCHOR_LENGTH) {
            INITIAL_ANCHOR_LENGTH
        } else {
            next
        }
    }

    private fun clearAnchorComposing() {
        anchorComposingStart = -1
        anchorComposingEnd = -1
    }

    private fun collapseSelectionToEnd() {
        val end = anchorLength + composingText.length
        selectionStartIndex = end
        selectionEndIndex = end
    }

    companion object {
        const val ANCHOR_CHAR: Char = ' '
        const val INITIAL_ANCHOR_LENGTH: Int = 256
        const val MIN_ANCHOR_LENGTH: Int = 32
        const val MAX_DELETE_SURROUNDING: Int = 4096

        const val ACTION_DOWN: Int = 0
        const val ACTION_UP: Int = 1
        const val ACTION_MULTIPLE: Int = 2

        const val KEYCODE_UNKNOWN: Int = 0
        const val KEYCODE_ENTER: Int = 66
        const val KEYCODE_DEL: Int = 67
        const val KEYCODE_ESCAPE: Int = 111
        const val KEYCODE_FORWARD_DEL: Int = 112
        const val KEYCODE_NUMPAD_ENTER: Int = 160
    }
}
