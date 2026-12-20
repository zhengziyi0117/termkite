package io.github.zhengziyi0117.termkite.data

object SessionIdFormatter {
    fun shorten(raw: String): String {
        val clean = raw.trim()
        if (clean.isEmpty()) return ""
        if (clean.length <= 14) return clean
        return "${clean.take(8)}…${clean.takeLast(4)}"
    }
}
