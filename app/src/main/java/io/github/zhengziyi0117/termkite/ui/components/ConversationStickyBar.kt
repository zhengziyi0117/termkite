package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.ConversationTurn
import androidx.compose.ui.platform.LocalResources
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.StickyTurnBannerState

/**
 * Compact sticky conversation header pinned directly under the chat TopBar.
 * Displays the current turn / previous reply summary at a glance and offers
 * one-tap prev/next turn jumping plus a full turn outline quick-jump sheet.
 */
@Composable
fun ConversationStickyHeader(
    state: StickyTurnBannerState,
    onJumpPrev: () -> Unit,
    onJumpNext: () -> Unit,
    onOpenJumpSheet: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val turn = state.displayedTurn

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = cs.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 3.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Turn index / previous-reply pill
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(
                        if (state.isShowingPreviousReply) cs.secondaryContainer else cs.primaryContainer,
                    )
                    .clickable(onClick = onOpenJumpSheet)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (state.isShowingPreviousReply) {
                        localized.getString(R.string.ai_previous, turn.turnNumber)
                    } else {
                        "${turn.turnNumber}/${state.totalTurns}"
                    },
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 10.5.sp,
                    color = if (state.isShowingPreviousReply) cs.onSecondaryContainer else cs.onPrimaryContainer,
                    maxLines = 1,
                )
            }

            // Tappable turn summary -> opens full Quick-Jump outline
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onOpenJumpSheet)
                    .padding(horizontal = 2.dp, vertical = 1.dp),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                if (turn.userSummary.isNotBlank()) {
                    Text(
                        text = localized.getString(R.string.ai_you, turn.userSummary),
                        fontSize = 10.5.sp,
                        lineHeight = 13.sp,
                        color = cs.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = turn.assistantSummary,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            // Compact prev / next / outline quick-jump controls
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
            ) {
                ExpressiveIconButton(
                    icon = Icons.Rounded.KeyboardArrowUp,
                    contentDescription = localized.getString(R.string.ai_previous_turn),
                    enabled = state.canJumpPrev,
                    size = 30.dp,
                    iconSize = 18.dp,
                    contentColor = cs.onSurface,
                    onClick = onJumpPrev,
                )
                ExpressiveIconButton(
                    icon = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = localized.getString(R.string.ai_next_turn),
                    enabled = state.canJumpNext,
                    size = 30.dp,
                    iconSize = 18.dp,
                    contentColor = cs.onSurface,
                    onClick = onJumpNext,
                )
                ExpressiveIconButton(
                    icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                    contentDescription = localized.getString(R.string.ai_jump_to_folder),
                    size = 30.dp,
                    iconSize = 16.dp,
                    contentColor = cs.primary,
                    onClick = onOpenJumpSheet,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TurnQuickJumpSheet(
    turns: List<ConversationTurn>,
    activeTurnIndex: Int,
    latestReplyTurn: ConversationTurn?,
    onDismiss: () -> Unit,
    onJumpToItemIndex: (Int) -> Unit,
    onJumpToBottom: () -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val listState = rememberLazyListState()
    var query by remember { mutableStateOf("") }

    val filtered = remember(turns, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) turns else turns.filter { t ->
            t.userSummary.lowercase().contains(q) ||
                t.assistantSummary.lowercase().contains(q) ||
                t.assistantPreview.lowercase().contains(q) ||
                "#${t.turnNumber}".contains(q)
        }
    }

    LaunchedEffect(turns.size, activeTurnIndex) {
        if (query.isEmpty() && turns.isNotEmpty()) {
            val target = activeTurnIndex.coerceIn(0, turns.lastIndex)
            listState.scrollToItem(target)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.78f)
                .padding(horizontal = 16.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(localized.getString(R.string.ai_chat_navigation), style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = localized.getString(R.string.ai_turns_tap_to_jump, turns.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant,
                    )
                }

                if (latestReplyTurn != null) {
                    Surface(
                        shape = CircleShape,
                        color = cs.secondaryContainer,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable {
                                onDismiss()
                                onJumpToItemIndex(latestReplyTurn.replyTargetIndex)
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(
                                Icons.Rounded.History,
                                contentDescription = null,
                                tint = cs.onSecondaryContainer,
                                modifier = Modifier.size(14.dp),
                            )
                            Text(
                                text = localized.getString(R.string.ai_latest_reply),
                                style = MaterialTheme.typography.labelSmall,
                                color = cs.onSecondaryContainer,
                                maxLines = 1,
                            )
                        }
                    }
                }

                ExpressiveIconButton(
                    icon = Icons.Rounded.ArrowDownward,
                    contentDescription = localized.getString(R.string.ai_back_to_bottom),
                    containerColor = cs.surfaceContainerHigh,
                    size = 34.dp,
                    iconSize = 17.dp,
                    onClick = {
                        onDismiss()
                        onJumpToBottom()
                    },
                )
            }

            if (turns.size > 5) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(localized.getString(R.string.ai_search_questions_and_replies)) },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    singleLine = true,
                    shape = CircleShape,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (filtered.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = localized.getString(R.string.ai_no_matching_turns),
                        style = MaterialTheme.typography.bodyMedium,
                        color = cs.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
                ) {
                    itemsIndexed(filtered, key = { _, t -> "${t.turnNumber}_${t.firstItemIndex}" }) { idx, turn ->
                        val isCurrent = (turn.turnNumber - 1) == activeTurnIndex
                        val isLatestReply = latestReplyTurn?.turnNumber == turn.turnNumber
                        ExpressiveGroupedRow(
                            shape = groupedItemShape(idx, filtered.size),
                            containerColor = if (isCurrent) cs.primaryContainer else cs.surfaceContainer,
                            onClick = {
                                onDismiss()
                                onJumpToItemIndex(turn.jumpTargetIndex)
                            },
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 11.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (isCurrent) cs.primary else cs.surfaceContainerHighest)
                                            .padding(horizontal = 7.dp, vertical = 2.dp),
                                    ) {
                                        Text(
                                            text = "#${turn.turnNumber}",
                                            fontFamily = FontFamily.Monospace,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 10.5.sp,
                                            color = if (isCurrent) cs.onPrimary else cs.onSurfaceVariant,
                                        )
                                    }

                                    if (isCurrent) {
                                        Text(
                                            text = localized.getString(R.string.ai_current_location),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.onPrimaryContainer,
                                        )
                                    } else if (isLatestReply) {
                                        Text(
                                            text = localized.getString(R.string.ai_latest_reply),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = cs.primary,
                                        )
                                    }

                                    Spacer(Modifier.weight(1f))

                                    if (turn.toolCount > 0) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                        ) {
                                            Icon(
                                                Icons.Rounded.Build,
                                                contentDescription = null,
                                                tint = if (isCurrent) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant,
                                                modifier = Modifier.size(12.dp),
                                            )
                                            Text(
                                                text = localized.getString(R.string.ai_steps, turn.toolCount),
                                                fontSize = 10.5.sp,
                                                color = if (isCurrent) cs.onPrimaryContainer.copy(alpha = 0.78f) else cs.onSurfaceVariant,
                                            )
                                        }
                                    }

                                    if (turn.assistantMessageIndex != null && turn.userMessageIndex != null) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(
                                                    if (isCurrent) cs.primary.copy(alpha = 0.16f) else cs.surfaceContainerHigh,
                                                )
                                                .clickable {
                                                    onDismiss()
                                                    onJumpToItemIndex(turn.replyTargetIndex)
                                                }
                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = localized.getString(R.string.ai_jump_to_reply),
                                                fontSize = 10.5.sp,
                                                fontWeight = FontWeight.Medium,
                                                color = if (isCurrent) cs.onPrimaryContainer else cs.primary,
                                            )
                                        }
                                    }
                                }

                                if (turn.userSummary.isNotBlank()) {
                                    Text(
                                        text = localized.getString(R.string.ai_you, turn.userSummary),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isCurrent) cs.onPrimaryContainer.copy(alpha = 0.85f) else cs.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }

                                Text(
                                    text = turn.assistantPreview,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (isCurrent) cs.onPrimaryContainer else cs.onSurface,
                                    maxLines = 3,
                                    overflow = TextOverflow.Ellipsis,
                                    lineHeight = 17.sp,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
