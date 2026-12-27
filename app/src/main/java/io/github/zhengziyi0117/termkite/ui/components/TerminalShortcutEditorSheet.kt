package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.gestures.detectVerticalDragGestures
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.SHORTCUT_COLUMNS
import io.github.zhengziyi0117.termkite.data.TerminalKeyKind
import io.github.zhengziyi0117.termkite.data.TerminalKeyPresetCategory
import io.github.zhengziyi0117.termkite.data.TerminalKeySpec
import io.github.zhengziyi0117.termkite.data.TerminalShortcutDefaults
import io.github.zhengziyi0117.termkite.data.TerminalShortcutLayout
import io.github.zhengziyi0117.termkite.data.TerminalShortcutRow
import java.util.UUID
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TerminalShortcutEditorSheet(
    layout: TerminalShortcutLayout,
    onSave: (TerminalShortcutLayout) -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf(layout) }
    var editing by remember { mutableStateOf<String?>(null) }
    var confirmReset by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Row(
            Modifier.padding(start = ExpressiveTokens.ScreenPadding, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.workspace_shortcut_editor_title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
            TextButton(onClick = {
                if (draft != layout) onSave(draft)
                onDismiss()
            }) { Text(stringResource(R.string.shortcut_done)) }
        }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxWidth().heightIn(max = 640.dp)
                .padding(horizontal = ExpressiveTokens.ScreenPadding).padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
        ) {
            item {
                ExpressiveSectionHeader(stringResource(R.string.shortcut_bar))
                ShortcutStrip(draft.pinned.keys)
                Text(
                    stringResource(R.string.workspace_shortcut_editor_hint),
                    Modifier.padding(start = 4.dp, top = 6.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                )
                ExpressiveSectionHeader(stringResource(R.string.shortcut_layout), trailing = {
                    TextButton(onClick = {
                        val row = TerminalShortcutRow(UUID.randomUUID().toString(), emptyList())
                        draft = draft.copy(rows = draft.rows + row)
                        editing = row.id
                        list.requestScrollToItem(draft.rows.size)
                    }) {
                        Icon(Icons.Rounded.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.shortcut_add_row))
                    }
                })
            }
            itemsIndexed(draft.rows, key = { _, row -> row.id }) { index, row ->
                val expanded = editing == row.id
                ShortcutRowItem(
                    row, index, draft.rows.size, pinned = draft.pinned.id == row.id, expanded = expanded,
                    onPin = { draft = draft.copy(pinnedId = row.id) },
                    onMove = { draft = draft.move(row.id, it) },
                    onEdit = { editing = if (expanded) null else row.id },
                    onRemove = {
                        draft = draft.remove(row.id)
                        editing = null
                    },
                    onKeysChange = { draft = draft.updateKeys(row.id, it) },
                )
            }
            item {
                TextButton(onClick = { confirmReset = true }) {
                    Text(stringResource(R.string.workspace_restore_defaults))
                }
            }
        }
    }
    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.workspace_restore_defaults)) },
            text = { Text(stringResource(R.string.shortcut_confirm_reset)) },
            confirmButton = {
                TextButton(onClick = {
                    draft = TerminalShortcutLayout.default
                    editing = null
                    confirmReset = false
                    list.requestScrollToItem(0)
                }) { Text(stringResource(R.string.workspace_restore_defaults)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.workspace_cancel)) }
            },
        )
    }
}

@Composable
private fun ShortcutRowItem(
    row: TerminalShortcutRow,
    index: Int,
    count: Int,
    pinned: Boolean,
    expanded: Boolean,
    onPin: () -> Unit,
    onMove: (Int) -> Unit,
    onEdit: () -> Unit,
    onRemove: () -> Unit,
    onKeysChange: (List<TerminalKeySpec>) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val title = when (row.id) {
        "main" -> stringResource(R.string.shortcut_main)
        "navigation" -> stringResource(R.string.workspace_preset_navigation)
        "control" -> stringResource(R.string.shortcut_combos)
        "function" -> stringResource(R.string.shortcut_functions)
        else -> stringResource(R.string.shortcut_row, index + 1)
    }
    val up = stringResource(R.string.workspace_move_key_up, title)
    val down = stringResource(R.string.workspace_move_key_down, title)
    var offset by remember { mutableFloatStateOf(0f) }
    ExpressiveGroupedRow(
        shape = groupedItemShape(index, count),
        containerColor = if (pinned) colors.secondaryContainer else colors.surfaceContainerHigh,
        modifier = Modifier.zIndex(if (offset == 0f) 0f else 1f).graphicsLayer { translationY = offset },
    ) {
        Column {
            Row(Modifier.fillMaxWidth().height(60.dp).padding(end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.DragHandle, stringResource(R.string.shortcut_move_row, title),
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(40.dp).semantics {
                        customActions = buildList {
                            if (index > 0) add(CustomAccessibilityAction(up) {
                                onMove(-1)
                                true
                            })
                            if (index < count - 1) add(CustomAccessibilityAction(down) {
                                onMove(1)
                                true
                            })
                        }
                    }.pointerInput(index, count) {
                        val step = (60.dp + ExpressiveTokens.GroupGap).toPx()
                        detectVerticalDragGestures(
                            onDragCancel = { offset = 0f },
                            onDragEnd = {
                                onMove((offset / step).roundToInt())
                                offset = 0f
                            },
                        ) { change, delta ->
                            change.consume()
                            offset = (offset + delta).coerceIn(-index * step, (count - 1 - index) * step)
                        }
                    }.padding(10.dp),
                )
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        row.keys.map { localizedTerminalKeyLabel(it) }.joinToString("  ").ifEmpty { stringResource(R.string.shortcut_empty) },
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                ShortcutPin(index, pinned, onPin)
                ExpressiveIconButton(
                    if (expanded) Icons.Rounded.Close else Icons.Rounded.Edit,
                    stringResource(if (expanded) R.string.shortcut_collapse else R.string.workspace_edit_key, title),
                    onEdit, iconSize = 18.dp,
                )
            }
            if (expanded) {
                ShortcutRowEditor(row.keys, onKeysChange, onRemove.takeIf { count > 1 })
            }
        }
    }
}

