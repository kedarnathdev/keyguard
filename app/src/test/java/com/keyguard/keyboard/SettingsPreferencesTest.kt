package com.keyguard.keyboard

import android.content.Context
import androidx.preference.ListPreference
import androidx.test.core.app.ApplicationProvider
import com.keyguard.keyboard.keyboard.KeyboardThemes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner

/**
 * The settings screen and the keyboard must share one preference file.
 *
 * They did not: PreferenceFragmentCompat defaulted to the framework's
 * "com.keyguard.keyboard_preferences" while the keyboard, the suggestion
 * engine, autocorrect and the app theme all read "keyguard_prefs". Every
 * keyboard setting made in Settings was written somewhere nothing read, which
 * is why choosing a theme did nothing at all.
 */
@RunWith(RobolectricTestRunner::class)
class SettingsPreferencesTest {

    private fun settingsFragment(): SettingsFragment {
        val activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        val fragment = activity.supportFragmentManager.fragments
            .filterIsInstance<SettingsFragment>()
            .firstOrNull()
        assertNotNull("settings screen should be shown", fragment)
        return fragment!!
    }

    @Test
    fun choosingAThemeWritesTheFileTheKeyboardReads() {
        val fragment = settingsFragment()
        val preference = fragment.findPreference<ListPreference>(KeyboardThemes.PREF_KEY)
        assertNotNull("the theme setting is missing", preference)

        preference!!.value = KeyboardThemes.SUNSET

        val keyboardPrefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences(KeyGuardApplication.PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals(
            "the keyboard would never see this choice",
            KeyboardThemes.SUNSET,
            keyboardPrefs.getString(KeyboardThemes.PREF_KEY, null)
        )
        assertEquals(
            KeyboardThemes.SUNSET,
            KeyboardThemes.resolve(keyboardPrefs, nightMode = true).id
        )
    }

    @Test
    fun theOtherKeyboardSettingsLandInTheSameFileToo() {
        val fragment = settingsFragment()

        fragment.findPreference<androidx.preference.SwitchPreferenceCompat>("key_vibration")
            ?.setChecked(false)
        fragment.findPreference<androidx.preference.SwitchPreferenceCompat>("key_popup")
            ?.setChecked(false)

        val keyboardPrefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences(KeyGuardApplication.PREFS_NAME, Context.MODE_PRIVATE)
        assertTrue("vibration should be stored where the keyboard reads it", !keyboardPrefs.getBoolean("key_vibration", true))
        assertTrue("popup should be stored where the keyboard reads it", !keyboardPrefs.getBoolean("key_popup", true))
    }

    @Test
    fun valuesAlreadyStoredInTheOldFileAreCarriedAcross() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val legacy = context.getSharedPreferences(
            context.packageName + "_preferences",
            Context.MODE_PRIVATE
        )
        legacy.edit().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.FOREST).commit()

        (context as KeyGuardApplication).migrateLegacyPreferences()

        val keyboardPrefs = context.getSharedPreferences(KeyGuardApplication.PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals(KeyboardThemes.FOREST, keyboardPrefs.getString(KeyboardThemes.PREF_KEY, null))
    }
}
