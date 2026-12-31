package com.lyra.ai.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class ThemeMode(val label: String) {
    SYSTEM("System"),
    DARK("Dark"),
    LIGHT("Light")
}

enum class LyraAccentTheme(
    val label: String,
    val subtitle: String,
    val swatchStart: Color,
    val swatchMid: Color,
    val swatchEnd: Color
) {
    AURORA("Aurora", "Indigo · Cyan", Color(0xFF5B8CFF), Color(0xFFA855F7), Color(0xFF22D3EE)),
    SUNSET("Sunset", "Coral · Amber", Color(0xFFFF7A45), Color(0xFFFF4D8D), Color(0xFFFFC145)),
    EMERALD("Emerald", "Mint · Aqua", Color(0xFF10D98A), Color(0xFF22D3EE), Color(0xFF9BE15D)),
    CANDY("Candy", "Pink · Lavender", Color(0xFFFF4DA6), Color(0xFFB06BFF), Color(0xFF4ADEDE)),
    OCEAN("Ocean", "Sapphire · Teal", Color(0xFF3B82F6), Color(0xFF06B6D4), Color(0xFF2DD4BF)),
    SOLAR("Solar", "Gold · Crimson", Color(0xFFFFB703), Color(0xFFFF6D00), Color(0xFFFF3D6E))
}

enum class LyraBackgroundStyle(val label: String) {
    AURORA_GLOW("Aurora"),
    VIBRANT_MESH("Mesh"),
    CLEAN_MINIMAL("Clean")
}

enum class LyraCornerStyle(val label: String, val cornerDp: Int) {
    ROUNDED("Soft", 22),
    PILL("Round", 28),
    SHARP("Crisp", 12)
}

