package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.HostListOrder
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HostOrderSheet(
    hosts: List<HostProfile>,
    savedOrder: List<String>?,
    onSave: (List<String>?) -> Unit,
    onDismiss: () -> Unit,
) {
    // Bundle-safe draft: restore only opaque IDs, never a host profile or its credentials.
    var draft by rememberSaveable { mutableStateOf(savedOrder?.let { ArrayList(it) }) }
    val custom = draft != null
    val ordered = remember(hosts, draft) { HostListOrder.sorted(hosts, draft) }
    val ids = remember(ordered) { ordered.map { it.id } }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.fillMaxWidth()) {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                contentPadding = PaddingValues(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                item {
                    Text(
                        stringResource(R.string.order_title),
                        modifier = Modifier.semantics { heading() }.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.titleLarge,
                    )
                    Row(
                        Modifier.fillMaxWidth()
                            .toggleable(value = custom, role = Role.Switch) { enabled ->
                                draft = if (enabled) ArrayList(ids) else null
                            }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            stringResource(R.string.order_custom),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Switch(checked = custom, onCheckedChange = null)
                    }
                    Text(
                        stringResource(if (custom) R.string.order_custom_hint else R.string.order_recent_hint),
                        modifier = Modifier.padding(bottom = 12.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                itemsIndexed(ordered, key = { _, host -> host.id }) { index, host ->
                    Surface(
                        shape = groupedItemShape(index, ids.size),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
                                Text(host.displayTitle, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.titleSmall)
                                Text(host.addressLine, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (custom) {
                                val onMove: (Int) -> Unit = { delta ->
                                    draft = ArrayList(HostListOrder.move(ids, host.id, delta))
                                }
                                IconButton(onClick = { onMove(-1) }, enabled = index > 0, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, stringResource(R.string.order_move_up, host.displayTitle))
                                }
                                IconButton(onClick = { onMove(1) }, enabled = index < ids.lastIndex, modifier = Modifier.size(48.dp)) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, stringResource(R.string.order_move_down, host.displayTitle))
                                }
                            }
                        }
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.workspace_cancel)) }
                Button(onClick = { onSave(if (custom) ids else null) }) { Text(stringResource(R.string.home_save)) }
            }
        }
    }
}
