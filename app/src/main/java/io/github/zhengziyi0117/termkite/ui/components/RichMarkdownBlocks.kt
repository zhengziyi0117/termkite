package io.github.zhengziyi0117.termkite.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.Canvas
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import java.io.ByteArrayInputStream
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Difference
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WrapText
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.mikepenz.markdown.compose.elements.MarkdownTableBasicText
import io.github.zhengziyi0117.termkite.ui.theme.SemanticColors
import org.intellij.markdown.ast.ASTNode
import org.intellij.markdown.ast.getTextInNode
import org.intellij.markdown.flavours.gfm.GFMElementTypes
import org.intellij.markdown.flavours.gfm.GFMTokenTypes
import androidx.compose.ui.platform.LocalResources
import io.github.zhengziyi0117.termkite.R
import ru.noties.jlatexmath.JLatexMathDrawable

private const val COLLAPSE_LINE_THRESHOLD = 26
private const val COLLAPSED_PREVIEW_LINES = 14

/**
 * Upgraded code fence card:
 * - Language badge + line count
 * - Line number gutter for multi-line snippets
 * - Auto-collapsible long blocks (> 26 lines) so chat stays scannable
 * - One-tap Copy + Fullscreen Sora Editor inspection (with search & pinch-zoom)
 */
@Composable
fun RichCodeBlockCard(
    code: String,
    language: String?,
    codeFontFamily: FontFamily,
    isDark: Boolean,
    startLineNumber: Int = 1,
    headerLabel: String? = null,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }
    var showFullscreen by remember { mutableStateOf(false) }

    val highlightedLines = remember(code, language, isDark) {
        highlightCodeLines(code, language, isDark)
    }
    val totalLines = highlightedLines.size
    val isLong = totalLines > COLLAPSE_LINE_THRESHOLD
    var expanded by remember(code) { mutableStateOf(!isLong) }
    val visibleLines = if (expanded || !isLong) highlightedLines else highlightedLines.take(COLLAPSED_PREVIEW_LINES)
    val showLineNumbers = totalLines >= 3 || startLineNumber > 1
    val maxDisplayedLine = startLineNumber + totalLines - 1
    val lineNumWidth = when {
        maxDisplayedLine >= 1000 -> 34.dp
        maxDisplayedLine >= 100 -> 28.dp
        else -> 22.dp
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.surfaceContainerLow.copy(alpha = 0.65f))
                    .padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = headerLabel?.takeIf { it.isNotBlank() } ?: language?.takeIf { it.isNotBlank() } ?: "code",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    fontSize = 11.sp,
                    color = cs.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (totalLines > 1) {
                    Text(
                        text = if (startLineNumber > 1) {
                            "L$startLineNumber–${startLineNumber + totalLines - 1}"
                        } else {
                            localized.getString(R.string.ai_lines, totalLines)
                        },
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.5.sp,
                        color = cs.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { showFullscreen = true },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = localized.getString(R.string.ai_open_full_screen),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = localized.getString(R.string.ai_copy_code),
                        tint = if (copied) SemanticColors.Emerald else cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    visibleLines.forEachIndexed { idx, lineAnnotated ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (showLineNumbers) {
                                Text(
                                    text = (startLineNumber + idx).toString(),
                                    fontFamily = codeFontFamily,
                                    fontSize = 10.5.sp,
                                    lineHeight = 17.5.sp,
                                    color = cs.onSurfaceVariant.copy(alpha = 0.5f),
                                    modifier = Modifier.width(lineNumWidth),
                                )
                            }
                            Text(
                                text = lineAnnotated,
                                fontFamily = codeFontFamily,
                                fontSize = 12.sp,
                                lineHeight = 17.5.sp,
                                color = cs.onSurface,
                                softWrap = false,
                            )
                        }
                    }
                }
            }

            if (isLong) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.surfaceContainerLow.copy(alpha = 0.7f))
                        .clickable { expanded = !expanded }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (expanded) localized.getString(R.string.ai_collapse_code) else localized.getString(R.string.ai_show_all_lines, totalLines),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary,
                        )
                    }
                }
            }
        }
    }

    if (showFullscreen) {
        FullscreenCodeDialog(
            title = language?.takeIf { it.isNotBlank() } ?: localized.getString(R.string.ai_code),
            code = code,
            language = language,
            onDismiss = { showFullscreen = false },
        )
    }
}

