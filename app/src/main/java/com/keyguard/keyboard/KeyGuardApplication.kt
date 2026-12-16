package com.keyguard.keyboard

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager

class KeyGuardApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // The settings screen and the keyboard must read and write one file.
        // They did not: the preference screen wrote to the framework default
        // ("com.keyguard.keyboard_preferences") while the keyboard, the
        // suggestion engine, autocorrect and the app theme all read
        // "keyguard_prefs", so every keyboard setting made in Settings was
        // ignored. Settings now uses PREFS_NAME too, and anything already
        // stored in the old file is carried across once.
        migrateLegacyPreferences()
        PreferenceManager.setDefaultValues(this, PREFS_NAME, MODE_PRIVATE, R.xml.preferences, false)

        // theme_mode is owned by the ListPreference, which stores a String.
        // Reading it as an Int here threw ClassCastException on every launch
        // after the user changed the theme, which killed the app at startup.
        val prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        AppCompatDelegate.setDefaultNightMode(nightModeFor(prefs.getString(KEY_THEME_MODE, THEME_SYSTEM)))
    }

    /** Move values written by older builds into the file everything reads. */
    internal fun migrateLegacyPreferences() {
        val legacy = try {
            getSharedPreferences("$packageName" + "_preferences", Context.MODE_PRIVATE)
        } catch (e: Exception) {
            return
        }
        if (legacy.all.isEmpty()) return

        val current = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = current.edit()
        var moved = false
        for ((key, value) in legacy.all) {
            // The new file already holds defaults by the time this runs, so a
            // "skip when present" rule would keep the defaults and throw the
            // person's real choice away. The old file only exists because
            // someone used Settings, so its values win, and it is emptied so
            // this never runs twice.
            when (value) {
                is Boolean -> editor.putBoolean(key, value)
                is String -> editor.putString(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                else -> continue
            }
            moved = true
        }
        if (moved) {
            editor.apply()
            legacy.edit().clear().apply()
        }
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
