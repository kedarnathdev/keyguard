package com.keyguard.keyboard.keyboard

import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnectionWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * Drives the real InputMethodService and records what it commits to the
 * editor, so these assertions describe what a person would see on screen.
 */
@RunWith(RobolectricTestRunner::class)
class KeyGuardInputMethodServiceTest {

    private class RecordingInputConnection : InputConnectionWrapper(null, false) {
        val committed = StringBuilder()
        var lastEditorAction: Int? = null
        var batchDepth = 0
        var deepestBatchDuringEdit = 0
        var edits = 0

        override fun beginBatchEdit(): Boolean {
            batchDepth++
            return true
        }

        override fun endBatchEdit(): Boolean {
            batchDepth--
            return true
        }

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            committed.append(text)
            edits++
            deepestBatchDuringEdit = maxOf(deepestBatchDuringEdit, batchDepth)
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            edits++
            deepestBatchDuringEdit = maxOf(deepestBatchDuringEdit, batchDepth)
            return true
        }

        override fun performEditorAction(editorAction: Int): Boolean {
            lastEditorAction = editorAction
            return true
        }
    }

    private lateinit var service: KeyGuardInputMethodService
    private lateinit var connection: RecordingInputConnection

    @Before
    fun setUp() {
        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        connection = RecordingInputConnection()
        ReflectionHelpers.setField(service, "mInputConnection", connection)
    }

    private fun press(code: Int) = service.onKey(code)

    @Test
    fun defaultStateTypesLowercaseLetters() {
        press('H'.code)
        press('E'.code)
        press('L'.code)
        press('L'.code)
        press('O'.code)

        assertEquals("hello", connection.committed.toString())
    }

    @Test
    fun shiftTypesExactlyOneCapital() {
        press(KeyGuardKeyboard.KEYCODE_SHIFT)
        press('H'.code)
        press('I'.code)

        assertEquals("Hi", connection.committed.toString())
    }

    @Test
    fun capsLockTypesCapitalsUntilTurnedOff() {
        press(KeyGuardKeyboard.KEYCODE_SHIFT)
        press(KeyGuardKeyboard.KEYCODE_SHIFT)
        press('A'.code)
        press('B'.code)
        press(KeyGuardKeyboard.KEYCODE_SHIFT)
        press('C'.code)

        assertEquals("ABc", connection.committed.toString())
    }

    @Test
    fun shiftTogglesBackOffAfterThreeTaps() {
        press(KeyGuardKeyboard.KEYCODE_SHIFT)
        press(KeyGuardKeyboard.KEYCODE_SHIFT)
        press(KeyGuardKeyboard.KEYCODE_SHIFT)
        press('Z'.code)

        assertEquals("z", connection.committed.toString())
    }

    @Test
    fun symbolsAreCommittedUnchanged() {
        press('@'.code)
        press('#'.code)
        assertEquals("@#", connection.committed.toString())
    }

    @Test
    fun spaceCommitsASpace() {
        press('H'.code)
        press('I'.code)
        press(KeyGuardKeyboard.KEYCODE_SPACE)
        press('H'.code)

        assertTrue(connection.committed.toString().startsWith("hi "))
    }

    @Test
    fun enterInsertsNewlineWhenTheEditorDeclaresNoAction() {
        service.handleEnter()
        assertEquals("\n", connection.committed.toString())
    }

    @Test
    fun backspaceDeletesWithoutCommittingText() {
        press('A'.code)
        val before = connection.committed.toString()
        service.handleBackspace()
        assertEquals(before, connection.committed.toString())
    }

    @Test
    fun autocorrectReplacementIsSentAsOneBatchedEdit() {
        press('T'.code)
        press('E'.code)
        press('H'.code)
        press(KeyGuardKeyboard.KEYCODE_SPACE)

        // "teh" is corrected to "the": a delete plus an insert, which must go
        // to the editor inside one batch edit so a fast next character cannot
        // land between them.
        assertTrue("autocorrect did not fire", connection.committed.contains("the"))
        assertTrue("the replacement was not batched", connection.deepestBatchDuringEdit > 0)
        assertEquals("batch edits must be balanced", 0, connection.batchDepth)
    }

    @Test
    fun insertingASuggestionIsBatched() {
        press('T'.code)
        press('H'.code)
        service.onSuggestionSelected("the")

        assertTrue(connection.deepestBatchDuringEdit > 0)
        assertEquals(0, connection.batchDepth)
        assertTrue(connection.committed.contains("the"))
    }

    @Test
    fun everyLetterOfTheLayoutTypesItsOwnLowercaseLetter() {
        for (char in "QWERTYUIOPASDFGHJKLZXCVBNM") {
            press(char.code)
        }
        assertEquals("qwertyuiopasdfghjklzxcvbnm", connection.committed.toString())
    }
}
