package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.TerminalKeyKind
import io.github.zhengziyi0117.termkite.data.TerminalKeyPresetCategory
import io.github.zhengziyi0117.termkite.data.TerminalKeySpec
import io.github.zhengziyi0117.termkite.data.TerminalShortcutDefaults

private enum class CustomKeyEditorKind(val labelRes: Int) {
    TEXT(R.string.workspace_shortcut_text),
    CTRL(R.string.workspace_shortcut_ctrl),
    SPECIAL(R.string.workspace_shortcut_special),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TerminalShortcutEditorSheet(
    primaryKeys: List<TerminalKeySpec>,
    secondaryKeys: List<TerminalKeySpec>,
    onSaveKeys: (primary: List<TerminalKeySpec>, secondary: List<TerminalKeySpec>) -> Unit,
    onDismiss: () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    var selectedPage by remember { mutableIntStateOf(0) }
    var editingIndex by remember { mutableStateOf<Int?>(null) }
    var showCreateDialog by remember { mutableStateOf(false) }

    val resolvedPrimary = primaryKeys.ifEmpty { TerminalShortcutDefaults.defaultPrimaryKeys }
    val resolvedSecondary = secondaryKeys.ifEmpty { TerminalShortcutDefaults.defaultSecondaryKeys }
    val activeKeys = if (selectedPage == 0) resolvedPrimary else resolvedSecondary

    fun updateActiveKeys(next: List<TerminalKeySpec>) {
        if (selectedPage == 0) {
            onSaveKeys(next, resolvedSecondary)
        } else {
            onSaveKeys(resolvedPrimary, next)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 640.dp)
                .padding(horizontal = ExpressiveTokens.ScreenPadding)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        ) {
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.workspace_shortcut_editor_title),
                            style = MaterialTheme.typography.titleLarge,
                            color = cs.onSurface,
                        )
                        Text(
                            text = stringResource(R.string.workspace_shortcut_editor_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    TextButton(
                        onClick = {
                            onSaveKeys(
                                TerminalShortcutDefaults.defaultPrimaryKeys,
                                TerminalShortcutDefaults.defaultSecondaryKeys,
                            )
                        },
                    ) {
                        Icon(
                            Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.workspace_restore_defaults))
                    }
                }
            }

            item(key = "page_switch") {
                ExpressiveSegmentedGroup(
                    options = listOf(
                        SegmentedOption(0, stringResource(R.string.workspace_shortcut_main_count, resolvedPrimary.size)),
                        SegmentedOption(1, stringResource(R.string.workspace_shortcut_extra_count, resolvedSecondary.size)),
                    ),
                    selected = selectedPage,
                    onSelect = { selectedPage = it },
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }

            item(key = "add_custom") {
                FilledTonalButton(
                    onClick = {
                        editingIndex = null
                        showCreateDialog = true
                    },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 6.dp),
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.workspace_add_shortcut))
                }
            }

            item(key = "current_header") {
                ExpressiveSectionHeader(stringResource(R.string.workspace_current_keys), count = activeKeys.size)
            }

            itemsIndexed(
                activeKeys,
                key = { idx, item -> "cur_${selectedPage}_${item.id}_$idx" },
            ) { idx, spec ->
                ExpressiveGroupedRow(shape = groupedItemShape(idx, activeKeys.size)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = cs.surfaceContainerHighest,
                            modifier = Modifier
                                .widthIn(min = 42.dp)
                                .height(32.dp),
                        ) {
                            Box(
                                modifier = Modifier.padding(horizontal = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    text = localizedTerminalKeyLabel(spec),
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 11.5.sp,
                                    color = cs.primary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = localizedTerminalKeyLabel(spec),
                                style = MaterialTheme.typography.titleSmall,
                                color = cs.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = localizedTerminalKeyDescription(spec),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (spec.kind == TerminalKeyKind.TEXT || spec.kind == TerminalKeyKind.CTRL_CHAR) {
                            ExpressiveIconButton(
                                icon = Icons.Rounded.Edit,
                                contentDescription = stringResource(R.string.workspace_edit_key, localizedTerminalKeyLabel(spec)),
                                size = 34.dp,
                                iconSize = 17.dp,
                                onClick = {
                                    editingIndex = idx
                                    showCreateDialog = true
                                },
                            )
                        }

                        ExpressiveIconButton(
                            icon = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.workspace_move_key_up, localizedTerminalKeyLabel(spec)),
                            size = 34.dp,
                            iconSize = 18.dp,
                            enabled = idx > 0,
                            onClick = {
                                if (idx > 0) {
                                    val mutable = activeKeys.toMutableList()
                                    val moved = mutable.removeAt(idx)
                                    mutable.add(idx - 1, moved)
                                    updateActiveKeys(mutable)
                                }
                            },
                        )

                        ExpressiveIconButton(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.workspace_move_key_down, localizedTerminalKeyLabel(spec)),
                            size = 34.dp,
                            iconSize = 18.dp,
                            enabled = idx < activeKeys.lastIndex,
                            onClick = {
                                if (idx < activeKeys.lastIndex) {
                                    val mutable = activeKeys.toMutableList()
                                    val moved = mutable.removeAt(idx)
                                    mutable.add(idx + 1, moved)
                                    updateActiveKeys(mutable)
                                }
                            },
                        )

                        ExpressiveIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.workspace_remove_key, localizedTerminalKeyLabel(spec)),
                            size = 34.dp,
                            iconSize = 17.dp,
                            enabled = activeKeys.size > 1,
                            contentColor = cs.error,
                            onClick = {
                                if (activeKeys.size > 1) {
                                    val mutable = activeKeys.toMutableList()
                                    mutable.removeAt(idx)
                                    updateActiveKeys(mutable)
                                }
                            },
                        )
                    }
                }
            }

            item(key = "presets_intro") {
                Spacer(Modifier.height(12.dp))
                ExpressiveSectionHeader(
                    stringResource(if (selectedPage == 0) R.string.workspace_add_to_main else R.string.workspace_add_to_extra),
                )
            }

            TerminalShortcutDefaults.presetGroups.forEach { group ->
                item(key = "preset_${group.category}") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = stringResource(
                                when (group.category) {
                                    TerminalKeyPresetCategory.CONTROLS -> R.string.workspace_preset_controls
                                    TerminalKeyPresetCategory.NAVIGATION -> R.string.workspace_preset_navigation
                                    TerminalKeyPresetCategory.MODIFIERS -> R.string.workspace_preset_modifiers
                                    TerminalKeyPresetCategory.SYMBOLS -> R.string.workspace_preset_symbols
                                    TerminalKeyPresetCategory.TOOLS -> R.string.workspace_preset_tools
                                },
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            color = cs.onSurfaceVariant,
                            modifier = Modifier.padding(start = 4.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            group.keys.forEach { preset ->
                                val alreadyPresent = activeKeys.any {
                                    it.kind == preset.kind &&
                                        it.value.equals(preset.value, ignoreCase = preset.kind != TerminalKeyKind.TEXT)
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (alreadyPresent) cs.secondaryContainer else cs.surfaceContainerHigh,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            val suffix = System.nanoTime().toString().takeLast(5)
                                            updateActiveKeys(
                                                activeKeys + preset.copy(id = "${preset.id}_$suffix"),
                                            )
                                        },
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        Text(
                                            text = "+ " + localizedTerminalKeyLabel(preset),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (alreadyPresent) cs.onSecondaryContainer else cs.onSurface,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        val editingSpec = editingIndex?.let { activeKeys.getOrNull(it) }
        CustomShortcutDialog(
            initial = editingSpec,
            onDismiss = {
                showCreateDialog = false
                editingIndex = null
            },
            onConfirm = { newSpec ->
                val mutable = activeKeys.toMutableList()
                val idx = editingIndex
                if (idx != null && idx in mutable.indices) {
                    mutable[idx] = newSpec
                } else {
                    mutable.add(newSpec)
                }
                updateActiveKeys(mutable)
                showCreateDialog = false
                editingIndex = null
            },
        )
    }
}

@Composable
private fun CustomShortcutDialog(
    initial: TerminalKeySpec?,
    onDismiss: () -> Unit,
    onConfirm: (TerminalKeySpec) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val initialKind = when (initial?.kind) {
        TerminalKeyKind.CTRL_CHAR -> CustomKeyEditorKind.CTRL
        TerminalKeyKind.VTERM_KEY -> CustomKeyEditorKind.SPECIAL
        else -> CustomKeyEditorKind.TEXT
    }
    var kind by remember { mutableStateOf(initialKind) }
    var label by remember { mutableStateOf(initial?.label.orEmpty()) }
    var textValue by remember {
        mutableStateOf(
            if (initial?.kind == TerminalKeyKind.TEXT) initial.value else "",
        )
    }
    var ctrlChar by remember {
        mutableStateOf(
            if (initial?.kind == TerminalKeyKind.CTRL_CHAR) initial.value else "c",
        )
    }
    var specialKey by remember {
        mutableStateOf(
            if (initial?.kind == TerminalKeyKind.VTERM_KEY) initial.value else "ESCAPE",
        )
    }
    var sendEnter by remember { mutableStateOf(initial?.sendEnter == true) }

    val canSave = when (kind) {
        CustomKeyEditorKind.TEXT -> textValue.isNotEmpty() && label.trim().isNotEmpty()
        CustomKeyEditorKind.CTRL -> ctrlChar.trim().isNotEmpty()
        CustomKeyEditorKind.SPECIAL -> specialKey.isNotEmpty()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial != null) stringResource(R.string.workspace_edit_shortcut) else stringResource(R.string.workspace_add_shortcut)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                ExpressiveSegmentedGroup(
                    options = CustomKeyEditorKind.entries.map { SegmentedOption(it, stringResource(it.labelRes)) },
                    selected = kind,
                    onSelect = { selectedKind ->
                        kind = selectedKind
                        if (label.isBlank() && selectedKind == CustomKeyEditorKind.SPECIAL) {
                            label = TerminalShortcutDefaults.specialVTermOptions
                                .firstOrNull { it.first == specialKey }?.second ?: specialKey
                        }
                    },
                )

                when (kind) {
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
                            repeatable = specialKey in setOf("UP", "DOWN", "LEFT", "RIGHT", "HOME", "END", "PAGEUP", "PAGEDOWN", "DEL"),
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
