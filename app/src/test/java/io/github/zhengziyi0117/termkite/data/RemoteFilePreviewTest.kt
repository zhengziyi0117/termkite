package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import io.github.zhengziyi0117.termkite.nativecore.SftpPreviewFileDto
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteFilePreviewTest {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Test
    fun classifiesPreviewRoutesByExtension() {
        assertEquals(RemotePreviewRoute.PDF, classifyPreviewRouteByName("/tmp/report.PDF"))
        assertEquals(RemotePreviewRoute.IMAGE, classifyPreviewRouteByName("photo.webp"))
        assertEquals(RemotePreviewRoute.IMAGE, classifyPreviewRouteByName("/a/b/pic.heic"))
        assertEquals(RemotePreviewRoute.IMAGE, classifyPreviewRouteByName("frame.avif"))
        assertEquals(RemotePreviewRoute.SVG, classifyPreviewRouteByName("diagram.svg"))
        assertEquals(RemotePreviewRoute.MARKDOWN, classifyPreviewRouteByName("README.md"))
        assertEquals(RemotePreviewRoute.MARKDOWN, classifyPreviewRouteByName("guide.mdx"))
        assertEquals(RemotePreviewRoute.TEXT, classifyPreviewRouteByName(".env"))
        assertEquals(RemotePreviewRoute.TEXT, classifyPreviewRouteByName("/tmp/no_extension"))
        assertEquals(RemotePreviewRoute.TEXT, classifyPreviewRouteByName("main.rs"))
    }

    @Test
    fun sanitizesUntrustedRemotePreviewFileNames() {
        assertEquals("report.pdf", sanitizePreviewFileName("/var/data/report.pdf"))
        assertEquals("passwd", sanitizePreviewFileName("../../etc/passwd"))
        assertEquals("file.pdf", sanitizePreviewFileName("..\\..\\dir\\file.pdf"))
        assertEquals("preview.bin", sanitizePreviewFileName("..."))
        assertEquals("preview.bin", sanitizePreviewFileName("   "))
        assertEquals("a_b_c.txt", sanitizePreviewFileName("a:b?c.txt"))

        val longName = "a".repeat(140) + ".pdf"
        val sanitized = sanitizePreviewFileName(longName)
        assertTrue(sanitized.length <= 96)
        assertTrue(sanitized.endsWith(".pdf"))
    }

    @Test
    fun decodesRustPreviewDtosWithMissingAndUnknownFields() {
        val legacyContent = json.decodeFromString<SftpFileContentDto>(
            """{"path":"/tmp/a.txt","content":"hi","size":2}""",
        )
        assertEquals("", legacyContent.detectedKind)
        assertEquals("", legacyContent.mimeType)
        assertFalse(legacyContent.isBinary)

        val sniffedContent = json.decodeFromString<SftpFileContentDto>(
            """
            {
              "path": "/tmp/invoice",
              "content": "",
              "size": 4096,
              "is_binary": true,
              "detected_kind": "pdf",
              "mime_type": "application/pdf",
              "future_field": 123
            }
            """.trimIndent(),
        )
        assertTrue(sniffedContent.isBinary)
        assertEquals("pdf", sniffedContent.detectedKind)
        assertEquals("application/pdf", sniffedContent.mimeType)

        val preview = json.decodeFromString<SftpPreviewFileDto>(
            """
            {
              "path": "/tmp/report.pdf",
              "local_path": "/cache/preview/inline/abc/report.pdf",
              "size": 102400,
              "modified_sec": 1700000000,
              "kind": "pdf",
              "mime_type": "application/pdf"
            }
            """.trimIndent(),
        )
        assertEquals("pdf", preview.kind)
        assertEquals("application/pdf", preview.mimeType)
        assertEquals(102400L, preview.size)
    }
}
