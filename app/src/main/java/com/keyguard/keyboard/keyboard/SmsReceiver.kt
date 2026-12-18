package com.keyguard.keyboard.keyboard

import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.util.Log

/**
 * Reads the code out of an incoming text message.
 *
 * This is the primary path now, not the notification. A notification is a
 * summary that each messaging app renders its own way, and on Android 15 the
 * system is allowed to withhold its text from a listener it does not trust.
 * The SMS is the message itself: full text, no summary, no thread ordering, no
 * redaction. It costs one runtime permission, RECEIVE_SMS, which a sideloaded
 * app can hold.
 *
 * The notification listener stays as the fallback for anything that does not
 * arrive as a text message.
 */
class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!hasSmsAccess(context)) return

        val messages = try {
            Telephony.Sms.Intents.getMessagesFromIntent(intent)
        } catch (e: Exception) {
            Log.w(TAG, "could not read the incoming message", e)
            null
        } ?: return
        if (messages.isEmpty()) return

        // A long message arrives in parts; the code can straddle two of them.
        val body = messages.joinToString("") { it.displayMessageBody ?: "" }
        val sender = messages.firstOrNull()?.displayOriginatingAddress
        val arrivedAt = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()

        val code = OtpExtractor.extract(body, sender) ?: run {
            recordSeen(context, sender, body, null)
            return
        }
        recordSeen(context, sender, body, code)
        if (!OtpInbox.offer(code, sender ?: "SMS", arrivedAt)) return
        copyToClipboard(context, code)
    }

    private fun copyToClipboard(context: Context, code: String) {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("one-time code", code))
        } catch (e: Exception) {
            Log.w(TAG, "could not copy the code", e)
        }
    }

    /** Keep the same diagnostics the notification path writes, so the Codes row stays truthful. */
    private fun recordSeen(context: Context, sender: String?, body: String, code: String?) {
        try {
            val prefs = context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putLong(KeyGuardNotificationListener.KEY_DIAG_AT, System.currentTimeMillis())
                .putString(KeyGuardNotificationListener.KEY_DIAG_APP, sender ?: "SMS")
                .putString(KeyGuardNotificationListener.KEY_DIAG_TEXT, body.take(160))
                .putString(KeyGuardNotificationListener.KEY_DIAG_CODE, code ?: "")
                .putBoolean(KeyGuardNotificationListener.KEY_DIAG_REDACTED, false)
                .putInt(
                    KeyGuardNotificationListener.KEY_DIAG_SEEN,
                    prefs.getInt(KeyGuardNotificationListener.KEY_DIAG_SEEN, 0) + 1
                )
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "could not record diagnostics", e)
        }
    }

    companion object {
        private const val TAG = "KeyGuardSms"

        /** True when the person has allowed reading text messages. */
        fun hasSmsAccess(context: Context): Boolean = try {
            context.checkSelfPermission(android.Manifest.permission.RECEIVE_SMS) ==
                android.content.pm.PackageManager.PERMISSION_GRANTED
        } catch (e: Exception) {
            false
        }
    }
}
