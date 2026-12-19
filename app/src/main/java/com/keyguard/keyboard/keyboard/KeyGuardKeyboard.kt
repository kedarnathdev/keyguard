package com.keyguard.keyboard.keyboard

import android.content.Context

/**
 * Represents the keyboard layout and key definitions.
 * Manages different keyboard modes and key states.
 *
 * The geometry follows the Gboard reference: every row is ten key units wide,
 * the top row is the digit row, letters are labelled in uppercase whatever the
 * shift state is, and the bottom row is
 * `?123 , emoji space . enter` at 1.5 / 1 / 1 / 4 / 1 / 1.5 units.
 *
 * A key's [Key.width] is in those units, not a bare multiplier: the view turns
 * a unit width into `units * keyWidth + (units - 1) * gap`, so a wide key
 * covers the gaps it spans and every row comes out exactly the same width.
 * Without that, the shift row was 11px narrower than the letter rows and sat
 * visibly off-centre.
 *
 * Labels are derived from the current shift/caps state, so every state change
 * rebuilds the key list. The view redraws whatever [getKeys] returns.
 */
class KeyGuardKeyboard(private val context: Context) {

    companion object {
        const val KEYCODE_SHIFT = -1
        const val KEYCODE_MODE_CHANGE = -2
        const val KEYCODE_DELETE = -5
        const val KEYCODE_ENTER = -4
        const val KEYCODE_SPACE = 32

        /** Opens the emoji panel. */
        const val KEYCODE_EMOJI = -6

        /** Toolbar: open KeyGuard's settings. */
        const val KEYCODE_SETTINGS = -7

        /** Toolbar: hide the keyboard. */
        const val KEYCODE_HIDE = -8

        /** Toolbar: open the clipboard history panel. */
        const val KEYCODE_CLIPBOARD = -9

        const val MODE_TEXT = 1
        const val MODE_NUMERIC = 2
        const val MODE_PHONE = 3
        const val MODE_SYMBOLS = 4
        const val MODE_EMOJI = 5

        /** Every row in the text layout spans this many key units. */
        const val ROW_UNITS = 10f

        /** A third of the row: the width every key on the number and phone pads takes. */
        const val PAD_KEY_UNITS = ROW_UNITS / 3f

        private const val EMOJI_CODE_BASE = -1000

        // Standard QWERTY layout
        private val ROW_1 = "QWERTYUIOP"
        private val ROW_2 = "ASDFGHJKL"
        private val ROW_3 = "ZXCVBNM"
        private val DIGITS = "1234567890"

        private val EMOJI = listOf(
            "\uD83D\uDE00", "\uD83D\uDE04", "\uD83D\uDE01", "\uD83D\uDE02",
            "\uD83D\uDE0A", "\uD83D\uDE0D", "\uD83D\uDE18", "\uD83D\uDE0E",
            "\uD83E\uDD14", "\uD83D\uDE05", "\uD83D\uDE2D", "\uD83D\uDE21",
            "\uD83D\uDC4D", "\uD83D\uDC4E", "\uD83D\uDC4F", "\uD83D\uDE4F",
            "\uD83D\uDD25", "\uD83C\uDF89", "\u2764\uFE0F", "\uD83D\uDC94",
            "\uD83D\uDE34", "\uD83E\uDD2F", "\uD83D\uDE4C", "\uD83D\uDCAF",
            "\u2705", "\u274C", "\u2B50", "\u2615",
            "\uD83C\uDF55", "\uD83C\uDFB5", "\uD83D\uDE80", "\uD83C\uDF19"
        )
    }

    private var mode: Int = MODE_TEXT
    private var shifted: Boolean = false
    private var capsLock: Boolean = false
    private var passwordMode: Boolean = false

    /** Shown on the space bar, the way Gboard labels it with the input language. */
    private var spaceLabel: String = "English"

