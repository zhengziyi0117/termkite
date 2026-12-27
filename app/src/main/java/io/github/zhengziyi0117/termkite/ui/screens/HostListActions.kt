package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.ui.components.ListLeadingIcon

@Composable
internal fun HostListActions(
    searchOpen: Boolean,
    onSearch: () -> Unit,
    onAdd: () -> Unit,
    onKeychain: () -> Unit,
    onTailscale: () -> Unit,
    onImport: (HostImportKind) -> Unit,
    onOrder: () -> Unit,
    orderEnabled: Boolean,
) {
    val cs = MaterialTheme.colorScheme
    var menuOpen by remember { mutableStateOf(false) }
    IconButton(onClick = onSearch, modifier = Modifier.size(48.dp)) {
        Icon(
            if (searchOpen) Icons.Rounded.Close else Icons.Rounded.Search,
            stringResource(if (searchOpen) R.string.home_close else R.string.home_search),
            tint = cs.onSurfaceVariant,
        )
    }
    FilledTonalIconButton(
        onClick = onAdd,
        modifier = Modifier.size(48.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = cs.primaryContainer, contentColor = cs.onPrimaryContainer,
        ),
    ) {
        Icon(Icons.Rounded.Add, stringResource(R.string.home_add_host))
    }
    Box {
        IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.MoreVert, stringResource(R.string.host_tools), tint = cs.onSurfaceVariant)
        }
        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.order_title)) },
                leadingIcon = { Icon(Icons.AutoMirrored.Outlined.Sort, null) },
                enabled = orderEnabled,
                onClick = { menuOpen = false; onOrder() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_tailscale_connect)) },
                leadingIcon = { Icon(painterResource(R.drawable.ic_tailscale), null, tint = cs.onSurfaceVariant) },
                onClick = { menuOpen = false; onTailscale() },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.host_import_config)) },
                leadingIcon = { ListLeadingIcon(Icons.Outlined.UploadFile) },
                onClick = { menuOpen = false; onImport(HostImportKind.SSH_CONFIG) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.host_discover_peers)) },
                leadingIcon = { ListLeadingIcon(Icons.Outlined.Radar) },
                onClick = { menuOpen = false; onImport(HostImportKind.TAILNET) },
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.home_keychain)) },
                leadingIcon = { ListLeadingIcon(Icons.Outlined.Key) },
                onClick = { menuOpen = false; onKeychain() },
            )
        }
    }
}

@Composable
internal fun TailscaleAddressDialog(onDismiss: () -> Unit, onNext: (String) -> Unit) {
    var address by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_tailscale_connect)) },
        text = {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                label = { Text(stringResource(R.string.home_tailscale_address)) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                keyboardActions = KeyboardActions(onNext = { onNext(address.trim()) }),
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onNext(address.trim()) }) { Text(stringResource(R.string.host_next)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.workspace_cancel)) } },
    )
}
