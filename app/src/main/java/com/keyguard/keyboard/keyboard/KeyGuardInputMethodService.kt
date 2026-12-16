package com.keyguard.keyboard.keyboard

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.LinearLayout
import android.widget.TextView
import com.keyguard.keyboard.MainActivity
import com.keyguard.keyboard.R
import java.util.Locale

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
        keyboard = KeyGuardKeyboard(this).also { it.setSpaceLabel(spaceBarLabel()) }
        try {
            suggestionEngine = SuggestionEngine(this).also { it.warmUp() }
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
        keyboardView?.dismissPreview()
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
        keyboardView?.refreshTheme()
        keyboardView?.updateKeyboard()
        keyboardView?.clearSuggestions()
    }

    override fun onFinishInput() {
        currentWord.clear()
        keyboardView?.clearSuggestions()
        keyboardView?.dismissPreview()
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
            // An open emoji panel is the person's choice, not a property of the
            // field, so a new editor keeps it; everything else starts on letters.
            else -> if (kb.getMode() != KeyGuardKeyboard.MODE_EMOJI) {
                kb.setMode(KeyGuardKeyboard.MODE_TEXT)
            }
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
            KeyGuardKeyboard.KEYCODE_EMOJI -> toggleEmojiMode(kb)
            KeyGuardKeyboard.KEYCODE_SETTINGS -> openSettings()
            KeyGuardKeyboard.KEYCODE_HIDE -> requestHideSelf(0)
            else -> commitCharacter(kb, code)
        }
    }

    /** The emoji key opens the emoji panel, and closes it again. */
    private fun toggleEmojiMode(kb: KeyGuardKeyboard) {
        if (kb.getMode() == KeyGuardKeyboard.MODE_EMOJI) {
            kb.setMode(KeyGuardKeyboard.MODE_TEXT)
        } else {
            kb.setMode(KeyGuardKeyboard.MODE_EMOJI)
        }
        keyboardView?.updateKeyboard()
        keyboardView?.clearSuggestions()
    }

    /**
     * Open KeyGuard's own settings from the toolbar.
     *
     * An input method has no task of its own, so the activity needs
     * FLAG_ACTIVITY_NEW_TASK; without it startActivity throws.
     */
    private fun openSettings() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: Exception) {
            Log.e(TAG, "Could not open KeyGuard settings", e)
        }
    }

    /**
     * The space bar carries the input language, the way the reference keyboard
     * labels it, instead of a generic "space".
     */
    private fun spaceBarLabel(): String {
        val language = try {
            Locale.getDefault().getDisplayLanguage(Locale.getDefault())
        } catch (e: Exception) {
            ""
        }
        if (language.isEmpty() || language == "und") return "space"
        return language.replaceFirstChar { it.uppercaseChar() }
    }

    private fun commitCharacter(kb: KeyGuardKeyboard, code: Int) {
        val ic = currentInputConnection ?: return

        // Letters are stored as uppercase codes, so the case is decided here.
        val text = InputPolicies.textToCommit(code, kb.isShifted()) ?: return
        val char = code.toChar()

        commitText(ic, text)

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

        replaceBefore(ic, currentWord.length, suggestion)
        currentWord.clear()
        keyboardView?.clearSuggestions()
    }

    fun onText(text: CharSequence) {
        currentInputConnection?.commitText(text, 1)
    }

    /**
     * Commit text, retrying once on a fresh connection.
     *
     * The input connection can be replaced under the keyboard mid-burst, and
     * commitText on the stale one returns false and drops the character.
     */
    private fun commitText(ic: InputConnection, text: CharSequence): Boolean {
        if (ic.commitText(text, 1)) return true
        val fresh = currentInputConnection
        return fresh != null && fresh !== ic && fresh.commitText(text, 1)
    }

    /**
     * Replace the word before the caret.
     *
     * The delete and the insert are wrapped in a batch edit so the editor
     * applies them as one change. Sent loose, a fast typist's next character
     * can land between the two and be eaten by the delete.
     */
    private fun replaceBefore(ic: InputConnection, length: Int, replacement: CharSequence) {
        ic.beginBatchEdit()
        try {
            if (length > 0) ic.deleteSurroundingText(length, 0)
            commitText(ic, replacement)
        } finally {
            ic.endBatchEdit()
        }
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
                replaceBefore(ic, word.length, correction)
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

        // In-memory lookup: no storage read, so the bar updates on every
        // keystroke without waiting and without flickering.
        view.updateSuggestions(engine.suggestionsFor(currentWord.toString()))
    }

    companion object {
        private const val TAG = "KeyGuardIME"
        private const val MIN_PREFIX_LENGTH = 2
        private val WORD_BREAK_CHARS = charArrayOf(',', '.', '!', '?', ';', ':')
    }
}