    /**
     * Represents a single keyboard key.
     * @param code Key code (ASCII or custom keycode)
     * @param label Display text on the key
     * @param hintLabel Small hint text (for phone keypad letters)
     * @param width Width in key units (1 = one letter key; a 1.5-unit key also
     *   covers the half gap it spans, so ten units always fill the row)
     * @param isRepeatable Whether key repeats when held
     * @param isSticky Whether key toggles state (like Shift)
     * @param isModifier Whether key is a modifier key
     * @param row Zero-based row index used by the view for layout and hit testing
     * @param isActive Whether the key's modifier state is currently on (shift, caps lock)
     * @param isCapsLock Whether shift is locked on, so the view can draw the locked glyph
     * @param text Text this key commits when it is not a single code (emoji)
     */
    data class Key(
        val code: Int,
        val label: String,
        val hintLabel: String = "",
        val width: Float = 1f,
        val isRepeatable: Boolean = false,
        val isSticky: Boolean = false,
        val isModifier: Boolean = false,
        val row: Int = 0,
        val isActive: Boolean = false,
        val isCapsLock: Boolean = false,
        val text: String = ""
    )

    private var keys: MutableList<Key> = mutableListOf()

    init {
        // Must run after `keys` is assigned: buildKeys() clears the list.
        buildKeys()
    }

    fun getKeys(): List<Key> = keys

    /** Number of rows in the current layout. */
    fun getRowCount(): Int = if (keys.isEmpty()) 0 else keys.maxOf { it.row } + 1

    fun setMode(mode: Int) {
        if (this.mode == mode) return
        this.mode = mode
        buildKeys()
    }

    fun getMode(): Int = mode

    /** The label drawn on the space bar. */
    fun getSpaceLabel(): String = spaceLabel

    fun setSpaceLabel(label: String) {
        if (label.isEmpty() || label == spaceLabel) return
        spaceLabel = label
        if (mode == MODE_TEXT || mode == MODE_SYMBOLS || mode == MODE_EMOJI) buildKeys()
    }

    /**
     * Toggle shift state.
     * Single tap: shift on for next character only
     * Double tap: caps lock (all caps until disabled)
     * Triple tap: turn off
     */
    fun toggleShift() {
        if (shifted && capsLock) {
            shifted = false
            capsLock = false
        } else if (shifted) {
            capsLock = true
        } else {
            shifted = true
        }
        // Labels depend on shift/caps, so rebuild. Without this the view keeps
        // drawing the old lowercase labels and shift looks dead.
        buildKeys()
    }

    fun isShifted(): Boolean = shifted || capsLock

    fun isCapsLock(): Boolean = capsLock

    /**
     * Reset shift after typing a character (for single-shift mode).
     * Caps lock survives.
     */
    /**
     * Turn shift off once a character has been typed, the way the reference
     * keyboard does.
     *
     * @return true when the state changed and the labels were rebuilt, so the
     *   caller only refreshes the view when there is something to refresh.
     *   Typing an ordinary lowercase letter used to rebuild the whole layout on
     *   every keystroke for nothing.
     */
    fun resetShift(): Boolean {
        if (shifted && !capsLock) {
            shifted = false
            buildKeys()
            return true
        }
        return false
    }

    fun toggleMode() {
        mode = when (mode) {
            MODE_TEXT -> MODE_SYMBOLS
            MODE_SYMBOLS -> MODE_TEXT
            MODE_EMOJI -> MODE_TEXT
            else -> MODE_TEXT
        }
        buildKeys()
    }

    fun setPasswordMode(enabled: Boolean) {
        passwordMode = enabled
    }

    fun isPasswordMode(): Boolean = passwordMode

    fun buildKeys() {
        keys.clear()

        when (mode) {
            MODE_TEXT -> buildQwertyKeys()
            MODE_SYMBOLS -> buildSymbolKeys()
            MODE_EMOJI -> buildEmojiKeys()
            MODE_NUMERIC -> buildNumericKeys()
            MODE_PHONE -> buildPhoneKeys()
            else -> buildQwertyKeys()
        }
    }

