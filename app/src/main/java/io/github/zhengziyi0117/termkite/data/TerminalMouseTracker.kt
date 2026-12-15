package io.github.zhengziyi0117.termkite.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class TerminalMouseEncoding {
    X10,
    URXVT,
    SGR,
}

data class TerminalMouseState(
    val mouseTrackingEnabled: Boolean = false,
    val encoding: TerminalMouseEncoding = TerminalMouseEncoding.X10,
    val alternateScreen: Boolean = false,
    val alternateScrollMode: Boolean = false,
    val applicationCursorKeys: Boolean = false,
)

/**
 * Stateful incremental ANSI CSI private-mode tracker (`DECSET`/`DECRST`) over raw PTY bytes.
 *
 * Tracks mouse tracking protocols (`?9`, `?1000`, `?1002`, `?1003`, `?1006`, `?1015`),
 * alternate screen (`?47`, `?1047`, `?1049`), alternate scroll (`?1007`), and DECCKM (`?1`)
 * safely across arbitrary read-chunk boundaries.
 */
class TerminalMouseTracker {
    private enum class ParsePhase {
        IDLE,
        ESC,
        CSI_INIT,
        CSI_PRIV,
    }

    private val _state = MutableStateFlow(TerminalMouseState())
    val state: StateFlow<TerminalMouseState> = _state.asStateFlow()

    private val lock = Any()
    private var phase = ParsePhase.IDLE
    private val paramBuf = StringBuilder(32)

    private var mouseX10 = false
    private var mouseVt200 = false
    private var mouseBtnEvent = false
    private var mouseAnyEvent = false
    private var mouseSgr = false
    private var mouseUrxvt = false
    private var altScreen47 = false
    private var altScreen1047 = false
    private var altScreen1049 = false
    private var altScroll = false
    private var appCursorKeys = false

    fun currentState(): TerminalMouseState = _state.value

    fun feed(bytes: ByteArray, length: Int = bytes.size) {
        if (length <= 0) return
        val nextSnapshot = synchronized(lock) {
            val prevSnapshot = _state.value
            val limit = length.coerceAtMost(bytes.size)
            for (i in 0 until limit) {
                val b = bytes[i].toInt() and 0xFF
                when (phase) {
                    ParsePhase.IDLE -> {
                        if (b == 0x1B) {
                            phase = ParsePhase.ESC
                        }
                    }

                    ParsePhase.ESC -> {
                        when (b) {
                            0x5B -> phase = ParsePhase.CSI_INIT // '['
                            0x63 -> { // 'c' (RIS full terminal reset)
                                resetAllLocked()
                                phase = ParsePhase.IDLE
                            }
                            0x1B -> phase = ParsePhase.ESC
                            else -> phase = ParsePhase.IDLE
                        }
                    }

                    ParsePhase.CSI_INIT -> {
                        when (b) {
                            0x3F -> { // '?'
                                paramBuf.setLength(0)
                                phase = ParsePhase.CSI_PRIV
                            }
                            0x1B -> phase = ParsePhase.ESC
                            else -> phase = ParsePhase.IDLE
                        }
                    }

                    ParsePhase.CSI_PRIV -> {
                        when {
                            b in 0x30..0x39 || b == 0x3B -> { // '0'..'9' or ';'
                                if (paramBuf.length < 64) {
                                    paramBuf.append(b.toChar())
                                } else {
                                    paramBuf.setLength(0)
                                    phase = ParsePhase.IDLE
                                }
                            }
                            b == 0x68 -> { // 'h' DECSET
                                applyModesLocked(enable = true)
                                paramBuf.setLength(0)
                                phase = ParsePhase.IDLE
                            }
                            b == 0x6C -> { // 'l' DECRST
                                applyModesLocked(enable = false)
                                paramBuf.setLength(0)
                                phase = ParsePhase.IDLE
                            }
                            b == 0x1B -> {
                                paramBuf.setLength(0)
                                phase = ParsePhase.ESC
                            }
                            else -> {
                                paramBuf.setLength(0)
                                phase = ParsePhase.IDLE
                            }
                        }
                    }
                }
            }
            val current = buildSnapshotLocked()
            if (current != prevSnapshot) current else null
        }
        if (nextSnapshot != null) {
            _state.value = nextSnapshot
        }
    }

    private fun resetAllLocked() {
        mouseX10 = false
        mouseVt200 = false
        mouseBtnEvent = false
        mouseAnyEvent = false
        mouseSgr = false
        mouseUrxvt = false
        altScreen47 = false
        altScreen1047 = false
        altScreen1049 = false
        altScroll = false
        appCursorKeys = false
    }

