package io.github.zhengziyi0117.termkite.ui.screens

import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.BotHandoff
import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import io.github.zhengziyi0117.termkite.nativecore.AiItemDto
import io.github.zhengziyi0117.termkite.nativecore.BackgroundActivityDto
import io.github.zhengziyi0117.termkite.nativecore.ChatContextInfoDto
import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.PendingApprovalDto
import io.github.zhengziyi0117.termkite.nativecore.PendingQuestionDto
import io.github.zhengziyi0117.termkite.nativecore.QueuedPromptDto
import io.github.zhengziyi0117.termkite.ui.components.consultStatusLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatHandoffTest {
    private val item = AiItemDto(id = "a", isAgent = true, cwd = "/sample", agentKind = "codex")
    private val ready = AiChatSnapshotDto(
        targetId = item.id, agentKind = item.agentKind, canConsult = true,
        context = ChatContextInfoDto(sessionId = "native-a", cwd = item.cwd),
    )

    private fun visible(snapshot: AiChatSnapshotDto?, row: AiItemDto = item) =
        canStartConsult(BotHandoff.source(row, snapshot), snapshot)

    @Test
    fun pickerShowsOnlyCompleteRepliesFromTheVerifiedSessionNewestFirst() {
        val first = ChatMessageDto(id = "first", text = "one")
        val last = first.copy(id = "last", text = "two")
        val snapshot = ready.copy(messages = listOf(
            first, first.copy(id = "user", role = "user"), first.copy(id = "partial", textTruncated = true),
            last, first.copy(id = "empty", text = ""),
        ))
        val source = requireNotNull(BotHandoff.source(item, snapshot))
        assertEquals(listOf(last, first), handoffReplies(source, snapshot))
        assertTrue(handoffReplies(null, snapshot).isEmpty())
        assertTrue(handoffReplies(source, null).isEmpty())
        assertTrue(handoffReplies(source, snapshot.copy(targetId = "b")).isEmpty())
        assertTrue(handoffReplies(source, snapshot.copy(context = ready.context.copy(sessionId = "reset"))).isEmpty())
    }

    @Test
    fun entryRequiresVerifiedCodexToolAndSession() {
        assertTrue(visible(ready))
        assertTrue(visible(ready.copy(status = "done")))
        assertFalse(visible(null))
        assertFalse(visible(ready.copy(canConsult = false)))
        assertFalse(visible(ready.copy(targetId = "b")))
        assertFalse(visible(ready.copy(context = ready.context.copy(sessionId = ""))))
        assertFalse(visible(ready.copy(agentKind = "claude"), item.copy(agentKind = "claude")))
    }

    @Test
    fun entryClosesForBusyOrSleepingSourceEvenIfDashboardWasIdle() {
        assertFalse(visible(ready.copy(status = "working")))
        assertFalse(visible(ready.copy(sleeping = true)))
        assertFalse(visible(ready.copy(pendingApproval = PendingApprovalDto())))
        assertFalse(visible(ready.copy(pendingQuestion = PendingQuestionDto())))
        assertFalse(visible(ready.copy(queuedPrompts = listOf(QueuedPromptDto()))))
        assertFalse(visible(ready.copy(activities = listOf(BackgroundActivityDto()))))
        assertFalse(visible(ready, item.copy(runningActivities = 1)))
    }

    @Test
    fun onlyCompletedShowsReturnedAndUnknownStatusesAreNotSuccess() {
        val labels = listOf(
            "available", "working", "approval", "question", "completed", "failed",
            "cancelled", "incomplete", "timeout", "unused", "future",
        ).map(::consultStatusLabel)
        assertEquals(labels.size, labels.distinct().size)
        assertEquals(R.string.bot_consult_completed, consultStatusLabel("completed"))
        assertEquals(R.string.bot_consult_unknown, consultStatusLabel("future"))
    }
}