/**
 * GitHub-style semantic Diff card for `diff` / `patch` fenced code blocks.
 */
@Composable
fun DiffCodeCard(
    code: String,
    codeFontFamily: FontFamily,
    isDark: Boolean,
    headerLabel: String? = null,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var copied by remember(code) { mutableStateOf(false) }

    val lines = remember(code) { code.trimEnd('\n').split('\n') }
    val addedCount = remember(lines) { lines.count { it.startsWith("+") && !it.startsWith("+++") } }
    val removedCount = remember(lines) { lines.count { it.startsWith("-") && !it.startsWith("---") } }
    val isLong = lines.size > COLLAPSE_LINE_THRESHOLD
    var expanded by remember(code) { mutableStateOf(!isLong) }
    val visibleLines = if (expanded || !isLong) lines else lines.take(COLLAPSED_PREVIEW_LINES)

    val addBg = if (isDark) SemanticColors.EmeraldDarkBg.copy(alpha = 0.72f) else SemanticColors.EmeraldLightBg.copy(alpha = 0.85f)
    val delBg = if (isDark) SemanticColors.CoralDarkBg.copy(alpha = 0.72f) else SemanticColors.CoralLightBg.copy(alpha = 0.85f)
    val hunkBg = if (isDark) SemanticColors.IndigoDarkBg.copy(alpha = 0.65f) else SemanticColors.IndigoLightBg.copy(alpha = 0.8f)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.surfaceContainerLow.copy(alpha = 0.7f))
                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.Difference,
                    contentDescription = null,
                    tint = cs.primary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = headerLabel?.takeIf { it.isNotBlank() } ?: "diff",
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 11.sp,
                    color = cs.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (addedCount > 0) {
                    Text(
                        text = "+$addedCount",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = SemanticColors.Emerald,
                    )
                }
                if (removedCount > 0) {
                    Text(
                        text = "-$removedCount",
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                        color = SemanticColors.Coral,
                    )
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(code))
                        copied = true
                    },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = localized.getString(R.string.ai_copy_diff),
                        tint = if (copied) SemanticColors.Emerald else cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(vertical = 4.dp),
            ) {
                Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                    visibleLines.forEach { line ->
                        val (bg, fg, weight) = when {
                            line.startsWith("+++") || line.startsWith("---") || line.startsWith("diff ") ->
                                Triple(Color.Transparent, cs.primary, FontWeight.SemiBold)
                            line.startsWith("@@") ->
                                Triple(hunkBg, SemanticColors.Indigo, FontWeight.Medium)
                            line.startsWith("+") ->
                                Triple(addBg, if (isDark) Color(0xFF9DF0C8) else Color(0xFF0A5C36), FontWeight.Normal)
                            line.startsWith("-") ->
                                Triple(delBg, if (isDark) Color(0xFFFFB4BE) else Color(0xFF9E1C2E), FontWeight.Normal)
                            else ->
                                Triple(Color.Transparent, cs.onSurface.copy(alpha = 0.85f), FontWeight.Normal)
                        }
                        Text(
                            text = line.ifEmpty { " " },
                            fontFamily = codeFontFamily,
                            fontWeight = weight,
                            fontSize = 11.5.sp,
                            lineHeight = 17.5.sp,
                            color = fg,
                            softWrap = false,
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(bg)
                                .padding(horizontal = 10.dp, vertical = 1.dp),
                        )
                    }
                }
            }

            if (isLong) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(cs.surfaceContainerLow.copy(alpha = 0.7f))
                        .clickable { expanded = !expanded }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = null,
                            tint = cs.primary,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = if (expanded) localized.getString(R.string.ai_collapse_changes) else localized.getString(R.string.ai_show_all_lines_92aa7c, lines.size),
                            style = MaterialTheme.typography.labelSmall,
                            color = cs.primary,
                        )
                    }
                }
            }
        }
    }
}

