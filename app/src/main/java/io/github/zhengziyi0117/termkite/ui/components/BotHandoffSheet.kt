package io.github.zhengziyi0117.termkite.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.ModalBottomSheetProperties
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.BotHandoff
import io.github.zhengziyi0117.termkite.data.SessionIdFormatter
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto

internal sealed interface BotAction {
    data class Share(val message: ChatMessageDto, val preferred: AiItemDto?) : BotAction
    data object Consult : BotAction
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BotHandoffSheet(
    hostLabel: String,
    sourceLabel: String,
    action: BotAction,
    targets: List<AiItemDto>?,
    consultReady: Boolean,
    loadingFailed: Boolean,
    sending: Boolean,
    uncertain: Boolean,
    onRetry: () -> Unit,
    onSend: (target: AiItemDto, role: String, instruction: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val sheet = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    val share = action as? BotAction.Share
    val preferred = share?.preferred
    var selection by remember(action) { mutableStateOf(preferred) }
    // A return link is only a hint. Resolve it against this connection's live candidates.
    val target = selection?.let { selected ->
        targets?.singleOrNull { BotHandoff.sameSession(it, selected) }?.takeIf(BotHandoff::isReady)
    }
    val confirming = target != null && !loadingFailed && !uncertain
    ModalBottomSheet(
        onDismissRequest = { if (!sending) onDismiss() },
        sheetState = sheet,
        sheetGesturesEnabled = !sending,
        properties = ModalBottomSheetProperties(
            shouldDismissOnBackPress = !sending && !confirming,
            shouldDismissOnClickOutside = !sending,
        ),
    ) {
        BackHandler(enabled = confirming && !sending) { selection = null }
        Column(
            modifier = Modifier.fillMaxWidth().imePadding()
                .padding(horizontal = ExpressiveTokens.ScreenPadding).padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            HandoffHeader(
                title = stringResource(if (share != null) R.string.ai_handoff_title else R.string.bot_consult_title),
                hostLabel = hostLabel,
                enabled = !sending,
                onBack = if (confirming) ({ selection = null }) else null,
                onDismiss = onDismiss,
            )
            when {
                uncertain -> Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    selection?.let { HandoffTarget(it) }
                    Text(
                        stringResource(if (share != null) R.string.ai_handoff_uncertain else R.string.bot_consult_uncertain),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                sending && target == null -> ExpressiveLoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
                loadingFailed -> {
                    Text(stringResource(R.string.ai_handoff_load_failed), color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = onRetry, enabled = !sending) { Text(stringResource(R.string.home_retry)) }
                }
                targets == null -> ExpressiveLoadingIndicator(Modifier.align(Alignment.CenterHorizontally))
                target == null -> HandoffTargets(
                    targets,
                    hint = stringResource(if (share != null) R.string.ai_handoff_share_hint else R.string.bot_consult_hint),
                    onSelect = { selection = it },
                )
                else -> key(target.id, target.sessionId, target.agentKind, target.cwd, action) {
                    if (share != null) HandoffConfirmation(
                        target = target,
                        sourceLabel = sourceLabel,
                        quote = share.message.text,
                        returning = preferred != null && BotHandoff.sameSession(target, preferred),
                        sending = sending,
                        onSend = { instruction ->
                            selection = target
                            onSend(target, "", instruction)
                        },
                    ) else ConsultConfirmation(
                        target = target,
                        ready = consultReady,
                        sending = sending,
                        onSend = { role, text -> onSend(target, role, text) },
                    )
                }
            }
        }
    }
}

@Composable
private fun HandoffHeader(
    title: String,
    hostLabel: String,
    enabled: Boolean,
    onBack: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = ExpressiveTokens.TopBarHeight),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (onBack != null) {
            ExpressiveIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = stringResource(R.string.ai_back),
                onClick = onBack,
                enabled = enabled,
                size = 48.dp,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                hostLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                maxLines = 1,
            )
        }
        ExpressiveIconButton(
            icon = Icons.Rounded.Close,
            contentDescription = stringResource(R.string.ai_close),
            onClick = onDismiss,
            enabled = enabled,
            size = 48.dp,
        )
    }
}

