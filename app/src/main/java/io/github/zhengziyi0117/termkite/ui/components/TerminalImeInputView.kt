package io.github.zhengziyi0117.termkite.ui.components

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.text.Editable
import android.text.InputType
import android.text.Selection
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import androidx.core.view.SoftwareKeyboardControllerCompat
import androidx.core.view.inputmethod.EditorInfoCompat
import io.github.zhengziyi0117.termkite.data.TerminalImeEffect
import io.github.zhengziyi0117.termkite.data.TerminalImeSession
import io.github.zhengziyi0117.termkite.data.TerminalInputDispatcher
import org.connectbot.terminal.ImeShortcutInputMode

/**
 * Drop-in replacement for `termlib`'s final `ImeInputView`, preserving keyboard focus lifecycle
 * while backing the [InputConnection] with [TerminalImeSession] so soft-keyboard hold-to-repeat
 * Backspace works continuously across Gboard, Sogou, WeType, Baidu, Xiaomi/HyperOS, and Samsung.
 */
class TerminalImeInputView(
    context: Context,
    private val dispatcher: TerminalInputDispatcher,
) : View(context) {
    private val inputMethodManager =
        context.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
    private val session = TerminalImeSession(directComposing = true)

    private var composeModeActive: Boolean = false
    private var imeAllowed: Boolean = true
    private var pendingShow: Boolean = false
    private var restoreOnWindowFocus: Boolean = false
    private var lastImeVisible: Boolean = false
    private var shortcutInputMode: ImeShortcutInputMode = ImeShortcutInputMode.DISABLED
    private var activeConnection: TerminalInputConnection? = null

    private val showRequest = Runnable {
        if (imeAllowed && pendingShow && isAttachedToWindow && hasWindowFocus() && hasFocus()) {
            pendingShow = false
            showSoftInputNow()
        }
    }

    var onPasteRequest: (() -> Unit)? = null
    var onComposingTextChanged: ((String) -> Unit)? = null

    var isComposeModeActive: Boolean
        get() = composeModeActive
        set(value) {
            if (composeModeActive == value) return
            composeModeActive = value
            session.directComposing = !value
            if (!value) {
                shortcutInputMode = ImeShortcutInputMode.DISABLED
            }
            if (windowToken != null) {
                restartInputSoon()
            }
        }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
    }

    override fun onCheckIsTextEditor(): Boolean = true

    fun observeImeVisibility(visible: Boolean) {
        if (hasWindowFocus()) {
            lastImeVisible = visible
        }
    }

    fun showIme() {
        if (!imeAllowed) return
        pendingShow = true
        dispatchShowRequest()
    }

    fun hideIme() {
        pendingShow = false
        restoreOnWindowFocus = false
        removeCallbacks(showRequest)
        if (isAttachedToWindow && hasFocus()) {
            SoftwareKeyboardControllerCompat(this).hide()
        }
    }

    private fun showSoftInputNow() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val controller = windowInsetsController
            if (controller != null) {
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                    inputMethodManager.isActive
                }
                controller.show(WindowInsets.Type.ime())
                return
            }
        }
        inputMethodManager.showSoftInput(this, 0)
    }

    private fun dispatchShowRequest() {
        removeCallbacks(showRequest)
        if (pendingShow &&
            isAttachedToWindow &&
            width > 0 &&
            height > 0 &&
            hasWindowFocus() &&
            requestFocus()
        ) {
            post(showRequest)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        dispatchShowRequest()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        dispatchShowRequest()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (!gainFocus) {
            pendingShow = false
            restoreOnWindowFocus = false
            removeCallbacks(showRequest)
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (!hasWindowFocus) {
            restoreOnWindowFocus = hasFocus() && lastImeVisible && imeAllowed
            removeCallbacks(showRequest)
        } else {
            if (restoreOnWindowFocus && hasFocus() && imeAllowed) {
                pendingShow = true
            }
            restoreOnWindowFocus = false
            dispatchShowRequest()
        }
    }

    override fun onDetachedFromWindow() {
        hideIme()
        super.onDetachedFromWindow()
    }

    fun syncShortcutInputMode(preferredMode: ImeShortcutInputMode) {
        val target = if (dispatcher.hasShortcutModifiers()) preferredMode else ImeShortcutInputMode.DISABLED
        if (shortcutInputMode == target) return
        resetImeBuffer()
        shortcutInputMode = target
        restartInputSoon()
    }

    fun commitAndResetComposing() {
        val effects = session.onFinishComposingText(hasShortcutModifiers = dispatcher.hasShortcutModifiers())
        applyEffects(effects, rawEvent = null)
        activeConnection?.syncEditableToSession(notifyIme = true)
    }

    fun resetImeBuffer() {
        session.reset()
        activeConnection?.syncEditableToSession(notifyIme = true)
    }

    fun clearDirectComposing() {
        if (session.clearDirectComposing()) {
            activeConnection?.syncEditableToSession(notifyIme = true)
        }
    }

    fun handleRawKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_UP) {
            return isHandledSpecialKey(event.keyCode)
        }
        val effects = session.onKeyEvent(
            action = event.action,
            keyCode = event.keyCode,
            repeatCount = event.repeatCount,
            characters = if (event.action == KeyEvent.ACTION_MULTIPLE) event.characters else null,
            isModifierKey = KeyEvent.isModifierKey(event.keyCode),
            hasShortcutModifiers = dispatcher.hasShortcutModifiers(),
        )
        val consumed = applyEffects(effects, rawEvent = event)
        activeConnection?.syncEditableToSession(notifyIme = true)
        return consumed
    }

    private fun isHandledSpecialKey(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_DEL,
        KeyEvent.KEYCODE_FORWARD_DEL,
        KeyEvent.KEYCODE_ENTER,
        KeyEvent.KEYCODE_NUMPAD_ENTER,
        KeyEvent.KEYCODE_ESCAPE,
        -> true
        else -> false
    }

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
        outAttrs.imeOptions = outAttrs.imeOptions or
            EditorInfo.IME_FLAG_NO_FULLSCREEN or
            EditorInfo.IME_FLAG_NO_EXTRACT_UI or
            EditorInfo.IME_ACTION_NONE

        // Avoid TYPE_TEXT_VARIATION_VISIBLE_PASSWORD: Xiaomi XiaoAi and some vendor IMEs switch
        // into a restricted password mode that aborts hold-to-repeat Backspace after 1 character.
        // Direct terminal typing stays immediate because TerminalImeSession(directComposing = true)
        // incrementally diffs composing updates directly to the PTY.
        outAttrs.inputType = when {
            shortcutInputMode == ImeShortcutInputMode.TYPE_NULL -> InputType.TYPE_NULL
            composeModeActive -> InputType.TYPE_CLASS_TEXT
            else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        if (shortcutInputMode == ImeShortcutInputMode.FORCE_ASCII) {
            outAttrs.imeOptions = outAttrs.imeOptions or EditorInfo.IME_FLAG_FORCE_ASCII
        }

        session.reset()
        outAttrs.initialSelStart = session.selectionStart
        outAttrs.initialSelEnd = session.selectionEnd
        EditorInfoCompat.setInitialSurroundingText(outAttrs, session.editableText)

        return TerminalInputConnection(this).also { conn ->
            activeConnection = conn
        }
    }

    private fun restartInputSoon() {
        if (windowToken != null) {
            inputMethodManager.restartInput(this)
        }
    }

    private fun finishShortcutInput(restart: Boolean) {
        if (shortcutInputMode == ImeShortcutInputMode.DISABLED) {
            if (restart) restartInputSoon()
            return
        }
        val next = if (dispatcher.hasShortcutModifiers()) shortcutInputMode else ImeShortcutInputMode.DISABLED
        val changed = next != shortcutInputMode
        shortcutInputMode = next
        if (changed || restart) {
            restartInputSoon()
        }
    }

    private fun applyEffects(effects: List<TerminalImeEffect>, rawEvent: KeyEvent?): Boolean {
        var consumed = false
        for (effect in effects) {
            when (effect) {
                is TerminalImeEffect.SendText -> {
                    if (effect.text.isNotEmpty()) {
                        dispatcher.dispatchTextInput(effect.text)
                        consumed = true
                    }
                }
                is TerminalImeEffect.CommitShortcut -> {
                    if (effect.text.isNotEmpty()) {
                        dispatcher.dispatchCommittedText(effect.text)
                        consumed = true
                    }
                }
                is TerminalImeEffect.SendBackspaces -> {
                    repeat(effect.count) { dispatcher.dispatchBackspace() }
                    consumed = true
                }
                is TerminalImeEffect.SendForwardDeletes -> {
                    repeat(effect.count) { dispatcher.dispatchForwardDelete() }
                    consumed = true
                }
                TerminalImeEffect.ForwardRawKey -> {
                    if (rawEvent != null) {
                        val shiftMeta = if (rawEvent.isShiftPressed || dispatcher.isShiftActive()) {
                            KeyEvent.META_SHIFT_ON
                        } else {
                            0
                        }
                        val unicodeChar = rawEvent.getUnicodeChar(rawEvent.metaState or shiftMeta)
                        val baseUnicodeChar = rawEvent.getUnicodeChar(shiftMeta)
                        val isCombiningAccent = (unicodeChar and KeyCharacterMap.COMBINING_ACCENT) != 0
                        val handled = dispatcher.dispatchRawKey(
                            keyCode = rawEvent.keyCode,
                            unicodeChar = unicodeChar and KeyCharacterMap.COMBINING_ACCENT_MASK,
                            baseUnicodeChar = baseUnicodeChar and KeyCharacterMap.COMBINING_ACCENT_MASK,
                            shiftPressed = rawEvent.isShiftPressed,
                            altPressed = rawEvent.isAltPressed,
                            ctrlPressed = rawEvent.isCtrlPressed,
                            isCombiningAccent = isCombiningAccent,
                        )
                        if (handled) consumed = true
                    }
                }
                is TerminalImeEffect.FinishShortcutInput -> {
                    finishShortcutInput(effect.restartInput)
                    consumed = true
                }
            }
        }
        return consumed
    }

    private inner class TerminalInputConnection(
        targetView: View,
    ) : BaseInputConnection(targetView, true) {
        private var batchEditDepth: Int = 0
        private var selectionUpdatePending: Boolean = false
        private var extractedTextToken: Int = -1
        private var lastReportedText: String = session.editableText
        private var lastReportedSelStart: Int = session.selectionStart
        private var lastReportedSelEnd: Int = session.selectionEnd
        private var lastReportedCompStart: Int = session.composingStart
        private var lastReportedCompEnd: Int = session.composingEnd

        init {
            syncEditableToSession(notifyIme = false)
        }

        override fun closeConnection() {
            batchEditDepth = 0
            selectionUpdatePending = false
            extractedTextToken = -1
            super.closeConnection()
        }

        override fun performContextMenuAction(id: Int): Boolean = when (id) {
            android.R.id.paste, android.R.id.pasteAsPlainText -> {
                val cb = onPasteRequest ?: return false
                cb()
                true
            }
            else -> super.performContextMenuAction(id)
        }

        override fun beginBatchEdit(): Boolean {
            batchEditDepth++
            return true
        }

        override fun endBatchEdit(): Boolean {
            if (batchEditDepth > 0) {
                batchEditDepth--
            }
            if (batchEditDepth == 0 && selectionUpdatePending) {
                selectionUpdatePending = false
                reportSelectionToIme()
            }
            return batchEditDepth > 0
        }

        override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? {
            val editable = editable ?: return null
            if (request != null && (flags and GET_EXTRACTED_TEXT_MONITOR) != 0) {
                extractedTextToken = request.token
            }
            val includeStyle = request != null && (request.flags and GET_TEXT_WITH_STYLES) != 0
            return buildExtractedText(editable, includeStyle = includeStyle)
        }

        private fun buildExtractedText(editable: Editable, includeStyle: Boolean): ExtractedText {
            return ExtractedText().apply {
                text = if (includeStyle) editable.subSequence(0, editable.length) else editable.toString()
                startOffset = 0
                partialStartOffset = -1
                partialEndOffset = -1
                selectionStart = Selection.getSelectionStart(editable).coerceAtLeast(0)
                selectionEnd = Selection.getSelectionEnd(editable).coerceAtLeast(0)
                flags = if (editable.contains('\n')) 0 else ExtractedText.FLAG_SINGLE_LINE
            }
        }

        override fun setSelection(start: Int, end: Int): Boolean {
            session.onSetSelection(start, end)
            syncEditableToSession(notifyIme = true)
            return true
        }

        override fun setComposingRegion(start: Int, end: Int): Boolean {
            val effects = session.onSetComposingRegion(
                start = start,
                end = end,
                hasShortcutModifiers = dispatcher.hasShortcutModifiers(),
            )
            applyEffects(effects, rawEvent = null)
            syncEditableToSession(notifyIme = true)
            return true
        }

        override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val effects = session.onSetComposingText(
                text = text?.toString().orEmpty(),
                hasShortcutModifiers = dispatcher.hasShortcutModifiers(),
            )
            applyEffects(effects, rawEvent = null)
            syncEditableToSession(notifyIme = true)
            return true
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val effects = session.onCommitText(
                text = text?.toString().orEmpty(),
                hasShortcutModifiers = dispatcher.hasShortcutModifiers(),
            )
            applyEffects(effects, rawEvent = null)
            syncEditableToSession(notifyIme = true)
            return true
        }

        override fun finishComposingText(): Boolean {
            val effects = session.onFinishComposingText(hasShortcutModifiers = dispatcher.hasShortcutModifiers())
            applyEffects(effects, rawEvent = null)
            syncEditableToSession(notifyIme = true)
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            val effects = session.onDeleteSurrounding(
                beforeLength = beforeLength,
                afterLength = afterLength,
                inCodePoints = false,
            )
            applyEffects(effects, rawEvent = null)
            syncEditableToSession(notifyIme = true)
            return true
        }

        override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
            val effects = session.onDeleteSurrounding(
                beforeLength = beforeLength,
                afterLength = afterLength,
                inCodePoints = true,
            )
            applyEffects(effects, rawEvent = null)
            syncEditableToSession(notifyIme = true)
            return true
        }

        override fun replaceText(
            start: Int,
            end: Int,
            text: CharSequence,
            newCursorPosition: Int,
            textAttribute: android.view.inputmethod.TextAttribute?,
        ): Boolean {
            val effects = session.onReplaceText(
                start = start,
                end = end,
                text = text.toString(),
                hasShortcutModifiers = dispatcher.hasShortcutModifiers(),
            )
            applyEffects(effects, rawEvent = null)
            syncEditableToSession(notifyIme = true)
            return true
        }

        override fun sendKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_UP) {
                return true
            }
            val effects = session.onKeyEvent(
                action = event.action,
                keyCode = event.keyCode,
                repeatCount = event.repeatCount,
                characters = if (event.action == KeyEvent.ACTION_MULTIPLE) event.characters else null,
                isModifierKey = KeyEvent.isModifierKey(event.keyCode),
                hasShortcutModifiers = dispatcher.hasShortcutModifiers(),
            )
            applyEffects(effects, rawEvent = event)
            syncEditableToSession(notifyIme = true)
            return true
        }

        fun syncEditableToSession(notifyIme: Boolean) {
            val editable = editable ?: return
            val targetText = session.editableText
            if (editable.toString() != targetText) {
                editable.replace(0, editable.length, targetText)
            }
            BaseInputConnection.removeComposingSpans(editable)
            val compStart = session.composingStart
            val compEnd = session.composingEnd
            if (compStart >= 0 && compEnd > compStart && compEnd <= editable.length) {
                super.setComposingRegion(compStart, compEnd)
            }
            val selStart = session.selectionStart.coerceIn(0, editable.length)
            val selEnd = session.selectionEnd.coerceIn(selStart, editable.length)
            Selection.setSelection(editable, selStart, selEnd)
            onComposingTextChanged?.invoke(session.activeComposingText)
            if (notifyIme) {
                val changed = targetText != lastReportedText ||
                    selStart != lastReportedSelStart ||
                    selEnd != lastReportedSelEnd ||
                    compStart != lastReportedCompStart ||
                    compEnd != lastReportedCompEnd
                if (changed) {
                    scheduleSelectionUpdate()
                }
            } else {
                lastReportedText = targetText
                lastReportedSelStart = selStart
                lastReportedSelEnd = selEnd
                lastReportedCompStart = compStart
                lastReportedCompEnd = compEnd
            }
        }

        private fun scheduleSelectionUpdate() {
            if (batchEditDepth > 0) {
                selectionUpdatePending = true
            } else {
                reportSelectionToIme()
            }
        }

        private fun reportSelectionToIme() {
            val editable = editable ?: return
            val text = editable.toString()
            val selStart = Selection.getSelectionStart(editable).coerceAtLeast(0)
            val selEnd = Selection.getSelectionEnd(editable).coerceAtLeast(0)
            val compStart = BaseInputConnection.getComposingSpanStart(editable)
            val compEnd = BaseInputConnection.getComposingSpanEnd(editable)
            lastReportedText = text
            lastReportedSelStart = selStart
            lastReportedSelEnd = selEnd
            lastReportedCompStart = compStart
            lastReportedCompEnd = compEnd
            inputMethodManager.updateSelection(
                this@TerminalImeInputView,
                selStart,
                selEnd,
                compStart,
                compEnd,
            )
            if (extractedTextToken >= 0) {
                inputMethodManager.updateExtractedText(
                    this@TerminalImeInputView,
                    extractedTextToken,
                    buildExtractedText(editable, includeStyle = false),
                )
            }
        }
    }
}
