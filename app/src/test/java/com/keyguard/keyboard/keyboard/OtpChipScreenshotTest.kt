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
 * The strip with a code chip and with a copied-text chip, at both pixel
 * scales, drawn by the keyboard's own code.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OtpChipScreenshotTest {

    private fun render(width: Int, height: Int, bottom: Int, suffix: String, setup: (KeyGuardKeyboardView) -> Unit) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().putString(KeyboardThemes.PREF_KEY, KeyboardThemes.GBOARD_DARK).commit()

        val view = KeyGuardKeyboardView(context)
        view.setKeyboard(KeyGuardKeyboard(context))
        view.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST)
        )
        view.layout(0, 0, width, view.measuredHeight)
        setup(view)

        val screen = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(screen)
        canvas.drawColor(Color.parseColor("#0B0B0B"))
        canvas.save()
        canvas.translate(0f, (bottom - view.measuredHeight).toFloat())
        view.draw(canvas)
        canvas.restore()

        val base = System.getenv("KEYGUARD_SHOT") ?: "/downloads/keyguard-otp.png"
        val out = File("${base.substringBeforeLast(".")}-$suffix.png")
        out.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot $suffix was not written", out.length() > 0)
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-560dpi")
    fun codeChipWide() {
        render(1264, 2780, 2626, "wide-otp") { it.setOtpChip("482913", "Messages") }
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-560dpi")
    fun copiedChipWide() {
        render(1264, 2780, 2626, "wide-copied") { it.setRecentClipChip("Flat 4B, Sunrise Apartments, Kondapur") }
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun codeChipSmall() {
        render(722, 1588, 1500, "small-otp") { it.setOtpChip("482913", "Messages") }
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun copiedChipSmall() {
        render(722, 1588, 1500, "small-copied") { it.setRecentClipChip("Flat 4B, Sunrise Apartments, Kondapur") }
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun shortClipChipSmall() {
        render(722, 1588, 1500, "small-short") { it.setRecentClipChip("ok") }
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun longClipChipSmall() {
        render(722, 1588, 1500, "small-long") {
            it.setRecentClipChip(
                "Flat 4B, Sunrise Apartments, Kondapur, Hyderabad 500084, near the metro station gate 2"
            )
        }
    }
}
