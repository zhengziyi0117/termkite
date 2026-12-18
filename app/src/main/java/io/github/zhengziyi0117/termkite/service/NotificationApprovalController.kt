package io.github.zhengziyi0117.termkite.service

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.app.NotificationCompat
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.SessionManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** One targeted snapshot read when building a waiting notification. No independent poller. */
internal class NotificationApprovalController(
    private val app: Context,
    private val sessions: SessionManager,
    private val render: (LiveIslandState, List<NotificationCompat.Action>) -> Unit,
) {
    private val scope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private val tickets = ApprovalTickets()
    private var shown: LiveIslandState? = null
    private var refresh: Job? = null

    private fun enabled() =
        Build.VERSION.SDK_INT >= 31 &&
            sessions.preferences.value.let {
                it.liveNotificationEnabled && it.quickNotificationApproval
            }

    private fun unlocked() =
        app.getSystemService(KeyguardManager::class.java)?.let {
            !it.isDeviceLocked && !it.isKeyguardLocked
        } == true

    private fun origin(s: LiveIslandState) =
        ApprovalOrigin(s.sourceHostId, s.sourceSessionId, s.sourceItemId, s.agentKind)

    private fun live(o: ApprovalOrigin) =
        sessions.sessions.value.any { it.connected && it.sessionId == o.ssh && it.hostId == o.host }

    fun update(state: LiveIslandState) {
        refresh?.cancel()
        if (shown?.let(::origin) != origin(state) || !enabled() || state.agentStatus != "waiting")
            tickets.clear()
        shown = state
        if (!enabled() || state.agentStatus != "waiting") return
        val o = origin(state)
        if (!live(o) || o.target.isBlank()) return
        refresh =
            scope.launch {
                val snap = sessions.fetchLiveApprovalReview(o.ssh, o.target).getOrNull()
                if (shown != state || !live(o) || !enabled()) return@launch
                val review = Review.from(o, snap, System.currentTimeMillis())
                if (review == null) {
                    tickets.clear()
                    return@launch
                }
                val ticket = tickets.offer(review, System.currentTimeMillis()) ?: return@launch
                render(state, listOf(denyAction(ticket.token)))
            }
    }

    private fun denyAction(token: String): NotificationCompat.Action {
        val intent =
            Intent(app, SshForegroundService::class.java).apply {
                action = ACTION
                data =
                    Uri.Builder()
                        .scheme("termkite-internal")
                        .authority("approval")
                        .appendPath(token)
                        .appendPath("deny")
                        .build()
            }
        val pending =
            PendingIntent.getService(
                app,
                0,
                intent,
                PendingIntent.FLAG_ONE_SHOT or PendingIntent.FLAG_IMMUTABLE,
            )
        return NotificationCompat.Action.Builder(0, app.getString(R.string.tk_quick_deny), pending)
            .setAuthenticationRequired(true)
            .build()
    }

    fun submit(uri: Uri?) {
        val parts =
            uri?.takeIf { it.scheme == "termkite-internal" && it.authority == "approval" }
                ?.pathSegments ?: return
        if (parts.size != 2 || parts[1] != "deny" || !enabled()) return
        val decision = parts[1]
        val review =
            tickets.claim(parts[0], decision, unlocked(), System.currentTimeMillis()) ?: return
        val o = review.scope
        val state = shown ?: return
        render(
            state,
            emptyList(),
        ) // Retire the decision button immediately. Never retry an uncertain write.
        if (state.agentStatus != "waiting" || origin(state) != o || !live(o)) return
        scope.launch {
            val snap = sessions.fetchLiveApprovalReview(o.ssh, o.target).getOrNull()
            if (
                !enabled() ||
                    !unlocked() ||
                    !live(o) ||
                    shown?.agentStatus != "waiting" ||
                    shown?.let(::origin) != o ||
                    Review.from(o, snap, System.currentTimeMillis()) != review
            )
                return@launch
            // The daemon independently checks target, native session, turn and one-shot request.
            sessions.respondAiApproval(o.ssh, o.target, review.pending.requestId, "deny")
        }
    }

    fun close() {
        tickets.clear()
        scope.cancel()
    }

    companion object {
        const val ACTION = "io.github.zhengziyi0117.termkite.NOTIFICATION_DECISION"
    }
}
