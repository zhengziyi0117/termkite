package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import dev.snipme.highlights.Highlights
import dev.snipme.highlights.model.BoldHighlight
import dev.snipme.highlights.model.ColorHighlight
import dev.snipme.highlights.model.SyntaxLanguage
import dev.snipme.highlights.model.SyntaxThemes

private const val MAX_HIGHLIGHT_CHARS = 120_000

/**
 * Maps a Markdown code fence language tag or filename/extension to [SyntaxLanguage].
 */
fun detectSyntaxLanguage(hintOrPath: String?): SyntaxLanguage {
    val raw = hintOrPath?.trim()?.lowercase().orEmpty()
    if (raw.isEmpty()) return SyntaxLanguage.DEFAULT
    val token = if (raw.contains('.')) raw.substringAfterLast('.') else raw
    return when (token) {
        "kt", "kts", "kotlin" -> SyntaxLanguage.KOTLIN
        "rs", "rust" -> SyntaxLanguage.RUST
        "py", "python" -> SyntaxLanguage.PYTHON
        "ts", "tsx", "typescript" -> SyntaxLanguage.TYPESCRIPT
        "js", "jsx", "mjs", "cjs", "javascript", "json", "jsonl" -> SyntaxLanguage.JAVASCRIPT
        "go", "golang" -> SyntaxLanguage.GO
        "java" -> SyntaxLanguage.JAVA
        "c", "h" -> SyntaxLanguage.C
        "cpp", "cc", "cxx", "hpp", "c++" -> SyntaxLanguage.CPP
        "sh", "bash", "zsh", "shell", "fish" -> SyntaxLanguage.SHELL
        "swift" -> SyntaxLanguage.SWIFT
        "cs", "csharp" -> SyntaxLanguage.CSHARP
        "php" -> SyntaxLanguage.PHP
        "rb", "ruby" -> SyntaxLanguage.RUBY
        "dart" -> SyntaxLanguage.DART
        "pl", "perl" -> SyntaxLanguage.PERL
        else -> runCatching { SyntaxLanguage.getByName(token) }.getOrNull() ?: SyntaxLanguage.DEFAULT
    }
}

/**
 * Highlights a code snippet into an [AnnotatedString] using `dev.snipme:highlights`.
 */
fun highlightCodeToAnnotatedString(
    code: String,
    languageHint: String?,
    isDark: Boolean,
): AnnotatedString {
    if (code.isEmpty() || code.length > MAX_HIGHLIGHT_CHARS) {
        return AnnotatedString(code)
    }
    return runCatching {
        val result = Highlights.Builder()
            .code(code)
            .language(detectSyntaxLanguage(languageHint))
            .theme(SyntaxThemes.atom(darkMode = isDark))
            .build()
        val highlightedCode = result.getCode()
        val len = highlightedCode.length
        buildAnnotatedString {
            append(highlightedCode)
            result.getHighlights().forEach { h ->
                val start = h.location.start.coerceIn(0, len)
                val end = h.location.end.coerceIn(start, len)
                if (end > start) {
                    when (h) {
                        is ColorHighlight -> addStyle(
                            SpanStyle(color = Color(h.rgb).copy(alpha = 1f)),
                            start = start,
                            end = end,
                        )
                        is BoldHighlight -> addStyle(
                            SpanStyle(fontWeight = FontWeight.Bold),
                            start = start,
                            end = end,
                        )
                    }
                }
            }
        }
    }.getOrElse { AnnotatedString(code) }
}

/**
 * Splits a full-file highlighted [AnnotatedString] into per-line [AnnotatedString] slices
 * so line-numbered LazyColumn code viewers preserve multi-line block comments and strings.
 */
fun highlightCodeLines(
    code: String,
    languageHint: String?,
    isDark: Boolean,
): List<AnnotatedString> {
    if (code.isEmpty()) return listOf(AnnotatedString(""))
    val annotated = highlightCodeToAnnotatedString(code, languageHint, isDark)
    val raw = annotated.text
    val lines = ArrayList<AnnotatedString>(raw.count { it == '\n' } + 1)
    var lineStart = 0
    for (i in raw.indices) {
        if (raw[i] == '\n') {
            val lineEnd = if (i > lineStart && raw[i - 1] == '\r') i - 1 else i
            lines.add(annotated.subSequence(lineStart, lineEnd))
            lineStart = i + 1
        }
    }
    val tailEnd = if (raw.length > lineStart && raw[raw.length - 1] == '\r') raw.length - 1 else raw.length
    lines.add(annotated.subSequence(lineStart, tailEnd))
    return lines
}

/**
 * Estimates maximum display column width across lines (double-width for non-ASCII runes).
 */
fun maxWeightedColumns(text: String): Int {
    var maxCols = 0
    var curCols = 0
    for (ch in text) {
        if (ch == '\n') {
            if (curCols > maxCols) maxCols = curCols
            curCols = 0
        } else if (ch != '\r') {
            curCols += if (ch.code > 0x7F) 2 else 1
        }
    }
    if (curCols > maxCols) maxCols = curCols
    return maxCols
}
