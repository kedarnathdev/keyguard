package com.keyguard.keyboard.keyboard

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.text.TextUtils
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

/**
 * Main Input Method Service for KeyGuard keyboard.
 * Handles keyboard lifecycle, input processing, and text manipulation.
 */
class KeyGuardInputMethodService : InputMethodService() {
    
    private lateinit var keyboardView: KeyGuardKeyboardView
    private lateinit var keyboard: KeyGuardKeyboard
    private lateinit var suggestionEngine: SuggestionEngine
    private lateinit var autocorrectEngine: AutocorrectEngine
    
    private var currentWord = StringBuilder()
    private var lastTextBeforeCursor = ""
    
    override fun onCreate() {
        super.onCreate()
        try {
            keyboard = KeyGuardKeyboard(this)
            suggestionEngine = SuggestionEngine(this)
            autocorrectEngine = AutocorrectEngine(this)
        } catch (e: Exception) {
            // Log but don't crash - create minimal working state
            e.printStackTrace()
        }
    }
    
    override fun onDestroy() {
        super.onDestroy()
        suggestionEngine.destroy()
    }
    
    override fun onCreateInputView(): View {
        return try {
            keyboardView = KeyGuardKeyboardView(this)
            keyboardView.setKeyboard(keyboard)
            keyboardView.setSuggestionEngine(suggestionEngine)
            keyboardView
        } catch (e: Exception) {
            e.printStackTrace()
            // Return a simple view to avoid crash
            View(this)
        }
    }
    
    override fun onCreateCandidatesView(): View? {
        // We handle suggestions in our custom keyboard view
        return null
    }
    
    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        
        // Reset state
        currentWord.clear()
        
        // Safety check
        if (!::keyboard.isInitialized || !::keyboardView.isInitialized) {
            return
        }
        
        // Detect input type and adjust keyboard accordingly
        attribute?.let { info ->
            val inputType = info.inputType and InputType.TYPE_MASK_CLASS
            
            when (inputType) {
                InputType.TYPE_CLASS_NUMBER -> {
                    keyboard.setMode(KeyGuardKeyboard.MODE_NUMERIC)
                }
                InputType.TYPE_CLASS_PHONE -> {
                    keyboard.setMode(KeyGuardKeyboard.MODE_PHONE)
                }
                InputType.TYPE_CLASS_TEXT -> {
                    keyboard.setMode(KeyGuardKeyboard.MODE_TEXT)
                    
                    // Check for password fields - disable suggestions for security
                    val isPassword = (info.inputType and InputType.TYPE_TEXT_VARIATION_PASSWORD != 0) ||
                                    (info.inputType and InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD != 0)
                    keyboard.setPasswordMode(isPassword)
                }
                else -> {
                    keyboard.setMode(KeyGuardKeyboard.MODE_TEXT)
                }
            }
        }
        
