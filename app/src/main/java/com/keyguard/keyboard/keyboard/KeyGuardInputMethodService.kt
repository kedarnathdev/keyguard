package com.keyguard.keyboard.keyboard

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import android.widget.TextView
import com.keyguard.keyboard.R

/**
 * Main Input Method Service for KeyGuard keyboard.
 * Handles keyboard lifecycle, input processing, and text manipulation.
 *
 * State is nullable rather than lateinit so a partially failed start degrades
 * instead of throwing from onStartInput/onDestroy.
 */
class KeyGuardInputMethodService : InputMethodService() {

    private var keyboard: KeyGuardKeyboard? = null
    private var keyboardView: KeyGuardKeyboardView? = null
    private var suggestionEngine: SuggestionEngine? = null
    private var autocorrectEngine: AutocorrectEngine? = null

    private val currentWord = StringBuilder()

    /** Set from the editor on every start; blocks learning, suggestions and autocorrect. */
    private var mustNotLearn = false
    private var mustNotSuggest = false
    private var mustNotAutocorrect = false

    override fun onCreate() {
        super.onCreate()
        keyboard = KeyGuardKeyboard(this)
        try {
            suggestionEngine = SuggestionEngine(this)
        } catch (e: Exception) {
            Log.e(TAG, "Suggestion engine unavailable; continuing without suggestions", e)
        }
        try {
            autocorrectEngine = AutocorrectEngine(this)
        } catch (e: Exception) {
            Log.e(TAG, "Autocorrect engine unavailable", e)
        }
    }

    override fun onDestroy() {
        suggestionEngine?.destroy()
        suggestionEngine = null
        super.onDestroy()
    }

    override fun onCreateInputView(): View {
        val kb = keyboard
        if (kb == null) {
            Log.e(TAG, "Keyboard model missing; returning fallback view")
            return fallbackView()
        }

        return try {
            val view = KeyGuardKeyboardView(this)
            view.setKeyboard(kb)
            suggestionEngine?.let { view.setSuggestionEngine(it) }
            keyboardView = view
            view
        } catch (e: Exception) {
            Log.e(TAG, "Failed to build keyboard view", e)
            fallbackView()
        }
    }

