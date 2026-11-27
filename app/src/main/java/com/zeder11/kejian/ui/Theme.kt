package com.zeder11.kejian.ui

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

val Paper = Color(0xFFF4F6F5)
val Ink = Color(0xFF17252D)
val SecondaryInk = Color(0xFF68747A)
val Brand = Color(0xFF2F6F68)
val Hairline = Color(0xFFDCE3DF)

val CourseLight = listOf(
    Color(0xFFDCE9F2), Color(0xFFE2EEE5), Color(0xFFF4E9C9),
    Color(0xFFF1DFE4), Color(0xFFE8E2F1), Color(0xFFE4E9DC)
)
val CourseDark = listOf(
    Color(0xFF29414F), Color(0xFF2C473A), Color(0xFF4C422B),
    Color(0xFF49333B), Color(0xFF3D354D), Color(0xFF394333)
)

val LocalCardAlpha = compositionLocalOf { 1f }

private val LightColors = lightColorScheme(
    primary = Brand,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9EAE5),
    onPrimaryContainer = Color(0xFF173D38),
    secondary = Color(0xFF52665F),
    secondaryContainer = Color(0xFFDFEAE6),
    onSecondaryContainer = Color(0xFF173D38),
    background = Paper,
    onBackground = Ink,
    surface = Color(0xFFFBFCFB),
    onSurface = Ink,
    surfaceVariant = Color(0xFFE9EEEB),
    onSurfaceVariant = SecondaryInk,
    outline = Hairline,
    outlineVariant = Hairline,
    error = Color(0xFFAA3F46),
    errorContainer = Color(0xFFF6DCDD),
    onErrorContainer = Color(0xFF5E1B20)
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF8AC7BA),
    onPrimary = Color(0xFF113832),
    primaryContainer = Color(0xFF294B44),
    onPrimaryContainer = Color(0xFFD0EAE3),
    secondary = Color(0xFFAABCB5),
    secondaryContainer = Color(0xFF294B44),
    onSecondaryContainer = Color(0xFFD0EAE3),
    background = Color(0xFF111917),
    onBackground = Color(0xFFE3EAE6),
    surface = Color(0xFF18211F),
    onSurface = Color(0xFFE3EAE6),
    surfaceVariant = Color(0xFF26312D),
    onSurfaceVariant = Color(0xFFAAB7B1),
    outline = Color(0xFF3A4742),
    outlineVariant = Color(0xFF3A4742),
    error = Color(0xFFF0A1A6),
    errorContainer = Color(0xFF5C262B),
    onErrorContainer = Color(0xFFF9DADC)
)

@Composable
fun KeJianTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val colors = if (dark) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colors.background.toArgb()
            window.navigationBarColor = colors.background.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(
            displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 38.sp),
            headlineSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 24.sp, lineHeight = 30.sp),
            titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 26.sp),
            titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp),
            bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
            bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp),
            labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 14.sp),
            labelSmall = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 11.sp, lineHeight = 15.sp)
        ),
        shapes = Shapes(
            small = RoundedCornerShape(10),
            medium = RoundedCornerShape(16),
            large = RoundedCornerShape(22)
        ),
        content = content
    )
}
