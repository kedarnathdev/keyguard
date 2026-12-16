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
import java.io.File

/**
 * Renders the whole keyboard at the phone's real size with the app's own
 * drawing code, so layout changes can be compared against a screenshot of a
 * reference keyboard pixel for pixel.
 *
 * The canvas is 1264x2780 at 560dpi (density 3.5), the device the reference
 * screenshots came from, and the keyboard is pinned to the bottom edge the way
 * the system lays it out above the navigation bar.
 *
 * Set KEYGUARD_SHOT to change the output path (the name gets -toolbar and
 * -suggestions before the extension).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w361dp-h794dp-night-560dpi")
class KeyboardScreenshotTest {

    private fun render(
        suggestions: List<String>,
        out: File,
        mode: Int = KeyGuardKeyboard.MODE_TEXT
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val keyboard = KeyGuardKeyboard(context)
        keyboard.setMode(mode)
        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(keyboard)
        view.measure(
            View.MeasureSpec.makeMeasureSpec(SCREEN_WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(SCREEN_HEIGHT, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, SCREEN_WIDTH, view.measuredHeight)
        if (suggestions.isNotEmpty()) view.updateSuggestions(suggestions)

        val screen = Bitmap.createBitmap(SCREEN_WIDTH, SCREEN_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(screen)
        canvas.drawColor(Color.parseColor("#0B0B0B"))

        // Bottom edge of the keyboard sits on the navigation bar, as on device.
        canvas.save()
        canvas.translate(0f, (KEYBOARD_BOTTOM - view.measuredHeight).toFloat())
        view.draw(canvas)
        canvas.restore()

        out.parentFile?.mkdirs()
        out.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot was not written", out.length() > 0)
    }

    private fun outputPath(suffix: String): File {
        val base = System.getenv("KEYGUARD_SHOT") ?: "/downloads/keyguard-keyboard.png"
        val name = base.substringBeforeLast(".")
        val ext = base.substringAfterLast(".", "png")
        return File("$name-$suffix.$ext")
    }

    @Test
    fun renderToolbarStrip() {
        render(emptyList(), outputPath("toolbar"))
    }

    @Test
    fun renderSuggestions() {
        render(listOf("the", "then", "there"), outputPath("suggestions"))
    }

    @Test
    fun renderSymbols() {
        render(emptyList(), outputPath("symbols"), KeyGuardKeyboard.MODE_SYMBOLS)
    }

    @Test
    fun renderEmoji() {
        render(emptyList(), outputPath("emoji"), KeyGuardKeyboard.MODE_EMOJI)
    }

    private companion object {
        const val SCREEN_WIDTH = 1264
        const val SCREEN_HEIGHT = 2780

        /** Where the keyboard's bottom edge sits on the reference screenshots. */
        const val KEYBOARD_BOTTOM = 2626
    }
}
