package io.github.zhengziyi0117.termkite.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.UploadFile
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.data.OpenSshImport
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import io.github.zhengziyi0117.termkite.nativecore.TailPeerDto
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveLoadingIndicator
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.ListLeadingIcon
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private data class ImportCandidate(val profile: HostProfile, val online: Boolean? = null)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AddHostSheet(
    sessions: List<ActiveSession>,
    onDismiss: () -> Unit,
    onDraft: (HostProfile) -> Unit,
) {
    val context = LocalContext.current
    var tailnet by remember { mutableStateOf(false) }
    var sourceId by remember { mutableStateOf<Long?>(null) }
    var document by remember { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { document = it }
    val sources = sessions.filter { it.connected }.distinctBy { it.hostId }
    val source = sessions.firstOrNull { it.connected && it.sessionId == sourceId }
    val canGoBack = tailnet || document != null
    fun back() {
        when {
            document != null -> document = null
            sourceId != null -> sourceId = null
            else -> tailnet = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
        properties = ModalBottomSheetProperties(shouldDismissOnBackPress = !canGoBack),
    ) {
        BackHandler(enabled = canGoBack, onBack = ::back)
        Column(
            Modifier.fillMaxWidth().imePadding().padding(horizontal = ExpressiveTokens.ScreenPadding).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (canGoBack) IconButton(onClick = ::back) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.ai_back))
                }
                Text(
                    stringResource(when {
                        tailnet -> R.string.host_discover_peers
                        document != null -> R.string.host_import_config
                        else -> R.string.home_add_host
                    }),
                    modifier = Modifier.weight(1f).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                )
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(R.string.home_close)) }
            }
            val file = document
            when {
                file != null -> ImportResults(onDraft, onRetry = { document = null; picker.launch(arrayOf("*/*")) }) {
                    require(file.scheme == "content")
                    val imported = context.contentResolver.openInputStream(file)?.use(OpenSshImport::read)
                        ?: error("Document unavailable")
                    imported.drafts.map {
                        ImportCandidate(HostProfile(name = it.alias, host = it.host, username = it.user, port = it.port))
                    } to imported.excluded
                }
                !tailnet -> LazyColumn(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                    item {
                        AddRow(0, 3, stringResource(R.string.host_manual), stringResource(R.string.host_manual_hint),
                            onClick = { onDraft(HostProfile()) }) { ListLeadingIcon(Icons.Outlined.Edit) }
                    }
                    item {
                        AddRow(1, 3, stringResource(R.string.host_discover_peers), stringResource(R.string.host_tailnet_hint),
                            onClick = { tailnet = true }) { Icon(painterResource(R.drawable.ic_tailscale), null, Modifier.size(24.dp)) }
                    }
                    item {
                        AddRow(2, 3, stringResource(R.string.host_import_config), stringResource(R.string.host_import_hint),
                            onClick = { picker.launch(arrayOf("*/*")) }) { ListLeadingIcon(Icons.Outlined.UploadFile) }
                    }
                }
                sourceId != null && source == null -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.host_source_gone))
                    TextButton(onClick = ::back) { Text(stringResource(R.string.host_change_source)) }
                }
                source != null -> ImportResults(onDraft, source.label, onRetry = ::back) {
                    RustBridge.discoverTailscalePeers(source.sessionId).getOrThrow().peers
                        .sortedWith(compareByDescending<TailPeerDto> { it.online }.thenBy { it.name })
                        .map {
                            ImportCandidate(HostProfile(name = it.name, host = it.address, username = "", isTailscale = true), it.online)
                        } to 0
                }
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                    item {
                        Text(
                            stringResource(if (sources.isEmpty()) R.string.host_no_sources else R.string.host_discover_hint),
                            Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    itemsIndexed(sources, key = { _, it -> it.sessionId }) { index, session ->
                        AddRow(index, sources.size, session.label, session.address, onClick = { sourceId = session.sessionId }) {
                            ListLeadingIcon(Icons.Outlined.Dns)
                        }
                    }
                    item {
                        TextButton(onClick = { onDraft(HostProfile(isTailscale = true)) }, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.home_tailscale_connect))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ImportResults(
    onDraft: (HostProfile) -> Unit,
    source: String? = null,
    onRetry: () -> Unit,
    read: () -> Pair<List<ImportCandidate>, Int>,
) {
    var result by remember { mutableStateOf<Pair<List<ImportCandidate>, Int>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        try {
            result = withContext(Dispatchers.IO) { read() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true // Keep raw file contents, remote errors and login URLs out of the UI.
        }
    }
    val candidates = result?.first
    val skipped = result?.second ?: 0
    when {
        failed || candidates?.isEmpty() == true -> Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(stringResource(when {
                !failed -> R.string.host_no_candidates
                source != null -> R.string.host_discover_error
                else -> R.string.host_import_error
            }))
            if (skipped > 0) Text(stringResource(R.string.host_import_excluded, skipped))
            TextButton(onClick = onRetry) {
                Text(stringResource(if (source != null) R.string.host_change_source else R.string.host_pick_config))
            }
        }
        candidates == null -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
            ExpressiveLoadingIndicator()
        }
        else -> {
            if (candidates.size > 6) {
                OutlinedTextField(
                    value = query, onValueChange = { query = it }, singleLine = true, modifier = Modifier.fillMaxWidth(),
                    shape = CircleShape,
                    placeholder = { Text(stringResource(R.string.host_search_candidates)) },
                    trailingIcon = if (query.isEmpty()) null else ({
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.ai_clear_input))
                        }
                    }),
                )
            }
            val visible = remember(candidates, query) {
                val text = query.trim()
                if (text.isEmpty()) candidates else candidates.filter {
                    it.profile.displayTitle.contains(text, true) || it.profile.addressLine.contains(text, true)
                }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                if (source != null) item { Text(stringResource(R.string.host_source, source), Modifier.padding(bottom = 8.dp)) }
                if (skipped > 0) item { Text(stringResource(R.string.host_import_excluded, skipped)) }
                if (visible.isEmpty()) item { Text(stringResource(R.string.home_no_host_match)) }
                itemsIndexed(visible) { index, candidate ->
                    val draft = candidate.profile
                    val address = if (draft.username.isEmpty()) draft.addressLine.removePrefix("@") else draft.addressLine
                    val state = candidate.online?.let { stringResource(if (it) R.string.peer_online else R.string.peer_offline) }
                    AddRow(index, visible.size, draft.displayTitle, listOfNotNull(address, state).joinToString(" · "),
                        onClick = { onDraft(draft) }) { ListLeadingIcon(Icons.Outlined.Dns) }
                }
            }
        }
    }
}

@Composable
private fun AddRow(
    index: Int,
    count: Int,
    title: String,
    detail: String,
    onClick: () -> Unit,
    icon: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    ExpressiveGroupedRow(groupedItemShape(index, count), containerColor = colors.surfaceContainerHigh, onClick = onClick) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            icon()
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = colors.onSurfaceVariant)
        }
    }
}