    /**
     * Build the QWERTY layout, five rows deep like the reference:
     * digits, three letter rows, and the bottom row.
     */
    private fun buildQwertyKeys() {
        val upper = isShifted()

        // Row 0: 1 2 3 4 5 6 7 8 9 0
        for (digit in DIGITS) {
            keys.add(Key(code = digit.code, label = digit.toString(), row = 0))
        }

        // Row 1: Q W E R T Y U I O P (10 keys)
        for (char in ROW_1) {
            keys.add(Key(code = char.code, label = charLabel(char, upper), row = 1))
        }

        // Row 2: A S D F G H J K L (9 keys)
        for (char in ROW_2) {
            keys.add(Key(code = char.code, label = charLabel(char, upper), row = 2))
        }

        // Row 3: Shift Z X C V B N M Delete
        addShiftKey(row = 3)
        for (char in ROW_3) {
            keys.add(Key(code = char.code, label = charLabel(char, upper), row = 3))
        }
        addDeleteKey(row = 3, width = 1.5f)

        // Row 4: ?123 , emoji Space . Enter
        addBottomRow()
    }

    /**
     * Build the symbols layout. Five rows, so switching pages never changes the
     * keyboard's height.
     */
    private fun buildSymbolKeys() {
        for (digit in DIGITS) {
            keys.add(Key(code = digit.code, label = digit.toString(), row = 0))
        }

        for (symbol in listOf("@", "#", "$", "_", "&", "-", "+", "(", ")", "/")) {
            keys.add(Key(code = symbol[0].code, label = symbol, row = 1))
        }

        for (symbol in listOf("*", "\"", "'", ":", ";", "!", "?", "\\", "|", "~")) {
            keys.add(Key(code = symbol[0].code, label = symbol, row = 2))
        }

        // =\< opens the deeper symbols; brackets and the rest sit beside it.
        keys.add(Key(code = 61, label = "=\\<", width = 1.5f, isModifier = true, row = 3))
        for (symbol in listOf("[", "]", "{", "}", "<", ">", "^")) {
            keys.add(Key(code = symbol[0].code, label = symbol, row = 3))
        }
        addDeleteKey(row = 3, width = 1.5f)

        addBottomRow()
    }

    /**
     * Build the emoji panel: a grid of eight columns, plus the usual bottom row.
     */
    private fun buildEmojiKeys() {
        val columns = 8
        val unit = ROW_UNITS / columns
        EMOJI.forEachIndexed { index, emoji ->
            keys.add(
                Key(
                    code = EMOJI_CODE_BASE - index,
                    label = emoji,
                    width = unit,
                    row = index / columns,
                    text = emoji
                )
            )
        }

        val lastRow = (EMOJI.size + columns - 1) / columns
        keys.add(Key(code = KEYCODE_MODE_CHANGE, label = "ABC", width = 1.5f, isModifier = true, row = lastRow))
        keys.add(Key(code = 44, label = ",", width = 1f, row = lastRow))
        keys.add(Key(code = KEYCODE_SPACE, label = spaceLabel, width = 5f, row = lastRow))
        keys.add(Key(code = 46, label = ".", width = 1f, row = lastRow))
        addDeleteKey(row = lastRow, width = 1.5f)
    }

    /** `?123 , emoji space . enter`, the same row on every text page. */
    private fun addBottomRow() {
        val row = 4
        keys.add(
            Key(
                code = KEYCODE_MODE_CHANGE,
                label = if (mode == MODE_SYMBOLS) "ABC" else "?123",
                width = 1.5f,
                isModifier = true,
                row = row
            )
        )
        keys.add(Key(code = 44, label = ",", width = 1f, row = row))
        keys.add(
            Key(
                code = KEYCODE_EMOJI,
                label = "",
                width = 1f,
                isModifier = true,
                row = row
            )
        )
        keys.add(Key(code = KEYCODE_SPACE, label = spaceLabel, width = 4f, row = row))
        keys.add(Key(code = 46, label = ".", width = 1f, row = row))
        keys.add(
            Key(
                code = KEYCODE_ENTER,
                label = "↵",
                width = 1.5f,
                isModifier = true,
                row = row
            )
        )
    }

