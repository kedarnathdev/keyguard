package com.keyguard.keyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Enter-key and sensitivity rules the IME actually ships with.
 * Pure integer logic, so these assertions describe real device behaviour.
 */
class InputPoliciesTest {

    private fun text() = InputType.TYPE_CLASS_TEXT

    // ---- Enter routing -------------------------------------------------

    @Test
    fun plainTextFieldInsertsNewline() {
        assertEquals(
            InputPolicies.ACTION_NEWLINE,
            InputPolicies.resolveEnterAction(EditorInfo.IME_ACTION_NONE, text())
        )
    }

    @Test
    fun unspecifiedActionInsertsNewline() {
        assertEquals(
            InputPolicies.ACTION_NEWLINE,
            InputPolicies.resolveEnterAction(EditorInfo.IME_ACTION_UNSPECIFIED, text())
        )
    }

    @Test
    fun doneRoutesToDoneNotGo() {
        // The old code tested `imeOptions and IME_ACTION_GO != 0`. IME_ACTION_DONE
        // is 6 and shares bit 0x2 with IME_ACTION_GO (2), so Done fired GO.
        assertEquals(
            EditorInfo.IME_ACTION_DONE,
            InputPolicies.resolveEnterAction(EditorInfo.IME_ACTION_DONE, text())
        )
    }

    @Test
    fun nextRoutesToNextNotGo() {
        assertEquals(
            EditorInfo.IME_ACTION_NEXT,
            InputPolicies.resolveEnterAction(EditorInfo.IME_ACTION_NEXT, text())
        )
    }

    @Test
    fun searchSendGoPreviousRouteToThemselves() {
        assertEquals(
            EditorInfo.IME_ACTION_SEARCH,
            InputPolicies.resolveEnterAction(EditorInfo.IME_ACTION_SEARCH, text())
        )
        assertEquals(
            EditorInfo.IME_ACTION_SEND,
            InputPolicies.resolveEnterAction(EditorInfo.IME_ACTION_SEND, text())
        )
        assertEquals(
            EditorInfo.IME_ACTION_GO,
            InputPolicies.resolveEnterAction(EditorInfo.IME_ACTION_GO, text())
        )
        assertEquals(
            EditorInfo.IME_ACTION_PREVIOUS,
            InputPolicies.resolveEnterAction(EditorInfo.IME_ACTION_PREVIOUS, text())
        )
    }

    @Test
    fun noEnterActionFlagForcesNewline() {
        val imeOptions = EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION
        assertEquals(
            InputPolicies.ACTION_NEWLINE,
            InputPolicies.resolveEnterAction(imeOptions, text())
        )
    }

    @Test
    fun unrelatedHighBitsDoNotChangeTheAction() {
        // A flag outside IME_MASK_ACTION must not be mistaken for an action.
        val imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        assertEquals(
            EditorInfo.IME_ACTION_SEARCH,
            InputPolicies.resolveEnterAction(imeOptions, text())
        )
    }

    // ---- What actually reaches the editor -------------------------------

    @Test
    fun unshiftedLetterCommitsLowercase() {
        // Letter keys carry uppercase codes; the commit path must lowercase them.
        assertEquals("q", InputPolicies.textToCommit('Q'.code, shifted = false))
        assertEquals("a", InputPolicies.textToCommit('A'.code, shifted = false))
        assertEquals("m", InputPolicies.textToCommit('M'.code, shifted = false))
    }

    @Test
    fun shiftedLetterCommitsUppercase() {
        assertEquals("Q", InputPolicies.textToCommit('Q'.code, shifted = true))
        assertEquals("M", InputPolicies.textToCommit('M'.code, shifted = true))
    }

    @Test
    fun symbolsAndDigitsAreNeverCaseChanged() {
        for (code in listOf('@'.code, '#'.code, '1'.code, '0'.code, '!'.code, '*'.code, '\''.code)) {
            assertEquals(code.toChar().toString(), InputPolicies.textToCommit(code, shifted = false))
            assertEquals(code.toChar().toString(), InputPolicies.textToCommit(code, shifted = true))
        }
    }