/**
 * Offline interactive Mermaid diagram card backed by bundled `assets/web/mermaid.min.js`.
 * Supports diagram/source toggle, auto-measured SVG height, copy, and fullscreen pinch-zoom dialog.
 */
@Composable
fun MermaidDiagramCard(
    diagramSource: String,
    codeFontFamily: FontFamily,
    isDark: Boolean,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var copied by remember(diagramSource) { mutableStateOf(false) }
    var showSource by remember(diagramSource) { mutableStateOf(false) }
    var showFullscreen by remember { mutableStateOf(false) }
    var measuredHeightDp by remember(diagramSource) { mutableIntStateOf(220) }

    val bgHex = remember(cs.surfaceContainerLowest) {
        String.format("#%06X", 0xFFFFFF and cs.surfaceContainerLowest.toArgb())
    }
    val fgHex = remember(cs.onSurface) {
        String.format("#%06X", 0xFFFFFF and cs.onSurface.toArgb())
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLowest,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cs.surfaceContainerLow.copy(alpha = 0.7f))
                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    Icons.Rounded.AccountTree,
                    contentDescription = null,
                    tint = cs.tertiary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = "Mermaid",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = cs.onSurface,
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { showSource = !showSource },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = if (showSource) Icons.Rounded.AccountTree else Icons.Rounded.Code,
                        contentDescription = if (showSource) localized.getString(R.string.ai_view_diagram) else localized.getString(R.string.ai_view_source),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
                IconButton(
                    onClick = { showFullscreen = true },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OpenInFull,
                        contentDescription = localized.getString(R.string.ai_zoom_full_screen),
                        tint = cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(diagramSource))
                        copied = true
                    },
                    modifier = Modifier.size(28.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = localized.getString(R.string.ai_copy_source),
                        tint = if (copied) SemanticColors.Emerald else cs.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }

            if (showSource) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(12.dp),
                ) {
                    Text(
                        text = diagramSource,
                        fontFamily = codeFontFamily,
                        fontSize = 11.5.sp,
                        lineHeight = 17.sp,
                        color = cs.onSurface,
                    )
                }
            } else {
                MermaidWebView(
                    source = diagramSource,
                    isDark = isDark,
                    bgHex = bgHex,
                    fgHex = fgHex,
                    interactiveZoom = false,
                    onHeightMeasured = { h -> measuredHeightDp = h.coerceIn(120, 520) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(measuredHeightDp.dp),
                )
            }
        }
    }

    if (showFullscreen) {
        Dialog(
            onDismissRequest = { showFullscreen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                color = cs.background,
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(Icons.Rounded.AccountTree, contentDescription = null, tint = cs.tertiary, modifier = Modifier.size(18.dp))
                            Text(localized.getString(R.string.ai_mermaid_diagram_pinch_to_zoom), style = MaterialTheme.typography.titleMedium)
                        }
                        ExpressiveIconButton(
                            icon = Icons.Rounded.Close,
                            contentDescription = localized.getString(R.string.ai_close),
                            onClick = { showFullscreen = false },
                        )
                    }
                    MermaidWebView(
                        source = diagramSource,
                        isDark = isDark,
                        bgHex = bgHex,
                        fgHex = fgHex,
                        interactiveZoom = true,
                        onHeightMeasured = {},
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MermaidWebView(
    source: String,
    isDark: Boolean,
    bgHex: String,
    fgHex: String,
    interactiveZoom: Boolean,
    onHeightMeasured: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val html = remember(source, isDark, bgHex, fgHex) {
        val escaped = source
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val themeName = if (isDark) "dark" else "default"
        """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=5.0, user-scalable=${if (interactiveZoom) "yes" else "no"}"/>
          <style>
            html, body {
              margin: 0; padding: 10px;
              background: $bgHex;
              color: $fgHex;
              font-family: sans-serif;
              overflow-x: auto;
            }
            .mermaid {
              display: flex;
              justify-content: center;
            }
            .mermaid svg {
              max-width: ${if (interactiveZoom) "none" else "100%"};
              height: auto;
            }
            pre.fallback {
              font-family: monospace;
              font-size: 12px;
              white-space: pre-wrap;
              color: $fgHex;
            }
          </style>
          <script src="https://appassets.androidplatform.net/assets/web/mermaid.min.js"></script>
        </head>
        <body>
          <div class="mermaid" id="diagram">$escaped</div>
          <script>
            (function() {
              function showSafeFallback() {
                var el = document.getElementById('diagram');
                if (!el) return;
                var raw = el.textContent || '';
                var pre = document.createElement('pre');
                pre.className = 'fallback';
                pre.textContent = raw;
                el.replaceChildren(pre);
              }
              try {
                mermaid.initialize({
                  startOnLoad: false,
                  theme: '$themeName',
                  securityLevel: 'strict',
                  fontFamily: 'sans-serif'
                });
                mermaid.run({ nodes: [document.getElementById('diagram')] }).then(function() {
                  setTimeout(function() {
                    var h = Math.ceil(document.body.scrollHeight);
                    if (window.TermKiteMermaid && h > 0) {
                      window.TermKiteMermaid.onHeight(h);
                    }
                  }, 60);
                }).catch(function() {
                  showSafeFallback();
                });
              } catch (e) {
                showSafeFallback();
              }
            })();
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    var lastLoadedHtml by remember { mutableStateOf("") }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            val assetLoader = WebViewAssetLoader.Builder()
                .setDomain("appassets.androidplatform.net")
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(ctx))
                .build()
            WebView(ctx).apply {
                setBackgroundColor(android.graphics.Color.TRANSPARENT)
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                @Suppress("DEPRECATION")
                settings.allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                settings.allowUniversalAccessFromFileURLs = false
                settings.domStorageEnabled = false
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.builtInZoomControls = interactiveZoom
                settings.displayZoomControls = false
                settings.useWideViewPort = interactiveZoom
                settings.loadWithOverviewMode = interactiveZoom
                webViewClient = object : WebViewClient() {
                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): WebResourceResponse {
                        val url = request?.url
                        if (url != null &&
                            url.scheme == "https" &&
                            url.host == "appassets.androidplatform.net" &&
                            url.path?.startsWith("/assets/web/") == true
                        ) {
                            assetLoader.shouldInterceptRequest(url)?.let { return it }
                        }
                        return WebResourceResponse(
                            "text/plain",
                            "utf-8",
                            403,
                            "Forbidden",
                            emptyMap(),
                            ByteArrayInputStream(ByteArray(0)),
                        )
                    }

                    override fun shouldOverrideUrlLoading(
                        view: WebView?,
                        request: WebResourceRequest?,
                    ): Boolean = true
                }
                addJavascriptInterface(
                    object {
                        @JavascriptInterface
                        fun onHeight(px: Int) {
                            post { onHeightMeasured(px) }
                        }
                    },
                    "TermKiteMermaid",
                )
            }
        },
        update = { webView ->
            if (lastLoadedHtml != html) {
                lastLoadedHtml = html
                webView.loadDataWithBaseURL(
                    "https://appassets.androidplatform.net/assets/web/",
                    html,
                    "text/html",
                    "UTF-8",
                    null,
                )
            }
        },
    )
}

/**
 * Native LaTeX math block renderer powered by `ru.noties:jlatexmath-android:0.2.0`.
 * Renders `$$...$$` and `latex`/`math` fences directly onto a crisp Bitmap without WebView overhead.
 */
@Composable
fun LatexMathCard(
    latex: String,
    modifier: Modifier = Modifier,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val clipboard = LocalClipboardManager.current
    var copied by remember(latex) { mutableStateOf(false) }

    val textSizePx = with(density) { 17.sp.toPx() }
    val textColorArgb = cs.onSurface.toArgb()

    val renderedBitmap = remember(latex, textSizePx, textColorArgb) {
        renderLatexToBitmap(latex.trim(), textSizePx, textColorArgb)
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLow,
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 10.dp, end = 6.dp, top = 4.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.Functions,
                        contentDescription = null,
                        tint = cs.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = "LaTeX",
                        style = MaterialTheme.typography.labelSmall,
                        color = cs.onSurfaceVariant,
                    )
                }
                IconButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(latex.trim()))
                        copied = true
                    },
                    modifier = Modifier.size(26.dp),
                ) {
                    Icon(
                        imageVector = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = localized.getString(R.string.ai_copy_formula),
                        tint = if (copied) SemanticColors.Emerald else cs.onSurfaceVariant,
                        modifier = Modifier.size(13.dp),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (renderedBitmap != null) {
                    val bmpDpWidth = with(density) { renderedBitmap.width.toDp() }
                    val bmpDpHeight = with(density) { renderedBitmap.height.toDp() }
                    Image(
                        bitmap = renderedBitmap.asImageBitmap(),
                        contentDescription = localized.getString(R.string.ai_math_formula),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .width(bmpDpWidth)
                            .height(bmpDpHeight),
                    )
                } else {
                    Text(
                        text = latex.trim(),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        color = cs.onSurface,
                    )
                }
            }
        }
    }
}

private fun renderLatexToBitmap(formula: String, textSizePx: Float, colorArgb: Int): Bitmap? {
    if (formula.isBlank()) return null
    return runCatching {
        val drawable = JLatexMathDrawable.builder(formula)
            .textSize(textSizePx)
            .color(colorArgb)
            .padding(8)
            .align(JLatexMathDrawable.ALIGN_LEFT)
            .build()
        val w = drawable.intrinsicWidth.coerceIn(1, 2400)
        val h = drawable.intrinsicHeight.coerceIn(1, 1400)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        drawable.setBounds(0, 0, w, h)
        drawable.draw(canvas)
        bmp
    }.getOrNull()
}

/**
 * Horizontally-scrollable GFM Markdown table renderer with smart auto-sized columns,
 * distinct tonal header, subtle zebra rows, and full inline Markdown formatting in cells.
 */
@Composable
fun ScrollableMarkdownTable(
    content: String,
    tableNode: ASTNode,
    style: TextStyle,
) {
    val cs = MaterialTheme.colorScheme
    val headerNode = remember(tableNode) {
        tableNode.children.firstOrNull { it.type == GFMElementTypes.HEADER }
    }
    val rowNodes = remember(tableNode) {
        tableNode.children.filter { it.type == GFMElementTypes.ROW }
    }
    val headerCells = remember(headerNode) {
        headerNode?.children?.filter { it.type == GFMTokenTypes.CELL }.orEmpty()
    }
    val bodyRows = remember(rowNodes) {
        rowNodes.map { r -> r.children.filter { it.type == GFMTokenTypes.CELL } }
    }
    val colCount = remember(headerCells, bodyRows) {
        maxOf(headerCells.size, bodyRows.maxOfOrNull { it.size } ?: 0)
    }
    if (colCount == 0) return

    val colWidths: List<Dp> = remember(content, headerCells, bodyRows, colCount) {
        List(colCount) { col ->
            var maxWeighted = 6
            fun measure(node: ASTNode?) {
                val raw = node?.getTextInNode(content)?.toString()?.trim().orEmpty()
                // Approximate rendered length stripping markdown link URLs
                val clean = raw.replace(Regex("""\[([^\]]+)]\([^)]+\)"""), "$1")
                var w = 0
                for (ch in clean) w += if (ch.code > 0x7F) 2 else 1
                if (w > maxWeighted) maxWeighted = w
            }
            measure(headerCells.getOrNull(col))
            bodyRows.forEach { row -> measure(row.getOrNull(col)) }
            (maxWeighted * 7.2f + 26f).coerceIn(84f, 220f).dp
        }
    }

    val headerStyle = style.copy(fontWeight = FontWeight.SemiBold, color = cs.onSurface)

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = cs.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Column(modifier = Modifier.width(IntrinsicSize.Max)) {
                if (headerCells.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(cs.surfaceContainerHigh),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (c in 0 until colCount) {
                            Box(
                                modifier = Modifier
                                    .width(colWidths[c])
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                headerCells.getOrNull(c)?.let { cell ->
                                    MarkdownTableBasicText(content, cell, headerStyle)
                                }
                            }
                        }
                    }
                }

                bodyRows.forEachIndexed { rowIdx, cells ->
                    if (rowIdx > 0 || headerCells.isNotEmpty()) {
                        HorizontalDivider(color = cs.outlineVariant.copy(alpha = 0.45f), thickness = 0.5.dp)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (rowIdx % 2 == 1) cs.surfaceContainerLowest.copy(alpha = 0.55f) else Color.Transparent,
                            ),
                        verticalAlignment = Alignment.Top,
                    ) {
                        for (c in 0 until colCount) {
                            Box(
                                modifier = Modifier
                                    .width(colWidths[c])
                                    .padding(horizontal = 10.dp, vertical = 7.dp),
                            ) {
                                cells.getOrNull(c)?.let { cell ->
                                    MarkdownTableBasicText(content, cell, style)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Fullscreen Sora Editor code reader modal for inspecting long code snippets from chat.
 */
@Composable
internal fun FullscreenCodeDialog(
    title: String,
    code: String,
    language: String?,
    onDismiss: () -> Unit,
) {
    val localized = LocalResources.current
    val cs = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current
    var copied by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var wordWrap by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            color = cs.background,
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = cs.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(start = 4.dp),
                    )
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Search,
                        contentDescription = localized.getString(R.string.ai_find),
                        containerColor = if (searchOpen) cs.secondaryContainer else Color.Transparent,
                        contentColor = if (searchOpen) cs.onSecondaryContainer else cs.onSurfaceVariant,
                        size = 36.dp,
                        onClick = { searchOpen = !searchOpen },
                    )
                    ExpressiveIconButton(
                        icon = Icons.Rounded.WrapText,
                        contentDescription = localized.getString(R.string.ai_word_wrap),
                        containerColor = if (wordWrap) cs.secondaryContainer else Color.Transparent,
                        contentColor = if (wordWrap) cs.onSecondaryContainer else cs.onSurfaceVariant,
                        size = 36.dp,
                        onClick = { wordWrap = !wordWrap },
                    )
                    ExpressiveIconButton(
                        icon = if (copied) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                        contentDescription = localized.getString(R.string.ai_copy),
                        contentColor = if (copied) SemanticColors.Emerald else cs.onSurfaceVariant,
                        size = 36.dp,
                        onClick = {
                            clipboard.setText(AnnotatedString(code))
                            copied = true
                        },
                    )
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = localized.getString(R.string.ai_close),
                        size = 36.dp,
                        onClick = onDismiss,
                    )
                }

                SoraCodeViewerEditor(
                    text = code,
                    fileNameOrLang = language,
                    editable = false,
                    wordWrap = wordWrap,
                    searchVisible = searchOpen,
                    onCloseSearch = { searchOpen = false },
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                )
            }
        }
    }
}
