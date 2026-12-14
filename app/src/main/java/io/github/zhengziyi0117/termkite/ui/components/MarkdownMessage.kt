package io.github.zhengziyi0117.termkite.ui.components

import android.net.Uri
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class ParsedFileLink(
    val path: String,
    val startLine: Int? = null,
    val endLine: Int? = null,
) {
    val fileName: String
        get() = path.trimEnd('/').substringAfterLast('/').ifBlank { path }

    val lineBadge: String
        get() = when {
            startLine != null && endLine != null && endLine > startLine -> "L$startLine-$endLine"
            startLine != null -> "L$startLine"
            else -> ""
        }
}

private val FILE_PATH_EXTENSIONS = setOf(
    "rs", "kt", "kts", "java", "py", "ts", "tsx", "js", "jsx", "mjs", "cjs",
    "go", "c", "cc", "cpp", "h", "hpp", "cs", "swift", "rb", "php", "lua",
    "md", "mdx", "txt", "log", "toml", "json", "jsonl", "yaml", "yml", "xml",
    "html", "htm", "css", "scss", "sql", "sh", "bash", "zsh", "fish", "pro",
    "gradle", "properties", "conf", "cfg", "ini", "env", "dockerfile", "lock",
    "png", "jpg", "jpeg", "webp", "gif", "svg",
)

fun parseFileLinkTarget(rawTarget: String, baseCwd: String = ""): ParsedFileLink? {
    val trimmed = rawTarget.trim().trim('<', '>')
    if (trimmed.isEmpty()) return null
    if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        return null
    }

    var body = trimmed
    var startLine: Int? = null
    var endLine: Int? = null

    if (body.startsWith("file://", ignoreCase = true)) {
        body = body.removePrefix("file://").removePrefix("FILE://")
    }

    // Parse #L12-L34 or #L12 or #12
    val hashIdx = body.indexOf('#')
    if (hashIdx >= 0) {
        val frag = body.substring(hashIdx + 1)
        body = body.substring(0, hashIdx)
        val m = Regex("^L?(\\d+)(?:-L?(\\d+))?$", RegexOption.IGNORE_CASE).matchEntire(frag)
        if (m != null) {
            startLine = m.groupValues[1].toIntOrNull()
            endLine = m.groupValues[2].toIntOrNull()
        }
    }

    // Parse path:12 or path:12-34 or path:12:5
    if (startLine == null) {
        val colonMatch = Regex("^(.+?):(\\d+)(?:[-:](\\d+))?$").matchEntire(body)
        if (colonMatch != null) {
            body = colonMatch.groupValues[1]
            startLine = colonMatch.groupValues[2].toIntOrNull()
            val second = colonMatch.groupValues[3].toIntOrNull()
            if (second != null && body.contains('.')) {
                endLine = if (colonMatch.value.contains("-")) second else null
            }
        }
    }

    val decoded = runCatching { Uri.decode(body) }.getOrDefault(body).trim()
    if (decoded.isEmpty()) return null

    val resolved = when {
        decoded.startsWith("/") -> decoded
        decoded.startsWith("~/") -> decoded
        baseCwd.isNotBlank() -> "${baseCwd.trimEnd('/')}/${decoded.removePrefix("./")}"
        else -> decoded
    }
    return ParsedFileLink(path = resolved, startLine = startLine, endLine = endLine)
}

fun looksLikeFilePath(candidate: String): Boolean {
    val s = candidate.trim()
    if (s.length < 3 || s.length > 260 || s.contains(' ') || s.contains('\n')) return false
    if (s.startsWith("http://") || s.startsWith("https://") || s.startsWith("--") || s.startsWith("/compact")) return false
    if (s.startsWith("file://")) return true
    val withoutLine = s.substringBefore('#').replace(Regex(":\\d+(?:[-:]\\d+)?$"), "")
    if (withoutLine.startsWith("/") && withoutLine.count { it == '/' } >= 2) {
        val ext = withoutLine.substringAfterLast('.', "").lowercase()
        return ext in FILE_PATH_EXTENSIONS
    }
    if (withoutLine.contains('/') || withoutLine.contains('.')) {
        val name = withoutLine.substringAfterLast('/')
        val ext = name.substringAfterLast('.', "").lowercase()
        if (ext in FILE_PATH_EXTENSIONS && name.length > ext.length + 1) {
            return true
        }
    }
    return false
}

