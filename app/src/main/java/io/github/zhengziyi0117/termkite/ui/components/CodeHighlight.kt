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
        "js", "jsx", "mjs", "cjs", "javascript" -> SyntaxLanguage.JAVASCRIPT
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

private fun normalizedLangToken(hintOrPath: String?): String {
    val raw = hintOrPath?.trim()?.lowercase().orEmpty()
    if (raw.isEmpty()) return ""
    val name = raw.substringAfterLast('/')
    if (name == "dockerfile" || name.startsWith("dockerfile.")) return "dockerfile"
    if (name == "makefile") return "makefile"
    return if (name.contains('.')) name.substringAfterLast('.') else name
}

private val CONFIG_DATA_TOKENS = setOf(
    "json", "jsonl", "yaml", "yml", "toml", "ini", "cfg", "conf", "env", "properties",
    "xml", "html", "htm", "svg", "css", "scss", "sql", "dockerfile", "md", "markdown", "mdx",
    "sh", "bash", "zsh", "shell", "fish",
)

private val JSON_KEY_REGEX = Regex(""""(?:\\.|[^"\\])*"(?=\s*:)""")
private val STRING_REGEX = Regex(""""(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'""")
private val NUMBER_REGEX = Regex("""\b-?(?:0x[0-9a-fA-F]+|\d+(?:\.\d+)?)\b""")
private val BOOL_NULL_REGEX = Regex("""\b(?:true|false|null|none|yes|no)\b""", RegexOption.IGNORE_CASE)
private val YAML_KEY_REGEX = Regex("""(?m)^(\s*-?\s*)([A-Za-z0-9_.-]+)(\s*:)""")
private val TOML_SECTION_REGEX = Regex("""(?m)^\s*\[+[^\]]+\]+""")
private val HASH_COMMENT_REGEX = Regex("""(?m)(?:^|\s)#[^\n]*""")
private val SHELL_KEYWORD_REGEX = Regex(
    """\b(?:if|then|else|elif|fi|for|in|do|done|while|until|case|esac|function|local|export|unset|return|exit|set|shift|trap|eval|exec|source|sudo|cd|ls|cat|grep|rg|sed|awk|find|xargs|head|tail|curl|wget|git|gh|cargo|rustc|gradle|gradlew|npm|pnpm|yarn|python3?|pip|docker|kubectl|ssh|scp|rsync|chmod|chown|mkdir|rm|cp|mv|ln|tar|unzip|zip|echo|printf|test|true|false|herdr|hc|adb|sdkmanager)\b""",
)
private val SHELL_VAR_REGEX = Regex("""\$\{[^}]+\}|\$[A-Za-z_][A-Za-z0-9_]*|\$[0-9?#@*]""")
private val SHELL_FLAG_REGEX = Regex("""(?<=^|\s)--?[A-Za-z0-9][A-Za-z0-9_.-]*""")
private val SHELL_OP_REGEX = Regex("""&&|\|\||2>&1|>>|<<|\||;|>|<""")
private val TERM_ERR_REGEX = Regex("""(?i)\b(?:error(?:\[[^\]]+\])?|failed|failure|fatal|panic|exception|unhandled|denied|refused)\b""")
private val TERM_WARN_REGEX = Regex("""(?i)\b(?:warning|warn|deprecated|skipped)\b""")
private val TERM_OK_REGEX = Regex("""(?i)\b(?:ok|passed|success|successful|succeeded|done|finished)\b|✓|✔""")
private val TERM_PATH_REGEX = Regex("""(?:^|[\s(])((?:~|/)?[\w./-]+\.(?:kt|kts|rs|java|py|ts|tsx|js|jsx|go|c|cpp|h|hpp|json|jsonl|yaml|yml|toml|xml|md|sh|sql|gradle)(?::\d+(?::\d+)?)?)""")
private val SQL_KEYWORD_REGEX = Regex(
    """\b(?:SELECT|FROM|WHERE|INSERT|INTO|VALUES|UPDATE|SET|DELETE|CREATE|TABLE|ALTER|DROP|INDEX|JOIN|LEFT|RIGHT|INNER|OUTER|ON|GROUP|BY|ORDER|ASC|DESC|LIMIT|OFFSET|HAVING|UNION|ALL|AS|AND|OR|NOT|IN|IS|NULL|PRIMARY|KEY|FOREIGN|REFERENCES|DEFAULT|UNIQUE|DISTINCT|CASE|WHEN|THEN|ELSE|END|COUNT|SUM|AVG|MIN|MAX)\b""",
    RegexOption.IGNORE_CASE,
)
private val SQL_COMMENT_REGEX = Regex("""(?m)--[^\n]*""")
private val XML_TAG_REGEX = Regex("""</?[A-Za-z_][\w:.-]*|/?>""")
private val XML_ATTR_REGEX = Regex("""\b[A-Za-z_:][\w:.-]*(?=\s*=)""")
private val XML_COMMENT_REGEX = Regex("""<!--[\s\S]*?-->""")
private val DOCKER_KW_REGEX = Regex(
    """(?m)^\s*(?:FROM|RUN|CMD|LABEL|EXPOSE|ENV|ADD|COPY|ENTRYPOINT|VOLUME|USER|WORKDIR|ARG|ONBUILD|STOPSIGNAL|HEALTHCHECK|SHELL)\b""",
    RegexOption.IGNORE_CASE,
)
private val MD_HEADING_REGEX = Regex("""(?m)^#{1,6}\s+[^\n]*""")
private val MD_CODE_REGEX = Regex("""`[^`\n]+`""")

