package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.SftpFileContentDto
import io.github.zhengziyi0117.termkite.nativecore.SftpWriteResultDto
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteFileEditorControllerTest {

    @Test
    fun failedSavePreservesEditorAndDraftAndRetrySendsExactSameDraft() = runTest {
        val writtenPayloads = mutableListOf<Triple<String, Long, Long>>()
        var attempt = 0
        val controller = RemoteFileEditorController(
            readFile = {
                Result.success(
                    SftpFileContentDto(
                        path = "/work/app.kt",
                        content = "val v = 1",
                        size = 9L,
                        modifiedSec = 1000L,
                    ),
                )
            },
            writeFile = { body, mtime, size ->
                attempt += 1
                writtenPayloads += Triple(body, mtime, size)
                if (attempt == 1) {
                    Result.failure(IllegalStateException("network dropped mid-transfer"))
                } else {
                    Result.success(SftpWriteResultDto(path = "/work/app.kt", size = body.length.toLong(), modifiedSec = 1050L))
                }
            },
        )

        controller.load()
        assertTrue(controller.enterEditMode())

        // Attempt 1 fails: must keep editMode=true, keep readError=null, keep draft intact
        val firstOk = controller.save("val v = 2")
        assertFalse(firstOk)
        assertTrue(controller.state.value.editMode)
        assertNull(controller.state.value.readError)
        assertNotNull(controller.state.value.saveError)
        assertEquals("val v = 2", controller.state.value.draftText)

        // Attempt 2 retries with the exact same draft and succeeds
        val secondOk = controller.save("val v = 2")
        assertTrue(secondOk)
        assertFalse(controller.state.value.editMode)
        assertNull(controller.state.value.saveError)
        assertEquals("val v = 2", controller.state.value.content?.content)
        assertEquals(1050L, controller.state.value.content?.modifiedSec)
        assertEquals(2, writtenPayloads.size)
        assertEquals("val v = 2", writtenPayloads[0].first)
        assertEquals("val v = 2", writtenPayloads[1].first)
        assertEquals(1000L, writtenPayloads[1].second)
    }

    @Test
    fun detachedEditorCannotTruncateRemoteFileButIntentionalClearSucceeds() = runTest {
        val writes = mutableListOf<String>()
        val controller = RemoteFileEditorController(
            readFile = {
                Result.success(
                    SftpFileContentDto(
                        path = "/work/notes.txt",
                        content = "important",
                        size = 9L,
                        modifiedSec = 200L,
                    ),
                )
            },
            writeFile = { body, _, _ ->
                writes += body
                Result.success(SftpWriteResultDto(path = "/work/notes.txt", size = body.length.toLong(), modifiedSec = 201L))
            },
        )

        controller.load()
        assertTrue(controller.enterEditMode())

        // Detached editor passes null -> MUST reject without calling writeFile
        assertFalse(controller.save(null))
        assertTrue(writes.isEmpty())
        assertNotNull(controller.state.value.saveError)
        assertTrue(controller.state.value.editMode)

        // Intentional clear by user passes "" from attached editor -> allowed
        assertTrue(controller.save(""))
        assertEquals(listOf(""), writes)
        assertEquals("", controller.state.value.content?.content)
    }

    @Test
    fun lossyUtf8AndSymlinkFilesAreLockedReadOnly() = runTest {
        val lossyController = RemoteFileEditorController(
            readFile = {
                Result.success(
                    SftpFileContentDto(
                        path = "/work/gbk.txt",
                        content = "???abc",
                        size = 6L,
                        isLossyUtf8 = true,
                    ),
                )
            },
            writeFile = { _, _, _ -> error("must not write") },
        )
        lossyController.load()
        assertFalse(lossyController.state.value.canEdit)
        assertFalse(lossyController.enterEditMode())

        val symlinkController = RemoteFileEditorController(
            readFile = {
                Result.success(
                    SftpFileContentDto(
                        path = "/work/link.conf",
                        content = "a=1",
                        size = 3L,
                        isSymlink = true,
                    ),
                )
            },
            writeFile = { _, _, _ -> error("must not write") },
        )
        symlinkController.load()
        assertFalse(symlinkController.state.value.canEdit)
        assertFalse(symlinkController.enterEditMode())
    }
}
