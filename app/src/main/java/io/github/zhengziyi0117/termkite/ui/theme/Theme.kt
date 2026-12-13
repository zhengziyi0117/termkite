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

private val MidnightDarkScheme = darkColorScheme(
    primary = Color(0xFF8AA8FF),
    onPrimary = Color(0xFF0E1B3D),
    primaryContainer = Color(0xFF1F2B4D),
    onPrimaryContainer = Color(0xFFD8E2FF),
    secondary = Color(0xFF64DDB1),
    onSecondary = Color(0xFF052B1E),
    secondaryContainer = Color(0xFF133A2D),
    onSecondaryContainer = Color(0xFFC3F5E0),
    tertiary = Color(0xFFC0A6FF),
    background = Color(0xFF0E1016),
    onBackground = Color(0xFFEAECEF),
    surface = Color(0xFF151822),
    onSurface = Color(0xFFEAECEF),
    surfaceVariant = Color(0xFF1E2230),
    onSurfaceVariant = Color(0xFF9EA6BC),
    surfaceContainerLowest = Color(0xFF0A0C11),
    surfaceContainerLow = Color(0xFF131620),
    surfaceContainer = Color(0xFF181C28),
    surfaceContainerHigh = Color(0xFF202535),
    surfaceContainerHighest = Color(0xFF282F42),
    outline = Color(0xFF333A4F),
    outlineVariant = Color(0xFF242A3A),
    error = Color(0xFFFF7A8A),
    onError = Color(0xFF3B0912),
)

private val CrispLightScheme = lightColorScheme(
    primary = Color(0xFF3B5BDB),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFE3EAFF),
    onPrimaryContainer = Color(0xFF122368),
    secondary = Color(0xFF0E8A61),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD6F5E8),
    onSecondaryContainer = Color(0xFF063826),
    tertiary = Color(0xFF6741D9),
    background = Color(0xFFF6F7FB),
    onBackground = Color(0xFF161922),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF161922),
    surfaceVariant = Color(0xFFECEFF6),
    onSurfaceVariant = Color(0xFF565E73),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF3F5FA),
    surfaceContainer = Color(0xFFECEFF6),
    surfaceContainerHigh = Color(0xFFE4E8F1),
    surfaceContainerHighest = Color(0xFFDCE1EC),
    outline = Color(0xFFCFD6E4),
    outlineVariant = Color(0xFFE3E7F0),
    error = Color(0xFFD63348),
    onError = Color(0xFFFFFFFF),
)

// Pure system default typography (crisp native sans-serif + CJK rendering, zero custom UI font overhead).
private val TermKiteTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 22.sp,
        lineHeight = 28.sp,
        letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 19.sp,
        lineHeight = 24.sp,
        letterSpacing = (-0.2).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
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
        lineHeight = 16.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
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
