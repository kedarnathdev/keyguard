package com.keyguard.keyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import java.time.Duration

/**
 * Tapping the code chip has to type the code, not dump it.
 *
 * A four-box OTP field takes one character per box and moves the focus on. A
 * code committed whole lands in the first box, which discards everything after
 * its first character, and that is exactly what he saw.
 */
@RunWith(RobolectricTestRunner::class)
class CodeInsertionTest {

    private class RecordingConnection : InputConnectionWrapper(null, false) {
        val commits = mutableListOf<String>()
        var afterEachCharacter: ((String) -> Unit)? = null

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val value = text?.toString() ?: return false
            commits.add(value)
            afterEachCharacter?.invoke(value)
            return true
        }

        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true
    }

    private lateinit var service: KeyGuardInputMethodService
    private lateinit var connection: RecordingConnection

    @Before
    fun setUp() {
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.RECEIVE_SMS)
        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        connection = RecordingConnection()
        ReflectionHelpers.setField(service, "mInputConnection", connection)
        service.onCreateInputView()
        // Characters go through this hook in the test: key events do not travel
        // through an input connection here, but the pacing logic is the same.
        ReflectionHelpers.setField(
            service,
            "typeCharacter",
            { ic: android.view.inputmethod.InputConnection, text: String ->
                ic.commitText(text, 1)
            }
        )
    }

    private fun tapChip(code: String) {
        ReflectionHelpers.callInstanceMethod<Any>(
            service,
            "onOtpChipTapped",
            ReflectionHelpers.ClassParameter.from(String::class.java, code)
        )
    }

    private fun idle() {
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(2000))
    }

    @Test
    fun aRowOfBoxesGetsOneCharacterAtATimeInOrder() {
        // Each commit is the form handing over to the next box, which is what
        // the typer waits for.
        connection.afterEachCharacter = {
            service.onStartInput(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER },
                false
            )
        }

        tapChip("5675")
        idle()

        assertEquals(listOf("5", "6", "7", "5"), connection.commits)
    }

    @Test
    fun oneFieldGetsTheWholeCode() {
        // No handover: the same field keeps the focus, so the rest goes in at
        // once rather than trickling in over several frames.
        tapChip("5675")
        idle()

        assertEquals("5675", connection.commits.joinToString(""))
        assertEquals("the first character goes in on its own", "5", connection.commits.first())
    }

    @Test
    fun aSixDigitCodeAlsoArrivesWholeInOneField() {
        tapChip("902591")
        idle()

        assertEquals("902591", connection.commits.joinToString(""))
    }

    @Test
    fun aCodeWithLettersIsTypedAsText() {
        connection.afterEachCharacter = {
            service.onStartInput(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
                false
            )
        }

        tapChip("G837221")
        idle()

        assertEquals(listOf("G", "8", "3", "7", "2", "2", "1"), connection.commits)
    }
}
