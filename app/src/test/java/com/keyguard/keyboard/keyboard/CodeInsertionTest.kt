package com.keyguard.keyboard.keyboard

import android.os.SystemClock
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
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
 * its first character. His last digit was then dropped a second way: the box it
 * was fired at had not finished taking focus, so its length limit refused it.
 */
@RunWith(RobolectricTestRunner::class)
class CodeInsertionTest {

    /**
     * A row of one-character boxes, as a web form behaves.
     *
     * Each box holds one character and hands over to the next. A box refuses a
     * character that arrives before it is ready, which is exactly what happened
     * on his phone at the last box.
     */
    private class BoxForm(
        private val boxCount: Int,
        private val readyAfterMs: (box: Int) -> Long = { 0L }
    ) : InputConnectionWrapper(null, false) {

        val boxes = MutableList(boxCount) { "" }
        val refused = mutableListOf<String>()
        private val readyAt = LongArray(boxCount)
        private var focus = 0
        var onHandover: (() -> Unit)? = null

        fun type(character: String) {
            if (focus >= boxCount) return
            if (SystemClock.uptimeMillis() < readyAt[focus]) {
                refused.add(character)
                return
            }
            boxes[focus] = character
            focus++
            if (focus < boxCount) {
                readyAt[focus] = SystemClock.uptimeMillis() + readyAfterMs(focus)
                onHandover?.invoke()
            }
        }

        fun typed(): String = boxes.joinToString("")

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            text?.toString()?.forEach { type(it.toString()) }
            return true
        }

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence =
            boxes.getOrNull(focus) ?: ""

        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true
    }

    /** One ordinary text field: everything goes into the same place. */
    private class OneField : InputConnectionWrapper(null, false) {
        val commits = mutableListOf<String>()
        private val text = StringBuilder()

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            val value = text?.toString() ?: return false
            commits.add(value)
            this.text.append(value)
            return true
        }

        fun typed(): String = text.toString()

        override fun getTextBeforeCursor(n: Int, flags: Int): CharSequence =
            text.takeLast(n.coerceAtLeast(0))

        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true
    }

    private lateinit var service: KeyGuardInputMethodService

    @Before
    fun setUp() {
        shadowOf(ApplicationProvider.getApplicationContext<android.app.Application>())
            .grantPermissions(android.Manifest.permission.RECEIVE_SMS)
        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        service.onCreateInputView()
    }

    private fun attach(connection: InputConnection, onCharacter: (String) -> Unit) {
        ReflectionHelpers.setField(service, "mInputConnection", connection)
        ReflectionHelpers.setField(
            service,
            "typeCharacter",
            { _: InputConnection, text: String -> onCharacter(text) }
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
        shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(3000))
    }

    @Test
    fun aRowOfBoxesEndsUpWithEveryDigitInOrder() {
        val form = BoxForm(4)
        form.onHandover = {
            service.onStartInput(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER },
                false
            )
        }
        attach(form) { form.type(it) }

        tapChip("2404")
        idle()

        assertEquals("2404", form.typed())
        assertEquals(emptyList<String>(), form.refused)
    }

    /**
     * The failure he reported: the last box is slower to take focus, refuses
     * the character fired at it, and the digit disappears. This test fails
     * against the code that shipped as 1.9.2.
     */
    @Test
    fun theLastDigitSurvivesASlowLastBox() {
        val form = BoxForm(4, readyAfterMs = { box -> if (box == 3) 80L else 0L })
        form.onHandover = {
            service.onStartInput(
                EditorInfo().apply { inputType = InputType.TYPE_CLASS_NUMBER },
                false
            )
        }
        attach(form) { form.type(it) }

        tapChip("2404")
        idle()

        assertEquals("2404", form.typed())
    }

    @Test
    fun oneFieldGetsTheWholeCode() {
        val field = OneField()
        attach(field) { field.commitText(it, 1) }

        tapChip("2404")
        idle()

        assertEquals("2404", field.typed())
        assertEquals("the first character goes in on its own", "2", field.commits.first())
    }

    @Test
    fun aSixDigitCodeAlsoArrivesWholeInOneField() {
        val field = OneField()
        attach(field) { field.commitText(it, 1) }

        tapChip("902591")
        idle()

        assertEquals("902591", field.typed())
    }
}
