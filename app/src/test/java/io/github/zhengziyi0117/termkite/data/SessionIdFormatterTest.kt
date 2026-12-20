package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionIdFormatterTest {
    @Test
    fun formatsEmptyShortAndLongSessionIds() {
        assertEquals("", SessionIdFormatter.shorten(""))
        assertEquals("", SessionIdFormatter.shorten("   "))
        assertEquals("short-id", SessionIdFormatter.shorten("  short-id  "))
        assertEquals("12345678901234", SessionIdFormatter.shorten("12345678901234"))
        assertEquals(
            "aaaa0000…eeee",
            SessionIdFormatter.shorten("aaaa0000-bbbb-4ccc-9ddd-eeeeeeeeeeee"),
        )
        assertEquals(
            "sess-qa-…-123",
            SessionIdFormatter.shorten("  sess-qa-act-123  "),
        )
    }
}
