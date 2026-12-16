package com.keyguard.keyboard.keyboard

import android.view.inputmethod.InputConnectionWrapper
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * Autocorrect on space, and the undo that follows it.
 *
 * The editor is modelled as a text buffer so these assertions describe what
 * the person actually sees in the field, not just which calls were made.
 */
@RunWith(RobolectricTestRunner::class)
class AutocorrectUndoTest {

    private class BufferConnection : InputConnectionWrapper(null, false) {
        val buffer = StringBuilder()

        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            buffer.append(text ?: "")
            return true
        }

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            repeat(beforeLength) { if (buffer.isNotEmpty()) buffer.deleteCharAt(buffer.length - 1) }
            return true
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence =
            buffer.substring(maxOf(0, buffer.length - n))
    }

    private fun serviceWithTypedWord(word: String): Pair<KeyGuardInputMethodService, BufferConnection> {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        val connection = BufferConnection()
        ReflectionHelpers.setField(service, "mInputConnection", connection)
        connection.commitText(word, 1)
        ReflectionHelpers.setField(service, "currentWord", StringBuilder(word))
        return service to connection
    }

    @Test
    fun spaceCorrectsAMistypedWord() {
        val (service, connection) = serviceWithTypedWord("teh")
        service.handleSpace()
        assertEquals("the ", connection.buffer.toString())
    }

    @Test
    fun backspaceRightAfterAnAutocorrectRestoresWhatWasTyped() {
        val (service, connection) = serviceWithTypedWord("teh")
        service.handleSpace()
        service.handleBackspace()
        assertEquals("teh", connection.buffer.toString())
    }

    @Test
    fun aSecondBackspaceDeletesNormally() {
        val (service, connection) = serviceWithTypedWord("teh")
        service.handleSpace()
        service.handleBackspace()
        service.handleBackspace()
        assertEquals("te", connection.buffer.toString())
    }

    @Test
    fun aCorrectWordIsNotTouched() {
        val (service, connection) = serviceWithTypedWord("the")
        service.handleSpace()
        assertEquals("the ", connection.buffer.toString())
    }
}
