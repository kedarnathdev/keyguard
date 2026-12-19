package com.keyguard.keyboard.keyboard

import android.content.Context
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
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
 * The key preview: drawn by the keyboard view itself, on the same frame the key
 * goes down, and only after the character has been committed.
 *
 * It used to be a PopupWindow that was added, moved and removed around every
 * single keystroke. These tests describe the behaviour that has to survive that
 * change, and the ones that only make sense now that there is no window.
 */
@RunWith(RobolectricTestRunner::class)
class KeyPreviewTest {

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
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, 1080, view.measuredHeight)
    }

    @Before
    fun setUp() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("key_popup", true).commit()

        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        connection = RecordingInputConnection { view.isPreviewShowing() }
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

    private fun down(code: Int) {
        val (x, y) = pointFor(code)
        val event = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        view.onTouchEvent(event)
        event.recycle()
    }

    private fun up(code: Int) {
        val (x, y) = pointFor(code)
        val event = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, x, y, 0)
        view.onTouchEvent(event)
        event.recycle()
    }

    @Test
    fun previewAppearsWhileAKeyIsHeldAndHidesOnRelease() {
        down('A'.code)
        assertTrue("no preview was drawn", view.isPreviewShowing())
        assertEquals("a", view.getPreviewLabel().toString())

        up('A'.code)
        assertFalse("the preview must go when the finger lifts", view.isPreviewShowing())
    }

    @Test
    fun theCharacterIsCommittedBeforeThePreviewIsDrawn() {
        down('A'.code)

        assertEquals("a", connection.committed.toString())
        assertEquals(
            "the preview must not be on screen while the character is being committed",
            false,
            connection.previewVisibleAtCommit
        )
        assertTrue(view.isPreviewShowing())
    }

    @Test
    fun thePreviewIsDrawnInTheKeyboardsOwnFrame() {
        // The whole point of the change: nothing is attached to the window
        // manager per keystroke, so the preview exists only as a rect this view
        // paints. If this ever goes back to a popup, the bounds stop matching
        // the view's own coordinate space and this fails.
        down('G'.code)

        val bounds = view.getPreviewBounds()
        assertTrue("preview has no size", bounds.width() > 0f && bounds.height() > 0f)
        assertEquals("the preview must be a square", bounds.width(), bounds.height(), 0.5f)
        assertTrue("preview left edge is outside the keyboard", bounds.left >= 0f)
        assertTrue("preview right edge is outside the keyboard", bounds.right <= view.width.toFloat())
        assertTrue("preview top edge is outside the keyboard", bounds.top >= 0f)

        val key = KeyGuardKeyboard(service).getKeys().first { it.code == 'G'.code }
        val keyBounds = view.keyBounds(key)!!
        assertTrue(
            "the preview should sit above its key",
            bounds.bottom <= keyBounds.top
        )
        assertTrue(
            "the preview should be centred on its key",
            kotlin.math.abs(bounds.centerX() - keyBounds.centerX()) < 2f
        )
        up('G'.code)
    }

    @Test
    fun theTopRowsPreviewIsClampedIntoTheKeyboard() {
        // The number row sits at the very top: a 56dp preview above it would be
        // half off-screen, so it is pushed down instead of being clipped.
        down('1'.code)
        val bounds = view.getPreviewBounds()
        assertTrue("preview was clipped by the top edge: ${bounds.top}", bounds.top >= 0f)
        assertTrue(view.isPreviewShowing())
        up('1'.code)
    }

    @Test
    fun everyPreviewIsTheSameSquare() {
        val sizes = mutableListOf<Pair<Float, Float>>()
        for (code in listOf('A'.code, 'W'.code, 'M'.code, 'I'.code, 'Z'.code)) {
            down(code)
            val bounds = view.getPreviewBounds()
            sizes.add(bounds.width() to bounds.height())
            up(code)
        }

        for ((w, h) in sizes) {
            assertEquals("the preview must be square, got ${w}x$h", w, h, 0.5f)
        }
        assertEquals("the preview changed shape between keys: $sizes", 1, sizes.distinct().size)
    }

    @Test
    fun aWideKeyDoesNotLeakItsWidthIntoTheNextPreview() {
        down(KeyGuardKeyboard.KEYCODE_MODE_CHANGE)
        up(KeyGuardKeyboard.KEYCODE_MODE_CHANGE)

        down('I'.code)
        assertEquals("i", view.getPreviewLabel().toString())
        val bounds = view.getPreviewBounds()
        assertEquals(
            view.getPreviewSize().toFloat(), bounds.width(), 0.5f
        )
        up('I'.code)
    }

    @Test
    fun spaceGetsNoPreview() {
        down(KeyGuardKeyboard.KEYCODE_SPACE)
        assertFalse("space must not show a preview", view.isPreviewShowing())
        up(KeyGuardKeyboard.KEYCODE_SPACE)
    }

    @Test
    fun modifierKeysGetNoPreview() {
        down(KeyGuardKeyboard.KEYCODE_SHIFT)
        assertFalse(view.isPreviewShowing())
        up(KeyGuardKeyboard.KEYCODE_SHIFT)
    }

    @Test
    fun theSettingTurnsThePreviewOff() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit()
            .putBoolean("key_popup", false)
            .commit()

        buildView()
        down('A'.code)
        assertFalse("the preview should be off", view.isPreviewShowing())
        up('A'.code)
    }

    @Test
    fun movingOffTheKeyHidesThePreview() {
        val (x, y) = pointFor('A'.code)
        val downEvent = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        view.onTouchEvent(downEvent)
        downEvent.recycle()
        assertTrue(view.isPreviewShowing())

        val (sx, sy) = pointFor('S'.code)
        val moveEvent = MotionEvent.obtain(0, 5, MotionEvent.ACTION_MOVE, sx, sy, 0)
        view.onTouchEvent(moveEvent)
        moveEvent.recycle()

        assertFalse("sliding onto another key must hide the preview", view.isPreviewShowing())
        val upEvent = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, sx, sy, 0)
        view.onTouchEvent(upEvent)
        upEvent.recycle()
    }
}
