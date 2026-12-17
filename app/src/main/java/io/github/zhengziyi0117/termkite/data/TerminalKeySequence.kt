package io.github.zhengziyi0117.termkite.data

/** Explicit terminal key events, never a shell command or bracketed paste. */
internal sealed interface SequenceStroke {
    val modifiers: Int
    data class Key(override val modifiers: Int, val keyCode: Int) : SequenceStroke
    data class Character(override val modifiers: Int, val codePoint: Int) : SequenceStroke
}

internal object TerminalKeySequence {
    const val MAX_LENGTH = 160
    private const val MAX_STROKES = 16
    fun normalized(notation: String, separator: String = " "): String =
        notation.trim().split(' ').filter(String::isNotEmpty).joinToString(separator)

    private const val CTRL = 4
    private const val ALT = 2
    private const val SHIFT = 1

    // One space separates successive strokes. "+" joins modifiers within a stroke.
    // Validate the entire sequence before emitting anything (never leave a partial tmux prefix).
    fun parse(notation: String): List<SequenceStroke>? {
        if (notation.length !in 1..MAX_LENGTH || notation.any { it !in ' '..'~' }) return null
        val tokens = notation.trim().split(' ').filter(String::isNotEmpty)
        if (tokens.size !in 1..MAX_STROKES) return null
        return tokens.map { parseStroke(it) ?: return null }
    }

    private fun parseStroke(token: String): SequenceStroke? {
        val pieces = token.split('+')
        if (pieces.any(String::isEmpty)) return null
        var modifiers = 0
        for (prefix in pieces.dropLast(1)) {
            val bit = when (prefix.lowercase()) {
                "ctrl" -> CTRL
                "alt" -> ALT
                "shift" -> SHIFT
                else -> return null
            }
            if ((modifiers and bit) != 0) return null
            modifiers = modifiers or bit
        }
        val key = pieces.last()
        val character = when {
            key.equals("Space", true) -> ' '
            key.equals("Plus", true) -> '+'
            key.length == 1 -> key[0]
            else -> null
        }
        if (character != null) {
            val ch = when {
                (modifiers and SHIFT) != 0 -> character.uppercaseChar()
                (modifiers and CTRL) != 0 -> character.lowercaseChar()
                else -> character
            }
            return SequenceStroke.Character(modifiers, ch.code)
        }
        val vterm = TerminalShortcutDefaults.resolveVTermKeyCode(key) ?: return null
        return SequenceStroke.Key(modifiers, vterm)
    }

    fun dispatch(
        notation: String,
        key: (modifiers: Int, code: Int) -> Unit,
        character: (modifiers: Int, codePoint: Int) -> Unit,
    ): Boolean {
        val strokes = parse(notation) ?: return false
        for (stroke in strokes) {
            when (stroke) {
                is SequenceStroke.Key -> key(stroke.modifiers, stroke.keyCode)
                is SequenceStroke.Character -> character(stroke.modifiers, stroke.codePoint)
            }
        }
        return true
    }
}
