package com.keyguard.keyboard.keyboard

import android.app.Notification
import android.content.Context
import android.provider.Settings
import android.service.notification.StatusBarNotification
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
 * The path from a notification in the shade to the code the keyboard holds.
 *
 * These tests exist because the chip kept not appearing on his phone while the
 * system screen said notification access was granted. The listener, the gate in
 * front of it and the age of the notification are what decide that, so each is
 * driven here with the real service.
 */
@RunWith(RobolectricTestRunner::class)
class OtpListenerPipelineTest {

    private lateinit var context: Context
    private lateinit var listener: KeyGuardNotificationListener

    /** The Jio text, word for word, as it arrived at 12:45. */
    private val jioText = "921613 is your One time pass-word (OTP) to sign-in to your account " +
        "on www.jio.com. Please enter the OTP to proceed. @www.jio.com #921613"

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().clear().commit()
        OtpInbox.reset()
        grantAccess(true)
        listener = Robolectric.buildService(KeyGuardNotificationListener::class.java).create().get()
    }

    private fun grantAccess(granted: Boolean) {
        Settings.Secure.putString(
            context.contentResolver,
            "enabled_notification_listeners",
            if (granted) "com.keyguard.keyboard/com.keyguard.keyboard.keyboard.KeyGuardNotificationListener" else ""
        )
    }

    private fun notification(
        text: String,
        postTime: Long = System.currentTimeMillis(),
        title: String = "JX-JIONET-S"
    ): StatusBarNotification {
        val notification = Notification().apply {
            extras.putCharSequence(Notification.EXTRA_TITLE, title)
            extras.putCharSequence(Notification.EXTRA_TEXT, text)
        }
        return StatusBarNotification(
            "com.google.android.apps.messaging",
            "com.google.android.apps.messaging",
            1,
            null,
            1000,
            1000,
            0,
            notification,
            android.os.Process.myUserHandle(),
            postTime
        )
    }

    @Test
    fun theCodeInHisJioNotificationIsPickedUp() {
        listener.handle(notification(jioText))

        assertEquals("921613", OtpInbox.peek()?.value)
    }

    @Test
    fun theNotificationIsRecordedInDiagnostics() {
        listener.handle(notification(jioText))

        val prefs = context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
        assertEquals("921613", prefs.getString(KeyGuardNotificationListener.KEY_DIAG_CODE, null))
        assertEquals(1, prefs.getInt(KeyGuardNotificationListener.KEY_DIAG_SEEN, 0))
    }

    @Test
    fun aCodeFromTenMinutesAgoIsNotOffered() {
        listener.handle(notification(jioText, postTime = System.currentTimeMillis() - 10 * 60 * 1000L))

        assertNull(OtpInbox.peek())
    }

    @Test
    fun aCodeAgesFromWhenItArrivedNotFromWhenItWasRead() {
        val arrived = System.currentTimeMillis() - 4 * 60 * 1000L
        listener.handle(notification(jioText, postTime = arrived))

        // Offered, but four of its five minutes are already gone.
        assertEquals("921613", OtpInbox.peek()?.value)
        assertNull(OtpInbox.peek(arrived + OtpInbox.TTL_MILLIS + 1))
    }

    @Test
    fun nothingIsReadWhenNotificationAccessIsNotGranted() {
        grantAccess(false)

        listener.handle(notification(jioText))

        assertNull(OtpInbox.peek())
    }

    @Test
    fun theFeatureFollowsTheSystemGrantAndHasNoSecondSwitch() {
        grantAccess(true)
        assertEquals(true, KeyGuardNotificationListener.isEnabled(context))

        grantAccess(false)
        assertEquals(false, KeyGuardNotificationListener.isEnabled(context))
    }

    @Test
    fun anOlderMessageInTheThreadIsNotMistakenForTheNewCode() {
        // A thread where the newest message has the new code and an older one
        // holds a four-digit code from a previous login. Only the newest may be
        // read, or the old digits can win and get copied instead.
        val notification = Notification().apply {
            extras.putCharSequence(Notification.EXTRA_TITLE, "JX-JIONET-S")
            val messages = arrayOf<android.os.Parcelable>(
                android.os.Bundle().apply {
                    putCharSequence("text", "1376 is your One time pass-word (OTP)")
                    putLong("time", 1000L)
                },
                android.os.Bundle().apply {
                    putCharSequence("text", "826392 is your One time pass-word (OTP)")
                    putLong("time", 2000L)
                }
            )
            extras.putParcelableArray(Notification.EXTRA_MESSAGES, messages)
        }
        val sbn = StatusBarNotification(
            "com.google.android.apps.messaging",
            "com.google.android.apps.messaging",
            1,
            null,
            1000,
            1000,
            0,
            notification,
            android.os.Process.myUserHandle(),
            System.currentTimeMillis()
        )

        listener.handle(sbn)

        assertEquals("826392", OtpInbox.peek()?.value)
    }

    @Test
    fun theVisibleTextIsReadEvenWhenAMessageListIsPresent() {
        // His Jio message: the code is in the text the person sees, and the
        // conversation list holds an older message that has no code. Reading
        // only the list lost the code on his phone.
        val notification = Notification().apply {
            extras.putCharSequence(Notification.EXTRA_TITLE, "JK-JIONET-S")
            extras.putCharSequence(Notification.EXTRA_TEXT, jioText)
            val messages = arrayOf<android.os.Parcelable>(
                android.os.Bundle().apply {
                    putCharSequence("text", jioText)
                    putLong("time", 2000L)
                },
                android.os.Bundle().apply {
                    putCharSequence("text", "Your Jio recharge was successful")
                    putLong("time", 1000L)
                }
            )
            extras.putParcelableArray(Notification.EXTRA_MESSAGES, messages)
        }
        val sbn = StatusBarNotification(
            "com.google.android.apps.messaging",
            "com.google.android.apps.messaging",
            1,
            null,
            1000,
            1000,
            0,
            notification,
            android.os.Process.myUserHandle(),
            System.currentTimeMillis()
        )

        listener.handle(sbn)

        assertEquals("921613", OtpInbox.peek()?.value)
    }

    @Test
    fun aDismissedCodeIsNotBroughtBackByTheSameNotification() {
        listener.handle(notification(jioText))
        OtpInbox.clear()

        listener.handle(notification(jioText))

        assertNull(OtpInbox.peek())
    }
}
