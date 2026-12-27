package io.github.zhengziyi0117.termkite.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FormatSize
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.CursorStyle
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSegmentedGroup
import io.github.zhengziyi0117.termkite.ui.components.SegmentedOption
import io.github.zhengziyi0117.termkite.ui.components.TerminalShortcutEditorSheet
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.loadTerminalTypeface
import io.github.zhengziyi0117.termkite.ui.theme.TerminalTheme
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import java.util.Locale

@Composable
internal fun TerminalSettings(
    preferences: AppPreferences,
    onUpdatePreferences: ((AppPreferences) -> AppPreferences) -> Unit,
    onImportCustomFont: (Uri, (Result<String>) -> Unit) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val context = LocalContext.current
    var fontImporting by remember { mutableStateOf(false) }
    var fontImportResult by remember { mutableStateOf<Result<String>?>(null) }
    var showShortcutEditor by remember { mutableStateOf(false) }

    val fontPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            fontImporting = true
            fontImportResult = null
            onImportCustomFont(uri) { result ->
                fontImporting = false
                fontImportResult = result
            }
        }
    }

    val selectedTerminalTheme = remember(preferences.terminalThemeId) {
        TerminalThemes.byId(preferences.terminalThemeId)
    }

    val previewFontFamily = remember(preferences.terminalFontFamily, preferences.customFontPath) {
        FontFamily(loadTerminalTypeface(context, preferences.terminalFontFamily, preferences.customFontPath))
    }

    SettingsList {
        item(key = "term_preview_and_palette") {
            ExpressiveGroupedRow(shape = groupedItemShape(0, 4)) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Compare cursor, CJK width, ambiguous glyphs and TUI alignment in the selected face.
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color(selectedTerminalTheme.background))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        val promptText = buildAnnotatedString {
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.ansi[2]), fontWeight = FontWeight.Bold)) {
                                append("dev@kite")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.foreground))) {
                                append(":")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.ansi[4]), fontWeight = FontWeight.Bold)) {
                                append("~/app")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.foreground))) {
                                append("$ ")
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.cursor))) {
                                append(
                                    when (preferences.cursorStyle) {
                                        CursorStyle.BAR -> "│"
                                        CursorStyle.BLOCK -> "█"
                                        CursorStyle.UNDERLINE -> "_"
                                    },
                                )
                            }
                            withStyle(SpanStyle(color = Color(selectedTerminalTheme.foreground))) {
                                append("\n│中文│ 0O Il1\n│ABCD│ 012345")
                            }
                        }
                        Text(
                            text = promptText,
                            fontFamily = previewFontFamily,
                            fontSize = preferences.terminalFontSizeSp.sp,
                            softWrap = false,
                        )
                    }

                    // Compact color swatch strip
                    LazyRow(modifier = Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(TerminalThemes.all, key = { it.id }) { theme ->
                            CompactThemeChip(
                                theme = theme,
                                selected = preferences.terminalThemeId == theme.id,
                                onClick = { onUpdatePreferences { it.copy(terminalThemeId = theme.id) } },
                            )
                        }
                    }
                }
            }
        }
        item(key = "term_font_cursor") {
            ExpressiveGroupedRow(shape = groupedItemShape(1, 4)) {
                Column(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TerminalFontSetting(
                        prefs = preferences,
                        importing = fontImporting,
                        importResult = fontImportResult,
                        onSelect = { family ->
                            fontImportResult = null
                            onUpdatePreferences { it.copy(terminalFontFamily = family) }
                        },
                        // Some document providers mark valid fonts as application/octet-stream.
                        onImport = { fontPicker.launch(arrayOf("*/*")) },
                    )
                    // Cursor style
                    ExpressiveSegmentedGroup(
                        options = listOf(
                            SegmentedOption(CursorStyle.BAR, stringResource(R.string.home_cursor_bar)),
                            SegmentedOption(CursorStyle.BLOCK, stringResource(R.string.home_cursor_block)),
                            SegmentedOption(CursorStyle.UNDERLINE, stringResource(R.string.home_cursor_underline)),
                        ),
                        selected = preferences.cursorStyle,
                        onSelect = { style -> onUpdatePreferences { it.copy(cursorStyle = style) } },
                        height = 48.dp,
                    )
                }
            }
        }
        item(key = "term_sliders") {
            ExpressiveGroupedRow(shape = groupedItemShape(2, 4)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val fontSizeLabel = stringResource(R.string.home_font_size)
                    Icon(Icons.Outlined.FormatSize, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(24.dp))
                    Slider(
                        value = preferences.terminalFontSizeSp,
                        onValueChange = { v -> onUpdatePreferences { it.copy(terminalFontSizeSp = v) } },
                        valueRange = 8.5f..24f,
                        modifier = Modifier.weight(1f).semantics { contentDescription = fontSizeLabel },
                    )
                    Text(
                        text = terminalSizeLabel(preferences.terminalFontSizeSp),
                        fontFamily = FontFamily.Monospace,
                        style = MaterialTheme.typography.labelMedium,
                        color = cs.primary,
                        modifier = Modifier.widthIn(min = 30.dp),
                    )
                }
            }
        }
        item(key = "term_shortcuts") {
            SettingsLinkRow(
                icon = Icons.Outlined.Keyboard,
                title = stringResource(R.string.home_terminal_shortcuts),
                subtitle = pluralStringResource(
                    R.plurals.home_shortcut_key_count,
                    preferences.terminalPrimaryKeys.size,
                    preferences.terminalPrimaryKeys.size,
                ),
                shape = groupedItemShape(3, 4),
                onClick = { showShortcutEditor = true },
            )
        }
    }

    if (showShortcutEditor) {
        TerminalShortcutEditorSheet(
            keys = preferences.terminalPrimaryKeys,
            onSaveKeys = { next ->
                onUpdatePreferences {
                    it.copy(terminalPrimaryKeys = next)
                }
            },
            onDismiss = { showShortcutEditor = false },
        )
    }
}

@Composable
private fun CompactThemeChip(
    theme: TerminalTheme,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val shape = CircleShape
    Row(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(shape)
            .background(Color(theme.background))
            .then(
                if (selected) Modifier.border(2.dp, cs.primary, shape)
                else Modifier,
            )
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            listOf(theme.ansi[1], theme.ansi[2], theme.ansi[4]).forEach { c ->
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(Color(c)),
                )
            }
        }
        Text(
            text = theme.name,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(theme.foreground),
            maxLines = 1,
        )
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = null,
                tint = Color(theme.cursor),
                modifier = Modifier.size(13.dp),
            )
        }
    }
}

internal fun terminalSizeLabel(size: Float) = String.format(Locale.US, "%.1f", size).removeSuffix(".0")
