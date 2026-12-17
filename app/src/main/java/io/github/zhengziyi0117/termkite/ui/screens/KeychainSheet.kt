package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.SshKeyEntry
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveEmptyState
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveIconButton
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KeychainSheet(
    keys: List<SshKeyEntry>,
    onDismiss: () -> Unit,
    onGenerateEd25519: (name: String) -> Unit,
    onImportKey: (name: String, pem: String, passphrase: String) -> Unit,
    onDeleteKey: (String) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var showImport by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var importPem by remember { mutableStateOf("") }
    var importPass by remember { mutableStateOf("") }
    var copiedId by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.home_keychain), style = MaterialTheme.typography.titleLarge)

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { onGenerateEd25519(newName.ifBlank { "TermKite Ed25519" }) },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.home_generate_key))
                }
                OutlinedButton(
                    onClick = { showImport = !showImport },
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (showImport) stringResource(R.string.home_collapse_import) else stringResource(R.string.home_import_key))
                }
            }

            if (showImport) {
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text(stringResource(R.string.home_key_name)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = importPem,
                    onValueChange = { importPem = it },
                    label = { Text(stringResource(R.string.home_private_key_pem)) },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = importPass,
                    onValueChange = { importPass = it },
                    label = { Text(stringResource(R.string.home_passphrase)) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = {
                        if (importPem.isNotBlank()) {
                            onImportKey(newName, importPem, importPass)
                            newName = ""
                            importPem = ""
                            importPass = ""
                            showImport = false
                        }
                    },
                    enabled = importPem.isNotBlank(),
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.home_save_key))
                }
            }

            if (keys.isEmpty()) {
                ExpressiveEmptyState(
                    icon = Icons.Rounded.Key,
                    title = stringResource(R.string.home_no_ssh_keys),
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                    keys.forEachIndexed { idx, key ->
                        ExpressiveGroupedRow(shape = groupedItemShape(idx, keys.size)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(key.name, style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        key.fingerprint,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = cs.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                                if (key.publicKeyOpenssh.isNotBlank()) {
                                    ExpressiveIconButton(
                                        icon = Icons.Rounded.ContentCopy,
                                        contentDescription = stringResource(R.string.home_copy_public_key),
                                        contentColor = if (copiedId == key.id) cs.secondary else cs.onSurfaceVariant,
                                        size = 36.dp,
                                        iconSize = 18.dp,
                                        onClick = {
                                            clipboard.setText(AnnotatedString(key.publicKeyOpenssh))
                                            copiedId = key.id
                                        },
                                    )
                                }
                                ExpressiveIconButton(
                                    icon = Icons.Rounded.DeleteOutline,
                                    contentDescription = stringResource(R.string.home_delete),
                                    contentColor = cs.error,
                                    size = 36.dp,
                                    iconSize = 18.dp,
                                    onClick = { onDeleteKey(key.id) },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