    private fun addShiftKey(row: Int) {
        keys.add(
            Key(
                code = KEYCODE_SHIFT,
                label = if (capsLock) "⇪" else "⇧",
                width = 1.5f,
                isSticky = true,
                isModifier = true,
                row = row,
                isActive = isShifted(),
                isCapsLock = capsLock
            )
        )
    }

    private fun addDeleteKey(row: Int, width: Float) {
        keys.add(
            Key(
                code = KEYCODE_DELETE,
                label = "⌫",
                width = width,
                isRepeatable = true,
                row = row
            )
        )
    }

    /**
     * Letter labels follow the shift state the way the reference keyboard's do:
     * lowercase while shift is off, uppercase while shift or caps lock is on.
     */
    private fun charLabel(char: Char, upper: Boolean): String =
        if (upper) char.uppercaseChar().toString() else char.lowercaseChar().toString()

    /**
     * Build numeric-only keyboard.
     */
    /**
     * The number pad: three columns filling the width, four rows, and the
     * backspace in the bottom row beside the 0 rather than on a row of its own.
     *
     * Every key is a third of the row. Three one-unit keys in a ten-unit row
     * is what left the old pad as a small cluster in the middle of the screen.
     */
    private fun buildNumericKeys() {
        for ((index, digit) in listOf("1", "2", "3", "4", "5", "6", "7", "8", "9").withIndex()) {
            keys.add(Key(code = digit[0].code, label = digit, width = PAD_KEY_UNITS, row = index / 3))
        }
        val lastRow = 3

        keys.add(Key(code = 46, label = ".", width = PAD_KEY_UNITS, row = lastRow))
        keys.add(Key(code = 48, label = "0", width = PAD_KEY_UNITS, row = lastRow))
        addDeleteKey(row = lastRow, width = PAD_KEY_UNITS)
    }

    /**
     * Build phone dialpad layout.
     * Five rows: 1-3, 4-6, 7-9, *0#, and the backspace row.
     */
    /**
     * The dialpad: four rows of three, filling the keyboard's width, with the
     * backspace sharing the last row with the 0 instead of sitting alone
     * underneath it.
     */
    private fun buildPhoneKeys() {
        var currentRow = 0

        keys.add(Key(code = 49, label = "1", width = PAD_KEY_UNITS, row = currentRow))
        keys.add(Key(code = 50, label = "2", hintLabel = "ABC", width = PAD_KEY_UNITS, row = currentRow))
        keys.add(Key(code = 51, label = "3", hintLabel = "DEF", width = PAD_KEY_UNITS, row = currentRow))
        currentRow++

        keys.add(Key(code = 52, label = "4", hintLabel = "GHI", width = PAD_KEY_UNITS, row = currentRow))
        keys.add(Key(code = 53, label = "5", hintLabel = "JKL", width = PAD_KEY_UNITS, row = currentRow))
        keys.add(Key(code = 54, label = "6", hintLabel = "MNO", width = PAD_KEY_UNITS, row = currentRow))
        currentRow++

        keys.add(Key(code = 55, label = "7", hintLabel = "PQRS", width = PAD_KEY_UNITS, row = currentRow))
        keys.add(Key(code = 56, label = "8", hintLabel = "TUV", width = PAD_KEY_UNITS, row = currentRow))
        keys.add(Key(code = 57, label = "9", hintLabel = "WXYZ", width = PAD_KEY_UNITS, row = currentRow))
        currentRow++

        // The last row carries four keys: * 0 # and the backspace.
        val padLastRowWidth = ROW_UNITS / 4f
        keys.add(Key(code = 42, label = "*", width = padLastRowWidth, row = currentRow))
        keys.add(Key(code = 48, label = "0", hintLabel = "+", width = padLastRowWidth, row = currentRow))
        keys.add(Key(code = 35, label = "#", width = padLastRowWidth, row = currentRow))
        addDeleteKey(row = currentRow, width = padLastRowWidth)
    }
}