@Composable
private fun HandoffTargets(targets: List<AiItemDto>, hint: String, onSelect: (AiItemDto) -> Unit) {
    Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(ExpressiveTokens.GroupGap),
    ) {
        Text(
            if (targets.isEmpty()) stringResource(R.string.ai_handoff_empty) else hint,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        targets.forEachIndexed { index, item ->
            val ready = BotHandoff.isReady(item)
            ExpressiveGroupedRow(shape = groupedItemShape(index, targets.size)) {
                HandoffTarget(
                    item = item,
                    modifier = Modifier.clickable(enabled = ready, role = Role.Button) { onSelect(item) }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    ready = ready,
                )
            }
        }
    }
}

@Composable
internal fun HandoffTarget(item: AiItemDto, modifier: Modifier = Modifier, ready: Boolean? = null) {
    val brand = resolveAgentBrand(item.agentKind)
    val shortId = SessionIdFormatter.shorten(item.sessionId)
    val cs = MaterialTheme.colorScheme
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        AgentBrandGlyph(
            agentKind = item.agentKind,
            size = 26.dp,
            containerColor = if (ready == null) cs.surfaceContainerLow else cs.surfaceContainer,
            modifier = Modifier.padding(top = 2.dp).alpha(if (ready == false) 0.5f else 1f).clearAndSetSemantics { },
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    item.title.ifBlank { brand.displayName },
                    modifier = Modifier.padding(end = 8.dp),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (ready == false) cs.onSurfaceVariant else cs.onSurface,
                    maxLines = if (ready == null) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (ready != null) {
                    Text(
                        stringResource(when {
                            ready -> R.string.ai_handoff_ready
                            item.status == "working" || item.runningActivities > 0 -> R.string.ai_running
                            item.status == "waiting" -> R.string.ai_waiting_for_input
                            else -> R.string.ai_handoff_not_ready
                        }),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (ready) cs.primary else cs.onSurfaceVariant,
                    )
                }
            }
            Text(
                listOfNotNull(brand.displayName, shortId.takeIf { it.isNotBlank() },
                    if (item.sleeping) stringResource(R.string.bot_sleeping) else null).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
            )
            Text(
                item.cwd, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace,
                maxLines = if (ready == null) Int.MAX_VALUE else 1,
                overflow = TextOverflow.MiddleEllipsis,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColumnScope.HandoffConfirmation(
    target: AiItemDto,
    sourceLabel: String,
    quote: String,
    returning: Boolean,
    sending: Boolean,
    onSend: (String) -> Unit,
) {
    val review = stringResource(R.string.ai_handoff_review_prompt)
    val resume = stringResource(R.string.ai_handoff_continue_prompt)
    var instruction by remember { mutableStateOf(if (returning) resume else review) }
    val fits = remember(instruction, sourceLabel, quote) {
        BotHandoff.fits(BotHandoff.prompt(sourceLabel, instruction, quote))
    }
    Column(
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        HandoffTarget(target)
        Text(
            stringResource(R.string.ai_handoff_permissions),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = instruction == review,
                onClick = { instruction = review },
                label = { Text(stringResource(R.string.ai_handoff_review)) },
                enabled = !sending,
            )
            FilterChip(
                selected = instruction == resume,
                onClick = { instruction = resume },
                label = { Text(stringResource(R.string.ai_handoff_continue)) },
                enabled = !sending,
            )
        }
        OutlinedTextField(
            value = instruction,
            onValueChange = { instruction = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.ai_handoff_task)) },
            enabled = !sending,
            isError = !fits,
            minLines = 2,
            maxLines = 5,
        )
        if (!fits) {
            Text(
                stringResource(R.string.ai_handoff_too_long),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        HandoffQuote(sourceLabel, quote, enabled = !sending)
    }
    Button(
        onClick = { onSend(instruction) },
        enabled = !sending && fits && instruction.isNotBlank() && quote.isNotBlank(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(stringResource(if (sending) R.string.ai_sending else R.string.ai_handoff_send))
    }
}

@Composable
private fun HandoffQuote(sourceLabel: String, quote: String, enabled: Boolean) {
    var expanded by remember { mutableStateOf(false) }
    var collapsible by remember { mutableStateOf(false) }
    Text(stringResource(R.string.ai_handoff_quote, sourceLabel), style = MaterialTheme.typography.labelLarge)
    Text(
        quote,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = if (expanded) Int.MAX_VALUE else 4,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (!expanded) collapsible = it.hasVisualOverflow },
    )
    if (collapsible) {
        TextButton(onClick = { expanded = !expanded }, enabled = enabled) {
            Text(stringResource(if (expanded) R.string.ai_collapse else R.string.ai_handoff_expand))
        }
    }
}
