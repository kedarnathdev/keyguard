package com.keyguard.keyboard.keyboard

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * When the copied-text chip may appear, and when it must stay away.
 *
 * The complaint was that it came back every time the keyboard opened. A chip
 * is only offered for a copy that happens while the keyboard is up, and once
 * dismissed it stays dismissed until something new is copied.
 */
@RunWith(RobolectricTestRunner::class)
class ClipboardChipPersistenceTest {

    private lateinit var service: KeyGuardInputMethodService
    private lateinit var view: KeyGuardKeyboardView
    private lateinit var clipboard: ClipboardManager

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(
            service,
            "mInputConnection",
            object : InputConnectionWrapper(null, false) {}
        )
        service.onCreateInputView()
        view = ReflectionHelpers.getField(service, "keyboardView")
        clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    }

    private fun openKeyboard() {
        service.onStartInputView(null, false)
    }

    private fun copy(text: String) {
        clipboard.setPrimaryClip(ClipData.newPlainText("clip", text))
    }

    @Test
    fun openingTheKeyboardDoesNotOfferTheChip() {
        copy("copied before the keyboard came up")
        openKeyboard()
        assertNull(view.getVisibleClipChip())
    }

    @Test
    fun aCopyWhileTheKeyboardIsUpOffersTheChip() {
        openKeyboard()
        copy("copied while typing")
        assertEquals("copied while typing", view.getVisibleClipChip())
    }

    @Test
    fun aDismissedChipStaysGoneAcrossKeyboardSessions() {
        openKeyboard()
        copy("dismiss me")
        assertEquals("dismiss me", view.getVisibleClipChip())

        view.onClipChipDismissed?.invoke()
        assertNull(view.getVisibleClipChip())

        // Reopening the keyboard reads the clipboard again; the chip must not
        // come back with it.
        openKeyboard()
        assertNull(view.getVisibleClipChip())
    }

    @Test
    fun aNewCopyAfterADismissalOffersTheChipAgain() {
        openKeyboard()
        copy("first")
        view.onClipChipDismissed?.invoke()
        assertNull(view.getVisibleClipChip())

        copy("second")
        assertEquals("second", view.getVisibleClipChip())
    }
}
