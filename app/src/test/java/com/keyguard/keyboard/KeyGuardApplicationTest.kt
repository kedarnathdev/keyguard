package com.keyguard.keyboard

import androidx.appcompat.app.AppCompatDelegate
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * theme_mode is owned by a ListPreference, which stores a String.
 * The old Application read it with getInt(), which threw ClassCastException on
 * every launch after the user changed the theme and killed the app at startup.
 */
class KeyGuardApplicationTest {

    @Test
    fun storedStringValuesMapToNightModes() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_NO,
            KeyGuardApplication.nightModeFor(KeyGuardApplication.THEME_LIGHT)
        )
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_YES,
            KeyGuardApplication.nightModeFor(KeyGuardApplication.THEME_DARK)
        )
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            KeyGuardApplication.nightModeFor(KeyGuardApplication.THEME_SYSTEM)
        )
    }

    @Test
    fun missingPreferenceFallsBackToSystem() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            KeyGuardApplication.nightModeFor(null)
        )
    }

    @Test
    fun unexpectedValueDoesNotThrow() {
        assertEquals(
            AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM,
            KeyGuardApplication.nightModeFor("nonsense")
        )
    }
}
