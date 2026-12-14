package io.github.zhengziyi0117.termkite.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.util.TypedValue
import android.view.GestureDetector
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.CursorStyle
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import io.github.zhengziyi0117.termkite.nativecore.TerminalSnapshotDto
import io.github.zhengziyi0117.termkite.ui.theme.TerminalTheme
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt

class TerminalCanvasView(context: Context) : View(context) {
    var sessionId: Long = -1L
        set(value) {
            if (field != value) {
                field = value
                lastGeneration = 0L
                snapshot = null
                scrollbackLines = 0
                notifyGridSize()
                invalidate()
            }
        }

    var terminalTheme: TerminalTheme = TerminalThemes.all.first()
        set(value) {
            field = value
            invalidate()
        }

    var cursorStyle: CursorStyle = CursorStyle.BAR
        set(value) {
            field = value
            invalidate()
        }

    var ctrlSticky: Boolean = false
    var altSticky: Boolean = false
    var onConsumeModifiers: (() -> Unit)? = null
    var onPinchFontSize: ((Float) -> Unit)? = null

    private var snapshot: TerminalSnapshotDto? = null
    @Volatile
    private var lastGeneration: Long = 0L
    private var fontSizeSp: Float = 13.5f
    private var lineHeightMultiplier: Float = 1.25f
    private var baseTypeface: Typeface = Typeface.MONOSPACE
    private var boldTypeface: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
    private var italicTypeface: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC)
    private var boldItalicTypeface: Typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD_ITALIC)

    private var cellWidth: Float = 20f
    private var cellHeight: Float = 40f
    private var baselineOffset: Float = 30f
    private var currentRows: Int = 0
    private var currentCols: Int = 0
    private var lastResizedSessionId: Long = -1L
    private var scrollbackLines: Int = 0
    private var scrollAccumulatorPx: Float = 0f

    private val padH = dp(8f)
    private val padV = dp(6f)

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        typeface = Typeface.MONOSPACE
    }
    private val bgPaint = Paint()
    private val cursorPaint = Paint()
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val scaleDetector = ScaleGestureDetector(
        context,
        object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                val next = (fontSizeSp * detector.scaleFactor).coerceIn(9.5f, 24f)
                if (kotlin.math.abs(next - fontSizeSp) >= 0.25f) {
                    onPinchFontSize?.invoke(next)
                }
                return true
            }
        },
    )

    private val gestureDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent): Boolean = true

            override fun onSingleTapUp(e: MotionEvent): Boolean {
                requestFocus()
                showKeyboard()
                return true
            }

            override fun onScroll(
                e1: MotionEvent?,
                e2: MotionEvent,
                distanceX: Float,
                distanceY: Float,
            ): Boolean {
                if (sessionId <= 0L) return false
                scrollAccumulatorPx += distanceY
                val step = max(12f, cellHeight)
                val deltaLines = (scrollAccumulatorPx / step).toInt()
                if (deltaLines != 0) {
                    scrollAccumulatorPx -= deltaLines * step
                    // Drag down (negative distanceY) -> scroll further back into history.
                    val nextOffset = (scrollbackLines - deltaLines).coerceIn(0, 2000)
                    if (nextOffset != scrollbackLines) {
                        scrollbackLines = nextOffset
                        RustBridge.setScrollback(sessionId, scrollbackLines)
                        pollNow()
                    }
                }
                return true
            }
        },
    )

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        updateTypography(TerminalFontFamily.JETBRAINS_MONO, null, 13.5f, 1.25f)
    }

    fun updateTypography(
        family: TerminalFontFamily,
        customFontPath: String?,
        sizeSp: Float,
        lineHeight: Float,
    ) {
        val loaded = when (family) {
            TerminalFontFamily.JETBRAINS_MONO -> runCatching {
                Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf")
            }.getOrElse { Typeface.MONOSPACE }
            TerminalFontFamily.CUSTOM -> customFontPath
                ?.takeIf { File(it).isFile }
                ?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
                ?: Typeface.MONOSPACE
            TerminalFontFamily.SYSTEM_MONO -> Typeface.MONOSPACE
        }

        fontSizeSp = sizeSp
        lineHeightMultiplier = lineHeight.coerceIn(1.05f, 1.6f)
        baseTypeface = loaded
        boldTypeface = Typeface.create(loaded, Typeface.BOLD)
        italicTypeface = Typeface.create(loaded, Typeface.ITALIC)
        boldItalicTypeface = Typeface.create(loaded, Typeface.BOLD_ITALIC)

        textPaint.typeface = baseTypeface
        textPaint.textSize = TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_SP,
            fontSizeSp,
            resources.displayMetrics,
        )
        val fm = textPaint.fontMetrics
        cellWidth = max(6f, textPaint.measureText("M"))
        val rawHeight = fm.descent - fm.ascent
        cellHeight = max(12f, rawHeight * lineHeightMultiplier)
        baselineOffset = -fm.ascent + (cellHeight - rawHeight) * 0.5f

        notifyGridSize()
        invalidate()
    }

    fun currentGeneration(): Long = lastGeneration

    fun applySnapshot(expectedSessionId: Long, next: TerminalSnapshotDto) {
        if (sessionId != expectedSessionId) return
        if (next.generation == lastGeneration) return
        lastGeneration = next.generation
        snapshot = next
        scrollbackLines = next.scrollbackOffset
        invalidate()
    }

    fun pollNow() {
        val id = sessionId
        if (id <= 0L) return
        val next = RustBridge.pollSnapshot(id, lastGeneration) ?: return
        applySnapshot(id, next)
    }

    fun showKeyboard() {
        isFocusable = true
        isFocusableInTouchMode = true
        requestFocus()
        post {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.restartInput(this)
            imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    fun hideKeyboard() {
        val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        notifyGridSize()
    }

    private fun notifyGridSize() {
        if (width <= 0 || height <= 0 || cellWidth <= 0f || cellHeight <= 0f) return
        val usableW = max(1f, width - padH * 2)
        val usableH = max(1f, height - padV * 2)
        val cols = floor(usableW / cellWidth).toInt().coerceIn(20, 260)
        val rows = floor(usableH / cellHeight).toInt().coerceIn(6, 160)
        val id = sessionId
        if (rows != currentRows || cols != currentCols || id != lastResizedSessionId) {
            currentRows = rows
            currentCols = cols
            if (id > 0L) {
                lastResizedSessionId = id
                RustBridge.resize(id, rows, cols)
            }
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        scaleDetector.onTouchEvent(event)
        if (!scaleDetector.isInProgress) {
            gestureDetector.onTouchEvent(event)
        }
        return true
    }

    override fun onCheckIsTextEditor(): Boolean = true

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        // Full IME compatibility for Gboard, Sogou, Baidu, HyperOS/MIUI, Huawei & AOSP default keyboards.
        outAttrs.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or EditorInfo.IME_ACTION_NONE
        val composingBuffer = SpannableStringBuilder()
        return object : BaseInputConnection(this, true) {
            override fun getEditable(): Editable = composingBuffer

            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                // Flush any committed characters directly to the remote PTY and reset IME buffer.
                super.commitText(text, newCursorPosition)
                val committed = composingBuffer.toString()
                composingBuffer.clear()
                if (committed.isNotEmpty() && sessionId > 0L) {
                    sendModifiedString(committed)
                }
                return true
            }

            override fun finishComposingText(): Boolean {
                val res = super.finishComposingText()
                val remaining = composingBuffer.toString()
                composingBuffer.clear()
                if (remaining.isNotEmpty() && sessionId > 0L) {
                    sendModifiedString(remaining)
                }
                return res
            }

            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
                if (composingBuffer.isNotEmpty()) {
                    return super.deleteSurroundingText(beforeLength, afterLength)
                }
                if (sessionId > 0L && beforeLength > 0) {
                    val bytes = ByteArray(beforeLength) { 0x7F }
                    RustBridge.sendInput(sessionId, bytes)
                }
                return true
            }

            override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
                return deleteSurroundingText(beforeLength, afterLength)
            }

            override fun performEditorAction(editorAction: Int): Boolean {
                if (sessionId > 0L) {
                    val remaining = composingBuffer.toString()
                    composingBuffer.clear()
                    if (remaining.isNotEmpty()) {
                        sendModifiedString(remaining)
                    }
                    RustBridge.sendInput(sessionId, byteArrayOf('\r'.code.toByte()))
                }
                return true
            }

            override fun sendKeyEvent(event: KeyEvent): Boolean {
                if (event.action == KeyEvent.ACTION_MULTIPLE && !event.characters.isNullOrEmpty()) {
                    if (sessionId > 0L) sendModifiedString(event.characters)
                    return true
                }
                if (event.action == KeyEvent.ACTION_DOWN) {
                    if (event.keyCode == KeyEvent.KEYCODE_DEL && composingBuffer.isNotEmpty()) {
                        composingBuffer.delete(composingBuffer.length - 1, composingBuffer.length)
                        return true
                    }
                    if (composingBuffer.isNotEmpty() &&
                        (event.keyCode == KeyEvent.KEYCODE_ENTER || event.keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
                    ) {
                        val remaining = composingBuffer.toString()
                        composingBuffer.clear()
                        if (sessionId > 0L) sendModifiedString(remaining)
                    }
                    handleKeyDown(event)
                }
                return true
            }
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (handleKeyDown(event)) return true
        return super.onKeyDown(keyCode, event)
    }

    private fun handleKeyDown(event: KeyEvent): Boolean {
        if (sessionId <= 0L) return false
        val seq: ByteArray? = when (event.keyCode) {
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> byteArrayOf('\r'.code.toByte())
            KeyEvent.KEYCODE_DEL -> byteArrayOf(0x7F)
            KeyEvent.KEYCODE_FORWARD_DEL -> "\u001b[3~".toByteArray()
            KeyEvent.KEYCODE_TAB -> byteArrayOf('\t'.code.toByte())
            KeyEvent.KEYCODE_ESCAPE -> byteArrayOf(0x1B)
            KeyEvent.KEYCODE_DPAD_UP -> "\u001b[A".toByteArray()
            KeyEvent.KEYCODE_DPAD_DOWN -> "\u001b[B".toByteArray()
            KeyEvent.KEYCODE_DPAD_RIGHT -> "\u001b[C".toByteArray()
            KeyEvent.KEYCODE_DPAD_LEFT -> "\u001b[D".toByteArray()
            KeyEvent.KEYCODE_MOVE_HOME -> "\u001b[H".toByteArray()
            KeyEvent.KEYCODE_MOVE_END -> "\u001b[F".toByteArray()
            KeyEvent.KEYCODE_PAGE_UP -> "\u001b[5~".toByteArray()
            KeyEvent.KEYCODE_PAGE_DOWN -> "\u001b[6~".toByteArray()
            else -> {
                val unicode = event.unicodeChar
                if (unicode > 0) {
                    val ch = unicode.toChar().toString()
                    sendModifiedString(ch, event.isCtrlPressed, event.isAltPressed)
                    return true
                }
                null
            }
        }
        if (seq != null) {
            RustBridge.sendInput(sessionId, seq)
            return true
        }
        return false
    }

    private fun sendModifiedString(
        text: String,
        hwCtrl: Boolean = false,
        hwAlt: Boolean = false,
    ) {
        val useCtrl = ctrlSticky || hwCtrl
        val useAlt = altSticky || hwAlt
        if (text.length == 1 && (useCtrl || useAlt)) {
            val c = text[0]
            val out = mutableListOf<Byte>()
            if (useAlt) out.add(0x1B)
            if (useCtrl) {
                val upper = c.uppercaseChar().code
                if (upper in 64..95) {
                    out.add((upper - 64).toByte())
                } else {
                    out.addAll(text.toByteArray(Charsets.UTF_8).toList())
                }
            } else {
                out.addAll(text.toByteArray(Charsets.UTF_8).toList())
            }
            RustBridge.sendInput(sessionId, out.toByteArray())
            if (ctrlSticky || altSticky) onConsumeModifiers?.invoke()
            return
        }
        RustBridge.sendText(sessionId, text)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val theme = terminalTheme
        canvas.drawColor(theme.background)
        val snap = snapshot ?: return

        for (rowIdx in snap.lines.indices) {
            val yTop = padV + rowIdx * cellHeight
            val yBase = yTop + baselineOffset
            if (yTop > height) break

            val rowSpans = snap.lines[rowIdx]
            for (span in rowSpans) {
                val flags = span.flags
                val inverse = (flags and 8) != 0
                val bold = (flags and 1) != 0
                val italic = (flags and 2) != 0
                val underline = (flags and 4) != 0

                var fg = TerminalThemes.resolveColor(span.fg, theme.foreground, theme)
                var bg = TerminalThemes.resolveColor(span.bg, theme.background, theme)
                if (inverse) {
                    val tmp = fg
                    fg = bg
                    bg = tmp
                }

                val xLeft = padH + span.col * cellWidth
                val visualCols = estimateCols(span.text)
                val spanW = visualCols * cellWidth

                if (bg != theme.background) {
                    bgPaint.color = bg
                    canvas.drawRect(xLeft, yTop, xLeft + spanW, yTop + cellHeight, bgPaint)
                }

                textPaint.color = fg
                textPaint.typeface = when {
                    bold && italic -> boldItalicTypeface
                    bold -> boldTypeface
                    italic -> italicTypeface
                    else -> baseTypeface
                }

                if (span.text.isNotEmpty()) {
                    if (visualCols == span.text.length && !containsNonBmpOrWide(span.text)) {
                        // Fast path for pure narrow ASCII spans: single Canvas drawText call.
                        canvas.drawText(span.text, xLeft, yBase, textPaint)
                    } else {
                        // Exact cell-grid placement for coalesced CJK / wide-glyph spans.
                        var curCol = span.col
                        var idx = 0
                        val len = span.text.length
                        while (idx < len) {
                            val cp = span.text.codePointAt(idx)
                            val count = Character.charCount(cp)
                            val wCols = if (isWideCodePoint(cp)) 2 else 1
                            canvas.drawText(span.text, idx, idx + count, padH + curCol * cellWidth, yBase, textPaint)
                            curCol += wCols
                            idx += count
                        }
                    }
                }

                if (underline) {
                    linePaint.color = fg
                    linePaint.strokeWidth = max(1.5f, cellHeight * 0.06f)
                    val uy = yBase + cellHeight * 0.12f
                    canvas.drawLine(xLeft, uy, xLeft + spanW, uy, linePaint)
                }
            }
        }

        if (snap.cursorVisible && snap.cursorRow in 0 until snap.rows) {
            val cx = padH + snap.cursorCol * cellWidth
            val cy = padV + snap.cursorRow * cellHeight
            cursorPaint.color = theme.cursor
            when (cursorStyle) {
                CursorStyle.BAR -> {
                    canvas.drawRect(cx, cy + 2f, cx + max(3f, cellWidth * 0.16f), cy + cellHeight - 2f, cursorPaint)
                }
                CursorStyle.BLOCK -> {
                    cursorPaint.alpha = 150
                    canvas.drawRect(cx, cy, cx + cellWidth, cy + cellHeight, cursorPaint)
                    cursorPaint.alpha = 255
                }
                CursorStyle.UNDERLINE -> {
                    canvas.drawRect(cx, cy + cellHeight - max(3f, cellHeight * 0.12f), cx + cellWidth, cy + cellHeight, cursorPaint)
                }
            }
        }
    }

    private fun estimateCols(text: String): Int {
        var total = 0
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            total += if (isWideCodePoint(cp)) 2 else 1
            i += Character.charCount(cp)
        }
        return max(1, total)
    }

    private fun containsNonBmpOrWide(text: String): Boolean {
        for (i in text.indices) {
            val ch = text[i]
            if (ch.code >= 0x1100 || Character.isSurrogate(ch)) return true
        }
        return false
    }

    private fun isWideCodePoint(cp: Int): Boolean {
        return cp >= 0x1100 && (
            cp in 0x1100..0x115F ||
                cp in 0x2E80..0x9FFF ||
                cp in 0xAC00..0xD7A3 ||
                cp in 0xF900..0xFAFF ||
                cp in 0xFE10..0xFE6F ||
                cp in 0xFF00..0xFF60 ||
                cp in 0xFFE0..0xFFE6 ||
                cp in 0x20000..0x2FFFD
            )
    }

    private fun dp(value: Float): Float = value * resources.displayMetrics.density
}

