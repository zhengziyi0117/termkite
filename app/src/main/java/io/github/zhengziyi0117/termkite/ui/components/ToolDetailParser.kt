package io.github.zhengziyi0117.termkite.ui.components

import io.github.zhengziyi0117.termkite.nativecore.ChatToolCallDto

sealed class ToolOutputPresentation {
    data class Diff(val diffText: String, val label: String) : ToolOutputPresentation()
    data class HighlightedCode(
        val code: String,
        val language: String?,
        val startLine: Int = 1,
        val label: String? = null,
    ) : ToolOutputPresentation()

    data class Terminal(
        val text: String,
        val exitCode: Int? = null,
        val metaLine: String? = null,
    ) : ToolOutputPresentation()
}

data class ToolPresentation(
    val category: ToolCategory,
    val filePath: String? = null,
    val fileLanguage: String? = null,
    val lineRangeStart: Int? = null,
    val lineRangeEnd: Int? = null,
    val commandCode: String? = null,
    val diffText: String? = null,
    val writtenCode: String? = null,
    val metaPairs: List<Pair<String, String>> = emptyList(),
    val fallbackRawInput: String? = null,
    val output: ToolOutputPresentation? = null,
)

enum class ToolCategory {
    COMMAND,
    EDIT,
    READ,
    WRITE,
    SEARCH,
    GENERIC,
}

private val KNOWN_ARG_KEYS = setOf(
    "CommandLine", "command", "cmd", "script",
    "Path", "file_path", "path", "TargetFile", "filename",
    "StartLine", "EndLine", "ByteOffset", "offset", "limit", "line",
    "Target", "old_string", "old_str", "TargetContent",
    "Replacement", "new_string", "new_str", "ReplacementContent",
    "Content", "content", "CodeContent", "patch", "diff",
    "Overwrite", "Append", "IsDaemon", "toolSummary", "description",
    "query", "pattern", "regex", "url", "domain", "Cwd", "cwd", "workdir",
    "replace_all", "AllowMultiple",
)

private val ARG_LINE_REGEX = Regex("""^([A-Za-z_][A-Za-z0-9_]*):(?:\s+(.*)|\s*)$""")
private val SHOWING_LINES_REGEX = Regex("""^Showing lines\s+(\d+)(?:-(\d+))?.*$""", RegexOption.IGNORE_CASE)
private val NUMBERED_LINE_COLON_REGEX = Regex("""^\s*(\d+): ?(.*)$""")
private val NUMBERED_LINE_ARROW_REGEX = Regex("""^\s*(\d+)→(.*)$""")
private val EXIT_CODE_REGEX = Regex("""Command exited with code (-?\d+)\.?""")

/**
 * Parses Rust `format_tool_input_detail` output (`Key: value` / `Key:\nmultiline`) into ordered
 * key-value pairs without splitting on colons inside multiline code payloads.
 */
fun parseStructuredToolArgs(inputDetail: String): List<Pair<String, String>> {
    if (inputDetail.isBlank()) return emptyList()
    val lines = inputDetail.lines()
    val result = mutableListOf<Pair<String, String>>()
    var currentKey: String? = null
    val currentBuf = StringBuilder()

    fun flush() {
        val k = currentKey ?: return
        result += k to currentBuf.toString().trimEnd()
        currentKey = null
        currentBuf.setLength(0)
    }

    for (line in lines) {
        val m = ARG_LINE_REGEX.matchEntire(line)
        val matchedKey = m?.groupValues?.get(1)
        if (matchedKey != null && matchedKey in KNOWN_ARG_KEYS) {
            flush()
            currentKey = matchedKey
            val inlineVal = m.groupValues[2]
            if (inlineVal.isNotEmpty()) {
                currentBuf.append(inlineVal)
            }
        } else if (currentKey != null) {
            if (currentBuf.isNotEmpty()) currentBuf.append('\n')
            currentBuf.append(line)
        }
    }
    flush()
    return result
}

