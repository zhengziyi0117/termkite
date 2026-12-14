package io.github.zhengziyi0117.termkite.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UserMessageAttachmentParserTest {
    @Test
    fun parsesImagesFilesAndCleanTextSeparately() {
        val raw = """
            请帮我分析这张截图和日志
            [图片] /tmp/termkite-uploads/img_1797243465721_7895.jpg
            [附件] /tmp/termkite-uploads/att_1797243466000_crash.log
        """.trimIndent()

        val parsed = UserMessageAttachmentParser.parse(raw)
        assertEquals("请帮我分析这张截图和日志", parsed.cleanText)
        assertEquals(listOf("/tmp/termkite-uploads/img_1797243465721_7895.jpg"), parsed.imagePaths)
        assertEquals(listOf("/tmp/termkite-uploads/att_1797243466000_crash.log"), parsed.filePaths)
    }

    @Test
    fun stripsUploadTimestampPrefixForDisplayName() {
        assertEquals(
            "7895.jpg",
            UserMessageAttachmentParser.displayFileName("/tmp/termkite-uploads/img_1797243465721_7895.jpg"),
        )
        assertEquals(
            "notes_v2.md",
            UserMessageAttachmentParser.displayFileName("/tmp/termkite-uploads/att_1797243466000_notes_v2.md"),
        )
        assertEquals(
            "MainShell.kt",
            UserMessageAttachmentParser.displayFileName("/home/user/src/MainShell.kt"),
        )
    }

    @Test
    fun detectsImageExtensionsCaseInsensitively() {
        assertTrue(UserMessageAttachmentParser.isImagePath("/tmp/a/photo.PNG"))
        assertTrue(UserMessageAttachmentParser.isImagePath("/tmp/a/shot.webp"))
        assertFalse(UserMessageAttachmentParser.isImagePath("/tmp/a/report.pdf"))
        assertFalse(UserMessageAttachmentParser.isImagePath("/tmp/a/README"))
    }
}
