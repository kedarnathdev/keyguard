package com.keyguard.keyboard.keyboard

import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log

/**
 * Reads incoming notifications to find one-time codes.
 *
 * Why a notification listener and not SMS: an input method cannot receive SMS.
 * READ_SMS and RECEIVE_SMS are restricted by Google Play to apps that are the
 * device's default SMS handler, so a keyboard could only ship them outside the
 * store; the SMS User Consent API asks the user per message and only for the
 * app that is waiting for that message, which a keyboard never is. The
 * notification the messaging app posts carries the same code, and reading
 * notifications needs a special access grant rather than a restricted
 * permission. It is what other keyboards do.
 *
 * The grant is broad: notification access lets a listener read every
 * notification. So the feature is off until it is switched on in Settings,
 * this service does nothing while it is off, and only the text of a
 * notification is examined, never stored, and only a code that matches is kept
 * (in memory, for five minutes).
 */
class KeyGuardNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        if (!isEnabled(this)) return
        // A code can arrive while the keyboard's process is dead. Look at what
        // is already in the shade so a fresh one is not missed.
        try {
            activeNotifications
                ?.sortedByDescending { it.postTime }
                ?.take(MAX_BACKLOG)
                ?.forEach { handle(it) }
        } catch (e: Exception) {
            Log.w(TAG, "could not read active notifications", e)
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        handle(sbn)
    }

    private fun handle(sbn: StatusBarNotification) {
        if (!isEnabled(this)) return
        if (sbn.packageName == packageName) return
        val notification = sbn.notification ?: return
        // Ongoing notifications are music, downloads and foreground services;
        // none of them carry a code.
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val text = collectText(notification) ?: return
        val code = OtpDetector.extract(text) ?: return
        if (!OtpInbox.offer(code, appLabel(sbn.packageName))) return
        copyToClipboard(code)
    }

    /**
     * Put the code on the system clipboard, which is what he asked for: the
     * code is ready to paste anywhere. The keyboard's own history refuses it
     * (see [OtpInbox.isHeldCode]), so it is never stored there.
     */
    private fun copyToClipboard(code: String) {
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
            clipboard.setPrimaryClip(ClipData.newPlainText("one-time code", code))
        } catch (e: Exception) {
            Log.w(TAG, "could not copy the code", e)
        }
    }

    /** Every piece of text a notification exposes, newest part first. */
    private fun collectText(notification: Notification): String? {
        val extras = notification.extras ?: return null
        val parts = ArrayList<String>(6)
        extras.getCharSequence(Notification.EXTRA_TITLE)?.let { parts.add(it.toString()) }
        extras.getCharSequence(Notification.EXTRA_TEXT)?.let { parts.add(it.toString()) }
        extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.let { parts.add(it.toString()) }
        extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.let { parts.add(it.toString()) }
        extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.let { parts.add(it.toString()) }
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
            ?.forEach { parts.add(it.toString()) }
        if (parts.isEmpty()) return null
        return parts.joinToString(" ").take(MAX_TEXT_CHARS)
    }

    private fun appLabel(packageName: String): String {
        return try {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (e: Exception) {
            packageName
        }
    }

    companion object {
        private const val TAG = "KeyGuardOtp"
        private const val MAX_TEXT_CHARS = 1000
        private const val MAX_BACKLOG = 12

        const val PREF_OTP_DETECTION = "otp_detection"

        /** The feature is off unless it was switched on in Settings. */
        fun isEnabled(context: Context): Boolean =
            context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(PREF_OTP_DETECTION, false)
    }
}
