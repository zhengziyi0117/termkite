package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AuthMode
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.data.SshKeyEntry
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveSegmentedGroup
import io.github.zhengziyi0117.termkite.ui.components.SegmentedOption

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostEditorSheet(
    initial: HostProfile,
    keys: List<SshKeyEntry>,
    jumpCandidates: List<HostProfile> = emptyList(),
    editing: Boolean,
    onDismiss: () -> Unit,
    onSave: (HostProfile, connectNow: Boolean) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var name by remember { mutableStateOf(initial.name) }
    var host by remember { mutableStateOf(initial.host) }
    var port by remember { mutableStateOf(initial.port.toString()) }
    var username by remember { mutableStateOf(initial.username) }
    var authMode by remember { mutableStateOf(initial.authMode) }
    var password by remember { mutableStateOf(initial.password) }
    var showPassword by remember { mutableStateOf(false) }
    var selectedKeyId by remember { mutableStateOf(initial.keyId) }
    var inlineKey by remember { mutableStateOf(initial.privateKeyInline) }
    var passphrase by remember { mutableStateOf(initial.passphrase) }

    var jumpHostId by remember(initial.id) { mutableStateOf(initial.jumpHostId) }

    val canSave = host.isNotBlank() && username.isNotBlank()

    fun detectTailscaleHost(address: String): Boolean {
        val h = address.trim().lowercase()
        if (h.endsWith(".ts.net")) return true
        val parts = h.split('.')
        if (parts.size == 4) {
            val a = parts[0].toIntOrNull()
            val b = parts[1].toIntOrNull()
            if (a == 100 && b != null && b in 64..127) return true
        }
        return false
    }

    fun buildProfile(): HostProfile = initial.copy(
        name = name.trim(),
        jumpHostId = jumpHostId,
        host = host.trim(),
        port = port.trim().toIntOrNull()?.coerceIn(1, 65535) ?: 22,
        username = username.trim(),
        authMode = authMode,
        password = password,
        keyId = if (authMode == AuthMode.KEY) selectedKeyId else null,
        privateKeyInline = if (authMode == AuthMode.KEY && selectedKeyId == null) inlineKey.trim() else "",
        passphrase = passphrase,
        isTailscale = initial.isTailscale || detectTailscaleHost(host),
    )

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
            Text(
                text = stringResource(if (editing) R.string.home_edit_host else R.string.home_add_host),
                style = MaterialTheme.typography.titleLarge,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text(stringResource(R.string.home_host_name)) },
                placeholder = { Text(stringResource(R.string.home_host_example)) },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(stringResource(if (initial.isTailscale) R.string.host_tailnet_address else R.string.home_host_address)) },
                    placeholder = { Text(if (initial.isTailscale) stringResource(R.string.home_tailscale_address) else "192.168.1.10 / box.ts.net") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter(Char::isDigit).take(5) },
                    label = { Text(stringResource(R.string.home_port)) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.weight(0.35f),
                )
            }

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text(stringResource(R.string.home_username)) },
                placeholder = { Text("root / ubuntu / dev") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            JumpHostPicker(jumpHostId, jumpCandidates.filter { it.id != initial.id }) { jumpHostId = it }

            ExpressiveSegmentedGroup(
                options = listOf(
                    SegmentedOption(AuthMode.PASSWORD, stringResource(R.string.home_password), Icons.Rounded.Lock),
                    SegmentedOption(AuthMode.KEY, stringResource(R.string.home_ssh_key), Icons.Rounded.Key),
                ),
                selected = authMode,
                onSelect = { authMode = it },
            )

            if (authMode == AuthMode.PASSWORD) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringResource(R.string.home_ssh_password)) },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = if (showPassword) stringResource(R.string.home_hide_password) else stringResource(R.string.home_show_password),
                            )
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                if (keys.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        keys.forEach { key ->
                            FilterChip(
                                selected = selectedKeyId == key.id,
                                onClick = {
                                    selectedKeyId = if (selectedKeyId == key.id) null else key.id
                                },
                                label = { Text(key.name) },
                            )
                        }
                    }
                }
                if (selectedKeyId == null) {
                    OutlinedTextField(
                        value = inlineKey,
                        onValueChange = { inlineKey = it },
                        label = { Text(stringResource(R.string.home_private_key_pem)) },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.home_private_key_passphrase)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onSave(buildProfile(), false) },
                    enabled = canSave,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.home_save))
                }
                Button(
                    onClick = { onSave(buildProfile(), true) },
                    enabled = canSave,
                    shape = CircleShape,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(stringResource(R.string.home_save_connect))
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
