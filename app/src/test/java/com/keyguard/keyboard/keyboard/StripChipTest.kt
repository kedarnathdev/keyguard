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

    /** The chip is sized to its text, so tests ask it where it is. */
    private fun chipCenterX(): Float = (view.getChipBounds().left + view.getChipBounds().right) / 2f

    private fun chipCrossX(): Float = view.getChipBounds().right - 20f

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
        drawOnce()
        tap(chipCenterX(), stripY())
        assertEquals("123456", offered)
    }

    @Test
    fun tappingTheCrossDismissesTheCode() {
        var dismissed = false
        var offered: String? = null
        view.onOtpChipDismissed = { dismissed = true }
        view.onOtpChipTapped = { offered = it }
        view.setOtpChip("123456", "Messages")
        drawOnce()
        tap(chipCrossX(), stripY())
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
        drawOnce()
        tap(chipCenterX(), stripY())
        assertEquals("order 1234", pasted)
    }

    @Test
    fun dismissingTheCopiedChipClearsIt() {
        var dismissed = false
        view.onClipChipDismissed = { dismissed = true }
        view.setRecentClipChip("order 1234")
        drawOnce()
        tap(chipCrossX(), stripY())
        assertTrue(dismissed)
    }

    private fun drawOnce() {
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2000, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, width, view.measuredHeight)
        val bitmap = android.graphics.Bitmap.createBitmap(
            width,
            view.measuredHeight,
            android.graphics.Bitmap.Config.ARGB_8888
        )
        view.draw(android.graphics.Canvas(bitmap))
    }

    @Test
    fun aShortClipGivesAShortChipInTheMiddle() {
        view.setRecentClipChip("ok")
        drawOnce()

        val bounds = view.getChipBounds()
        assertTrue(
            "a two-character clip made a ${bounds.width()}px chip in a ${width}px strip",
            bounds.width() < width * 0.6f
        )
        val center = (bounds.left + bounds.right) / 2f
        assertTrue("the chip is not centred", kotlin.math.abs(center - width / 2f) < width * 0.08f)
    }

    @Test
    fun theChipNeverReachesTheToolbarIcons() {
        view.setRecentClipChip("Flat 4B, Sunrise Apartments, Kondapur, Hyderabad 500084, near the metro")
        drawOnce()

        val density = view.resources.displayMetrics.density
        val bounds = view.getChipBounds()
        val box = 44f * density
        val edge = 4.3f * density
        val leftIconsRight = edge + box * 2
        val chevronLeft = width - edge - box
        assertTrue(
            "the chip starts at ${bounds.left}, over the icons ending at $leftIconsRight",
            bounds.left > leftIconsRight
        )
        assertTrue(
            "the chip ends at ${bounds.right}, under the chevron starting at $chevronLeft",
            bounds.right < chevronLeft
        )
    }

    @Test
    fun tappingAnIconBesideTheChipDoesNotUseTheChip() {
        var tapped: String? = null
        var dismissed = false
        view.onClipChipTapped = { tapped = it }
        view.onClipChipDismissed = { dismissed = true }
        view.setRecentClipChip("order 1234")
        drawOnce()
        val density = view.resources.displayMetrics.density
        tap(22f * density, stripY())
        assertNull("a tap on the settings icon must not paste the chip", tapped)
        assertTrue("a tap on the settings icon must not dismiss the chip", !dismissed)
    }

    @Test
    fun anEmptyChipIsNotShown() {
        view.setRecentClipChip("   ")
        assertNull(view.getVisibleClipChip())
    }
}
