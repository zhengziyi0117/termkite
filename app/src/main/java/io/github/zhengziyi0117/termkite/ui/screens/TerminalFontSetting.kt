package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.FontTooLarge
import io.github.zhengziyi0117.termkite.data.InvalidFont
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.data.TerminalFontFiles

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TerminalFontSetting(
    prefs: AppPreferences,
    importing: Boolean,
    importResult: Result<String>?,
    onSelect: (TerminalFontFamily) -> Unit,
    onImport: () -> Unit,
) {
    val options = buildList {
        add(TerminalFontFamily.JETBRAINS_MONO to "JetBrains Mono")
        add(TerminalFontFamily.SYSTEM_MONO to stringResource(R.string.home_system_monospace))
        if (prefs.customFontPath != null) {
            add(TerminalFontFamily.CUSTOM to (prefs.customFontName ?: stringResource(R.string.home_custom)))
        }
    }
    val selected = options.firstOrNull { it.first == prefs.terminalFontFamily } ?: options.first()
    var expanded by remember { mutableStateOf(false) }
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.font_setting_title), style = MaterialTheme.typography.titleSmall)
        Box {
            OutlinedButton(onClick = { expanded = true }, enabled = !importing) {
                Text(selected.second, modifier = Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ArrowDropDown, contentDescription = null)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { (family, label) ->
                    DropdownMenuItem(
                        text = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                        trailingIcon = { if (family == selected.first) Icon(Icons.Rounded.Check, contentDescription = stringResource(R.string.font_selected)) },
                        onClick = { onSelect(family); expanded = false },
                    )
                }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(onClick = onImport, enabled = !importing) {
                Text(stringResource(if (importing) R.string.font_importing else R.string.home_import_font))
            }
            TextButton(onClick = { onSelect(TerminalFontFamily.JETBRAINS_MONO) }, enabled = !importing && selected.first != TerminalFontFamily.JETBRAINS_MONO) {
                Text(stringResource(R.string.font_use_default))
            }
        }
        val message = when {
            importResult == null -> stringResource(R.string.font_import_hint, TerminalFontFiles.MAX_MIB)
            importResult.isSuccess -> stringResource(R.string.home_font_imported, importResult.getOrThrow())
            else -> when (importResult.exceptionOrNull()) {
                is FontTooLarge -> stringResource(R.string.font_import_large, TerminalFontFiles.MAX_MIB)
                is InvalidFont -> stringResource(R.string.font_import_invalid)
                else -> stringResource(R.string.font_import_failed)
            }
        }
        Text(
            message,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall,
            color = if (importResult?.isFailure == true) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
