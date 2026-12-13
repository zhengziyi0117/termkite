package io.github.zhengziyi0117.termkite.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.AppThemeMode

object SemanticColors {
    val Emerald = Color(0xFF22C58B)
    val EmeraldDarkBg = Color(0xFF0E2F24)
    val EmeraldLightBg = Color(0xFFD9F7EB)

    val Amber = Color(0xFFF5A623)
    val AmberDarkBg = Color(0xFF34260D)
    val AmberLightBg = Color(0xFFFFF0D4)

    val Indigo = Color(0xFF7B93FF)
    val IndigoDarkBg = Color(0xFF1C2547)
    val IndigoLightBg = Color(0xFFE4E9FF)

    val Violet = Color(0xFFB388FF)
    val VioletDarkBg = Color(0xFF2B1F47)
    val VioletLightBg = Color(0xFFEDE4FF)

    val Coral = Color(0xFFFF6B7D)
    val CoralDarkBg = Color(0xFF3A1620)
    val CoralLightBg = Color(0xFFFFE2E6)
}

private val MidnightDarkScheme = darkColorScheme(
    primary = Color(0xFF8AA8FF),
    onPrimary = Color(0xFF0A1738),
    primaryContainer = Color(0xFF1B274A),
    onPrimaryContainer = Color(0xFFDCE5FF),
    secondary = Color(0xFF56DDA9),
    onSecondary = Color(0xFF04291C),
    secondaryContainer = Color(0xFF103629),
    onSecondaryContainer = Color(0xFFC5F7E2),
    tertiary = Color(0xFFC4ABFF),
    onTertiary = Color(0xFF25134D),
    tertiaryContainer = Color(0xFF2B204A),
    onTertiaryContainer = Color(0xFFE8DDFF),
    background = Color(0xFF0B0D13),
    onBackground = Color(0xFFEDF0F7),
    surface = Color(0xFF12151E),
    onSurface = Color(0xFFEDF0F7),
    surfaceVariant = Color(0xFF1B1F2E),
    onSurfaceVariant = Color(0xFF98A2BA),
    surfaceContainerLowest = Color(0xFF080A0F),
    surfaceContainerLow = Color(0xFF10131C),
    surfaceContainer = Color(0xFF161A26),
    surfaceContainerHigh = Color(0xFF1E2333),
    surfaceContainerHighest = Color(0xFF272E42),
    outline = Color(0xFF333C54),
    outlineVariant = Color(0xFF22283A),
    error = Color(0xFFFF7A8A),
    onError = Color(0xFF3B0912),
    errorContainer = Color(0xFF43131E),
    onErrorContainer = Color(0xFFFFD9DE),
)

private val CrispLightScheme = lightColorScheme(
    primary = Color(0xFF3655D6),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE2E9FF),
    onPrimaryContainer = Color(0xFF102063),
    secondary = Color(0xFF0C865E),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD4F5E7),
    onSecondaryContainer = Color(0xFF053625),
    tertiary = Color(0xFF6741D9),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFECE3FF),
    onTertiaryContainer = Color(0xFF270E6E),
    background = Color(0xFFF5F7FB),
    onBackground = Color(0xFF141821),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141821),
    surfaceVariant = Color(0xFFEBEFF7),
    onSurfaceVariant = Color(0xFF535C72),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF8F9FD),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFECEFF6),
    surfaceContainerHighest = Color(0xFFE2E6F0),
    outline = Color(0xFFCCD4E3),
    outlineVariant = Color(0xFFE2E7F0),
    error = Color(0xFFD63348),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFE5E8),
    onErrorContainer = Color(0xFF5E0B17),
)

// Crisp native system typography (zero bloated bundled UI fonts).
private val TermKiteTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 23.sp,
        lineHeight = 29.sp,
        letterSpacing = (-0.4).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.5.sp,
        lineHeight = 21.sp,
        letterSpacing = (-0.1).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
    ),
    bodyMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp,
    ),
    bodySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 17.sp,
    ),
    labelLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 11.5.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
    ),
)

@Composable
fun TermKiteTheme(
    themeMode: AppThemeMode,
    dynamicColor: Boolean,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark = when (themeMode) {
        AppThemeMode.SYSTEM -> systemDark
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
    }
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (useDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        useDark -> MidnightDarkScheme
        else -> CrispLightScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = TermKiteTypography,
        content = content,
    )
}