fun inferLanguageFromPath(path: String?): String? {
    val clean = path?.trim()?.substringBefore('#')?.substringBefore(':').orEmpty()
    if (clean.isEmpty()) return null
    val name = clean.substringAfterLast('/')
    if (name.equals("Dockerfile", ignoreCase = true) || name.startsWith("Dockerfile.", ignoreCase = true)) {
        return "dockerfile"
    }
    if (name.equals("Makefile", ignoreCase = true)) return "bash"
    val ext = name.substringAfterLast('.', "").lowercase()
    return ext.takeIf { it.isNotEmpty() && it != name.lowercase() }
}

/**
 * Generates a compact unified diff (` `, `-`, `+`) from [oldText] and [newText] using LCS
 * for accurate line-level highlighting inside [DiffCodeCard].
 */
fun buildUnifiedDiff(oldText: String, newText: String): String {
    val a = if (oldText.isEmpty()) emptyList() else oldText.replace("\r\n", "\n").split('\n')
    val b = if (newText.isEmpty()) emptyList() else newText.replace("\r\n", "\n").split('\n')
    if (a.isEmpty() && b.isEmpty()) return ""

    // Guard memory/time on very large edits
    if (a.size > 220 || b.size > 220 || a.size * b.size > 32_000) {
        return buildString {
            a.forEach { append('-').append(it).append('\n') }
            b.forEach { append('+').append(it).append('\n') }
        }.trimEnd('\n')
    }

    val m = a.size
    val n = b.size
    val dp = Array(m + 1) { IntArray(n + 1) }
    for (i in m - 1 downTo 0) {
        for (j in n - 1 downTo 0) {
            dp[i][j] = if (a[i] == b[j]) {
                dp[i + 1][j + 1] + 1
            } else {
                maxOf(dp[i + 1][j], dp[i][j + 1])
            }
        }
    }

    val out = mutableListOf<String>()
    var i = 0
    var j = 0
    while (i < m && j < n) {
        if (a[i] == b[j]) {
            out += " ${a[i]}"
            i++
            j++
        } else if (dp[i + 1][j] >= dp[i][j + 1]) {
            out += "-${a[i]}"
            i++
        } else {
            out += "+${b[j]}"
            j++
        }
    }
    while (i < m) {
        out += "-${a[i]}"
        i++
    }
    while (j < n) {
        out += "+${b[j]}"
        j++
    }
    return out.joinToString("\n")
}

/**
 * Strips `Created At` / `Completed At` / `Showing lines X-Y` headers and `123: ` / `123→` line
 * number prefixes from `read_file` / `Read` tool output so the real code can be syntax-highlighted
 * with authentic starting line numbers.
 */
fun stripReadFileOutput(rawOutput: String, fallbackStartLine: Int = 1): Pair<Int, String> {
    val lines = rawOutput.replace("\r\n", "\n").lines()
    var idx = 0
    var startLine = fallbackStartLine.coerceAtLeast(1)

    while (idx < lines.size) {
        val trimmed = lines[idx].trim()
        if (trimmed.isEmpty() ||
            trimmed.startsWith("Created At:") ||
            trimmed.startsWith("Completed At:")
        ) {
            idx++
            continue
        }
        val showMatch = SHOWING_LINES_REGEX.matchEntire(trimmed)
        if (showMatch != null) {
            startLine = showMatch.groupValues[1].toIntOrNull()?.coerceAtLeast(1) ?: startLine
            idx++
            continue
        }
        break
    }

    val bodyLines = lines.subList(idx, lines.size)
    if (bodyLines.isEmpty()) return startLine to ""

    val nonEmpty = bodyLines.filter { it.isNotBlank() }
    val colonMatches = nonEmpty.count { NUMBERED_LINE_COLON_REGEX.matches(it) }
    val arrowMatches = nonEmpty.count { NUMBERED_LINE_ARROW_REGEX.matches(it) }

    val regex = when {
        nonEmpty.isNotEmpty() && colonMatches * 10 >= nonEmpty.size * 7 -> NUMBERED_LINE_COLON_REGEX
        nonEmpty.isNotEmpty() && arrowMatches * 10 >= nonEmpty.size * 7 -> NUMBERED_LINE_ARROW_REGEX
        else -> null
    }

    if (regex == null) {
        return startLine to bodyLines.joinToString("\n")
    }

    var detectedFirstNum: Int? = null
    val cleaned = bodyLines.map { line ->
        val m = regex.matchEntire(line)
        if (m != null) {
            if (detectedFirstNum == null) {
                detectedFirstNum = m.groupValues[1].toIntOrNull()
            }
            m.groupValues[2]
        } else {
            line
        }
    }
    val finalStart = detectedFirstNum?.coerceAtLeast(1) ?: startLine
    return finalStart to cleaned.joinToString("\n")
}

