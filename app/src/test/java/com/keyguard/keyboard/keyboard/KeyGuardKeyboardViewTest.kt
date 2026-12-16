package com.keyguard.keyboard.keyboard

import android.content.Context
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.math.roundToInt

/**
 * Geometry and redraw behaviour of the keyboard view.
 *
 * These assertions are the reason the phone keypad's backspace row is now
 * visible: the view used to hardcode four rows in onMeasure, so the fifth row
 * was measured outside the view and never appeared on screen.
 */
@RunWith(RobolectricTestRunner::class)
class KeyGuardKeyboardViewTest {

    private lateinit var context: Context
    private var density: Float = 1f

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        density = context.resources.displayMetrics.density
    }

    private fun buildView(mode: Int): KeyGuardKeyboardView {
        val keyboard = KeyGuardKeyboard(context)
        keyboard.setMode(mode)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        return view
    }

    private fun measure(view: View): Int {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST)
        )
        return view.measuredHeight
    }

    @Test
    fun textKeyboardIsFourRowsTall() {
        val height = measure(buildView(KeyGuardKeyboard.MODE_TEXT))
        val expected = (50f * 4 + 40f + 4f * 2 + 5f * 4) * density
        assertEquals(expected.roundToInt(), height)
    }

    @Test
    fun phoneKeypadIsOneRowTallerThanText() {
        val textHeight = measure(buildView(KeyGuardKeyboard.MODE_TEXT))
        val phoneHeight = measure(buildView(KeyGuardKeyboard.MODE_PHONE))
        val oneRow = (50f + 5f) * density
        assertEquals(textHeight + oneRow.roundToInt(), phoneHeight)
    }

    @Test
    fun phoneKeypadBackspaceIsInsideTheMeasuredView() {
        val view = buildView(KeyGuardKeyboard.MODE_PHONE)
        val height = measure(view)

        // Last row sits directly above the bottom padding.
        val y = height - 4f * density - 1f
        val key = view.findKeyAt(540f, y)

        assertNotNull("no key found at the bottom of the phone keypad", key)
        assertEquals(KeyGuardKeyboard.KEYCODE_DELETE, key!!.code)
        assertTrue(y <= height)
    }

    @Test
    fun phoneKeypadEveryDigitIsHittable() {
        val view = buildView(KeyGuardKeyboard.MODE_PHONE)
        val height = measure(view)
        val rowHeight = (50f + 5f) * density
        val firstRowTop = (4f + 40f + 5f) * density

        for (row in 0..4) {
            val y = firstRowTop + row * rowHeight + rowHeight / 2f
            assertTrue("row $row is outside the measured view", y < height)
            assertNotNull("no key in row $row", view.findKeyAt(540f, y))
        }
    }

    @Test
    fun everyRowOfEveryModeIsHittable() {
        val firstRowTop = (4f + 40f + 5f) * density
        val rowHeight = (50f + 5f) * density

        for (mode in listOf(
            KeyGuardKeyboard.MODE_TEXT,
            KeyGuardKeyboard.MODE_SYMBOLS,
            KeyGuardKeyboard.MODE_NUMERIC,
            KeyGuardKeyboard.MODE_PHONE
        )) {
            val keyboard = KeyGuardKeyboard(context).apply { setMode(mode) }
            val view = KeyGuardKeyboardView(context)
            view.setKeyboard(keyboard)
            val height = measure(view)

            for (row in 0 until keyboard.getRowCount()) {
                val y = firstRowTop + row * rowHeight + rowHeight / 2f
                assertTrue("mode $mode row $row falls outside the view", y < height)

                // Scan across the row: some probe points land in the gaps
                // between keys, but every row must hit its own keys.
                var hits = 0
                var x = 20f
                while (x < 1060f) {
                    val key = view.findKeyAt(x, y)
                    if (key != null && key.row == row) hits++
                    x += 10f
                }
                assertTrue("mode $mode row $row was never hit while scanning", hits > 0)
            }
        }
    }

    @Test
    fun updateKeyboardPicksUpShiftedLabels() {
        val keyboard = KeyGuardKeyboard(context)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        measure(view)

        val firstRowTop = (4f + 40f + 5f) * density
        val y = firstRowTop + (50f * density) / 2f

        val before = view.findKeyAt(60f, y)
        assertNotNull(before)
        assertEquals("q", before!!.label.lowercase())

        keyboard.toggleShift()
        view.updateKeyboard()

        val after = view.findKeyAt(60f, y)
        assertNotNull(after)
        assertEquals("Q", after!!.label)
    }

    @Test
    fun changingLabelsDoesNotTriggerAMeasurePass() {
        val keyboard = KeyGuardKeyboard(context)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        val height = measure(view)
        view.layout(0, 0, 1080, height)

        // Typing a letter resets single-shot shift, which changes the labels.
        keyboard.toggleShift()
        keyboard.resetShift()
        view.updateKeyboard()

        assertFalse(
            "a label change must only invalidate, not run a layout pass",
            view.isLayoutRequested
        )
    }

    @Test
    fun changingTheRowCountRequestsNewGeometry() {
        val keyboard = KeyGuardKeyboard(context)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        val height = measure(view)
        view.layout(0, 0, 1080, height)

        // Phone mode adds a fifth row, so the height has to be measured again.
        keyboard.setMode(KeyGuardKeyboard.MODE_PHONE)
        view.updateKeyboard()

        assertTrue("a row count change must request layout", view.isLayoutRequested)
    }

    @Test
    fun suggestionsStartEmptyAndCanBeCleared() {
        val view = buildView(KeyGuardKeyboard.MODE_TEXT)
        assertTrue(view.getVisibleSuggestions().isEmpty())
        view.updateSuggestions(listOf("the", "them", "there"))
        assertEquals(3, view.getVisibleSuggestions().size)
        view.clearSuggestions()
        assertTrue(view.getVisibleSuggestions().isEmpty())
    }

    @Test
    fun aShorterInputAreaStillFitsEveryRow() {
        val view = buildView(KeyGuardKeyboard.MODE_PHONE)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.AT_MOST)
        )
        assertTrue("view should fit inside the available height", view.measuredHeight <= 260)
        val y = view.measuredHeight - 4f * density - 1f
        assertNotNull("bottom row must still be reachable", view.findKeyAt(540f, y))
    }
}