@Immutable
data class LyraPalette(
    val isDark: Boolean,
    val accentTheme: LyraAccentTheme = LyraAccentTheme.AURORA,
    val bgStyle: LyraBackgroundStyle = LyraBackgroundStyle.AURORA_GLOW,
    val cardCornerDp: Dp = 22.dp,
    val vividGlow: Boolean = true,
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

fun buildLyraPalette(
    isDark: Boolean,
    accentTheme: LyraAccentTheme,
    bgStyle: LyraBackgroundStyle,
    cornerStyle: LyraCornerStyle,
    vividGlow: Boolean
): LyraPalette {
    val corner = cornerStyle.cornerDp.dp
    return if (isDark) {
        when (accentTheme) {
            LyraAccentTheme.AURORA -> DarkLyraPalette.copy(
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                accentStart = Color(0xFF5B8CFF),
                accentEnd = Color(0xFF22D3EE),
                accentPurple = Color(0xFFA855F7),
                accentPink = Color(0xFFFF5FA2),
                cyanGlow = Color(0xFF67E8F9)
            )
            LyraAccentTheme.SUNSET -> LyraPalette(
                isDark = true,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFF220E24),
                bgMid = Color(0xFF34142E),
                bgBottom = Color(0xFF2B1B24),
                cardSurface = Color(0xFF351932),
                cardHighlight = Color(0xFF6E2F52),
                cardShadow = Color(0xFF140712),
                iconTile = Color(0xFF4A2241),
                insetCircle = Color(0xFF261024),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFFFD8E4),
                outline = Color(0xFF8C4668),
                accentStart = Color(0xFFFF7A45),
                accentEnd = Color(0xFFFFC145),
                accentPurple = Color(0xFFFF4D8D),
                accentPink = Color(0xFFFF6B9D),
                accentOrange = Color(0xFFFF9F43),
                accentMint = Color(0xFF2EE8A5),
                cyanGlow = Color(0xFFFFC978),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = LyraSuccessGreen,
                error = Color(0xFFFF5C77),
                bubbleAssistant = Color(0xFF3E1E3A),
                bottomNavBg = Color(0xFF1E0C1E)
            )
            LyraAccentTheme.EMERALD -> LyraPalette(
                isDark = true,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFF071E1B),
                bgMid = Color(0xFF0B2F2D),
                bgBottom = Color(0xFF0C2634),
                cardSurface = Color(0xFF0E302F),
                cardHighlight = Color(0xFF1F6E63),
                cardShadow = Color(0xFF041210),
                iconTile = Color(0xFF154542),
                insetCircle = Color(0xFF082120),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFC5F7E8),
                outline = Color(0xFF2C7A6F),
                accentStart = Color(0xFF10D98A),
                accentEnd = Color(0xFF22D3EE),
                accentPurple = Color(0xFF9BE15D),
                accentPink = Color(0xFF2EE8A5),
                accentOrange = Color(0xFFFFC145),
                accentMint = Color(0xFF34F5B1),
                cyanGlow = Color(0xFF6EF5CF),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = Color(0xFF34F5B1),
                error = Color(0xFFFF6B81),
                bubbleAssistant = Color(0xFF123B39),
                bottomNavBg = Color(0xFF061917)
            )
            LyraAccentTheme.CANDY -> LyraPalette(
                isDark = true,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFF1D0D30),
                bgMid = Color(0xFF31144A),
                bgBottom = Color(0xFF1B214A),
                cardSurface = Color(0xFF2E1745),
                cardHighlight = Color(0xFF6F369E),
                cardShadow = Color(0xFF11061D),
                iconTile = Color(0xFF422263),
                insetCircle = Color(0xFF210F33),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFF3D4FF),
                outline = Color(0xFF8348B5),
                accentStart = Color(0xFFFF4DA6),
                accentEnd = Color(0xFF4ADEDE),
                accentPurple = Color(0xFFB06BFF),
                accentPink = Color(0xFFFF72BE),
                accentOrange = Color(0xFFFFA84C),
                accentMint = Color(0xFF56F0C2),
                cyanGlow = Color(0xFFFF9BD6),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = Color(0xFF48F0B4),
                error = Color(0xFFFF5C8A),
                bubbleAssistant = Color(0xFF391D54),
                bottomNavBg = Color(0xFF180B27)
            )
            LyraAccentTheme.OCEAN -> LyraPalette(
                isDark = true,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFF061529),
                bgMid = Color(0xFF0A2444),
                bgBottom = Color(0xFF0B3048),
                cardSurface = Color(0xFF0E294A),
                cardHighlight = Color(0xFF1E5C99),
                cardShadow = Color(0xFF030B17),
                iconTile = Color(0xFF163B66),
                insetCircle = Color(0xFF091D36),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFC5E8FF),
                outline = Color(0xFF2C6AA3),
                accentStart = Color(0xFF3B82F6),
                accentEnd = Color(0xFF2DD4BF),
                accentPurple = Color(0xFF06B6D4),
                accentPink = Color(0xFF38BDF8),
                accentOrange = Color(0xFFFFB74D),
                accentMint = Color(0xFF2DD4BF),
                cyanGlow = Color(0xFF67E8F9),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = Color(0xFF2EE8A5),
                error = Color(0xFFFF6178),
                bubbleAssistant = Color(0xFF12335A),
                bottomNavBg = Color(0xFF051224)
            )
            LyraAccentTheme.SOLAR -> LyraPalette(
                isDark = true,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFF21120B),
                bgMid = Color(0xFF331814),
                bgBottom = Color(0xFF2B1321),
                cardSurface = Color(0xFF361D17),
                cardHighlight = Color(0xFF7D3B26),
                cardShadow = Color(0xFF140905),
                iconTile = Color(0xFF4D2920),
                insetCircle = Color(0xFF26120D),
                textPrimary = Color(0xFFFFFFFF),
                textSecondary = Color(0xFFFFDFC4),
                outline = Color(0xFF995338),
                accentStart = Color(0xFFFFB703),
                accentEnd = Color(0xFFFF3D6E),
                accentPurple = Color(0xFFFF6D00),
                accentPink = Color(0xFFFF5E88),
                accentOrange = Color(0xFFFF8F3D),
                accentMint = Color(0xFF3DE8A7),
                cyanGlow = Color(0xFFFFD166),
                yellowBadge = Color(0xFFFFE066),
                yellowText = Color(0xFF1E1108),
                success = Color(0xFF3DE8A7),
                error = Color(0xFFFF4D6D),
                bubbleAssistant = Color(0xFF42231B),
                bottomNavBg = Color(0xFF1C0F09)
            )
        }
    } else {
        when (accentTheme) {
            LyraAccentTheme.AURORA -> LightLyraPalette.copy(
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow
            )
            LyraAccentTheme.SUNSET -> LyraPalette(
                isDark = false,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFFFFF1EB),
                bgMid = Color(0xFFFFE8F1),
                bgBottom = Color(0xFFFFF4DE),
                cardSurface = Color(0xFFFFFFFF),
                cardHighlight = Color(0xFFFFFFFF),
                cardShadow = Color(0xFFF2C2CE),
                iconTile = Color(0xFFFFE9EF),
                insetCircle = Color(0xFFFFDFE8),
                textPrimary = Color(0xFF2B1020),
                textSecondary = Color(0xFF6B324C),
                outline = Color(0xFFEBADC0),
                accentStart = Color(0xFFF45B2A),
                accentEnd = Color(0xFFDB2777),
                accentPurple = Color(0xFFE11D6D),
                accentPink = Color(0xFFEC4899),
                accentOrange = Color(0xFFEA580C),
                accentMint = Color(0xFF059669),
                cyanGlow = Color(0xFFEA580C),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = Color(0xFF059669),
                error = Color(0xFFDC2626),
                bubbleAssistant = Color(0xFFFFF7F9),
                bottomNavBg = Color(0xFFFFF0F4)
            )
            LyraAccentTheme.EMERALD -> LyraPalette(
                isDark = false,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFFE6FCF4),
                bgMid = Color(0xFFE3F9FC),
                bgBottom = Color(0xFFF0FCE4),
                cardSurface = Color(0xFFFFFFFF),
                cardHighlight = Color(0xFFFFFFFF),
                cardShadow = Color(0xFFAADED0),
                iconTile = Color(0xFFDCF6EE),
                insetCircle = Color(0xFFCDEEE3),
                textPrimary = Color(0xFF092A25),
                textSecondary = Color(0xFF245B53),
                outline = Color(0xFF8FD4C3),
                accentStart = Color(0xFF059669),
                accentEnd = Color(0xFF0891B2),
                accentPurple = Color(0xFF4D9E1E),
                accentPink = Color(0xFF0D9488),
                accentOrange = Color(0xFFD97706),
                accentMint = Color(0xFF059669),
                cyanGlow = Color(0xFF047857),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = Color(0xFF059669),
                error = Color(0xFFDC2626),
                bubbleAssistant = Color(0xFFF4FDF9),
                bottomNavBg = Color(0xFFEAFBF5)
            )
            LyraAccentTheme.CANDY -> LyraPalette(
                isDark = false,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFFFFEAF6),
                bgMid = Color(0xFFF3E8FF),
                bgBottom = Color(0xFFE4F8FF),
                cardSurface = Color(0xFFFFFFFF),
                cardHighlight = Color(0xFFFFFFFF),
                cardShadow = Color(0xFFDFC0F0),
                iconTile = Color(0xFFF6E6FF),
                insetCircle = Color(0xFFEDD6FC),
                textPrimary = Color(0xFF240F38),
                textSecondary = Color(0xFF5A3478),
                outline = Color(0xFFD8B0EE),
                accentStart = Color(0xFFDB2777),
                accentEnd = Color(0xFF0891B2),
                accentPurple = Color(0xFF7C3AED),
                accentPink = Color(0xFFE11D74),
                accentOrange = Color(0xFFEA580C),
                accentMint = Color(0xFF059669),
                cyanGlow = Color(0xFFBE185D),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = Color(0xFF059669),
                error = Color(0xFFDC2626),
                bubbleAssistant = Color(0xFFFDF5FF),
                bottomNavBg = Color(0xFFF9EEFF)
            )
            LyraAccentTheme.OCEAN -> LyraPalette(
                isDark = false,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFFE3F2FF),
                bgMid = Color(0xFFE2F7FB),
                bgBottom = Color(0xFFE3F9F4),
                cardSurface = Color(0xFFFFFFFF),
                cardHighlight = Color(0xFFFFFFFF),
                cardShadow = Color(0xFFA8CEEB),
                iconTile = Color(0xFFDFEEFC),
                insetCircle = Color(0xFFCFE4F8),
                textPrimary = Color(0xFF0A223D),
                textSecondary = Color(0xFF29517A),
                outline = Color(0xFF9AC4E8),
                accentStart = Color(0xFF2563EB),
                accentEnd = Color(0xFF0D9488),
                accentPurple = Color(0xFF0284C7),
                accentPink = Color(0xFF0EA5E9),
                accentOrange = Color(0xFFD97706),
                accentMint = Color(0xFF0D9488),
                cyanGlow = Color(0xFF0369A1),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = Color(0xFF059669),
                error = Color(0xFFDC2626),
                bubbleAssistant = Color(0xFFF3FAFF),
                bottomNavBg = Color(0xFFE9F4FE)
            )
            LyraAccentTheme.SOLAR -> LyraPalette(
                isDark = false,
                accentTheme = accentTheme,
                bgStyle = bgStyle,
                cardCornerDp = corner,
                vividGlow = vividGlow,
                bgTop = Color(0xFFFFF6DF),
                bgMid = Color(0xFFFFECE2),
                bgBottom = Color(0xFFFFE9F0),
                cardSurface = Color(0xFFFFFFFF),
                cardHighlight = Color(0xFFFFFFFF),
                cardShadow = Color(0xFFF0C9AE),
                iconTile = Color(0xFFFFEEDC),
                insetCircle = Color(0xFFFFE2C9),
                textPrimary = Color(0xFF33180A),
                textSecondary = Color(0xFF733C1F),
                outline = Color(0xFFEAB995),
                accentStart = Color(0xFFD97706),
                accentEnd = Color(0xFFE11D48),
                accentPurple = Color(0xFFEA580C),
                accentPink = Color(0xFFE11D48),
                accentOrange = Color(0xFFEA580C),
                accentMint = Color(0xFF059669),
                cyanGlow = Color(0xFFB45309),
                yellowBadge = LyraYellowBadge,
                yellowText = LyraYellowText,
                success = Color(0xFF059669),
                error = Color(0xFFDC2626),
                bubbleAssistant = Color(0xFFFFF8F2),
                bottomNavBg = Color(0xFFFFF1E5)
            )
        }
    }
}

