package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.SessionStatusDto
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SessionHealthTest {
    private fun session(id: Long) = ActiveSession(id, "host-$id", "dev", "example.test")

    @Test
    fun lateReconnectCannotReviveClosedOrReplacedTabsOrDisplaceARecoveredConnection() {
        val source = session(1).copy(connected = false)
        val replacement = source.copy(sessionId = 2, connected = true)
        val sibling = replacement.copy(sessionId = 3)
        for (current in listOf(
            emptyList(),
            listOf(sibling),
            listOf(source.copy(hostId = "another-host")),
            listOf(source.copy(connected = true)),
        )) {
            val sessions = MutableStateFlow(current)
            val selected = current.singleOrNull()?.sessionId
            val active = MutableStateFlow(selected)
            assertFalse(replaceReconnectedSession(sessions, active, source, replacement))
            assertEquals(current, sessions.value)
            assertEquals(selected, active.value)
        }
    }

    @Test
    fun reconnectPreservesTabOrderAndFollowsSelectionOnlyIfStillSelected() {
        val source = session(1).copy(connected = false)
        val live = source.copy(sessionId = 2, connected = true)
        val sibling = session(3)
        val sessions = MutableStateFlow(listOf(source, sibling))
        val active = MutableStateFlow<Long?>(source.sessionId)
        assertTrue(replaceReconnectedSession(sessions, active, source, live))
        assertEquals(listOf(live, sibling), sessions.value)
        assertEquals(live.sessionId, active.value)

        active.value = sibling.sessionId
        val manual = live.copy(sessionId = 4)
        assertTrue(replaceReconnectedSession(sessions, active, live, manual))
        assertEquals(listOf(manual, sibling), sessions.value)
        assertEquals(sibling.sessionId, active.value)
    }

    @Test
    fun lateCheckCannotRestoreRemovedSessionsOrOverwriteNewerFields() {
        val first = session(1)
        val second = session(2)
        val third = session(3)
        val sessions = MutableStateFlow(listOf(first, second, third))
        val reconnected = first.copy(sessionId = 4)
        val added = session(5)
        val changed = third.copy(ai = third.ai.copy(installed = true))
        val notifications = mutableListOf<List<Long>>()
        refreshSessionHealth(sessions, { id ->
            if (id == 1L) sessions.value = listOf(reconnected, added, changed)
            if (id == 3L) SessionStatusDto(id, "connected", latencyMs = 24) else null
        }) { notifications.add(it) }
        assertEquals(listOf(reconnected, added, changed.copy(latencyMs = 24)), sessions.value)
        assertEquals(listOf(emptyList<Long>()), notifications)
    }

    @Test
    fun dropsOnlyTheMatchingLiveConnectionAndNotifiesOnce() {
        val sessions = MutableStateFlow(listOf(session(1), session(2), session(3)))
        val read = { id: Long ->
            when (id) {
                1L -> SessionStatusDto(1, "closed", error = "closed")
                2L -> null
                else -> SessionStatusDto(999, "closed")
            }
        }
        val notifications = mutableListOf<List<Long>>()
        refreshSessionHealth(sessions, read) { notifications.add(it) }
        refreshSessionHealth(sessions, read) { fail("repeated drop") }
        assertEquals(listOf(listOf(1L, 2L)), notifications)
        assertEquals("closed", sessions.value.first().error)
        assertEquals(listOf(false, false, true), sessions.value.map { it.connected })
    }
}
