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
import io.github.zhengziyi0117.termkite.data.AgentHarness
import io.github.zhengziyi0117.termkite.data.BotHandoff
import io.github.zhengziyi0117.termkite.data.SessionManager
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.ui.components.BotAction
import io.github.zhengziyi0117.termkite.ui.components.BotHandoffSheet
import io.github.zhengziyi0117.termkite.ui.components.resolveAgentBrand
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

internal fun canStartConsult(source: AiItemDto?, snapshot: AiChatSnapshotDto?): Boolean =
    source != null && snapshot?.canConsult == true && !snapshot.sleeping &&
        source.agentKind == AgentHarness.CODEX.id && BotHandoff.isReady(source) &&
        snapshot.pendingApproval == null && snapshot.pendingQuestion == null &&
        snapshot.queuedPrompts.isEmpty() && snapshot.activities.none { it.status == "running" }

/** Both actions use a freshly checked peer on this connection, outside either chat's drafts and queue. */
@Composable
internal fun ChatHandoff(
    manager: SessionManager,
    session: ActiveSession,
    source: AiItemDto,
    action: BotAction,
    consultReady: Boolean,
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
        action = action,
        targets = targets,
        consultReady = consultReady,
        loadingFailed = loadingFailed,
        sending = sending,
        uncertain = uncertain,
        onRetry = { refresh++ },
        onSend = send@{ target, role, instruction ->
            if (sending || uncertain || !manager.handoffIsCurrent(session, source.id)) return@send
            val recipient = targets?.singleOrNull { BotHandoff.sameSession(it, target) } ?: return@send
            val delivery = when (action) {
                is BotAction.Share -> {
                    val request = BotHandoff.request(source, recipient, action.message, sourceLabel, instruction) ?: return@send
                    manager.sendHandoff(session, request)
                }
                BotAction.Consult -> {
                    if (!consultReady) return@send
                    val request = BotHandoff.consult(source, recipient, role, instruction) ?: return@send
                    manager.sendAiConsult(session, request)
                }
            }
            sending = true
            scope.launch {
                val confirmed = try {
                    delivery.await().isSuccess
                } catch (_: Exception) {
                    ensureActive()
                    false
                }
                sending = false
                if (confirmed && manager.handoffIsCurrent(session, source.id)) {
                    onSent(recipient)
                } else {
                    uncertain = true
                }
            }
        },
        onDismiss = onDismiss,
    )
}
