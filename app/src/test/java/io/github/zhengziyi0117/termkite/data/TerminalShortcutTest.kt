package io.github.zhengziyi0117.termkite.data

import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.connectbot.terminal.VTermKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalShortcutTest {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun decodesLegacyPreferencesWithAndWithoutRemovedSecondaryKeys() {
        val legacyJson = """{"themeMode":"DARK","terminalThemeId":"tokyo_night","terminalFontSizeSp":14.0}"""
        val decoded = json.decodeFromString<AppPreferences>(legacyJson)
        assertTrue(decoded.terminalMouseReporting)
        assertEquals(TerminalShortcutDefaults.defaultPrimaryKeys, decoded.terminalPrimaryKeys)

        val oldTwoRowJson = """{"terminalPrimaryKeys":[{"id":"esc","label":"ESC","kind":"VTERM_KEY","value":"ESCAPE"}],"terminalSecondaryKeys":[{"id":"pipe","label":"|","kind":"TEXT","value":"|"}]}"""
        val migrated = json.decodeFromString<AppPreferences>(oldTwoRowJson)
        assertEquals(1, migrated.terminalPrimaryKeys.size)
        assertEquals("esc", migrated.terminalPrimaryKeys[0].id)
    }

    @Test
    fun defaultLayoutHasSixVisibleSlotsAndAllFourBuiltInRows() {
        val oldDefault = json.encodeToString(TerminalShortcutDefaults.defaultPrimaryKeys)
        val prefs = json.decodeFromString<AppPreferences>("""{"terminalPrimaryKeys":$oldDefault}""")
        val layout = prefs.terminalShortcutLayout
        assertEquals(AppPreferences().terminalShortcutLayout, layout)
        assertEquals(listOf(6, 6, 6, 6), layout.rows.map { it.keys.size })
        assertEquals(listOf("esc", "ctrl", "left", "down", "up", "right"), layout.pinned.keys.map { it.id })
        assertTrue(layout.pinned.keys.drop(2).all { it.repeatable })
        assertEquals(listOf("tab", "alt", "home", "end", "pgu", "pgd"), layout.rows[1].keys.map { it.id })
        val ctrlB = layout.rows[2].keys[2]
        assertEquals(TerminalKeyKind.CTRL_CHAR, ctrlB.kind)
        assertEquals("b", ctrlB.value)
        assertEquals((1..6).map { "F$it" }, layout.rows.last().keys.map { it.value })
    }

    @Test
    fun legacyFlatBarSplitsInOrderWithoutLosingDuplicatesOrCommands() {
        val keys = List(13) { i -> TerminalKeySpec("same", "K$i", TerminalKeyKind.TEXT, "echo $i", sendEnter = true) }
        val encoded = json.encodeToString(keys)
        val layout = json.decodeFromString<AppPreferences>("""{"terminalPrimaryKeys":$encoded}""").terminalShortcutLayout
        assertEquals(listOf(6, 6, 1), layout.rows.map { it.keys.size })
        assertEquals(keys.take(6), layout.pinned.keys)
        assertEquals(keys, layout.rows.flatMap { it.keys })
        val empty = json.decodeFromString<AppPreferences>("""{"terminalPrimaryKeys":[]}""").terminalShortcutLayout
        assertTrue(empty.pinned.keys.isEmpty())
        assertEquals(empty, empty.remove(empty.pinnedId))
    }

    @Test
    fun unusableRowsFallBackToTheLegacyBarWithoutResettingOtherSettings() {
        val row = """{"id":"duplicate","keys":[]}"""
        for (rows in listOf("[]", "[$row,$row]")) {
            val prefs = json.decodeFromString<AppPreferences>(
                """{"terminalFontSizeSp":16,"terminalPrimaryKeys":[],"savedTerminalShortcuts":{"rows":$rows,"pinnedId":"x"}}""",
            )
            assertEquals(16f, prefs.terminalFontSizeSp)
            assertTrue(prefs.terminalShortcutLayout.pinned.keys.isEmpty())
        }
    }

    @Test
    fun pinSurvivesReorderAndSaveAndFallsBackWhenDeleted() {
        val base = TerminalShortcutLayout.default
        val row = base.rows[2]
        val moved = base.copy(pinnedId = row.id).move(row.id, -1)
        assertEquals(row, moved.rows[1])
        assertEquals(row, moved.pinned)
        assertEquals(moved, moved.updateKeys(row.id, row.keys + row.keys.first()))
        val edited = moved.updateKeys(row.id, row.keys.reversed())
        val prefs = AppPreferences().withShortcutLayout(edited)
        val decoded = json.decodeFromString<AppPreferences>(json.encodeToString(prefs))
        assertEquals(edited, decoded.terminalShortcutLayout)
        assertEquals(row.keys.reversed(), decoded.terminalShortcutLayout.pinned.keys)
        assertEquals(row.keys.reversed(), decoded.terminalPrimaryKeys)
        assertEquals(row.id, edited.remove(base.pinned.id).pinnedId)
        assertEquals(base.pinned, edited.remove(row.id).pinned)
    }

    @Test
    fun roundTripsCustomTerminalShortcuts() {
        val custom = AppPreferences(
            terminalMouseReporting = false,
            terminalPrimaryKeys = listOf(
                TerminalKeySpec("gs", "gs", TerminalKeyKind.TEXT, "git status", sendEnter = true),
                TerminalKeySpec("ctrl_b", "^B", TerminalKeyKind.CTRL_CHAR, "b"),
            ),
        )
        val encoded = json.encodeToString(custom)
        val decoded = json.decodeFromString<AppPreferences>(encoded)
        assertEquals(false, decoded.terminalMouseReporting)
        assertEquals(2, decoded.terminalPrimaryKeys.size)
        assertEquals("git status", decoded.terminalPrimaryKeys[0].value)
        assertTrue(decoded.terminalPrimaryKeys[0].sendEnter)
        assertEquals(TerminalKeyKind.CTRL_CHAR, decoded.terminalPrimaryKeys[1].kind)
    }

    @Test
    fun builtInActionKeysKeepTheirStoredIdsAndDispatchValues() {
        val toolPresets = TerminalShortcutDefaults.presetGroups
            .single { it.category == TerminalKeyPresetCategory.TOOLS }
        assertEquals(
            listOf("compose" to "COMPOSE", "selection" to "SELECTION", "paste" to "PASTE"),
            toolPresets.keys.map { it.id to it.value },
        )
    }

    @Test
    fun backspacePresetIsRepeatableAndResolvesToVTermKey() {
        val controls = TerminalShortcutDefaults.presetGroups
            .single { it.category == TerminalKeyPresetCategory.CONTROLS }
        val backspace = controls.keys.single { it.id == "backspace" }
        assertEquals(TerminalKeyKind.VTERM_KEY, backspace.kind)
        assertEquals("BACKSPACE", backspace.value)
        assertTrue(backspace.repeatable)
        assertEquals(VTermKey.BACKSPACE, TerminalShortcutDefaults.resolveVTermKeyCode("backspace"))
        assertTrue(TerminalShortcutDefaults.specialVTermOptions.any { it.first == "BACKSPACE" })
    }

    @Test
    fun encodesTextShortcutsAndResolvesVTermKeys() {
        val snippet = TerminalKeySpec("gs", "gs", TerminalKeyKind.TEXT, "git status\npwd", sendEnter = true)
        assertEquals("git status\rpwd\r", String(TerminalShortcutDefaults.encodeTextShortcut(snippet), Charsets.UTF_8))

        val plain = TerminalKeySpec("pipe", "|", TerminalKeyKind.TEXT, "|", sendEnter = false)
        assertEquals("|", String(TerminalShortcutDefaults.encodeTextShortcut(plain), Charsets.UTF_8))

        assertEquals(VTermKey.ESCAPE, TerminalShortcutDefaults.resolveVTermKeyCode("escape"))
        assertEquals(VTermKey.UP, TerminalShortcutDefaults.resolveVTermKeyCode("up"))
        assertEquals(VTermKey.FUNCTION_12, TerminalShortcutDefaults.resolveVTermKeyCode("F12"))
        assertEquals(null, TerminalShortcutDefaults.resolveVTermKeyCode("unknown"))
    }

    @Test
    fun tmuxAndEnterAreTypedTerminalEventsNotPastedText() {
        val tmux = TerminalShortcutDefaults.presetGroups.single { it.category == TerminalKeyPresetCategory.TMUX }
        assertEquals(listOf("Ctrl+b c", "Ctrl+b n", "Ctrl+b p", "Ctrl+b d"), tmux.keys.map { it.value })
        for (preset in tmux.keys) {
            assertEquals(TerminalKeyKind.SEQUENCE, preset.kind)
            val calls = mutableListOf<String>()
            assertTrue(TerminalKeySequence.dispatch(
                preset.value,
                key = { mods, code -> calls += "key:$mods:$code" },
                character = { mods, cp -> calls += "$mods:${cp.toChar()}" },
            ))
            assertEquals(listOf("4:b", "0:${preset.value.last()}"), calls)
        }
        assertEquals(listOf(SequenceStroke.Key(0, VTermKey.ENTER)), TerminalKeySequence.parse("Enter"))
        assertEquals(
            listOf(SequenceStroke.Character(4, 'a'.code), SequenceStroke.Key(1, VTermKey.TAB),
                SequenceStroke.Character(2, '+'.code), SequenceStroke.Character(0, ' '.code)),
            TerminalKeySequence.parse(" Ctrl+A  Shift+Tab Alt+Plus Space "),
        )
    }

    @Test
    fun rejectsInvalidOrOversizedSequencesBeforeSendingAPrefix() {
        for (notation in listOf("", "   ", "Ctrl+b unknown", "ctrl++b", "Ctrl+Ctrl+c", "Alt+",
                "Ctrl+b\nc", "Ctrl+b\tc", "x".repeat(161), List(17) { "x" }.joinToString(" "))) {
            var calls = 0
            assertEquals(false, TerminalKeySequence.dispatch(notation, { _, _ -> calls++ }, { _, _ -> calls++ }))
            assertEquals(0, calls)
        }
        assertEquals(16, TerminalKeySequence.parse(List(16) { "F2" }.joinToString(" "))?.size)
    }

    @Test
    fun preservesCustomLabelsOrderAndAnIntentionallyEmptyRow() {
        val prefs = AppPreferences(
            terminalPrimaryKeys = listOf(
                TerminalKeySpec("custom1", "New", TerminalKeyKind.SEQUENCE, "Ctrl+a c"),
                TerminalKeySpec("return", "Go", TerminalKeyKind.VTERM_KEY, "ENTER"),
            ),
        )
        val decoded = json.decodeFromString<AppPreferences>(json.encodeToString(prefs))
        assertEquals(prefs.terminalPrimaryKeys, decoded.terminalPrimaryKeys)

        val emptyPrefs = AppPreferences(terminalPrimaryKeys = emptyList())
        val decodedEmpty = json.decodeFromString<AppPreferences>(json.encodeToString(emptyPrefs))
        assertTrue(decodedEmpty.terminalPrimaryKeys.isEmpty())
    }
}
