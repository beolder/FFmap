package com.ffmap.app.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Ink = Color(0xFF0F1D33)
val InkSoft = Color(0xFF35445C)
val InkMuted = Color(0xFF6E7B90)
val BrandBlue = Color(0xFF1668F2)
val BrandDeep = Color(0xFF0A49B0)
val BrandSoft = Color(0xFFEAF2FF)
val BrandMist = Color(0xFFF4F8FF)
val AppBackground = Color(0xFFF3F5F9)
val CardLine = Color(0xFFE3E8F0)
val SideSurface = Color(0xFFF1F4F9)
val Teal = Color(0xFF0D9488)
val TealSoft = Color(0xFFE6F7F4)
val Amber = Color(0xFFF59E0B)
val AmberInk = Color(0xFF935D00)
val AmberSoft = Color(0xFFFFF6E5)
val Red = Color(0xFFE5484D)
val RedSoft = Color(0xFFFDECEC)
val RedDeep = Color(0xFFB42318)
val Green = Color(0xFF16A36A)
val White = Color(0xFFFFFFFF)
val MapBackground = Color(0xFFE7EDF5)

private val LightColors = lightColorScheme(
    primary = BrandBlue,
    onPrimary = White,
    primaryContainer = BrandSoft,
    onPrimaryContainer = BrandDeep,
    secondary = Teal,
    onSecondary = White,
    secondaryContainer = TealSoft,
    onSecondaryContainer = Color(0xFF055A51),
    tertiary = Amber,
    onTertiary = White,
    background = AppBackground,
    onBackground = Ink,
    surface = White,
    onSurface = Ink,
    surfaceVariant = SideSurface,
    onSurfaceVariant = InkSoft,
    outline = CardLine,
    outlineVariant = Color(0xFFEDF1F6),
    error = Red,
    onError = White,
    errorContainer = RedSoft,
    onErrorContainer = RedDeep,
)

private val AppTypography = Typography(
    displaySmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 32.sp,
        lineHeight = 38.sp,
        letterSpacing = (-0.4).sp,
    ),
    headlineMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
    ),
    titleLarge = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 26.sp,
    ),
    titleMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp,
    ),
    titleSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp,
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
        fontSize = 13.sp,
        lineHeight = 19.sp,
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
        fontSize = 14.sp,
        lineHeight = 18.sp,
    ),
    labelMedium = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp,
        lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
        fontFamily = FontFamily.Default,
        fontWeight = FontWeight.Medium,
        fontSize = 11.sp,
        lineHeight = 14.sp,
    ),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8),
    small = RoundedCornerShape(12),
    medium = RoundedCornerShape(16),
    large = RoundedCornerShape(22),
    extraLarge = RoundedCornerShape(28),
)

@Composable
fun FFMapTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = LightColors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}
