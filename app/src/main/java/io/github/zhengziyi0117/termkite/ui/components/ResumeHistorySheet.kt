package io.github.zhengziyi0117.termkite.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.SessionIdFormatter
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.HistorySessionDto

internal data class HistoryChoices(val matches: List<HistorySessionDto>, val manual: HistorySessionDto?)

internal fun historyChoices(
    sessions: List<HistorySessionDto>,
    query: String,
    currentCwd: String,
    onlyCurrentCwd: Boolean,
): HistoryChoices {
    val text = query.trim()
    val folder = currentCwd.trimEnd('/')
    val matches = sessions.filter { item ->
        item.id.isNotBlank() &&
            (!onlyCurrentCwd || (item.cwd.isNotBlank() && item.cwd.trimEnd('/') == folder)) &&
            (text.isEmpty() || item.id.contains(text, ignoreCase = true) ||
                item.title.contains(text, ignoreCase = true) || item.cwd.contains(text, ignoreCase = true))
    }
    // A known ID always uses the history record's folder, even when the folder filter hides it.
    val known = sessions.any { it.id == text }
    val manual = if (!known && currentCwd.isNotBlank() && text.isNotEmpty() &&
        text.none { it.isISOControl() } && text.encodeToByteArray().size <= 1024
    ) HistorySessionDto(id = text, cwd = currentCwd) else null
    return HistoryChoices(if (known) matches.sortedByDescending { it.id == text } else matches, manual)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ResumeHistorySheet(
    sessionId: Long,
    agentName: String,
    currentCwd: String,
    sessionManager: SessionManager,
    onDismiss: () -> Unit,
    onContinueLast: (() -> Unit)? = null,
    onResumeSession: (HistorySessionDto) -> Unit,
) = key(sessionId, agentName, currentCwd) {
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }
    val colors = MaterialTheme.colorScheme
    var sessions by remember { mutableStateOf<List<HistorySessionDto>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    var query by remember { mutableStateOf("") }
    var onlyCurrentCwd by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    val list = rememberLazyListState()
    val choices = remember(sessions, query, onlyCurrentCwd) {
        historyChoices(sessions, query, currentCwd, onlyCurrentCwd)
    }
    LaunchedEffect(refresh) {
        loading = true
        error = null
        sessionManager.listAiHistorySessions(sessionId, agentName, currentCwd)
            .onSuccess { sessions = it }
            .onFailure { error = it.message ?: context.getString(R.string.ai_could_not_load_past_sessions) }
        loading = false
    }
    LaunchedEffect(query, onlyCurrentCwd) { list.scrollToItem(0) }

    fun submit(action: () -> Unit) {
        if (submitted) return
        submitted = true
        onDismiss()
        action()
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden,
            enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().fillMaxHeight(0.82f).imePadding()
                .padding(horizontal = ExpressiveTokens.ScreenPadding),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                AgentBrandGlyph(agentName, size = 24.dp, modifier = Modifier.clearAndSetSemantics { })
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.ai_pick_from_history), style = MaterialTheme.typography.titleLarge)
                    val brand = if (agentName.startsWith("acp:")) agentName.removePrefix("acp:") else resolveAgentBrand(agentName).shortTag
                    Text(
                        listOf(brand, currentCwd).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                ExpressiveIconButton(
                    icon = Icons.Rounded.Refresh,
                    contentDescription = stringResource(R.string.ai_refresh),
                    enabled = !loading,
                    onClick = { refresh++ },
                )
            }
            TextField(
                value = query,
                onValueChange = { query = it },
                placeholder = {
                    Text(stringResource(R.string.ai_search_session_or_id), maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                leadingIcon = { Icon(Icons.Rounded.Search, null, Modifier.size(20.dp)) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.ai_clear_input), Modifier.size(20.dp))
                        }
                    } else {
                        IconButton(onClick = {
                            val clip = clipboard?.primaryClip
                            query = if (clip != null && clip.itemCount > 0) clip.getItemAt(0).text?.toString()?.trim().orEmpty() else ""
                            if (query.isEmpty()) Toast.makeText(context, R.string.workspace_clipboard_empty, Toast.LENGTH_SHORT).show()
                        }) {
                            Icon(Icons.Rounded.ContentPaste, stringResource(R.string.ai_paste), Modifier.size(20.dp))
                        }
                    }
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done, autoCorrectEnabled = false),
                shape = CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = colors.surfaceContainerHigh,
                    unfocusedContainerColor = colors.surfaceContainerHigh,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    val manual = choices.manual
                    when {
                        manual != null -> TextButton(onClick = { submit { onResumeSession(manual) } }) {
                            Icon(Icons.Outlined.Tag, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.ai_resume_by_session_id))
                        }
                        query.isBlank() && onContinueLast != null -> TextButton(onClick = { submit(onContinueLast) }) {
                            Icon(Icons.Outlined.History, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.ai_resume_previous_session))
                        }
                        else -> Text(
                            stringResource(R.string.ai_history), Modifier.padding(start = 12.dp),
                            style = MaterialTheme.typography.labelLarge, color = colors.onSurfaceVariant,
                        )
                    }
                }
                if (currentCwd.isNotBlank()) {
                    FilterChip(
                        selected = onlyCurrentCwd,
                        onClick = { onlyCurrentCwd = !onlyCurrentCwd },
                        label = { Text(stringResource(R.string.ai_current_folder)) },
                    )
                }
            }
            LazyColumn(
                state = list,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
            ) {
                if (error != null) item {
                    Text(error.orEmpty(), Modifier.padding(12.dp), color = colors.error, style = MaterialTheme.typography.bodySmall)
                }
                if (loading) item {
                    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                        ExpressiveLoadingIndicator()
                    }
                }
                if (!loading && error == null && choices.matches.isEmpty()) item {
                    val message = when {
                        query.isNotBlank() -> R.string.ai_no_matching_sessions
                        onlyCurrentCwd -> R.string.ai_no_previous_sessions_in_this_folder
                        else -> R.string.ai_no_sessions_available_to_resume
                    }
                    Text(
                        stringResource(message), Modifier.padding(12.dp),
                        style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                    )
                }
                itemsIndexed(choices.matches, key = { index, item -> index to item.id }) { index, item ->
                    ExpressiveGroupedRow(
                        shape = groupedItemShape(index, choices.matches.size),
                        onClick = { submit { onResumeSession(item) } },
                    ) {
                        HistoryEntry(item, onCopy = {
                            clipboard?.setPrimaryClip(ClipData.newPlainText("Session ID", item.id))
                            Toast.makeText(context, R.string.ai_session_id_copied, Toast.LENGTH_SHORT).show()
                        })
                    }
                }
                item { Spacer(Modifier.size(ExpressiveTokens.ScreenPadding)) }
            }
        }
    }
}

@Composable
private fun HistoryEntry(item: HistorySessionDto, onCopy: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                item.title.ifBlank { item.id }, style = MaterialTheme.typography.titleSmall,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            if (item.cwd.isNotBlank()) {
                Text(
                    item.cwd, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.StartEllipsis,
                )
            }
            val details = buildList {
                if (item.title.isNotBlank()) add(SessionIdFormatter.shorten(item.id))
                if (item.updatedAt.isNotBlank()) add(item.updatedAt.removePrefix("20").take(14))
                if (item.stepCount > 0) add(stringResource(R.string.ai_steps_92459a, item.stepCount))
            }
            if (details.isNotEmpty()) {
                Text(
                    details.joinToString(" · "), style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
            }
        }
        ExpressiveIconButton(
            icon = Icons.Rounded.ContentCopy,
            contentDescription = stringResource(R.string.ai_copy_session_id),
            iconSize = 18.dp,
            onClick = onCopy,
        )
    }
}
