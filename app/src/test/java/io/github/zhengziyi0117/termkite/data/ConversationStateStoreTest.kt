package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ConversationStateStoreTest {

    @Test
    fun isolatesDraftsAttachmentsAndOutgoingAcrossTwoHostsWithSamePaneId() = runTest {
        var persisted: Map<String, String> = emptyMap()
        val store = ConversationStateStore(
            initialDrafts = mapOf("pane-1" to "legacy-unscoped-draft"),
            persistDrafts = { persisted = it },
        )

        // Legacy unscoped draft must NOT leak into either host-a or host-b
        assertEquals("", store.getDraft("host-a", "pane-1"))
        assertEquals("", store.getDraft("host-b", "pane-1"))

        store.updateDraft("host-a", "pane-1", "draft for A")
        store.updateDraft("host-b", "pane-1", "draft for B")
        assertEquals("draft for A", store.getDraft("host-a", "pane-1"))
        assertEquals("draft for B", store.getDraft("host-b", "pane-1"))
        assertEquals("draft for A", persisted[ConversationKeys.draftKey("host-a", "pane-1")])

        store.addAttachment(10L, "pane-1", ChatAttachment("a1", "a.png", "/tmp/a.png", isImage = true))
        store.addAttachment(20L, "pane-1", ChatAttachment("b1", "b.png", "/tmp/b.png", isImage = true))
        assertEquals(1, store.pendingAttachments.value[ConversationKeys.memoryKey(10L, "pane-1")]?.size)
        assertEquals("a.png", store.pendingAttachments.value[ConversationKeys.memoryKey(10L, "pane-1")]?.first()?.displayName)
        assertEquals("b.png", store.pendingAttachments.value[ConversationKeys.memoryKey(20L, "pane-1")]?.first()?.displayName)

        // Disconnecting session 10 clears only session 10 runtime state
        store.clearSessionRuntimeState(10L)
        assertTrue(store.pendingAttachments.value[ConversationKeys.memoryKey(10L, "pane-1")].isNullOrEmpty())
        assertEquals(1, store.pendingAttachments.value[ConversationKeys.memoryKey(20L, "pane-1")]?.size)
    }

    @Test
    fun timeoutMarksAmbiguousWithoutDoubleSubmitAndReconcilesWhenObserved() = runTest {
        val store = ConversationStateStore(initialDrafts = emptyMap(), persistDrafts = {})
        var sendCount = 0
        var reconcileTriggered = 0

        store.dispatchPromptOnce(
            scope = this,
            sessionId = 1L,
            hostId = "host-a",
            targetId = "pane-1",
            text = "deploy staging",
            trackOptimistic = true,
            sendAction = { _, _, _ ->
                sendCount += 1
                Result.failure(IllegalStateException("${RustBridge.SEND_AMBIGUOUS_PREFIX}Ai RPC `agent.prompt` timed out"))
            },
            onReconcileRequested = { reconcileTriggered += 1 },
        )
        advanceUntilIdle()

        // Exactly ONE submission attempt; zero blind retry on timeout
        assertEquals(1, sendCount)
        assertEquals(1, reconcileTriggered)

        val memKey = ConversationKeys.memoryKey(1L, "pane-1")
        val pending = store.outgoingMessages.value[memKey].orEmpty()
        assertEquals(1, pending.size)
        assertEquals(OutgoingMessageState.AMBIGUOUS_NEED_RECONCILE, pending.first().state)

        // Reconcile when remote transcript actually contains the message -> clears pending item
        store.reconcileWithRemote(
            sessionId = 1L,
            targetId = "pane-1",
            remoteMessages = listOf(ChatMessageDto(id = "u-1", role = "user", text = "deploy staging")),
        )
        assertTrue(store.outgoingMessages.value[memKey].isNullOrEmpty())
    }

    @Test
    fun explicitFailureAllowsRestoringTextBackToDraft() = runTest {
        val store = ConversationStateStore(initialDrafts = emptyMap(), persistDrafts = {})
        val msgId = store.dispatchPromptOnce(
            scope = this,
            sessionId = 2L,
            hostId = "host-b",
            targetId = "pane-2",
            text = "fix login bug",
            trackOptimistic = true,
            sendAction = { _, _, _ -> Result.failure(IllegalStateException("pane closed")) },
        )
        advanceUntilIdle()

        val memKey = ConversationKeys.memoryKey(2L, "pane-2")
        assertEquals(OutgoingMessageState.FAILED, store.outgoingMessages.value[memKey]?.first()?.state)

        store.restoreFailedToDraft(2L, "host-b", "pane-2", msgId!!)
        assertEquals("fix login bug", store.getDraft("host-b", "pane-2"))
        assertTrue(store.outgoingMessages.value[memKey].isNullOrEmpty())
    }

    @Test
    fun migrateSessionIdPreservesOpenChatAttachmentsAndOutgoingMessages() = runTest {
        val store = ConversationStateStore(initialDrafts = emptyMap(), persistDrafts = {})
        store.setActiveConversation(101L, "pane-7")
        store.addAttachment(101L, "pane-7", ChatAttachment("att-1", "shot.png", "/tmp/shot.png", isImage = true))
        store.dispatchPromptOnce(
            scope = this,
            sessionId = 101L,
            hostId = "host-1",
            targetId = "pane-7",
            text = "hello after unlock",
            trackOptimistic = true,
            sendAction = { _, _, _ -> Result.failure(IllegalStateException("SSH transport closed")) },
        )
        advanceUntilIdle()

        store.migrateSessionId(oldSessionId = 101L, newSessionId = 202L)

        assertEquals(ConversationKeys.memoryKey(202L, "pane-7"), store.activeConversationKey.value)
        assertTrue(store.pendingAttachments.value[ConversationKeys.memoryKey(101L, "pane-7")].isNullOrEmpty())
        assertEquals(1, store.pendingAttachments.value[ConversationKeys.memoryKey(202L, "pane-7")]?.size)
        val migratedOutgoing = store.outgoingMessages.value[ConversationKeys.memoryKey(202L, "pane-7")].orEmpty()
        assertEquals(1, migratedOutgoing.size)
        assertEquals(202L, migratedOutgoing.first().sessionId)
        assertEquals("hello after unlock", migratedOutgoing.first().text)
    }

    @Test
    fun reconcileClearsSentPendingSyncWhenMatchedInRemoteQueuedTexts() = runTest {
        val store = ConversationStateStore(initialDrafts = emptyMap(), persistDrafts = {})
        store.dispatchPromptOnce(
            scope = this,
            sessionId = 3L,
            hostId = "host-c",
            targetId = "pane-3",
            text = "follow up while busy",
            trackOptimistic = true,
            sendAction = { _, _, _ -> Result.success(Unit) },
        )
        advanceUntilIdle()

        val memKey = ConversationKeys.memoryKey(3L, "pane-3")
        assertEquals(OutgoingMessageState.SENT_PENDING_SYNC, store.outgoingMessages.value[memKey]?.first()?.state)

        store.reconcileWithRemote(
            sessionId = 3L,
            targetId = "pane-3",
            remoteMessages = emptyList(),
            remoteQueuedTexts = listOf("follow up while busy"),
        )
        assertTrue(store.outgoingMessages.value[memKey].isNullOrEmpty())
    }
}
