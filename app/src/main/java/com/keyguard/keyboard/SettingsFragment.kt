package com.keyguard.keyboard

import android.content.Context
import android.os.Bundle
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat
import androidx.preference.SwitchPreferenceCompat
import com.keyguard.keyboard.keyboard.CodeDiagnostics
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

        // One-time codes come from text messages, and the only thing standing
        // between the app and them is the SMS grant. This row asks for it and
        // reports whether it was given.
        findPreference<Preference>("otp_sms_access")?.setOnPreferenceClickListener {
            if (hasSmsAccess()) {
                showSmsAlreadyAllowed()
            } else {
                showSmsDisclosure()
            }
            true
        }

        // Diagnostics: what the feature can actually see right now, so a
        // missing chip can be diagnosed instead of guessed at.
        findPreference<Preference>("diag_last")?.setOnPreferenceClickListener {
            showLastMessage()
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
            refreshDiagnostics()
        }
    }

    private fun refreshDiagnostics() {
        updateOtpSmsSummary()
        val seen = prefs().getInt(CodeDiagnostics.KEY_SEEN, 0)
        val sender = prefs().getString(CodeDiagnostics.KEY_SENDER, null)
        val at = prefs().getLong(CodeDiagnostics.KEY_AT, 0L)
        val code = prefs().getString(CodeDiagnostics.KEY_CODE, null)
        val last = findPreference<Preference>("diag_last")
        last?.summary = when {
            sender == null || at == 0L -> getString(R.string.settings_diag_last_none, seen)
            code.isNullOrEmpty() -> getString(R.string.settings_diag_last_no_code, sender)
            else -> getString(R.string.settings_diag_last_code, sender, code)
        }
    }

    private fun showLastMessage() {
        val sender = prefs().getString(CodeDiagnostics.KEY_SENDER, null)
        val text = prefs().getString(CodeDiagnostics.KEY_TEXT, null)
        val code = prefs().getString(CodeDiagnostics.KEY_CODE, null)
        if (sender == null || text == null) {
            AlertDialog.Builder(requireContext())
                .setTitle(R.string.settings_diag_last)
                .setMessage(
                    getString(
                        R.string.settings_diag_last_none,
                        prefs().getInt(CodeDiagnostics.KEY_SEEN, 0)
                    )
                )
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }
        val decision = if (code.isNullOrEmpty()) {
            getString(R.string.settings_diag_last_no_code, sender)
        } else {
            getString(R.string.settings_diag_last_code, sender, code)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.settings_diag_last)
            .setMessage(decision + "\n\n" + text)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun clearDiagnostics() {
        CodeDiagnostics.clear(requireContext())
        refreshDiagnostics()
        android.widget.Toast.makeText(
            requireContext(),
            R.string.settings_diag_cleared,
            android.widget.Toast.LENGTH_SHORT
        ).show()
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
