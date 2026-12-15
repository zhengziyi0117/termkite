package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.*
import org.junit.Assert.*
import org.junit.Test

class TerminalMenuTest {
    private val prompt = InteractivePromptDto(
        title = "Select",
        options = listOf(InteractiveOptionDto(0, "A", true), InteractiveOptionDto(1, "B")),
    )
    private val snap = HerdrChatSnapshotDto(
        targetId = "p1", agentKind = "Codex", rawTail = "Select\n❯ A\n  B",
        interactivePrompt = prompt, context = ChatContextInfoDto(sessionId = "s1"),
    )

    @Test fun onlyCurrentOptionsProduceKeys() {
        assertEquals(listOf("down", "enter"), verifiedMenuKeys(snap, snap, "p1", 1))
        assertEquals(listOf("esc"), verifiedMenuKeys(snap, snap, "p1", null))
        assertNull(verifiedMenuKeys(snap, snap, "p1", -1))
        assertNull(verifiedMenuKeys(snap, snap, "p2", 1))
    }

    @Test fun staleOrReplacedMenuCannotSendEvenEscape() {
        for (fresh in listOf(
            snap.copy(interactivePrompt = null),
            snap.copy(targetId = "p2"),
            snap.copy(context = snap.context.copy(sessionId = "s2")),
            snap.copy(status = "working"),
            snap.copy(interactivePrompt = prompt.copy(selectedIndex = 1)),
            snap.copy(rawTail = "other request"),
            snap.copy(pendingApproval = PendingApprovalDto(requestId = "req")),
        )) {
            assertNull(verifiedMenuKeys(snap, fresh, "p1", 1))
            assertNull(verifiedMenuKeys(snap, fresh, "p1", null))
        }
    }
}
