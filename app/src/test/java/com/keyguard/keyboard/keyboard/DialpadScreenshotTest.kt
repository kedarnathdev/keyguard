package com.keyguard.keyboard.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The dialpad and the number pad at both pixel scales, plus the checks that
 * caught them being wrong: keys that fill the width, a backspace in the last
 * row, and the same height as the letter keyboard.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DialpadScreenshotTest {

    private fun build(context: Context, mode: Int, password: Boolean = false): KeyGuardKeyboardView {
        val keyboard = KeyGuardKeyboard(context)
        keyboard.setMode(mode)
        keyboard.setPasswordMode(password)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        return view
    }

    private fun render(width: Int, height: Int, bottom: Int, suffix: String, view: KeyGuardKeyboardView) {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, width, view.measuredHeight)

        val screen = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(screen)
        canvas.drawColor(Color.parseColor("#0B0B0B"))
        canvas.save()
        canvas.translate(0f, (bottom - view.measuredHeight).toFloat())
        view.draw(canvas)
        canvas.restore()

        val base = System.getenv("KEYGUARD_SHOT") ?: "/downloads/keyguard-dialpad.png"
        val out = File("${base.substringBeforeLast(".")}-$suffix.png")
        out.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot $suffix was not written", out.length() > 0)
    }

    /** A pad fills the width: the keys of the widest row cover the content area. */
    private fun assertFillsWidth(view: KeyGuardKeyboardView, width: Int) {
        val keys = view.getKeyBoxes()
        assertTrue("no keys laid out", keys.isNotEmpty())
        val left = keys.minOf { it.left }
        val right = keys.maxOf { it.right }
        val covered = right - left
        assertTrue(
            "keys cover $covered of $width px, so the pad is not filling the width",
            covered > width * 0.9f
        )
    }

    /**
     * The number pad with the strip's explanation in it. Every OTP screen is a
     * numeric field, so this is the one screen a code chip has to work on, and
     * it is also where the "why there is no chip" line has to fit.
     */
    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun numberPadWithTheStripExplanation() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = build(context, KeyGuardKeyboard.MODE_NUMERIC, password = true)
        view.setStatusLine("Listener not connected \u00b7 tap")
        render(722, 1588, 1500, "small-number-status", view)
        assertEquals("Listener not connected \u00b7 tap", view.getStatusLine())
    }

    /** And a code chip in the same place, to prove the pad strip draws it. */
    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun numberPadWithACodeChip() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = build(context, KeyGuardKeyboard.MODE_NUMERIC, password = true)
        view.setOtpChip("468561", "Messages")
        render(722, 1588, 1500, "small-number-chip", view)
        assertEquals("468561", view.getVisibleOtpChip())
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun dialpadSmall() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = build(context, KeyGuardKeyboard.MODE_PHONE)
        render(722, 1588, 1500, "small-phone", view)
        assertFillsWidth(view, 722)
        // The backspace shares the last row with the star, zero and hash.
        val lastRowTop = view.getRowTops().last()
        val backspace = view.getKeyBoxes().first { it.code == KeyGuardKeyboard.KEYCODE_DELETE }
        assertEquals(lastRowTop, backspace.top, 1f)
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-560dpi")
    fun dialpadWide() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = build(context, KeyGuardKeyboard.MODE_PHONE)
        render(1264, 2780, 2626, "wide-phone", view)
        assertFillsWidth(view, 1264)
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun numberPadSmall() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = build(context, KeyGuardKeyboard.MODE_NUMERIC)
        render(722, 1588, 1500, "small-number", view)
        assertFillsWidth(view, 722)
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun numberPasswordPadSmall() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val view = build(context, KeyGuardKeyboard.MODE_NUMERIC, password = true)
        render(722, 1588, 1500, "small-pin", view)
        assertFillsWidth(view, 722)
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun thePadIsAsTallAsTheLetterKeyboard() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val letters = build(context, KeyGuardKeyboard.MODE_TEXT)
        letters.measure(
            View.MeasureSpec.makeMeasureSpec(722, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1588, View.MeasureSpec.AT_MOST)
        )
        val pad = build(context, KeyGuardKeyboard.MODE_PHONE)
        pad.measure(
            View.MeasureSpec.makeMeasureSpec(722, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1588, View.MeasureSpec.AT_MOST)
        )
        assertEquals(letters.measuredHeight.toFloat(), pad.measuredHeight.toFloat(), 6f)
    }
}
