package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.BotHandoff
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveGroupedRow
import io.github.zhengziyi0117.termkite.ui.components.ExpressiveTokens
import io.github.zhengziyi0117.termkite.ui.components.groupedItemShape

internal fun handoffReplies(source: AiItemDto?, snapshot: AiChatSnapshotDto?): List<ChatMessageDto> {
    if (source == null || snapshot == null) return emptyList()
    val live = BotHandoff.source(source, snapshot) ?: return emptyList()
    if (!BotHandoff.sameSession(source, live)) return emptyList()
    return snapshot.messages.asReversed().filter(BotHandoff::canQuote)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HandoffReplyPicker(
    source: AiItemDto?,
    snapshot: AiChatSnapshotDto?,
    onDismiss: () -> Unit,
    onPick: (ChatMessageDto) -> Unit,
) {
    val replies = remember(source, snapshot) { handoffReplies(source, snapshot) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = ExpressiveTokens.ScreenPadding).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.bot_pick_reply), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, stringResource(R.string.ai_close)) }
            }
            if (replies.isEmpty()) {
                Text(
                    stringResource(if (source == null) R.string.bot_check_source else R.string.bot_no_replies),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap)) {
                    itemsIndexed(replies, key = { _, reply -> reply.id }) { index, reply ->
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(index, replies.size),
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            onClick = { onPick(reply) },
                        ) {
                            Text(
                                reply.text.trim().take(400), Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(16.dp),
                                style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
