package io.github.zhengziyi0117.termkite.ui.components

import android.content.Context
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.AppPreferences
import io.github.zhengziyi0117.termkite.data.TerminalFontFamily
import io.github.zhengziyi0117.termkite.data.TerminalModifierState
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import org.connectbot.terminal.ComposeController
import org.connectbot.terminal.SelectionController
import org.connectbot.terminal.Terminal
import org.connectbot.terminal.TerminalEmulator
import java.io.File

@Composable
fun TermlibTerminalSurface(
    emulator: TerminalEmulator,
    preferences: AppPreferences,
    modifierState: TerminalModifierState,
    showSoftKeyboard: Boolean,
    focusRequester: FocusRequester,
    resizeSuspended: Boolean,
    onTerminalTap: () -> Unit,
    onImeVisibilityChanged: (Boolean) -> Unit,
    onSelectionControllerAvailable: (SelectionController) -> Unit,
    onComposeControllerAvailable: (ComposeController) -> Unit,
    onHyperlinkClick: (String) -> Unit,
    onPasteRequest: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val hostView = LocalView.current
    val theme = remember(preferences.terminalThemeId) {
        TerminalThemes.byId(preferences.terminalThemeId)
    }
    val typeface = remember(preferences.terminalFontFamily, preferences.customFontPath) {
        loadTerminalTypeface(context, preferences.terminalFontFamily, preferences.customFontPath)
    }

    DisposableEffect(hostView, preferences.keepScreenOn) {
        hostView.keepScreenOn = preferences.keepScreenOn
        onDispose {
            hostView.keepScreenOn = false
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

    Terminal(
        terminalEmulator = emulator,
        modifier = modifier,
        typeface = typeface,
        initialFontSize = preferences.terminalFontSizeSp.sp,
        minFontSize = 8.sp,
        maxFontSize = 26.sp,
        backgroundColor = Color(theme.background),
        foregroundColor = Color(theme.foreground),
        keyboardEnabled = true,
        showSoftKeyboard = showSoftKeyboard,
        focusRequester = focusRequester,
        onTerminalTap = onTerminalTap,
        onImeVisibilityChanged = onImeVisibilityChanged,
        modifierManager = modifierState,
        onSelectionControllerAvailable = onSelectionControllerAvailable,
        onHyperlinkClick = onHyperlinkClick,
        onComposeControllerAvailable = onComposeControllerAvailable,
        onPasteRequest = onPasteRequest,
        resizeSuspended = resizeSuspended,
    )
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
