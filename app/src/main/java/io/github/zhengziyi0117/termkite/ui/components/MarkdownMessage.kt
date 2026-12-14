package io.github.zhengziyi0117.termkite.ui.components

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mikepenz.markdown.coil3.Coil3ImageTransformerImpl
import com.mikepenz.markdown.compose.components.markdownComponents
import com.mikepenz.markdown.compose.elements.MarkdownCodeBlock
import com.mikepenz.markdown.compose.elements.MarkdownCodeFence
import com.mikepenz.markdown.m3.Markdown
import com.mikepenz.markdown.m3.elements.MarkdownCheckBox
import com.mikepenz.markdown.m3.markdownColor
import com.mikepenz.markdown.m3.markdownTypography
import com.mikepenz.markdown.model.markdownPadding
import com.mikepenz.markdown.model.rememberMarkdownState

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

/**
 * Converts bare `file:///...` URLs and standalone inline code file references (e.g. `` `core/src/herdr.rs:42` ``)
 * outside fenced code blocks into clean clickable Markdown links so JetBrains GFM renders them natively.
 */
private fun preprocessMarkdownFileLinks(raw: String, enableFileLinks: Boolean): String {
    if (!enableFileLinks || raw.isBlank()) return raw
    val sb = StringBuilder(raw.length + 64)
    var inFence = false
    val bareFileRegex = Regex("""file://[^\s)\]<>"'，。；、）\]]+""", RegexOption.IGNORE_CASE)
    val inlineCodeFileRegex = Regex("""`([^`\n]+)`""")

    val lines = raw.split('\n')
    lines.forEachIndexed { idx, line ->
        val trimmed = line.trimStart()
        if (trimmed.startsWith("```") || trimmed.startsWith("~~~")) {
            inFence = !inFence
            sb.append(line)
        } else if (inFence) {
            sb.append(line)
        } else {
            var transformed = bareFileRegex.replace(line) { m ->
                val start = m.range.first
                val isAlreadyLinked = (start >= 2 && line.substring(start - 2, start) == "](") ||
                    (start >= 1 && line[start - 1] == '(') ||
                    (start >= 1 && line[start - 1] == '<')
                if (isAlreadyLinked) {
                    m.value
                } else {
                    val parsed = parseFileLinkTarget(m.value)
                    val label = if (parsed != null) {
                        val badge = parsed.lineBadge
                        if (badge.isNotEmpty()) "${parsed.fileName}:$badge" else parsed.fileName
                    } else {
                        m.value
                    }
                    "[$label](${m.value})"
                }
            }

            transformed = inlineCodeFileRegex.replace(transformed) { m ->
                val inner = m.groupValues[1]
                val start = m.range.first
                val endAfter = m.range.last + 1
                val insideMarkdownLink = (start >= 1 && transformed[start - 1] == '[') &&
                    (endAfter < transformed.length && transformed[endAfter] == ']')
                if (!insideMarkdownLink && looksLikeFilePath(inner) && !inner.startsWith("file://", ignoreCase = true)) {
                    "[`$inner`](file://$inner)"
                } else {
                    m.value
                }
            }
            sb.append(transformed)
        }
        if (idx < lines.lastIndex) {
            sb.append('\n')
        }
    }
    return sb.toString()
}

private sealed interface MarkdownSegment {
    data class Text(val markdown: String) : MarkdownSegment
    data class Math(val latex: String) : MarkdownSegment
}

/**
 * Splits standalone `$$...$$` display math blocks (outside fenced code blocks) so they render
 * via native JLaTeXMath while all surrounding Markdown goes through JetBrains GFM AST.
 */
