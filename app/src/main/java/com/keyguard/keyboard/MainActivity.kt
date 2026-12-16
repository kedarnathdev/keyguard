package com.keyguard.keyboard

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

/**
 * Main activity for KeyGuard keyboard.
 *
 * Shows setup state and the settings screen. It never opens system settings on
 * its own: the old version called startActivity(ACTION_INPUT_METHOD_SETTINGS)
 * from onCreate and onResume, so pressing Back out of system settings bounced
 * straight back into it and the settings screen was unreachable.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var statusTitle: TextView
    private lateinit var statusMessage: TextView
    private lateinit var enableButton: Button
    private lateinit var selectButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusTitle = findViewById(R.id.status_title)
        statusMessage = findViewById(R.id.status_message)
        enableButton = findViewById(R.id.button_enable)
        selectButton = findViewById(R.id.button_select)

        enableButton.setOnClickListener { openInputMethodSettings() }
        selectButton.setOnClickListener { showInputMethodPicker() }

        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .replace(R.id.container, SettingsFragment())
                .commitNow()
        }

        refreshStatus()
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun inputMethodManager(): InputMethodManager? =
        getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager

    private fun isKeyboardEnabled(): Boolean =
        inputMethodManager()?.enabledInputMethodList?.any { it.packageName == packageName } == true

    private fun isKeyboardSelected(): Boolean = try {
        val current = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        current != null && current.startsWith("$packageName/")
    } catch (e: Exception) {
        false
    }

    private fun refreshStatus() {
        val enabled = isKeyboardEnabled()
        val selected = enabled && isKeyboardSelected()

        statusTitle.setText(if (selected) R.string.setup_all_set else R.string.setup_title)
        statusMessage.setText(
            when {
                !enabled -> R.string.setup_status_disabled
                !selected -> R.string.setup_status_not_selected
                else -> R.string.setup_status_ready
            }
        )

        enableButton.visibility = if (enabled) View.GONE else View.VISIBLE
        selectButton.visibility = if (selected || !enabled) View.GONE else View.VISIBLE
    }

    private fun openInputMethodSettings() {
        try {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        } catch (e: Exception) {
            statusMessage.setText(R.string.setup_settings_unavailable)
        }
    }

    private fun showInputMethodPicker() {
        inputMethodManager()?.showInputMethodPicker()
    }
}
