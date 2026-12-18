package com.keyguard.keyboard

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.keyguard.keyboard.keyboard.KeyGuardNotificationListener
import com.keyguard.keyboard.keyboard.SmsReceiver

class SettingsFragment : PreferenceFragmentCompat() {

    private companion object {
        const val REQUEST_SMS_PERMISSION = 4001
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        // Read and write the same preference file the keyboard reads. Without
        // this the framework picks its own default file and every keyboard
        // setting on this screen is stored where nothing looks for it.
        preferenceManager.sharedPreferencesName = KeyGuardApplication.PREFS_NAME
        preferenceManager.sharedPreferencesMode = Context.MODE_PRIVATE

        setPreferencesFromResource(R.xml.preferences, rootKey)

        findPreference<ListPreference>(KeyGuardApplication.KEY_THEME_MODE)
            ?.setOnPreferenceChangeListener { _, newValue ->
                // Only apply the night mode. The ListPreference itself stores the
                // String value under "theme_mode"; writing an Int to the same key
                // is what crashed the app on the next launch.
                AppCompatDelegate.setDefaultNightMode(
                    when (newValue) {
                        KeyGuardApplication.THEME_LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                        KeyGuardApplication.THEME_DARK -> AppCompatDelegate.MODE_NIGHT_YES
                        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    }
                )
                true
            }

        findPreference<Preference>("privacy_info")?.setOnPreferenceClickListener {
            showPrivacyInfo()
            true
        }

        // One-time codes come from notifications, and the only switch is the
        // system's notification-access grant. This row reports that grant and
        // opens the screen that changes it. There used to be a second switch of
        // ours as well, off by default: granting access without also flipping
        // that switch left the listener returning at its first line for every
        // notification while the system screen showed access allowed.
        findPreference<Preference>("otp_sms_access")?.setOnPreferenceClickListener {
            if (hasSmsAccess()) {
                showSmsAlreadyAllowed()
            } else {
                showSmsDisclosure()
            }
            true
        }

        findPreference<Preference>("otp_detection")?.setOnPreferenceClickListener {
            showOtpDisclosure()
            true
        }

        // Diagnostics: what the feature can actually see right now, so a
        // missing chip can be diagnosed instead of guessed at.
        findPreference<Preference>("diag_access")?.setOnPreferenceClickListener {
            openNotificationAccessSettings()
            true
        }
        findPreference<Preference>("diag_last")?.setOnPreferenceClickListener {
            showLastNotification()
            true
        }
        findPreference<Preference>("diag_scan")?.setOnPreferenceClickListener {
            scanNow()
            true
        }
        findPreference<Preference>("diag_clear")?.setOnPreferenceClickListener {
            clearDiagnostics()
            true
        }
    }

    private fun prefs(): android.content.SharedPreferences =
        preferenceManager.sharedPreferences
            ?: requireContext().getSharedPreferences(
                KeyGuardApplication.PREFS_NAME,
                Context.MODE_PRIVATE
            )

    private fun openNotificationAccessSettings() {
        try {
            startActivity(
                android.content.Intent(
                    android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                )
            )
        } catch (e: Exception) {
            // Some builds do not expose the screen.
        }
    }

