package com.keyguard.keyboard.keyboard

import android.app.Notification
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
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
 * notification. So only the text of a notification is examined, never stored,
 * and only a code that matches is kept (in memory, for five minutes).
 *
 * There is one switch for the whole feature and it is the system's grant, not
 * a second preference of ours. See [isEnabled].
 */
class KeyGuardNotificationListener : NotificationListenerService() {

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        connected = true
        writeDiagnostics(app = null, text = null, code = null)
        if (!isEnabled(this)) return
        // A code can arrive while the keyboard's process is dead. Look at what
        // is already in the shade so a fresh one is not missed.
        scanBacklog()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        handle(sbn)
    }

    override fun onListenerDisconnected() {
        connected = false
        if (instance === this) instance = null
        writeDiagnostics(app = null, text = null, code = null)
        super.onListenerDisconnected()
    }

    internal fun handle(sbn: StatusBarNotification) {
        if (!isEnabled(this)) return
        if (sbn.packageName == packageName) return
        val notification = sbn.notification ?: return
        // Ongoing notifications are music, downloads and foreground services;
        // none of them carry a code.
        if (notification.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val label = appLabel(sbn.packageName)
        // Try each surface the notification exposes, most authoritative first,
        // and take the first that yields a code. Reading only one of them is
        // what lost his Jio message: a messaging notification can carry the
        // visible text in one field and a conversation list in another, and the
        // list is not always newest-last.
        val surfaces = textSurfaces(notification)
        val text = surfaces.firstOrNull()
        // Android can hand a listener a stand-in line instead of the text. Say
        // so, or a hidden code looks exactly like a code we failed to find.
        val redacted = redactionLine()?.let { text?.contains(it) == true } ?: false
        var code: String? = null
        for (surface in surfaces) {
            code = OtpDetector.extract(surface)
            if (code != null) break
        }
        countSeen()
        // Record what was seen and what was made of it before acting on it, so
        // Settings can show it even when nothing came of it.
        writeDiagnostics(label, text, code, redacted)
        if (text == null || code == null) return

        // Age a code from when the notification was posted, not from when it was
        // read. Reading the shade when the keyboard opens must not hand back a
        // code that arrived half an hour ago as if it were fresh.
        val now = System.currentTimeMillis()
        val receivedAt = if (sbn.postTime in 1 until now) sbn.postTime else now
        if (now - receivedAt > OtpInbox.TTL_MILLIS) return

        if (!OtpInbox.offer(code, label, receivedAt)) return
        copyToClipboard(code)
    }

    /**
     * Read the notifications already in the shade and look for a code in them.
     *
     * Called when the listener connects, and when the keyboard is shown, because
     * the code usually arrives while the keyboard is closed and its process may
     * not have been alive to hear [onNotificationPosted].
     */
    internal fun scanBacklog(): ScanResult {
        val posted = try {
            activeNotifications
        } catch (e: Exception) {
            Log.w(TAG, "could not read active notifications", e)
            return ScanResult(ScanOutcome.ERROR, 0, null, e.javaClass.simpleName)
        }
        if (posted == null || posted.isEmpty()) {
            writeScanResult(ScanOutcome.EMPTY, 0, null, null)
            return ScanResult(ScanOutcome.EMPTY, 0, null, null)
        }

        var scanned = 0
        for (sbn in posted.sortedByDescending { it.postTime }.take(MAX_BACKLOG)) {
            scanned++
            handle(sbn)
        }
        val code = OtpInbox.peek()?.value
        val outcome = if (code != null) ScanOutcome.FOUND else ScanOutcome.NO_CODE
        writeScanResult(outcome, scanned, code, null)
        return ScanResult(outcome, scanned, code, null)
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

    /**
     * Every text surface a notification exposes, most authoritative first.
     *
     * The first entry is what the person actually sees, which is where a code
     * is. The conversation list comes later and is only consulted when the
     * visible text has no code in it, so an older code in the thread cannot
     * beat the one that just arrived.
     */
    internal fun textSurfaces(notification: Notification): List<String> {
        val extras = notification.extras ?: return emptyList()
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim()
        val out = ArrayList<String>(6)

        fun add(body: CharSequence?) {
            val bodyText = body?.toString()?.trim().orEmpty()
            if (bodyText.isEmpty()) return
            val joined = if (title.isNullOrEmpty()) bodyText else "$title $bodyText"
            val capped = joined.take(MAX_TEXT_CHARS)
            if (out.none { it == capped }) out.add(capped)
        }

        add(extras.getCharSequence(Notification.EXTRA_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_BIG_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        add(extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT))
        add(newestMessage(extras))
        extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.forEach { add(it) }
        if (out.isEmpty() && !title.isNullOrEmpty()) out.add(title)
        return out
    }

    /** The newest entry of a messaging-style notification's message list. */
    @Suppress("DEPRECATION") // The typed getParcelableArray is API 33.
    private fun newestMessage(extras: android.os.Bundle): String? {
        val messages = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return null
        var newest: String? = null
        var newestAt = Long.MIN_VALUE
        for (item in messages) {
            val bundle = item as? android.os.Bundle ?: continue
            val text = bundle.getCharSequence("text")?.toString() ?: continue
            val at = bundle.getLong("time", 0L)
            if (newest == null || at >= newestAt) {
                newest = text
                newestAt = at
            }
        }
        return newest
    }

    /**
     * The line Android puts in place of a notification's text when it will not
     * let this listener read it. Android 15 hides the text of some
     * notifications from listeners it does not trust, and the code is then
     * unreadable by anyone; the Diagnostics row has to say that rather than
     * leave it looking like a miss.
     */
    private fun redactionLine(): String? = try {
        val system = android.content.res.Resources.getSystem()
        val id = system.getIdentifier("redacted_notification_message", "string", "android")
        if (id == 0) null else system.getString(id)
    } catch (e: Exception) {
        null
    }

    private fun appLabel(packageName: String): String {
        return try {
            val pm = packageManager
            pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
        } catch (e: Exception) {
            packageName
        }
    }

    /** How many notifications the listener has looked at, so a report can say whether any arrived. */
    private fun countSeen() {
        try {
            val p = prefs()
            p.edit().putInt(KEY_DIAG_SEEN, p.getInt(KEY_DIAG_SEEN, 0) + 1).apply()
        } catch (e: Exception) {
            Log.w(TAG, "could not count notifications", e)
        }
    }

    /**
     * Write down the last notification the listener handled, and whether a code
     * came out of it, so the Settings diagnostics can show it instead of both
     * of us guessing. Only the most recent one is kept, cut to a short excerpt,
     * and it is cleared when the feature is switched off.
     */
    private fun writeDiagnostics(app: String?, text: String?, code: String?, redacted: Boolean = false) {
        try {
            val editor = prefs().edit()
            editor.putBoolean(KEY_DIAG_CONNECTED, connected)
            if (text != null || app != null) {
                editor.putLong(KEY_DIAG_AT, System.currentTimeMillis())
                editor.putString(KEY_DIAG_APP, app)
                editor.putString(KEY_DIAG_TEXT, text?.take(MAX_DIAG_TEXT))
                editor.putString(KEY_DIAG_CODE, code ?: "")
                editor.putBoolean(KEY_DIAG_REDACTED, redacted)
            }
            editor.apply()
        } catch (e: Exception) {
            Log.w(TAG, "could not record diagnostics", e)
        }
    }

    /** The result of the last scan of the shade, for the Diagnostics screen. */
    private fun writeScanResult(outcome: ScanOutcome, scanned: Int, code: String?, detail: String?) {
        try {
            prefs().edit()
                .putLong(KEY_DIAG_SCAN_AT, System.currentTimeMillis())
                .putInt(KEY_DIAG_SCAN_COUNT, scanned)
                .putString(KEY_DIAG_SCAN_CODE, code ?: "")
                .putString(KEY_DIAG_SCAN_OUTCOME, outcome.name)
                .putString(KEY_DIAG_SCAN_DETAIL, detail ?: "")
                .apply()
        } catch (e: Exception) {
            Log.w(TAG, "could not record the scan result", e)
        }
    }

    private fun prefs() = getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)

    /** Why a scan of the shade came out the way it did. */
    enum class ScanOutcome {
        /** Notification access is not granted, so there is nothing to ask. */
        NO_ACCESS,
        /** Access is granted but the system has not bound the listener. */
        NOT_BOUND,
        /** The listener is bound and the shade held no notifications at all. */
        EMPTY,
        /** The listener is bound and the shade held notifications, none with a code. */
        NO_CODE,
        /** A code came out of it. */
        FOUND,
        /** The system refused the call. */
        ERROR,
    }

    /** What a scan of the shade found, and why when it found nothing. */
    data class ScanResult(
        val outcome: ScanOutcome,
        val scanned: Int,
        val code: String?,
        val detail: String?
    )

    companion object {
        private const val TAG = "KeyGuardOtp"
        private const val MAX_DIAG_TEXT = 160
        private const val MAX_TEXT_CHARS = 1000
        private const val MAX_BACKLOG = 12

        const val KEY_DIAG_CONNECTED = "otp_diag_connected"
        const val KEY_DIAG_AT = "otp_diag_at"
        const val KEY_DIAG_APP = "otp_diag_app"
        const val KEY_DIAG_TEXT = "otp_diag_text"
        const val KEY_DIAG_CODE = "otp_diag_code"
        const val KEY_DIAG_SEEN = "otp_diag_seen"
        const val KEY_DIAG_REDACTED = "otp_diag_redacted"
        const val KEY_DIAG_SCAN_AT = "otp_diag_scan_at"
        const val KEY_DIAG_SCAN_COUNT = "otp_diag_scan_count"
        const val KEY_DIAG_SCAN_CODE = "otp_diag_scan_code"
        const val KEY_DIAG_SCAN_OUTCOME = "otp_diag_scan_outcome"
        const val KEY_DIAG_SCAN_DETAIL = "otp_diag_scan_detail"

        /** Whether the listener is bound right now, as of the last callback. */
        @Volatile
        var connected: Boolean = false
            private set

        /**
         * The listener the system has bound, if any. The keyboard's process and
         * the listener's are the same one, so the keyboard can ask it to look at
         * the shade instead of waiting for the next notification to arrive.
         */
        @Volatile
        private var instance: KeyGuardNotificationListener? = null

        /** True when the system reports notification access for this app. */
        fun hasNotificationAccess(context: Context): Boolean {
            val enabled = android.provider.Settings.Secure.getString(
                context.contentResolver,
                "enabled_notification_listeners"
            ) ?: return false
            return enabled.contains(context.packageName)
        }

        /**
         * The feature has one switch, and it is the system's grant.
         *
         * There used to be a second switch in Settings on top of it, off by
         * default. Granting notification access without also flipping that
         * switch left the listener returning at its first line for every
         * notification, so nothing was read and no chip could appear, with the
         * system screen showing access granted the whole time.
         */
        fun isEnabled(context: Context): Boolean = hasNotificationAccess(context)

        /**
         * Look at the notifications already in the shade now, through the live
         * listener. Returns what it found; when the listener is not bound, asks
         * the system to bind it again, and the connect that follows scans.
         */
        fun scanActiveNow(context: Context): ScanResult {
            if (!hasNotificationAccess(context)) {
                return ScanResult(ScanOutcome.NO_ACCESS, 0, null, null)
            }
            val live = instance
            if (live == null) {
                // Ask the system for the binding. The next scan, after it
                // connects, is the one that can read anything.
                requestRebind(context)
                recordOutcome(context, ScanOutcome.NOT_BOUND, 0, null, null)
                return ScanResult(ScanOutcome.NOT_BOUND, 0, null, null)
            }
            return try {
                live.scanBacklog()
            } catch (e: Exception) {
                Log.w(TAG, "could not scan notifications", e)
                recordOutcome(context, ScanOutcome.ERROR, 0, null, e.javaClass.simpleName)
                ScanResult(ScanOutcome.ERROR, 0, null, e.javaClass.simpleName)
            }
        }

        /** Save the outcome when the scan never reached the service itself. */
        private fun recordOutcome(
            context: Context,
            outcome: ScanOutcome,
            scanned: Int,
            code: String?,
            detail: String?
        ) {
            try {
                context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putLong(KEY_DIAG_SCAN_AT, System.currentTimeMillis())
                    .putInt(KEY_DIAG_SCAN_COUNT, scanned)
                    .putString(KEY_DIAG_SCAN_CODE, code ?: "")
                    .putString(KEY_DIAG_SCAN_OUTCOME, outcome.name)
                    .putString(KEY_DIAG_SCAN_DETAIL, detail ?: "")
                    .apply()
            } catch (e: Exception) {
                Log.w(TAG, "could not record the scan outcome", e)
            }
        }

        /**
         * Whether the system holds this exact component in its notification
         * access list, and whether the component is enabled at all. A listener
         * that is disabled, or that the list names differently from the class
         * we ask to rebind, leaves access looking granted while nothing binds.
         */
        fun componentState(context: Context): String {
            val component = ComponentName(context, KeyGuardNotificationListener::class.java)
            val flat = component.flattenToString()
            val listed = try {
                val enabled = android.provider.Settings.Secure.getString(
                    context.contentResolver,
                    "enabled_notification_listeners"
                ) ?: ""
                enabled.split(':').any { it.equals(flat, true) }
            } catch (e: Exception) {
                false
            }
            val enabled = try {
                context.packageManager.getComponentEnabledSetting(component) !=
                    android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED
            } catch (e: Exception) {
                true
            }
            return when {
                !enabled -> "disabled"
                listed -> "listed"
                else -> "not listed"
            }
        }

        /**
         * Ask the system to bind the listener again.
         *
         * A listener commonly stops delivering after the app is reinstalled or
         * replaced, and only comes back on a reboot or after toggling access.
         * The platform documents this call as the one safe thing to do while
         * disconnected.
         */
        fun requestRebind(context: Context) {
            try {
                NotificationListenerService.requestRebind(
                    ComponentName(context, KeyGuardNotificationListener::class.java)
                )
            } catch (e: Exception) {
                Log.w(TAG, "could not rebind the notification listener", e)
            }
        }
    }
}
