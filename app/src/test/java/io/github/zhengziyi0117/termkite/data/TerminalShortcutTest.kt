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
    fun decodesLegacyPreferencesWithoutShortcutFieldsToSensibleDefaults() {
        val legacyJson = """{"themeMode":"DARK","terminalThemeId":"tokyo_night","terminalFontSizeSp":14.0}"""
        val decoded = json.decodeFromString<AppPreferences>(legacyJson)
        assertTrue(decoded.terminalMouseReporting)
        assertEquals(TerminalShortcutDefaults.defaultPrimaryKeys, decoded.terminalPrimaryKeys)
        assertEquals(TerminalShortcutDefaults.defaultSecondaryKeys, decoded.terminalSecondaryKeys)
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
        val storedActionKeys = TerminalShortcutDefaults.defaultSecondaryKeys
            .filter { it.kind == TerminalKeyKind.ACTION }
        assertEquals(
            listOf("compose" to "COMPOSE", "selection" to "SELECTION", "paste" to "PASTE"),
            storedActionKeys.map { it.id to it.value },
        )
        val toolPresets = TerminalShortcutDefaults.presetGroups
            .single { it.category == TerminalKeyPresetCategory.TOOLS }
        assertEquals(storedActionKeys, toolPresets.keys)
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
            terminalSecondaryKeys = emptyList(),
        )
        val decoded = json.decodeFromString<AppPreferences>(json.encodeToString(prefs))
        assertEquals(prefs.terminalPrimaryKeys, decoded.terminalPrimaryKeys)
        assertTrue(decoded.terminalSecondaryKeys.isEmpty())
    }
}
