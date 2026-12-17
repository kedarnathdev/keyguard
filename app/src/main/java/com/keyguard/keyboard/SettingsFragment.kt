package com.keyguard.keyboard

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat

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
    }

    override fun onResume() {
        super.onResume()
        updateOtpAccessSummary()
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
