package io.github.zhengziyi0117.termkite.ui.components

import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ToolDetailParserTest {

    @Test
    fun parsesRunCommandAndExitCodeOutput() {
        val tool = ChatToolCallDto(
            name = "run_command",
            summary = "Run cargo tests",
            inputDetail = "CommandLine: cargo test --locked --manifest-path core/Cargo.toml\ntoolSummary: Run cargo tests",
            outputDetail = "Created At: 2026-12-14\nCompleted At: 2026-12-14\nCommand exited with code 0.\n\nCommand output:\ntest result: ok. 24 passed",
            status = "done",
        )
        val pres = classifyToolPresentation(tool)
        assertEquals(ToolCategory.COMMAND, pres.category)
        assertEquals("cargo test --locked --manifest-path core/Cargo.toml", pres.commandCode)
        val out = pres.output as ToolOutputPresentation.Terminal
        assertEquals(0, out.exitCode)
        assertEquals("test result: ok. 24 passed", out.text)
    }

    @Test
    fun parsesEditFileIntoLineLevelUnifiedDiff() {
        val tool = ChatToolCallDto(
            name = "edit_file",
            summary = "/work/core/src/ssh.rs",
            inputDetail = """
Path: /work/core/src/ssh.rs
Target:
fn check() -> bool {
    true
}
Replacement:
fn check() -> bool {
    verify_host_key()
}
            """.trimIndent(),
            outputDetail = "Made 1 replacement in /work/core/src/ssh.rs",
            status = "done",
        )
        val pres = classifyToolPresentation(tool)
        assertEquals(ToolCategory.EDIT, pres.category)
        assertEquals("/work/core/src/ssh.rs", pres.filePath)
        assertEquals("rs", pres.fileLanguage)
        assertNotNull(pres.diffText)
        val diffLines = pres.diffText!!.lines()
        assertTrue(diffLines.contains(" fn check() -> bool {"))
        assertTrue(diffLines.contains("-    true"))
        assertTrue(diffLines.contains("+    verify_host_key()"))
        assertTrue(diffLines.contains(" }"))
    }

    @Test
    fun parsesReadFileStrippingHeadersAndLineNumbersWithAuthenticStartLine() {
        val tool = ChatToolCallDto(
            name = "read_file",
            summary = "/work/app/Main.kt",
            inputDetail = "Path: /work/app/Main.kt\nStartLine: 120\nEndLine: 122",
            outputDetail = """
Created At: 2026-12-14T14:00:00+08:00
Completed At: 2026-12-14T14:00:01+08:00
Showing lines 120-122 of 400
120: fun greet(name: String) {
121:     println("Hello, ${'$'}name")
122: }
            """.trimIndent(),
            status = "done",
        )
        val pres = classifyToolPresentation(tool)
        assertEquals(ToolCategory.READ, pres.category)
        assertEquals("kt", pres.fileLanguage)
        assertEquals(120, pres.lineRangeStart)
        assertEquals(122, pres.lineRangeEnd)
        val out = pres.output as ToolOutputPresentation.HighlightedCode
        assertEquals(120, out.startLine)
        assertEquals("kt", out.language)
        assertEquals("fun greet(name: String) {\n    println(\"Hello, \$name\")\n}", out.code)
    }

    @Test
    fun parsesWriteFileWithInferredLanguage() {
        val tool = ChatToolCallDto(
            name = "write_file",
            summary = "/work/core/src/lib.rs",
            inputDetail = "Path: /work/core/src/lib.rs\nContent:\npub fn add(a: i32, b: i32) -> i32 {\n    a + b\n}",
            outputDetail = "Created file.",
            status = "done",
        )
        val pres = classifyToolPresentation(tool)
        assertEquals(ToolCategory.WRITE, pres.category)
        assertEquals("rs", pres.fileLanguage)
        assertEquals("pub fn add(a: i32, b: i32) -> i32 {\n    a + b\n}", pres.writtenCode)
    }
}
