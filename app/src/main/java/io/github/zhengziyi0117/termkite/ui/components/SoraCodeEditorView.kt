package io.github.zhengziyi0117.termkite.ui.components

import android.graphics.Typeface
import android.view.MotionEvent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.rosemoe.sora.lang.EmptyLanguage
import io.github.rosemoe.sora.lang.analysis.AnalyzeManager
import io.github.rosemoe.sora.lang.analysis.SimpleAnalyzeManager
import io.github.rosemoe.sora.lang.styling.MappedSpans
import io.github.rosemoe.sora.lang.styling.Styles
import io.github.rosemoe.sora.lang.styling.TextStyle
import io.github.rosemoe.sora.widget.CodeEditor
import io.github.rosemoe.sora.widget.EditorSearcher
import io.github.rosemoe.sora.widget.schemes.EditorColorScheme
import io.github.rosemoe.sora.widget.schemes.SchemeDarcula
import io.github.rosemoe.sora.widget.schemes.SchemeGitHub
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import java.io.File

@Stable
class SoraEditorController {
    internal var editor: CodeEditor? = null

    val isAttached: Boolean
        get() = editor != null

    /** Returns null when the underlying CodeEditor view is detached so callers never write accidental empty strings. */
    fun readTextOrNull(): String? = editor?.text?.toString()

    fun currentText(): String = editor?.text?.toString().orEmpty()

    fun setText(text: String) {
        editor?.setText(text)
    }

    fun undo() {
        editor?.let { if (it.canUndo()) it.undo() }
    }

    fun redo() {
        editor?.let { if (it.canRedo()) it.redo() }
    }

    fun canUndo(): Boolean = editor?.canUndo() == true

    fun canRedo(): Boolean = editor?.canRedo() == true
}

@Composable
fun rememberSoraEditorController(): SoraEditorController = remember { SoraEditorController() }

// Keep a drag inside Sora until the last finger lifts, even in a draggable bottom sheet.
internal fun editorDisallowInterceptRequest(actionMasked: Int): Boolean? = when (actionMasked) {
    MotionEvent.ACTION_DOWN -> true
    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> false
    else -> null
}

/**
 * Full-featured native code viewer & editor backed by Rosemoe Sora Editor (`0.23.7`).
 * Supports pinned line numbers, pinch-to-zoom font scaling, word wrap toggle, async syntax
 * highlighting across 35+ languages, jump-to-line selection, undo/redo, and inline search.
 */
