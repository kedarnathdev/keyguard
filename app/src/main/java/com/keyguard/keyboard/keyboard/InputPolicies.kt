package com.keyguard.keyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo

/**
 * Pure input policies shared by the IME service and its unit tests.
 *
 * Nothing here touches Android runtime state: every function is a plain
 * integer calculation over EditorInfo.imeOptions / EditorInfo.inputType, so
 * the exact rules the keyboard ships with are also the rules the tests check.
 */
object InputPolicies {

    /** Sentinel returned by [resolveEnterAction]: the Enter key should insert a newline. */
    const val ACTION_NEWLINE = -1

    /**
     * Decide what the Enter key does for this editor.
     *
     * This mirrors the platform's own rule (InputMethodService#sendDefaultEditorAction):
     * a newline when the editor opts out of an editor action or declares no action,
     * otherwise the editor's declared action.
     *
     * The previous implementation tested the raw imeOptions int against action
     * constants with a bitwise AND. IME_ACTION_* are values in IME_MASK_ACTION, not
     * independent flags, so that test matched the wrong action: IME_ACTION_DONE (6)
     * also has bit 0x2 set and was reported as IME_ACTION_GO.
     *
     * @return one of the EditorInfo.IME_ACTION_* values, or [ACTION_NEWLINE].
     */
    fun resolveEnterAction(imeOptions: Int, inputType: Int): Int {
        if (imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) {
            return ACTION_NEWLINE
        }

        val action = imeOptions and EditorInfo.IME_MASK_ACTION
        return when (action) {
            EditorInfo.IME_ACTION_NONE,
            EditorInfo.IME_ACTION_UNSPECIFIED -> ACTION_NEWLINE
            else -> action
        }
    }

    /**
     * The text to commit for a key press, or null when the code produces no text.
     *
     * Letter keys carry the uppercase ASCII code (the layout tables are
     * "QWERTYUIOP" and friends), so an unshifted letter must be lowercased
     * here. Committing `code.toChar()` directly types capitals for every key
     * no matter what the shift state is, which is what shipped in 1.1.0.
     */
    fun textToCommit(code: Int, shifted: Boolean): String? {
        if (code < 0 || code > 0xFFFF) return null
        val char = code.toChar()
        if (char.isISOControl()) return null
        return if (char.isLetter()) {
            if (shifted) char.uppercaseChar().toString() else char.lowercaseChar().toString()
        } else {
            char.toString()
        }
    }

    /** True when the Enter key must insert a line break rather than fire an editor action. */
    fun enterInsertsNewline(imeOptions: Int, inputType: Int): Boolean =
        resolveEnterAction(imeOptions, inputType) == ACTION_NEWLINE

    /** True when [inputType] is a multi-line text field. */
    fun isMultiline(inputType: Int): Boolean =
        inputType and InputType.TYPE_MASK_CLASS == InputType.TYPE_CLASS_TEXT &&
            inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0

    /**
     * Whether a key press should vibrate.
     *
     * Both the keyboard's own switch and the system "touch feedback" setting
     * must allow it. [systemHapticEnabled] is Settings.System "haptic_feedback_enabled",
     * where 0 means the person turned touch feedback off device-wide.
     */
    fun shouldVibrate(appSetting: Boolean, systemHapticEnabled: Int): Boolean =
        appSetting && systemHapticEnabled != 0

    /** True when the field is a password/credential field. */
    fun isPassword(inputType: Int): Boolean {
        val variation = inputType and InputType.TYPE_MASK_VARIATION
        return when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_TEXT -> when (variation) {
                InputType.TYPE_TEXT_VARIATION_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD -> true
                else -> false
            }
            InputType.TYPE_CLASS_NUMBER -> variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD
            else -> false
        }
    }

    /**
     * True when nothing typed in this field may be learned, suggested or autocorrected.
     *
     * Covers password fields, the editor's no-personalized-learning flag, and
     * TYPE_TEXT_FLAG_NO_SUGGESTIONS. Treating all of them as "do not
     * learn" is deliberate: a privacy keyboard must never quietly add a
     * credential or a one-off field's contents to its dictionary.
     */
    fun mustNotLearn(inputType: Int, imeOptions: Int): Boolean {
        if (imeOptions and EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING != 0) return true
        if (inputType and InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS != 0) return true
        return isPassword(inputType)
    }

    /** True when suggestions must not be shown for this field. */
    fun mustNotSuggest(inputType: Int, imeOptions: Int): Boolean =
        mustNotLearn(inputType, imeOptions)

    /** True when autocorrect must not rewrite words in this field. */
    fun mustNotAutocorrect(inputType: Int, imeOptions: Int): Boolean =
        mustNotLearn(inputType, imeOptions)
}
