package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.*

@Composable
internal fun SftpSelectionActions(
    count: Int,
    canDownload: Boolean,
    clear: () -> Unit,
    download: () -> Unit,
    delete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(R.string.batch_selected, count),
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall,
        )
        IconButton(onClick = download, enabled = canDownload) {
            Icon(Icons.Rounded.Download, stringResource(R.string.batch_download))
        }
        IconButton(onClick = delete) {
            Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.batch_delete))
        }
        IconButton(onClick = clear) {
            Icon(Icons.Rounded.Close, stringResource(R.string.workspace_cancel))
        }
    }
}

@Composable
internal fun SftpBatchConfirm(
    plan: BatchPlan,
    host: String,
    accept: () -> Unit,
    dismiss: () -> Unit,
) {
    val deleting = plan.action == BatchAction.DELETE
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            Text(stringResource(if (deleting) R.string.batch_delete else R.string.batch_download))
        },
        text = {
            Column(
                Modifier.fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(host, style = MaterialTheme.typography.titleSmall)
                Text(
                    stringResource(
                        if (deleting) R.string.batch_delete_info else R.string.batch_download_info,
                        plan.files.size,
                    )
                )
                plan.files.forEach { Text(it.path, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = accept) {
                Text(
                    stringResource(
                        if (deleting) R.string.workspace_delete else R.string.batch_destination
                    )
                )
            }
        },
        dismissButton = {
            TextButton(onClick = dismiss) { Text(stringResource(R.string.workspace_cancel)) }
        },
    )
}

@Composable
internal fun SftpBatchStatus(p: BatchProgress, stop: () -> Unit, clear: () -> Unit) {
    var detail by remember(p.plan) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(
                    if (p.running) R.string.batch_title
                    else if (p.cancelled) R.string.batch_cancelled else R.string.batch_finished
                ),
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
            )
            if (p.running)
                TextButton(onClick = stop) { Text(stringResource(R.string.workspace_cancel)) }
            else {
                TextButton(onClick = { detail = true }) {
                    Text(stringResource(R.string.batch_details))
                }
                IconButton(onClick = clear) {
                    Icon(Icons.Rounded.Close, stringResource(R.string.workspace_close))
                }
            }
        }
        if (p.running && p.plan.action == BatchAction.DOWNLOAD && p.plan.totalBytes > 0) {
            LinearProgressIndicator(
                progress = { (p.bytes.toDouble() / p.plan.totalBytes).toFloat().coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                stringResource(
                    R.string.batch_bytes,
                    android.text.format.Formatter.formatShortFileSize(
                        androidx.compose.ui.platform.LocalContext.current,
                        p.bytes,
                    ),
                    android.text.format.Formatter.formatShortFileSize(
                        androidx.compose.ui.platform.LocalContext.current,
                        p.plan.totalBytes,
                    ),
                ),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        Text(
            stringResource(R.string.batch_summary, p.done.size, p.failed.size, p.skipped),
            style = MaterialTheme.typography.bodySmall,
        )
    }
    if (detail)
        AlertDialog(
            onDismissRequest = { detail = false },
            title = { Text(stringResource(R.string.batch_details)) },
            text = {
                Column(
                    Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    p.plan.files.forEach { entry ->
                        val fail = p.failed[entry.path]
                        Text(
                            when {
                                fail != null ->
                                    stringResource(R.string.batch_failed_path, entry.path, fail)
                                entry.path in p.done ->
                                    stringResource(R.string.batch_done_path, entry.path)
                                else -> stringResource(R.string.batch_skipped_path, entry.path)
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { detail = false }) {
                    Text(stringResource(R.string.workspace_close))
                }
            },
        )
}
