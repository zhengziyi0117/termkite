package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.nativecore.SftpEntryDto

internal data class BatchOwner(val hostId: String, val sessionId: Long)

internal enum class BatchAction {
    DOWNLOAD,
    DELETE,
}

internal class BatchPlan
private constructor(
    val owner: BatchOwner,
    val folder: String,
    val action: BatchAction,
    val files: List<SftpEntryDto>,
    val totalBytes: Long,
) {
    companion object {
        const val MAX_ITEMS = 100

        private fun unsafeDisplay(s: String) =
            s.any {
                it.isISOControl() ||
                    it in '\u202a'..'\u202e' ||
                    it in '\u2066'..'\u2069' ||
                    it == '\u200e' ||
                    it == '\u200f'
            }

        fun create(
            owner: BatchOwner,
            folder: String,
            action: BatchAction,
            files: List<SftpEntryDto>,
        ): BatchPlan? {
            if (
                files.size !in 1..MAX_ITEMS ||
                    files.distinctBy { it.path }.size != files.size ||
                    !folder.startsWith("/") ||
                    unsafeDisplay(folder)
            )
                return null
            if (
                folder != "/" &&
                    folder.drop(1).split('/').any { it.isEmpty() || it == "." || it == ".." }
            )
                return null
            var total = 0L
            for (e in files) {
                if (
                    e.size < 0 ||
                        e.name.isBlank() ||
                        e.name in setOf(".", "..") ||
                        '/' in e.name ||
                        '\\' in e.name ||
                        unsafeDisplay(e.name) ||
                        e.path != folder.trimEnd('/') + "/" + e.name
                )
                    return null
                if (action == BatchAction.DOWNLOAD) {
                    // Folder downloads would need recursion, and a link could escape the reviewed
                    // directory.
                    if (e.isDir || e.isSymlink || Long.MAX_VALUE - total < e.size) return null
                    total += e.size
                }
            }
            return BatchPlan(owner, folder, action, files.toList(), total)
        }
    }
}

internal data class BatchProgress(
    val plan: BatchPlan,
    val done: List<String> = emptyList(),
    val failed: Map<String, String> = emptyMap(),
    val bytes: Long = 0,
    val current: String? = null,
    val running: Boolean = true,
    val cancelled: Boolean = false,
) {
    val skipped: Int
        get() = plan.files.size - done.size - failed.size
}
