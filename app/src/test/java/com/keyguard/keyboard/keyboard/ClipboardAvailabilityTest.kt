package com.keyguard.keyboard.keyboard

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnectionWrapper
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.util.ReflectionHelpers

/**
 * The clipboard button has to be there in every field that is not a password.
 *
 * It was being hidden whenever the field asked not to be learned from, which is
 * a different question: Chrome's address bar declares a URI field with
 * NO_SUGGESTIONS and NO_PERSONALIZED_LEARNING, so the button vanished there
 * while it showed in apps whose fields ask for nothing special.
 */
@RunWith(RobolectricTestRunner::class)
class ClipboardAvailabilityTest {

    private lateinit var service: KeyGuardInputMethodService
    private lateinit var view: KeyGuardKeyboardView

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .edit().clear().putBoolean("clipboard_history_enabled", true).commit()
        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(
            service,
            "mInputConnection",
            object : InputConnectionWrapper(null, false) {}
        )
        service.onCreateInputView()
        view = ReflectionHelpers.getField(service, "keyboardView")
    }

    private fun startField(inputType: Int, imeOptions: Int) {
        val info = EditorInfo().apply {
            this.inputType = inputType
            this.imeOptions = imeOptions
        }
        service.onStartInput(info, false)
    }

    @Test
    fun theButtonIsThereInChromessAddressBar() {
        startField(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or EditorInfo.IME_ACTION_GO
        )

        assertTrue("the clipboard button must be there in a URI field", view.isClipboardEnabled())
    }

    @Test
    fun theButtonIsThereInASearchBox() {
        startField(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_EDIT_TEXT or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            EditorInfo.IME_ACTION_SEARCH
        )

        assertTrue("the clipboard button must be there in a search box", view.isClipboardEnabled())
    }

    @Test
    fun theButtonIsThereInAPlainField() {
        startField(InputType.TYPE_CLASS_TEXT, EditorInfo.IME_ACTION_NONE)

        assertTrue(view.isClipboardEnabled())
    }

    @Test
    fun theButtonIsGoneInAPasswordField() {
        startField(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            EditorInfo.IME_ACTION_NONE
        )

        assertFalse("no clipboard button in a password field", view.isClipboardEnabled())
    }

    @Test
    fun theButtonIsGoneInANumericPasswordField() {
        startField(
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
            EditorInfo.IME_ACTION_NONE
        )

        assertFalse(view.isClipboardEnabled())
    }

    @Test
    fun thePanelSaysWhyThereIsNoCodeWhenAccessIsOff() {
        android.provider.Settings.Secure.putString(
            ApplicationProvider.getApplicationContext<android.content.Context>().contentResolver,
            "enabled_notification_listeners",
            ""
        )
        ReflectionHelpers.callInstanceMethod<Any>(service, "showClipboardPanel")

        val panel: ClipboardPanelView = ReflectionHelpers.getField(service, "clipboardPanel")
        assertTrue(
            "the panel must explain a missing code",
            panel.getStatusText()?.contains("notification access is off") == true
        )
    }

    @Test
    fun thePanelIsQuietWhenACodeWasFound() {
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        android.provider.Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "com.keyguard.keyboard/com.keyguard.keyboard.keyboard.KeyGuardNotificationListener"
        )
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, android.content.Context.MODE_PRIVATE)
            .edit()
            .putString(KeyGuardNotificationListener.KEY_DIAG_APP, "Messages")
            .putString(KeyGuardNotificationListener.KEY_DIAG_CODE, "826392")
            .commit()
        ReflectionHelpers.callInstanceMethod<Any>(service, "showClipboardPanel")

        val panel: ClipboardPanelView = ReflectionHelpers.getField(service, "clipboardPanel")
        org.junit.Assert.assertNull("no explanation needed when the code was found", panel.getStatusText())
    }
}
