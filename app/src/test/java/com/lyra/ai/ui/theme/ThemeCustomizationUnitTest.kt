package com.lyra.ai.ui.theme

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeCustomizationUnitTest {

    @Test
    fun allSixAccentThemesProduceDistinctDarkAndLightPalettes() {
        val darkStarts = LyraAccentTheme.entries.map { theme ->
            buildLyraPalette(
                isDark = true,
                accentTheme = theme,
                bgStyle = LyraBackgroundStyle.AURORA_GLOW,
                cornerStyle = LyraCornerStyle.ROUNDED,
                vividGlow = true
            ).accentStart
        }.toSet()
        val lightStarts = LyraAccentTheme.entries.map { theme ->
            buildLyraPalette(
                isDark = false,
                accentTheme = theme,
                bgStyle = LyraBackgroundStyle.VIBRANT_MESH,
                cornerStyle = LyraCornerStyle.PILL,
                vividGlow = false
            ).accentStart
        }.toSet()

        assertEquals(LyraAccentTheme.entries.size, darkStarts.size)
        assertEquals(LyraAccentTheme.entries.size, lightStarts.size)
    }

    @Test
    fun palettePropagatesBackgroundCornerAndVividGlowSettings() {
        val palette = buildLyraPalette(
            isDark = true,
            accentTheme = LyraAccentTheme.CANDY,
            bgStyle = LyraBackgroundStyle.VIBRANT_MESH,
            cornerStyle = LyraCornerStyle.SHARP,
            vividGlow = false
        )

        assertTrue(palette.isDark)
        assertEquals(LyraAccentTheme.CANDY, palette.accentTheme)
        assertEquals(LyraBackgroundStyle.VIBRANT_MESH, palette.bgStyle)
        assertEquals(12.dp, palette.cardCornerDp)
        assertFalse(palette.vividGlow)
    }

    @Test
    fun cornerStylesMatchExpectedDpValues() {
        assertEquals(22, LyraCornerStyle.ROUNDED.cornerDp)
        assertEquals(28, LyraCornerStyle.PILL.cornerDp)
        assertEquals(12, LyraCornerStyle.SHARP.cornerDp)
    }
}
