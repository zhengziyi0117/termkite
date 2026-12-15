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

data class TerminalKeyPresetGroup(
    val title: String,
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
            title = "常用控制",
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
            title = "方向与导航",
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
            title = "修饰键",
            keys = listOf(
                TerminalKeySpec("ctrl", "CTRL", TerminalKeyKind.MODIFIER, "CTRL"),
                TerminalKeySpec("alt", "ALT", TerminalKeyKind.MODIFIER, "ALT"),
                TerminalKeySpec("shift", "⇧", TerminalKeyKind.MODIFIER, "SHIFT"),
            ),
        ),
        TerminalKeyPresetGroup(
            title = "高频符号",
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
            title = "终端工具",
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

    fun describeKey(spec: TerminalKeySpec): String = when (spec.kind) {
        TerminalKeyKind.MODIFIER -> when (spec.value.uppercase()) {
            "CTRL" -> "Ctrl 修饰键（单击粘滞，双击/长按锁定）"
            "ALT" -> "Alt 修饰键（单击粘滞，双击/长按锁定）"
            "SHIFT" -> "Shift 修饰键（单击粘滞，双击/长按锁定）"
            else -> "${spec.label} 修饰键"
        }
        TerminalKeyKind.CTRL_CHAR -> "组合键 Ctrl+${spec.value.uppercase()}"
        TerminalKeyKind.VTERM_KEY -> when (spec.value.uppercase()) {
            "ESCAPE" -> "Escape 键"
            "TAB" -> "Tab 键"
            "SHIFT_TAB" -> "Shift+Tab（切换模式）"
            "ENTER" -> "回车 Enter"
            "DEL" -> "Delete 键"
            "INS" -> "Insert 键"
            "LEFT" -> "左方向键（长按连发）"
            "DOWN" -> "下方向键（长按连发）"
            "UP" -> "上方向键（长按连发）"
            "RIGHT" -> "右方向键（长按连发）"
            "HOME" -> "Home 键（长按连发）"
            "END" -> "End 键（长按连发）"
            "PAGEUP" -> "Page Up（长按连发）"
            "PAGEDOWN" -> "Page Down（长按连发）"
            else -> "特殊键 ${spec.value.uppercase()}"
        }
        TerminalKeyKind.ACTION -> when (spec.value.uppercase()) {
            "COMPOSE" -> "开关中文组合输入浮层"
            "SELECTION" -> "进入文本拖选模式"
            "PASTE" -> "安全粘贴剪贴板"
            else -> spec.label
        }
        TerminalKeyKind.TEXT -> {
            val preview = spec.value.replace("\r", "\\n").replace("\n", "\\n")
            if (spec.sendEnter) "发送「$preview」并回车" else "输入「$preview」"
        }
    }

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
