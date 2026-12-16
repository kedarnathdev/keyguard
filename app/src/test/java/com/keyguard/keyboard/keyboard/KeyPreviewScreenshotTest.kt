package com.keyguard.keyboard.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

/**
 * Renders the keyboard with the key preview on screen to a PNG, using the real
 * drawing code for both the keyboard and the preview content view. This is a
 * rendering of the actual views, not a device screenshot.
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
        view.updateSuggestions(listOf("the", "then", "there"))

        // Press "g" so the preview shows above it.
        val key = keyboard.getKeys().first { it.code == 'G'.code }
        val bounds = view.keyBounds(key)!!
        val down = MotionEvent.obtain(
            0, 0, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0
        )
        view.onTouchEvent(down)
        down.recycle()

        val keyboardBitmap = Bitmap.createBitmap(1080, view.measuredHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(keyboardBitmap)
        canvas.drawColor(Color.WHITE)
        view.draw(canvas)

        val preview = view.getPreview()
        assertTrue("preview did not open", preview != null && preview.isShowing())

        val popupView = preview!!.window.contentView
        // Render at the window's real size, the way the window manager lays it out.
        val popupSize = preview.getPreviewSize()
        popupView.measure(
            View.MeasureSpec.makeMeasureSpec(popupSize, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(popupSize, View.MeasureSpec.EXACTLY)
        )
        popupView.layout(0, 0, popupSize, popupSize)
        val popupBitmap = Bitmap.createBitmap(popupSize, popupSize, Bitmap.Config.ARGB_8888)
        val popupCanvas = Canvas(popupBitmap)
        popupView.draw(popupCanvas)

        // Compose the way the window manager would: the preview sits just
        // above the pressed key, horizontally centred on it.
        val gap = 6f * view.resources.displayMetrics.density
        val left = (bounds.centerX() - popupBitmap.width / 2f).toInt()
        val top = (bounds.top - gap - popupBitmap.height).toInt()
        // The real window carries a 6dp elevation shadow; draw one so the
        // rendering matches what the device shows.
        val shadow = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(40, 0, 0, 0)
            maskFilter = android.graphics.BlurMaskFilter(8f, android.graphics.BlurMaskFilter.Blur.NORMAL)
        }
        canvas.drawRoundRect(
            android.graphics.RectF(
                left.toFloat(), top.toFloat() + 3f,
                left + popupBitmap.width.toFloat(), top + popupBitmap.height.toFloat() + 3f
            ),
            8f, 8f, shadow
        )
        canvas.drawBitmap(popupBitmap, left.toFloat(), top.toFloat(), null)

        val out = File("/downloads/keyguard-popup-preview.png")
        out.outputStream().use { keyboardBitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot was not written", out.length() > 0)

        val up = MotionEvent.obtain(
            0, 10, MotionEvent.ACTION_UP, bounds.centerX(), bounds.centerY(), 0
        )
        view.onTouchEvent(up)
        up.recycle()
    }
}
