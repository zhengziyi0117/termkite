package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalPathExtractorTest {

    @Test
    fun classifiesUrlsAndRemoteFileLinksWithLines() {
        val url = TerminalPathExtractor.classifyTarget("https://github.com/connectbot/termlib.")
        assertNotNull(url)
        assertEquals(TerminalTargetKind.URL, url!!.kind)
        assertEquals("https://github.com/connectbot/termlib", url.rawTarget)

        val absFile = TerminalPathExtractor.classifyTarget("/home/dev/project/core/src/ssh.rs:342")
        assertNotNull(absFile)
        assertEquals(TerminalTargetKind.FILE, absFile!!.kind)
        assertEquals("/home/dev/project/core/src/ssh.rs", absFile.fileLink?.path)
        assertEquals(342, absFile.fileLink?.startLine)

        val relFile = TerminalPathExtractor.classifyTarget("./app/build.gradle.kts:18:5")
        assertNotNull(relFile)
        assertEquals(TerminalTargetKind.FILE, relFile!!.kind)
        assertEquals("./app/build.gradle.kts", relFile.fileLink?.path)
        assertEquals(18, relFile.fileLink?.startLine)

        assertNull(TerminalPathExtractor.classifyTarget("just normal words"))
    }

    @Test
    fun extractsDeduplicatedUrlsAndFilesFromTerminalOutput() {
        val output = """
            Compiling termkite-core v3.0.0 (/srv/termkite/core)
            error[E0308]: mismatched types
             --> core/src/lib.rs:128:12
            Docs at https://docs.rs/vt100/0.15.2/vt100/ (see also https://docs.rs/vt100/0.15.2/vt100/)
            Saved output to /tmp/report.log.
        """.trimIndent()

        val targets = TerminalPathExtractor.extractTargets(output)
        assertTrue(targets.any { it.kind == TerminalTargetKind.URL && it.rawTarget == "https://docs.rs/vt100/0.15.2/vt100/" })
        assertEquals(1, targets.count { it.kind == TerminalTargetKind.URL })
        assertTrue(targets.any { it.kind == TerminalTargetKind.FILE && it.fileLink?.path == "core/src/lib.rs" && it.fileLink.startLine == 128 })
        assertTrue(targets.any { it.kind == TerminalTargetKind.FILE && it.fileLink?.path == "/tmp/report.log" })
    }

    @Test
    fun mapsCursorStylesToDecscusrSequences() {
        assertEquals("\u001b[6 q", String(cursorStyleEscapeSequence(CursorStyle.BAR), Charsets.US_ASCII))
        assertEquals("\u001b[2 q", String(cursorStyleEscapeSequence(CursorStyle.BLOCK), Charsets.US_ASCII))
        assertEquals("\u001b[4 q", String(cursorStyleEscapeSequence(CursorStyle.UNDERLINE), Charsets.US_ASCII))
    }
}
