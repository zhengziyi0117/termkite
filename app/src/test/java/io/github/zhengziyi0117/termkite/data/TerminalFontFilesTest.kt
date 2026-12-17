package io.github.zhengziyi0117.termkite.data

import java.io.File
import java.io.IOException
import java.io.InputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TerminalFontFilesTest {
    @get:Rule val temp = TemporaryFolder()
    private fun ttf(n: Int = 128, marker: Byte = 1): ByteArray =
        ByteArray(n) { marker }.also { it[0] = 0; it[1] = 1; it[2] = 0; it[3] = 0 }
    private fun put(dir: File, bytes: ByteArray) =
        TerminalFontFiles.install(dir, bytes.inputStream()) { true }

    @Test fun invalidReplacementLeavesSelectedFontAndNoStagedBytes() {
        val dir = temp.newFolder()
        val good = put(dir, ttf())
        assertThrows(InvalidFont::class.java) {
            TerminalFontFiles.install(dir, ttf(marker = 2).inputStream()) { false }
        }
        assertThrows(InvalidFont::class.java) { put(dir, ByteArray(128)) }
        assertThrows(InvalidFont::class.java) { put(dir, ByteArray(0)) }
        assertEquals(setOf(good.name), dir.list()!!.toSet())
        assertArrayEquals(ttf(), good.readBytes())
    }

    @Test fun oversizeOrInterruptedCopyDoesNotTouchPreviousFont() {
        val dir = temp.newFolder()
        val good = put(dir, ttf())
        val max = 128L
        assertEquals(good, TerminalFontFiles.install(dir, ttf().inputStream(), max) { true })
        assertThrows(FontTooLarge::class.java) {
            TerminalFontFiles.install(dir, ttf(129).inputStream(), max) { error("Oversized font reached validator") }
        }
        val interrupted = object : InputStream() {
            override fun read(): Int = throw IOException("Simulated provider error")
        }
        assertThrows(IOException::class.java) {
            TerminalFontFiles.install(dir, interrupted) { true }
        }
        assertEquals(setOf(good.name), dir.list()!!.toSet())
        assertArrayEquals(ttf(), good.readBytes())
    }

    @Test fun newBytesChangePathAndCleanupPreservesSelectionsAndUnownedFiles() {
        val dir = temp.newFolder()
        val original = put(dir, ttf())
        val old = put(dir, ttf(marker = 2))
        val new = put(dir, ttf(marker = 3))
        assertNotEquals(old, new)
        assertEquals(new, put(dir, ttf(marker = 3)))
        val legacy = File(dir, "user_terminal.ttf").apply { writeBytes(ttf()) }
        val unknown = File(dir, "other.ttf").apply { writeBytes(ttf()) }
        TerminalFontFiles.prune(dir, setOf(original.absolutePath, new.absolutePath))
        assertFalse(old.exists())
        assertTrue(original.exists())
        assertTrue(legacy.exists())
        assertTrue(unknown.exists())
        assertArrayEquals(ttf(marker = 3), new.readBytes())
    }

    @Test fun acceptsOtfAndSanitizesDocumentDisplayNames() {
        val dir = temp.newFolder()
        val bytes = ttf().also { "OTTO".toByteArray().copyInto(it) }
        assertEquals("otf", put(dir, bytes).extension)
        assertEquals("My font.otf", TerminalFontFiles.displayName("../odd/\\My\u0000 font.otf", "custom"))
        assertEquals("custom", TerminalFontFiles.displayName(" \u202e ", "custom"))
        assertEquals(100, TerminalFontFiles.displayName("a".repeat(120), "custom").length)
    }
}