    private fun refreshDiagnostics() {
        updateOtpSummary()
        val context = requireContext()
        val granted = KeyGuardNotificationListener.hasNotificationAccess(context)
        findPreference<Preference>("diag_access")?.summary = if (granted) {
            getString(R.string.settings_diag_access_granted)
        } else {
            getString(R.string.settings_diag_access_missing)
        }

        val enabled = KeyGuardNotificationListener.isEnabled(requireContext())
        findPreference<Preference>("diag_listener")?.summary = when {
            // This row is a readout, not a button: saying "tap" here would send
            // him to a row that does nothing.
            !granted || !enabled -> getString(R.string.settings_diag_listener_no_access)
            KeyGuardNotificationListener.connected -> getString(R.string.settings_diag_listener_connected)
            else -> getString(R.string.settings_diag_listener_disconnected)
        }

        val seen = prefs().getInt(KeyGuardNotificationListener.KEY_DIAG_SEEN, 0)
        val app = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_APP, null)
        val at = prefs().getLong(KeyGuardNotificationListener.KEY_DIAG_AT, 0L)
        val code = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_CODE, null)
        val redacted = prefs().getBoolean(KeyGuardNotificationListener.KEY_DIAG_REDACTED, false)
        val last = findPreference<Preference>("diag_last")
        last?.summary = when {
            app == null || at == 0L -> getString(R.string.settings_diag_last_none, seen)
            redacted -> getString(R.string.settings_diag_last_redacted, app)
            code.isNullOrEmpty() -> getString(R.string.settings_diag_last_no_code, app)
            else -> getString(R.string.settings_diag_last_code, app, code)
        }

        val scanAt = prefs().getLong(KeyGuardNotificationListener.KEY_DIAG_SCAN_AT, 0L)
        val scanCount = prefs().getInt(KeyGuardNotificationListener.KEY_DIAG_SCAN_COUNT, 0)
        val scanCode = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_SCAN_CODE, null)
        val scanOutcome = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_SCAN_OUTCOME, null)
        val scanDetail = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_SCAN_DETAIL, null)
        val lastScan = when (scanOutcome) {
            null -> null
            else -> KeyGuardNotificationListener.ScanResult(
                KeyGuardNotificationListener.ScanOutcome.valueOf(scanOutcome),
                scanCount,
                scanCode?.takeIf { it.isNotEmpty() },
                scanDetail?.takeIf { it.isNotEmpty() }
            )
        }
        findPreference<Preference>("diag_scan")?.summary = when {
            scanAt == 0L || lastScan == null -> getString(R.string.settings_diag_scan_summary)
            else -> scanMessage(lastScan)
        }

        val component = KeyGuardNotificationListener.componentState(requireContext())
        findPreference<Preference>("diag_component")?.summary = when (component) {
            "disabled" -> getString(R.string.settings_diag_component_disabled)
            "listed" -> getString(R.string.settings_diag_component_listed)
            else -> getString(R.string.settings_diag_component_not_listed)
        }
    }

    private fun showLastNotification() {
        val app = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_APP, null)
        val text = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_TEXT, null)
        val code = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_CODE, null)
        if (app == null || text == null) {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.settings_diag_last)
                .setMessage(
                    getString(
                        R.string.settings_diag_last_none,
                        prefs().getInt(KeyGuardNotificationListener.KEY_DIAG_SEEN, 0)
                    )
                )
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val decision = if (code.isNullOrEmpty()) {
            getString(R.string.settings_diag_last_no_code, app)
        } else {
            getString(R.string.settings_diag_last_code, app, code)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.settings_diag_last)
            .setMessage(decision + "\n\n" + text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun clearDiagnostics() {
        prefs().edit()
            .remove(KeyGuardNotificationListener.KEY_DIAG_APP)
            .remove(KeyGuardNotificationListener.KEY_DIAG_AT)
            .remove(KeyGuardNotificationListener.KEY_DIAG_TEXT)
            .remove(KeyGuardNotificationListener.KEY_DIAG_CODE)
            .apply()
        refreshDiagnostics()
        android.widget.Toast.makeText(
            requireContext(),
            R.string.settings_diag_cleared,
            android.widget.Toast.LENGTH_SHORT
        ).show()
    }

    override fun onResume() {
        super.onResume()
        // Back from the system's access screen: the listener is usually not
        // bound yet, so ask the system for it and show the real state.
        if (hasNotificationAccess()) {
            KeyGuardNotificationListener.requestRebind(requireContext())
        }
        updateOtpSmsSummary()
        updateOtpSummary()
        refreshDiagnostics()
    }

    /**
     * The state of the code reader, in plain words, on the row itself.
     *
     * This is the only place it lives. The keyboard stays clean: it shows the
     * code when there is one and nothing at all when there is not.
     */
    private fun hasSmsAccess(): Boolean = SmsReceiver.hasSmsAccess(requireContext())

    private fun updateOtpSmsSummary() {
        findPreference<Preference>("otp_sms_access")?.summary = if (hasSmsAccess()) {
            getString(R.string.settings_otp_sms_allowed)
        } else {
            getString(R.string.settings_otp_sms_needed)
        }
    }

    private fun showSmsAlreadyAllowed() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.settings_otp_sms)
            .setMessage(R.string.settings_otp_sms_allowed)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    /**
     * Ask for RECEIVE_SMS, which is the whole permission this needs. Nothing
     * else is requested and nothing else is read.
     */
    private fun showSmsDisclosure() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.otp_sms_disclosure_title)
            .setMessage(R.string.otp_sms_disclosure_body)
            .setPositiveButton(R.string.settings_otp_sms) { _, _ ->
                requestPermissions(
                    arrayOf(android.Manifest.permission.RECEIVE_SMS),
                    REQUEST_SMS_PERMISSION
                )
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_SMS_PERMISSION) {
            updateOtpSmsSummary()
            updateOtpSummary()
        }
    }

    private fun updateOtpSummary() {
        val row = findPreference<Preference>("otp_detection") ?: return
        row.summary = when {
            hasSmsAccess() -> getString(R.string.settings_otp_state_sms)
            !hasNotificationAccess() -> getString(R.string.settings_otp_off)
            !KeyGuardNotificationListener.connected ->
                getString(R.string.settings_otp_state_connecting)
            else -> {
                val app = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_APP, null)
                val code = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_CODE, null)
                val redacted = prefs().getBoolean(KeyGuardNotificationListener.KEY_DIAG_REDACTED, false)
                val seen = prefs().getInt(KeyGuardNotificationListener.KEY_DIAG_SEEN, 0)
                when {
                    redacted -> getString(R.string.settings_otp_state_redacted)
                    app == null -> getString(R.string.settings_otp_state_nothing_read)
                    code.isNullOrEmpty() -> getString(R.string.settings_otp_state_no_code, seen)
                    else -> getString(R.string.settings_otp_state_working)
                }
            }
        }
    }

    /**
     * Look at the notifications already in the shade, right now, and say what
     * came out of it. This is the check that settles whether a missing chip is
     * the listener or the matcher.
     */
    /**
     * Say exactly why a scan came out the way it did.
     *
     * "No notifications found" covered three different faults: access not
     * granted, the listener never bound, and a genuinely empty shade. Telling
     * them apart is the difference between a fix and another guess.
     */
    private fun scanMessage(result: KeyGuardNotificationListener.ScanResult): String = when (result.outcome) {
        KeyGuardNotificationListener.ScanOutcome.NO_ACCESS ->
            getString(R.string.settings_diag_scan_no_access)
        KeyGuardNotificationListener.ScanOutcome.NOT_BOUND ->
            getString(R.string.settings_diag_scan_not_bound)
        KeyGuardNotificationListener.ScanOutcome.EMPTY ->
            getString(R.string.settings_diag_scan_empty)
        KeyGuardNotificationListener.ScanOutcome.NO_CODE ->
            getString(R.string.settings_diag_scan_no_code, result.scanned)
        KeyGuardNotificationListener.ScanOutcome.FOUND ->
            getString(R.string.settings_diag_scan_found, result.scanned, result.code ?: "")
        KeyGuardNotificationListener.ScanOutcome.ERROR ->
            getString(R.string.settings_diag_scan_error, result.detail ?: "")
    }

    private fun scanNow() {
        if (!hasNotificationAccess()) {
            showOtpDisclosure()
            return
        }
        findPreference<Preference>("diag_scan")?.summary = getString(R.string.settings_diag_scanning)
        val context = requireContext().applicationContext
        Thread {
            val result = KeyGuardNotificationListener.scanActiveNow(context)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                if (!isAdded) return@post
                refreshDiagnostics()
                val message = scanMessage(result)
                AlertDialog.Builder(requireContext())
                    .setTitle(R.string.settings_diag_scan)
                    .setMessage(message)
                    .setPositiveButton(android.R.string.ok, null)
                    .show()
            }
        }.start()
    }

    private fun hasNotificationAccess(): Boolean {
        val enabled = android.provider.Settings.Secure.getString(
            requireContext().contentResolver,
            "enabled_notification_listeners"
        )
        return enabled?.contains(requireContext().packageName) == true
    }

    private fun showOtpDisclosure() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.otp_disclosure_title)
            .setMessage(getString(R.string.otp_disclosure_body))
            .setPositiveButton(R.string.settings_otp_access) { _, _ ->
                try {
                    startActivity(
                        android.content.Intent(
                            android.provider.Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS
                        )
                    )
                } catch (e: Exception) {
                    // Some builds do not expose the screen; the switch stays off.
                }
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun showPrivacyInfo() {
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.privacy_title)
            .setMessage(
                listOf(
                    getString(R.string.privacy_message),
                    "",
                    getString(R.string.privacy_no_internet),
                    getString(R.string.privacy_no_telemetry),
                    getString(R.string.privacy_no_cloud),
                    getString(R.string.privacy_local_only),
                    getString(R.string.privacy_open_source),
                    "",
                    getString(R.string.privacy_password_note)
                ).joinToString("\n")
            )
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }
}
