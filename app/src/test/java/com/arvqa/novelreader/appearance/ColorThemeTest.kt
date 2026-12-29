package com.arvqa.novelreader.appearance

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorThemeTest {
    private val schemes = ColorTheme.entries.mapNotNull { theme -> theme.scheme?.let { theme to it } }

    private fun contrast(a: Color, b: Color): Float {
        val (dark, light) = listOf(a.luminance(), b.luminance()).sorted()
        return (light + 0.05f) / (dark + 0.05f)
    }

    /** 4.5 is the least that WCAG asks of text. */
    private fun readable(theme: ColorTheme, colors: ColorScheme) = listOf(
        colors.onSurface to colors.surface,
        colors.onSurface to colors.surfaceContainerHighest,
        colors.onSurfaceVariant to colors.surface,
        colors.onSurfaceVariant to colors.surfaceContainerHigh,
        colors.primary to colors.surface,
        colors.primary to colors.surfaceContainerHigh,
        colors.onPrimary to colors.primary,
        colors.onSecondaryContainer to colors.secondaryContainer,
        colors.onPrimaryContainer to colors.primaryContainer,
        colors.onTertiaryContainer to colors.tertiaryContainer,
        colors.inverseOnSurface to colors.inverseSurface,
        colors.inversePrimary to colors.inverseSurface,
        colors.error to colors.surface,
    ).forEachIndexed { i, (text, behind) -> assertTrue("$theme, pair $i: ${contrast(text, behind)}", contrast(text, behind) >= 4.5f) }

    @Test
    fun textCanBeReadInEveryTheme() = schemes.forEach { (theme, colors) -> readable(theme, colors) }

    @Test
    fun darkThemesAreDark() {
        assertEquals(10, schemes.size)
        schemes.forEach { (theme, colors) -> assertEquals(theme.name, theme.dark, colors.background.luminance() < 0.5f) }
    }
}