private sealed interface MdBlock {
    data class TextBlock(val lines: List<String>) : MdBlock
    data class CodeBlock(val lang: String, val code: String) : MdBlock
}

@Composable
fun MarkdownMessage(
    markdown: String,
    codeFontFamily: FontFamily = FontFamily.Monospace,
    baseCwd: String = "",
    onOpenFileLink: ((ParsedFileLink) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val uriHandler = LocalUriHandler.current
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    val handleLink: (String) -> Unit = { target ->
        val clean = target.trim()
        if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
            runCatching { uriHandler.openUri(clean) }
        } else {
            val fileLink = parseFileLinkTarget(clean, baseCwd)
            if (fileLink != null) {
                onOpenFileLink?.invoke(fileLink)
            }
        }
    }

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MdBlock.CodeBlock -> {
                        var copied by remember(block.code) { mutableStateOf(false) }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = cs.surfaceContainerLowest,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = block.lang.ifBlank { "code" },
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.sp,
                                        color = cs.onSurfaceVariant,
                                    )
                                    IconButton(
                                        onClick = {
                                            clipboard.setText(AnnotatedString(block.code))
                                            copied = true
                                        },
                                        modifier = Modifier.size(28.dp),
                                    ) {
                                        Icon(
                                            imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                            contentDescription = "复制代码",
                                            tint = if (copied) cs.secondary else cs.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp),
                                        )
                                    }
                                }
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState())
                                        .padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
                                ) {
                                    Text(
                                        text = block.code,
                                        fontFamily = codeFontFamily,
                                        fontSize = 12.sp,
                                        lineHeight = 17.5.sp,
                                        color = cs.onSurface,
                                    )
                                }
                            }
                        }
                    }

                    is MdBlock.TextBlock -> {
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            block.lines.forEach { rawLine ->
                                val line = rawLine.trimEnd()
                                val trimmedStart = line.trimStart()
                                when {
                                    trimmedStart.startsWith("### ") -> Text(
                                        text = renderInlineMarkdown(
                                            text = trimmedStart.removePrefix("### "),
                                            codeBg = cs.surfaceContainerHigh,
                                            codeFg = cs.primary,
                                            linkColor = cs.primary,
                                            fileLinkColor = cs.tertiary,
                                            enableFileLinks = onOpenFileLink != null,
                                            onOpenTarget = handleLink,
                                        ),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    trimmedStart.startsWith("## ") -> Text(
                                        text = renderInlineMarkdown(
                                            text = trimmedStart.removePrefix("## "),
                                            codeBg = cs.surfaceContainerHigh,
                                            codeFg = cs.primary,
                                            linkColor = cs.primary,
                                            fileLinkColor = cs.tertiary,
                                            enableFileLinks = onOpenFileLink != null,
                                            onOpenTarget = handleLink,
                                        ),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = cs.onSurface,
                                    )
                                    trimmedStart.startsWith("# ") -> Text(
                                        text = renderInlineMarkdown(
                                            text = trimmedStart.removePrefix("# "),
                                            codeBg = cs.surfaceContainerHigh,
                                            codeFg = cs.primary,
                                            linkColor = cs.primary,
                                            fileLinkColor = cs.tertiary,
                                            enableFileLinks = onOpenFileLink != null,
                                            onOpenTarget = handleLink,
                                        ),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = cs.onSurface,
                                    )
                                    trimmedStart.startsWith("- ") || trimmedStart.startsWith("* ") -> {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        ) {
                                            Text(
                                                text = "•",
                                                color = cs.primary,
                                                fontWeight = FontWeight.Bold,
                                                lineHeight = 21.sp,
                                                modifier = Modifier.width(10.dp),
                                            )
                                            Text(
                                                text = renderInlineMarkdown(
                                                    text = trimmedStart.drop(2),
                                                    codeBg = cs.surfaceContainerHigh,
                                                    codeFg = cs.primary,
                                                    linkColor = cs.primary,
                                                    fileLinkColor = cs.tertiary,
                                                    enableFileLinks = onOpenFileLink != null,
                                                    onOpenTarget = handleLink,
                                                ),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = cs.onSurface,
                                                lineHeight = 21.sp,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                    }
                                    trimmedStart.startsWith("> ") -> {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = cs.surfaceContainerLow,
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = renderInlineMarkdown(
                                                    text = trimmedStart.removePrefix("> "),
                                                    codeBg = cs.surfaceContainerHigh,
                                                    codeFg = cs.primary,
                                                    linkColor = cs.primary,
                                                    fileLinkColor = cs.tertiary,
                                                    enableFileLinks = onOpenFileLink != null,
                                                    onOpenTarget = handleLink,
                                                ),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = cs.onSurfaceVariant,
                                                lineHeight = 19.sp,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            )
                                        }
                                    }
                                    line.isNotBlank() -> Text(
                                        text = renderInlineMarkdown(
                                            text = line,
                                            codeBg = cs.surfaceContainerHigh,
                                            codeFg = cs.primary,
                                            linkColor = cs.primary,
                                            fileLinkColor = cs.tertiary,
                                            enableFileLinks = onOpenFileLink != null,
                                            onOpenTarget = handleLink,
                                        ),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = cs.onSurface,
                                        lineHeight = 21.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun parseMarkdownBlocks(input: String): List<MdBlock> {
    val result = mutableListOf<MdBlock>()
    val textLines = mutableListOf<String>()
    val codeLines = mutableListOf<String>()
    var inCode = false
    var codeLang = ""

    fun flushText() {
        if (textLines.isNotEmpty()) {
            result.add(MdBlock.TextBlock(textLines.toList()))
            textLines.clear()
        }
    }

    for (line in input.lines()) {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```")) {
            if (!inCode) {
                flushText()
                inCode = true
                codeLang = trimmed.removePrefix("```").trim()
                codeLines.clear()
            } else {
                result.add(MdBlock.CodeBlock(codeLang, codeLines.joinToString("\n")))
                codeLines.clear()
                inCode = false
                codeLang = ""
            }
        } else if (inCode) {
            codeLines.add(line)
        } else {
            textLines.add(line)
        }
    }
    if (inCode && codeLines.isNotEmpty()) {
        result.add(MdBlock.CodeBlock(codeLang, codeLines.joinToString("\n")))
    } else {
        flushText()
    }
    return result
}

private val BARE_URL_PREFIXES = listOf("https://", "http://", "file://")

private fun findUrlEnd(text: String, start: Int): Int {
    var j = start
    while (j < text.length) {
        val c = text[j]
        if (c.isWhitespace() || c in listOf(')', ']', '>', '"', '\'', '，', '。', '；', '、', '）', '】')) {
            break
        }
        j++
    }
    while (j > start && text[j - 1] in listOf('.', ',', ';', ':', '!', '?')) {
        j--
    }
    return j
}

private fun renderInlineMarkdown(
    text: String,
    codeBg: Color,
    codeFg: Color,
    linkColor: Color,
    fileLinkColor: Color,
    enableFileLinks: Boolean,
    onOpenTarget: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    appendInlineMarkdown(
        text = text,
        codeBg = codeBg,
        codeFg = codeFg,
        linkColor = linkColor,
        fileLinkColor = fileLinkColor,
        enableFileLinks = enableFileLinks,
        onOpenTarget = onOpenTarget,
        depth = 0,
    )
}

/**
 * Recursive inline Markdown renderer so nested links inside **bold** or *italic*
 * (e.g. `**设置（[SettingsScreen.kt](file:///...)）**`) render cleanly as clickable links.
 */
private fun AnnotatedString.Builder.appendInlineMarkdown(
    text: String,
    codeBg: Color,
    codeFg: Color,
    linkColor: Color,
    fileLinkColor: Color,
    enableFileLinks: Boolean,
    onOpenTarget: (String) -> Unit,
    depth: Int,
) {
    var i = 0
    while (i < text.length) {
        // 1. Markdown Link: [label](target)
        if (text[i] == '[') {
            val closeBracket = text.indexOf(']', i + 1)
            if (closeBracket > i + 1 && closeBracket + 1 < text.length && text[closeBracket + 1] == '(') {
                val closeParen = text.indexOf(')', closeBracket + 2)
                if (closeParen > closeBracket + 2) {
                    val rawLabel = text.substring(i + 1, closeBracket).trim('`')
                    val target = text.substring(closeBracket + 2, closeParen).trim()
                    val isWeb = target.startsWith("http://", ignoreCase = true) ||
                        target.startsWith("https://", ignoreCase = true)
                    val isFile = !isWeb && (target.startsWith("file://", ignoreCase = true) || looksLikeFilePath(target))

                    if (isWeb || (isFile && enableFileLinks)) {
                        val color = if (isFile) fileLinkColor else linkColor
                        val style = TextLinkStyles(
                            style = SpanStyle(
                                color = color,
                                fontWeight = FontWeight.Medium,
                                textDecoration = TextDecoration.Underline,
                                fontFamily = if (isFile) FontFamily.Monospace else null,
                            ),
                        )
                        withLink(
                            LinkAnnotation.Clickable(
                                tag = target,
                                styles = style,
                                linkInteractionListener = { onOpenTarget(target) },
                            ),
                        ) {
                            append(rawLabel)
                        }
                        i = closeParen + 1
                        continue
                    }
                }
            }
        }

        // 2. Bare URLs: https://..., http://..., file://...
        val matchedPrefix = BARE_URL_PREFIXES.firstOrNull { text.startsWith(it, startIndex = i, ignoreCase = true) }
        if (matchedPrefix != null) {
            val end = findUrlEnd(text, i)
            if (end > i + matchedPrefix.length) {
                val url = text.substring(i, end)
                val isFile = matchedPrefix.equals("file://", ignoreCase = true)
                if (!isFile || enableFileLinks) {
                    val color = if (isFile) fileLinkColor else linkColor
                    val display = if (isFile) {
                        val parsed = parseFileLinkTarget(url)
                        if (parsed != null) {
                            val badge = parsed.lineBadge
                            if (badge.isNotEmpty()) "${parsed.fileName}:$badge" else parsed.fileName
                        } else {
                            url
                        }
                    } else {
                        url
                    }
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = url,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    color = color,
                                    fontWeight = FontWeight.Medium,
                                    textDecoration = TextDecoration.Underline,
                                    fontFamily = if (isFile) FontFamily.Monospace else null,
                                ),
                            ),
                            linkInteractionListener = { onOpenTarget(url) },
                        ),
                    ) {
                        append(display)
                    }
                    i = end
                    continue
                }
            }
        }

        // 3. Inline Code: `...` (automatically clickable via SFTP if it looks like a file path!)
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                val codeText = text.substring(i + 1, end)
                if (enableFileLinks && looksLikeFilePath(codeText)) {
                    withLink(
                        LinkAnnotation.Clickable(
                            tag = codeText,
                            styles = TextLinkStyles(
                                style = SpanStyle(
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.5.sp,
                                    background = codeBg,
                                    color = fileLinkColor,
                                    textDecoration = TextDecoration.Underline,
                                ),
                            ),
                            linkInteractionListener = { onOpenTarget(codeText) },
                        ),
                    ) {
                        append(" $codeText ")
                    }
                } else {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 12.5.sp,
                            background = codeBg,
                            color = codeFg,
                        ),
                    ) {
                        append(" $codeText ")
                    }
                }
                i = end + 1
                continue
            }
        }

        // 4. Bold: **...** (recursively parses links and code inside bold spans!)
        if (depth < 4 && i + 1 < text.length && text[i] == '*' && text[i + 1] == '*') {
            val end = text.indexOf("**", i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    appendInlineMarkdown(
                        text = text.substring(i + 2, end),
                        codeBg = codeBg,
                        codeFg = codeFg,
                        linkColor = linkColor,
                        fileLinkColor = fileLinkColor,
                        enableFileLinks = enableFileLinks,
                        onOpenTarget = onOpenTarget,
                        depth = depth + 1,
                    )
                }
                i = end + 2
                continue
            }
        }

        // 5. Italic: *...* (single asterisk, avoids breaking math/wildcards)
        if (depth < 4 && text[i] == '*' && (i + 1 < text.length && text[i + 1] != ' ' && text[i + 1] != '*')) {
            val end = text.indexOf('*', i + 1)
            if (end > i + 1 && text[end - 1] != ' ') {
                withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                    appendInlineMarkdown(
                        text = text.substring(i + 1, end),
                        codeBg = codeBg,
                        codeFg = codeFg,
                        linkColor = linkColor,
                        fileLinkColor = fileLinkColor,
                        enableFileLinks = enableFileLinks,
                        onOpenTarget = onOpenTarget,
                        depth = depth + 1,
                    )
                }
                i = end + 1
                continue
            }
        }

        append(text[i])
        i++
    }
}
