package io.github.zhengziyi0117.termkite.data

import android.os.Looper
import androidx.compose.ui.graphics.Color
import io.github.zhengziyi0117.termkite.nativecore.RustBridge
import io.github.zhengziyi0117.termkite.ui.theme.TerminalTheme
import io.github.zhengziyi0117.termkite.ui.theme.TerminalThemes
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.connectbot.terminal.InlineImages
import org.connectbot.terminal.TerminalEmulator
import org.connectbot.terminal.TerminalEmulatorFactory
import java.util.concurrent.ConcurrentHashMap

/**
 * Owns per-SSH-session [TerminalEmulator] instances and their background PTY byte pumps so
 * terminal state, scrollback, and running TUI screens survive tab switches and navigation.
 */
class TerminalSessionHost(
    private val scope: CoroutineScope,
    private val onOsc52Copy: (String) -> Unit,
    private val onBell: (Long) -> Unit,
) {
    private class Entry(
        val sessionId: Long,
        val emulator: TerminalEmulator,
        @Volatile var disposed: Boolean = false,
        var pumpJob: Job? = null,
        var resizeJob: Job? = null,
        var lastSentResize: Pair<Int, Int>? = null,
        var appliedThemeId: String = "",
        var appliedCursorStyle: CursorStyle? = null,
    )

    private val lock = Any()
    private val entries = ConcurrentHashMap<Long, Entry>()

    fun getOrCreateEmulator(sessionId: Long, preferences: AppPreferences): TerminalEmulator {
        val existing = entries[sessionId]
        if (existing != null && !existing.disposed) {
            return existing.emulator
        }

        val entry = synchronized(lock) {
            entries[sessionId]?.takeUnless { it.disposed }?.let { return it.emulator }
            val theme = TerminalThemes.byId(preferences.terminalThemeId)
            val emulator = TerminalEmulatorFactory.create(
                looper = Looper.getMainLooper(),
                initialRows = 32,
                initialCols = 80,
                defaultForeground = Color(theme.foreground),
                defaultBackground = Color(theme.background),
                onKeyboardInput = { bytes ->
                    if (bytes.isNotEmpty()) {
                        RustBridge.sendInput(sessionId, bytes)
                    }
                },
                onBell = { onBell(sessionId) },
                onResize = { dims -> scheduleDebouncedResize(sessionId, dims.rows, dims.columns) },
                onClipboardCopy = onOsc52Copy,
                autoDetectUrls = true,
                boldAsBright = true,
                inlineImages = InlineImages.Off,
            )
            applyThemeLocked(emulator, theme)
            runCatching { emulator.writeInput(cursorStyleEscapeSequence(preferences.cursorStyle)) }

            val created = Entry(
                sessionId = sessionId,
                emulator = emulator,
                appliedThemeId = theme.id,
                appliedCursorStyle = preferences.cursorStyle,
            )
            entries[sessionId] = created
            created.pumpJob = startPumpJob(created)
            created
        }
        return entry.emulator
    }

    fun applyThemeAndCursorToAll(preferences: AppPreferences) {
        val theme = TerminalThemes.byId(preferences.terminalThemeId)
        val snapshot = entries.values.toList()
        for (entry in snapshot) {
            if (entry.disposed) continue
            if (entry.appliedThemeId != theme.id) {
                applyThemeLocked(entry.emulator, theme)
                entry.appliedThemeId = theme.id
            }
            if (entry.appliedCursorStyle != preferences.cursorStyle) {
                runCatching { entry.emulator.writeInput(cursorStyleEscapeSequence(preferences.cursorStyle)) }
                entry.appliedCursorStyle = preferences.cursorStyle
            }
        }
    }

    fun disposeSession(sessionId: Long) {
        val removed = synchronized(lock) {
            entries.remove(sessionId)?.also { it.disposed = true }
        } ?: return
        removed.pumpJob?.cancel()
        removed.resizeJob?.cancel()
        runCatching { removed.emulator.close() }
    }

    fun disposeAll() {
        val all = synchronized(lock) {
            val list = entries.values.toList()
            list.forEach { it.disposed = true }
            entries.clear()
            list
        }
        for (entry in all) {
            entry.pumpJob?.cancel()
            entry.resizeJob?.cancel()
            runCatching { entry.emulator.close() }
        }
    }

    private fun applyThemeLocked(emulator: TerminalEmulator, theme: TerminalTheme) {
        runCatching {
            emulator.applyColorScheme(
                ansiColors = theme.ansi,
                defaultForeground = theme.foreground,
                defaultBackground = theme.background,
            )
        }
    }

    private fun scheduleDebouncedResize(sessionId: Long, rows: Int, cols: Int) {
        val entry = entries[sessionId] ?: return
        if (entry.disposed) return
        val clampedRows = rows.coerceIn(4, 500)
        val clampedCols = cols.coerceIn(10, 500)
        val target = clampedRows to clampedCols
        if (entry.lastSentResize == target && entry.resizeJob?.isActive != true) {
            return
        }
        entry.resizeJob?.cancel()
        entry.resizeJob = scope.launch(Dispatchers.IO) {
            delay(90)
            if (entry.disposed || !isActive) return@launch
            if (entry.lastSentResize != target) {
                entry.lastSentResize = target
                RustBridge.resize(sessionId, clampedRows, clampedCols)
            }
        }
    }

    private fun startPumpJob(entry: Entry): Job = scope.launch(Dispatchers.IO) {
        var idleStreak = 0
        var burstChunks = 0
        while (isActive && !entry.disposed) {
            val bytes = RustBridge.drainOutput(entry.sessionId)
            if (bytes != null && bytes.isNotEmpty()) {
                idleStreak = 0
                if (entry.disposed) break
                val wrote = runCatching {
                    entry.emulator.writeInput(bytes)
                    true
                }.getOrDefault(false)
                if (!wrote) break
                if (bytes.size >= 65536 && burstChunks < 8) {
                    burstChunks++
                    continue
                }
                burstChunks = 0
                delay(8)
            } else {
                burstChunks = 0
                idleStreak = (idleStreak + 1).coerceAtMost(6)
                val sleepMs = when {
                    idleStreak <= 2 -> 16L
                    idleStreak <= 4 -> 32L
                    else -> 60L
                }
                delay(sleepMs)
            }
        }
    }
}
