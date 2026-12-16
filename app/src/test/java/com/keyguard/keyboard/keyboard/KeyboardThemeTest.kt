package com.keyguard.keyboard.keyboard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The theme catalog and how a stored choice maps to a palette.
 *
 * These run as plain JVM assertions over the catalog, plus one Robolectric
 * case for the preference lookup, so a theme that is missing a colour or a
 * preference that resolves to nothing fails here rather than on a phone.
 */
@RunWith(RobolectricTestRunner::class)
class KeyboardThemeTest {

    @Test
    fun followSystemPicksTheMatchingGboardPalette() {
        assertEquals(
            KeyboardThemes.GBOARD_DARK,
            KeyboardThemes.resolve(KeyboardThemes.FOLLOW_SYSTEM, nightMode = true).id
        )
        assertEquals(
            KeyboardThemes.GBOARD_LIGHT,
            KeyboardThemes.resolve(KeyboardThemes.FOLLOW_SYSTEM, nightMode = false).id
        )
    }

    @Test
    fun everyThemeIsReachableByItsId() {
        for (theme in KeyboardThemes.all) {
            assertEquals(theme.id, KeyboardThemes.forId(theme.id).id)
            assertEquals(theme.id, KeyboardThemes.resolve(theme.id, nightMode = true).id)
        }
    }

    @Test
    fun anUnknownOrMissingChoiceFallsBackToGboardDark() {
        assertEquals(KeyboardThemes.GBOARD_DARK, KeyboardThemes.forId(null).id)
        assertEquals(KeyboardThemes.GBOARD_DARK, KeyboardThemes.forId("no-such-theme").id)
        assertEquals(KeyboardThemes.GBOARD_DARK, KeyboardThemes.resolve(null, nightMode = true).id)
    }

    @Test
    fun everyThemeHasUniqueIdsAndNames() {
        assertEquals(
            KeyboardThemes.all.size,
            KeyboardThemes.all.map { it.id }.distinct().size
        )
        assertEquals(
            KeyboardThemes.all.size,
            KeyboardThemes.all.map { it.name }.distinct().size
        )
        // Settings lists "follow system" plus every theme, in catalog order.
        assertEquals(
            listOf(KeyboardThemes.FOLLOW_SYSTEM) + KeyboardThemes.all.map { it.id },
            KeyboardThemes.ids
        )
    }

    @Test
    fun everyThemeKeepsItsTextReadableOnItsKeys() {
        for (theme in KeyboardThemes.all) {
            val contrast = contrastRatio(theme.keyText, theme.keyBackground)
            assertTrue("${theme.name} text on keys has contrast $contrast", contrast >= 4.5)
            val pressed = contrastRatio(theme.keyText, theme.keyPressed)
            assertTrue("${theme.name} text on pressed keys has contrast $pressed", pressed >= 3.0)
            val enter = contrastRatio(theme.enterIcon, theme.enterBackground)
            assertTrue("${theme.name} enter icon has contrast $enter", enter >= 3.0)
            val popup = contrastRatio(theme.popupText, theme.popupBackground)
            assertTrue("${theme.name} popup text has contrast $popup", popup >= 4.5)
            val active = contrastRatio(theme.activeKeyText, theme.activeKeyBackground)
            assertTrue("${theme.name} active shift glyph has contrast $active", active >= 4.5)
        }
    }

    @Test
    fun darkAndLightThemesAreLabelledHonestly() {
        assertTrue(KeyboardThemes.gboardDark.isDark)
        assertFalse(KeyboardThemes.gboardLight.isDark)
        assertTrue(luminance(KeyboardThemes.gboardDark.keyboardBackground) <
            luminance(KeyboardThemes.gboardLight.keyboardBackground))
    }

    @Test
    fun theStoredPreferenceDrivesTheTheme() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)

        prefs.edit().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.OCEAN).commit()
        assertEquals(KeyboardThemes.OCEAN, KeyboardThemes.resolve(prefs, nightMode = true).id)

        prefs.edit().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.MONO).commit()
        assertEquals(KeyboardThemes.MONO, KeyboardThemes.resolve(prefs, nightMode = false).id)

        prefs.edit().remove(KeyboardThemes.PREF_KEY).commit()
        assertEquals(KeyboardThemes.GBOARD_DARK, KeyboardThemes.resolve(prefs, nightMode = true).id)
        assertNotEquals(
            KeyboardThemes.GBOARD_DARK,
            KeyboardThemes.resolve(prefs, nightMode = false).id
        )
    }

    // ---- WCAG helpers ---------------------------------------------------

    private fun luminance(color: Int): Double {
        fun channel(value: Int): Double {
            val s = value / 255.0
            return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
        }
        val r = channel((color shr 16) and 0xFF)
        val g = channel((color shr 8) and 0xFF)
        val b = channel(color and 0xFF)
        return 0.2126 * r + 0.7152 * g + 0.0722 * b
    }

    private fun contrastRatio(a: Int, b: Int): Double {
        val la = luminance(a)
        val lb = luminance(b)
        val lighter = maxOf(la, lb)
        val darker = minOf(la, lb)
        return (lighter + 0.05) / (darker + 0.05)
    }
}
