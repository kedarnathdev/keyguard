package com.keyguard.keyboard.keyboard

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.util.ReflectionHelpers
import java.io.File

/**
 * The clipboard panel at the smaller pixel scale a 721px-wide capture shows.
 *
 * The panel's row controls were font glyphs sized by text measurement, and at
 * this scale they collapsed to a few pixels on the phone. Rendering here means
 * the harness covers that scale instead of only the 1264px one.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w361dp-h794dp-night-xhdpi")
class ClipboardPanelSmallScreenshotTest {

    private fun render(suffix: String): File {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().clear().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.GBOARD_DARK).commit()

        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(
            service,
            "mInputConnection",
            object : android.view.inputmethod.InputConnectionWrapper(null, false) {}
        )
        val container = service.onCreateInputView()

        val history = ReflectionHelpers.getField<ClipboardHistory>(service, "clipboardHistory")
        history.capture("https://github.com/kedarnathdev/keyguard/pull/2")
        history.capture("Flat 4B, Sunrise Apartments, Kondapur, Hyderabad 500084")
        history.capture("Thanks, will send the signed APK tonight.")
        history.setPinned(history.entries().first { it.text.startsWith("Flat 4B") }.id, true)
        service.onKey(KeyGuardKeyboard.KEYCODE_CLIPBOARD)

        val width = (361 * context.resources.displayMetrics.density).toInt()
        val height = (794 * context.resources.displayMetrics.density).toInt()
        container.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
        )
        container.layout(0, 0, width, container.measuredHeight)

        val screen = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(screen)
        canvas.drawColor(Color.parseColor("#0B0B0B"))
        canvas.save()
        canvas.translate(0f, (height - container.measuredHeight).toFloat())
        container.draw(canvas)
        canvas.restore()

        val base = System.getenv("KEYGUARD_SHOT") ?: "/downloads/keyguard-keyboard.png"
        val out = File("${base.substringBeforeLast(".")}-$suffix.png")
        out.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot was not written", out.length() > 0)
        return out
    }

    @Test
    fun renderClipboardPanelAtCaptureScale() {
        render("clipboard-small")
    }
}
