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
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The suggestion strip with the real engine behind it, at both pixel scales.
 *
 * The suggestions here come from [SuggestionEngine] itself, not a hand-written
 * list, so the picture shows what the keyboard would actually offer: word
 * completions while a word is being typed, and next-word predictions once it
 * is finished.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class PredictionStripScreenshotTest {

    private fun render(width: Int, height: Int, bottom: Int, suffix: String, typed: String, previous: String) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.GBOARD_DARK).commit()

        val engine = SuggestionEngine(context)
        val suggestions = engine.suggestionsFor(typed, previous)
        assertTrue(
            "the engine offered nothing for '$typed' after '$previous'",
            suggestions.isNotEmpty()
        )

        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(KeyGuardKeyboard(context))
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, width, view.measuredHeight)
        view.updateSuggestions(suggestions)

        val screen = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(screen)
        canvas.drawColor(Color.parseColor("#0B0B0B"))
        canvas.save()
        canvas.translate(0f, (bottom - view.measuredHeight).toFloat())
        view.draw(canvas)
        canvas.restore()

        val base = System.getenv("KEYGUARD_SHOT") ?: "/downloads/keyguard-strip.png"
        val out = File("${base.substringBeforeLast(".")}-$suffix.png")
        out.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot $suffix was not written", out.length() > 0)
        println("strip render: $suffix -> $suggestions")
    }

    // 1264px wide, the device the reference screenshots came from.

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-560dpi")
    fun midWordSuggestionsWide() {
        render(1264, 2780, 2626, "wide-midword", typed = "th", previous = "")
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-560dpi")
    fun nextWordPredictionWide() {
        render(1264, 2780, 2626, "wide-nextword", typed = "", previous = "i")
    }

    // 722px wide, the scale a downscaled capture shows.

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun midWordSuggestionsSmall() {
        render(722, 1588, 1500, "small-midword", typed = "th", previous = "")
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun nextWordPredictionSmall() {
        render(722, 1588, 1500, "small-nextword", typed = "", previous = "i")
    }
}