@Composable
fun SoraCodeViewerEditor(
    text: String,
    fileNameOrLang: String?,
    editable: Boolean,
    wordWrap: Boolean,
    searchVisible: Boolean,
    onCloseSearch: () -> Unit,
    modifier: Modifier = Modifier,
    controller: SoraEditorController = rememberSoraEditorController(),
    targetStartLine: Int? = null,
    targetEndLine: Int? = null,
    terminalFontFamily: TerminalFontFamily = TerminalFontFamily.SYSTEM_MONO,
    customFontPath: String? = null,
    backgroundColor: Color = MaterialTheme.colorScheme.surfaceContainerLowest,
    initialTextSizeSp: Float = 12.5f,
) {
    val cs = MaterialTheme.colorScheme
    val isDark = backgroundColor.luminance() < 0.5f
    val context = LocalContext.current

    val typeface = remember(terminalFontFamily, customFontPath) {
        when (terminalFontFamily) {
            TerminalFontFamily.JETBRAINS_MONO -> runCatching {
                Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf")
            }.getOrElse { Typeface.MONOSPACE }
            TerminalFontFamily.CUSTOM -> customFontPath
                ?.takeIf { File(it).isFile }
                ?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
                ?: Typeface.MONOSPACE
            TerminalFontFamily.SYSTEM_MONO -> Typeface.MONOSPACE
        }
    }

    var searchQuery by remember { mutableStateOf("") }
    var matchCount by remember { mutableIntStateOf(0) }
    var matchIndex by remember { mutableIntStateOf(0) }
    var appliedTextKey by remember { mutableStateOf<String?>(null) }
    var jumpedKey by remember { mutableStateOf<String?>(null) }

    val colorScheme = remember(isDark, backgroundColor, cs.primary, cs.primaryContainer, cs.onSurface, cs.onSurfaceVariant) {
        buildTermKiteEditorScheme(
            isDark = isDark,
            bgArgb = backgroundColor.toArgb(),
            gutterBgArgb = backgroundColor.toArgb(),
            accentArgb = cs.primary.toArgb(),
            selectionBgArgb = cs.primaryContainer.copy(alpha = 0.55f).toArgb(),
            normalTextArgb = if (isDark) 0xFFE6E9F0.toInt() else 0xFF1A1E27.toInt(),
            lineNumArgb = if (isDark) 0xFF6B7489.toInt() else 0xFF8A94A8.toInt(),
        )
    }

    val language = remember(fileNameOrLang) {
        TermKiteSoraLanguage(fileNameOrLang)
    }

    LaunchedEffect(searchVisible, searchQuery) {
        val ed = controller.editor ?: return@LaunchedEffect
        if (!searchVisible || searchQuery.isEmpty()) {
            runCatching { ed.searcher.stopSearch() }
            matchCount = 0
            matchIndex = 0
        } else {
            runCatching {
                ed.searcher.search(
                    searchQuery,
                    EditorSearcher.SearchOptions(EditorSearcher.SearchOptions.TYPE_NORMAL, true),
                )
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { controller.editor?.release() }
            controller.editor = null
        }
    }

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AnimatedVisibility(visible = searchVisible) {
            Surface(
                shape = CircleShape,
                color = cs.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodySmall.copy(
                            color = cs.onSurface,
                            fontFamily = FontFamily.Monospace,
                        ),
                        cursorBrush = SolidColor(cs.primary),
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (searchQuery.isEmpty()) {
                                Text(
                                    stringResource(R.string.workspace_find_in_file),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                )
                            }
                            inner()
                        },
                    )
                    if (searchQuery.isNotEmpty() && matchCount > 0) {
                        Text(
                            text = "${(matchIndex + 1).coerceAtMost(matchCount)}/$matchCount",
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.sp,
                            color = cs.onSurfaceVariant,
                        )
                    }
                    IconButton(
                        onClick = {
                            val ed = controller.editor ?: return@IconButton
                            runCatching {
                                ed.searcher.gotoPrevious()
                                matchCount = ed.searcher.matchedPositionCount
                                matchIndex = ed.searcher.currentMatchedPositionIndex.coerceAtLeast(0)
                            }
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = stringResource(R.string.workspace_previous_result), modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            val ed = controller.editor ?: return@IconButton
                            runCatching {
                                ed.searcher.gotoNext()
                                matchCount = ed.searcher.matchedPositionCount
                                matchIndex = ed.searcher.currentMatchedPositionIndex.coerceAtLeast(0)
                            }
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = stringResource(R.string.workspace_next_result), modifier = Modifier.size(18.dp))
                    }
                    IconButton(
                        onClick = {
                            searchQuery = ""
                            onCloseSearch()
                        },
                        modifier = Modifier.size(30.dp),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.workspace_close_find), modifier = Modifier.size(16.dp))
                    }
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(16.dp),
            color = backgroundColor,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    CodeEditor(ctx).apply {
                        setOnTouchListener { view, event ->
                            editorDisallowInterceptRequest(event.actionMasked)?.let {
                                view.parent?.requestDisallowInterceptTouchEvent(it)
                            }
                            false
                        }
                        setColorScheme(colorScheme)
                        setEditorLanguage(language)
                        setTypefaceText(typeface)
                        setTypefaceLineNumber(typeface)
                        setTextSize(initialTextSizeSp)
                        setLineNumberEnabled(true)
                        setPinLineNumber(true)
                        setScalable(true)
                        setWordwrap(wordWrap)
                        setEditable(editable)
                        setHighlightCurrentLine(true)
                        setText(text)
                        appliedTextKey = text
                        controller.editor = this
                    }
                },
                update = { editor ->
                    controller.editor = editor
                    if (editor.colorScheme !== colorScheme) editor.setColorScheme(colorScheme)
                    if (editor.typefaceText != typeface) editor.setTypefaceText(typeface)
                    if (editor.typefaceLineNumber != typeface) editor.setTypefaceLineNumber(typeface)
                    editor.setWordwrap(wordWrap)
                    if (editor.getEditable() != editable) editor.setEditable(editable)
                    if (appliedTextKey != text && !editable) {
                        editor.setText(text)
                        appliedTextKey = text
                    }
                    val jumpToken = "$text:${targetStartLine}:${targetEndLine}"
                    if (targetStartLine != null && jumpedKey != jumpToken && editor.text.lineCount > 0) {
                        jumpedKey = jumpToken
                        val maxLine = (editor.text.lineCount - 1).coerceAtLeast(0)
                        val startIdx = (targetStartLine - 1).coerceIn(0, maxLine)
                        val endIdx = ((targetEndLine ?: targetStartLine) - 1).coerceIn(startIdx, maxLine)
                        editor.post {
                            runCatching {
                                editor.jumpToLine(startIdx)
                                val endCol = editor.text.getColumnCount(endIdx)
                                editor.setSelectionRegion(startIdx, 0, endIdx, endCol)
                            }
                        }
                    }
                },
            )
        }
    }
}

