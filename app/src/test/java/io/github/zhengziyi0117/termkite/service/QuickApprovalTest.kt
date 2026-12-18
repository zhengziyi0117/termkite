package io.github.zhengziyi0117.termkite.service

import io.github.zhengziyi0117.termkite.nativecore.*
import org.junit.Assert.*
import org.junit.Test

class QuickApprovalTest {
    private val scope = ApprovalOrigin("host1", 51L, "s1", "codex")
    private val p =
        PendingApprovalDto(
            requestId = "r",
            targetId = "s1",
            sessionId = "native",
            harness = "codex",
            toolName = "Bash",
            inputDetail = """{"command":"pwd","itemId":"tool-1"}""",
            expiresAtMs = 300L,
        )

    private fun snapshot(a: PendingApprovalDto = p) =
        AiChatSnapshotDto(
            targetId = "s1",
            status = "waiting",
            agentKind = "codex",
            context = ChatContextInfoDto(sessionId = "native"),
            pendingApproval = a,
        )

    private fun review(a: PendingApprovalDto = p) = Review.from(scope, snapshot(a), 100L)!!

    @Test
    fun bindsAppSessionNativeRequestAndDeadline() {
        val snap = snapshot()
        for (bad in
            listOf(
                scope.copy(target = "different"),
                scope.copy(host = ""),
                scope.copy(ssh = -1),
                scope.copy(harness = "other"),
            )) assertNull(Review.from(bad, snap, 100))
        assertNull(Review.from(scope, snap.copy(pendingApproval = p.copy(targetId = "other")), 100))
        assertNull(Review.from(scope, snap.copy(pendingApproval = p.copy(sessionId = "")), 100))
        assertNull(Review.from(scope, snap.copy(pendingQuestion = PendingQuestionDto()), 100))
        assertNull(Review.from(scope, snap, 300))
    }

    @Test
    fun denialNeedsMatchingNativeSessionHarnessAndWaitingSnapshot() {
        val snap = snapshot()
        for (other in
            listOf(
                snap.copy(context = ChatContextInfoDto()),
                snap.copy(context = ChatContextInfoDto(sessionId = "other")),
                snap.copy(agentKind = "other"),
                snap.copy(status = "idle"),
                snap.copy(pendingApproval = p.copy(harness = "")),
            )) {
            assertNull(Review.from(scope, other, 100))
        }
    }

    @Test
    fun noNotificationCanGrantAnyCommand() {
        for (detail in
            listOf("""{"command":"pwd"}""", """{"command":"git status --short"}""", "{}")) {
            val vault = ApprovalTickets()
            val t = vault.offer(review(p.copy(inputDetail = detail)), 100)!!
            assertNull(vault.claim(t.token, "allow", true, 100))
            assertNull(vault.claim(t.token, "acceptForSession", true, 100))
            assertNotNull(vault.claim(t.token, "deny", true, 100))
        }
    }

    @Test
    fun interleavingDoesNotReviveConsumedRequestOrReuseDisplayChanges() {
        val vault = ApprovalTickets()
        for (id in listOf("r", "r2")) {
            val t = vault.offer(review(p.copy(requestId = id)), 100)!!
            assertNotNull(vault.claim(t.token, "deny", true, 101))
        }
        assertNull(vault.offer(review(p.copy(summary = "different display, same identity")), 102))
    }

    @Test
    fun onlyCurrentUnlockedTicketCanBeClaimedOnce() {
        val vault = ApprovalTickets()
        val ticket = vault.offer(review(), 100)!!
        assertNull(vault.claim(ticket.token, "allow", false, 100))
        val next = vault.offer(review(p.copy(requestId = "r2", toolName = "Write")), 100)!!
        assertNull(vault.claim(ticket.token, "allow", true, 100))
        assertNull(vault.claim(next.token, "allow", true, 100))
        assertNotNull(vault.claim(next.token, "deny", true, 100))
        assertNull(vault.claim(next.token, "deny", true, 101))
        assertNull(vault.offer(next.review, 100))
        val t = vault.offer(review(p.copy(requestId = "r3")), 100)!!
        assertNull(vault.claim(t.token, "allow", true, 301))
        vault.clear()
        assertNull(vault.claim(t.token, "deny", true, 200))
    }
}
