package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.HostProfile
import io.github.zhengziyi0117.termkite.nativecore.LoopbackForwardDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun JumpHostPicker(selected: String?, hosts: List<HostProfile>, change: (String?) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val title=hosts.firstOrNull { it.id==selected }?.displayTitle ?: stringResource(
        if (selected == null) R.string.route_direct else R.string.route_missing)
    Column {
        Box {
            OutlinedButton(onClick={open=true}) { Text(stringResource(R.string.route_jump_format,title)) }
            DropdownMenu(expanded=open,onDismissRequest={open=false},modifier=Modifier.heightIn(max=300.dp)) {
                DropdownMenuItem(text={Text(stringResource(R.string.route_direct))},onClick={change(null);open=false})
                hosts.forEach { h -> DropdownMenuItem(text={Column { Text(h.displayTitle); Text(h.addressLine,style=MaterialTheme.typography.bodySmall) }},
                    onClick={ change(h.id);open=false }) }
            }
        }
        if(selected!=null) Text(stringResource(R.string.route_jump_hint),style=MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RouteForwardSheet(sessionId:Long,onDismiss:()->Unit){
    val scope=rememberCoroutineScope()
    var remote by remember(sessionId){mutableStateOf(false)}
    var listen by remember(sessionId){mutableStateOf("0")}
    var dest by remember(sessionId){mutableStateOf("")}
    var rows by remember(sessionId){mutableStateOf(emptyList<LoopbackForwardDto>())}
    var busy by remember(sessionId){mutableStateOf(false)}
    var error by remember(sessionId){mutableStateOf<String?>(null)}
    suspend fun reload(){
        withContext(Dispatchers.IO){RustBridge.listLocalForwards(sessionId)}
            .onSuccess{rows=it}.onFailure{error=it.message}
    }
    LaunchedEffect(sessionId){reload()}
    ModalBottomSheet(onDismissRequest=onDismiss,sheetState=rememberModalBottomSheetState(skipPartiallyExpanded=true)) {
        Column(modifier=Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
            .padding(horizontal=16.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.route_forwards),style=MaterialTheme.typography.titleLarge)
            Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(selected=!remote,enabled=!busy,onClick={remote=false},label={Text(stringResource(R.string.route_device_side))})
                FilterChip(selected=remote,enabled=!busy,onClick={remote=true},label={Text(stringResource(R.string.route_host_side))})
            }
            Text(stringResource(if(remote) R.string.route_warning_remote else R.string.route_warning))
            OutlinedTextField(value=listen,onValueChange={listen=it.filter(Char::isDigit).take(5)},singleLine=true,
                label={Text(stringResource(if(remote) R.string.route_remote_listen else R.string.route_listen))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            OutlinedTextField(value=dest,onValueChange={dest=it.filter(Char::isDigit).take(5)},singleLine=true,
                label={Text(stringResource(if(remote) R.string.route_device_destination else R.string.route_destination))},keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Number))
            val lp=listen.toIntOrNull();val dp=dest.toIntOrNull()
            Button(enabled=!busy && lp!=null && (lp==0 || lp in 1024..65535) && dp!=null && dp in 1..65535,
                onClick={
                    if (!busy && lp!=null && dp!=null) {
                        val listenOnHost = remote
                        busy=true;error=null
                        scope.launch {try{
                            withContext(Dispatchers.IO){if(listenOnHost) RustBridge.startRemoteForward(sessionId,lp,dp) else RustBridge.startLocalForward(sessionId,lp,dp)}
                                .onFailure{error=it.message}
                            reload()
                        }finally{busy=false}}}
                }) {Text(stringResource(R.string.route_start))}
            error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            rows.forEach{r->
                ListItem(headlineContent={Text(stringResource(if(r.direction=="remote") R.string.route_reverse_mapping else R.string.route_mapping,r.listenPort,r.destinationPort))},
                    trailingContent={TextButton(enabled=!busy,onClick=stop@{
                        if (busy) return@stop
                        busy=true;error=null
                        scope.launch {try{
                            withContext(Dispatchers.IO){RustBridge.stopLocalForward(sessionId,r.id)}.onFailure{error=it.message}
                            reload()
                        }finally{busy=false}}
                    }) {Text(stringResource(R.string.route_stop))}})
            }
        }
    }
}