private fun highlightStructuredFormat(
    code: String,
    token: String,
    isDark: Boolean,
): AnnotatedString {
    val keyColor = if (isDark) Color(0xFF79C0FF) else Color(0xFF0550AE)
    val stringColor = if (isDark) Color(0xFFA5D6FF) else Color(0xFF0A3069)
    val numberColor = if (isDark) Color(0xFFF2CC60) else Color(0xFF953800)
    val keywordColor = if (isDark) Color(0xFFFF7B72) else Color(0xFFCF222E)
    val commentColor = if (isDark) Color(0xFF8B949E) else Color(0xFF6E7781)
    val tagColor = if (isDark) Color(0xFF7EE787) else Color(0xFF116329)
    val sectionColor = if (isDark) Color(0xFFD2A8FF) else Color(0xFF8250DF)

    return buildAnnotatedString {
        append(code)
        when (token) {
            "json", "jsonl" -> {
                STRING_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = stringColor), it.range.first, it.range.last + 1)
                }
                JSON_KEY_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = keyColor, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
                }
                NUMBER_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = numberColor), it.range.first, it.range.last + 1)
                }
                BOOL_NULL_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
                }
            }

            "yaml", "yml", "toml", "ini", "cfg", "conf", "env", "properties" -> {
                STRING_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = stringColor), it.range.first, it.range.last + 1)
                }
                NUMBER_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = numberColor), it.range.first, it.range.last + 1)
                }
                BOOL_NULL_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = keywordColor), it.range.first, it.range.last + 1)
                }
                YAML_KEY_REGEX.findAll(code).forEach { m ->
                    val g = m.groups[2] ?: return@forEach
                    addStyle(SpanStyle(color = keyColor, fontWeight = FontWeight.Medium), g.range.first, g.range.last + 1)
                }
                TOML_SECTION_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = sectionColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
                }
                HASH_COMMENT_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = commentColor), it.range.first, it.range.last + 1)
                }
            }

            "sql" -> {
                NUMBER_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = numberColor), it.range.first, it.range.last + 1)
                }
                SQL_KEYWORD_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
                }
                STRING_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = stringColor), it.range.first, it.range.last + 1)
                }
                SQL_COMMENT_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = commentColor), it.range.first, it.range.last + 1)
                }
            }

            "xml", "html", "htm", "svg" -> {
                XML_TAG_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
                }
                XML_ATTR_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = keyColor), it.range.first, it.range.last + 1)
                }
                STRING_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = stringColor), it.range.first, it.range.last + 1)
                }
                XML_COMMENT_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = commentColor), it.range.first, it.range.last + 1)
                }
            }

            "css", "scss" -> {
                NUMBER_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = numberColor), it.range.first, it.range.last + 1)
                }
                YAML_KEY_REGEX.findAll(code).forEach { m ->
                    val g = m.groups[2] ?: return@forEach
                    addStyle(SpanStyle(color = keyColor), g.range.first, g.range.last + 1)
                }
                STRING_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = stringColor), it.range.first, it.range.last + 1)
                }
            }

            "dockerfile" -> {
                DOCKER_KW_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.Bold), it.range.first, it.range.last + 1)
                }
                STRING_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = stringColor), it.range.first, it.range.last + 1)
                }
                HASH_COMMENT_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = commentColor), it.range.first, it.range.last + 1)
                }
            }

            "md", "markdown", "mdx" -> {
                MD_HEADING_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = keyColor, fontWeight = FontWeight.Bold), it.range.first, it.range.last + 1)
                }
                MD_CODE_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = sectionColor), it.range.first, it.range.last + 1)
                }
            }

            "sh", "bash", "zsh", "shell", "fish" -> {
                SHELL_OP_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
                }
                SHELL_KEYWORD_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = tagColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
                }
                SHELL_FLAG_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = numberColor), it.range.first, it.range.last + 1)
                }
                SHELL_VAR_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = sectionColor, fontWeight = FontWeight.Medium), it.range.first, it.range.last + 1)
                }
                STRING_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = stringColor), it.range.first, it.range.last + 1)
                }
                HASH_COMMENT_REGEX.findAll(code).forEach {
                    addStyle(SpanStyle(color = commentColor), it.range.first, it.range.last + 1)
                }
            }
        }
    }
}