    @Test
    fun nonTextCodesCommitNothing() {
        assertEquals(null, InputPolicies.textToCommit(KeyGuardKeyboard.KEYCODE_SHIFT, true))
        assertEquals(null, InputPolicies.textToCommit(KeyGuardKeyboard.KEYCODE_ENTER, true))
        assertEquals(null, InputPolicies.textToCommit(KeyGuardKeyboard.KEYCODE_DELETE, true))
        assertEquals(null, InputPolicies.textToCommit(0, false))
        assertEquals(null, InputPolicies.textToCommit(0x1FFFF, false))
    }

    // ---- Haptics --------------------------------------------------------

    @Test
    fun hapticsNeedBothTheAppSwitchAndTheSystemSetting() {
        assertTrue(InputPolicies.shouldVibrate(appSetting = true, systemHapticEnabled = 1))
        assertFalse(InputPolicies.shouldVibrate(appSetting = false, systemHapticEnabled = 1))
        assertFalse("system touch feedback is off", InputPolicies.shouldVibrate(true, 0))
        assertFalse(InputPolicies.shouldVibrate(false, 0))
    }

    // ---- Password / privacy --------------------------------------------

    @Test
    fun passwordVariationsAreSensitive() {
        assertTrue(InputPolicies.isPassword(text() or InputType.TYPE_TEXT_VARIATION_PASSWORD))
        assertTrue(InputPolicies.isPassword(text() or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD))
        assertTrue(InputPolicies.isPassword(text() or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD))
        assertTrue(
            InputPolicies.isPassword(
                InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            )
        )
    }

    @Test
    fun ordinaryTextIsNotSensitive() {
        assertFalse(InputPolicies.isPassword(text() or InputType.TYPE_TEXT_VARIATION_NORMAL))
        assertFalse(InputPolicies.isPassword(text() or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS))
        assertFalse(InputPolicies.isPassword(text() or InputType.TYPE_TEXT_VARIATION_URI))
        assertFalse(InputPolicies.isPassword(InputType.TYPE_CLASS_PHONE))
    }

    @Test
    fun noPersonalizedLearningBlocksLearning() {
        val imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        assertTrue(InputPolicies.mustNotLearn(text(), imeOptions))
        assertTrue(InputPolicies.mustNotSuggest(text(), imeOptions))
        assertTrue(InputPolicies.mustNotAutocorrect(text(), imeOptions))
    }

    @Test
    fun passwordFieldBlocksLearningSuggestionAndAutocorrect() {
        val inputType = text() or InputType.TYPE_TEXT_VARIATION_PASSWORD
        assertTrue(InputPolicies.mustNotLearn(inputType, EditorInfo.IME_ACTION_DONE))
        assertTrue(InputPolicies.mustNotSuggest(inputType, EditorInfo.IME_ACTION_DONE))
        assertTrue(InputPolicies.mustNotAutocorrect(inputType, EditorInfo.IME_ACTION_DONE))
    }

    @Test
    fun noSuggestionsFlagBlocksLearning() {
        assertTrue(
            InputPolicies.mustNotLearn(
                text() or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
                EditorInfo.IME_ACTION_DONE
            )
        )
    }

    @Test
    fun plainChatFieldStillLearns() {
        val inputType = text() or InputType.TYPE_TEXT_VARIATION_SHORT_MESSAGE
        assertFalse(InputPolicies.mustNotLearn(inputType, EditorInfo.IME_ACTION_SEND))
    }

    @Test
    fun multilineDetection() {
        assertTrue(InputPolicies.isMultiline(text() or InputType.TYPE_TEXT_FLAG_MULTI_LINE))
        assertFalse(InputPolicies.isMultiline(text()))
    }
}
