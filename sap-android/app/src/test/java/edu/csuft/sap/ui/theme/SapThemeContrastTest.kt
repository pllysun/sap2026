package edu.csuft.sap.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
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
        SapPalette.entries.forEach { palette ->
            listOf(Color.White, Color(0xFFB6F367), Color(0xFFFFB3CD)).forEach { savedAccent ->
                val scheme = sapColorScheme(palette, savedAccent)
                assertReadable(scheme.primary, scheme.background)
                assertReadable(scheme.primary, scheme.surfaceVariant)
                assertReadable(scheme.primary, scheme.primaryContainer)
                assertReadable(scheme.onPrimary, scheme.primary)
                assertReadable(scheme.onPrimaryContainer, scheme.primaryContainer)
            }
        }
    }

    @Test
    fun savedAccentChangesActionRolesWithoutChangingPaperOrErrorRoles() {
        val preset = sapColorScheme(SapPalette.Mist)
        val custom = sapColorScheme(SapPalette.Mist, Color(0xFF7C3864))

        assertNotEquals(preset.primary, custom.primary)
        assertNotEquals(preset.secondaryContainer, custom.secondaryContainer)
        assertEquals(preset.background, custom.background)
        assertEquals(preset.surface, custom.surface)
        assertEquals(preset.onSurface, custom.onSurface)
        assertEquals(preset.error, custom.error)
        assertEquals(preset.errorContainer, custom.errorContainer)
    }

    @Test
    fun missingAndLegacyPreferencesPreserveExplicitAccentEvenWhenItEqualsDefault() {
        val fresh = ThemePreference.fromSaved(null, null)
        assertEquals(SapPalette.Forest, fresh.palette)
        assertNull(fresh.customAccent)

        val saved = SapPalette.Forest.accent.toArgb()
        val upgraded = ThemePreference.fromSaved(null, saved)
        assertEquals(SapPalette.Forest, upgraded.palette)
        assertEquals(saved, upgraded.customAccent?.toArgb())
        assertEquals(upgraded, upgraded.selectPalette(SapPalette.Forest))
        assertEquals(upgraded, ThemePreference.fromSaved("unknown", saved))
    }

    @Test
    fun restoringAChosenPaletteAndSwitchingToAnotherRemovesAccentOverride() {
        val saved = 0xFF7C3864.toInt()
        val reopened = ThemePreference.fromSaved(SapPalette.Mist.name, saved)
        assertEquals(SapPalette.Mist, reopened.palette)
        assertEquals(saved, reopened.accent.toArgb())

        val switched = reopened.selectPalette(SapPalette.Clay)
        assertEquals(SapPalette.Clay, switched.palette)
        assertNull(switched.customAccent)
        assertEquals(SapPalette.Clay.accent, switched.accent)
        assertEquals(switched, ThemePreference.fromSaved(switched.palette.name, null))
    }

    private fun assertReadable(text: Color, background: Color) {
        val ratio = contrastRatio(text, background)
        assertTrue("Expected at least 4.5:1 for $text on $background, got $ratio", ratio >= 4.5f)
    }
}
