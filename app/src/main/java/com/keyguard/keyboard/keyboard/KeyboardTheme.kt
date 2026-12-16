package com.keyguard.keyboard.keyboard

import android.content.SharedPreferences
import android.content.res.Configuration

/**
 * A colour scheme for the keyboard surface.
 *
 * Everything the keyboard paints comes from here - the key background, the
 * accent used for shift, the enter key, the toolbar icons, the suggestion text
 * and the key preview - so picking a theme in settings changes the whole
 * keyboard rather than one rectangle of it.
 *
 * Colours are ARGB ints so the catalog stays a plain Kotlin object that unit
 * tests can read without a Context.
 */
data class KeyboardTheme(
    val id: String,
    val name: String,
    val keyboardBackground: Int,
    val keyBackground: Int,
    val keyPressed: Int,
    val keyText: Int,
    val keyHintText: Int,
    val actionKeyBackground: Int,
    val activeKeyBackground: Int,
    /** Glyph colour on an active key (shift/caps on), which sits on the accent fill. */
    val activeKeyText: Int,
    val enterBackground: Int,
    val enterIcon: Int,
    val popupBackground: Int,
    val popupBorder: Int,
    val popupText: Int,
    val isDark: Boolean
)

object KeyboardThemes {

    /** Preference key holding the chosen theme id. */
    const val PREF_KEY = "keyboard_theme"

    /** Follow the phone's light/dark setting. */
    const val FOLLOW_SYSTEM = "system"

    const val GBOARD_DARK = "gboard_dark"
    const val GBOARD_LIGHT = "gboard_light"
    const val KEYGUARD_PURPLE = "keyguard_purple"
    const val OCEAN = "ocean"
    const val SUNSET = "sunset"
    const val FOREST = "forest"
    const val MONO = "mono"

    private fun argb(value: Long): Int = value.toInt()

    /** Gboard's own dark palette, taken off the reference screenshot. */
    val gboardDark = KeyboardTheme(
        id = GBOARD_DARK,
        name = "Gboard Dark",
        keyboardBackground = argb(0xFF1E1F21),
        keyBackground = argb(0xFF393A3C),
        keyPressed = argb(0xFF4E5053),
        keyText = argb(0xFFFFFFFF),
        keyHintText = argb(0xFFC4C7C5),
        actionKeyBackground = argb(0xFF393A3C),
        activeKeyBackground = argb(0xFF8AB4F8),
        activeKeyText = argb(0xFF072E6F),
        enterBackground = argb(0xFFB1CCFF),
        enterIcon = argb(0xFF072E6F),
        popupBackground = argb(0xFF4A4C4F),
        popupBorder = argb(0xFF7A7D80),
        popupText = argb(0xFFFFFFFF),
        isDark = true
    )

    val gboardLight = KeyboardTheme(
        id = GBOARD_LIGHT,
        name = "Gboard Light",
        keyboardBackground = argb(0xFFF1F3F4),
        keyBackground = argb(0xFFFFFFFF),
        keyPressed = argb(0xFFDDE1E5),
        keyText = argb(0xFF1F1F1F),
        keyHintText = argb(0xFF5F6368),
        actionKeyBackground = argb(0xFFE6EAEF),
        activeKeyBackground = argb(0xFF0B57D0),
        activeKeyText = argb(0xFFFFFFFF),
        enterBackground = argb(0xFF0B57D0),
        enterIcon = argb(0xFFFFFFFF),
        popupBackground = argb(0xFFFFFFFF),
        popupBorder = argb(0xFF9AA0A6),
        popupText = argb(0xFF1F1F1F),
        isDark = false
    )

    /** KeyGuard's original look: purple action keys on near-black. */
    val keyguardPurple = KeyboardTheme(
        id = KEYGUARD_PURPLE,
        name = "KeyGuard Purple",
        keyboardBackground = argb(0xFF1A1A1A),
        keyBackground = argb(0xFF2D2D2D),
        keyPressed = argb(0xFF404040),
        keyText = argb(0xFFFFFFFF),
        keyHintText = argb(0xFFB0B0B0),
        actionKeyBackground = argb(0xFF6200EE),
        activeKeyBackground = argb(0xFF03DAC5),
        activeKeyText = argb(0xFF00201C),
        enterBackground = argb(0xFF6200EE),
        enterIcon = argb(0xFFFFFFFF),
        popupBackground = argb(0xFF4A4A4A),
        popupBorder = argb(0xFF7A7A7A),
        popupText = argb(0xFFFFFFFF),
        isDark = true
    )

