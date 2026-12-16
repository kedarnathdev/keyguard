package com.keyguard.keyboard

import android.content.Intent
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

/**
 * The app used to call startActivity(ACTION_INPUT_METHOD_SETTINGS) from
 * onCreate and every onResume, so Back out of system settings bounced straight
 * back in and the settings screen was unreachable.
 */
@RunWith(RobolectricTestRunner::class)
class MainActivityTest {

    @Test
    fun launchingShowsTheSettingsScreenWithoutOpeningSystemSettings() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val started = shadowOf(activity).nextStartedActivity
        assertNull("launch must not open system settings", started)

        val fragments = activity.supportFragmentManager.fragments
        assertTrue("settings screen should be shown", fragments.isNotEmpty())
        assertTrue(fragments.first() is SettingsFragment)
    }

    @Test
    fun resumingDoesNotOpenSystemSettings() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        controller.pause().resume()

        assertNull("resume must not open system settings", shadowOf(activity).nextStartedActivity)
    }

    @Test
    fun resumingDoesNotShowTheInputMethodPicker() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        controller.pause().resume()

        // The old code called showInputMethodPicker() on every resume; Robolectric
        // records the intent that path starts.
        val started = shadowOf(activity).nextStartedActivity
        assertNull(started)
    }

    @Test
    fun tappingEnableOpensSystemKeyboardSettings() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val button = activity.findViewById<android.widget.Button>(R.id.button_enable)
        assertNotNull(button)
        button.performClick()

        val started: Intent? = shadowOf(activity).nextStartedActivity
        assertNotNull("Enable button should open keyboard settings", started)
        assertTrue(started!!.action == android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)
    }

    @Test
    fun settingsScreenRendersItsPreferences() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()

        val fragment = activity.supportFragmentManager.fragments.first() as SettingsFragment
        assertNotNull(fragment.findPreference<androidx.preference.ListPreference>("theme_mode"))
        assertNotNull(fragment.findPreference<androidx.preference.Preference>("privacy_info"))
        assertNotNull(fragment.findPreference<androidx.preference.SwitchPreferenceCompat>("autocorrect"))
    }
}
