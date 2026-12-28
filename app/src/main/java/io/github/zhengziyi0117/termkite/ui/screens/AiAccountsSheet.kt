package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AccountAction
import io.github.zhengziyi0117.termkite.data.AccountLogin
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.data.displayName
import io.github.zhengziyi0117.termkite.data.nextName
import io.github.zhengziyi0117.termkite.data.switchRequest
import io.github.zhengziyi0117.termkite.data.validAccountLabel
import io.github.zhengziyi0117.termkite.nativecore.AccountProfileDto
import io.github.zhengziyi0117.termkite.nativecore.AccountToolDto
import io.github.zhengziyi0117.termkite.nativecore.AiAccountsDto
import io.github.zhengziyi0117.termkite.ui.components.AgentBrandGlyph
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import io.github.zhengziyi0117.termkite.ui.components.resolveAgentBrand
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AiAccountsSheet(
    session: ActiveSession,
    manager: SessionManager,
    onTerminal: () -> Unit,
    onChanged: () -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<AiAccountsDto?>(null) }
    var writing by remember { mutableStateOf(false) }
    var confirmInstall by remember { mutableStateOf(false) }
    var adding by remember { mutableStateOf<AccountToolDto?>(null) }
    var target by remember { mutableStateOf<Pair<AccountToolDto, AccountProfileDto>?>(null) }

    suspend fun load(request: String? = null) {
        data = null
        val result = manager.aiAccounts(session, request)
        data = result.getOrNull() ?: AiAccountsDto(if (request == null) "failed" else "unverified")
        if (request != null) onChanged()
        writing = false
    }
    fun submit(request: String) {
        if (writing) return
        writing = true
        adding = null
        target = null
        scope.launch { load(request) }
    }
    fun openTerminal(action: AccountAction) {
        if (manager.openAccountTerminal(session, action, onTerminal)) onDismiss()
        else data = AiAccountsDto("changed")
    }
    LaunchedEffect(Unit) { load() }

    ModalBottomSheet(
        onDismissRequest = { if (!writing) onDismiss() },
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        sheetGesturesEnabled = !writing,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !writing,
            shouldDismissOnClickOutside = !writing,
        ),
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = ExpressiveTokens.ScreenPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.accounts_title), style = MaterialTheme.typography.titleLarge)
                    Text(session.address, style = MaterialTheme.typography.bodySmall)
                }
                IconButton(enabled = data != null, onClick = { scope.launch { load() } }) {
                    Icon(Icons.Rounded.Refresh, stringResource(R.string.workspace_refresh))
                }
                IconButton(enabled = !writing, onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.workspace_close))
                }
            }
            val result = data
            if (result == null) {
                ExpressiveLoadingIndicator(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 32.dp))
            } else {
                AccountList(
                    result,
                    onInstall = { confirmInstall = true },
                    onAdd = { adding = it },
                    onSwitch = { tool, profile -> target = tool to profile },
                )
            }
        }
    }
    if (confirmInstall && data?.state == "installable") {
        AlertDialog(
            onDismissRequest = { confirmInstall = false },
            title = { Text(stringResource(R.string.accounts_install_title)) },
            text = {
                Text(
                    stringResource(R.string.accounts_install_confirm, session.address),
                    Modifier.verticalScroll(rememberScrollState()),
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirmInstall = false
                    openTerminal(AccountAction.Install)
                }) { Text(stringResource(R.string.accounts_install_terminal)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmInstall = false }) { Text(stringResource(R.string.workspace_cancel)) }
            },
        )
    }
    adding?.let { tool ->
        AddAccountDialog(tool, onDismiss = { adding = null }, onImport = { submit(it.importRequest()) }) { login ->
            adding = null
            openTerminal(login)
        }
    }
    target?.let { (tool, profile) ->
        AlertDialog(
            onDismissRequest = { target = null },
            title = { Text(stringResource(R.string.accounts_switch_title, resolveAgentBrand(tool.tool).displayName)) },
            text = { Text(stringResource(R.string.accounts_confirm, session.address, profile.displayName), Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                Button(onClick = { submit(tool.switchRequest(profile)) }) { Text(stringResource(R.string.accounts_switch)) }
            },
            dismissButton = { TextButton(onClick = { target = null }) { Text(stringResource(R.string.workspace_cancel)) } },
        )
    }
}

