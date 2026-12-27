package io.github.zhengziyi0117.termkite.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import io.github.zhengziyi0117.termkite.data.ActiveSession
import io.github.zhengziyi0117.termkite.data.BotHandoff
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.ui.components.BotHandoffSheet
import io.github.zhengziyi0117.termkite.ui.components.resolveAgentBrand
import kotlinx.coroutines.launch

/** Reopen the picker on each share. The server rechecks both identities and the exact quote at send. */
@Composable
internal fun ChatHandoff(
    manager: SessionManager,
    session: ActiveSession,
    source: AiItemDto,
    message: ChatMessageDto,
    preferred: AiItemDto?,
    onSent: (AiItemDto) -> Unit,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sourceLabel = resolveAgentBrand(source.agentKind).displayName
    var refresh by remember { mutableIntStateOf(0) }
    var targets by remember { mutableStateOf<List<AiItemDto>?>(null) }
    var loadingFailed by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var uncertain by remember { mutableStateOf(false) }

    LaunchedEffect(refresh) {
        loadingFailed = false
        val dashboard = manager.refreshAiDashboard(session.sessionId, force = true).getOrNull()
        targets = dashboard?.takeIf { it.running }?.let { BotHandoff.targets(it.items, source) }
        loadingFailed = targets == null
    }

    BotHandoffSheet(
        hostLabel = session.label,
        sourceLabel = sourceLabel,
        quote = message.text,
        targets = targets,
        preferred = preferred,
        loadingFailed = loadingFailed,
        sending = sending,
        uncertain = uncertain,
        onRetry = { refresh++ },
        onSend = send@{ target, instruction ->
            if (sending || uncertain || !manager.handoffIsCurrent(session, source.id)) return@send
            val recipient = targets?.singleOrNull { BotHandoff.sameSession(it, target) } ?: return@send
            val request = BotHandoff.request(source, recipient, message, sourceLabel, instruction) ?: return@send
            sending = true
            scope.launch {
                val result = manager.sendHandoff(session, request).await()
                sending = false
                if (result.isSuccess && manager.handoffIsCurrent(session, source.id)) {
                    onSent(recipient)
                } else {
                    uncertain = true
                }
            }
        },
        onDismiss = onDismiss,
    )
}
