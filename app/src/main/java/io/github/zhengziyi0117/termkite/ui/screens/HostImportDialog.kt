package io.github.zhengziyi0117.termkite.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.data.OpenSshImport
import io.github.zhengziyi0117.termkite.nativecore.TailPeerDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ImportCandidate(val profile: HostProfile, val online: Boolean? = null)
internal enum class HostImportKind { SSH_CONFIG, TAILNET }

@Composable
internal fun HostImportDialog(kind: HostImportKind, sessions: List<ActiveSession>, onDismiss: () -> Unit, onDraft: (HostProfile) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val peers = kind == HostImportKind.TAILNET
    val sources = sessions.filter { it.connected }.distinctBy { it.hostId }
    var source by remember { mutableStateOf<Long?>(null) }
    var drafts by remember { mutableStateOf<List<ImportCandidate>?>(null) }
    var excluded by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf(false) }
    val disconnected = peers && source != null && sources.none { it.sessionId == source }
    fun load(read: suspend () -> Pair<List<ImportCandidate>,Int>) {
        if (busy) return
        busy=true; error=false; drafts=null; excluded=0
        scope.launch {
            try { val result=withContext(Dispatchers.IO) { read() }; drafts=result.first; excluded=result.second }
            catch(e: CancellationException) { throw e }
            catch (_: Exception) { error=true } // never show raw config, addresses, remote logs or OAuth URLs as errors
            finally { busy=false }
        }
    }
    val picker=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null)load {
            require(uri.scheme=="content") // exactly the SAF document selected by the person
            val imported=context.contentResolver.openInputStream(uri)?.use(OpenSshImport::read) ?: throw IllegalArgumentException("document unavailable")
            imported.drafts.map { ImportCandidate(HostProfile(name=it.alias,host=it.host,username=it.user,port=it.port)) } to imported.excluded
        }
    }
    AlertDialog(
        onDismissRequest=onDismiss,
        title={ Text(stringResource(if(peers) R.string.host_discover_peers else R.string.host_import_config)) },
        text={
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(stringResource(if(peers) R.string.host_discover_hint else R.string.host_import_hint))
                when {
                    disconnected -> Text(stringResource(R.string.host_source_gone))
                    busy -> CircularProgressIndicator()
                    error -> Text(stringResource(if(peers) R.string.host_discover_error else R.string.host_import_error))
                    drafts!=null -> {
                        if(excluded>0)Text(stringResource(R.string.host_import_excluded,excluded))
                        if(drafts.orEmpty().isEmpty())Text(stringResource(R.string.host_no_candidates))
                        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=320.dp)){
                            items(drafts.orEmpty()) { candidate ->
                                val draft = candidate.profile
                                TextButton(onClick={ onDraft(draft) }, modifier=Modifier.fillMaxWidth()) {
                                    Column(Modifier.fillMaxWidth()){Text(draft.name); Text(draft.host + ":" + draft.port,style=MaterialTheme.typography.bodySmall); candidate.online?.let { Text(stringResource(if(it) R.string.peer_online else R.string.peer_offline), style=MaterialTheme.typography.labelSmall) }}
                                }
                            }
                        }
                    }
                    !peers -> TextButton(onClick={picker.launch(arrayOf("*/*"))}){Text(stringResource(R.string.host_pick_config))}
                    sources.isEmpty() -> Text(stringResource(R.string.host_no_sources))
                    else -> LazyColumn(Modifier.fillMaxWidth().heightIn(max=320.dp)) {
                        items(sources, key={it.sessionId}) { session ->
                            TextButton(onClick={
                                source=session.sessionId
                                load { RustBridge.discoverTailscalePeers(session.sessionId).getOrThrow().peers
                                    .sortedWith(compareByDescending<TailPeerDto> { it.online }.thenBy { it.name })
                                    .map { ImportCandidate(HostProfile(name=it.name, host=it.address, username="", isTailscale=true), it.online) } to 0 }
                            }, modifier=Modifier.fillMaxWidth()){
                                Column(Modifier.fillMaxWidth()){Text(session.label);Text(session.address,style=MaterialTheme.typography.bodySmall)}
                            }
                        }
                    }
                }
            }
        },
        confirmButton={ TextButton(onClick=onDismiss){Text(stringResource(R.string.workspace_cancel))} },
    )
}
