package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiDashboardDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** The session manager's IO scope owns each read. Screens can stop awaiting it independently. */
internal class AiDashboardStore(
    private val scope: CoroutineScope,
    private val isConnected: (Long) -> Boolean,
    private val fetch: suspend (Long) -> Result<AiDashboardDto>,
    private val onApplied: (Long, AiDashboardDto) -> Unit,
    private val onFailure: (Long, Throwable) -> Unit,
    private val nowMs: () -> Long,
) {
    private class Entry {
        var pending: Deferred<Result<AiDashboardDto>>? = null
        var fetchedAt: Long? = null
        var issued = 0L
    }

    private val entries = mutableMapOf<Long, Entry>()
    private val snapshots = MutableStateFlow<Map<Long, AiDashboardDto>>(emptyMap())
    val dashboards = snapshots.asStateFlow()

    suspend fun refresh(sessionId: Long, force: Boolean = false): Result<AiDashboardDto> {
        val request = synchronized(this) {
            if (!isConnected(sessionId)) return Result.failure(IllegalStateException("SSH session disconnected"))
            val entry = entries.getOrPut(sessionId) { Entry() }
            if (!force) {
                entry.pending?.let { return@synchronized it }
                val last = entry.fetchedAt
                val snapshot = snapshots.value[sessionId]
                if (last != null && snapshot != null && nowMs() - last < 1_200L) {
                    return Result.success(snapshot)
                }
            }

            // A write followed by force must read again, even if an older poll is still running.
            entry.fetchedAt = null
            val sequence = ++entry.issued
            val next = scope.async(start = CoroutineStart.LAZY) { load(sessionId, entry, sequence) }
            entry.pending = next
            next.invokeOnCompletion {
                synchronized(this) {
                    if (entry.pending === next) entry.pending = null
                }
            }
            next
        }
        return request.await()
    }

    private suspend fun load(sessionId: Long, entry: Entry, sequence: Long): Result<AiDashboardDto> {
        val result = try {
            fetch(sessionId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
        currentCoroutineContext().ensureActive()
        synchronized(this) {
            if (entries[sessionId] !== entry || !isConnected(sessionId)) {
                return Result.failure(IllegalStateException("SSH session no longer active"))
            }
            if (sequence != entry.issued) {
                return if (entry.fetchedAt != null) Result.success(snapshots.value.getValue(sessionId))
                else Result.failure(IllegalStateException("Dashboard refresh superseded"))
            }
            result.onSuccess { dashboard ->
                entry.fetchedAt = nowMs()
                snapshots.value = snapshots.value + (sessionId to dashboard)
            }
        }
        result.onSuccess { onApplied(sessionId, it) }.onFailure { onFailure(sessionId, it) }
        return result
    }

    @Synchronized
    fun remove(sessionId: Long, migrateTo: Long? = null) {
        entries.remove(sessionId)
        val snapshot = snapshots.value[sessionId]
        val remaining = snapshots.value - sessionId
        snapshots.value = if (migrateTo != null && snapshot != null && migrateTo !in remaining) {
            remaining + (migrateTo to snapshot)
        } else remaining
    }

    @Synchronized
    fun clear() {
        entries.clear()
        snapshots.value = emptyMap()
    }
}
