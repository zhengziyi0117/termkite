package io.github.zhengziyi0117.termkite.data

import kotlinx.serialization.Serializable

const val SHORTCUT_COLUMNS = 6

@Serializable
data class TerminalShortcutRow(val id: String, val keys: List<TerminalKeySpec>)

@Serializable
data class TerminalShortcutLayout(
    val rows: List<TerminalShortcutRow>,
    val pinnedId: String,
) {
    val pinned: TerminalShortcutRow
        get() = rows.firstOrNull { it.id == pinnedId } ?: rows.first()

    internal fun isUsable() = rows.isNotEmpty() &&
        rows.all { it.keys.size <= SHORTCUT_COLUMNS } && rows.distinctBy { it.id }.size == rows.size

    fun move(id: String, delta: Int): TerminalShortcutLayout {
        val index = rows.indexOfFirst { it.id == id }
        val target = index + delta
        if (index < 0 || target !in rows.indices) return this
        return copy(rows = rows.toMutableList().apply { add(target, removeAt(index)) })
    }

    fun remove(id: String): TerminalShortcutLayout {
        if (rows.size <= 1) return this
        val remaining = rows.filterNot { it.id == id }
        return copy(rows = remaining, pinnedId = if (id == pinnedId) remaining.first().id else pinnedId)
    }

    fun updateKeys(id: String, keys: List<TerminalKeySpec>): TerminalShortcutLayout {
        if (keys.size > SHORTCUT_COLUMNS) return this
        return copy(rows = rows.map { if (it.id == id) it.copy(keys = keys) else it })
    }

    companion object {
        val default by lazy {
            val presets = TerminalShortcutDefaults.presetGroups.flatMap { it.keys }.associateBy { it.id }
            fun row(id: String, vararg keys: String) = TerminalShortcutRow(id, keys.map(presets::getValue))
            TerminalShortcutLayout(
                rows = listOf(
                    row("main", "esc", "ctrl", "left", "down", "up", "right"),
                    row("navigation", "tab", "alt", "home", "end", "pgu", "pgd"),
                    row("control", "ctrl_c", "ctrl_d", "ctrl_b", "ctrl_l", "ctrl_r", "ctrl_z"),
                    row("function", "f1", "f2", "f3", "f4", "f5", "f6"),
                ),
                pinnedId = "main",
            )
        }

        fun fromLegacy(keys: List<TerminalKeySpec>): TerminalShortcutLayout {
            if (keys == TerminalShortcutDefaults.defaultPrimaryKeys) return default
            val rows = keys.chunked(SHORTCUT_COLUMNS).ifEmpty { listOf(emptyList()) }
                .mapIndexed { index, group -> TerminalShortcutRow("legacy_$index", group) }
            return TerminalShortcutLayout(rows, rows.first().id)
        }
    }
}