fun looksLikeUnifiedDiff(text: String): Boolean {
    val lines = text.lines()
    val hasHeader = lines.any { it.startsWith("diff --git ") || it.startsWith("@@ ") || it.startsWith("+++ ") }
    val hasChanges = lines.any { it.startsWith("+") && !it.startsWith("+++") } ||
        lines.any { it.startsWith("-") && !it.startsWith("---") }
    return hasHeader && hasChanges
}

private fun looksLikeJsonPayload(text: String): Boolean {
    val t = text.trim()
    return (t.startsWith("{") && t.endsWith("}")) || (t.startsWith("[") && t.endsWith("]"))
}

fun parseCommandOutput(rawOutput: String): ToolOutputPresentation.Terminal {
    val lines = rawOutput.replace("\r\n", "\n").lines()
    var exitCode: Int? = null
    val metaParts = mutableListOf<String>()
    var idx = 0

    while (idx < lines.size) {
        val trimmed = lines[idx].trim()
        when {
            trimmed.isEmpty() -> idx++
            trimmed.startsWith("Created At:") || trimmed.startsWith("Completed At:") -> idx++
            EXIT_CODE_REGEX.containsMatchIn(trimmed) -> {
                exitCode = EXIT_CODE_REGEX.find(trimmed)?.groupValues?.get(1)?.toIntOrNull()
                metaParts += trimmed
                idx++
            }
            trimmed.equals("Command output:", ignoreCase = true) -> idx++
            else -> break
        }
    }

    val body = lines.subList(idx, lines.size).joinToString("\n").trimEnd()
    return ToolOutputPresentation.Terminal(
        text = body.ifBlank { rawOutput.trim() },
        exitCode = exitCode,
        metaLine = metaParts.joinToString(" · ").takeIf { it.isNotBlank() },
    )
}

internal fun toolCategory(lowerName: String): ToolCategory =
    when {
        lowerName.contains("command") || lowerName.contains("bash") || lowerName.contains("shell") || lowerName.contains("exec") ->
            ToolCategory.COMMAND
        lowerName.contains("edit") || lowerName.contains("replace") || lowerName.contains("patch") ->
            ToolCategory.EDIT
        lowerName.contains("write") || lowerName.contains("create_file") ->
            ToolCategory.WRITE
        lowerName.contains("read") || lowerName.contains("view_file") || lowerName.contains("cat") ->
            ToolCategory.READ
        lowerName.contains("grep") || lowerName.contains("glob") || lowerName.contains("search") || lowerName.contains("find") ->
            ToolCategory.SEARCH
        else -> ToolCategory.GENERIC
    }