    private fun applyModesLocked(enable: Boolean) {
        if (paramBuf.isEmpty()) return
        var acc = 0
        var hasDigits = false
        for (idx in 0..paramBuf.length) {
            val ch = if (idx < paramBuf.length) paramBuf[idx] else ';'
            if (ch == ';') {
                if (hasDigits) {
                    applySingleModeLocked(acc, enable)
                }
                acc = 0
                hasDigits = false
            } else {
                val digit = ch - '0'
                if (digit in 0..9) {
                    acc = (acc * 10 + digit).coerceAtMost(99_999)
                    hasDigits = true
                }
            }
        }
    }

    private fun applySingleModeLocked(mode: Int, enable: Boolean) {
        when (mode) {
            1 -> appCursorKeys = enable
            9 -> mouseX10 = enable
            47 -> altScreen47 = enable
            1000 -> mouseVt200 = enable
            1002 -> mouseBtnEvent = enable
            1003 -> mouseAnyEvent = enable
            1006 -> mouseSgr = enable
            1007 -> altScroll = enable
            1015 -> mouseUrxvt = enable
            1047 -> altScreen1047 = enable
            1049 -> altScreen1049 = enable
        }
    }

    private fun buildSnapshotLocked(): TerminalMouseState {
        val tracking = mouseX10 || mouseVt200 || mouseBtnEvent || mouseAnyEvent
        val encoding = when {
            mouseSgr -> TerminalMouseEncoding.SGR
            mouseUrxvt -> TerminalMouseEncoding.URXVT
            else -> TerminalMouseEncoding.X10
        }
        val altScreen = altScreen47 || altScreen1047 || altScreen1049
        return TerminalMouseState(
            mouseTrackingEnabled = tracking,
            encoding = encoding,
            alternateScreen = altScreen,
            alternateScrollMode = altScroll,
            applicationCursorKeys = appCursorKeys,
        )
    }
}

object TerminalMouseEncoder {
    fun encodeLeftClick(
        col1Based: Int,
        row1Based: Int,
        state: TerminalMouseState,
    ): ByteArray {
        if (!state.mouseTrackingEnabled) return ByteArray(0)
        val c = col1Based.coerceAtLeast(1)
        val r = row1Based.coerceAtLeast(1)
        return when (state.encoding) {
            TerminalMouseEncoding.SGR -> "\u001b[<0;$c;${r}M\u001b[<0;$c;${r}m".toByteArray(Charsets.US_ASCII)
            TerminalMouseEncoding.URXVT -> "\u001b[32;$c;${r}M\u001b[35;$c;${r}M".toByteArray(Charsets.US_ASCII)
            TerminalMouseEncoding.X10 -> {
                val cx = (32 + c.coerceAtMost(223)).toByte()
                val rx = (32 + r.coerceAtMost(223)).toByte()
                byteArrayOf(
                    0x1B, '['.code.toByte(), 'M'.code.toByte(), 32.toByte(), cx, rx,
                    0x1B, '['.code.toByte(), 'M'.code.toByte(), 35.toByte(), cx, rx,
                )
            }
        }
    }

    fun encodeWheelStep(
        up: Boolean,
        col1Based: Int,
        row1Based: Int,
        state: TerminalMouseState,
    ): ByteArray {
        val c = col1Based.coerceAtLeast(1)
        val r = row1Based.coerceAtLeast(1)
        if (state.mouseTrackingEnabled) {
            val sgrButton = if (up) 64 else 65
            return when (state.encoding) {
                TerminalMouseEncoding.SGR -> "\u001b[<$sgrButton;$c;${r}M".toByteArray(Charsets.US_ASCII)
                TerminalMouseEncoding.URXVT -> {
                    val urxvtButton = if (up) 96 else 97
                    "\u001b[$urxvtButton;$c;${r}M".toByteArray(Charsets.US_ASCII)
                }
                TerminalMouseEncoding.X10 -> {
                    val cx = (32 + c.coerceAtMost(223)).toByte()
                    val rx = (32 + r.coerceAtMost(223)).toByte()
                    byteArrayOf(
                        0x1B,
                        '['.code.toByte(),
                        'M'.code.toByte(),
                        (32 + sgrButton).toByte(),
                        cx,
                        rx,
                    )
                }
            }
        }
        if (state.alternateScreen) {
            val seq = if (state.applicationCursorKeys) {
                if (up) "\u001bOA" else "\u001bOB"
            } else {
                if (up) "\u001b[A" else "\u001b[B"
            }
            return seq.toByteArray(Charsets.US_ASCII)
        }
        return ByteArray(0)
    }
}
