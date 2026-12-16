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
import org.robolectric.util.ReflectionHelpers
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * Renders the whole keyboard at the phone's real size with the app's own
 * drawing code, so layout, theme and key-label changes can be compared against
 * a screenshot of a reference keyboard pixel for pixel.
 *
 * The canvas is 1264x2780 at 560dpi (density 3.5), the device the reference
 * screenshots came from, and the keyboard is pinned to the bottom edge the way
 * the system lays it out above the navigation bar.
 *
 * Set KEYGUARD_SHOT to change the output path; each render gets its own suffix.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w361dp-h794dp-night-560dpi")
class KeyboardScreenshotTest {

    private fun render(
        suffix: String,
        suggestions: List<String> = emptyList(),
        mode: Int = KeyGuardKeyboard.MODE_TEXT,
        theme: String = KeyboardThemes.GBOARD_DARK,
        shifted: Boolean = false
    ) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().putString(KeyboardThemes.PREF_KEY, theme).commit()

        val keyboard = KeyGuardKeyboard(context)
        keyboard.setMode(mode)
        if (shifted) {
            keyboard.toggleShift()
            keyboard.toggleShift()
        }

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

        val out = outputPath(suffix)
        out.parentFile?.mkdirs()
        out.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot $suffix was not written", out.length() > 0)
    }

    private fun outputPath(suffix: String): File {
        val base = System.getenv("KEYGUARD_SHOT") ?: "/downloads/keyguard-keyboard.png"
        val name = base.substringBeforeLast(".")
        val ext = base.substringAfterLast(".", "png")
        return File("$name-$suffix.$ext")
    }

    @Test
    fun renderToolbarStrip() {
        render("toolbar")
    }

    @Test
    fun renderSuggestions() {
        render("suggestions", suggestions = listOf("the", "then", "there"))
    }

    @Test
    fun renderSymbols() {
        render("symbols", mode = KeyGuardKeyboard.MODE_SYMBOLS)
    }

    @Test
    fun renderEmoji() {
        render("emoji", mode = KeyGuardKeyboard.MODE_EMOJI)
    }

    /** Caps lock: uppercase labels and the locked shift glyph. */
    @Test
    fun renderCapsLock() {
        render("caps", shifted = true)
    }

    /** The clipboard panel, opened the way the toolbar button opens it. */
    @Test
    fun renderClipboardPanel() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().clear().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.GBOARD_DARK).commit()

        val service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        // The toolbar routes through onKey, which needs an editor to talk to.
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

        container.measure(
            View.MeasureSpec.makeMeasureSpec(SCREEN_WIDTH, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(SCREEN_HEIGHT, View.MeasureSpec.AT_MOST)
        )
        container.layout(0, 0, SCREEN_WIDTH, container.measuredHeight)

        val screen = Bitmap.createBitmap(SCREEN_WIDTH, SCREEN_HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(screen)
        canvas.drawColor(Color.parseColor("#0B0B0B"))
        canvas.save()
        canvas.translate(0f, (KEYBOARD_BOTTOM - container.measuredHeight).toFloat())
        container.draw(canvas)
        canvas.restore()

        val out = outputPath("clipboard")
        out.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("clipboard screenshot was not written", out.length() > 0)
    }

    @Test
    fun renderThemes() {
        for (theme in KeyboardThemes.all) {
            render("theme-${theme.id}", theme = theme.id)
        }
    }

    private companion object {
        const val SCREEN_WIDTH = 1264
        const val SCREEN_HEIGHT = 2780

        /** Where the keyboard's bottom edge sits on the reference screenshots. */
        const val KEYBOARD_BOTTOM = 2626
    }
}
