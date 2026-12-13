package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.data.AuthMode
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.data.SshKeyEntry

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HostEditorSheet(
    initial: HostProfile,
    keys: List<SshKeyEntry>,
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
    var selectedKeyId by remember { mutableStateOf(initial.keyId) }
    var inlineKey by remember { mutableStateOf(initial.privateKeyInline) }
    var passphrase by remember { mutableStateOf(initial.passphrase) }
    var isTailscale by remember { mutableStateOf(initial.isTailscale) }
    var startupCommand by remember { mutableStateOf(initial.startupCommand) }

    val canSave = host.isNotBlank() && username.isNotBlank()

    fun buildProfile(): HostProfile = initial.copy(
        name = name.trim(),
        host = host.trim(),
        port = port.trim().toIntOrNull()?.coerceIn(1, 65535) ?: 22,
        username = username.trim(),
        authMode = authMode,
        password = password,
        keyId = if (authMode == AuthMode.KEY) selectedKeyId else null,
        privateKeyInline = if (authMode == AuthMode.KEY && selectedKeyId == null) inlineKey.trim() else "",
        passphrase = passphrase,
        isTailscale = isTailscale || host.trim().endsWith(".ts.net"),
        startupCommand = startupCommand.trim(),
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
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = if (initial.host.isBlank()) "添加 SSH 主机" else "编辑主机",
                style = MaterialTheme.typography.titleLarge,
            )

            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("备注名称（可选）") },
                placeholder = { Text("例如：Prod Tokyo / Home Lab") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("主机地址 / MagicDNS") },
                    placeholder = { Text("192.168.1.10 或 box.ts.net") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter(Char::isDigit).take(5) },
                    label = { Text("端口") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(0.35f),
                )
            }

            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("用户名") },
                placeholder = { Text("root / ubuntu / dev") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text("Tailscale 内网主机", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "使用本机已连接的 Tailscale 网络",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(checked = isTailscale, onCheckedChange = { isTailscale = it })
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = authMode == AuthMode.PASSWORD,
                    onClick = { authMode = AuthMode.PASSWORD },
                    label = { Text("密码认证") },
                )
                FilterChip(
                    selected = authMode == AuthMode.KEY,
                    onClick = { authMode = AuthMode.KEY },
                    label = { Text("SSH 密钥") },
                )
            }

            if (authMode == AuthMode.PASSWORD) {
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("SSH 密码") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                if (keys.isNotEmpty()) {
                    Text("选择密钥库中的私钥：", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
                        label = { Text("粘贴私钥（OpenSSH / PEM）") },
                        minLines = 3,
                        maxLines = 5,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text("私钥口令（无则留空）") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            OutlinedTextField(
                value = startupCommand,
                onValueChange = { startupCommand = it },
                label = { Text("登录后自动执行命令（可选）") },
                placeholder = { Text("例如：tmux attach || tmux") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = { onSave(buildProfile(), false) },
                    enabled = canSave,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("仅保存")
                }
                Button(
                    onClick = { onSave(buildProfile(), true) },
                    enabled = canSave,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存并连接")
                }
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}
