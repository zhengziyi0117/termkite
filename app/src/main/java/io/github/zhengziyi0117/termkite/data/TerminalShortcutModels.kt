package io.github.zhengziyi0117.termkite.data

import kotlinx.serialization.Serializable
import org.connectbot.terminal.VTermKey

@Serializable
enum class TerminalKeyKind {
    VTERM_KEY,
    MODIFIER,
    CTRL_CHAR,
    TEXT,
    ACTION,
    SEQUENCE,
}

@Serializable
data class TerminalKeySpec(
    val id: String,
    val label: String,
    val kind: TerminalKeyKind,
    val value: String = "",
    val sendEnter: Boolean = false,
    val repeatable: Boolean = false,
)

enum class TerminalKeyPresetCategory { CONTROLS, TMUX, NAVIGATION, MODIFIERS, SYMBOLS, TOOLS }

data class TerminalKeyPresetGroup(
    val category: TerminalKeyPresetCategory,
    val keys: List<TerminalKeySpec>,
)

object TerminalShortcutDefaults {
    val defaultPrimaryKeys: List<TerminalKeySpec> = listOf(
        TerminalKeySpec("esc", "ESC", TerminalKeyKind.VTERM_KEY, "ESCAPE"),
        TerminalKeySpec("tab", "TAB", TerminalKeyKind.VTERM_KEY, "TAB"),
        TerminalKeySpec("ctrl", "CTRL", TerminalKeyKind.MODIFIER, "CTRL"),
        TerminalKeySpec("alt", "ALT", TerminalKeyKind.MODIFIER, "ALT"),
        TerminalKeySpec("left", "←", TerminalKeyKind.VTERM_KEY, "LEFT", repeatable = true),
        TerminalKeySpec("down", "↓", TerminalKeyKind.VTERM_KEY, "DOWN", repeatable = true),
        TerminalKeySpec("up", "↑", TerminalKeyKind.VTERM_KEY, "UP", repeatable = true),
        TerminalKeySpec("right", "→", TerminalKeyKind.VTERM_KEY, "RIGHT", repeatable = true),
        TerminalKeySpec("ctrl_c", "^C", TerminalKeyKind.CTRL_CHAR, "c"),
    )

    val defaultSecondaryKeys: List<TerminalKeySpec> = listOf(
        TerminalKeySpec("shift", "⇧", TerminalKeyKind.MODIFIER, "SHIFT"),
        TerminalKeySpec("shift_tab", "S-Tab", TerminalKeyKind.VTERM_KEY, "SHIFT_TAB"),
        TerminalKeySpec("home", "Home", TerminalKeyKind.VTERM_KEY, "HOME", repeatable = true),
        TerminalKeySpec("end", "End", TerminalKeyKind.VTERM_KEY, "END", repeatable = true),
        TerminalKeySpec("pgu", "PgU", TerminalKeyKind.VTERM_KEY, "PAGEUP", repeatable = true),
        TerminalKeySpec("pgd", "PgD", TerminalKeyKind.VTERM_KEY, "PAGEDOWN", repeatable = true),
        TerminalKeySpec("pipe", "|", TerminalKeyKind.TEXT, "|"),
        TerminalKeySpec("slash", "/", TerminalKeyKind.TEXT, "/"),
        TerminalKeySpec("dash", "-", TerminalKeyKind.TEXT, "-"),
        TerminalKeySpec("tilde", "~", TerminalKeyKind.TEXT, "~"),
        TerminalKeySpec("compose", "拼", TerminalKeyKind.ACTION, "COMPOSE"),
        TerminalKeySpec("selection", "选", TerminalKeyKind.ACTION, "SELECTION"),
        TerminalKeySpec("paste", "贴", TerminalKeyKind.ACTION, "PASTE"),
    )

