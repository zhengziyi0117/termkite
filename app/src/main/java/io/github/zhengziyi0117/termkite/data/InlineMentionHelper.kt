package io.github.zhengziyi0117.termkite.data

data class ActiveAtMention(
    val startIndex: Int,
    val rawQuery: String,
    val subDirRel: String,
    val nameFilter: String,
)

/**
 * Pure helper for inline `@file` / `@dir/` mention detection and completion inside the chat composer.
 */
object InlineMentionHelper {
    private val TRAILING_MENTION_RE = Regex("""(?:^|\s)@([^\s@]*)$""")

    fun findActiveMention(text: String): ActiveAtMention? {
        if (text.isEmpty()) return null
        val match = TRAILING_MENTION_RE.find(text) ?: return null
        val full = match.value
        val atOffsetInMatch = full.indexOf('@')
        if (atOffsetInMatch < 0) return null
        val startIndex = match.range.first + atOffsetInMatch
        val rawQuery = match.groupValues[1]
        val slashIdx = rawQuery.lastIndexOf('/')
        val subDirRel = if (slashIdx >= 0) rawQuery.substring(0, slashIdx).trim('/') else ""
        val nameFilter = if (slashIdx >= 0) rawQuery.substring(slashIdx + 1) else rawQuery
        return ActiveAtMention(
            startIndex = startIndex,
            rawQuery = rawQuery,
            subDirRel = subDirRel,
            nameFilter = nameFilter,
        )
    }

    fun resolveRemoteDir(baseCwd: String, subDirRel: String): String {
        val cleanBase = baseCwd.trim().trimEnd('/').ifEmpty { "~" }
        val cleanSub = subDirRel.trim().trim('/')
        return if (cleanSub.isEmpty()) cleanBase else "$cleanBase/$cleanSub"
    }

    fun applySelection(
        currentText: String,
        mention: ActiveAtMention,
        entryName: String,
        isDir: Boolean,
    ): String {
        val prefix = currentText.substring(0, mention.startIndex.coerceIn(0, currentText.length))
        val relPath = if (mention.subDirRel.isEmpty()) {
            entryName
        } else {
            "${mention.subDirRel}/$entryName"
        }
        val suffix = if (isDir) "/" else " "
        return "$prefix@$relPath$suffix"
    }
}
