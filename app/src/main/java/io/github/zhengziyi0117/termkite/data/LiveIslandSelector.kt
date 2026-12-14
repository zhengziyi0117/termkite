package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrItemDto
import io.github.zhengziyi0117.termkite.service.LiveIslandState

data class ActiveChatLiveTelemetry(
    val sessionId: Long,
    val hostId: String,
    val itemId: String,
    val agentKind: String,
    val title: String,
    val status: String,
    val statusMessage: String,
    val contextPercent: Int,
)

private data class ScopedAgentItem(
    val session: ActiveSession,
    val item: HerdrItemDto,
)

/**
 * Pure selector that chooses what the Dynamic Island / Live Notification displays while
 * preserving the TRUE source host, SSH session ID, and pane/item ID of the selected agent.
 */
object LiveIslandSelector {
    fun select(
        liveSessions: List<ActiveSession>,
        activeSessionId: Long?,
        dashboards: Map<Long, HerdrDashboardDto>,
        activeChat: ActiveChatLiveTelemetry?,
    ): LiveIslandState? {
        val connected = liveSessions.filter { it.connected }
        val activeSession = connected.find { it.sessionId == activeSessionId } ?: connected.firstOrNull()
            ?: return null
        val sessionsById = connected.associateBy { it.sessionId }

        val scopedAgents = dashboards
            .filterKeys { it in sessionsById }
            .flatMap { (sid, dash) ->
                val sess = sessionsById[sid] ?: return@flatMap emptyList()
                dash.items.filter { it.isAgent }.map { ScopedAgentItem(sess, it) }
            }

        val chatSession = activeChat?.let { sessionsById[it.sessionId] }
        val waitingScoped = scopedAgents.firstOrNull { it.item.status == "waiting" }
        val workingScoped = scopedAgents.firstOrNull { it.item.status == "working" }
        val fallbackScoped = scopedAgents.firstOrNull()

        return when {
            activeChat != null && chatSession != null && activeChat.status == "waiting" -> LiveIslandState(
                hostTitle = chatSession.label,
                subtitle = chatSession.address,
                sessionCount = connected.size,
                sourceSessionId = chatSession.sessionId,
                sourceHostId = chatSession.hostId,
                sourceItemId = activeChat.itemId,
                agentKind = activeChat.agentKind,
                agentTitle = activeChat.title,
                agentStatus = "waiting",
                agentStatusMessage = activeChat.statusMessage,
                contextPercent = activeChat.contextPercent,
                taskProgress = -1,
                activeAgentCount = scopedAgents.size,
            )

            waitingScoped != null -> LiveIslandState(
                hostTitle = waitingScoped.session.label,
                subtitle = waitingScoped.session.address,
                sessionCount = connected.size,
                sourceSessionId = waitingScoped.session.sessionId,
                sourceHostId = waitingScoped.session.hostId,
                sourceItemId = waitingScoped.item.id,
                agentKind = waitingScoped.item.agentKind,
                agentTitle = waitingScoped.item.title.ifBlank { waitingScoped.item.name },
                agentStatus = "waiting",
                agentStatusMessage = waitingScoped.item.statusMessage,
                contextPercent = -1,
                taskProgress = waitingScoped.item.progress ?: -1,
                activeAgentCount = scopedAgents.size,
            )

            activeChat != null && chatSession != null -> LiveIslandState(
                hostTitle = chatSession.label,
                subtitle = chatSession.address,
                sessionCount = connected.size,
                sourceSessionId = chatSession.sessionId,
                sourceHostId = chatSession.hostId,
                sourceItemId = activeChat.itemId,
                agentKind = activeChat.agentKind,
                agentTitle = activeChat.title,
                agentStatus = activeChat.status,
                agentStatusMessage = activeChat.statusMessage,
                contextPercent = activeChat.contextPercent,
                taskProgress = -1,
                activeAgentCount = scopedAgents.size,
            )

            workingScoped != null -> LiveIslandState(
                hostTitle = workingScoped.session.label,
                subtitle = workingScoped.session.address,
                sessionCount = connected.size,
                sourceSessionId = workingScoped.session.sessionId,
                sourceHostId = workingScoped.session.hostId,
                sourceItemId = workingScoped.item.id,
                agentKind = workingScoped.item.agentKind,
                agentTitle = workingScoped.item.title.ifBlank { workingScoped.item.name },
                agentStatus = "working",
                agentStatusMessage = workingScoped.item.statusMessage,
                contextPercent = -1,
                taskProgress = workingScoped.item.progress ?: -1,
                activeAgentCount = scopedAgents.size,
            )

            fallbackScoped != null -> LiveIslandState(
                hostTitle = fallbackScoped.session.label,
                subtitle = fallbackScoped.session.address,
                sessionCount = connected.size,
                sourceSessionId = fallbackScoped.session.sessionId,
                sourceHostId = fallbackScoped.session.hostId,
                sourceItemId = fallbackScoped.item.id,
                agentKind = fallbackScoped.item.agentKind,
                agentTitle = fallbackScoped.item.title.ifBlank { fallbackScoped.item.name },
                agentStatus = fallbackScoped.item.status,
                agentStatusMessage = fallbackScoped.item.statusMessage,
                contextPercent = -1,
                taskProgress = fallbackScoped.item.progress ?: -1,
                activeAgentCount = scopedAgents.size,
            )

            else -> LiveIslandState(
                hostTitle = activeSession.label,
                subtitle = activeSession.address,
                sessionCount = connected.size,
                sourceSessionId = activeSession.sessionId,
                sourceHostId = activeSession.hostId,
                sourceItemId = "",
            )
        }
    }
}
