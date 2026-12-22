package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.TerminalKeyKind
import io.github.zhengziyi0117.termkite.data.TerminalKeySequence
import io.github.zhengziyi0117.termkite.data.TerminalKeySpec
import io.github.zhengziyi0117.termkite.data.TerminalShortcutDefaults

private enum class CustomKeyEditorKind(val labelRes: Int) {
    TEXT(R.string.workspace_shortcut_text),
    CTRL(R.string.workspace_shortcut_ctrl),
    SPECIAL(R.string.workspace_shortcut_special),
    SEQUENCE(R.string.shortcut_sequence),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CustomShortcutDialog(
    initial: TerminalKeySpec?,
    onDismiss: () -> Unit,
    onConfirm: (TerminalKeySpec) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val initialKind = when (initial?.kind) {
        TerminalKeyKind.SEQUENCE -> CustomKeyEditorKind.SEQUENCE
        TerminalKeyKind.CTRL_CHAR -> CustomKeyEditorKind.CTRL
        TerminalKeyKind.VTERM_KEY -> CustomKeyEditorKind.SPECIAL
        else -> CustomKeyEditorKind.TEXT
    }
    var kind by rememberSaveable { mutableStateOf(initialKind) }
    var label by rememberSaveable { mutableStateOf(initial?.label.orEmpty()) }
    var textValue by rememberSaveable {
        mutableStateOf(
            if (initial?.kind == TerminalKeyKind.TEXT) initial.value else "",
        )
    }
    var ctrlChar by rememberSaveable {
        mutableStateOf(
            if (initial?.kind == TerminalKeyKind.CTRL_CHAR) initial.value else "c",
        )
    }
    var specialKey by rememberSaveable {
        mutableStateOf(
            if (initial?.kind == TerminalKeyKind.VTERM_KEY) initial.value else "ESCAPE",
        )
    }
    var sendEnter by rememberSaveable { mutableStateOf(initial?.sendEnter == true) }

    var notation by rememberSaveable {
        mutableStateOf(if (initial?.kind == TerminalKeyKind.SEQUENCE) initial.value else "Ctrl+b c")
    }
    val strokes = remember(notation) { TerminalKeySequence.parse(notation) }

    val canSave = when (kind) {
        CustomKeyEditorKind.SEQUENCE -> strokes != null && label.isNotBlank()
        CustomKeyEditorKind.TEXT -> textValue.isNotEmpty() && label.trim().isNotEmpty()
        CustomKeyEditorKind.CTRL -> ctrlChar.trim().isNotEmpty()
        CustomKeyEditorKind.SPECIAL -> specialKey.isNotEmpty()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial != null) stringResource(R.string.workspace_edit_shortcut) else stringResource(R.string.workspace_add_shortcut)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CustomKeyEditorKind.entries.forEach { choice ->
                        FilterChip(
                            selected = kind == choice,
                            onClick = { kind = choice },
                            label = { Text(stringResource(choice.labelRes)) },
                        )
                    }
                }

                when (kind) {
                    CustomKeyEditorKind.SEQUENCE -> {
                        OutlinedTextField(
                            value = label,
                            onValueChange = { if (it.length <= 12) label = it },
                            label = { Text(stringResource(R.string.workspace_key_label)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = notation,
                            onValueChange = { if (it.length <= TerminalKeySequence.MAX_LENGTH) notation = it },
                            label = { Text(stringResource(R.string.shortcut_sequence)) },
                            placeholder = { Text("Ctrl+b c") },
                            singleLine = true,
                            isError = notation.isNotBlank() && strokes == null,
                            supportingText = {
                                Text(stringResource(
                                    if (notation.isNotBlank() && strokes == null) R.string.shortcut_sequence_invalid
                                    else R.string.shortcut_sequence_hint,
                                ))
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (strokes != null) {
                            Text(
                                stringResource(R.string.shortcut_sequence_description, TerminalKeySequence.normalized(notation, " → ")),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                    CustomKeyEditorKind.TEXT -> {
                        OutlinedTextField(
                            value = label,
                            onValueChange = { if (it.length <= 12) label = it },
                            label = { Text(stringResource(R.string.workspace_key_label_example)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = textValue,
                            onValueChange = {
                                textValue = it
                                if (label.isBlank() && it.length <= 6) {
                                    label = it
                                }
                            },
                            label = { Text(stringResource(R.string.workspace_send_text_example)) },
                            singleLine = false,
                            maxLines = 3,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { sendEnter = !sendEnter }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = stringResource(R.string.workspace_send_then_enter),
                                style = MaterialTheme.typography.bodyMedium,
                                color = cs.onSurface,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(checked = sendEnter, onCheckedChange = { sendEnter = it })
                        }
                    }

                    CustomKeyEditorKind.CTRL -> {
                        OutlinedTextField(
                            value = ctrlChar,
                            onValueChange = { next ->
                                val filtered = next.filter { !it.isWhitespace() }.take(1)
                                ctrlChar = filtered
                                if (filtered.isNotEmpty()) {
                                    label = "^${filtered.uppercase()}"
                                }
                            },
                            label = { Text(stringResource(R.string.workspace_ctrl_example)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedTextField(
                            value = label,
                            onValueChange = { if (it.length <= 10) label = it },
                            label = { Text(stringResource(R.string.workspace_key_label)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }

                    CustomKeyEditorKind.SPECIAL -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            TerminalShortcutDefaults.specialVTermOptions.forEach { (code, optLabel) ->
                                val selected = specialKey == code
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) cs.primaryContainer else cs.surfaceContainerHigh,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable {
                                            specialKey = code
                                            label = optLabel
                                        },
                                ) {
                                    Text(
                                        text = optLabel,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) cs.onPrimaryContainer else cs.onSurface,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                        OutlinedTextField(
                            value = label,
                            onValueChange = { if (it.length <= 10) label = it },
                            label = { Text(stringResource(R.string.workspace_key_label)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = canSave,
                onClick = {
                    val id = initial?.id ?: "custom_${System.currentTimeMillis()}"
                    val created = when (kind) {
                        CustomKeyEditorKind.SEQUENCE -> TerminalKeySpec(
                            id = id, label = label.trim(), kind = TerminalKeyKind.SEQUENCE,
                            value = TerminalKeySequence.normalized(notation),
                        )
                        CustomKeyEditorKind.TEXT -> TerminalKeySpec(
                            id = id,
                            label = label.trim(),
                            kind = TerminalKeyKind.TEXT,
                            value = textValue,
                            sendEnter = sendEnter,
                        )
                        CustomKeyEditorKind.CTRL -> {
                            val ch = ctrlChar.trim().lowercase().take(1)
                            TerminalKeySpec(
                                id = id,
                                label = label.trim().ifEmpty { "^${ch.uppercase()}" },
                                kind = TerminalKeyKind.CTRL_CHAR,
                                value = ch,
                            )
                        }
                        CustomKeyEditorKind.SPECIAL -> TerminalKeySpec(
                            id = id,
                            label = label.trim().ifEmpty { specialKey },
                            kind = TerminalKeyKind.VTERM_KEY,
                            value = specialKey,
                            repeatable = specialKey in setOf("UP", "DOWN", "LEFT", "RIGHT", "HOME", "END", "PAGEUP", "PAGEDOWN", "DEL", "BACKSPACE"),
                        )
                    }
                    onConfirm(created)
                },
            ) {
                Text(stringResource(R.string.workspace_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.workspace_cancel))
            }
        },
    )
}
