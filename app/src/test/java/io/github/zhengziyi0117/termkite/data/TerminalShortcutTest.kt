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
}
