package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.Intent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import com.keyguard.keyboard.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.util.ReflectionHelpers
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Geometry and behaviour of the keyboard view against the Gboard reference:
 * a ten-unit grid whose rows all span the same width, a digit row on top, a
 * taller bottom row, and a suggestion and toolbar strip above the keys.
 *
 * The earlier version of this file recomputed the layout by hand from the
 * view's dp constants, which is why it kept passing while the rows were
 * visibly misaligned. These assertions read the geometry the view actually
 * draws and hit-tests with.
 */
@RunWith(RobolectricTestRunner::class)
class KeyGuardKeyboardViewTest {

    private lateinit var context: Context
    private var density: Float = 1f

    private class Sink : InputConnectionWrapper(null, false) {
        val committed = StringBuilder()

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            committed.append(text)
            return true
        }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = true
        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true
        override fun performEditorAction(editorAction: Int): Boolean = true
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        density = context.resources.displayMetrics.density
    }

    private fun buildView(mode: Int = KeyGuardKeyboard.MODE_TEXT): KeyGuardKeyboardView {
        val keyboard = KeyGuardKeyboard(context)
        keyboard.setMode(mode)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        return view
    }

    private fun measure(view: View, width: Int = 1080, height: Int = 2400): Int {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, width, view.measuredHeight)
        return view.measuredHeight
    }

    // ---- Reference metrics ----------------------------------------------

    @Test
    fun textKeyboardMatchesTheReferenceHeight() {
        val height = measure(buildView())
        // 52dp strip + 36dp digits + 38dp x3 + 41dp bottom row, with 7dp after
        // the digit row and 8dp between the rest, plus 10dp under the keys.
        val expected = (
            KeyGuardKeyboardView.STRIP_HEIGHT_DP +
                KeyGuardKeyboardView.NUMBER_ROW_HEIGHT_DP +
                KeyGuardKeyboardView.NUMBER_ROW_GAP_DP +
                KeyGuardKeyboardView.LETTER_ROW_HEIGHT_DP * 3 +
                KeyGuardKeyboardView.ROW_GAP_DP * 3 +
                KeyGuardKeyboardView.BOTTOM_ROW_HEIGHT_DP +
                KeyGuardKeyboardView.BOTTOM_PADDING_DP
            ) * density
        assertEquals(expected.roundToInt(), height)
    }

    @Test
    fun rowHeightsFollowTheReference() {
        val view = buildView()
        measure(view)
        val heights = view.getRowHeights()
        assertEquals(5, heights.size)
        assertEquals(KeyGuardKeyboardView.NUMBER_ROW_HEIGHT_DP * density, heights[0], 0.5f)
        assertEquals(KeyGuardKeyboardView.LETTER_ROW_HEIGHT_DP * density, heights[1], 0.5f)
        assertEquals(KeyGuardKeyboardView.BOTTOM_ROW_HEIGHT_DP * density, heights[4], 0.5f)
        assertTrue("the digit row is shorter than the letter rows", heights[0] < heights[1])
        assertTrue("the bottom row is the tallest", heights[4] > heights[1])
    }

    @Test
    fun tenUnitRowsSpanTheSameWidth() {
        val view = buildView()
        measure(view)
        val keyboard = KeyGuardKeyboard(context)
        val lefts = ArrayList<Float>()
        val rights = ArrayList<Float>()
        // Rows 0, 1, 3 and 4 are ten units wide; row 2 has nine keys and is
        // centred a half key in, exactly as on the reference keyboard.
        for (row in listOf(0, 1, 3, 4)) {
            val rowKeys = keyboard.getKeys().filter { it.row == row }
            val bounds = rowKeys.map { view.keyBounds(it)!! }
            lefts.add(bounds.minOf { it.left })
            rights.add(bounds.maxOf { it.right })
        }
        assertEquals("rows start at different x", lefts.min(), lefts.max(), 0.6f)
        assertEquals("rows end at different x", rights.min(), rights.max(), 0.6f)
    }

    @Test
    fun theNineKeyRowIsCentredByHalfAKey() {
        val view = buildView()
        measure(view)
        val keyboard = KeyGuardKeyboard(context)
        val q = view.keyBounds(keyboard.getKeys().first { it.code == 'Q'.code })!!
        val a = view.keyBounds(keyboard.getKeys().first { it.code == 'A'.code })!!
        val l = view.keyBounds(keyboard.getKeys().first { it.code == 'L'.code })!!
        val p = view.keyBounds(keyboard.getKeys().first { it.code == 'P'.code })!!

        val inset = a.left - q.left
        assertTrue("the A row should be inset", inset > 0f)
        assertEquals(inset, p.right - l.right, 0.6f)
        assertEquals("the A row should sit centred", q.left + p.right, a.left + l.right, 1f)
    }

    @Test
    fun shiftAndBackspaceLineUpWithTheOuterKeys() {
        val view = buildView()
        measure(view)
        val keyboard = KeyGuardKeyboard(context)
        val q = keyboard.getKeys().first { it.code == 'Q'.code }
        val shift = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SHIFT }
        val backspace = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_DELETE }
        val p = keyboard.getKeys().first { it.code == 'P'.code }

        assertEquals(view.keyBounds(q)!!.left, view.keyBounds(shift)!!.left, 0.6f)
        assertEquals(view.keyBounds(p)!!.right, view.keyBounds(backspace)!!.right, 0.6f)
    }

    @Test
    fun keyGapMatchesTheReference() {
        val view = buildView()
        measure(view)
        val keyboard = KeyGuardKeyboard(context)
        val q = view.keyBounds(keyboard.getKeys().first { it.code == 'Q'.code })!!
        val w = view.keyBounds(keyboard.getKeys().first { it.code == 'W'.code })!!
        assertEquals(KeyGuardKeyboardView.KEY_GAP_DP * density, w.left - q.right, 0.6f)
        assertEquals(KeyGuardKeyboardView.KEY_GAP_DP * density, view.getKeyGap(), 0.01f)
    }

    @Test
    fun everyKeyIsHittableAtItsCentre() {
        for (mode in listOf(
            KeyGuardKeyboard.MODE_TEXT,
            KeyGuardKeyboard.MODE_SYMBOLS,
            KeyGuardKeyboard.MODE_EMOJI,
            KeyGuardKeyboard.MODE_NUMERIC,
            KeyGuardKeyboard.MODE_PHONE
        )) {
            val keyboard = KeyGuardKeyboard(context)
            keyboard.setMode(mode)
            val view = KeyGuardKeyboardView(context)
            view.setKeyboard(keyboard)
            measure(view)

            for (key in keyboard.getKeys()) {
                val bounds = view.keyBounds(key)
                assertNotNull("mode $mode: key ${key.label} has no bounds", bounds)
                val hit = view.findKeyAt(bounds!!.centerX(), bounds.centerY())
                assertEquals(
                    "mode $mode: ${key.label} at (${bounds.centerX()}, ${bounds.centerY()})",
                    key,
                    hit
                )
            }
        }
    }

    @Test
    fun keysFillTheirRowsWithoutDeadSpace() {
        val view = buildView()
        measure(view)
        val keyboard = KeyGuardKeyboard(context)
        for ((_, rowKeys) in keyboard.getKeys().groupBy { it.row }) {
            var covered = 0f
            for (key in rowKeys) covered += view.keyBounds(key)!!.width()
            val gaps = (rowKeys.size - 1) * view.getKeyGap()
            val rowWidth = view.keyBounds(rowKeys.first())!!.let { first ->
                view.keyBounds(rowKeys.last())!!.right - first.left
            }
            assertEquals(rowWidth, covered + gaps, 1f)
        }
    }

    // ---- State changes --------------------------------------------------

    @Test
    fun updateKeyboardPicksUpTheShiftState() {
        val keyboard = KeyGuardKeyboard(context)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        measure(view)

        val shift = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SHIFT }
        assertFalse(shift.isActive)

        keyboard.toggleShift()
        view.updateKeyboard()

        val after = view.findKeyAt(
            view.keyBounds(shift)!!.centerX(),
            view.keyBounds(shift)!!.centerY()
        )
        assertNotNull(after)
        assertTrue("shift should read as active after a tap", after!!.isActive)
    }

    @Test
    fun changingLabelsDoesNotTriggerAMeasurePass() {
        val keyboard = KeyGuardKeyboard(context)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        measure(view)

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
        measure(view)

        // The numeric pad has four rows, the text layout five.
        keyboard.setMode(KeyGuardKeyboard.MODE_NUMERIC)
        view.updateKeyboard()

        assertTrue("a row count change must request layout", view.isLayoutRequested)
    }

    @Test
    fun aShorterInputAreaStillFitsEveryRow() {
        val view = buildView()
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.AT_MOST)
        )
        assertTrue("view should fit inside the available height", view.measuredHeight <= 260)
        val y = view.measuredHeight - KeyGuardKeyboardView.BOTTOM_PADDING_DP * density - 2f
        assertNotNull("bottom row must still be reachable", view.findKeyAt(540f, y))
    }

    @Test
    fun suggestionsStartEmptyAndCanBeCleared() {
        val view = buildView()
        assertTrue(view.getVisibleSuggestions().isEmpty())
        view.updateSuggestions(listOf("the", "them", "there"))
        assertEquals(3, view.getVisibleSuggestions().size)
        view.clearSuggestions()
        assertTrue(view.getVisibleSuggestions().isEmpty())
    }

    // ---- Strip: suggestions and toolbar ---------------------------------

    @Test
    fun tappingASuggestionInTheStripPicksIt() {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        val sink = Sink()
        ReflectionHelpers.setField(service, "mInputConnection", sink)

        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(KeyGuardKeyboard(service))
        measure(view)
        view.updateSuggestions(listOf("the", "then", "there"))

        val stripY = view.getStripHeight() / 2f
        val slot = 1080f / 3
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, slot * 1.5f, stripY, 0)
        view.onTouchEvent(down)
        down.recycle()

        // A suggestion commits the whole word plus the space after it.
        assertEquals("then ", sink.committed.toString())
        assertNull("a strip tap must not reach a key", view.findKeyAt(slot * 1.5f, stripY))
    }

    @Test
    fun toolbarSettingsIconOpensKeyGuardSettings() {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", Sink())

        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(KeyGuardKeyboard(service))
        measure(view)

        // The toolbar's first slot, left of the keys.
        val x = 1080f / 6f
        val y = view.getStripHeight() / 2f
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        view.onTouchEvent(down)
        down.recycle()

        val started: Intent? = shadowOf(RuntimeEnvironment.getApplication()).nextStartedActivity
        assertNotNull("the settings icon should start an activity", started)
        assertEquals(MainActivity::class.java.name, started!!.component?.className)
        assertTrue(
            "an activity started from an IME needs its own task",
            started.flags and Intent.FLAG_ACTIVITY_NEW_TASK != 0
        )
    }

    @Test
    fun theStripCarriesSettingsAndHideOnly() {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", Sink())
        val keyboard = ReflectionHelpers.getField<KeyGuardKeyboard>(service, "keyboard")

        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        measure(view)

        // Tapping the middle of the strip, where the emoji button used to be,
        // must not open the emoji panel: that button is gone.
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, 540f, view.getStripHeight() / 2f, 0)
        view.onTouchEvent(down)
        down.recycle()

        assertEquals(KeyGuardKeyboard.MODE_TEXT, keyboard.getMode())
    }

    @Test
    fun tappingAnEmojiCommitsIt() {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        val sink = Sink()
        ReflectionHelpers.setField(service, "mInputConnection", sink)

        val keyboard = ReflectionHelpers.getField<KeyGuardKeyboard>(service, "keyboard")
        keyboard.setMode(KeyGuardKeyboard.MODE_EMOJI)
        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        measure(view)

        val emoji = keyboard.getKeys().first { it.text.isNotEmpty() }
        val bounds = view.keyBounds(emoji)!!
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0)
        view.onTouchEvent(down)
        down.recycle()

        assertEquals(emoji.text, sink.committed.toString())
    }

    @Test
    fun emojiKeyOnTheBottomRowSwitchesToThePanel() {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", Sink())
        val keyboard = ReflectionHelpers.getField<KeyGuardKeyboard>(service, "keyboard")

        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        measure(view)

        val emojiKey = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_EMOJI }
        val bounds = view.keyBounds(emojiKey)!!
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0)
        view.onTouchEvent(down)
        down.recycle()

        assertEquals(KeyGuardKeyboard.MODE_EMOJI, keyboard.getMode())
    }

    // ---- Typing feel ----------------------------------------------------

    @Test
    fun thePreviewIsUpBeforeTheFingerLifts() {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", Sink())
        val keyboard = KeyGuardKeyboard(service)
        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        measure(view)

        val key = keyboard.getKeys().first { it.code == 'G'.code }
        val bounds = view.keyBounds(key)!!
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0)
        view.onTouchEvent(down)
        down.recycle()

        // No post, no animation callback, no window: the preview is part of the
        // frame the key went down in, which is what "characters land
        // immediately" feels like on the reference keyboard.
        assertTrue("the preview should be drawn on key down", view.isPreviewShowing())
        assertEquals("g", view.getPreviewLabel().toString())
        assertEquals(1, view.getActivePressCount())
    }

    @Test
    fun theKeyIsPressedOnTheSameFrame() {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        val sink = Sink()
        ReflectionHelpers.setField(service, "mInputConnection", sink)
        val keyboard = KeyGuardKeyboard(service)
        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        measure(view)

        val key = keyboard.getKeys().first { it.code == 'G'.code }
        val bounds = view.keyBounds(key)!!
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0)
        view.onTouchEvent(down)

        assertEquals("g", sink.committed.toString())

        val up = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, bounds.centerX(), bounds.centerY(), 0)
        view.onTouchEvent(up)
        down.recycle()
        up.recycle()
        assertEquals(0, view.getActivePressCount())
    }

    // ---- Themes ---------------------------------------------------------

    @Test
    fun theChosenThemeIsPainted() {
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.OCEAN).commit()

        val view = buildView()
        measure(view)
        assertEquals(KeyboardThemes.OCEAN, view.getTheme().id)
    }

    @Test
    fun changingTheThemeInSettingsRepaintsTheOpenKeyboard() {
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.GBOARD_DARK).commit()

        val view = buildView()
        measure(view)
        assertEquals(KeyboardThemes.GBOARD_DARK, view.getTheme().id)

        // What the settings screen does: write the preference.
        prefs.edit().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.SUNSET).commit()

        assertEquals("the open keyboard must re-theme", KeyboardThemes.SUNSET, view.getTheme().id)
    }

    @Test
    fun theKeyPreviewUsesTheTheme() {
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
        prefs.edit().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.FOREST).commit()

        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", Sink())
        val keyboard = KeyGuardKeyboard(service)
        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        measure(view)

        val key = keyboard.getKeys().first { it.code == 'G'.code }
        val bounds = view.keyBounds(key)!!
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0)
        view.onTouchEvent(down)
        down.recycle()

        assertEquals(
            KeyboardThemes.forest.popupBackground,
            view.getPreviewBackgroundColor()
        )
        assertTrue(view.isPreviewShowing())
    }

    /**
     * The character must not wait behind the haptic.
     *
     * performHapticFeedback is a synchronous call into the window manager, so
     * it is requested after the key has been handled. This test fails if it
     * moves back in front of the commit, which is how it shipped until now.
     */
    @Test
    fun theCharacterLandsBeforeTheHapticIsRequested() {
        android.provider.Settings.System.putInt(
            ApplicationProvider.getApplicationContext<Context>().contentResolver,
            android.provider.Settings.System.HAPTIC_FEEDBACK_ENABLED, 1
        )
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("key_vibration", true).commit()

        val order = mutableListOf<String>()
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", object : InputConnectionWrapper(null, false) {
            override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
                order.add("commit:$text")
                return true
            }
            override fun beginBatchEdit(): Boolean = true
            override fun endBatchEdit(): Boolean = true
            override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = true
            override fun performEditorAction(editorAction: Int): Boolean = true
        })

        val keyboard = KeyGuardKeyboard(service)
        val view = object : KeyGuardKeyboardView(service) {
            override fun performHapticFeedback(feedbackConstant: Int): Boolean {
                order.add("haptic")
                return true
            }
        }
        view.setKeyboard(keyboard)
        measure(view)

        val key = keyboard.getKeys().first { it.code == 'A'.code }
        val bounds = view.keyBounds(key)!!
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0)
        view.onTouchEvent(down)
        down.recycle()

        assertEquals(listOf("commit:a", "haptic"), order)
    }

    /**
     * A lowercase letter must not rebuild the key geometry.
     *
     * Every letter used to call updateKeyboard(), which re-derived every row
     * and re-measured all forty keys, on the thread that had to deliver the
     * next character. Only a letter typed while shift is on changes anything.
     */
    @Test
    fun typingALowercaseLetterDoesNotRebuildTheLayout() {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", Sink())
        val keyboard = KeyGuardKeyboard(service)
        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        measure(view)

        // The service keeps its own keyboard and view; point them at these so a
        // press goes through the same path it does on the phone.
        ReflectionHelpers.setField(service, "keyboard", keyboard)
        ReflectionHelpers.setField(service, "keyboardView", view)

        val before = view.getLayoutRebuildCount()
        val key = keyboard.getKeys().first { it.code == 'A'.code }
        val bounds = view.keyBounds(key)!!
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0)
        view.onTouchEvent(down)
        down.recycle()
        assertEquals(
            "typing a lowercase letter rebuilt the layout",
            before, view.getLayoutRebuildCount()
        )

        // A capital does change the labels, so that one still rebuilds.
        val shift = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SHIFT }
        val shiftBounds = view.keyBounds(shift)!!
        val shiftDown = MotionEvent.obtain(
            0, 0, MotionEvent.ACTION_DOWN, shiftBounds.centerX(), shiftBounds.centerY(), 0
        )
        view.onTouchEvent(shiftDown)
        shiftDown.recycle()
        assertTrue(
            "shift must still refresh the labels",
            view.getLayoutRebuildCount() > before
        )
    }

    @Test
    fun theStripIsTallerThanATextRowButNotByMuch() {
        val view = buildView()
        measure(view)
        assertTrue(
            "strip should be about 52dp",
            abs(view.getStripHeight() - KeyGuardKeyboardView.STRIP_HEIGHT_DP * density) < 0.5f
        )
    }
}
