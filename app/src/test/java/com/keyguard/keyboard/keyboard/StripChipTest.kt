package com.keyguard.keyboard.keyboard

import android.content.Context
import android.view.MotionEvent
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The strip's chip: a one-time code, or the text just copied.
 *
 * These drive real touches through the view, so they describe what happens
 * when the chip is tapped and when the cross at its end is tapped.
 */
@RunWith(RobolectricTestRunner::class)
class StripChipTest {

    private lateinit var view: KeyGuardKeyboardView
    private val width = 1080

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        view = KeyGuardKeyboardView(context)
        view.setKeyboard(KeyGuardKeyboard(context))
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, width, view.measuredHeight)
    }

    private fun tap(x: Float, y: Float) {
        val down = MotionEvent.obtain(0, 0, MotionEvent.ACTION_DOWN, x, y, 0)
        view.onTouchEvent(down)
        down.recycle()
        val up = MotionEvent.obtain(0, 0, MotionEvent.ACTION_UP, x, y, 0)
        view.onTouchEvent(up)
        up.recycle()
    }

    private fun stripY(): Float = view.getStripHeight() / 2f

    @Test
    fun theCodeChipOutranksPredictions() {
        view.updateSuggestions(listOf("the", "that", "this"))
        view.setOtpChip("123456", "Messages")
        assertEquals("123456", view.getVisibleOtpChip())
    }

    @Test
    fun tappingTheCodeChipOffersTheCode() {
        var offered: String? = null
        view.onOtpChipTapped = { offered = it }
        view.setOtpChip("123456", "Messages")
        tap(width / 3f, stripY())
        assertEquals("123456", offered)
    }

    @Test
    fun tappingTheCrossDismissesTheCode() {
        var dismissed = false
        var offered: String? = null
        view.onOtpChipDismissed = { dismissed = true }
        view.onOtpChipTapped = { offered = it }
        view.setOtpChip("123456", "Messages")
        tap(width - 20f, stripY())
        assertTrue("the cross must dismiss", dismissed)
        assertNull("the cross must not type the code", offered)
    }

    @Test
    fun aChipTapNeverReachesAKey() {
        view.setOtpChip("123456", "Messages")
        assertNull(view.findKeyAt(width / 3f, stripY()))
    }

    @Test
    fun theCopiedTextChipShowsWhenThereIsNoCode() {
        view.setRecentClipChip("Flat 4B, Sunrise Apartments")
        assertEquals("Flat 4B, Sunrise Apartments", view.getVisibleClipChip())
        assertNull(view.getVisibleOtpChip())
    }

    @Test
    fun tappingTheCopiedChipPastesIt() {
        var pasted: String? = null
        view.onClipChipTapped = { pasted = it }
        view.setRecentClipChip("order 1234")
        tap(width / 3f, stripY())
        assertEquals("order 1234", pasted)
    }

    @Test
    fun dismissingTheCopiedChipClearsIt() {
        var dismissed = false
        view.onClipChipDismissed = { dismissed = true }
        view.setRecentClipChip("order 1234")
        tap(width - 20f, stripY())
        assertTrue(dismissed)
    }

    @Test
    fun anEmptyChipIsNotShown() {
        view.setRecentClipChip("   ")
        assertNull(view.getVisibleClipChip())
    }
}