        keyboardView.updateKeyboard()
    }
    
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        return super.onKeyDown(keyCode, event)
    }
    
    override fun onKeyUp(keyCode: Int, event: KeyEvent?): Boolean {
        return super.onKeyUp(keyCode, event)
    }
    
    /**
     * Handle key press from keyboard view.
     */
    fun onKey(code: Int) {
        val ic = currentInputConnection ?: return
        
        if (!::keyboard.isInitialized) return
        
        when (code) {
            KeyGuardKeyboard.KEYCODE_DELETE -> {
                handleBackspace()
            }
            KeyGuardKeyboard.KEYCODE_SHIFT -> {
                keyboard.toggleShift()
                if (::keyboardView.isInitialized) {
                    keyboardView.updateKeyboard()
                }
            }
            KeyGuardKeyboard.KEYCODE_ENTER -> {
                handleEnter()
            }
            KeyGuardKeyboard.KEYCODE_MODE_CHANGE -> {
                keyboard.toggleMode()
                if (::keyboardView.isInitialized) {
                    keyboardView.updateKeyboard()
                }
            }
            KeyGuardKeyboard.KEYCODE_SPACE -> {
                handleSpace()
            }
            else -> {
                if (code in 32..122) {
                    val text = if (keyboard.isShifted()) {
                        code.toChar().uppercaseChar().toString()
                    } else {
                        code.toChar().lowercaseChar().toString()
                    }
                    
                    ic.commitText(text, 1)
                    currentWord.append(text.lowercase())
                    
                    // Reset shift after typing
                    keyboard.resetShift()
                    
                    // Update suggestions
                    updateSuggestions()
                    
                    playKeyClick(code)
                }
            }
        }
    }
    
    /**
     * Handle suggestion selection.
     */
    fun onSuggestionSelected(suggestion: String) {
        val ic = currentInputConnection ?: return
        
        // Delete the current word
        if (currentWord.isNotEmpty()) {
            ic.deleteSurroundingText(currentWord.length, 0)
        }
        
        // Insert the suggestion
        ic.commitText(suggestion, 1)
        
        // Clear current word tracking
        currentWord.clear()
        
        // Update UI
        if (::keyboardView.isInitialized) {
            keyboardView.clearSuggestions()
        }
    }
    
    fun onText(text: CharSequence) {
        currentInputConnection?.commitText(text, 1)
    }
    
    /**
     * Play haptic feedback on key press.
     */
    private fun playKeyClick(code: Int) {
        if (::keyboardView.isInitialized) {
            keyboardView.performHapticFeedback(
                android.view.HapticFeedbackConstants.KEYBOARD_TAP,
                android.view.HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING
            )
        }
    }
    
    /**
     * Handle backspace key.
     */
    fun handleBackspace() {
        val ic = currentInputConnection ?: return
        
        // Delete character
        ic.deleteSurroundingText(1, 0)
        
        // Update current word tracking
        if (currentWord.isNotEmpty()) {
            currentWord.deleteCharAt(currentWord.length - 1)
            updateSuggestions()
        } else {
            if (::keyboardView.isInitialized) {
                keyboardView.clearSuggestions()
            }
        }
        
        playKeyClick(KeyGuardKeyboard.KEYCODE_DELETE)
    }
    
    /**
     * Handle space key with autocorrect.
     */
    fun handleSpace() {
        val ic = currentInputConnection ?: return
        
        // Try autocorrect on current word
        if (currentWord.isNotEmpty() && ::suggestionEngine.isInitialized && ::autocorrectEngine.isInitialized) {
            val correction = autocorrectEngine.getCorrection(currentWord.toString())
            if (correction != null) {
                // Replace word with correction
                ic.deleteSurroundingText(currentWord.length, 0)
                ic.commitText(correction, 1)
                
                // Learn the corrected word
                suggestionEngine.learnWord(correction)
            } else {
                // Learn the current word
                suggestionEngine.learnWord(currentWord.toString())
            }
        }
        
        ic.commitText(" ", 1)
        currentWord.clear()
        if (::keyboardView.isInitialized) {
            keyboardView.clearSuggestions()
        }
        
        playKeyClick(KeyGuardKeyboard.KEYCODE_SPACE)
    }
    
    /**
     * Handle enter key based on editor action.
     */
    fun handleEnter() {
        val ic = currentInputConnection ?: return
        val action = currentInputEditorInfo?.imeOptions ?: 0
        
        // Learn current word before enter
        if (currentWord.isNotEmpty() && ::suggestionEngine.isInitialized) {
            suggestionEngine.learnWord(currentWord.toString())
            currentWord.clear()
        }
        
        when {
            action and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0 -> {
                ic.commitText("\n", 1)
            }
            action and EditorInfo.IME_ACTION_GO != 0 -> {
                ic.performEditorAction(EditorInfo.IME_ACTION_GO)
            }
            action and EditorInfo.IME_ACTION_SEARCH != 0 -> {
                ic.performEditorAction(EditorInfo.IME_ACTION_SEARCH)
            }
            action and EditorInfo.IME_ACTION_SEND != 0 -> {
                ic.performEditorAction(EditorInfo.IME_ACTION_SEND)
            }
            action and EditorInfo.IME_ACTION_DONE != 0 -> {
                ic.performEditorAction(EditorInfo.IME_ACTION_DONE)
            }
            else -> {
                ic.commitText("\n", 1)
            }
        }
        
        if (::keyboardView.isInitialized) {
            keyboardView.clearSuggestions()
        }
        playKeyClick(KeyGuardKeyboard.KEYCODE_ENTER)
    }
    
    /**
     * Update suggestions based on current word.
     */
    private fun updateSuggestions() {
        if (!::keyboardView.isInitialized || !::suggestionEngine.isInitialized) return
        
        if (currentWord.length >= 2) {
            val suggestions = suggestionEngine.getSuggestions(currentWord.toString())
            keyboardView.updateSuggestions(suggestions)
        } else {
            keyboardView.clearSuggestions()
        }
    }
    
    /**
     * Update keyboard state (called when configuration changes).
     */
    fun updateKeyboardState() {
        if (::keyboardView.isInitialized) {
            keyboardView.updateKeyboard()
        }
    }
}