fun classifyToolPresentation(tool: ChatToolCallDto): ToolPresentation {
    val category = toolCategory(tool.name.trim().lowercase())
    val args = parseStructuredToolArgs(tool.inputDetail)
    fun arg(vararg keys: String): String? =
        args.firstOrNull { (k, _) -> keys.any { it.equals(k, ignoreCase = true) } }?.second

    val filePath = arg("Path", "file_path", "path", "TargetFile", "filename")
        ?: tool.summary.takeIf { looksLikeFilePath(it) }
    val fileLang = inferLanguageFromPath(filePath)
    val startLine = arg("StartLine", "offset", "line")?.toIntOrNull()
    val endLine = arg("EndLine")?.toIntOrNull()

    val commandCode = arg("CommandLine", "command", "cmd", "script")
    val targetCode = arg("Target", "old_string", "old_str", "TargetContent")
    val replacementCode = arg("Replacement", "new_string", "new_str", "ReplacementContent")
    val rawPatch = arg("patch", "diff")
    val writtenCode = arg("Content", "content", "CodeContent")

    val diffText = when {
        !rawPatch.isNullOrBlank() -> rawPatch
        targetCode != null || replacementCode != null ->
            buildUnifiedDiff(targetCode.orEmpty(), replacementCode.orEmpty())
        else -> null
    }

    val consumedKeys = buildSet {
        if (commandCode != null) addAll(listOf("CommandLine", "command", "cmd", "script"))
        if (diffText != null) addAll(listOf("Target", "old_string", "old_str", "TargetContent", "Replacement", "new_string", "new_str", "ReplacementContent", "patch", "diff"))
        if (writtenCode != null) addAll(listOf("Content", "content", "CodeContent"))
    }
    val metaPairs = args.filterNot { (k, _) -> consumedKeys.any { it.equals(k, ignoreCase = true) } }

    val rawOutput = tool.outputDetail.trim()
    val outputPres: ToolOutputPresentation? = if (rawOutput.isEmpty()) {
        null
    } else {
        when {
            looksLikeUnifiedDiff(rawOutput) -> ToolOutputPresentation.Diff(
                diffText = rawOutput,
                label = filePath?.substringAfterLast('/')?.let { "diff · $it" } ?: "diff",
            )
            category == ToolCategory.READ -> {
                val (actualStart, cleanCode) = stripReadFileOutput(rawOutput, startLine ?: 1)
                if (cleanCode.isNotBlank()) {
                    ToolOutputPresentation.HighlightedCode(
                        code = cleanCode,
                        language = fileLang ?: if (looksLikeJsonPayload(cleanCode)) "json" else null,
                        startLine = actualStart,
                        label = filePath?.substringAfterLast('/') ?: fileLang ?: "file",
                    )
                } else {
                    parseCommandOutput(rawOutput)
                }
            }
            category == ToolCategory.COMMAND -> {
                val cmdOut = parseCommandOutput(rawOutput)
                if (looksLikeUnifiedDiff(cmdOut.text)) {
                    ToolOutputPresentation.Diff(cmdOut.text, "diff")
                } else if (looksLikeJsonPayload(cmdOut.text)) {
                    ToolOutputPresentation.HighlightedCode(
                        code = cmdOut.text,
                        language = "json",
                        label = cmdOut.exitCode?.let { "json · exit $it" } ?: "json",
                    )
                } else {
                    cmdOut
                }
            }
            looksLikeJsonPayload(rawOutput) -> ToolOutputPresentation.HighlightedCode(
                code = rawOutput,
                language = "json",
                label = "json",
            )
            else -> parseCommandOutput(rawOutput)
        }
    }

    val hasStructuredInput = commandCode != null || diffText != null || writtenCode != null || metaPairs.isNotEmpty()
    val fallbackRaw = if (!hasStructuredInput) tool.inputDetail.ifBlank { tool.summary }.takeIf { it.isNotBlank() } else null

    return ToolPresentation(
        category = category,
        filePath = filePath,
        fileLanguage = fileLang,
        lineRangeStart = startLine,
        lineRangeEnd = endLine,
        commandCode = commandCode,
        diffText = diffText,
        writtenCode = writtenCode,
        metaPairs = metaPairs,
        fallbackRawInput = fallbackRaw,
        output = outputPres,
    )
}