/**
 * Highlights command/tool terminal stdout with semantic colors for errors, warnings, success markers,
 * file paths with line numbers, and inline diff markers.
 */
fun highlightTerminalOutput(
    output: String,
    isDark: Boolean,
): AnnotatedString {
    if (output.isEmpty() || output.length > MAX_HIGHLIGHT_CHARS) {
        return AnnotatedString(output)
    }
    val errColor = if (isDark) Color(0xFFFF7B72) else Color(0xFFCF222E)
    val warnColor = if (isDark) Color(0xFFF2CC60) else Color(0xFF9A6700)
    val okColor = if (isDark) Color(0xFF7EE787) else Color(0xFF116329)
    val pathColor = if (isDark) Color(0xFF79C0FF) else Color(0xFF0550AE)
    val hunkColor = if (isDark) Color(0xFFD2A8FF) else Color(0xFF8250DF)

    return buildAnnotatedString {
        append(output)
        var lineStart = 0
        for (i in 0..output.length) {
            if (i == output.length || output[i] == '\n') {
                if (i > lineStart) {
                    val line = output.substring(lineStart, i)
                    when {
                        line.startsWith("@@") -> addStyle(
                            SpanStyle(color = hunkColor, fontWeight = FontWeight.Medium),
                            lineStart,
                            i,
                        )
                        line.startsWith("+") && !line.startsWith("+++") -> addStyle(
                            SpanStyle(color = okColor),
                            lineStart,
                            i,
                        )
                        line.startsWith("-") && !line.startsWith("---") -> addStyle(
                            SpanStyle(color = errColor),
                            lineStart,
                            i,
                        )
                    }
                }
                lineStart = i + 1
            }
        }
        TERM_PATH_REGEX.findAll(output).forEach { m ->
            val g = m.groups[1] ?: return@forEach
            addStyle(SpanStyle(color = pathColor), g.range.first, g.range.last + 1)
        }
        TERM_OK_REGEX.findAll(output).forEach {
            addStyle(SpanStyle(color = okColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
        }
        TERM_WARN_REGEX.findAll(output).forEach {
            addStyle(SpanStyle(color = warnColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
        }
        TERM_ERR_REGEX.findAll(output).forEach {
            addStyle(SpanStyle(color = errColor, fontWeight = FontWeight.SemiBold), it.range.first, it.range.last + 1)
        }
    }
}

/**
 * Highlights a code snippet into an [AnnotatedString] using `dev.snipme:highlights` for programming
 * languages and dedicated structured highlighters for JSON, YAML, TOML, SQL, HTML/XML, CSS, Dockerfile, and Markdown.
 */
fun highlightCodeToAnnotatedString(
    code: String,
    languageHint: String?,
    isDark: Boolean,
): AnnotatedString {
    if (code.isEmpty() || code.length > MAX_HIGHLIGHT_CHARS) {
        return AnnotatedString(code)
    }
    val token = normalizedLangToken(languageHint)
    if (token in CONFIG_DATA_TOKENS) {
        return runCatching { highlightStructuredFormat(code, token, isDark) }
            .getOrElse { AnnotatedString(code) }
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
 * so line-numbered viewers preserve multi-line block comments and strings.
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
