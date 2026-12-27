package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.SessionStatusDto
import kotlinx.coroutines.flow.MutableStateFlow

// A user may reconnect a live tab. A dropped tab that recovered during the request wins instead.
internal fun ActiveSession.matchesReconnectSource(source: ActiveSession): Boolean =
    sessionId == source.sessionId && hostId == source.hostId && (source.connected || !connected)

internal fun replaceReconnectedSession(
    sessions: MutableStateFlow<List<ActiveSession>>,
    activeSessionId: MutableStateFlow<Long?>,
    source: ActiveSession,
    replacement: ActiveSession,
): Boolean {
    if (replacement.hostId != source.hostId) return false
    while (true) {
        val current = sessions.value
        val index = current.indexOfFirst { it.matchesReconnectSource(source) }
        if (index < 0) return false
        val updated = current.toMutableList()
        updated[index] = replacement
        if (sessions.compareAndSet(current, updated)) {
            activeSessionId.compareAndSet(source.sessionId, replacement.sessionId)
            return true
        }
    }
}

internal fun refreshSessionHealth(
    sessions: MutableStateFlow<List<ActiveSession>>,
    readStatus: (Long) -> SessionStatusDto?,
    onChanged: (newlyDropped: List<Long>) -> Unit,
) {
    // Read JNI once per connection. A concurrent edit only retries the merge, never the network work.
    val checks = sessions.value.filter { it.connected }.associate { it.sessionId to readStatus(it.sessionId) }
    while (true) {
        val current = sessions.value
        val dropped = mutableListOf<Long>()
        val updated = current.map { session ->
            val id = session.sessionId
            if (!session.connected || id !in checks) return@map session
            val status = checks[id]
            when {
                status != null && status.sessionId != id -> session
                status == null || status.state == "closed" -> {
                    dropped += id
                    session.copy(connected = false, error = status?.error ?: session.error)
                }
                status.latencyMs != null && status.latencyMs != session.latencyMs ->
                    session.copy(latencyMs = status.latencyMs)
                else -> session
            }
        }
        if (current == updated) return
        if (sessions.compareAndSet(current, updated)) {
            onChanged(dropped)
            return
        }
    }
}