private fun splitDisplayMathSegments(raw: String): List<MarkdownSegment> {
    if (!raw.contains("$$")) return listOf(MarkdownSegment.Text(raw))
    val segments = mutableListOf<MarkdownSegment>()
    val mdBuf = StringBuilder()
    val mathBuf = StringBuilder()
    var inFence = false
    var inMath = false

    fun flushMd() {
        val text = mdBuf.toString()
        if (text.isNotBlank()) {
            segments += MarkdownSegment.Text(text.trimEnd('\n'))
        }
        mdBuf.setLength(0)
    }

    for (line in raw.split('\n')) {
        val trimmed = line.trim()
        if (!inMath && (trimmed.startsWith("```") || trimmed.startsWith("~~~"))) {
            inFence = !inFence
            mdBuf.append(line).append('\n')
            continue
        }
        if (inFence) {
            mdBuf.append(line).append('\n')
            continue
        }
        if (!inMath && trimmed.startsWith("$$") && trimmed.endsWith("$$") && trimmed.length > 4) {
            flushMd()
            val formula = trimmed.removePrefix("$$").removeSuffix("$$").trim()
            if (formula.isNotEmpty()) {
                segments += MarkdownSegment.Math(formula)
            }
            continue
        }
        if (trimmed == "$$") {
            if (!inMath) {
                flushMd()
                mathBuf.setLength(0)
                inMath = true
            } else {
                val formula = mathBuf.toString().trim()
                if (formula.isNotEmpty()) {
                    segments += MarkdownSegment.Math(formula)
                }
                mathBuf.setLength(0)
                inMath = false
            }
            continue
        }
        if (inMath) {
            mathBuf.append(line).append('\n')
        } else {
            mdBuf.append(line).append('\n')
        }
    }

    if (inMath && mathBuf.isNotEmpty()) {
        // Unclosed $$ block — fall back to regular text
        mdBuf.append("$$\n").append(mathBuf)
    }
    flushMd()
    return if (segments.isEmpty()) listOf(MarkdownSegment.Text(raw)) else segments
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
    val isDark = cs.background.luminance() < 0.5f
    val systemUriHandler = LocalUriHandler.current
    val enableFileLinks = onOpenFileLink != null

    val processed = remember(markdown, enableFileLinks) {
        preprocessMarkdownFileLinks(markdown, enableFileLinks)
    }
    val segments = remember(processed) {
        splitDisplayMathSegments(processed)
    }

    val customUriHandler = remember(systemUriHandler, baseCwd, onOpenFileLink) {
        object : UriHandler {
            override fun openUri(uri: String) {
                val clean = uri.trim()
                if (clean.startsWith("http://", ignoreCase = true) || clean.startsWith("https://", ignoreCase = true)) {
                    runCatching { systemUriHandler.openUri(clean) }
                } else {
                    val fileLink = parseFileLinkTarget(clean, baseCwd)
                    if (fileLink != null) {
                        onOpenFileLink?.invoke(fileLink)
                    } else {
                        runCatching { systemUriHandler.openUri(clean) }
                    }
                }
            }
        }
    }

    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = cs.primary,
            fontWeight = FontWeight.Medium,
            textDecoration = TextDecoration.Underline,
        ),
    )

    val colors = markdownColor(
        text = cs.onSurface,
        codeBackground = cs.surfaceContainerLowest,
        inlineCodeBackground = cs.surfaceContainerHigh,
        dividerColor = cs.outlineVariant,
        tableBackground = cs.surfaceContainerLow,
    )

    val bodyStyle = MaterialTheme.typography.bodyMedium.copy(
        lineHeight = 22.sp,
        color = cs.onSurface,
    )

    val typography = markdownTypography(
        h1 = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, color = cs.onSurface),
        h2 = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold, color = cs.onSurface),
        h3 = MaterialTheme.typography.titleSmall.copy(fontSize = 15.5.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface),
        h4 = MaterialTheme.typography.titleSmall.copy(fontSize = 14.5.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface),
        h5 = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, color = cs.onSurface),
        h6 = MaterialTheme.typography.labelLarge.copy(color = cs.onSurfaceVariant),
        text = bodyStyle,
        paragraph = bodyStyle,
        ordered = bodyStyle,
        bullet = bodyStyle,
        list = bodyStyle,
        code = TextStyle(
            fontFamily = codeFontFamily,
            fontSize = 12.sp,
            lineHeight = 17.5.sp,
            color = cs.onSurface,
        ),
        inlineCode = TextStyle(
            fontFamily = codeFontFamily,
            fontSize = 12.5.sp,
            color = cs.primary,
        ),
        quote = MaterialTheme.typography.bodyMedium.copy(
            color = cs.onSurfaceVariant,
            fontStyle = FontStyle.Italic,
            lineHeight = 20.sp,
        ),
        textLink = linkStyles,
        table = MaterialTheme.typography.bodySmall.copy(
            color = cs.onSurface,
            lineHeight = 18.sp,
        ),
    )

    val padding = markdownPadding(
        block = 4.dp,
        list = 2.dp,
        listItemTop = 2.dp,
        listItemBottom = 2.dp,
        listIndent = 12.dp,
        codeBlock = PaddingValues(12.dp),
    )

    val components = markdownComponents(
        checkbox = { MarkdownCheckBox(it.content, it.node, it.typography.text) },
        table = { model ->
            ScrollableMarkdownTable(
                content = model.content,
                tableNode = model.node,
                style = model.typography.table,
            )
        },
        codeFence = { model ->
            MarkdownCodeFence(model.content, model.node, model.typography.code) { code, lang, _ ->
                RenderRichFenceBlock(
                    code = code,
                    language = lang,
                    codeFontFamily = codeFontFamily,
                    isDark = isDark,
                )
            }
        },
        codeBlock = { model ->
            MarkdownCodeBlock(model.content, model.node, model.typography.code) { code, lang, _ ->
                RenderRichFenceBlock(
                    code = code,
                    language = lang,
                    codeFontFamily = codeFontFamily,
                    isDark = isDark,
                )
            }
        },
    )

    CompositionLocalProvider(LocalUriHandler provides customUriHandler) {
        SelectionContainer(modifier = modifier) {
            if (segments.size == 1 && segments[0] is MarkdownSegment.Text) {
                val markdownState = rememberMarkdownState(
                    content = (segments[0] as MarkdownSegment.Text).markdown,
                    immediate = true,
                )
                Markdown(
                    markdownState = markdownState,
                    colors = colors,
                    typography = typography,
                    padding = padding,
                    imageTransformer = Coil3ImageTransformerImpl,
                    components = components,
                    modifier = Modifier.fillMaxWidth(),
                )
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    segments.forEach { seg ->
                        when (seg) {
                            is MarkdownSegment.Math -> LatexMathCard(latex = seg.latex)
                            is MarkdownSegment.Text -> {
                                val markdownState = rememberMarkdownState(
                                    content = seg.markdown,
                                    immediate = true,
                                )
                                Markdown(
                                    markdownState = markdownState,
                                    colors = colors,
                                    typography = typography,
                                    padding = padding,
                                    imageTransformer = Coil3ImageTransformerImpl,
                                    components = components,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RenderRichFenceBlock(
    code: String,
    language: String?,
    codeFontFamily: FontFamily,
    isDark: Boolean,
) {
    when (language?.trim()?.lowercase()) {
        "mermaid" -> MermaidDiagramCard(
            diagramSource = code,
            codeFontFamily = codeFontFamily,
            isDark = isDark,
        )
        "diff", "patch" -> DiffCodeCard(
            code = code,
            codeFontFamily = codeFontFamily,
            isDark = isDark,
        )
        "latex", "math", "tex" -> LatexMathCard(latex = code)
        else -> RichCodeBlockCard(
            code = code,
            language = language,
            codeFontFamily = codeFontFamily,
            isDark = isDark,
        )
    }
}
