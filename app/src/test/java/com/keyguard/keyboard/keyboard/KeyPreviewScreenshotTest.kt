package com.keyguard.keyboard.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

/**
 * Renders the keyboard with a key held down to a PNG, using the real drawing
 * code. The preview is part of the keyboard view now, so one render of the view
 * shows exactly what the device shows: no window composition, no shadow drawn
 * by hand.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class KeyPreviewScreenshotTest {

    private class Sink : InputConnectionWrapper(null, false) {
        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean = true
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = true
        override fun performEditorAction(editorAction: Int): Boolean = true
        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true
    }

    @Test
    fun renderPreviewAboveAPressedKey() {
        ApplicationProvider.getApplicationContext<Context>()
            .getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().putBoolean("key_popup", true).commit()

        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(service, "mInputConnection", Sink())

        val keyboard = KeyGuardKeyboard(service)
        val view = KeyGuardKeyboardView(service)
        view.setKeyboard(keyboard)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, 1080, view.measuredHeight)

        // Hold "g" so the preview is drawn above it.
        val key = keyboard.getKeys().first { it.code == 'G'.code }
        val bounds = view.keyBounds(key)!!
        val down = MotionEvent.obtain(
            0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0
        )
        view.onTouchEvent(down)
        down.recycle()

        assertTrue("the preview is not showing", view.isPreviewShowing())

        val bitmap = Bitmap.createBitmap(1080, view.measuredHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        view.draw(canvas)

        // The preview is painted where the view says it is: check the pixel in
        // the middle of its top edge, which is the fill and not the glyph.
        val preview = view.getPreviewBounds()
        val fill = view.getPreviewBackgroundColor()
        val probe = bitmap.getPixel(preview.centerX().toInt(), (preview.top + 6).toInt())
        assertEquals(
            "the preview fill is not where the view says it is: " +
                Integer.toHexString(probe) + " vs " + Integer.toHexString(fill),
            fill, probe
        )

        val out = File("/downloads/keyguard-key-preview.png")
        out.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot was not written", out.length() > 0)

        val up = MotionEvent.obtain(
            0, 10, MotionEvent.ACTION_UP, bounds.centerX(), bounds.centerY(), 0
        )
        view.onTouchEvent(up)
        up.recycle()
        assertTrue("the preview stayed after the finger lifted", !view.isPreviewShowing())
    }
}