private fun buildColorScheme(palette: LyraPalette): ColorScheme = if (palette.isDark) {
    darkColorScheme(
        primary = palette.accentStart,
        onPrimary = Color.White,
        secondary = palette.yellowBadge,
        onSecondary = palette.yellowText,
        tertiary = palette.cyanGlow,
        background = palette.bgTop,
        onBackground = palette.textPrimary,
        surface = palette.cardSurface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.iconTile,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.outline,
        error = palette.error,
        onError = Color.White
    )
} else {
    lightColorScheme(
        primary = palette.accentStart,
        onPrimary = Color.White,
        secondary = palette.yellowBadge,
        onSecondary = palette.yellowText,
        tertiary = palette.accentEnd,
        background = palette.bgTop,
        onBackground = palette.textPrimary,
        surface = palette.cardSurface,
        onSurface = palette.textPrimary,
        surfaceVariant = palette.iconTile,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.outline,
        error = palette.error,
        onError = Color.White
    )
}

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

val LyraShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun LyraTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    accentTheme: LyraAccentTheme = LyraAccentTheme.AURORA,
    backgroundStyle: LyraBackgroundStyle = LyraBackgroundStyle.AURORA_GLOW,
    cornerStyle: LyraCornerStyle = LyraCornerStyle.ROUNDED,
    vividGlowEnabled: Boolean = true,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val palette = buildLyraPalette(
        isDark = isDark,
        accentTheme = accentTheme,
        bgStyle = backgroundStyle,
        cornerStyle = cornerStyle,
        vividGlow = vividGlowEnabled
    )
    val colorScheme = buildColorScheme(palette)
    val shapes = Shapes(
        small = RoundedCornerShape((cornerStyle.cornerDp - 8).coerceAtLeast(8).dp),
        medium = RoundedCornerShape(cornerStyle.cornerDp.dp),
        large = RoundedCornerShape((cornerStyle.cornerDp + 2).dp),
        extraLarge = RoundedCornerShape((cornerStyle.cornerDp + 6).dp)
    )

    CompositionLocalProvider(LocalLyraPalette provides palette) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = LyraTypography,
            shapes = shapes,
            content = content
        )
    }
}

object LyraThemeTokens {
    val palette: LyraPalette
        @Composable
        get() = LocalLyraPalette.current
}