private fun buildTermKiteEditorScheme(
    isDark: Boolean,
    bgArgb: Int,
    gutterBgArgb: Int,
    accentArgb: Int,
    selectionBgArgb: Int,
    normalTextArgb: Int,
    lineNumArgb: Int,
): EditorColorScheme {
    val scheme: EditorColorScheme = if (isDark) SchemeDarcula() else SchemeGitHub()
    scheme.setColor(EditorColorScheme.WHOLE_BACKGROUND, bgArgb)
    scheme.setColor(EditorColorScheme.LINE_NUMBER_BACKGROUND, gutterBgArgb)
    scheme.setColor(EditorColorScheme.LINE_NUMBER, lineNumArgb)
    scheme.setColor(EditorColorScheme.LINE_NUMBER_CURRENT, accentArgb)
    scheme.setColor(EditorColorScheme.TEXT_NORMAL, normalTextArgb)
    scheme.setColor(EditorColorScheme.SELECTED_TEXT_BACKGROUND, selectionBgArgb)
    scheme.setColor(EditorColorScheme.CURRENT_LINE, if (isDark) 0xFF1B202C.toInt() else 0xFFEAF0FB.toInt())
    scheme.setColor(EditorColorScheme.SELECTION_INSERT, accentArgb)
    scheme.setColor(EditorColorScheme.SELECTION_HANDLE, accentArgb)
    scheme.setColor(EditorColorScheme.MATCHED_TEXT_BACKGROUND, if (isDark) 0x55F0A12E else 0x55F0A12E)
    if (isDark) {
        scheme.setColor(EditorColorScheme.KEYWORD, 0xFFFF7B72.toInt())
        scheme.setColor(EditorColorScheme.LITERAL, 0xFFA5D6FF.toInt())
        scheme.setColor(EditorColorScheme.COMMENT, 0xFF8B949E.toInt())
        scheme.setColor(EditorColorScheme.FUNCTION_NAME, 0xFF7EE787.toInt())
        scheme.setColor(EditorColorScheme.IDENTIFIER_VAR, 0xFF79C0FF.toInt())
        scheme.setColor(EditorColorScheme.ANNOTATION, 0xFFD2A8FF.toInt())
        scheme.setColor(EditorColorScheme.OPERATOR, 0xFFF2CC60.toInt())
        scheme.setColor(EditorColorScheme.HTML_TAG, 0xFF7EE787.toInt())
        scheme.setColor(EditorColorScheme.ATTRIBUTE_NAME, 0xFF79C0FF.toInt())
        scheme.setColor(EditorColorScheme.PROBLEM_ERROR, 0xFFFF6B7D.toInt())
    } else {
        scheme.setColor(EditorColorScheme.KEYWORD, 0xFFCF222E.toInt())
        scheme.setColor(EditorColorScheme.LITERAL, 0xFF0A3069.toInt())
        scheme.setColor(EditorColorScheme.COMMENT, 0xFF6E7781.toInt())
        scheme.setColor(EditorColorScheme.FUNCTION_NAME, 0xFF116329.toInt())
        scheme.setColor(EditorColorScheme.IDENTIFIER_VAR, 0xFF0550AE.toInt())
        scheme.setColor(EditorColorScheme.ANNOTATION, 0xFF8250DF.toInt())
        scheme.setColor(EditorColorScheme.OPERATOR, 0xFF953800.toInt())
        scheme.setColor(EditorColorScheme.HTML_TAG, 0xFF116329.toInt())
        scheme.setColor(EditorColorScheme.ATTRIBUTE_NAME, 0xFF0550AE.toInt())
        scheme.setColor(EditorColorScheme.PROBLEM_ERROR, 0xFFCF222E.toInt())
    }
    return scheme
}

