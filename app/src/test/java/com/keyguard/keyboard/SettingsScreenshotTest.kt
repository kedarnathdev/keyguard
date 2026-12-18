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
 * The whole Settings screen, drawn by the app's own code, at the two widths
 * that matter.
 *
 * His phone is 722 px wide at density 2, so that is 361dp and the qualifier has
 * to say xhdpi. An earlier version of this test drew a 722 px canvas with a
 * 560dpi qualifier, which is 206dp of screen: the header ate the height, rows
 * overlapped and text was clipped, and the picture was of nothing real. The
 * density here has to match the canvas or the render lies.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SettingsScreenshotTest {

    private fun render(width: Int, height: Int, suffix: String, scrollTo: Int = 0) {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        val root: View = activity.window.decorView

        fun layout() {
            root.measure(
                View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY)
            )
            root.layout(0, 0, width, height)
        }
        layout()

        if (scrollTo > 0) {
            findRecycler(root)?.scrollToPosition(scrollTo)
            layout()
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

    /** His phone, exactly: 722 px at density 2, the screen he sees when he opens Settings. */
    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun settingsOnHisPhone() {
        render(722, 1588, "phone")
    }

    /** The whole list at his width, so nothing below the fold is missed. */
    @Test
    @Config(qualifiers = "w361dp-h1500dp-night-xhdpi")
    fun settingsWholeListSmall() {
        render(722, 3000, "small-whole")
    }

    /** The whole list at 1264 px, the wide case that has caught bugs before. */
    @Test
    @Config(qualifiers = "w632dp-h1500dp-night-xhdpi")
    fun settingsWholeListWide() {
        render(1264, 3000, "wide-whole")
    }

    /** His phone scrolled to the codes and diagnostics rows. */
    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun settingsCodesRowsOnHisPhone() {
        render(722, 1588, "phone-codes", scrollTo = 9)
    }

    /**
     * The codes row in its failing state: notification access granted, and the
     * system has not connected the listener. This is the line he reads when a
     * code does not appear.
     */
    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun settingsCodesRowWaitingForListener() {
        android.provider.Settings.Secure.putString(
            androidx.test.core.app.ApplicationProvider
                .getApplicationContext<android.content.Context>().contentResolver,
            "enabled_notification_listeners",
            "com.keyguard.keyboard/com.keyguard.keyboard.keyboard.KeyGuardNotificationListener"
        )
        render(722, 1588, "phone-codes-waiting", scrollTo = 13)
    }

    @Test
    @Config(qualifiers = "w361dp-h794dp-night-xhdpi")
    fun settingsDiagnosticsOnHisPhone() {
        render(722, 1588, "phone-diagnostics", scrollTo = 15)
    }
}
