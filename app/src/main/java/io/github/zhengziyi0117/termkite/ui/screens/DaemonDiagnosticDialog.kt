package io.github.zhengziyi0117.termkite.ui.screens

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.zhengziyi0117.termkite.BuildConfig
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.daemonDiagnostic
import io.github.zhengziyi0117.termkite.nativecore.AiProbeDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DaemonDiagnosticDialog(connected: Boolean, probe: AiProbeDto, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Freeze the exact bytes reviewed before the user chooses a file.
    val report = rememberSaveable { daemonDiagnostic(BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT, connected, probe) }
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
                        it.write(report.toByteArray(Charsets.UTF_8))
                    }
                }.isSuccess
            }
            Toast.makeText(context, if (ok) R.string.daemon_diag_saved else R.string.daemon_diag_failed, Toast.LENGTH_SHORT).show()
            if (ok) onDismiss()
        }
    }
    AlertDialog(onDismissRequest = onDismiss, title = { Text(stringResource(R.string.daemon_diagnostic)) },
        text = { Column { Text(stringResource(R.string.daemon_diag_note)); Text(report) } },
        confirmButton = { TextButton(onClick = { create.launch("termkite-diagnostics.json") }) { Text(stringResource(R.string.daemon_diag_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } })
}