/**
 * Lightweight, crash-proof async syntax highlighter for Sora Editor supporting 35+ languages
 * (Kotlin, Rust, Java, Python, TS/JS, Go, C/C++, Shell, JSON, YAML, TOML, SQL, HTML/XML, Diff, Markdown).
 */
private class TermKiteSoraLanguage(fileNameOrLang: String?) : EmptyLanguage() {
    private val langToken: String = run {
        val raw = fileNameOrLang?.trim()?.lowercase().orEmpty()
        val name = raw.substringAfterLast('/')
        when {
            name == "dockerfile" || name.startsWith("dockerfile.") -> "dockerfile"
            name.contains('.') -> name.substringAfterLast('.')
            else -> name
        }
    }

    private val analyzer = TermKiteSyntaxAnalyzer(langToken)

    override fun getAnalyzeManager(): AnalyzeManager = analyzer
}

private class TermKiteSyntaxAnalyzer(private val lang: String) : SimpleAnalyzeManager<Unit>() {
    override fun analyze(text: StringBuilder, delegate: Delegate<Unit>): Styles {
        val styles = Styles()
        val lineCount = text.count { it == '\n' } + 1
        val spans = MappedSpans.Builder(lineCount)
        val raw = text.toString()

        // Guard very large files (> 400k chars) for instant frame performance
        if (raw.length > 400_000) {
            spans.determine(lineCount)
            spans.addNormalIfNull()
            styles.spans = spans.build()
            styles.finishBuilding()
            return styles
        }

        val lines = raw.split('\n')
        var inBlockComment = false

        val isHashCommentLang = lang in setOf(
            "py", "python", "sh", "bash", "zsh", "fish", "shell", "yaml", "yml",
            "toml", "rb", "ruby", "pl", "perl", "dockerfile", "ini", "conf", "cfg", "env", "properties",
        )
        val isSlashCommentLang = lang in setOf(
            "kt", "kts", "kotlin", "rs", "rust", "java", "js", "jsx", "ts", "tsx", "mjs", "cjs",
            "go", "c", "h", "cpp", "cc", "hpp", "cs", "swift", "dart", "php", "css", "scss", "gradle",
        )
        val isSqlLang = lang == "sql"
        val isDiffLang = lang == "diff" || lang == "patch"
        val isXmlLang = lang in setOf("xml", "html", "htm", "svg")
        val isConfigLang = lang in setOf("json", "jsonl", "yaml", "yml", "toml", "ini", "conf", "cfg", "env", "properties")
        val isMarkdownLang = lang in setOf("md", "markdown", "mdx")
        val keywords = keywordsFor(lang)

        for (lineIdx in lines.indices) {
            if (delegate.isCancelled) break
            val line = lines[lineIdx]
            if (line.isEmpty()) {
                spans.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                continue
            }

            if (isDiffLang) {
                val colorId = when {
                    line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") -> EditorColorScheme.IDENTIFIER_VAR
                    line.startsWith("@@") -> EditorColorScheme.ANNOTATION
                    line.startsWith("+") -> EditorColorScheme.FUNCTION_NAME
                    line.startsWith("-") -> EditorColorScheme.PROBLEM_ERROR
                    else -> EditorColorScheme.TEXT_NORMAL
                }
                spans.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(colorId))
                continue
            }

            if (isMarkdownLang) {
                val trimmed = line.trimStart()
                val colorId = when {
                    trimmed.startsWith("#") -> EditorColorScheme.IDENTIFIER_VAR
                    trimmed.startsWith("```") || trimmed.startsWith("~~~") -> EditorColorScheme.ANNOTATION
                    trimmed.startsWith(">") -> EditorColorScheme.COMMENT
                    trimmed.startsWith("- ") || trimmed.startsWith("* ") -> EditorColorScheme.OPERATOR
                    else -> EditorColorScheme.TEXT_NORMAL
                }
                spans.addIfNeeded(lineIdx, 0, TextStyle.makeStyle(colorId))
                continue
            }

            var i = 0
            val n = line.length
            while (i < n) {
                if (inBlockComment) {
                    val closeIdx = line.indexOf("*/", i)
                    if (closeIdx >= 0) {
                        spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                        i = closeIdx + 2
                        inBlockComment = false
                    } else {
                        spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                        break
                    }
                    continue
                }

                val ch = line[i]
                // Comments
                if (isSlashCommentLang && ch == '/' && i + 1 < n && line[i + 1] == '/') {
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                    break
                }
                if (isSlashCommentLang && ch == '/' && i + 1 < n && line[i + 1] == '*') {
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                    val closeIdx = line.indexOf("*/", i + 2)
                    if (closeIdx >= 0) {
                        i = closeIdx + 2
                    } else {
                        inBlockComment = true
                        break
                    }
                    continue
                }
                if (isHashCommentLang && ch == '#' && (i == 0 || line[i - 1].isWhitespace())) {
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                    break
                }
                if (isSqlLang && ch == '-' && i + 1 < n && line[i + 1] == '-') {
                    spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.COMMENT))
                    break
                }

