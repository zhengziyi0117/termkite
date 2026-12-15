package io.github.zhengziyi0117.termkite.ui.components

import android.content.Context
import android.graphics.Paint
import android.graphics.Typeface
import android.os.SystemClock
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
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
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.data.TerminalModifierState
import io.github.zhengziyi0117.termkite.data.TerminalMouseEncoder
import io.github.zhengziyi0117.termkite.data.TerminalMouseState
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.connectbot.terminal.ComposeController
import org.connectbot.terminal.SelectionController
import org.connectbot.terminal.Terminal
import org.connectbot.terminal.TerminalEmulator
import java.io.File
import kotlin.math.abs
import kotlin.math.ceil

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
            keyboardEnabled = true,
            showSoftKeyboard = showSoftKeyboard,
            focusRequester = focusRequester,
            onTerminalTap = {
                if (SystemClock.uptimeMillis() - lastMouseTapUptimeMs >= 180L) {
                    currentOnTerminalTap()
                }
            },
            onImeVisibilityChanged = onImeVisibilityChanged,
            modifierManager = modifierState,
            onSelectionControllerAvailable = onSelectionControllerAvailable,
            onHyperlinkClick = onHyperlinkClick,
            onComposeControllerAvailable = onComposeControllerAvailable,
            onPasteRequest = onPasteRequest,
            resizeSuspended = resizeSuspended,
        )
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
