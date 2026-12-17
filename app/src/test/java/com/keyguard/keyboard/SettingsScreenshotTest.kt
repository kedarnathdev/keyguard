package com.keyguard.keyboard

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import androidx.recyclerview.widget.RecyclerView
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/**
 * The Settings screen at both widths, drawn by the app's own code.
 *
 * The codes row changed from a switch of ours to a row that reports the system
 * grant, and Diagnostics gained a scan row. Long summaries are exactly what a
 * narrow screen clips, so this is checked at his width as well as a wide one.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenshotTest {

    private fun render(width: Int, height: Int, suffix: String, scrollTo: Int = 0) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val root: View = activity.window.decorView
        root.measure(
            View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
        )
        root.layout(0, 0, width, height)

        val list = findRecycler(root)
        if (list != null && scrollTo > 0) {
            list.scrollToPosition(scrollTo)
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, width, height)
        }

        val screen = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(screen)
        canvas.drawColor(Color.BLACK)
        root.draw(canvas)

        val base = System.getenv("KEYGUARD_SHOT") ?: "/downloads/keyguard-settings.png"
        val out = File("${base.substringBeforeLast(".")}-$suffix.png")
        out.outputStream().use { screen.compress(Bitmap.CompressFormat.PNG, 100, it) }
        assertTrue("screenshot $suffix was not written", out.length() > 0)
    }

    private fun findRecycler(view: View): RecyclerView? {
        if (view is RecyclerView) return view
        if (view is android.view.ViewGroup) {
            for (i in 0 until view.childCount) {
                findRecycler(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-560dpi")
    fun settingsSmallCodesRow() {
        render(722, 1588, "small-codes", scrollTo = 12)
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-560dpi")
    fun settingsSmallDiagnostics() {
        render(722, 1588, "small-diagnostics", scrollTo = 18)
    }

    @Test
    @Config(qualifiers = "w1264dp-h2780dp-night-560dpi")
    fun settingsWideCodesRow() {
        render(1264, 2780, "wide-codes", scrollTo = 12)
    }
}
