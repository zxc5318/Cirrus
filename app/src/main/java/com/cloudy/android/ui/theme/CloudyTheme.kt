package com.cloudy.android.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.cloudy.android.model.ThemeMode

val CloudySerif = FontFamily.Serif
val CloudySans = FontFamily.SansSerif

private val CloudyTypography = Typography(
    displayLarge = TextStyle(
        fontFamily = CloudySerif,
        fontWeight = FontWeight.Bold,
        fontSize = 40.sp,
        lineHeight = 46.sp,
        letterSpacing = (-0.5).sp
    ),
    headlineLarge = TextStyle(
        fontFamily = CloudySerif,
        fontWeight = FontWeight.Bold,
        fontSize = 28.sp,
        lineHeight = 34.sp,
        letterSpacing = (-0.3).sp
    ),
    headlineMedium = TextStyle(
        fontFamily = CloudySerif,
        fontWeight = FontWeight.Bold,
        fontSize = 23.sp,
        lineHeight = 30.sp
    ),
    titleLarge = TextStyle(
        fontFamily = CloudySerif,
        fontWeight = FontWeight.SemiBold,
        fontSize = 20.sp,
        lineHeight = 26.sp
    ),
    titleMedium = TextStyle(
        fontFamily = CloudySerif,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyLarge = TextStyle(
        fontFamily = CloudySans,
        fontWeight = FontWeight.Normal,
        fontSize = 15.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = CloudySans,
        fontWeight = FontWeight.Normal,
        fontSize = 13.5.sp,
        lineHeight = 19.sp
    ),
    bodySmall = TextStyle(
        fontFamily = CloudySans,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelMedium = TextStyle(
        fontFamily = CloudySans,
        fontWeight = FontWeight.Medium,
        fontSize = 12.sp,
        lineHeight = 16.sp
    ),
    labelSmall = TextStyle(
        fontFamily = CloudySans,
        fontWeight = FontWeight.Medium,
        fontSize = 10.5.sp,
        lineHeight = 14.sp
    )
)

val LocalCloudyAccent = staticCompositionLocalOf { Color(0xFFE0606A) }
val LocalCloudyAmbient = staticCompositionLocalOf { Color(0xFFE0606A) }

@Composable
fun CloudyTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentColor: Color = Color(0xFFE0606A),
    ambientColor: Color = accentColor,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val cubicOut = CubicBezierEasing(.33f, 1f, .68f, 1f)
    val accent by animateColorAsState(accentColor, tween(700, easing = cubicOut), label = "cover accent")
    val ambient by animateColorAsState(ambientColor, tween(700, easing = cubicOut), label = "cover ambient")
    val onAccent = if (accent.luminance() > 0.48f) Color(0xFF141519) else Color.White
    val scheme = if (dark) darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        secondary = Color(0xFFD1B8CD),
        tertiary = Color(0xFFAAC4DF),
        background = Color(0xFF111216),
        onBackground = Color(0xFFF3F3F5),
        surface = Color(0xFF1A1B21),
        onSurface = Color(0xFFF3F3F5),
        surfaceVariant = Color(0xFF24262E),
        onSurfaceVariant = Color(0xFFA8ABB6),
        outline = Color(0xFF474A57),
    ) else lightColorScheme(
        primary = accent,
        onPrimary = onAccent,
        secondary = Color(0xFF75546D),
        tertiary = Color(0xFF45617C),
        background = Color(0xFFECEFF2),
        onBackground = Color(0xFF181A1F),
        surface = Color(0xFFF8F9FA),
        onSurface = Color(0xFF181A1F),
        surfaceVariant = Color(0xFFE1E5EA),
        onSurfaceVariant = Color(0xFF606570),
        outline = Color(0xFFC2C7D0),
    )
    CompositionLocalProvider(LocalCloudyAccent provides accent, LocalCloudyAmbient provides ambient) {
        MaterialTheme(colorScheme = scheme, typography = CloudyTypography, content = content)
    }
}
