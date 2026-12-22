package io.github.zhengziyi0117.termkite.ui.components

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import io.github.zhengziyi0117.termkite.R
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.TerminalComposeBuffer
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.data.TerminalInputDispatcher
import io.github.zhengziyi0117.termkite.data.TerminalModifierState
import io.github.zhengziyi0117.termkite.data.TerminalMouseEncoder
import io.github.zhengziyi0117.termkite.data.TerminalMouseState
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.connectbot.terminal.ComposeController
import org.connectbot.terminal.ImeShortcutInputMode
import org.connectbot.terminal.SelectionController
import org.connectbot.terminal.Terminal
import org.connectbot.terminal.TerminalEmulator
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TermlibTerminalSurface(
    emulator: TerminalEmulator,
    preferences: AppPreferences,
    modifierState: TerminalModifierState,
    mouseState: TerminalMouseState,
    mouseReportingEnabled: Boolean,
    selectionActive: Boolean,
    showSoftKeyboard: Boolean,
    focusRequester: FocusRequester,
    resizeSuspended: Boolean,
    onTerminalTap: () -> Unit,
    onImeVisibilityChanged: (Boolean) -> Unit,
    onSelectionControllerAvailable: (SelectionController) -> Unit,
    onComposeControllerAvailable: (ComposeController) -> Unit,
    onHyperlinkClick: (String) -> Unit,
    onPasteRequest: () -> Unit,
    onSendRawBytes: (ByteArray) -> Unit,
    onClearDirectImeComposingAvailable: (() -> Unit) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val density = LocalDensity.current
    val viewConfiguration = LocalViewConfiguration.current
    val coroutineScope = rememberCoroutineScope()

    val theme = remember(preferences.terminalThemeId) {
        TerminalThemes.byId(preferences.terminalThemeId)
    }
    val typeface = remember(preferences.terminalFontFamily, preferences.customFontPath) {
        loadTerminalTypeface(context, preferences.terminalFontFamily, preferences.customFontPath)
    }
    val cellMetrics = remember(typeface, preferences.terminalFontSizeSp, density) {
        val fontSizePx = with(density) { preferences.terminalFontSizeSp.sp.toPx() }
        val paint = Paint().apply {
            this.typeface = typeface
            textSize = fontSizePx
            isAntiAlias = true
        }
        val cw = paint.measureText("M").coerceAtLeast(1f)
        val fm = paint.fontMetrics
        val ch = ceil((fm.descent - fm.ascent).toDouble()).toFloat().coerceAtLeast(1f)
        cw to ch
    }

    val currentMouseState by rememberUpdatedState(mouseState)
    val currentMouseReporting by rememberUpdatedState(mouseReportingEnabled)
    val currentSelectionActive by rememberUpdatedState(selectionActive)
    val currentOnSendRawBytes by rememberUpdatedState(onSendRawBytes)
    val currentCellMetrics by rememberUpdatedState(cellMetrics)
    val currentEmulator by rememberUpdatedState(emulator)
    val currentOnTerminalTap by rememberUpdatedState(onTerminalTap)
    val currentOnImeVisibilityChanged by rememberUpdatedState(onImeVisibilityChanged)
    val currentOnPasteRequest by rememberUpdatedState(onPasteRequest)
    val currentOnSelectionControllerAvailable by rememberUpdatedState(onSelectionControllerAvailable)
    val currentOnComposeControllerAvailable by rememberUpdatedState(onComposeControllerAvailable)
    val currentOnClearDirectImeComposingAvailable by rememberUpdatedState(onClearDirectImeComposingAvailable)

    val composeBuffer = remember(emulator) { TerminalComposeBuffer() }
    var selectionController by remember(emulator) { mutableStateOf<SelectionController?>(null) }
    var imeInputView by remember(emulator) { mutableStateOf<TerminalImeInputView?>(null) }
    var activeComposingText by remember(emulator) { mutableStateOf("") }
    val inputDispatcher = remember(emulator, modifierState, composeBuffer) {
        TerminalInputDispatcher(
            emulator = emulator,
            modifierState = modifierState,
            composeBuffer = composeBuffer,
            clearSelection = { selectionController?.clearSelection() },
        )
    }

    val composeController = remember(emulator, composeBuffer, inputDispatcher) {
        object : ComposeController {
            override val isComposeModeActive: Boolean
                get() = composeBuffer.isActive

            override fun startComposeMode() {
                selectionController?.clearSelection()
                composeBuffer.activate()
                imeInputView?.let { view ->
                    view.isComposeModeActive = true
                    view.showIme()
                }
            }

            override fun stopComposeMode() {
                imeInputView?.commitAndResetComposing()
                val committed = composeBuffer.commit()
                if (!committed.isNullOrEmpty()) {
                    inputDispatcher.dispatchCommittedText(committed)
                }
                composeBuffer.deactivate()
                imeInputView?.isComposeModeActive = false
            }

            override fun toggleComposeMode() {
                if (composeBuffer.isActive) stopComposeMode() else startComposeMode()
            }

            override fun syncImeShortcutInputMode(mode: ImeShortcutInputMode) {
                imeInputView?.syncShortcutInputMode(mode)
            }

            override fun getComposedText(): String = composeBuffer.buffer

            override val pendingDeadChar: Int
                get() = 0
        }
    }

    LaunchedEffect(composeController) {
        currentOnComposeControllerAvailable(composeController)
    }

    LaunchedEffect(imeInputView) {
        val view = imeInputView ?: return@LaunchedEffect
        currentOnClearDirectImeComposingAvailable { view.clearDirectComposing() }
    }

    LaunchedEffect(composeBuffer.isActive, imeInputView) {
        imeInputView?.isComposeModeActive = composeBuffer.isActive
    }

    LaunchedEffect(showSoftKeyboard, imeInputView) {
        val view = imeInputView ?: return@LaunchedEffect
        if (showSoftKeyboard) {
            view.showIme()
        } else {
            view.hideIme()
        }
    }

    val imeVisibleNow = WindowInsets.isImeVisible
    LaunchedEffect(imeVisibleNow, imeInputView) {
        imeInputView?.observeImeVisibility(imeVisibleNow)
        currentOnImeVisibilityChanged(imeVisibleNow)
    }

    DisposableEffect(imeInputView) {
        onDispose {
            imeInputView?.hideIme()
        }
    }

    var lastMouseTapUptimeMs by remember { mutableLongStateOf(0L) }
    val flingJobRef = remember(emulator) { arrayOfNulls<Job>(1) }

    DisposableEffect(hostView, preferences.keepScreenOn) {
        hostView.keepScreenOn = preferences.keepScreenOn
        onDispose {
            hostView.keepScreenOn = false
        }
    }

    DisposableEffect(emulator) {
        onDispose {
            flingJobRef[0]?.cancel()
            flingJobRef[0] = null
        }
    }

    LaunchedEffect(emulator, theme) {
        runCatching {
            emulator.applyColorScheme(
                ansiColors = theme.ansi,
                defaultForeground = theme.foreground,
                defaultBackground = theme.background,
            )
        }
    }

    fun toCellCoords(pos: Offset, sizeWidth: Int, sizeHeight: Int): Pair<Int, Int> {
        val dims = runCatching { currentEmulator.dimensions }.getOrNull()
        val cols = (dims?.columns ?: 80).coerceAtLeast(1)
        val rows = (dims?.rows ?: 24).coerceAtLeast(1)
        val (baseW, baseH) = currentCellMetrics
        val cellW = if (baseW >= 1f) baseW else (sizeWidth.toFloat() / cols).coerceAtLeast(1f)
        val cellH = if (baseH >= 1f) baseH else (sizeHeight.toFloat() / rows).coerceAtLeast(1f)
        val col1 = ((pos.x / cellW).toInt() + 1).coerceIn(1, cols)
        val row1 = ((pos.y / cellH).toInt() + 1).coerceIn(1, rows)
        return col1 to row1
    }

    Box(
        modifier = modifier.pointerInput(emulator, viewConfiguration) {
            val touchSlop = viewConfiguration.touchSlop
            val touchSlopSq = touchSlop * touchSlop
            val longPressTimeoutMs = viewConfiguration.longPressTimeoutMillis

            awaitEachGesture {
                val down = awaitFirstDown(
                    requireUnconsumed = false,
                    pass = PointerEventPass.Initial,
                )
                flingJobRef[0]?.cancel()
                flingJobRef[0] = null

                val snapshotMouse = currentMouseState
                val interceptScroll = !currentSelectionActive &&
                    currentMouseReporting &&
                    (snapshotMouse.mouseTrackingEnabled || snapshotMouse.alternateScreen)
                val interceptTap = !currentSelectionActive &&
                    currentMouseReporting &&
                    snapshotMouse.mouseTrackingEnabled

                if (!interceptScroll && !interceptTap) {
                    return@awaitEachGesture
                }

                val pointerId = down.id
                val downPos = down.position
                val downUptime = down.uptimeMillis
                var prevPos = downPos
                var accumDy = 0f
                var isDraggingScroll = false
                var handedOff = false
                val velocityTracker = VelocityTracker()
                velocityTracker.addPointerInputChange(down)

                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (currentSelectionActive) {
                        handedOff = true
                        break
                    }
                    val pressedCount = event.changes.count { it.pressed }
                    if (pressedCount > 1) {
                        handedOff = true
                        break
                    }

                    val change = event.changes.firstOrNull { it.id == pointerId } ?: break

                    if (!change.pressed) {
                        if (isDraggingScroll) {
                            change.consume()
                            val velocityY = velocityTracker.calculateVelocity().y
                            val cellH = currentCellMetrics.second.coerceAtLeast(16f)
                            val stepPx = (cellH * 1.15f).coerceAtLeast(18f)
                            if (abs(velocityY) > stepPx * 3f) {
                                val (col1, row1) = toCellCoords(change.position, size.width, size.height)
                                val flingUp = velocityY > 0f
                                val mouseAtRelease = currentMouseState
                                flingJobRef[0] = coroutineScope.launch {
                                    var remVel = abs(velocityY)
                                    var carry = 0f
                                    var emittedLines = 0
                                    val startedMs = SystemClock.uptimeMillis()
                                    val dtSec = 0.016f
                                    while (isActive &&
                                        emittedLines < 24 &&
                                        SystemClock.uptimeMillis() - startedMs < 450L &&
                                        remVel > stepPx * 2f
                                    ) {
                                        carry += remVel * dtSec
                                        while (carry >= stepPx && emittedLines < 24) {
                                            carry -= stepPx
                                            emittedLines++
                                            val encoded = TerminalMouseEncoder.encodeWheelStep(
                                                up = flingUp,
                                                col1Based = col1,
                                                row1Based = row1,
                                                state = mouseAtRelease,
                                            )
                                            if (encoded.isNotEmpty()) {
                                                currentOnSendRawBytes(encoded)
                                            }
                                        }
                                        remVel *= 0.88f
                                        delay(16L)
                                    }
                                }
                            }
                        } else if (!handedOff &&
                            interceptTap &&
                            (change.uptimeMillis - downUptime) < longPressTimeoutMs
                        ) {
                            val totalMovedSq = (change.position - downPos).getDistanceSquared()
                            if (totalMovedSq < touchSlopSq) {
                                change.consume()
                                lastMouseTapUptimeMs = change.uptimeMillis
                                val (col1, row1) = toCellCoords(change.position, size.width, size.height)
                                val clickBytes = TerminalMouseEncoder.encodeLeftClick(
                                    col1Based = col1,
                                    row1Based = row1,
                                    state = currentMouseState,
                                )
                                if (clickBytes.isNotEmpty()) {
                                    currentOnSendRawBytes(clickBytes)
                                }
                            }
                        }
                        break
                    }

                    velocityTracker.addPointerInputChange(change)

                    if (!isDraggingScroll) {
                        if (change.uptimeMillis - downUptime >= longPressTimeoutMs) {
                            handedOff = true
                            break
                        }
                        val deltaFromDown = change.position - downPos
                        if (deltaFromDown.getDistanceSquared() >= touchSlopSq) {
                            if (interceptScroll && abs(deltaFromDown.y) >= abs(deltaFromDown.x)) {
                                isDraggingScroll = true
                                accumDy = deltaFromDown.y
                            } else {
                                handedOff = true
                                break
                            }
                        }
                    } else {
                        accumDy += change.position.y - prevPos.y
                    }

                    prevPos = change.position

                    if (isDraggingScroll) {
                        change.consume()
                        val cellH = currentCellMetrics.second.coerceAtLeast(16f)
                        val stepPx = (cellH * 1.15f).coerceAtLeast(18f)
                        var burst = 0
                        val latestMouse = currentMouseState
                        while (abs(accumDy) >= stepPx && burst < 8) {
                            val scrollUp = accumDy > 0f
                            accumDy -= if (scrollUp) stepPx else -stepPx
                            burst++
                            val (col1, row1) = toCellCoords(change.position, size.width, size.height)
                            val wheelBytes = TerminalMouseEncoder.encodeWheelStep(
                                up = scrollUp,
                                col1Based = col1,
                                row1Based = row1,
                                state = latestMouse,
                            )
                            if (wheelBytes.isNotEmpty()) {
                                currentOnSendRawBytes(wheelBytes)
                            }
                        }
                    }
                }
            }
        },
    ) {
        Terminal(
            terminalEmulator = emulator,
            modifier = Modifier.fillMaxSize(),
            typeface = typeface,
            initialFontSize = preferences.terminalFontSizeSp.sp,
            minFontSize = 8.sp,
            maxFontSize = 26.sp,
            backgroundColor = Color(theme.background),
            foregroundColor = Color(theme.foreground),
            keyboardEnabled = false,
            showSoftKeyboard = false,
            onTerminalTap = {
                if (SystemClock.uptimeMillis() - lastMouseTapUptimeMs >= 180L) {
                    focusRequester.requestFocus()
                    imeInputView?.showIme()
                    currentOnTerminalTap()
                }
            },
            modifierManager = modifierState,
            onSelectionControllerAvailable = { controller ->
                selectionController = controller
                currentOnSelectionControllerAvailable(controller)
            },
            onHyperlinkClick = onHyperlinkClick,
            onPasteRequest = onPasteRequest,
            resizeSuspended = resizeSuspended,
        )

        AndroidView(
            factory = { ctx ->
                val view = TerminalImeInputView(
                    context = ctx,
                    dispatcher = inputDispatcher,
                )
                view.importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
                view.onPasteRequest = { currentOnPasteRequest() }
                view.onComposingTextChanged = { activeComposingText = it }
                view.setOnKeyListener { _, _, event -> view.handleRawKeyEvent(event) }
                imeInputView = view
                view
            },
            update = { view ->
                view.isComposeModeActive = composeBuffer.isActive
                view.onPasteRequest = { currentOnPasteRequest() }
                view.onComposingTextChanged = { activeComposingText = it }
                imeInputView = view
            },
            modifier = Modifier
                .size(1.dp)
                .focusRequester(focusRequester)
                .focusable(),
        )

        if (composeBuffer.isActive) {
            val cs = MaterialTheme.colorScheme
            val displayText = composeBuffer.buffer + activeComposingText
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = cs.surfaceContainerHighest,
                tonalElevation = 2.dp,
                shadowElevation = 2.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .widthIn(max = 560.dp),
            ) {
                Row(
                    modifier = Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = displayText.ifEmpty { stringResource(R.string.workspace_compose_placeholder) },
                        fontFamily = FontFamily(typeface),
                        fontSize = 13.sp,
                        color = if (displayText.isEmpty()) cs.onSurfaceVariant else cs.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Check,
                        contentDescription = stringResource(R.string.workspace_confirm),
                        size = 34.dp,
                        iconSize = 18.dp,
                        containerColor = cs.primaryContainer,
                        contentColor = cs.onPrimaryContainer,
                        onClick = { composeController.stopComposeMode() },
                    )
                    ExpressiveIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.workspace_cancel),
                        size = 34.dp,
                        iconSize = 18.dp,
                        onClick = {
                            imeInputView?.resetImeBuffer()
                            composeBuffer.cancel()
                            composeBuffer.deactivate()
                            imeInputView?.isComposeModeActive = false
                        },
                    )
                }
            }
        }
    }
}

fun loadTerminalTypeface(
    context: Context,
    family: TerminalFontFamily,
    customFontPath: String?,
): Typeface = when (family) {
    TerminalFontFamily.JETBRAINS_MONO -> runCatching {
        Typeface.createFromAsset(context.assets, "fonts/JetBrainsMono-Regular.ttf")
    }.getOrElse { Typeface.MONOSPACE }
    TerminalFontFamily.CUSTOM -> customFontPath
        ?.takeIf { File(it).isFile }
        ?.let { runCatching { Typeface.createFromFile(it) }.getOrNull() }
        ?: Typeface.MONOSPACE
    TerminalFontFamily.SYSTEM_MONO -> Typeface.MONOSPACE
}
