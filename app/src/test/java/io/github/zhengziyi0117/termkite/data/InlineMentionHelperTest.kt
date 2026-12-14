package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class InlineMentionHelperTest {
    @Test
    fun detectsRootAndSubdirAtMentionsAndIgnoresEmails() {
        val root = InlineMentionHelper.findActiveMention("帮我看看 @Main")
        assertNotNull(root)
        assertEquals(5, root!!.startIndex)
        assertEquals("", root.subDirRel)
        assertEquals("Main", root.nameFilter)

        val nested = InlineMentionHelper.findActiveMention("@app/src/Herdr")
        assertNotNull(nested)
        assertEquals(0, nested!!.startIndex)
        assertEquals("app/src", nested.subDirRel)
        assertEquals("Herdr", nested.nameFilter)

        // Email address without whitespace before '@' must not trigger file mention
        assertNull(InlineMentionHelper.findActiveMention("contact user@example.com"))
        // Trailing space closes mention
        assertNull(InlineMentionHelper.findActiveMention("看看 @MainShell.kt 吧"))
    }

    @Test
    fun appliesFileAndDirectoryCompletionsCleanly() {
        val m1 = InlineMentionHelper.findActiveMention("检查 @app/Her")!!
        val appliedFile = InlineMentionHelper.applySelection("检查 @app/Her", m1, "HerdrScreen.kt", isDir = false)
        assertEquals("检查 @app/HerdrScreen.kt ", appliedFile)

        val m2 = InlineMentionHelper.findActiveMention("@app")!!
        val appliedDir = InlineMentionHelper.applySelection("@app", m2, "app", isDir = true)
        assertEquals("@app/", appliedDir)
    }
}
