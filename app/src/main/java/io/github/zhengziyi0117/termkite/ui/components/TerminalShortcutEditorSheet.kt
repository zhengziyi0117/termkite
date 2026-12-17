package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.TerminalKeyKind
import io.github.zhengziyi0117.termkite.data.TerminalKeyPresetCategory
import io.github.zhengziyi0117.termkite.data.TerminalKeySpec
import io.github.zhengziyi0117.termkite.data.TerminalShortcutDefaults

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

    var selectedPage by rememberSaveable { mutableIntStateOf(0) }
    var editingIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var showCreateDialog by rememberSaveable { mutableStateOf(false) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }

    val activeKeys = if (selectedPage == 0) primaryKeys else secondaryKeys

    fun updateActiveKeys(next: List<TerminalKeySpec>) {
        if (selectedPage == 0) {
            onSaveKeys(next, secondaryKeys)
        } else {
            onSaveKeys(primaryKeys, next)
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
                        onClick = { confirmReset = true },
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
                        SegmentedOption(0, stringResource(R.string.workspace_shortcut_main_count, primaryKeys.size)),
                        SegmentedOption(1, stringResource(R.string.workspace_shortcut_extra_count, secondaryKeys.size)),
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

            item(key = "quick_keys") {
                val enter = TerminalShortcutDefaults.presetGroups.first().keys.first { it.id == "enter" }
                val tmux = TerminalShortcutDefaults.presetGroups.first { it.category == TerminalKeyPresetCategory.TMUX }.keys.first()
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for ((key, title) in listOf(enter to R.string.shortcut_add_enter, tmux to R.string.shortcut_add_tmux_window)) {
                        AssistChip(
                            onClick = { updateActiveKeys(activeKeys + key.copy(id = java.util.UUID.randomUUID().toString())) },
                            label = { Text(stringResource(title)) },
                            enabled = activeKeys.none { it.kind == key.kind && it.value == key.value },
                        )
                    }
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

                        if (spec.kind !in setOf(TerminalKeyKind.MODIFIER, TerminalKeyKind.ACTION)) {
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
                            contentColor = cs.error,
                            onClick = {
                                updateActiveKeys(activeKeys.filterIndexed { index, _ -> index != idx })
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
                                    TerminalKeyPresetCategory.TMUX -> R.string.shortcut_tmux_presets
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
                        if (group.category == TerminalKeyPresetCategory.TMUX) {
                            Text(
                                stringResource(R.string.shortcut_tmux_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = cs.onSurfaceVariant,
                            )
                        }
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            group.keys.forEach { preset ->
                                val alreadyPresent = activeKeys.any {
                                    it.kind == preset.kind &&
                                        it.value.equals(preset.value, ignoreCase = preset.kind !in setOf(TerminalKeyKind.TEXT, TerminalKeyKind.SEQUENCE))
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (alreadyPresent) cs.secondaryContainer else cs.surfaceContainerHigh,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable {
                                            val suffix = java.util.UUID.randomUUID().toString()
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

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text(stringResource(R.string.workspace_restore_defaults)) },
            text = { Text(stringResource(R.string.shortcut_confirm_reset)) },
            confirmButton = {
                TextButton(onClick = {
                    onSaveKeys(TerminalShortcutDefaults.defaultPrimaryKeys, TerminalShortcutDefaults.defaultSecondaryKeys)
                    confirmReset = false
                }) { Text(stringResource(R.string.workspace_restore_defaults)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text(stringResource(R.string.workspace_cancel)) }
            },
        )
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
