package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatSnapshotRefreshTest {
    @Test
    fun thoughtAndToolUpdatesCanGrowIndependently() {
        val first = AiChatSnapshotDto(
            targetId = "agy-fixture",
            cacheRevision = 1,
            messages = listOf(ChatMessageDto(id = "answer", thinking = "A")),
        )
        val toolOnly = first.copy(
            cacheRevision = 2,
            messages = listOf(first.messages.single().copy(tools = listOf(ChatToolCallDto()))),
        )
        val laterThought = toolOnly.copy(
            cacheRevision = 3,
            messages = listOf(toolOnly.messages.single().copy(thinking = "AB")),
        )
        assertTrue(ChatSnapshotRefresh.accepts(toolOnly, first.targetId, 1, true))
        assertEquals("A", toolOnly.messages.single().thinking)
        assertTrue(ChatSnapshotRefresh.accepts(laterThought, first.targetId, 2, true))
        assertEquals("AB", laterThought.messages.single().thinking)
        assertFalse(ChatSnapshotRefresh.accepts(toolOnly, first.targetId, 3, true))
        assertFalse(ChatSnapshotRefresh.accepts(laterThought, first.targetId, 3, true))
    }

    @Test
    fun reconnectAndTargetSwitchDiscardOldResponses() {
        val snap = AiChatSnapshotDto(targetId = "agy-fixture", cacheRevision = 9)
        assertFalse(ChatSnapshotRefresh.accepts(snap, snap.targetId, 0, false))
        assertFalse(ChatSnapshotRefresh.accepts(snap, "other-target", 0, true))
        assertTrue(ChatSnapshotRefresh.accepts(snap.copy(cacheRevision = 1), snap.targetId, 0, true))
    }

    @Test
    fun resetDropsInFlightSnapshotsWithoutConsumingTheNextRevision() {
        val nativeReset = AiChatSnapshotDto(targetId = "agy-fixture", cacheRevision = 8)
        assertFalse(ChatSnapshotRefresh.accepts(nativeReset, nativeReset.targetId, 7, true, isResetSettled = false))
        assertTrue(ChatSnapshotRefresh.accepts(nativeReset, nativeReset.targetId, 7, true, isResetSettled = true))
    }

    @Test
    fun peekIntervalsAreResponsive() {
        assertEquals(50L, ChatSnapshotRefresh.peekIntervalMs(working = true))
        assertEquals(250L, ChatSnapshotRefresh.peekIntervalMs(working = false))
    }
}
