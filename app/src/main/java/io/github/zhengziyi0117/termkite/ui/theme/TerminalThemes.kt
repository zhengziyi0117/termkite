package io.github.zhengziyi0117.termkite.ui.theme

data class TerminalTheme(
    val id: String,
    val name: String,
    val background: Int,
    val foreground: Int,
    val cursor: Int,
    val ansi: IntArray,
)

object TerminalThemes {
    val all: List<TerminalTheme> = listOf(
        TerminalTheme(
            id = "tokyo_night",
            name = "Tokyo Night",
            background = 0xFF1A1B26.toInt(),
            foreground = 0xFFC0CAF5.toInt(),
            cursor = 0xFF7AA2F7.toInt(),
            ansi = intArrayOf(
                0xFF15161E.toInt(), 0xFFF7768E.toInt(), 0xFF9ECE6A.toInt(), 0xFFE0AF68.toInt(),
                0xFF7AA2F7.toInt(), 0xFFBB9AF7.toInt(), 0xFF7DCFFF.toInt(), 0xFFA9B1D6.toInt(),
                0xFF414868.toInt(), 0xFFF7768E.toInt(), 0xFF9ECE6A.toInt(), 0xFFE0AF68.toInt(),
                0xFF7AA2F7.toInt(), 0xFFBB9AF7.toInt(), 0xFF7DCFFF.toInt(), 0xFFC0CAF5.toInt(),
            ),
        ),
        TerminalTheme(
            id = "catppuccin_mocha",
            name = "Catppuccin Mocha",
            background = 0xFF1E1E2E.toInt(),
            foreground = 0xFFCDD6F4.toInt(),
            cursor = 0xFFF5E0DC.toInt(),
            ansi = intArrayOf(
                0xFF45475A.toInt(), 0xFFF38BA8.toInt(), 0xFFA6E3A1.toInt(), 0xFFF9E2AF.toInt(),
                0xFF89B4FA.toInt(), 0xFFF5C2E7.toInt(), 0xFF94E2D5.toInt(), 0xFFBAC2DE.toInt(),
                0xFF585B70.toInt(), 0xFFF38BA8.toInt(), 0xFFA6E3A1.toInt(), 0xFFF9E2AF.toInt(),
                0xFF89B4FA.toInt(), 0xFFF5C2E7.toInt(), 0xFF94E2D5.toInt(), 0xFFA6ADC8.toInt(),
            ),
        ),
        TerminalTheme(
            id = "amoled_obsidian",
            name = "AMOLED Pure Black",
            background = 0xFF000000.toInt(),
            foreground = 0xFFE6EDF3.toInt(),
            cursor = 0xFF64DDB1.toInt(),
            ansi = intArrayOf(
                0xFF1C2128.toInt(), 0xFFFF7B72.toInt(), 0xFF3FB950.toInt(), 0xFFD29922.toInt(),
                0xFF58A6FF.toInt(), 0xFFBC8CFF.toInt(), 0xFF39C5CF.toInt(), 0xFFB1BAC4.toInt(),
                0xFF6E7681.toInt(), 0xFFFFA198.toInt(), 0xFF56D364.toInt(), 0xFFE3B341.toInt(),
                0xFF79C0FF.toInt(), 0xFFD2A8FF.toInt(), 0xFF56D4DD.toInt(), 0xFFF0F6FC.toInt(),
            ),
        ),
        TerminalTheme(
            id = "dracula",
            name = "Dracula",
            background = 0xFF282A36.toInt(),
            foreground = 0xFFF8F8F2.toInt(),
            cursor = 0xFFBD93F9.toInt(),
            ansi = intArrayOf(
                0xFF21222C.toInt(), 0xFFFF5555.toInt(), 0xFF50FA7B.toInt(), 0xFFF1FA8C.toInt(),
                0xFFBD93F9.toInt(), 0xFFFF79C6.toInt(), 0xFF8BE9FD.toInt(), 0xFFF8F8F2.toInt(),
                0xFF6272A4.toInt(), 0xFFFF6E6E.toInt(), 0xFF69FF94.toInt(), 0xFFFFFFA5.toInt(),
                0xFFD6ACFF.toInt(), 0xFFFF92DF.toInt(), 0xFFA4FFFF.toInt(), 0xFFFFFFFF.toInt(),
            ),
        ),
        TerminalTheme(
            id = "github_light",
            name = "GitHub Light",
            background = 0xFFFFFFFF.toInt(),
            foreground = 0xFF24292F.toInt(),
            cursor = 0xFF0969DA.toInt(),
            ansi = intArrayOf(
                0xFF24292F.toInt(), 0xFFCF222E.toInt(), 0xFF116329.toInt(), 0xFF4D2D00.toInt(),
                0xFF0969DA.toInt(), 0xFF8250DF.toInt(), 0xFF1B7C83.toInt(), 0xFF6E7781.toInt(),
                0xFF57606A.toInt(), 0xFFA40E26.toInt(), 0xFF1A7F37.toInt(), 0xFF633C01.toInt(),
                0xFF218BFF.toInt(), 0xFFA475F9.toInt(), 0xFF3192AA.toInt(), 0xFF8C959F.toInt(),
            ),
        ),
    )

    fun byId(id: String): TerminalTheme = all.find { it.id == id } ?: all.first()

    fun resolveColor(encoded: Long, defaultColor: Int, theme: TerminalTheme): Int {
        if (encoded == 0L) return defaultColor
        if ((encoded and 0x0100_0000L) != 0L) {
            return (0xFF00_0000L or (encoded and 0x00FF_FFFFL)).toInt()
        }
        val idx = (encoded - 1L).toInt()
        if (idx in 0..15) return theme.ansi[idx]
        if (idx in 16..231) {
            val n = idx - 16
            val r = (n / 36)
            val g = (n / 6) % 6
            val b = n % 6
            val rc = if (r == 0) 0 else 55 + r * 40
            val gc = if (g == 0) 0 else 55 + g * 40
            val bc = if (b == 0) 0 else 55 + b * 40
            return (0xFF shl 24) or (rc shl 16) or (gc shl 8) or bc
        }
        if (idx in 232..255) {
            val v = 8 + (idx - 232) * 10
            return (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return defaultColor
    }
}
