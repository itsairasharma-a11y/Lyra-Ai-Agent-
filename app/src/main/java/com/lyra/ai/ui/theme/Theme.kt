package com.lyra.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

@Immutable
data class LyraPalette(
    val isDark: Boolean,
    val bgTop: Color,
    val bgMid: Color,
    val bgBottom: Color,
    val cardSurface: Color,
    val cardHighlight: Color,
    val cardShadow: Color,
    val iconTile: Color,
    val insetCircle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val outline: Color,
    val accentStart: Color,
    val accentEnd: Color,
    val accentPurple: Color,
    val accentPink: Color,
    val accentOrange: Color,
    val accentMint: Color,
    val cyanGlow: Color,
    val yellowBadge: Color,
    val yellowText: Color,
    val success: Color,
    val error: Color,
    val bubbleAssistant: Color,
    val bottomNavBg: Color
)

val DarkLyraPalette = LyraPalette(
    isDark = true,
    bgTop = DarkBgTop,
    bgMid = DarkBgMid,
    bgBottom = DarkBgBottom,
    cardSurface = DarkCardSurface,
    cardHighlight = DarkCardHighlight,
    cardShadow = DarkCardShadow,
    iconTile = DarkIconTile,
    insetCircle = DarkInsetCircle,
    textPrimary = DarkTextPrimary,
    textSecondary = DarkTextSecondary,
    outline = DarkOutline,
    accentStart = LyraBlueStart,
    accentEnd = LyraBlueEnd,
    accentPurple = LyraPurpleAccent,
    accentPink = LyraPinkAccent,
    accentOrange = LyraOrangeAccent,
    accentMint = LyraMintAccent,
    cyanGlow = LyraCyanGlow,
    yellowBadge = LyraYellowBadge,
    yellowText = LyraYellowText,
    success = LyraSuccessGreen,
    error = LyraErrorRed,
    bubbleAssistant = DarkBubbleAssistant,
    bottomNavBg = DarkBottomNavBg
)

val LightLyraPalette = LyraPalette(
    isDark = false,
    bgTop = LightBgTop,
    bgMid = LightBgMid,
    bgBottom = LightBgBottom,
    cardSurface = LightCardSurface,
    cardHighlight = LightCardHighlight,
    cardShadow = LightCardShadow,
    iconTile = LightIconTile,
    insetCircle = LightInsetCircle,
    textPrimary = LightTextPrimary,
    textSecondary = LightTextSecondary,
    outline = LightOutline,
    accentStart = LyraBlueStart,
    accentEnd = Color(0xFF0891B2),
    accentPurple = Color(0xFF7C3AED),
    accentPink = Color(0xFFDB2777),
    accentOrange = Color(0xFFEA580C),
    accentMint = Color(0xFF059669),
    cyanGlow = Color(0xFF0EA5E9),
    yellowBadge = LyraYellowBadge,
    yellowText = LyraYellowText,
    success = Color(0xFF059669),
    error = Color(0xFFDC2626),
    bubbleAssistant = LightBubbleAssistant,
    bottomNavBg = LightBottomNavBg
)

val LocalLyraPalette = staticCompositionLocalOf { DarkLyraPalette }

private val DarkColorScheme = darkColorScheme(
    primary = LyraBlueStart,
    onPrimary = Color.White,
    secondary = LyraYellowBadge,
    onSecondary = LyraYellowText,
    tertiary = LyraCyanGlow,
    background = DarkBgTop,
    onBackground = DarkTextPrimary,
    surface = DarkCardSurface,
    onSurface = DarkTextPrimary,
    surfaceVariant = DarkIconTile,
    onSurfaceVariant = DarkTextSecondary,
    outline = DarkOutline,
    error = LyraErrorRed,
    onError = Color.White
)

private val LightColorScheme = lightColorScheme(
    primary = LyraBlueStart,
    onPrimary = Color.White,
    secondary = LyraYellowBadge,
    onSecondary = LyraYellowText,
    tertiary = LyraBlueEnd,
    background = LightBgTop,
    onBackground = LightTextPrimary,
    surface = LightCardSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightIconTile,
    onSurfaceVariant = LightTextSecondary,
    outline = LightOutline,
    error = Color(0xFFD63B4D),
    onError = Color.White
)

val LyraShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LyraTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val palette = if (isDark) DarkLyraPalette else LightLyraPalette
    val colorScheme = if (isDark) DarkColorScheme else LightColorScheme

    CompositionLocalProvider(LocalLyraPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LyraTypography,
            shapes = LyraShapes,
            content = content
        )
    }
}

object LyraThemeTokens {
    val palette: LyraPalette
        @Composable
        get() = LocalLyraPalette.current
}
