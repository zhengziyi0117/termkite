package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.HerdrDashboardDto
import io.github.zhengziyi0117.termkite.nativecore.HerdrItemDto
import io.github.zhengziyi0117.termkite.service.LiveIslandState
import io.github.zhengziyi0117.termkite.service.SshForegroundService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveIslandSelectorTest {

    @Test
    fun crossHostWaitingTaskPreservesTrueSourceHostSessionAndItemId() {
        val sessionA = ActiveSession(
            sessionId = 101L,
            hostId = "host-a",
            label = "Host-A",
            address = "root@host-a",
            connected = true,
        )
        val sessionB = ActiveSession(
            sessionId = 202L,
            hostId = "host-b",
            label = "Host-B",
            address = "dev@host-b",
            connected = true,
        )
        val dashA = HerdrDashboardDto(
            running = true,
            items = listOf(
                HerdrItemDto(id = "p1", name = "agy", title = "Task A", isAgent = true, agentKind = "Agy", status = "working"),
            ),
        )
        val dashB = HerdrDashboardDto(
            running = true,
            items = listOf(
                HerdrItemDto(
                    id = "p9",
                    name = "claude",
                    title = "Approve Migration",
                    isAgent = true,
                    agentKind = "Claude",
                    status = "waiting",
                    statusMessage = "Allow rm -rf build?",
                ),
            ),
        )

        // Active session is Host-A, but waiting task is on Host-B
        val selected = LiveIslandSelector.select(
            liveSessions = listOf(sessionA, sessionB),
            activeSessionId = 101L,
            dashboards = mapOf(101L to dashA, 202L to dashB),
            activeChat = null,
        )

        assertNotNull(selected)
        assertEquals("Host-B", selected!!.hostTitle)
        assertEquals("dev@host-b", selected.subtitle)
        assertEquals(202L, selected.sourceSessionId)
        assertEquals("host-b", selected.sourceHostId)
        assertEquals("p9", selected.sourceItemId)
        assertEquals("waiting", selected.agentStatus)
        assertEquals("Claude", selected.agentKind)
    }

    @Test
    fun hyperIslandJsonDoesNotFabricateProgressWhenTaskProgressUnknown() {
        val state = LiveIslandState(
            hostTitle = "Host-A",
            agentKind = "agy",
            agentTitle = "Refactor",
            agentStatus = "working",
            contextPercent = 37,
            taskProgress = -1, // No real task progress reported
        )
        val json = SshForegroundService.buildHyperIslandJson(
            state = state,
            brandDisplayName = "Agy",
            brandShortTag = "Agy",
            pillText = "Agy 运行中",
            contentTitle = "Agy · Refactor",
            contentText = "正在执行 · 上下文 37%",
            statusBadge = "运行中",
            accentHex = "#3186FF",
            stopLabel = "断开连接",
        )
        assertFalse("Must not emit fabricated progressInfo when taskProgress is -1", json.contains("\"progressInfo\""))
        assertFalse("Must not fabricate magic progress 65", json.contains(":65"))
        assertTrue("Context percent should still be clearly shown in subtitle", json.contains("上下文 37%"))
        assertTrue("Focus card must hide redundant smallIcon when picFunction is set", json.contains("\"showSmallIcon\":false"))
    }

    @Test
    fun previewNotificationUsesDistinctIdFromForegroundService() {
        assertNotEquals(
            SshForegroundService.NOTIFICATION_ID,
            SshForegroundService.PREVIEW_NOTIFICATION_ID,
        )
    }
}
