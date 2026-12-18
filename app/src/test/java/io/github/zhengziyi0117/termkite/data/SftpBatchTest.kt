package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto
import org.junit.Assert.*
import org.junit.Test

class SftpBatchTest {
    private val owner = BatchOwner("a", 7)

    private fun item(name: String = "a", size: Long = 3) =
        SftpEntryDto(name = name, path = "/project/$name", size = size)

    @Test
    fun frozenExactPathsAndOwner() {
        val before = mutableListOf(item("a"), item("b", 5))
        val plan = BatchPlan.create(owner, "/project", BatchAction.DOWNLOAD, before)!!
        before.clear()
        assertEquals(listOf("/project/a", "/project/b"), plan.files.map { it.path })
        assertEquals(8L, plan.totalBytes)
        assertNotEquals(BatchOwner("a", 8), plan.owner)
        assertNotEquals(BatchOwner("b", 7), plan.owner)
    }

    @Test
    fun invalidOrMisleadingPathsAreNotOffered() {
        for (f in
            listOf(
                item(".."),
                item("sub/path"),
                item("x\ny"),
                item("x\u202ey"),
                item().copy(path = "/other/a"),
            )) assertNull(BatchPlan.create(owner, "/project", BatchAction.DELETE, listOf(f)))
        assertNull(BatchPlan.create(owner, "/project", BatchAction.DELETE, listOf(item(), item())))
    }

    @Test
    fun rejectsAmbiguousParentButAllowsAnEmojiFilename() {
        for (folder in listOf("/project/../elsewhere", "/project//sub", "/project/\u2066other")) {
            assertNull(
                BatchPlan.create(
                    owner,
                    folder,
                    BatchAction.DELETE,
                    listOf(item().copy(path = "$folder/a")),
                )
            )
        }
        assertNotNull(
            BatchPlan.create(owner, "/project", BatchAction.DOWNLOAD, listOf(item("报告👩‍💻")))
        )
    }

    @Test
    fun downloadRefusesRecursionAndArithmeticOverflow() {
        for (f in listOf(item().copy(isDir = true), item().copy(isSymlink = true))) {
            assertNull(BatchPlan.create(owner, "/project", BatchAction.DOWNLOAD, listOf(f)))
            assertNotNull(BatchPlan.create(owner, "/project", BatchAction.DELETE, listOf(f)))
        }
        assertNull(
            BatchPlan.create(
                owner,
                "/project",
                BatchAction.DOWNLOAD,
                listOf(item("big", Long.MAX_VALUE), item("second", 1)),
            )
        )
    }

    @Test
    fun boundedBatchAndPartialStatus() {
        assertNull(
            BatchPlan.create(
                owner,
                "/project",
                BatchAction.DOWNLOAD,
                (0..BatchPlan.MAX_ITEMS).map { item("$it") },
            )
        )
        val plan =
            BatchPlan.create(
                owner,
                "/project",
                BatchAction.DOWNLOAD,
                listOf(item("a"), item("b"), item("c")),
            )!!
        val p =
            BatchProgress(
                plan,
                done = listOf("/project/a"),
                failed = mapOf("/project/b" to "changed"),
                bytes = 3,
                cancelled = true,
                running = false,
            )
        assertEquals(1, p.skipped)
        assertEquals(3L, p.bytes)
    }
}