    val presetGroups: List<TerminalKeyPresetGroup> = listOf(
        TerminalKeyPresetGroup(
            category = TerminalKeyPresetCategory.CONTROLS,
            keys = listOf(
                TerminalKeySpec("esc", "ESC", TerminalKeyKind.VTERM_KEY, "ESCAPE"),
                TerminalKeySpec("tab", "TAB", TerminalKeyKind.VTERM_KEY, "TAB"),
                TerminalKeySpec("shift_tab", "S-Tab", TerminalKeyKind.VTERM_KEY, "SHIFT_TAB"),
                TerminalKeySpec("enter", "Enter", TerminalKeyKind.VTERM_KEY, "ENTER"),
                TerminalKeySpec("del", "Del", TerminalKeyKind.VTERM_KEY, "DEL", repeatable = true),
                TerminalKeySpec("ctrl_c", "^C", TerminalKeyKind.CTRL_CHAR, "c"),
                TerminalKeySpec("ctrl_d", "^D", TerminalKeyKind.CTRL_CHAR, "d"),
                TerminalKeySpec("ctrl_z", "^Z", TerminalKeyKind.CTRL_CHAR, "z"),
                TerminalKeySpec("ctrl_a", "^A", TerminalKeyKind.CTRL_CHAR, "a"),
                TerminalKeySpec("ctrl_b", "^B", TerminalKeyKind.CTRL_CHAR, "b"),
                TerminalKeySpec("ctrl_e", "^E", TerminalKeyKind.CTRL_CHAR, "e"),
                TerminalKeySpec("ctrl_l", "^L", TerminalKeyKind.CTRL_CHAR, "l"),
                TerminalKeySpec("ctrl_r", "^R", TerminalKeyKind.CTRL_CHAR, "r"),
                TerminalKeySpec("ctrl_w", "^W", TerminalKeyKind.CTRL_CHAR, "w"),
                TerminalKeySpec("ctrl_u", "^U", TerminalKeyKind.CTRL_CHAR, "u"),
            ) + (1..12).map { fn ->
                TerminalKeySpec("f$fn", "F$fn", TerminalKeyKind.VTERM_KEY, "F$fn")
            },
        ),
        TerminalKeyPresetGroup(
            category = TerminalKeyPresetCategory.TMUX,
            keys = listOf("c", "n", "p", "d").map { key ->
                TerminalKeySpec("tmux_$key", "^B $key", TerminalKeyKind.SEQUENCE, "Ctrl+b $key")
            },
        ),
        TerminalKeyPresetGroup(
            category = TerminalKeyPresetCategory.NAVIGATION,
            keys = listOf(
                TerminalKeySpec("left", "←", TerminalKeyKind.VTERM_KEY, "LEFT", repeatable = true),
                TerminalKeySpec("down", "↓", TerminalKeyKind.VTERM_KEY, "DOWN", repeatable = true),
                TerminalKeySpec("up", "↑", TerminalKeyKind.VTERM_KEY, "UP", repeatable = true),
                TerminalKeySpec("right", "→", TerminalKeyKind.VTERM_KEY, "RIGHT", repeatable = true),
                TerminalKeySpec("home", "Home", TerminalKeyKind.VTERM_KEY, "HOME", repeatable = true),
                TerminalKeySpec("end", "End", TerminalKeyKind.VTERM_KEY, "END", repeatable = true),
                TerminalKeySpec("pgu", "PgU", TerminalKeyKind.VTERM_KEY, "PAGEUP", repeatable = true),
                TerminalKeySpec("pgd", "PgD", TerminalKeyKind.VTERM_KEY, "PAGEDOWN", repeatable = true),
            ),
        ),
        TerminalKeyPresetGroup(
            category = TerminalKeyPresetCategory.MODIFIERS,
            keys = listOf(
                TerminalKeySpec("ctrl", "CTRL", TerminalKeyKind.MODIFIER, "CTRL"),
                TerminalKeySpec("alt", "ALT", TerminalKeyKind.MODIFIER, "ALT"),
                TerminalKeySpec("shift", "⇧", TerminalKeyKind.MODIFIER, "SHIFT"),
            ),
        ),
        TerminalKeyPresetGroup(
            category = TerminalKeyPresetCategory.SYMBOLS,
            keys = listOf(
                "|" to "pipe",
                "/" to "slash",
                "\\" to "backslash",
                "-" to "dash",
                "_" to "underscore",
                "~" to "tilde",
                "`" to "backtick",
                "$" to "dollar",
                "&" to "amp",
                ";" to "semi",
                ":" to "colon",
                "\"" to "dquote",
                "'" to "squote",
                "(" to "lparen",
                ")" to "rparen",
                "[" to "lbracket",
                "]" to "rbracket",
                "{" to "lbrace",
                "}" to "rbrace",
            ).map { (sym, idSuffix) ->
                TerminalKeySpec("sym_$idSuffix", sym, TerminalKeyKind.TEXT, sym)
            },
        ),
        TerminalKeyPresetGroup(
            category = TerminalKeyPresetCategory.TOOLS,
            keys = listOf(
                TerminalKeySpec("compose", "拼", TerminalKeyKind.ACTION, "COMPOSE"),
                TerminalKeySpec("selection", "选", TerminalKeyKind.ACTION, "SELECTION"),
                TerminalKeySpec("paste", "贴", TerminalKeyKind.ACTION, "PASTE"),
            ),
        ),
    )

