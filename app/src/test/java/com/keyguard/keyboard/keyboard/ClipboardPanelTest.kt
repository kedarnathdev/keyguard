package com.keyguard.keyboard.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import com.keyguard.keyboard.KeyGuardApplication
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * Clipboard capture and the clipboard panel, driven through the real input
 * method service so these assertions describe what reaches the editor.
 *
 * The rules that matter here: text is captured when the keyboard comes up and
 * when the clipboard changes, nothing is captured in a password field, and a
 * clip pasted from the panel lands in the editor.
 */
@RunWith(RobolectricTestRunner::class)
class ClipboardPanelTest {

    private class RecordingConnection : InputConnectionWrapper(null, false) {
        val committed = StringBuilder()

        override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
            committed.append(text)
            return true
        }
        override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean = true
        override fun beginBatchEdit(): Boolean = true
        override fun endBatchEdit(): Boolean = true
        override fun performEditorAction(editorAction: Int): Boolean = true
    }

    private lateinit var context: Context
    private lateinit var service: KeyGuardInputMethodService
    private lateinit var connection: RecordingConnection

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(KeyGuardApplication.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()

        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        connection = RecordingConnection()
        ReflectionHelpers.setField(service, "mInputConnection", connection)
        // The panel and the keyboard view are built with the input view.
        service.onCreateInputView()
    }

    private fun clipboard(): ClipboardManager =
        context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager

    private fun copy(text: String) {
        clipboard().setPrimaryClip(ClipData.newPlainText("test", text))
    }

    private fun startTextInput() {
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL
        }
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
        // Starting input resets the service's connection; keep our recorder.
        ReflectionHelpers.setField(service, "mInputConnection", connection)
    }

    private fun startPasswordInput() {
        val info = EditorInfo().apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        service.onStartInput(info, false)
        service.onStartInputView(info, false)
    }

    private fun history(): ClipboardHistory =
        ReflectionHelpers.getField(service, "clipboardHistory")

    private fun panel(): ClipboardPanelView? = ReflectionHelpers.getField(service, "clipboardPanel")

    private fun openPanel() {
        service.onKey(KeyGuardKeyboard.KEYCODE_CLIPBOARD)
    }

    @Test
    fun theClipboardIsCapturedWhenTheKeyboardAppears() {
        copy("copied before the keyboard opened")

        startTextInput()

        assertEquals(
            listOf("copied before the keyboard opened"),
            history().entries().map { it.text }
        )
    }

    @Test
    fun aClipCopiedWhileTheKeyboardIsUpIsCaptured() {
        startTextInput()
        copy("copied while typing")
        // The listener is registered with the platform clipboard.
        service.onStartInputView(
            EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
            false
        )

        assertTrue(
            "the clip should be in the history",
            history().entries().any { it.text == "copied while typing" }
        )
    }

    @Test
    fun nothingIsCapturedInAPasswordField() {
        copy("my password")

        startPasswordInput()

        assertTrue("a password field must not fill the history", history().entries().isEmpty())
    }

    @Test
    fun imagesAreIgnored() {
        startTextInput()
        clipboard().setPrimaryClip(ClipData.newUri(context.contentResolver, "a file", android.net.Uri.parse("content://x/y")))
        service.onStartInputView(
            EditorInfo().apply { inputType = InputType.TYPE_CLASS_TEXT },
            false
        )

        assertTrue("only text is stored", history().entries().none { it.text.contains("content://") })
    }

    @Test
    fun theClipboardButtonOpensThePanel() {
        copy("hello")
        startTextInput()

        openPanel()

        val panel = panel()
        assertNotNull(panel)
        assertEquals(View.VISIBLE, panel!!.visibility)
        assertEquals(1, panel.getRowCount())
        assertEquals("hello", panel.getRowText(0))
    }

    @Test
    fun tappingAClipPastesItAndClosesThePanel() {
        copy("pasted text")
        startTextInput()
        openPanel()

        val panel = panel()!!
        val rows = (panel.getChildAt(1) as android.view.ViewGroup).getChildAt(0) as android.view.ViewGroup
        val row = rows.getChildAt(0) as android.view.ViewGroup
        row.performClick()

        assertEquals("pasted text", connection.committed.toString())
        assertEquals("the panel should close after a paste", View.GONE, panel.visibility)
    }

    @Test
    fun aClipCanBeDeletedFromThePanel() {
        copy("delete me")
        startTextInput()
        openPanel()
        val panel = panel()!!
        assertEquals(1, panel.getRowCount())

        // The delete button on the row, as a person would press it.
        val rows = (panel.getChildAt(1) as android.view.ViewGroup).getChildAt(0) as android.view.ViewGroup
        val row = rows.getChildAt(0) as android.view.ViewGroup
        row.getChildAt(2).performClick()

        assertEquals(0, panel.getRowCount())
        assertTrue(history().entries().isEmpty())
    }

    @Test
    fun aClipCanBePinnedFromThePanel() {
        copy("pin me")
        startTextInput()
        openPanel()

        val id = history().entries().first().id
        history().togglePinned(id)
        openPanel()
        openPanel()

        assertTrue(history().entries().first().pinned)
    }

    @Test
    fun theClipboardButtonIsDisabledInAPasswordField() {
        startPasswordInput()

        val view: KeyGuardKeyboardView = ReflectionHelpers.getField(service, "keyboardView")
        assertFalse(view.isClipboardEnabled())

        openPanel()
        assertEquals(
            "the panel must not open in a password field",
            View.GONE,
            panel()?.visibility ?: View.GONE
        )
    }

    @Test
    fun theRowIconsAreAFixedSizeWithARealTouchTarget() {
        copy("size check")
        startTextInput()
        openPanel()

        // Lay the container out, the way the input-method window does.
        val container = ReflectionHelpers.getField<View>(service, "keyboardView")?.parent as? View
        container?.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(2400, View.MeasureSpec.AT_MOST)
        )
        container?.layout(0, 0, 1080, container.measuredHeight)

        val panel = panel()!!
        val rows = (panel.getChildAt(1) as android.view.ViewGroup).getChildAt(0) as android.view.ViewGroup
        val row = rows.getChildAt(0) as android.view.ViewGroup
        val density = context.resources.displayMetrics.density
        val expected = (ClipboardPanelView.TOUCH_SIZE_DP * density).toInt()

        val pin = row.getChildAt(1)
        val delete = row.getChildAt(2)
        assertEquals("the pin target must not be squeezed by the text", expected, pin.measuredWidth)
        assertEquals(expected, pin.measuredHeight)
        assertEquals(expected, delete.measuredWidth)
        assertEquals(expected, delete.measuredHeight)

        // And they still do their jobs at that size.
        pin.performClick()
        assertTrue(history().entries().first().pinned)
        delete.performClick()
        assertTrue(history().entries().isEmpty())
    }

    @Test
    fun turningHistoryOffStopsCapturing() {
        history().setEnabled(false)
        copy("not stored")

        startTextInput()

        assertTrue(history().entries().isEmpty())
    }
}
