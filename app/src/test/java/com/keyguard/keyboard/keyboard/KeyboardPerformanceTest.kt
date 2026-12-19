package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import com.keyguard.keyboard.data.dao.LearnedWordDao
import com.keyguard.keyboard.data.entity.LearnedWord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * Measures the cost of one keystroke and one frame, so responsiveness claims
 * are numbers rather than assertions.
 *
 * The graphics calls are Robolectric stubs, so `draw_ns` is the cost of the
 * keyboard's own draw code (row lookups, allocations, text layout decisions),
 * not of Skia. The touch and suggestion numbers are the real code paths.
 */
@RunWith(RobolectricTestRunner::class)
class KeyboardPerformanceTest {

    private class Sink : InputConnectionWrapper(null, false) {
        val out = StringBuilder()
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            out.append(text)
            return true
        }
        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true

        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = true
        override fun performEditorAction(editorAction: Int): Boolean = true
    }

    private class FakeDao(private val words: List<LearnedWord>) : LearnedWordDao {
        override suspend fun insert(word: LearnedWord): Long = 0
        override suspend fun update(word: LearnedWord) = Unit
        override suspend fun findByWord(word: String): LearnedWord? = null
        override suspend fun getWordsWithPrefix(prefix: String, upperBound: String, limit: Int) =
            words.filter { it.word.startsWith(prefix) }.take(limit)
        override fun getAllWordsFlow(): Flow<List<LearnedWord>> = flowOf(emptyList())
        override suspend fun getTopWords(limit: Int) = words.take(limit)
        override suspend fun delete(word: LearnedWord) = Unit
        override suspend fun deleteByWord(word: String): Int = 0
        override suspend fun deleteAll() = Unit
        override suspend fun getWordCount(): Int = words.size
    }

    private fun buildView(): KeyGuardKeyboardView {
        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", Sink())
        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(KeyGuardKeyboard(service))
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, 1080, view.measuredHeight)
        return view
    }

    private fun pointFor(view: KeyGuardKeyboardView, code: Int): Pair<Float, Float> {
        var y = 0f
        while (y < view.measuredHeight) {
            var x = 0f
            while (x < 1080f) {
                if (view.findKeyAt(x, y)?.code == code) return x to y
                x += 3f
            }
            y += 3f
        }
        throw AssertionError("no key for $code")
    }

    @Test
    fun keystrokeAndFrameCost() {
        // Preview off, so this measures the same work the pre-preview code did
        // and the before/after comparison stays like for like.
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("key_popup", false).commit()

        val view = buildView()
        val (x, y) = pointFor(view, 'A'.code)

        fun press() {
            val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
            view.onTouchEvent(down)
            down.recycle()
            val up = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, x, y, 0)
            view.onTouchEvent(up)
            up.recycle()
        }

        repeat(200) { press() }

        val touchIterations = 2000
        val touchStart = System.nanoTime()
        repeat(touchIterations) { press() }
        val touchNs = (System.nanoTime() - touchStart) / touchIterations

        val bitmap = Bitmap.createBitmap(1080, view.measuredHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        repeat(50) { view.draw(canvas) }

        val drawIterations = 400
        val drawStart = System.nanoTime()
        repeat(drawIterations) { view.draw(canvas) }
        val drawNs = (System.nanoTime() - drawStart) / drawIterations

        val hitIterations = 20000
        var found = 0
        val hitStart = System.nanoTime()
        repeat(hitIterations) { if (view.findKeyAt(x, y) != null) found++ }
        val hitNs = (System.nanoTime() - hitStart) / hitIterations

        println(
            "BENCH_RESULT touch_ns_per_key=$touchNs draw_ns_per_frame=$drawNs " +
                "findkey_ns=$hitNs hits=$found"
        )

        // A frame paints the digit row, the bottom row and nine icon bitmaps.
        // The legacy Robolectric graphics stub copies every bitmap it is handed,
        // which a device does not: measured frames on this box range from about
        // 150us to 350us per key depending on load, while the same layout with
        // no icons measured 25us per key. The budget is therefore per key and
        // generous enough to survive the stub, so it still catches the thing it
        // is for - allocations or work that grows with every keystroke.
        val keyCount = view.getVisibleKeyCount()
        val perKeyDrawNs = drawNs / keyCount.coerceAtLeast(1)
        println("BENCH_RESULT draw_ns_per_key=$perKeyDrawNs keys=$keyCount")
        assertTrue("touch path too slow: ${touchNs}ns", touchNs < 5_000_000)
        assertTrue("draw too slow: ${drawNs}ns for $keyCount keys", perKeyDrawNs < 800_000)
        assertEqualsInt(hitIterations, found)
    }

    /** What the key preview costs per key now that it is drawn in the view. */
    @Test
    fun previewCostPerKey() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("key_popup", true).commit()

        val view = buildView()
        val (x, y) = pointFor(view, 'A'.code)

        fun press() {
            val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
            view.onTouchEvent(down)
            down.recycle()
            val up = MotionEvent.obtain(0, 10, MotionEvent.ACTION_UP, x, y, 0)
            view.onTouchEvent(up)
            up.recycle()
        }

        repeat(200) { press() }
        val iterations = 1000
        val start = System.nanoTime()
        repeat(iterations) { press() }
        val ns = (System.nanoTime() - start) / iterations

        println("BENCH_RESULT preview_touch_ns_per_key=$ns")
        assertTrue(ns < 20_000_000)
    }

    @Test
    fun suggestionLookupCost() {
        val words = (0 until 2000).map { LearnedWord(word = "word$it", frequency = it) } +
            listOf(LearnedWord(word = "theatre"), LearnedWord(word = "thistle"))
        val prefs = ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("bench_prefs", Context.MODE_PRIVATE)
        val engine = SuggestionEngine(
            ApplicationProvider.getApplicationContext(),
            prefs,
            { FakeDao(words) }
        )
        engine.warmUp()
        Thread.sleep(500)

        repeat(200) { engine.suggestionsFor("th") }

        val iterations = 5000
        val start = System.nanoTime()
        var total = 0
        repeat(iterations) { total += engine.suggestionsFor("th").size }
        val ns = (System.nanoTime() - start) / iterations

        println("BENCH_RESULT suggest_ns_per_lookup=$ns results=$total")
        assertTrue("suggestion lookup too slow: ${ns}ns", ns < 5_000_000)
    }

    private fun assertEqualsInt(expected: Int, actual: Int) {
        assertTrue("expected $expected hits, got $actual", expected == actual)
    }
}
