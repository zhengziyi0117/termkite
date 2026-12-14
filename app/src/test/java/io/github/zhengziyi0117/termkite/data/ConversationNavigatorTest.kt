package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.ChatMessageDto
import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationNavigatorTest {

    @Test
    fun groupsTurnsAndCleansMarkdownAndImageTags() {
        val messages = listOf(
            ChatMessageDto(id = "u1", role = "user", text = "帮我修一下登录 bug\n[图片] /tmp/shot.png"),
            ChatMessageDto(
                id = "a1",
                role = "assistant",
                text = "## 修复总结\n- 已更新 [Auth.kt](file:///Auth.kt) 的 **token** 刷新逻辑",
                tools = listOf(ChatToolCallDto(name = "edit_file", summary = "Auth.kt")),
            ),
            ChatMessageDto(id = "u2", role = "user", text = "跑一下测试"),
            ChatMessageDto(
                id = "a2",
                role = "assistant",
                text = "",
                tools = listOf(
                    ChatToolCallDto(name = "run_command", summary = "cargo test"),
                    ChatToolCallDto(name = "read_file", summary = "lib.rs"),
                ),
            ),
        )

        val turns = ConversationNavigator.buildTurns(messages)
        assertEquals(2, turns.size)

        assertEquals(1, turns[0].turnNumber)
        assertEquals(0, turns[0].firstItemIndex)
        assertEquals(1, turns[0].assistantMessageIndex)
        assertEquals("帮我修一下登录 bug", turns[0].userSummary)
        assertTrue(turns[0].assistantSummary.contains("修复总结"))
        assertTrue(turns[0].assistantSummary.contains("Auth.kt"))
        assertFalse(turns[0].assistantSummary.contains("**"))
        assertEquals(1, turns[0].toolCount)

        assertEquals(2, turns[1].turnNumber)
        assertEquals(2, turns[1].firstItemIndex)
        assertEquals(3, turns[1].assistantMessageIndex)
        assertTrue(turns[1].hasReply)
        assertTrue(turns[1].assistantSummary.contains("已执行 2 步"))
    }

    @Test
    fun stickyHeaderShowsPreviousReplyWhenLatestTurnAwaitingReply() {
        val messages = listOf(
            ChatMessageDto(id = "u1", role = "user", text = "第一轮问题"),
            ChatMessageDto(id = "a1", role = "assistant", text = "第一轮回复结论在这里"),
            ChatMessageDto(id = "u2", role = "user", text = "第二轮刚发出去还没回"),
        )

        val turns = ConversationNavigator.buildTurns(messages)
        assertEquals(2, turns.size)

        val stateAtBottom = ConversationNavigator.resolveStickyState(
            turns = turns,
            firstVisibleItemIndex = 2,
            isNearBottom = true,
        )
        assertNotNull(stateAtBottom)
        assertTrue(stateAtBottom!!.isShowingPreviousReply)
        assertEquals(1, stateAtBottom.displayedTurn.turnNumber)
        assertEquals("第一轮回复结论在这里", stateAtBottom.displayedTurn.assistantSummary)
        assertTrue(stateAtBottom.canJumpPrev)
        assertEquals(0, stateAtBottom.prevJumpIndex)
    }

    @Test
    fun stickyHeaderTracksScrolledTurnAndJumpTargets() {
        val messages = listOf(
            ChatMessageDto(id = "u1", role = "user", text = "Q1"),
            ChatMessageDto(id = "a1", role = "assistant", text = "A1"),
            ChatMessageDto(id = "u2", role = "user", text = "Q2"),
            ChatMessageDto(id = "a2", role = "assistant", text = "A2"),
            ChatMessageDto(id = "u3", role = "user", text = "Q3"),
            ChatMessageDto(id = "a3", role = "assistant", text = "A3"),
        )
        val turns = ConversationNavigator.buildTurns(messages)

        // Viewing middle turn (#2, assistant item at index 3)
        val mid = ConversationNavigator.resolveStickyState(
            turns = turns,
            firstVisibleItemIndex = 3,
            isNearBottom = false,
        )!!
        assertFalse(mid.isShowingPreviousReply)
        assertEquals(2, mid.displayedTurn.turnNumber)
        assertEquals(1, mid.activeTurnIndex)
        assertTrue(mid.canJumpPrev)
        assertTrue(mid.canJumpNext)
        assertEquals(0, mid.prevJumpIndex)
        assertEquals(4, mid.nextJumpIndex)

        // Viewing first turn
        val top = ConversationNavigator.resolveStickyState(
            turns = turns,
            firstVisibleItemIndex = 0,
            isNearBottom = false,
        )!!
        assertFalse(top.canJumpPrev)
        assertNull(top.prevJumpIndex)
        assertEquals(2, top.nextJumpIndex)
    }
}
