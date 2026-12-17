package com.keyguard.keyboard.keyboard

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
 * The code chip in the field it is actually for.
 *
 * A six-digit OTP box is often declared number-password, or asks for no
 * personalized learning, which is what the keyboard treats as sensitive. The
 * code chip has to survive that: it was being suppressed on exactly the screen
 * it exists for. The copied-text chip, which can hold a password, still stays
 * out.
 */
@RunWith(RobolectricTestRunner::class)
class OtpChipSensitiveFieldTest {

    private lateinit var service: KeyGuardInputMethodService
    private lateinit var view: KeyGuardKeyboardView

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        // The only switch for codes is the system's grant, so that is what a
        // test has to give the app.
        android.provider.Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            "com.keyguard.keyboard/com.keyguard.keyboard.keyboard.KeyGuardNotificationListener"
        )
        OtpInbox.reset()
        service = Robolectric.buildService(KeyGuardInputMethodService::class.java).create().get()
        ReflectionHelpers.setField(
            service,
            "mInputConnection",
            object : InputConnectionWrapper(null, false) {}
        )
        service.onCreateInputView()
        view = ReflectionHelpers.getField(service, "keyboardView")
    }

    private fun refresh() {
        ReflectionHelpers.callInstanceMethod<Any>(service, "refreshStripChips")
    }

    @Test
    fun theCodeChipShowsEvenWhenTheFieldIsSensitive() {
        ReflectionHelpers.setField(service, "mustNotSuggest", true)
        ReflectionHelpers.setField(service, "mustNotLearn", true)

        OtpInbox.offer("168197", "Messages", System.currentTimeMillis())
        refresh()

        assertEquals("168197", view.getVisibleOtpChip())
    }

    @Test
    fun aCopiedClipStillStaysOutOfASensitiveField() {
        ReflectionHelpers.setField(service, "mustNotSuggest", true)
        ReflectionHelpers.setField(service, "mustNotLearn", true)
        ReflectionHelpers.setField(service, "pendingClipChip", "my secret address")

        refresh()

        assertNull(view.getVisibleClipChip())
    }

    @Test
    fun theCodeChipShowsOnTheDecimalNumberPad() {
        // The jio.com verify screen: a six-digit box that brings up the decimal
        // number pad, which the keyboard treats as a numeric field.
        val info = android.view.inputmethod.EditorInfo().apply {
            inputType = android.text.InputType.TYPE_CLASS_NUMBER or
                android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD
        }
        service.onStartInput(info, false)

        OtpInbox.offer("921613", "Messages", System.currentTimeMillis())
        refresh()

        assertEquals("921613", view.getVisibleOtpChip())
    }

    @Test
    fun theCodeChipIsGoneWhenAccessIsNotGranted() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        android.provider.Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            ""
        )
        OtpInbox.offer("168197", "Messages", System.currentTimeMillis())
        refresh()

        assertNull(view.getVisibleOtpChip())
    }
}