                // Strings
                if (ch == '"' || ch == '\'' || ch == '`') {
                    val quote = ch
                    val start = i
                    i++
                    while (i < n) {
                        if (line[i] == '\\' && i + 1 < n) {
                            i += 2
                        } else if (line[i] == quote) {
                            i++
                            break
                        } else {
                            i++
                        }
                    }
                    val isJsonKey = (lang == "json" || lang == "jsonl") && quote == '"' &&
                        line.substring(i).trimStart().startsWith(":")
                    val colorId = if (isJsonKey) EditorColorScheme.IDENTIFIER_VAR else EditorColorScheme.LITERAL
                    spans.addIfNeeded(lineIdx, start, TextStyle.makeStyle(colorId))
                    continue
                }

                // Annotations / decorators
                if (ch == '@' && i + 1 < n && (line[i + 1].isLetter() || line[i + 1] == '_')) {
                    val start = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '_')) i++
                    spans.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.ANNOTATION))
                    continue
                }

                // XML/HTML tags
                if (isXmlLang && ch == '<') {
                    val start = i
                    i++
                    if (i < n && line[i] == '/') i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '_' || line[i] == ':' || line[i] == '-')) i++
                    spans.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.HTML_TAG))
                    continue
                }

                // Numbers
                if (ch.isDigit() && (i == 0 || !line[i - 1].isLetterOrDigit() && line[i - 1] != '_')) {
                    val start = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '.' || line[i] == '_')) i++
                    spans.addIfNeeded(lineIdx, start, TextStyle.makeStyle(EditorColorScheme.OPERATOR))
                    continue
                }

                // Identifiers / Keywords / Keys
                if (ch.isLetter() || ch == '_') {
                    val start = i
                    i++
                    while (i < n && (line[i].isLetterOrDigit() || line[i] == '_' || (isConfigLang && (line[i] == '-' || line[i] == '.')))) {
                        i++
                    }
                    val word = line.substring(start, i)
                    val nextNonSpace = run {
                        var j = i
                        while (j < n && line[j] == ' ') j++
                        if (j < n) line[j] else '\u0000'
                    }
                    val colorId = when {
                        isConfigLang && (nextNonSpace == ':' || nextNonSpace == '=') -> EditorColorScheme.IDENTIFIER_VAR
                        word in keywords || (isSqlLang && word.uppercase() in SQL_KEYWORDS) -> EditorColorScheme.KEYWORD
                        isXmlLang && nextNonSpace == '=' -> EditorColorScheme.ATTRIBUTE_NAME
                        nextNonSpace == '(' -> EditorColorScheme.FUNCTION_NAME
                        word[0].isUpperCase() && word.any { it.isLowerCase() } -> EditorColorScheme.ANNOTATION
                        else -> EditorColorScheme.TEXT_NORMAL
                    }
                    spans.addIfNeeded(lineIdx, start, TextStyle.makeStyle(colorId))
                    continue
                }

                // Default character
                spans.addIfNeeded(lineIdx, i, TextStyle.makeStyle(EditorColorScheme.TEXT_NORMAL))
                i++
            }
        }

        spans.determine(lines.size.coerceAtLeast(1))
        spans.addNormalIfNull()
        styles.spans = spans.build()
        styles.finishBuilding()
        return styles
    }

    companion object {
        private val COMMON_KEYWORDS = setOf(
            "if", "else", "for", "while", "do", "switch", "case", "default", "break", "continue",
            "return", "try", "catch", "finally", "throw", "new", "class", "interface", "enum",
            "struct", "public", "private", "protected", "static", "final", "const", "void",
            "true", "false", "null", "import", "export", "from", "package", "this", "super",
        )
        private val KOTLIN_KEYWORDS = COMMON_KEYWORDS + setOf(
            "fun", "val", "var", "object", "data", "sealed", "override", "suspend", "inline",
            "internal", "open", "abstract", "companion", "when", "is", "in", "as", "by", "init",
            "lateinit", "typealias", "expect", "actual", "operator", "infix", "tailrec",
        )
        private val RUST_KEYWORDS = setOf(
            "fn", "let", "mut", "pub", "struct", "enum", "impl", "trait", "for", "in", "while",
            "loop", "if", "else", "match", "return", "break", "continue", "use", "mod", "crate",
            "self", "Self", "super", "where", "async", "await", "move", "ref", "type", "const",
            "static", "unsafe", "extern", "as", "true", "false", "Some", "None", "Ok", "Err",
        )
        private val PYTHON_KEYWORDS = setOf(
            "def", "class", "if", "elif", "else", "for", "while", "in", "not", "and", "or", "is",
            "return", "yield", "import", "from", "as", "with", "try", "except", "finally", "raise",
            "pass", "break", "continue", "lambda", "async", "await", "True", "False", "None", "self",
        )
        private val JS_TS_KEYWORDS = COMMON_KEYWORDS + setOf(
            "function", "let", "var", "async", "await", "type", "extends", "implements", "typeof",
            "instanceof", "undefined", "readonly", "keyof", "declare", "namespace", "of",
        )
        private val GO_KEYWORDS = setOf(
            "func", "var", "const", "type", "struct", "interface", "package", "import", "return",
            "if", "else", "for", "range", "switch", "case", "default", "go", "defer", "chan",
            "select", "map", "make", "new", "nil", "true", "false", "break", "continue",
        )
        private val SHELL_KEYWORDS = setOf(
            "if", "then", "else", "elif", "fi", "for", "in", "do", "done", "while", "case", "esac",
            "function", "local", "export", "return", "exit", "echo", "printf", "set", "unset", "true", "false",
        )
        private val DOCKER_KEYWORDS = setOf(
            "FROM", "RUN", "CMD", "LABEL", "EXPOSE", "ENV", "ADD", "COPY", "ENTRYPOINT",
            "VOLUME", "USER", "WORKDIR", "ARG", "HEALTHCHECK", "SHELL",
        )
        private val SQL_KEYWORDS = setOf(
            "SELECT", "FROM", "WHERE", "INSERT", "INTO", "VALUES", "UPDATE", "SET", "DELETE",
            "CREATE", "TABLE", "ALTER", "DROP", "INDEX", "JOIN", "LEFT", "RIGHT", "INNER", "OUTER",
            "ON", "GROUP", "BY", "ORDER", "ASC", "DESC", "LIMIT", "OFFSET", "HAVING", "UNION",
            "ALL", "AS", "AND", "OR", "NOT", "IN", "IS", "NULL", "PRIMARY", "KEY", "DEFAULT",
            "DISTINCT", "CASE", "WHEN", "THEN", "ELSE", "END", "COUNT", "SUM", "AVG", "MIN", "MAX",
        )

        private fun keywordsFor(lang: String): Set<String> = when (lang) {
            "kt", "kts", "kotlin", "gradle" -> KOTLIN_KEYWORDS
            "rs", "rust" -> RUST_KEYWORDS
            "py", "python" -> PYTHON_KEYWORDS
            "js", "jsx", "ts", "tsx", "mjs", "cjs" -> JS_TS_KEYWORDS
            "go" -> GO_KEYWORDS
            "sh", "bash", "zsh", "fish", "shell" -> SHELL_KEYWORDS
            "dockerfile" -> DOCKER_KEYWORDS
            "json", "jsonl", "yaml", "yml", "toml" -> setOf("true", "false", "null", "True", "False", "None")
            else -> COMMON_KEYWORDS
        }
    }
}
