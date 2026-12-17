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

class SettingsFragment : PreferenceFragmentCompat() {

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

        // One-time codes come from notifications, which needs the user's
        // notification-access grant. Turning the switch on explains what that
        // grant means before anything is opened.
        findPreference<SwitchPreferenceCompat>("otp_detection")
            ?.setOnPreferenceChangeListener { _, newValue ->
                if (newValue == true && !hasNotificationAccess()) {
                    showOtpDisclosure()
                }
                true
            }

        findPreference<Preference>("otp_access")?.setOnPreferenceClickListener {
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
        val context = requireContext()
        val granted = KeyGuardNotificationListener.hasNotificationAccess(context)
        findPreference<Preference>("diag_access")?.summary = if (granted) {
            getString(R.string.settings_diag_access_granted)
        } else {
            getString(R.string.settings_diag_access_missing)
        }

        val enabled = prefs().getBoolean(KeyGuardNotificationListener.PREF_OTP_DETECTION, false)
        findPreference<Preference>("diag_listener")?.summary = when {
            !enabled -> getString(R.string.settings_diag_switch_off)
            !granted -> getString(R.string.settings_diag_access_missing)
            KeyGuardNotificationListener.connected -> getString(R.string.settings_diag_listener_connected)
            else -> getString(R.string.settings_diag_listener_disconnected)
        }

        val app = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_APP, null)
        val at = prefs().getLong(KeyGuardNotificationListener.KEY_DIAG_AT, 0L)
        val code = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_CODE, null)
        val last = findPreference<Preference>("diag_last")
        last?.summary = when {
            app == null || at == 0L -> getString(R.string.settings_diag_last_none)
            code.isNullOrEmpty() -> getString(R.string.settings_diag_last_no_code, app)
            else -> getString(R.string.settings_diag_last_code, app, code)
        }
    }

    private fun showLastNotification() {
        val app = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_APP, null)
        val text = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_TEXT, null)
        val code = prefs().getString(KeyGuardNotificationListener.KEY_DIAG_CODE, null)
        if (app == null || text == null) {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.settings_diag_last)
                .setMessage(R.string.settings_diag_last_none)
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
        updateOtpAccessSummary()
        refreshDiagnostics()
    }

    private fun updateOtpAccessSummary() {
        findPreference<Preference>("otp_access")?.summary = if (hasNotificationAccess()) {
            getString(R.string.settings_otp_access_granted)
        } else {
            getString(R.string.settings_otp_access_needed)
        }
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
