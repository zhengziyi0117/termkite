package io.github.zhengziyi0117.termkite.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zhengziyi0117.termkite.data.AppThemeMode

/**
 * Restrained semantic accents used strictly for live status dots and telemetry indicators,
 * never as noisy full-bleed borders across cards.
 */
object SemanticColors {
    val Emerald = Color(0xFF22C58B)
    val EmeraldDarkBg = Color(0xFF102A21)
    val EmeraldLightBg = Color(0xFFDDF6EC)

    val Amber = Color(0xFFF0A12E)
    val AmberDarkBg = Color(0xFF2E220D)
    val AmberLightBg = Color(0xFFFFF1D6)

    val Indigo = Color(0xFF7B93FF)
    val IndigoDarkBg = Color(0xFF1A2240)
    val IndigoLightBg = Color(0xFFE6EBFF)

    val Violet = Color(0xFFA78BFA)
    val VioletDarkBg = Color(0xFF251D3D)
    val VioletLightBg = Color(0xFFEEE8FF)

    val Coral = Color(0xFFFF6B7D)
    val CoralDarkBg = Color(0xFF38161E)
    val CoralLightBg = Color(0xFFFFE4E8)
}

/**
 * Material 3 Expressive inspired neutral-tonal dark scheme with crisp surface elevation steps.
 */
private val ExpressiveDarkScheme = darkColorScheme(
    primary = Color(0xFFA8C7FA),
    onPrimary = Color(0xFF062E6F),
    primaryContainer = Color(0xFF1E3A6D),
    onPrimaryContainer = Color(0xFFD3E3FD),
    secondary = Color(0xFFC2E7FF),
    onSecondary = Color(0xFF003355),
    secondaryContainer = Color(0xFF1E3345),
    onSecondaryContainer = Color(0xFFD7EEFF),
    tertiary = Color(0xFFD0BCFF),
    onTertiary = Color(0xFF381E72),
    tertiaryContainer = Color(0xFF362759),
    onTertiaryContainer = Color(0xFFEADDFF),
    background = Color(0xFF0F1115),
    onBackground = Color(0xFFE6E9F0),
    surface = Color(0xFF0F1115),
    onSurface = Color(0xFFE6E9F0),
    surfaceVariant = Color(0xFF1C2029),
    onSurfaceVariant = Color(0xFF9BA3B4),
    surfaceContainerLowest = Color(0xFF0B0D10),
    surfaceContainerLow = Color(0xFF151820),
    surfaceContainer = Color(0xFF1A1E27),
    surfaceContainerHigh = Color(0xFF232834),
    surfaceContainerHighest = Color(0xFF2C3240),
    outline = Color(0xFF424A5C),
    outlineVariant = Color(0xFF282E3B),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF53181C),
    onErrorContainer = Color(0xFFFFDAD6),
)

/**
 * Material 3 Expressive clean light scheme with distinct tonal container contrast (borderless cards).
 */
private val ExpressiveLightScheme = lightColorScheme(
    primary = Color(0xFF1B6EF3),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFDCE8FF),
    onPrimaryContainer = Color(0xFF072B6B),
    secondary = Color(0xFF0B6A8A),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD5EEFA),
    onSecondaryContainer = Color(0xFF052B3B),
    tertiary = Color(0xFF6741D9),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFECE3FF),
    onTertiaryContainer = Color(0xFF270E6E),
    background = Color(0xFFF4F6FA),
    onBackground = Color(0xFF13161C),
    surface = Color(0xFFF4F6FA),
    onSurface = Color(0xFF13161C),
    surfaceVariant = Color(0xFFE6EAF2),
    onSurfaceVariant = Color(0xFF5A6376),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFAFBFD),
    surfaceContainer = Color(0xFFFFFFFF),
    surfaceContainerHigh = Color(0xFFECEFF5),
    surfaceContainerHighest = Color(0xFFE2E6EF),
    outline = Color(0xFFBFC7D6),
    outlineVariant = Color(0xFFDCE1EC),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

private val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

/**
 * Clean Material 3 Expressive emphasized scale using native system font (zero bundled UI fonts).
 */
private val TermKiteTypography = Typography(
    headlineSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.5).sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 26.sp,
        letterSpacing = (-0.35).sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp,
        lineHeight = 20.sp,
        letterSpacing = (-0.15).sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 13.5.sp,
        lineHeight = 18.sp,
    ),
    bodyLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp,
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
        lineHeight = 15.sp,
        letterSpacing = 0.2.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp,
        letterSpacing = 0.2.sp,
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
        useDark -> ExpressiveDarkScheme
        else -> ExpressiveLightScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = TermKiteTypography,
        shapes = ExpressiveShapes,
        content = content,
    )
}
