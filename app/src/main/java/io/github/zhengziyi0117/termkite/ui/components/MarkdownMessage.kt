package io.github.zhengziyi0117.termkite.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private sealed interface MdBlock {
    data class TextBlock(val lines: List<String>) : MdBlock
    data class CodeBlock(val lang: String, val code: String) : MdBlock
}

@Composable
fun MarkdownMessage(
    markdown: String,
    codeFontFamily: FontFamily = FontFamily.Monospace,
    modifier: Modifier = Modifier,
) {
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    val blocks = remember(markdown) { parseMarkdownBlocks(markdown) }

    SelectionContainer(modifier = modifier) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            blocks.forEach { block ->
                when (block) {
                    is MdBlock.CodeBlock -> {
                        var copied by remember(block.code) { mutableStateOf(false) }
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = cs.surfaceContainerLowest,
                            border = BorderStroke(1.dp, cs.outlineVariant),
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
                                            contentDescription = "Copy code",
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
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            block.lines.forEach { rawLine ->
                                val line = rawLine.trimEnd()
                                when {
                                    line.startsWith("### ") -> Text(
                                        text = renderInlineMarkdown(line.removePrefix("### "), cs.surfaceContainerHigh, cs.primary),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = cs.onSurface,
                                    )
                                    line.startsWith("## ") -> Text(
                                        text = renderInlineMarkdown(line.removePrefix("## "), cs.surfaceContainerHigh, cs.primary),
                                        style = MaterialTheme.typography.titleMedium,
                                        color = cs.onSurface,
                                    )
                                    line.startsWith("# ") -> Text(
                                        text = renderInlineMarkdown(line.removePrefix("# "), cs.surfaceContainerHigh, cs.primary),
                                        style = MaterialTheme.typography.titleLarge,
                                        color = cs.onSurface,
                                    )
                                    line.startsWith("- ") || line.startsWith("* ") -> {
                                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            Text("•", color = cs.primary, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = renderInlineMarkdown(line.drop(2), cs.surfaceContainerHigh, cs.primary),
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = cs.onSurface,
                                                lineHeight = 21.sp,
                                            )
                                        }
                                    }
                                    line.isNotBlank() -> Text(
                                        text = renderInlineMarkdown(line, cs.surfaceContainerHigh, cs.primary),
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

private fun renderInlineMarkdown(
    text: String,
    codeBg: Color,
    codeFg: Color,
): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                withStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        background = codeBg,
                        color = codeFg,
                    ),
                ) {
                    append(" ${text.substring(i + 1, end)} ")
                }
                i = end + 1
                continue
            }
        }
        if (i + 1 < text.length && text[i] == '*' && text[i + 1] == '*') {
            val end = text.indexOf("**", i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(text.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }
        append(text[i])
        i++
    }
}
