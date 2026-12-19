package com.keyguard.keyboard.keyboard

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.util.Log
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.content.ClipData
import com.keyguard.keyboard.KeyGuardApplication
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
    private var clipboardPanel: ClipboardPanelView? = null
    private var clipboardHistory: ClipboardHistory? = null

    private val currentWord = StringBuilder()

    /** The finished word before the one being typed, for next-word prediction. */
    private var previousWord: String = ""

    /** Set right after an autocorrect, so the first backspace can put the typed word back. */
    private var pendingCorrection: Correction? = null

    /** A word the person restored by backspacing after a correction; never correct it twice. */
    private var restoredWord: String? = null

    /** The clip last offered in the strip, kept until it is dismissed or used. */
    private var pendingClipChip: String? = null

    /** The last code the strip offered, so it is never stored as a copied clip. */
    private var lastSeenOtp: String? = null

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /**
     * Bumped every time an editor starts. A row of one-character code boxes
     * hands over by starting the next box, so this is how the typer below knows
     * it is looking at a row of boxes rather than one field.
     */
    private var fieldStarts: Int = 0

    /** Cancels a code entry that is still running when another starts. */
    private var codeEntryToken: Int = 0

    /**
     * Commits one character. Digits go in as key events, which is what a
     * one-character box accepts; anything else goes in as text.
     *
     * Replaced by a recorder in tests, because key events do not travel through
     * the input connection in a unit test.
     */
    internal var typeCharacter: ((InputConnection, String) -> Unit)? = null

    /** Called from the SMS receiver's thread when a code arrives. */
    private val otpListener: () -> Unit = {
        mainHandler.post { refreshStripChips() }
    }

    /** Set from the editor on every start; blocks learning, suggestions and autocorrect. */
    private var mustNotLearn = false
    private var mustNotSuggest = false
    private var mustNotAutocorrect = false

    /**
     * True only for a real password field.
     *
     * This is deliberately narrower than [mustNotLearn]. That flag is also set
     * by a URI field, a search box and anything with NO_SUGGESTIONS or
     * NO_PERSONALIZED_LEARNING, which is most of Chrome. Using it to hide the
     * clipboard button meant the button vanished in Chrome's address bar and
     * anywhere else that asked not to be learned from, which has nothing to do
     * with reading your own clipboard.
     */
    private var isPasswordField = false

    override fun onCreate() {
        super.onCreate()
        keyboard = KeyGuardKeyboard(this).also { it.setSpaceLabel(spaceBarLabel()) }
        try {
            suggestionEngine = SuggestionEngine(this).also { it.warmUp() }
        } catch (e: Exception) {
            Log.e(TAG, "Suggestion engine unavailable; continuing without suggestions", e)
        }
        clipboardHistory = try {
            ClipboardHistory(getSharedPreferences(KeyGuardApplication.PREFS_NAME, Context.MODE_PRIVATE))
        } catch (e: Exception) {
            Log.e(TAG, "Clipboard history unavailable", e)
            null
        }
        try {
            autocorrectEngine = AutocorrectEngine(this)
        } catch (e: Exception) {
            Log.e(TAG, "Autocorrect engine unavailable", e)
        }
        OtpInbox.addListener(otpListener)
    }

    override fun onDestroy() {
        OtpInbox.removeListener(otpListener)
        stopClipboardWatch()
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
            view.onOtpChipTapped = { code -> onOtpChipTapped(code) }
            view.onOtpChipDismissed = {
                OtpInbox.clear()
                keyboardView?.setOtpChip(null)
                refreshStripChips()
            }
            view.onClipChipTapped = { text -> onClipChipTapped(text) }
            view.onClipChipDismissed = {
                pendingClipChip = null
                keyboardView?.setRecentClipChip(null)
                refreshStripChips()
            }
            keyboardView = view

            val panel = ClipboardPanelView(this, clipboardPanelListener).apply {
                visibility = View.GONE
                setTheme(view.getTheme())
            }
            clipboardPanel = panel

            // The panel sits over the keys at the keyboard's own height, so
            // opening it never changes how tall the keyboard is.
            val container = FrameLayout(this)
            container.addView(
                view,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            )
            container.addView(
                panel,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            container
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
        fieldStarts++
        currentWord.clear()
        previousWord = ""
        pendingCorrection = null
        restoredWord = null
        applyEditorState(attribute)
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        fieldStarts++
        currentWord.clear()
        previousWord = ""
        pendingCorrection = null
        restoredWord = null
        applyEditorState(info)
        keyboardView?.refreshTheme()
        keyboardView?.updateKeyboard()
        keyboardView?.clearSuggestions()
        hideClipboardPanel()
        startClipboardWatch()
        refreshStripChips()
    }

    override fun onFinishInput() {
        stopClipboardWatch()
        hideClipboardPanel()
        currentWord.clear()
        previousWord = ""
        pendingCorrection = null
        restoredWord = null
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
        isPasswordField = InputPolicies.isPassword(inputType)
        kb.setPasswordMode(isPasswordField)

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
        updateClipboardAvailability()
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
            KeyGuardKeyboard.KEYCODE_CLIPBOARD -> toggleClipboardPanel()
            else -> commitCharacter(kb, code)
        }
    }

    // ---- Clipboard ------------------------------------------------------

    private val clipboardManager: ClipboardManager?
        get() = try {
            getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        } catch (e: Exception) {
            null
        }

    /** Reads the clipboard whenever something new is copied while we are up. */
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        // A change while the keyboard is up is a fresh copy, so it may offer a
        // chip. Only that path may: opening the keyboard must not resurrect a
        // chip that was dismissed.
        captureClipboard(offerChip = true)
    }

    private var watchingClipboard = false

    private fun startClipboardWatch() {
        if (mustNotLearn) return
        val history = clipboardHistory ?: return
        if (!history.isEnabled()) return
        val manager = clipboardManager ?: return
        if (!watchingClipboard) {
            try {
                manager.addPrimaryClipChangedListener(clipListener)
                watchingClipboard = true
            } catch (e: Exception) {
                Log.e(TAG, "Could not watch the clipboard", e)
            }
        }
        // Read the clipboard as well, but without offering a chip: whatever was
        // copied before the keyboard came up has already had its one showing,
        // and a dismissed chip must not come back when the keyboard reopens.
        captureClipboard(offerChip = false)
    }

    private fun stopClipboardWatch() {
        if (!watchingClipboard) return
        try {
            clipboardManager?.removePrimaryClipChangedListener(clipListener)
        } catch (e: Exception) {
            // Nothing to undo if the service is already gone.
        }
        watchingClipboard = false
    }

    /**
     * Store the current clipboard text.
     *
     * Never in a password or no-personalized-learning field: a privacy
     * keyboard must not keep a copy of a credential. Text only - images and
     * content URIs are ignored rather than stored as opaque data.
     */
    private fun captureClipboard(offerChip: Boolean = false) {
        if (mustNotLearn) return
        val history = clipboardHistory ?: return
        if (!history.isEnabled()) return

        val clip = try {
            clipboardManager?.primaryClip
        } catch (e: Exception) {
            null
        } ?: return
        if (!clip.description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)) return

        val text = try {
            clip.getItemAt(0)?.coerceToText(this)?.toString()
        } catch (e: Exception) {
            null
        }
        if (text.isNullOrBlank()) return
        // A one-time code never goes into the history. The keyboard copies it
        // to the clipboard itself, and storing it would leave the code lying
        // around long after it stopped working.
        if (OtpInbox.isHeldCode(text) || (lastSeenOtp != null && text.trim() == lastSeenOtp)) {
            return
        }
        history.capture(text)
        // Offer what was just copied once, in the strip, until it is dismissed.
        // A dismissed chip stays dismissed: only a new copy sets one again.
        if (offerChip && !isPasswordField) {
            pendingClipChip = text
            refreshStripChips()
        }
    }

    /**
     * Decide what the strip shows above the keys: a one-time code, then the
     * text just copied, then predictions, then the toolbar icons.
     */
    private fun refreshStripChips() {
        val view = keyboardView ?: return

        // The code chip is shown even in a numeric or password field. An OTP
        // screen is usually exactly that: a six-digit field that Android or the
        // page marks as number-password, or that asks for no personalized
        // learning. Suppressing the chip there hid it on the one screen it is
        // for. Nothing is captured or learned from those fields; the code is
        // only offered back to the person who received it.
        val code = if (isOtpDetectionEnabled()) OtpInbox.peek() else null
        if (code != null) lastSeenOtp = code.value
        view.setOtpChip(code?.value, code?.source)

        // A copied clip is different: it can hold a password or a private
        // message, so it stays out of sensitive fields entirely.
        // The copied-text chip can hold a password, so it stays out of any field
        // that asks not to be learned from; the clipboard button itself only
        // hides in a real password field.
        view.setRecentClipChip(if (code == null && !mustNotSuggest) pendingClipChip else null)
        if (code == null && pendingClipChip == null) updateSuggestions()
    }

    /** Codes come from text messages now; there is one switch and it is the SMS grant. */
    private fun isOtpDetectionEnabled(): Boolean = SmsReceiver.hasSmsAccess(this)

    /** Tapping the code chip types it one character at a time, and the code is then gone. */
    private fun onOtpChipTapped(code: String) {
        typeCode(code)
        OtpInbox.clear()
        keyboardView?.setOtpChip(null)
        refreshStripChips()
    }

    /** Tapping the copied-text chip pastes it, the same as a clipboard entry. */
    private fun onClipChipTapped(text: String) {
        val ic = currentInputConnection ?: return
        commitText(ic, text)
        pendingClipChip = null
        keyboardView?.setRecentClipChip(null)
        refreshStripChips()
    }

    private fun updateClipboardAvailability() {
        // The clipboard is the person's own text, so the button belongs in every
        // field that is not a real password field. A URI bar, a search box or a
        // no-suggestions field all used to hide it.
        val enabled = !isPasswordField && clipboardHistory?.isEnabled() == true
        keyboardView?.setClipboardEnabled(enabled)
    }

    private fun toggleClipboardPanel() {
        if (clipboardPanel?.visibility == View.VISIBLE) {
            hideClipboardPanel()
        } else {
            showClipboardPanel()
        }
    }

    private fun showClipboardPanel() {
        if (isPasswordField) return
        val panel = clipboardPanel ?: return
        val view = keyboardView ?: return
        val history = clipboardHistory ?: return

        // A clip copied while the keyboard was down still belongs in the list.
        captureClipboard()

        panel.setTheme(view.getTheme())
        panel.bind(history.entries())
        val params = panel.layoutParams as? FrameLayout.LayoutParams
        if (params != null && view.measuredHeight > 0) {
            params.height = view.measuredHeight
            panel.layoutParams = params
        }
        panel.visibility = View.VISIBLE
        panel.requestLayout()
        if (shouldVibrate()) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }

    /**
     * One line for the clipboard panel saying why there is no code chip, so a
     * missing chip explains itself without anyone opening Settings. Null when a
     * code was found, so the panel stays quiet when the feature works.
     */
    private fun hideClipboardPanel() {        val panel = clipboardPanel ?: return
        if (panel.visibility == View.GONE) return
        panel.visibility = View.GONE
    }

    private fun refreshClipboardPanel() {
        val panel = clipboardPanel ?: return
        val history = clipboardHistory ?: return
        panel.bind(history.entries())
    }

    private fun shouldVibrate(): Boolean = InputPolicies.shouldVibrate(
        getSharedPreferences(KeyGuardApplication.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean("key_vibration", true),
        1
    )

    private val clipboardPanelListener = object : ClipboardPanelView.Listener {
        override fun onPaste(text: String) {
            val ic = currentInputConnection ?: return
            // Put it back on the system clipboard as well, so a paste anywhere
            // else in the session still works.
            try {
                clipboardManager?.setPrimaryClip(ClipData.newPlainText("KeyGuard", text))
            } catch (e: Exception) {
                // Some OEM builds refuse writes from an IME; the paste below
                // is what the person asked for either way.
            }
            // A copied one-time code goes in the same way a tapped chip does.
            // The code is on the clipboard too, and pasting it whole would hit
            // the same one-character box that made the chip fail.
            if (OtpExtractor.looksLikeCode(text)) {
                typeCode(text)
            } else {
                commitText(ic, text)
            }
            hideClipboardPanel()
        }

        override fun onDelete(id: Long) {
            clipboardHistory?.delete(id)
            refreshClipboardPanel()
        }

        override fun onTogglePin(id: Long) {
            clipboardHistory?.togglePinned(id)
            refreshClipboardPanel()
        }

        override fun onClearUnpinned() {
            clipboardHistory?.clearUnpinned()
            refreshClipboardPanel()
        }

        override fun onClose() {
            hideClipboardPanel()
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
            pendingCorrection = null
            currentWord.append(char.lowercaseChar())
            // Only a letter typed while shift is on changes the labels, and
            // resetShift() has already rebuilt them when it does. Rebuilding the
            // layout for every lowercase letter was work the next keystroke had
            // to wait behind.
            if (kb.resetShift()) keyboardView?.updateKeyboard()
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
        pendingCorrection = null
        restoredWord = null

        if (!mustNotLearn && !mustNotSuggest) {
            suggestionEngine?.learnWord(suggestion)
            if (previousWord.isNotEmpty()) {
                suggestionEngine?.learnBigram(previousWord, suggestion)
            }
        }

        // A suggestion commits the whole word plus the space after it, the way
        // Gboard does, so the next word can be typed straight away.
        ic.commitText(" ", 1)
        previousWord = suggestion.lowercase()
        keyboardView?.clearSuggestions()
        updateSuggestions()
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
    /**
     * Types [code] into the field one character at a time.
     *
     * A code box is very often a row of boxes, each holding one character and
     * moving the focus on by itself. A code committed whole lands in the first
     * box and the rest is discarded by that box's own length limit, which is
     * exactly what he saw. Typed character by character, each box gets its one
     * character and hands over, which is what the form was built for.
     *
     * Follows wmkeyboard's approach: digits as key events, the input connection
     * re-read for every character, and the field's own handover used as the
     * clock rather than a fixed delay. If the field does not hand over after the
     * first character it is a single field, and the rest goes in at once so a
     * normal field still fills instantly.
     */
    private fun typeCode(code: String) {
        val ic = currentInputConnection ?: return
        if (code.length <= 1) {
            commitText(ic, code)
            return
        }
        CodeTyper(code, ++codeEntryToken).start()
    }

    /**
     * Types a code into the field one character at a time.
     *
     * A code box is very often a row of boxes, each holding one character and
     * moving the focus on by itself. A code committed whole lands in the first
     * box and the rest is discarded by that box's own length limit.
     *
     * Three things matter, and the third is what dropped his last digit:
     *
     * 1. The next character is sent only after the field has handed over to the
     *    next box, which is detected as a new editor starting. A fixed delay
     *    races the form.
     * 2. The input connection is re-read for every character, because a row of
     *    boxes replaces it as the focus moves.
     * 3. Every character is checked to have actually landed, and retyped once
     *    if it did not. The last box settles focus more slowly than the ones in
     *    the middle, so its character can arrive while the box is still taking
     *    focus and be silently dropped. That check only runs in a row of boxes,
     *    where each box holds one character and a repeat is harmless; a plain
     *    field is never retyped into, so nothing can be duplicated there.
     */
    private inner class CodeTyper(private val code: String, private val token: Int) {

        private var index = 0
        private var boxes = false

        fun start() {
            send(retriesLeft = 1)
        }

        private fun send(retriesLeft: Int) {
            if (token != codeEntryToken) return
            val connection = currentInputConnection ?: return
            if (index >= code.length) return

            val character = code[index].toString()
            val starts = fieldStarts
            commitTypedCharacter(connection, character)

            val settle = if (index == code.length - 1) CODE_LAST_SETTLE_MS else CODE_SETTLE_MS
            mainHandler.postDelayed({ verify(character, starts, retriesLeft) }, settle)
        }

        private fun verify(character: String, starts: Int, retriesLeft: Int) {
            if (token != codeEntryToken) return
            if (!boxes) {
                advance(starts)
                return
            }
            // The box handing over is proof it took the character: a one
            // character box only moves the focus on once it is full. Without
            // this, the next box looks empty and every character would be
            // retyped into it, which is how "2404" came out as "2440".
            if (fieldStarts != starts) {
                advance(starts)
                return
            }
            val connection = currentInputConnection
            if (connection != null && landed(connection, character)) {
                advance(starts)
                return
            }
            if (retriesLeft > 0) {
                mainHandler.postDelayed({ send(retriesLeft - 1) }, CODE_RETRY_SETTLE_MS)
            } else {
                advance(starts)
            }
        }

        /** True when the focused box now holds [character]. */
        private fun landed(connection: InputConnection, character: String): Boolean = try {
            connection.getTextBeforeCursor(1, 0)?.toString() == character
        } catch (e: Exception) {
            true
        }

        private fun advance(starts: Int) {
            index++
            if (index >= code.length) return
            awaitHandover(starts, android.os.SystemClock.uptimeMillis())
        }

        private fun awaitHandover(starts: Int, since: Long) {
            if (token != codeEntryToken) return
            if (fieldStarts != starts) {
                boxes = true
                val frame = if (index == code.length - 1) CODE_LAST_SETTLE_MS else CODE_ENTRY_FRAME_MS
                mainHandler.postDelayed({ send(retriesLeft = 1) }, frame)
                return
            }
            if (android.os.SystemClock.uptimeMillis() - since < CODE_BOX_HANDOFF_MS) {
                mainHandler.postDelayed({ awaitHandover(starts, since) }, CODE_ENTRY_POLL_MS)
                return
            }
            // No handover after the first character: one field, fill it now.
            fillRemainder()
        }

        private fun fillRemainder() {
            val connection = currentInputConnection ?: return
            val tail = code.substring(index)
            index = code.length
            if (code.all { it.isDigit() }) {
                connection.beginBatchEdit()
                for (ch in tail) commitTypedCharacter(connection, ch.toString())
                connection.endBatchEdit()
            } else {
                commitText(connection, tail)
            }
        }
    }

    private fun commitTypedCharacter(connection: InputConnection, text: String) {
        val hook = typeCharacter
        if (hook != null) {
            hook(connection, text)
            return
        }
        val digit = text.singleOrNull()?.takeIf { it in '0'..'9' }
        if (digit != null) {
            sendDownUpKeyEvents(android.view.KeyEvent.KEYCODE_0 + (digit - '0'))
        } else {
            commitText(connection, text)
        }
    }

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

        // LatinIME's rule: the first backspace after an autocorrect restores
        // exactly what was typed, instead of nibbling the corrected word.
        val correction = pendingCorrection
        if (correction != null && currentWord.isEmpty()) {
            pendingCorrection = null
            val deleteCount = correction.corrected.length + if (correction.trailingSpace) 1 else 0
            replaceBefore(ic, deleteCount, correction.typed)
            restoredWord = correction.typed.lowercase()
            currentWord.clear()
            currentWord.append(correction.typed.lowercase())
            previousWord = ""
            updateSuggestions()
            return
        }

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

        var committed = currentWord.toString()
        if (!mustNotLearn && !mustNotAutocorrect && committed.isNotEmpty()) {
            val correction = if (restoredWord == committed.lowercase()) {
                // They just undid this correction; asking again would be rude.
                null
            } else {
                autocorrectEngine?.getCorrection(committed)
            }
            if (correction != null && correction != committed) {
                replaceBefore(ic, committed.length, correction)
                pendingCorrection = Correction(typed = committed, corrected = correction, trailingSpace = true)
                suggestionEngine?.learnWord(correction)
                committed = correction
            } else {
                suggestionEngine?.learnWord(committed)
            }
        }
        restoredWord = null

        ic.commitText(" ", 1)

        if (!mustNotLearn && !mustNotSuggest && committed.isNotEmpty() && previousWord.isNotEmpty()) {
            suggestionEngine?.learnBigram(previousWord, committed)
        }
        if (committed.isNotEmpty()) previousWord = committed.lowercase()
        currentWord.clear()
        updateSuggestions()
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

        if (mustNotSuggest || engine == null) {
            view.clearSuggestions()
            return
        }

        val typed = currentWord.toString()
        if (typed.isEmpty() && previousWord.isEmpty()) {
            view.clearSuggestions()
            return
        }

        // In-memory lookup: no storage read, so the bar updates on every
        // keystroke without waiting and without flickering. With a partial
        // word this completes it; with none it predicts the next word.
        val suggestions = engine.suggestionsFor(typed, previousWord)
        if (suggestions.isEmpty()) view.clearSuggestions() else view.updateSuggestions(suggestions)
    }

    /**
     * One autocorrect, remembered so the next backspace can undo it.
     */
    private data class Correction(
        val typed: String,
        val corrected: String,
        val trailingSpace: Boolean
    )

    companion object {
        /** How long a code box is given to hand over to the next box. */
        private const val CODE_BOX_HANDOFF_MS = 160L

        /** How often the handover is checked while waiting. */
        private const val CODE_ENTRY_POLL_MS = 16L

        /** A frame for the next box's view before its first character. */
        private const val CODE_ENTRY_FRAME_MS = 32L

        /** How long to wait before checking that a character actually landed. */
        private const val CODE_SETTLE_MS = 24L

        /** The last box settles focus more slowly than the ones in the middle. */
        private const val CODE_LAST_SETTLE_MS = 96L

        /** Before retyping a character that did not land. */
        private const val CODE_RETRY_SETTLE_MS = 120L

        private const val TAG = "KeyGuardIME"
        private val WORD_BREAK_CHARS = charArrayOf(',', '.', '!', '?', ';', ':')
    }
}
