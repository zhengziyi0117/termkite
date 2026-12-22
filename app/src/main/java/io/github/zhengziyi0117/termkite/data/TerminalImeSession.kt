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
 * Maintains a non-empty refilling virtual space anchor whose length ping-pongs between 2 and 1
 * on terminal backspace so mobile IMEs (Gboard, Sogou, WeType, Baidu, Xiaomi/HyperOS, Samsung)
 * never see an empty buffer or a deduplicated (0, 0) selection update that aborts hold-to-repeat
 * Backspace. Anchor spaces are strictly virtual and are never emitted to the PTY.
 */
class TerminalImeSession {
    private var anchorLength: Int = INITIAL_ANCHOR_LENGTH
    private var composingText: String = ""
    private var shortcutSubmittedText: String? = null
    private var postEnterFlushedText: String? = null

    val editableText: String
        get() = ANCHOR_CHAR.toString().repeat(anchorLength) + composingText

    val selectionIndex: Int
        get() = anchorLength + composingText.length

    val composingStart: Int
        get() = if (composingText.isNotEmpty()) anchorLength else -1

    val composingEnd: Int
        get() = if (composingText.isNotEmpty()) anchorLength + composingText.length else -1

    val activeComposingText: String
        get() = composingText

    fun reset() {
        anchorLength = INITIAL_ANCHOR_LENGTH
        composingText = ""
        shortcutSubmittedText = null
        postEnterFlushedText = null
    }

    fun onSetComposingText(text: String, hasShortcutModifiers: Boolean): List<TerminalImeEffect> {
        shortcutSubmittedText = null
        val pendingPostEnter = postEnterFlushedText
        if (pendingPostEnter != null) {
            if (text.isNotEmpty() && text == pendingPostEnter) {
                postEnterFlushedText = null
                composingText = ""
                return emptyList()
            }
            if (text.isNotEmpty()) {
                postEnterFlushedText = null
            }
        }
        if (hasShortcutModifiers && text.isNotEmpty()) {
            shortcutSubmittedText = text
            composingText = ""
            return listOf(
                TerminalImeEffect.CommitShortcut(text),
                TerminalImeEffect.FinishShortcutInput(restartInput = true),
            )
        }
        composingText = text
        return emptyList()
    }

    fun onCommitText(text: String, hasShortcutModifiers: Boolean): List<TerminalImeEffect> {
        val prevShortcut = shortcutSubmittedText
        shortcutSubmittedText = null
        if (prevShortcut != null && text == prevShortcut) {
            composingText = ""
            return emptyList()
        }
        val pendingPostEnter = postEnterFlushedText
        postEnterFlushedText = null
        if (pendingPostEnter != null && text == pendingPostEnter) {
            composingText = ""
            return emptyList()
        }
        composingText = ""
        if (text.isEmpty()) {
            return emptyList()
        }
        return if (hasShortcutModifiers) {
            listOf(
                TerminalImeEffect.CommitShortcut(text),
                TerminalImeEffect.FinishShortcutInput(restartInput = true),
            )
        } else {
            listOf(TerminalImeEffect.SendText(text))
        }
    }

    fun onFinishComposingText(hasShortcutModifiers: Boolean): List<TerminalImeEffect> {
        shortcutSubmittedText = null
        postEnterFlushedText = null
        if (composingText.isEmpty()) {
            return emptyList()
        }
        val flushed = composingText
        composingText = ""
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
            effects += TerminalImeEffect.SendBackspaces(remainingBefore)
            anchorLength = if (anchorLength == 2) 1 else 2
        }
        if (effectiveAfter > 0) {
            effects += TerminalImeEffect.SendForwardDeletes(effectiveAfter)
        }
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
            anchorLength = if (anchorLength == 2) 1 else 2
        }
        if (text.isNotEmpty()) {
            if (hasShortcutModifiers) {
                effects += TerminalImeEffect.CommitShortcut(text)
                effects += TerminalImeEffect.FinishShortcutInput(restartInput = true)
            } else {
                effects += TerminalImeEffect.SendText(text)
            }
        }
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
                val effects = mutableListOf<TerminalImeEffect>()
                if (composingText.isNotEmpty()) {
                    effects += TerminalImeEffect.SendText(composingText)
                    composingText = ""
                }
                effects += TerminalImeEffect.SendText(characters)
                effects
            }
            keyCode == KEYCODE_DEL -> onDeleteSurrounding(repeatCount.coerceAtLeast(1), 0, inCodePoints = true)
            keyCode == KEYCODE_FORWARD_DEL -> onDeleteSurrounding(0, repeatCount.coerceAtLeast(1), inCodePoints = true)
            else -> List(repeatCount.coerceAtLeast(1)) { TerminalImeEffect.ForwardRawKey }
        }
        ACTION_DOWN -> when (keyCode) {
            KEYCODE_DEL -> onDeleteSurrounding(1, 0, inCodePoints = true)
            KEYCODE_FORWARD_DEL -> onDeleteSurrounding(0, 1, inCodePoints = true)
            KEYCODE_ENTER, KEYCODE_NUMPAD_ENTER -> {
                shortcutSubmittedText = null
                if (composingText.isNotEmpty()) {
                    val flushed = composingText
                    composingText = ""
                    postEnterFlushedText = flushed
                    listOf(TerminalImeEffect.SendText(flushed), TerminalImeEffect.ForwardRawKey)
                } else {
                    postEnterFlushedText = null
                    listOf(TerminalImeEffect.ForwardRawKey)
                }
            }
            KEYCODE_ESCAPE -> {
                shortcutSubmittedText = null
                postEnterFlushedText = null
                composingText = ""
                listOf(TerminalImeEffect.ForwardRawKey)
            }
            else -> {
                if (isModifierKey) {
                    listOf(TerminalImeEffect.ForwardRawKey)
                } else {
                    shortcutSubmittedText = null
                    postEnterFlushedText = null
                    if (composingText.isNotEmpty()) {
                        val flushed = composingText
                        composingText = ""
                        listOf(TerminalImeEffect.SendText(flushed), TerminalImeEffect.ForwardRawKey)
                    } else {
                        listOf(TerminalImeEffect.ForwardRawKey)
                    }
                }
            }
        }
        else -> emptyList()
    }

    companion object {
        const val ANCHOR_CHAR: Char = ' '
        const val INITIAL_ANCHOR_LENGTH: Int = 2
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
