package com.keyguard.keyboard

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager

class KeyGuardApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        PreferenceManager.setDefaultValues(this, R.xml.preferences, false)

        // theme_mode is owned by the ListPreference, which stores a String.
        // Reading it as an Int here threw ClassCastException on every launch
        // after the user changed the theme, which killed the app at startup.
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(nightModeFor(prefs.getString(KEY_THEME_MODE, THEME_SYSTEM)))
    }

    companion object {
        const val PREFS_NAME = "keyguard_prefs"
        const val KEY_THEME_MODE = "theme_mode"
        const val THEME_SYSTEM = "system"
        const val THEME_LIGHT = "light"
        const val THEME_DARK = "dark"

        /** Map the stored theme_mode String to an AppCompat night mode. */
        fun nightModeFor(themeMode: String?): Int = when (themeMode) {
            THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
            THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
        }
    }
}
