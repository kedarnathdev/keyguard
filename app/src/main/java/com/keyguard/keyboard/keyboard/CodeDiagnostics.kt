package com.keyguard.keyboard.keyboard

import android.content.Context
import android.util.Log

/**
 * What the code reader last saw, kept only so Settings can say why a chip did
 * not appear. One message excerpt and one decision, never the whole inbox.
 */
object CodeDiagnostics {

    const val KEY_AT = "otp_diag_at"
    const val KEY_SENDER = "otp_diag_app"
    const val KEY_TEXT = "otp_diag_text"
    const val KEY_CODE = "otp_diag_code"
    const val KEY_SEEN = "otp_diag_seen"

    private const val TAG = "KeyGuardCodes"
    private const val MAX_TEXT = 160

    /** Record one message and what was made of it. */
    fun record(context: Context, sender: String?, text: String, code: String?) {
        try {
            val prefs = context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit()
                .putLong(KEY_AT, System.currentTimeMillis())
                .putString(KEY_SENDER, sender ?: "SMS")
                .putString(KEY_TEXT, text.take(MAX_TEXT))
                .putString(KEY_CODE, code ?: "")
                .putInt(KEY_SEEN, prefs.getInt(KEY_SEEN, 0) + 1)
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "could not record diagnostics", e)
        }
    }

    fun clear(context: Context) {
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_AT)
            .remove(KEY_SENDER)
            .remove(KEY_TEXT)
            .remove(KEY_CODE)
            .apply()
    }
}
