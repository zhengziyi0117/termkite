package io.github.zhengziyi0117.termkite.data

import io.github.zhengziyi0117.termkite.ui.components.ParsedFileLink
import io.github.zhengziyi0117.termkite.ui.components.looksLikeFilePath
import io.github.zhengziyi0117.termkite.ui.components.parseFileLinkTarget

enum class TerminalTargetKind {
    URL,
    FILE,
}

data class TerminalLinkTarget(
    val displayText: String,
    val rawTarget: String,
    val kind: TerminalTargetKind,
    val fileLink: ParsedFileLink? = null,
)

object TerminalPathExtractor {
    private val urlRegex = Regex("""https?://[^\s<>"'`)\]]+""", RegexOption.IGNORE_CASE)
    private val fileTokenRegex = Regex("""(?:file://)?[^\s<>"'`()\[\]{},;]+""")
    private val trailingPunctuation = charArrayOf('.', ',', ';', ':', '!', '?', ')', ']', '"', '\'')

    fun classifyTarget(raw: String, baseCwd: String = ""): TerminalLinkTarget? {
        val candidate = trimToken(raw)
        if (candidate.isEmpty()) return null
        if (candidate.startsWith("http://", ignoreCase = true) ||
            candidate.startsWith("https://", ignoreCase = true)
        ) {
            return TerminalLinkTarget(
                displayText = candidate,
                rawTarget = candidate,
                kind = TerminalTargetKind.URL,
            )
        }
        if (looksLikeFilePath(candidate)) {
            val parsed = parseFileLinkTarget(candidate, baseCwd) ?: return null
            return TerminalLinkTarget(
                displayText = if (parsed.lineBadge.isNotEmpty()) "${parsed.fileName} · ${parsed.lineBadge}" else parsed.path,
                rawTarget = parsed.path,
                kind = TerminalTargetKind.FILE,
                fileLink = parsed,
            )
        }
        return null
    }

    fun extractTargets(text: String, baseCwd: String = ""): List<TerminalLinkTarget> {
        if (text.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        val results = mutableListOf<TerminalLinkTarget>()

        for (match in urlRegex.findAll(text)) {
            val cleaned = trimToken(match.value)
            if (cleaned.isNotEmpty() && seen.add("url:$cleaned")) {
                results += TerminalLinkTarget(
                    displayText = cleaned,
                    rawTarget = cleaned,
                    kind = TerminalTargetKind.URL,
                )
            }
        }

        for (match in fileTokenRegex.findAll(text)) {
            val cleaned = trimToken(match.value)
            if (cleaned.isEmpty()) continue
            if (cleaned.startsWith("http://", ignoreCase = true) ||
                cleaned.startsWith("https://", ignoreCase = true)
            ) {
                continue
            }
            if (looksLikeFilePath(cleaned)) {
                val parsed = parseFileLinkTarget(cleaned, baseCwd) ?: continue
                val key = "file:${parsed.path}:${parsed.startLine ?: 0}"
                if (seen.add(key)) {
                    results += TerminalLinkTarget(
                        displayText = if (parsed.lineBadge.isNotEmpty()) "${parsed.path} (${parsed.lineBadge})" else parsed.path,
                        rawTarget = parsed.path,
                        kind = TerminalTargetKind.FILE,
                        fileLink = parsed,
                    )
                }
            }
        }

        return results
    }

    private fun trimToken(raw: String): String {
        var s = raw.trim().trim('<', '>', '`', '"', '\'')
        while (s.isNotEmpty()) {
            val last = s.last()
            val shouldTrim = last in trailingPunctuation &&
                !(last == ':' && s.substringBeforeLast(':').isNotEmpty() && s.last().isDigit())
            if (last == ')' && s.count { it == '(' } >= s.count { it == ')' }) break
            if (last == ']' && s.count { it == '[' } >= s.count { it == ']' }) break
            if (!shouldTrim) break
            s = s.dropLast(1)
        }
        return s
    }
}

/**
 * Standard DECSCUSR escape sequences understood by libvterm to set cursor shape.
 */
fun cursorStyleEscapeSequence(style: CursorStyle): ByteArray = when (style) {
    CursorStyle.BAR -> "\u001b[6 q".toByteArray(Charsets.US_ASCII)
    CursorStyle.BLOCK -> "\u001b[2 q".toByteArray(Charsets.US_ASCII)
    CursorStyle.UNDERLINE -> "\u001b[4 q".toByteArray(Charsets.US_ASCII)
}
