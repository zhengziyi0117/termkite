package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import io.github.zhengziyi0117.termkite.R

internal enum class CodexAccess(val title: Int, val detail: Int, val icon: ImageVector) {
    ReadOnly(R.string.codex_read_only, R.string.codex_read_detail, Icons.Outlined.Lock),
    Workspace(R.string.codex_workspace, R.string.codex_workspace_detail, Icons.Outlined.Security),
    ApproveForMe(R.string.codex_review, R.string.codex_review_detail, Icons.Outlined.AutoAwesome),
    // A connected older daemon may still report workspace-write + never.
    LegacyAuto(R.string.codex_auto, R.string.codex_auto_detail, Icons.Outlined.Block),
    Full(R.string.codex_full, R.string.codex_full_detail, Icons.Outlined.Bolt);

    companion object {
        fun from(value: String) = when (value) {
            "read-only", "plan" -> ReadOnly
            "default" -> Workspace
            "approve-for-me" -> ApproveForMe
            "auto" -> LegacyAuto
            "full" -> Full
            else -> null
        }
    }
}

@Composable
internal fun codexAccessBadge(value: String, pending: Boolean = false) =
    CodexAccess.from(value)?.let { mode ->
        val label = when (mode) {
            CodexAccess.Full -> stringResource(R.string.codex_full_short)
            CodexAccess.Workspace -> stringResource(R.string.codex_ask_short)
            CodexAccess.ApproveForMe -> stringResource(R.string.codex_review_short)
            else -> stringResource(mode.title)
        }
        Triple(
            mode.icon, if (pending) "→ $label" else label,
            if (mode == CodexAccess.Full) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
        )
    } ?: permissionModeShortBadge(value)

@Composable
internal fun CodexFullAccessDialog(host: String, cwd: String, onDismiss: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.codex_full_confirm)) },
        text = {
            Text(
                stringResource(R.string.codex_full_warning, host, cwd),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.codex_full_enable), color = MaterialTheme.colorScheme.error)
            }
        },
    )
}

@Composable
internal fun AcpDangerousModeDialog(
    agentLabel: String,
    reloading: Boolean,
    host: String,
    cwd: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.ai_dangerous_mode_confirm_title)) },
        text = {
            Text(
                stringResource(
                    if (reloading) R.string.ai_dangerous_mode_confirm_warning else R.string.ai_dangerous_mode_start_warning,
                    agentLabel, host, cwd,
                ),
                modifier = Modifier.verticalScroll(rememberScrollState()),
            )
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(stringResource(R.string.ai_dangerous_mode_enable), color = MaterialTheme.colorScheme.error)
            }
        },
    )
}
