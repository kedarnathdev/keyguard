package com.keyguard.keyboard.keyboard

import android.view.MotionEvent
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * Multi-touch and rollover behaviour of the keyboard view, driven through the
 * real InputMethodService so the assertions describe what reaches the editor.
 *
 * The bug being guarded against: keys used to commit on ACTION_UP with a
 * single shared "pressed key", so a second finger overwrote the first and
 * fast overlapping presses either lost a character or came out in release
 * order instead of press order.
 */
@RunWith(RobolectricTestRunner::class)
class KeyGuardKeyboardViewTouchTest {

    private class RecordingInputConnection : InputConnectionWrapper(null, false) {
        val committed = StringBuilder()
        var deletes = 0

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            committed.append(text)
            return true
        }
        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true


        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
            deletes++
            return true
        }

        override fun performEditorAction(editorAction: Int): Boolean = true
    }

    /** Builds multi-pointer motion events the way the framework does. */
    private class Touch {
        private val pointers = LinkedHashMap<Int, FloatArray>()
        private var downTime = 0L
        private var eventTime = 0L

        private fun build(action: Int): MotionEvent {
            eventTime += 10
            val ids = pointers.keys.toList()
            val props = Array(ids.size) { i ->
                android.view.MotionEvent.PointerProperties().apply {
                    id = ids[i]
                    toolType = MotionEvent.TOOL_TYPE_FINGER
                }
            }
            val coords = Array(ids.size) { i ->
                android.view.MotionEvent.PointerCoords().apply {
                    x = pointers[ids[i]]!![0]
                    y = pointers[ids[i]]!![1]
                    pressure = 1f
                    size = 1f
                }
            }
            return MotionEvent.obtain(
                downTime, eventTime, action, ids.size, props, coords,
                0, 0, 1f, 1f, 0, 0, 0, 0
            )
        }

        fun down(id: Int, x: Float, y: Float): MotionEvent {
            pointers[id] = floatArrayOf(x, y)
            val index = pointers.keys.toList().indexOf(id)
            val action = if (pointers.size == 1) {
                MotionEvent.ACTION_DOWN
            } else {
                MotionEvent.ACTION_POINTER_DOWN or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            }
            return build(action)
        }

        fun move(id: Int, x: Float, y: Float): MotionEvent {
            pointers[id] = floatArrayOf(x, y)
            return build(MotionEvent.ACTION_MOVE)
        }

        fun up(id: Int): MotionEvent {
            val index = pointers.keys.toList().indexOf(id)
            val action = if (pointers.size == 1) {
                MotionEvent.ACTION_UP
            } else {
                MotionEvent.ACTION_POINTER_UP or (index shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
            }
            val event = build(action)
            pointers.remove(id)
            return event
        }

        fun cancel(): MotionEvent = build(MotionEvent.ACTION_CANCEL)
    }

    private lateinit var service: KeyGuardInputMethodService
    private lateinit var connection: RecordingInputConnection
    private lateinit var keyboard: KeyGuardKeyboard
    private lateinit var view: KeyGuardKeyboardView
    private lateinit var touch: Touch

    @Before
    fun setUp() {
        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        connection = RecordingInputConnection()
        ReflectionHelpers.setField(service, "mInputConnection", connection)

        keyboard = KeyGuardKeyboard(service)
        view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        view.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2400, android.view.View.MeasureSpec.AT_MOST)
        )
        touch = Touch()
    }

    /** A point that hit-tests to the given key code. */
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

    private fun send(event: MotionEvent) {
        view.onTouchEvent(event)
        event.recycle()
    }

    private fun press(id: Int, code: Int) {
        val (x, y) = pointFor(code)
        send(touch.down(id, x, y))
    }

    private fun release(id: Int) = send(touch.up(id))

    private fun letter(c: Char) = c.code

    // ---- The reported bug ----------------------------------------------

    @Test
    fun rolloverKeepsPressOrderNotReleaseOrder() {
        // w down, o down, o up, w up. Release order would give "ow".
        press(0, letter('W'))
        press(1, letter('O'))
        release(1)
        release(0)

        assertEquals("wo", connection.committed.toString())
    }

    @Test
    fun aHeldKeyNeverSwallowsTheNextOne() {
        // The old code kept one shared "pressed key", so holding the first
        // finger dropped it entirely when the second landed.
        press(0, letter('A'))
        press(1, letter('B'))
        release(0)
        release(1)

        assertEquals("ab", connection.committed.toString())
    }

    @Test
    fun twoThumbsLandingAtOnceBothType() {
        press(0, letter('A'))
        press(1, letter('S'))
        release(1)
        release(0)

        assertEquals("as", connection.committed.toString())
    }

    @Test
    fun threeFingersDownBeforeAnyLiftAllType() {
        press(0, letter('A'))
        press(1, letter('B'))
        press(2, letter('C'))
        assertEquals(3, view.getActivePressCount())

        release(2)
        release(1)
        release(0)

        assertEquals("abc", connection.committed.toString())
    }

    @Test
    fun interleavedPressesNeverDropACharacter() {
        // "hello" typed with each finger landing before the previous lifts.
        press(0, letter('H'))
        press(1, letter('E'))
        release(0)
        press(0, letter('L'))
        press(2, letter('L'))
        release(1)
        press(1, letter('O'))
        release(2)
        release(0)
        release(1)

        assertEquals("hello", connection.committed.toString())
    }

    @Test
    fun fastTypedWordArrivesInPressOrder() {
        // Two thumbs rolling over each other: each finger lands again before
        // the other has finished lifting.
        val word = "thequickbrown"
        val down = mutableSetOf<Int>()
        word.forEachIndexed { index, char ->
            val pointerId = index % 2
            if (pointerId in down) {
                release(pointerId)
                down.remove(pointerId)
            }
            press(pointerId, letter(char.uppercaseChar()))
            down.add(pointerId)
        }
        for (id in down.toList()) release(id)

        assertEquals(word, connection.committed.toString())
    }

    @Test
    fun backspaceWorksWhileAnotherKeyIsHeld() {
        press(0, letter('A'))
        press(1, KeyGuardKeyboard.KEYCODE_DELETE)
        release(1)
        release(0)

        assertEquals("a", connection.committed.toString())
        assertEquals(1, connection.deletes)
    }

    @Test
    fun spaceCommitsWhileALetterIsStillHeld() {
        press(0, letter('H'))
        press(1, KeyGuardKeyboard.KEYCODE_SPACE)
        release(1)
        release(0)

        assertEquals("h ", connection.committed.toString())
    }

    // ---- Fast typing stress --------------------------------------------

    private val longText =
        "thequickbrownfoxjumpsoverthelazydogthequickbrownfoxjumpsoverthelazydogandthensomemore"

    /** Types [text] with four thumbs rolling over each other, in press order. */
    private fun typeWithRollover(text: String, offsetX: Float = 0f, offsetY: Float = 0f) {
        val down = mutableSetOf<Int>()
        text.forEachIndexed { index, char ->
            val pointerId = index % 4
            if (pointerId in down) {
                release(pointerId)
                down.remove(pointerId)
            }
            val (x, y) = pointFor(letter(char.uppercaseChar()))
            send(touch.down(pointerId, x + offsetX, y + offsetY))
            down.add(pointerId)
        }
        for (id in down.toList()) release(id)
    }

    @Test
    fun aLongFastBurstArrivesCompleteAndInOrder() {
        typeWithRollover(longText)
        assertEquals(longText, connection.committed.toString())
    }

    @Test
    fun aLongFastBurstStillArrivesWhenEveryTapIsOffCentre() {
        // Real thumbs do not land dead centre; nudge every tap into the gap
        // between keys.
        typeWithRollover(longText, offsetX = 40f)
        assertEquals(longText, connection.committed.toString())
    }

    @Test
    fun aTapInTheGapBetweenTwoKeysStillTypes() {
        val a = view.keyBounds(keyboard.getKeys().first { it.code == 'A'.code })!!
        val s = view.keyBounds(keyboard.getKeys().first { it.code == 'S'.code })!!
        val gapX = (a.right + s.left) / 2f
        val y = a.centerY()

        // The gap is a dead zone for an exact hit test.
        assertEquals(null, view.findKeyAt(gapX, y))

        send(touch.down(0, gapX, y))
        release(0)

        assertEquals("a", connection.committed.toString())
    }

    @Test
    fun aTapJustAboveTheTopRowStillTypes() {
        val q = view.keyBounds(keyboard.getKeys().first { it.code == 'Q'.code })!!
        val y = q.top - 2f

        assertEquals(null, view.findKeyAt(q.centerX(), y))

        send(touch.down(0, q.centerX(), y))
        release(0)

        assertEquals("q", connection.committed.toString())
    }

    // ---- Touch slop ----------------------------------------------------

    @Test
    fun smallJitterDoesNotCommitTwice() {
        val (x, y) = pointFor(letter('A'))
        send(touch.down(0, x, y))
        send(touch.move(0, x + 2f, y + 2f))
        release(0)

        assertEquals("a", connection.committed.toString())
    }

    @Test
    fun movingToAnotherKeyDoesNotCommitIt() {
        val (ax, ay) = pointFor(letter('A'))
        val (sx, sy) = pointFor(letter('S'))

        send(touch.down(0, ax, ay))
        send(touch.move(0, sx, sy))
        release(0)

        assertEquals("a", connection.committed.toString())
    }

    @Test
    fun cancelDoesNotCommitAnythingExtra() {
        press(0, letter('A'))
        send(touch.cancel())

        assertEquals("a", connection.committed.toString())
        assertEquals(0, view.getActivePressCount())
    }

    @Test
    fun activePressCountFollowsPointers() {
        assertEquals(0, view.getActivePressCount())
        press(0, letter('A'))
        assertEquals(1, view.getActivePressCount())
        press(1, letter('S'))
        assertEquals(2, view.getActivePressCount())
        release(0)
        assertEquals(1, view.getActivePressCount())
        release(1)
        assertEquals(0, view.getActivePressCount())
    }

    // ---- Suggestions while typing --------------------------------------

    @Test
    fun aTapOnTheSuggestionBarCommitsTheSuggestionNotALetter() {
        view.updateSuggestions(listOf("the", "then", "there"))

        // y = 20 sits inside the suggestion bar, above every key row.
        send(touch.down(0, 100f, 20f))
        release(0)

        assertEquals("the", connection.committed.toString())
        assertTrue(view.getVisibleSuggestions().isNotEmpty())
    }

    @Test
    fun suggestionsSurviveTypingAndDoNotSwallowKeys() {
        val (x, y) = pointFor(letter('T'))
        send(touch.down(0, x, y))
        release(0)
        send(touch.down(0, x, y))
        release(0)

        assertEquals("tt", connection.committed.toString())
    }
}
