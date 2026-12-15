package com.akira.island.island

import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeminiPaletteTest {
    @Test fun fallsBackToClassicPaletteWithoutSystemColors() {
        assertEquals(DefaultGeminiPalette, geminiPaletteFromScheme(null))
    }

    @Test fun followsThemeAccentsAndKeepsControlsReadable() {
        val scheme = darkColorScheme(
            primary = Color(0xFFE5B5D9),
            secondary = Color(0xFFD4BFD0),
            tertiary = Color(0xFFF0B8A0),
            onPrimaryContainer = Color(0xFFFFD7F2),
            secondaryContainer = Color(0xFFF4E4F0),
            onSecondaryContainer = Color(0xFFF4E4F0),
        )
        val p = geminiPaletteFromScheme(scheme)
        assertEquals(scheme.primary, p.primary)
        assertEquals(scheme.secondary, p.secondary)
        assertEquals(scheme.tertiary, p.tertiary)
        assertTrue(p.highlight.luminance() >= p.primary.luminance())
        assertTrue(p.container.luminance() <= 0.35f)
        val ratio = (maxOf(p.onContainer.luminance(), p.container.luminance()) + 0.05f) /
            (minOf(p.onContainer.luminance(), p.container.luminance()) + 0.05f)
        assertTrue("contrast $ratio", ratio >= 4.5f)
    }
}
