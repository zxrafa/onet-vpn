package com.onet.vpn.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

@Immutable
data class ONetPalette(
    val backgroundTop: Color,
    val backgroundBottom: Color,
    val glassSurface: Color,
    val glassSurfaceElevated: Color,
    val glassBorder: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val connected: Color,
    val connecting: Color,
    val error: Color,
    val pillNeutralBg: Color,
    val isDark: Boolean
)

private val LightPalette = ONetPalette(
    backgroundTop = Color(0xFFF8FAFC),
    backgroundBottom = Color(0xFFEDF1F7),
    glassSurface = Color(0xD6FFFFFF),
    glassSurfaceElevated = Color(0xEBFFFFFF),
    glassBorder = Color(0xFFDCE2EB),
    textPrimary = Color(0xFF0F172A),
    textSecondary = Color(0xFF5A6778),
    accent = Color(0xFF0066FF),
    connected = Color(0xFF129E6B),
    connecting = Color(0xFFC97A10),
    error = Color(0xFFD63638),
    pillNeutralBg = Color(0xFFE7ECF3),
    isDark = false
)

private val DarkPalette = ONetPalette(
    backgroundTop = Color(0xFF0E1319),
    backgroundBottom = Color(0xFF090D12),
    glassSurface = Color(0xD1151B23),
    glassSurfaceElevated = Color(0xE61B232E),
    glassBorder = Color(0xFF26303D),
    textPrimary = Color(0xFFF2F5F9),
    textSecondary = Color(0xFF8F9CAE),
    accent = Color(0xFF3B8BFF),
    connected = Color(0xFF22C088),
    connecting = Color(0xFFE59D34),
    error = Color(0xFFEF5350),
    pillNeutralBg = Color(0xFF1E2733),
    isDark = true
)

val LocalONetPalette = staticCompositionLocalOf { LightPalette }

private val LightColorScheme = lightColorScheme(
    primary = Color(0xFF0066FF),
    onPrimary = Color.White,
    background = Color(0xFFF4F6F9),
    onBackground = Color(0xFF0F172A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFE9EEF5),
    onSurfaceVariant = Color(0xFF5A6778),
    outline = Color(0xFFD3DCE8),
    error = Color(0xFFD63638)
)

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF3B8BFF),
    onPrimary = Color(0xFF071324),
    background = Color(0xFF0B0F14),
    onBackground = Color(0xFFF2F5F9),
    surface = Color(0xFF151B23),
    onSurface = Color(0xFFF2F5F9),
    surfaceVariant = Color(0xFF1D2631),
    onSurfaceVariant = Color(0xFF8F9CAE),
    outline = Color(0xFF2A3544),
    error = Color(0xFFEF5350)
)

private val ONetTypography = Typography(
    headlineLarge = TextStyle(
        fontSize = 30.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.6).sp,
        lineHeight = 36.sp
    ),
    titleLarge = TextStyle(
        fontSize = 20.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.3).sp
    ),
    titleMedium = TextStyle(
        fontSize = 15.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = (-0.1).sp
    ),
    bodyMedium = TextStyle(
        fontSize = 14.sp,
        fontWeight = FontWeight.Normal,
        lineHeight = 20.sp
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.2.sp
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.4.sp
    )
)

@Composable
fun ONetTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    val palette = if (darkTheme) DarkPalette else LightPalette
    val colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalONetPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = ONetTypography,
            content = content
        )
    }
}