    val specialVTermOptions: List<Pair<String, String>> = listOf(
        "ESCAPE" to "ESC",
        "TAB" to "TAB",
        "SHIFT_TAB" to "S-Tab",
        "ENTER" to "Enter",
        "DEL" to "Del",
        "INS" to "Ins",
        "HOME" to "Home",
        "END" to "End",
        "PAGEUP" to "PgU",
        "PAGEDOWN" to "PgD",
        "UP" to "↑",
        "DOWN" to "↓",
        "LEFT" to "←",
        "RIGHT" to "→",
    ) + (1..12).map { "F$it" to "F$it" }

    fun encodeTextShortcut(spec: TerminalKeySpec): ByteArray {
        val normalized = spec.value
            .replace("\r\n", "\r")
            .replace('\n', '\r')
        val out = if (spec.sendEnter && !normalized.endsWith('\r')) {
            normalized + "\r"
        } else {
            normalized
        }
        return out.toByteArray(Charsets.UTF_8)
    }

    fun resolveVTermKeyCode(value: String): Int? = when (value.trim().uppercase()) {
        "ESCAPE", "ESC" -> VTermKey.ESCAPE
        "TAB" -> VTermKey.TAB
        "ENTER", "RETURN" -> VTermKey.ENTER
        "BACKSPACE", "BS" -> VTermKey.BACKSPACE
        "DEL", "DELETE" -> VTermKey.DEL
        "INS", "INSERT" -> VTermKey.INS
        "UP" -> VTermKey.UP
        "DOWN" -> VTermKey.DOWN
        "LEFT" -> VTermKey.LEFT
        "RIGHT" -> VTermKey.RIGHT
        "HOME" -> VTermKey.HOME
        "END" -> VTermKey.END
        "PAGEUP", "PGUP", "PGU" -> VTermKey.PAGEUP
        "PAGEDOWN", "PGDOWN", "PGD" -> VTermKey.PAGEDOWN
        "F1" -> VTermKey.FUNCTION_1
        "F2" -> VTermKey.FUNCTION_2
        "F3" -> VTermKey.FUNCTION_3
        "F4" -> VTermKey.FUNCTION_4
        "F5" -> VTermKey.FUNCTION_5
        "F6" -> VTermKey.FUNCTION_6
        "F7" -> VTermKey.FUNCTION_7
        "F8" -> VTermKey.FUNCTION_8
        "F9" -> VTermKey.FUNCTION_9
        "F10" -> VTermKey.FUNCTION_10
        "F11" -> VTermKey.FUNCTION_11
        "F12" -> VTermKey.FUNCTION_12
        else -> null
    }
}
