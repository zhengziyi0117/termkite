package io.github.zhengziyi0117.termkite.service

import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.PendingApprovalDto
import java.util.UUID

/** Only opaque, one-use in-memory tokens enter PendingIntents. No chat/tool args in the intent. */
internal data class ApprovalOrigin(
    val host: String,
    val ssh: Long,
    val target: String,
    val harness: String,
)

internal data class Review(val scope: ApprovalOrigin, val pending: PendingApprovalDto) {
    companion object {
        fun from(scope: ApprovalOrigin, snap: AiChatSnapshotDto?, now: Long): Review? {
            val p = snap?.pendingApproval ?: return null
            if (
                scope.host.isBlank() ||
                    scope.ssh <= 0 ||
                    scope.target.isBlank() ||
                    snap.status != "waiting" ||
                    snap.targetId != scope.target ||
                    p.targetId != scope.target ||
                    p.harness.isBlank() ||
                    p.harness != snap.agentKind ||
                    p.harness != scope.harness ||
                    p.sessionId != snap.context.sessionId ||
                    p.requestId.isBlank() ||
                    p.sessionId.isBlank() ||
                    p.toolName.isBlank() ||
                    p.expiresAtMs <= now ||
                    snap.pendingQuestion != null
            )
                return null
            return Review(scope, p)
        }
    }
}

internal data class ApprovalTicket(val token: String, val review: Review)

internal class ApprovalTickets {
    private var current: ApprovalTicket? = null

    private data class RequestKey(
        val scope: ApprovalOrigin,
        val nativeSession: String,
        val id: String,
    )

    private val consumed = mutableMapOf<RequestKey, Long>()

    private fun key(review: Review) =
        RequestKey(review.scope, review.pending.sessionId, review.pending.requestId)

    @Synchronized
    fun clear() {
        current = null
    }

    @Synchronized
    fun offer(review: Review, now: Long): ApprovalTicket? {
        consumed.entries.removeAll { it.value <= now }
        if (review.pending.expiresAtMs <= now || key(review) in consumed || consumed.size >= 256) {
            current = null
            return null
        }
        return current?.takeIf { it.review == review }
            ?: ApprovalTicket(UUID.randomUUID().toString(), review).also { current = it }
    }

    @Synchronized
    fun claim(token: String, decision: String, unlocked: Boolean, now: Long): Review? {
        val ticket = current?.takeIf { it.token == token } ?: return null
        if (!unlocked || now >= ticket.review.pending.expiresAtMs || decision != "deny") return null
        current = null
        consumed[key(ticket.review)] = ticket.review.pending.expiresAtMs
        return ticket.review
    }
}
