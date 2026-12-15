package io.github.zhengziyi0117.termkite.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalMouseTrackerTest {

    @Test
    fun tracksMouseAndAltScreenAcrossSplitChunksAndResetsCleanly() {
        val tracker = TerminalMouseTracker()
        assertFalse(tracker.currentState().mouseTrackingEnabled)
        assertFalse(tracker.currentState().alternateScreen)

        // Split DECSET ?1000;1006h across three chunks
        tracker.feed("\u001b[?10".toByteArray())
        tracker.feed("00;100".toByteArray())
        tracker.feed("6h".toByteArray())

        val sgrMouse = tracker.currentState()
        assertTrue(sgrMouse.mouseTrackingEnabled)
        assertEquals(TerminalMouseEncoding.SGR, sgrMouse.encoding)

        // Enable alt screen (?1049h) and DECCKM (?1h)
        tracker.feed("\u001b[?1049h\u001b[?1h".toByteArray())
        assertTrue(tracker.currentState().alternateScreen)
        assertTrue(tracker.currentState().applicationCursorKeys)

        // Disable mouse tracking (?1000l) while leaving alt screen active
        tracker.feed("\u001b[?1000l".toByteArray())
        assertFalse(tracker.currentState().mouseTrackingEnabled)
        assertTrue(tracker.currentState().alternateScreen)

        // URXVT mode (?1002h + ?1015h + ?1006l)
        tracker.feed("\u001b[?1006l\u001b[?1002;1015h".toByteArray())
        assertTrue(tracker.currentState().mouseTrackingEnabled)
        assertEquals(TerminalMouseEncoding.URXVT, tracker.currentState().encoding)

        // Full RIS reset (\x1bc) clears all modes
        tracker.feed("\u001bc".toByteArray())
        assertEquals(TerminalMouseState(), tracker.currentState())
    }

    @Test
    fun encodesLeftClicksAcrossProtocolsAndRespectsDisabledState() {
        assertArrayEquals(
            ByteArray(0),
            TerminalMouseEncoder.encodeLeftClick(5, 8, TerminalMouseState(mouseTrackingEnabled = false)),
        )

        val sgr = TerminalMouseState(mouseTrackingEnabled = true, encoding = TerminalMouseEncoding.SGR)
        assertEquals(
            "\u001b[<0;12;34M\u001b[<0;12;34m",
            String(TerminalMouseEncoder.encodeLeftClick(12, 34, sgr), Charsets.US_ASCII),
        )

        val urxvt = TerminalMouseState(mouseTrackingEnabled = true, encoding = TerminalMouseEncoding.URXVT)
        assertEquals(
            "\u001b[32;4;9M\u001b[35;4;9M",
            String(TerminalMouseEncoder.encodeLeftClick(4, 9, urxvt), Charsets.US_ASCII),
        )

        val x10 = TerminalMouseState(mouseTrackingEnabled = true, encoding = TerminalMouseEncoding.X10)
        // Clamps coordinates to 223 before adding 32 -> 255
        val expectedX10 = byteArrayOf(
            0x1B, '['.code.toByte(), 'M'.code.toByte(), 32.toByte(), (32 + 223).toByte(), (32 + 2).toByte(),
            0x1B, '['.code.toByte(), 'M'.code.toByte(), 35.toByte(), (32 + 223).toByte(), (32 + 2).toByte(),
        )
        assertArrayEquals(expectedX10, TerminalMouseEncoder.encodeLeftClick(300, 2, x10))
    }

    @Test
    fun encodesWheelStepsAndAlternateScreenArrowFallbacks() {
        val sgr = TerminalMouseState(mouseTrackingEnabled = true, encoding = TerminalMouseEncoding.SGR)
        assertEquals(
            "\u001b[<64;10;20M",
            String(TerminalMouseEncoder.encodeWheelStep(up = true, col1Based = 10, row1Based = 20, state = sgr), Charsets.US_ASCII),
        )
        assertEquals(
            "\u001b[<65;10;20M",
            String(TerminalMouseEncoder.encodeWheelStep(up = false, col1Based = 10, row1Based = 20, state = sgr), Charsets.US_ASCII),
        )

        val altNormal = TerminalMouseState(alternateScreen = true, applicationCursorKeys = false)
        assertEquals(
            "\u001b[A",
            String(TerminalMouseEncoder.encodeWheelStep(up = true, col1Based = 1, row1Based = 1, state = altNormal), Charsets.US_ASCII),
        )
        assertEquals(
            "\u001b[B",
            String(TerminalMouseEncoder.encodeWheelStep(up = false, col1Based = 1, row1Based = 1, state = altNormal), Charsets.US_ASCII),
        )

        val altAppCursor = TerminalMouseState(alternateScreen = true, applicationCursorKeys = true)
        assertEquals(
            "\u001bOA",
            String(TerminalMouseEncoder.encodeWheelStep(up = true, col1Based = 1, row1Based = 1, state = altAppCursor), Charsets.US_ASCII),
        )

        // Normal shell screen without mouse tracking returns empty so termlib handles local scrollback
        assertArrayEquals(
            ByteArray(0),
            TerminalMouseEncoder.encodeWheelStep(up = true, col1Based = 1, row1Based = 1, state = TerminalMouseState()),
        )
    }
}