@Composable
private fun ShortcutStrip(keys: List<TerminalKeySpec>, active: Int? = null, onSelect: ((Int) -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(SHORTCUT_COLUMNS) { index ->
            val spec = keys.getOrNull(index)
            val label = if (spec != null) localizedTerminalKeyLabel(spec) else if (onSelect != null && index == keys.size) "+" else "·"
            val chosen = index == active
            Surface(
                onClick = { onSelect?.invoke(index) },
                enabled = onSelect != null && index <= keys.size,
                shape = RoundedCornerShape(10.dp),
                color = if (chosen) colors.primary else colors.surfaceContainerHighest,
                modifier = Modifier.weight(1f).semantics { selected = chosen },
            ) {
                Box(Modifier.height(44.dp).padding(horizontal = 1.dp), contentAlignment = Alignment.Center) {
                    ShortcutCaption(label, if (chosen) colors.onPrimary else colors.onSurface)
                }
            }
        }
    }
}

@Composable
private fun ShortcutRowEditor(
    keys: List<TerminalKeySpec>,
    onChange: (List<TerminalKeySpec>) -> Unit,
    onRemove: (() -> Unit)?,
) {
    var index by remember { mutableIntStateOf(if (keys.size < SHORTCUT_COLUMNS) keys.size else 0) }
    var custom by remember { mutableStateOf(false) }
    var presets by remember { mutableStateOf(false) }
    val current = keys.getOrNull(index)
    val colors = MaterialTheme.colorScheme
    fun put(spec: TerminalKeySpec) {
        if (current == null) {
            onChange(keys + spec)
            index = (index + 1).coerceAtMost(SHORTCUT_COLUMNS - 1)
        } else {
            onChange(keys.toMutableList().apply { set(index, spec) })
        }
        custom = false
        presets = false
    }
    fun move(to: Int) {
        onChange(keys.toMutableList().apply { add(to, removeAt(index)) })
        index = to
    }
    Column(Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
        ShortcutStrip(keys, index) { index = it }
        if (current != null) {
            val name = localizedTerminalKeyLabel(current)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    localizedTerminalKeyDescription(current), Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                ExpressiveIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, stringResource(R.string.shortcut_left, name),
                    { move(index - 1) }, enabled = index > 0)
                ExpressiveIconButton(Icons.AutoMirrored.Rounded.KeyboardArrowRight, stringResource(R.string.shortcut_right, name),
                    { move(index + 1) }, enabled = index < keys.lastIndex)
                ExpressiveIconButton(Icons.Rounded.Close, stringResource(R.string.workspace_remove_key, name),
                    { onChange(keys.filterIndexed { i, _ -> i != index }) }, contentColor = colors.error)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { presets = true }) {
                Text(stringResource(if (current == null) R.string.workspace_add_presets else R.string.shortcut_replace))
            }
            TextButton(onClick = { custom = true }, modifier = Modifier.weight(1f, fill = false)) {
                Text(stringResource(if (current == null) R.string.shortcut_custom else R.string.workspace_edit_shortcut))
            }
            if (onRemove != null) {
                ExpressiveIconButton(Icons.Rounded.DeleteOutline, stringResource(R.string.shortcut_delete_row),
                    onRemove, contentColor = colors.error)
            }
        }
    }
    if (custom) {
        CustomShortcutDialog(
            initial = current?.takeUnless { it.kind == TerminalKeyKind.MODIFIER || it.kind == TerminalKeyKind.ACTION },
            onDismiss = { custom = false },
            onConfirm = ::put,
        )
    }
    if (presets) ShortcutPresets(onDismiss = { presets = false }, onPick = ::put)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutPresets(onDismiss: () -> Unit, onPick: (TerminalKeySpec) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.shortcut_presets)) },
        text = {
            LazyColumn {
                TerminalShortcutDefaults.presetGroups.forEach { group ->
                    item {
                        val title = when (group.category) {
                            TerminalKeyPresetCategory.TMUX -> R.string.shortcut_tmux_presets
                            TerminalKeyPresetCategory.CONTROLS -> R.string.workspace_preset_controls
                            TerminalKeyPresetCategory.NAVIGATION -> R.string.workspace_preset_navigation
                            TerminalKeyPresetCategory.MODIFIERS -> R.string.workspace_preset_modifiers
                            TerminalKeyPresetCategory.SYMBOLS -> R.string.workspace_preset_symbols
                            TerminalKeyPresetCategory.TOOLS -> R.string.workspace_preset_tools
                        }
                        Text(stringResource(title), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                        if (group.category == TerminalKeyPresetCategory.TMUX) {
                            Text(stringResource(R.string.shortcut_tmux_hint), style = MaterialTheme.typography.bodySmall)
                        }
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            group.keys.forEach { preset ->
                                AssistChip(
                                    onClick = { onPick(preset.copy(id = UUID.randomUUID().toString())) },
                                    label = { Text(localizedTerminalKeyLabel(preset)) },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.workspace_cancel)) } },
    )
}
