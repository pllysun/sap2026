package edu.csuft.sap.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertTrue
import org.junit.Test

class SapThemeContrastTest {
    @Test
    fun allSubjectPalettesKeepNormalTextReadable() {
        SapPalette.entries.forEach { palette ->
            val scheme = sapColorScheme(palette)
            assertReadable(scheme.onBackground, scheme.background)
            assertReadable(scheme.onSurface, scheme.surface)
            assertReadable(scheme.onSurfaceVariant, scheme.surfaceVariant)
            assertReadable(scheme.onSecondaryContainer, scheme.secondaryContainer)
            assertReadable(scheme.onPrimary, scheme.primary)
            assertReadable(scheme.primary, scheme.background)
            assertReadable(scheme.error, scheme.surface)
        }
    }

    @Test
    fun veryLightSavedAccentsRemainReadableInActionRoles() {
        listOf(Color.White, Color(0xFFB6F367), Color(0xFFFFB3CD)).forEach { savedAccent ->
            val scheme = sapColorScheme(SapPalette.Forest, savedAccent)
            assertReadable(scheme.primary, scheme.background)
            assertReadable(scheme.onPrimary, scheme.primary)
            assertReadable(scheme.onPrimaryContainer, scheme.primaryContainer)
        }
    }

    private fun assertReadable(text: Color, background: Color) {
        val ratio = contrastRatio(text, background)
        assertTrue("Expected at least 4.5:1 for $text on $background, got $ratio", ratio >= 4.5f)
    }
}