    val ocean = KeyboardTheme(
        id = OCEAN,
        name = "Ocean",
        keyboardBackground = argb(0xFF0B1B2B),
        keyBackground = argb(0xFF17324A),
        keyPressed = argb(0xFF224A6B),
        keyText = argb(0xFFE6F1FF),
        keyHintText = argb(0xFF8FB3D9),
        actionKeyBackground = argb(0xFF1565C0),
        activeKeyBackground = argb(0xFF4FC3F7),
        activeKeyText = argb(0xFF06263A),
        enterBackground = argb(0xFF1565C0),
        enterIcon = argb(0xFFFFFFFF),
        popupBackground = argb(0xFF1B3B58),
        popupBorder = argb(0xFF3D6C93),
        popupText = argb(0xFFE6F1FF),
        isDark = true
    )

    val sunset = KeyboardTheme(
        id = SUNSET,
        name = "Sunset",
        keyboardBackground = argb(0xFF1F1206),
        keyBackground = argb(0xFF3A2413),
        keyPressed = argb(0xFF523320),
        keyText = argb(0xFFFFE8D6),
        keyHintText = argb(0xFFC9A489),
        actionKeyBackground = argb(0xFFC2410C),
        activeKeyBackground = argb(0xFFFB923C),
        activeKeyText = argb(0xFF3A1B02),
        enterBackground = argb(0xFFEA580C),
        enterIcon = argb(0xFFFFFFFF),
        popupBackground = argb(0xFF43290F),
        popupBorder = argb(0xFF7A5230),
        popupText = argb(0xFFFFE8D6),
        isDark = true
    )

    val forest = KeyboardTheme(
        id = FOREST,
        name = "Forest",
        keyboardBackground = argb(0xFF0C1A12),
        keyBackground = argb(0xFF1E3327),
        keyPressed = argb(0xFF2A4A38),
        keyText = argb(0xFFE7F5EC),
        keyHintText = argb(0xFF9DBFA8),
        actionKeyBackground = argb(0xFF2E7D32),
        activeKeyBackground = argb(0xFF66BB6A),
        activeKeyText = argb(0xFF08240F),
        enterBackground = argb(0xFF2E7D32),
        enterIcon = argb(0xFFFFFFFF),
        popupBackground = argb(0xFF20362A),
        popupBorder = argb(0xFF3F6449),
        popupText = argb(0xFFE7F5EC),
        isDark = true
    )

    /** High-contrast black and white, for people who want no colour at all. */
    val mono = KeyboardTheme(
        id = MONO,
        name = "Mono",
        keyboardBackground = argb(0xFF000000),
        keyBackground = argb(0xFF1C1C1C),
        keyPressed = argb(0xFF3A3A3A),
        keyText = argb(0xFFFFFFFF),
        keyHintText = argb(0xFFAAAAAA),
        actionKeyBackground = argb(0xFF2E2E2E),
        activeKeyBackground = argb(0xFF6E6E6E),
        activeKeyText = argb(0xFFFFFFFF),
        enterBackground = argb(0xFFEDEDED),
        enterIcon = argb(0xFF000000),
        popupBackground = argb(0xFF262626),
        popupBorder = argb(0xFF6E6E6E),
        popupText = argb(0xFFFFFFFF),
        isDark = true
    )

    /** Every theme a person can pick, in the order settings shows them. */
    val all: List<KeyboardTheme> = listOf(
        gboardDark,
        gboardLight,
        keyguardPurple,
        ocean,
        sunset,
        forest,
        mono
    )

    fun forId(id: String?): KeyboardTheme = all.firstOrNull { it.id == id } ?: gboardDark

    /**
     * The theme in force right now.
     *
     * [FOLLOW_SYSTEM] picks the Gboard palette that matches the phone, so the
     * default behaves like the reference keyboard does out of the box.
     */
    fun resolve(prefValue: String?, nightMode: Boolean): KeyboardTheme = when (prefValue) {
        null, "", FOLLOW_SYSTEM -> if (nightMode) gboardDark else gboardLight
        else -> forId(prefValue)
    }

    fun resolve(prefs: SharedPreferences, nightMode: Boolean): KeyboardTheme =
        resolve(prefs.getString(PREF_KEY, FOLLOW_SYSTEM), nightMode)

    fun isNightMode(configuration: Configuration): Boolean =
        configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES

    /** Theme ids in the order settings lists them, for the preference arrays. */
    val ids: List<String> = listOf(FOLLOW_SYSTEM) + all.map { it.id }
}
