package io.github.zhengziyi0117.termkite.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.BotHandoff
import io.github.zhengziyi0117.termkite.data.SessionIdFormatter
import io.github.zhengziyi0117.termkite.nativecore.AiConsultDto
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto

@Composable
internal fun ColumnScope.ConsultConfirmation(
    target: AiItemDto,
    ready: Boolean,
    sending: Boolean,
    onSend: (role: String, text: String) -> Unit,
) {
    // This one-turn authorization has its own text. Neither chat's draft or attachments are read.
    var role by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }
    val validRole = BotHandoff.validConsultRole(role)
    val validText = BotHandoff.validConsultText(text)
    val cs = MaterialTheme.colorScheme
    Column(
        modifier = Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HandoffTarget(target)
        Text(
            stringResource(R.string.bot_consult_permission),
            style = MaterialTheme.typography.bodyMedium,
            color = cs.onSurfaceVariant,
        )
        OutlinedTextField(
            value = role,
            onValueChange = { role = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.bot_consult_role)) },
            singleLine = true,
            enabled = !sending,
            isError = !validRole,
        )
        if (!validRole) {
            Text(stringResource(R.string.bot_consult_role_invalid), style = MaterialTheme.typography.bodySmall, color = cs.error)
        }
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.bot_consult_task)) },
            enabled = !sending,
            isError = text.isNotBlank() && !validText,
            minLines = 3,
            maxLines = 6,
        )
        if (text.isNotBlank() && !validText) {
            Text(stringResource(R.string.bot_consult_task_invalid), style = MaterialTheme.typography.bodySmall, color = cs.error)
        }
        if (!ready && !sending) {
            Text(stringResource(R.string.bot_consult_busy), style = MaterialTheme.typography.bodyMedium, color = cs.error)
        }
    }
    Button(
        onClick = { onSend(role, text) },
        enabled = ready && !sending && validRole && validText,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
    ) {
        Text(stringResource(if (sending) R.string.ai_sending else R.string.bot_consult_send))
    }
}

@StringRes
internal fun consultStatusLabel(status: String): Int = when (status) {
    "available" -> R.string.bot_consult_available
    "working" -> R.string.bot_consult_working
    "approval" -> R.string.bot_consult_approval
    "question" -> R.string.bot_consult_question
    "completed" -> R.string.bot_consult_completed
    "failed" -> R.string.bot_consult_failed
    "cancelled" -> R.string.bot_consult_cancelled
    "incomplete" -> R.string.bot_consult_incomplete
    "timeout" -> R.string.bot_consult_timeout
    "unused" -> R.string.bot_consult_unused
    else -> R.string.bot_consult_unknown
}

@Composable
internal fun BotSessionStatus(
    sleeping: Boolean,
    summary: String,
    consult: AiConsultDto?,
    onOpenDetails: () -> Unit,
) {
    if (!sleeping && consult == null) return
    val cs = MaterialTheme.colorScheme
    val status = listOfNotNull(
        if (sleeping) stringResource(R.string.bot_sleeping) else null,
        consult?.let { stringResource(consultStatusLabel(it.status)) },
    ).joinToString(" · ")
    val detail = if (sleeping && summary.isNotBlank()) summary else consult?.let {
        stringResource(R.string.bot_consult_ids, SessionIdFormatter.shorten(it.peerId), SessionIdFormatter.shorten(it.id))
    }
    Row(
        modifier = Modifier.fillMaxWidth()
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.ai_view_details), onClick = onOpenDetails)
            .heightIn(min = 48.dp).padding(horizontal = ExpressiveTokens.ScreenPadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (sleeping) Icons.Outlined.Bedtime else Icons.Outlined.SwapHoriz,
            contentDescription = null, tint = cs.primary, modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(status, style = MaterialTheme.typography.labelLarge, color = cs.onSurface)
            if (detail != null) Text(
                detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = cs.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
}
