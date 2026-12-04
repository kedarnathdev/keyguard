package com.keyguard.keyboard

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate

/**
 * Main activity for KeyGuard keyboard.
 * Handles onboarding flow and settings management.
 */
class MainActivity : AppCompatActivity() {
    
    companion object {
        private const val PREFS_NAME = "keyguard_prefs"
        private const val KEY_ONBOARDING_COMPLETE = "onboarding_complete"
        private const val KEY_IS_ENABLED = "is_enabled"
        private const val KEY_IS_SELECTED = "is_selected"
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        
        checkKeyboardStatus()
    }
    
    override fun onResume() {
        super.onResume()
        // Re-check status when returning from settings
        checkKeyboardStatus()
    }
    
    /**
     * Check if keyboard is enabled and selected, show appropriate screen.
     */
    private fun checkKeyboardStatus() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        
        val isEnabled = imm.enabledInputMethodList.any { 
            it.packageName == packageName 
        }
        
        val isSelected = isKeyboardSelected()
        
        when {
            !isEnabled -> {
                // Show enable keyboard screen
                showEnableKeyboardPrompt()
            }
            !isSelected -> {
                // Show select keyboard screen
                showSelectKeyboardPrompt()
            }
            else -> {
                // Show settings
                showSettings()
            }
        }
    }
    
    /**
     * Open system settings to enable the keyboard.
     */
    private fun showEnableKeyboardPrompt() {
        try {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        } catch (e: Exception) {
            // Handle case where settings activity doesn't exist
            e.printStackTrace()
        }
    }
    
    /**
     * Show system input method picker.
     */
    private fun showSelectKeyboardPrompt() {
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        } catch (e: Exception) {
            // Handle potential errors
            e.printStackTrace()
        }
    }
    
    /**
     * Check if KeyGuard is the currently selected keyboard.
     */
    private fun isKeyboardSelected(): Boolean {
        return try {
            val defaultInputMethod = Settings.Secure.getString(
                contentResolver,
                Settings.Secure.DEFAULT_INPUT_METHOD
            )
            defaultInputMethod?.contains(packageName) == true
        } catch (e: Exception) {
            false
        }
    }
    
    /**
     * Show the settings fragment.
     */
    private fun showSettings() {
        supportFragmentManager
            .beginTransaction()
            .replace(R.id.container, SettingsFragment())
            .commit()
    }
}
