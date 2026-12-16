package com.keyguard.keyboard.keyboard

import android.content.Context
import android.view.MotionEvent
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * The key preview popup: one window for the whole keyboard, re-texted and
 * moved per press, and shown only after the character has been committed.
 */
@RunWith(RobolectricTestRunner::class)
class KeyPreviewPopupTest {

    private class RecordingInputConnection(
        private val previewShowing: () -> Boolean
    ) : InputConnectionWrapper(null, false) {
        val committed = StringBuilder()
        var previewVisibleAtCommit: Boolean? = null

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            // Capture whether the preview was already on screen at the moment
            // the character reached the editor.
            if (previewVisibleAtCommit == null) previewVisibleAtCommit = previewShowing()
            committed.append(text)
            return true
        }
        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true


        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = true
        override fun performEditorAction(editorAction: Int): Boolean = true
    }

    private lateinit var service: KeyGuardInputMethodService
    private lateinit var connection: RecordingInputConnection
    private lateinit var view: KeyGuardKeyboardView

    private fun buildView() {
        val keyboard = KeyGuardKeyboard(service)
        view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, 1080, view.measuredHeight)
    }

    @Before
    fun setUp() {
        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        connection = RecordingInputConnection { view.getPreview()?.isShowing() == true }
        ReflectionHelpers.setField(service, "mInputConnection", connection)
        buildView()
    }

    private fun pointFor(code: Int): Pair<Float, Float> {
        var y = 0f
        while (y < view.measuredHeight) {
            var x = 0f
            while (x < 1080f) {
                if (view.findKeyAt(x, y)?.code == code) return x to y
                x += 3f
            }
            y += 3f
        }
        throw AssertionError("no key found for code $code")
    }

    private fun down(id: Int, code: Int): MotionEvent {
        val (x, y) = pointFor(code)
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        view.onTouchEvent(event)
        event.recycle()
        return event
    }

    private fun up(id: Int, code: Int) {
        val (x, y) = pointFor(code)
        val event = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, x, y, 0)
        view.onTouchEvent(event)
        event.recycle()
    }

    @Test
    fun previewAppearsWhileAKeyIsHeldAndHidesOnRelease() {
        down(0, 'A'.code)
        val preview = view.getPreview()
        assertNotNull("no preview was created", preview)
        assertTrue(preview!!.isShowing())
        assertEquals("a", preview.getPreviewText().toString())

        up(0, 'A'.code)
        assertFalse("preview must hide when the finger lifts", preview.isShowing())
    }

    @Test
    fun oneWindowIsReusedForEveryKey() {
        down(0, 'A'.code)
        up(0, 'A'.code)
        val first = view.getPreview()

        down(0, 'B'.code)
        val second = view.getPreview()
        up(0, 'B'.code)

        assertSame("a new popup window was created for the second key", first, second)
        assertSame(first!!.window, second!!.window)
        assertEquals("b", second.getPreviewText().toString())
    }

    @Test
    fun theCharacterIsCommittedBeforeThePreviewIsShown() {
        down(0, 'A'.code)

        assertEquals("a", connection.committed.toString())
        assertEquals(
            "the preview must not be on screen while the character is being committed",
            false,
            connection.previewVisibleAtCommit
        )
        assertTrue(view.getPreview()!!.isShowing())
    }

    @Test
    fun previewNeverTakesFocusOrTouch() {
        down(0, 'A'.code)
        val window = view.getPreview()!!.window

        assertFalse("a preview must not take focus", window.isFocusable)
        assertFalse("a preview must not take touch", window.isTouchable)
        assertFalse(window.isOutsideTouchable)
        up(0, 'A'.code)
    }

    @Test
    fun spaceGetsNoPreview() {
        down(0, KeyGuardKeyboard.KEYCODE_SPACE)
        val preview = view.getPreview()
        assertTrue("space must not show a preview", preview == null || !preview.isShowing())
        up(0, KeyGuardKeyboard.KEYCODE_SPACE)
    }

    @Test
    fun everyPreviewIsTheSameSquare() {
        val sizes = mutableListOf<Pair<Int, Int>>()
        for (code in listOf('A'.code, 'W'.code, 'M'.code, 'I'.code, 'Z'.code)) {
            down(0, code)
            val preview = view.getPreview()!!
            sizes.add(preview.window.width to preview.window.height)
            up(0, code)
        }

        for ((w, h) in sizes) {
            assertEquals("preview must be square, got ${w}x$h", w, h)
        }
        assertEquals("preview changed shape between keys: $sizes", 1, sizes.distinct().size)
    }

    @Test
    fun aWideKeyDoesNotLeakItsWidthIntoTheNextPreview() {
        // Enter and the mode key are the widest keys; the preview used to keep
        // whichever dimensions the last key gave it.
        down(0, KeyGuardKeyboard.KEYCODE_MODE_CHANGE)
        up(0, KeyGuardKeyboard.KEYCODE_MODE_CHANGE)

        down(0, 'I'.code)
        val preview = view.getPreview()!!
        assertEquals(preview.getPreviewSize(), preview.window.width)
        assertEquals(preview.getPreviewSize(), preview.window.height)
        assertEquals("i", preview.getPreviewText().toString())
        up(0, 'I'.code)
    }

    @Test
    fun modifierKeysGetNoPreview() {
        down(0, KeyGuardKeyboard.KEYCODE_SHIFT)
        val preview = view.getPreview()
        assertTrue(preview == null || !preview.isShowing())
        up(0, KeyGuardKeyboard.KEYCODE_SHIFT)
    }

    @Test
    fun theSettingTurnsThePreviewOff() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("key_popup", false)
            .commit()

        buildView()
        down(0, 'A'.code)

        val preview = view.getPreview()
        assertTrue("preview should be disabled", preview == null || !preview.isShowing())
        up(0, 'A'.code)

        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("key_popup", true)
            .commit()
    }

    @Test
    fun movingOffTheKeyHidesThePreview() {
        val (x, y) = pointFor('A'.code)
        val downEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        view.onTouchEvent(downEvent)
        downEvent.recycle()
        assertTrue(view.getPreview()!!.isShowing())

        val (sx, sy) = pointFor('S'.code)
        val moveEvent = MotionEvent.obtain(0, 5, MotionEvent.ACTION_MOVE, sx, sy, 0)
        view.onTouchEvent(moveEvent)
        moveEvent.recycle()

        assertFalse("sliding onto another key must hide the preview", view.getPreview()!!.isShowing())
        val upEvent = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, sx, sy, 0)
        view.onTouchEvent(upEvent)
        upEvent.recycle()
    }
}