@Composable
fun NativeTerminalSurface(
    sessionId: Long,
    preferences: AppPreferences,
    ctrlActive: Boolean,
    altActive: Boolean,
    onConsumeModifiers: () -> Unit,
    onPinchFontSize: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onViewReady: (TerminalCanvasView) -> Unit = {},
) {
    val theme = remember(preferences.terminalThemeId) {
        TerminalThemes.byId(preferences.terminalThemeId)
    }
    var viewRef by remember { mutableStateOf<TerminalCanvasView?>(null) }

    // Offload JNI snapshot fetch + JSON decode onto Dispatchers.Default; commit latest frame on Main.
    LaunchedEffect(sessionId, viewRef) {
        val view = viewRef ?: return@LaunchedEffect
        if (sessionId <= 0L) return@LaunchedEffect
        while (isActive) {
            val gen = view.currentGeneration()
            val next = withContext(Dispatchers.Default) {
                RustBridge.pollSnapshot(sessionId, gen)
            }
            if (next != null) {
                view.applySnapshot(sessionId, next)
            }
            delay(16)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            TerminalCanvasView(ctx).also { view ->
                view.sessionId = sessionId
                view.terminalTheme = theme
                view.cursorStyle = preferences.cursorStyle
                view.updateTypography(
                    family = preferences.terminalFontFamily,
                    customFontPath = preferences.customFontPath,
                    sizeSp = preferences.terminalFontSizeSp,
                    lineHeight = preferences.terminalLineHeight,
                )
                viewRef = view
                onViewReady(view)
            }
        },
        update = { view ->
            view.sessionId = sessionId
            view.terminalTheme = theme
            view.cursorStyle = preferences.cursorStyle
            view.ctrlSticky = ctrlActive
            view.altSticky = altActive
            view.onConsumeModifiers = onConsumeModifiers
            view.onPinchFontSize = onPinchFontSize
            view.updateTypography(
                family = preferences.terminalFontFamily,
                customFontPath = preferences.customFontPath,
                sizeSp = preferences.terminalFontSizeSp,
                lineHeight = preferences.terminalLineHeight,
            )
            view.keepScreenOn = preferences.keepScreenOn
            viewRef = view
        },
    )
}
