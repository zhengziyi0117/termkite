package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.exclude
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.SHORTCUT_COLUMNS
import io.github.zhengziyi0117.termkite.data.TerminalKeySpec
import io.github.zhengziyi0117.termkite.data.TerminalShortcutLayout
import io.github.zhengziyi0117.termkite.data.TerminalShortcutRow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun terminalPanelHeight(open: Boolean, keyboardRequested: Boolean, onOpenChange: (Boolean) -> Unit): Dp? {
    val density = LocalDensity.current
    val window = LocalConfiguration.current
    val bars = WindowInsets.navigationBars
    val target = WindowInsets.imeAnimationTarget.exclude(bars)
    val ime = WindowInsets.ime.exclude(bars)
    var measured by remember(window.screenWidthDp, window.screenHeightDp, density) { mutableStateOf<Dp?>(null) }
    // Track the final inset, never the intermediate frames of a closing keyboard.
    LaunchedEffect(target, density, window.screenWidthDp, window.screenHeightDp) {
        snapshotFlow { target.getBottom(density) }.collect { px ->
            if (px > 0) measured = with(density) { px.toDp() }
        }
    }
    // Let the IME cover the panel before restoring the bottom bar and normal IME padding.
    LaunchedEffect(open, keyboardRequested, density) {
        if (open && keyboardRequested) {
            withTimeoutOrNull(600) {
                snapshotFlow { ime.getBottom(density) }.first { it > 0 && it >= target.getBottom(density) }
            }
            onOpenChange(false)
        }
    }
    if (!open) return null
    val available = (window.screenHeightDp.dp - 184.dp).coerceAtLeast(112.dp)
    return minOf(measured ?: 288.dp, available)
}

@Composable
internal fun RowScope.ShortcutSlots(
    row: TerminalShortcutRow,
    renderKey: @Composable (TerminalKeySpec, Modifier) -> Unit,
) {
    repeat(SHORTCUT_COLUMNS) { index ->
        val spec = row.keys.getOrNull(index)
        val slot = Modifier.weight(1f)
        if (spec == null) Spacer(slot)
        else key(row.id, index, spec) { renderKey(spec, slot) }
    }
}

@Composable
internal fun ShortcutPin(index: Int, pinned: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    ExpressiveIconButton(
        icon = if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
        contentDescription = stringResource(if (pinned) R.string.shortcut_pinned else R.string.shortcut_pin, index + 1),
        contentColor = if (pinned) colors.primary else colors.onSurfaceVariant,
        modifier = Modifier.semantics { selected = pinned },
        size = 40.dp,
        iconSize = 18.dp,
        onClick = onClick,
    )
}

@Composable
internal fun TerminalShortcutPanel(
    layout: TerminalShortcutLayout,
    height: Dp,
    onPin: (String) -> Unit,
    onEdit: () -> Unit,
    renderKey: @Composable (TerminalKeySpec, Modifier) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val pinnedId = layout.pinned.id
    Column(Modifier.fillMaxWidth().height(height)) {
        HorizontalDivider(color = colors.outlineVariant)
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(stringResource(R.string.shortcut_panel), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            TextButton(onClick = onEdit) {
                Icon(Icons.Rounded.Edit, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.workspace_edit))
            }
        }
        LazyColumn(
            Modifier.fillMaxWidth().weight(1f).padding(horizontal = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(layout.rows, key = { _, row -> row.id }) { index, row ->
                val pinned = pinnedId == row.id
                Row(
                    Modifier.fillMaxWidth().height(46.dp)
                        .background(if (pinned) colors.primaryContainer else Color.Transparent, RoundedCornerShape(14.dp))
                        .padding(horizontal = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ShortcutSlots(row, renderKey)
                    ShortcutPin(index, pinned) { if (!pinned) onPin(row.id) }
                }
            }
            item {
                Text(
                    stringResource(R.string.shortcut_pin_hint),
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    color = colors.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}