    /**
     * A visible message beats a blank input area: a blank view looks exactly
     * like "the keyboard installed but does nothing".
     */
    private fun fallbackView(): View {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 24)
        }
        layout.addView(
            TextView(this).apply {
                text = getString(R.string.keyboard_start_failed)
                textSize = 16f
            }
        )
        return layout
    }

    override fun onCreateCandidatesView(): View? = null

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        currentWord.clear()
        applyEditorState(attribute)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        currentWord.clear()
        applyEditorState(info)
        keyboardView?.updateKeyboard()
        keyboardView?.clearSuggestions()
    }

    override fun onFinishInput() {
        currentWord.clear()
        keyboardView?.clearSuggestions()
        super.onFinishInput()
    }

    /**
     * Read the editor's flags and put the keyboard into the right mode.
     * Runs for every editor, including the first one before the view exists.
     */
    private fun applyEditorState(info: EditorInfo?) {
        val kb = keyboard ?: return
        val inputType = info?.inputType ?: (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_NORMAL)
        val imeOptions = info?.imeOptions ?: EditorInfo.IME_ACTION_NONE

        mustNotLearn = InputPolicies.mustNotLearn(inputType, imeOptions)
        mustNotSuggest = InputPolicies.mustNotSuggest(inputType, imeOptions)
        mustNotAutocorrect = InputPolicies.mustNotAutocorrect(inputType, imeOptions)
        kb.setPasswordMode(InputPolicies.isPassword(inputType))

        when (inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> kb.setMode(KeyGuardKeyboard.MODE_NUMERIC)
            InputType.TYPE_CLASS_PHONE -> kb.setMode(KeyGuardKeyboard.MODE_PHONE)
            else -> kb.setMode(KeyGuardKeyboard.MODE_TEXT)
        }

        keyboardView?.updateKeyboard()
    }

    /**
     * Handle key press from keyboard view.
     */
    fun onKey(code: Int) {
        if (currentInputConnection == null) return
        val kb = keyboard ?: return

        when (code) {
            KeyGuardKeyboard.KEYCODE_DELETE -> handleBackspace()
            KeyGuardKeyboard.KEYCODE_SHIFT -> {
                kb.toggleShift()
                keyboardView?.updateKeyboard()
            }
            KeyGuardKeyboard.KEYCODE_ENTER -> handleEnter()
            KeyGuardKeyboard.KEYCODE_MODE_CHANGE -> {
                kb.toggleMode()
                keyboardView?.updateKeyboard()
            }
            KeyGuardKeyboard.KEYCODE_SPACE -> handleSpace()
            else -> commitCharacter(kb, code)
        }
    }

    private fun commitCharacter(kb: KeyGuardKeyboard, code: Int) {
        val ic = currentInputConnection ?: return
        if (code < 0 || code > 0xFFFF) return

        val char = code.toChar()
        if (char.isISOControl()) return

        // Only letters follow shift; symbols and digits must be committed as-is.
        val text = if (char.isLetter() && kb.isShifted()) {
            char.uppercaseChar().toString()
        } else {
            char.toString()
        }

        ic.commitText(text, 1)

        if (char.isLetter()) {
            currentWord.append(char.lowercaseChar())
            kb.resetShift()
            keyboardView?.updateKeyboard()
            updateSuggestions()
        } else if (char.isWhitespace() || char in WORD_BREAK_CHARS) {
            currentWord.clear()
            keyboardView?.clearSuggestions()
        }
    }

    /**
     * Handle suggestion selection.
     */
    fun onSuggestionSelected(suggestion: String) {
        val ic = currentInputConnection ?: return

        if (currentWord.isNotEmpty()) {
            ic.deleteSurroundingText(currentWord.length, 0)
        }
        ic.commitText(suggestion, 1)
        currentWord.clear()
        keyboardView?.clearSuggestions()
    }

    fun onText(text: CharSequence) {
        currentInputConnection?.commitText(text, 1)
    }

    /**
     * Handle backspace key.
     */
    fun handleBackspace() {
        val ic = currentInputConnection ?: return

        ic.deleteSurroundingText(1, 0)

        if (currentWord.isNotEmpty()) {
            currentWord.deleteCharAt(currentWord.length - 1)
            updateSuggestions()
        } else {
            keyboardView?.clearSuggestions()
        }
    }

    /**
     * Handle space key with autocorrect.
     */
    fun handleSpace() {
        val ic = currentInputConnection ?: return

        if (!mustNotLearn && !mustNotAutocorrect && currentWord.isNotEmpty()) {
            val word = currentWord.toString()
            val correction = autocorrectEngine?.getCorrection(word)
            if (correction != null) {
                ic.deleteSurroundingText(word.length, 0)
                ic.commitText(correction, 1)
                suggestionEngine?.learnWord(correction)
            } else {
                suggestionEngine?.learnWord(word)
            }
        }

        ic.commitText(" ", 1)
        currentWord.clear()
        keyboardView?.clearSuggestions()
    }

    /**
     * Handle enter key based on the editor's declared action.
     */
    fun handleEnter() {
        val ic = currentInputConnection ?: return

        if (!mustNotLearn && currentWord.isNotEmpty()) {
            suggestionEngine?.learnWord(currentWord.toString())
        }
        currentWord.clear()

        val info = currentInputEditorInfo
        val action = InputPolicies.resolveEnterAction(
            info?.imeOptions ?: EditorInfo.IME_ACTION_NONE,
            info?.inputType ?: InputType.TYPE_CLASS_TEXT
        )

        if (action == InputPolicies.ACTION_NEWLINE) {
            ic.commitText("\n", 1)
        } else {
            ic.performEditorAction(action)
        }

        keyboardView?.clearSuggestions()
    }

    /**
     * Update suggestions based on the word being typed.
     * The database lookup happens off the main thread; the dictionary matches
     * are shown immediately.
     */
    private fun updateSuggestions() {
        val view = keyboardView ?: return
        val engine = suggestionEngine

        if (mustNotSuggest || engine == null || currentWord.length < MIN_PREFIX_LENGTH) {
            view.clearSuggestions()
            return
        }

        val word = currentWord.toString()
        engine.requestSuggestions(word) { suggestions ->
            // Drop results that arrive after the user moved on.
            if (!mustNotSuggest && currentWord.toString() == word) {
                view.updateSuggestions(suggestions)
            }
        }
    }

    companion object {
        private const val TAG = "KeyGuardIME"
        private const val MIN_PREFIX_LENGTH = 2
        private val WORD_BREAK_CHARS = charArrayOf(',', '.', '!', '?', ';', ':')
    }
}
