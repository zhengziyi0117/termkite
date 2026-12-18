package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.AiChatSnapshotDto
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ChatRetentionTest {
    @Test fun absentMarkersDoNotSuggestAnythingIsMissing() {
        val snap = Json.decodeFromString<AiChatSnapshotDto>("""{"messages":[{"text":"开🪁"}]}""")
        assertEquals("0", snap.omittedMessages.toString())
        assertFalse(snap.messages.single().hasTruncatedContent)
        assertEquals("开🪁", snap.messages.single().text)
    }

    @Test fun reportedFieldsAreIndependentOfLengthRoleAndHistoryCount() {
        val snap = Json.decodeFromString<AiChatSnapshotDto>("""{"omitted_messages":18446744073709551615,"messages":[
            {"id":"u9","role":"user","text":"开🪁","text_truncated":true},
            {"id":"a10","thinking":"设想🌍","thinking_truncated":true},
            {"id":"a11","tools_truncated":true},{"id":"a12","text":"intact"}]}""")
        assertEquals(ULong.MAX_VALUE.toString(), snap.omittedMessages.toString())
        assertEquals(listOf("u9", "a10", "a11", "a12"), snap.messages.map { it.id })
        assertEquals(listOf(true, true, true, false), snap.messages.map { it.hasTruncatedContent })
        assertTrue(snap.messages[0].textTruncated)
        assertFalse(snap.messages[0].thinkingTruncated)
        assertTrue(snap.messages[1].thinkingTruncated)
        assertTrue(snap.messages[2].toolsTruncated)
        assertEquals("开🪁", snap.messages[0].text)
        assertEquals("设想🌍", snap.messages[1].thinking)
    }
}