@Composable
private fun AccountList(
    data: AiAccountsDto,
    onInstall: () -> Unit,
    onAdd: (AccountToolDto) -> Unit,
    onSwitch: (AccountToolDto, AccountProfileDto) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val message = when (data.state) {
        "installable" -> R.string.accounts_install_hint
        "unsafe" -> R.string.accounts_unsafe
        "missing" -> R.string.accounts_missing
        "busy" -> R.string.accounts_busy
        "changed" -> R.string.accounts_changed
        "unverified" -> R.string.accounts_unverified
        "ok" -> if (data.tools.isEmpty()) R.string.accounts_empty else R.string.accounts_hint
        else -> R.string.accounts_failed
    }
    LazyColumn(
        modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
    ) {
        item {
            SelectionContainer {
                Text(
                    stringResource(message),
                    color = if (data.state == "ok" || data.state == "installable") colors.onSurfaceVariant else colors.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        if (data.state == "installable") {
            item { Button(onClick = onInstall) { Text(stringResource(R.string.accounts_install)) } }
        }
        data.tools.forEach { tool ->
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp).heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    AgentBrandGlyph(tool.tool, size = 24.dp, modifier = Modifier.clearAndSetSemantics { })
                    Text(resolveAgentBrand(tool.tool).displayName, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    if (!tool.available) Text(stringResource(R.string.accounts_no_cli))
                    else if (tool.tool in setOf("agy", "claude", "codex")) {
                        TextButton(onClick = { onAdd(tool) }) { Text(stringResource(R.string.accounts_add)) }
                    }
                }
                if (tool.profiles.isEmpty()) {
                    Text(stringResource(R.string.accounts_no_profiles), color = colors.onSurfaceVariant)
                }
            }
            itemsIndexed(tool.profiles) { index, profile ->
                val selected = profile.name == tool.active
                val current = selected && tool.applied
                Surface(
                    shape = groupedItemShape(index, tool.profiles.size),
                    color = if (current) colors.primaryContainer else colors.surfaceContainerHigh,
                ) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(profile.displayName, style = MaterialTheme.typography.titleSmall)
                            if (selected && !current) {
                                Text(stringResource(R.string.accounts_not_applied), style = MaterialTheme.typography.bodyMedium)
                            } else if (!profile.oauth) {
                                Text(stringResource(R.string.accounts_key), style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                        if (current) {
                            Icon(Icons.Rounded.Check, null)
                            Text(stringResource(R.string.accounts_current), style = MaterialTheme.typography.labelLarge)
                        } else if (tool.available && profile.oauth) {
                            TextButton(onClick = { onSwitch(tool, profile) }) { Text(stringResource(R.string.accounts_switch)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddAccountDialog(
    tool: AccountToolDto,
    onDismiss: () -> Unit,
    onImport: (AccountLogin) -> Unit,
    onLogin: (AccountLogin) -> Unit,
) {
    var label by remember { mutableStateOf("") }
    val login = AccountLogin(tool.tool, tool.nextName(), label)
    val valid = validAccountLabel(label)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.accounts_add_title, resolveAgentBrand(tool.tool).displayName)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.accounts_add_hint))
                OutlinedTextField(
                    value = label, onValueChange = { label = it }, singleLine = true,
                    label = { Text(stringResource(R.string.accounts_label)) },
                    placeholder = { Text(login.name) },
                    isError = !valid,
                    supportingText = if (valid) null else ({ Text(stringResource(R.string.accounts_label_error)) }),
                )
                TextButton(enabled = valid, onClick = { onImport(login) }) { Text(stringResource(R.string.accounts_import)) }
            }
        },
        confirmButton = {
            Button(enabled = valid, onClick = { onLogin(login) }) { Text(stringResource(R.string.accounts_login)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.workspace_cancel)) } },
    )
}
