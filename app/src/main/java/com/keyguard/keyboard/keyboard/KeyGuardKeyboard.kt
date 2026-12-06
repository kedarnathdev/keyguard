package com.keyguard.keyboard.keyboard

import android.content.Context

/**
 * Represents the keyboard layout and key definitions.
 * Manages different keyboard modes and key states.
 */
class KeyGuardKeyboard(private val context: Context) {
    
    companion object {
        const val KEYCODE_SHIFT = -1
        const val KEYCODE_MODE_CHANGE = -2
        const val KEYCODE_DELETE = -5
        const val KEYCODE_ENTER = -4
        const val KEYCODE_SPACE = 32
        
        const val MODE_TEXT = 1
        const val MODE_NUMERIC = 2
        const val MODE_PHONE = 3
        const val MODE_SYMBOLS = 4
        
        // Standard QWERTY layout
        private val ROW_1 = "QWERTYUIOP"
        private val ROW_2 = "ASDFGHJKL"
        private val ROW_3 = "ZXCVBNM"
    }
    
    private var mode: Int = MODE_TEXT
    private var shifted: Boolean = false
    private var capsLock: Boolean = false
    private var passwordMode: Boolean = false
    
    init {
        buildKeys()
    }
    
    /**
     * Represents a single keyboard key.
     * @param code Key code (ASCII or custom keycode)
     * @param label Display text on the key
     * @param hintLabel Small hint text (for phone keypad letters)
     * @param width Relative width multiplier (1 = standard key width)
     * @param isRepeatable Whether key repeats when held
     * @param isSticky Whether key toggles state (like Shift)
     * @param isModifier Whether key is a modifier key
     */
    data class Key(
        val code: Int,
        val label: String,
        val hintLabel: String = "",
        val width: Float = 1f,
        val isRepeatable: Boolean = false,
        val isSticky: Boolean = false,
        val isModifier: Boolean = false,
        val row: Int = 0
    )
    
    private var keys: MutableList<Key> = mutableListOf()
    
    fun getKeys(): List<Key> = keys
    
    fun setMode(mode: Int) {
        this.mode = mode
        buildKeys()
    }
    
    fun getMode(): Int = mode
    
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
    }
    
    fun isShifted(): Boolean = shifted || capsLock
    
    /**
     * Reset shift after typing a character (for single-shift mode).
     */
    fun resetShift() {
        if (shifted && !capsLock) {
            shifted = false
        }
    }
    
    fun toggleMode() {
        mode = when (mode) {
            MODE_TEXT -> MODE_SYMBOLS
            MODE_SYMBOLS -> MODE_TEXT
            else -> MODE_TEXT
        }
        buildKeys()
    }
    
    fun setPasswordMode(enabled: Boolean) {
        passwordMode = enabled
    }
    
    fun buildKeys() {
        keys.clear()
        
        when (mode) {
            MODE_TEXT -> buildQwertyKeys()
            MODE_SYMBOLS -> buildSymbolKeys()
            MODE_NUMERIC -> buildNumericKeys()
            MODE_PHONE -> buildPhoneKeys()
        }
    }
    
    /**
     * Build QWERTY keyboard layout with proper row structure.
     * Each row is tracked separately for proper rendering.
     */
    private fun buildQwertyKeys() {
        var currentRow = 0
        
        // Row 1: Q W E R T Y U I O P (10 keys)
        for (char in ROW_1) {
            val label = if (isShifted()) char.toString() else char.lowercaseChar().toString()
            keys.add(Key(code = char.code, label = label, row = currentRow))
        }
        currentRow++
        
        // Row 2: A S D F G H J K L (9 keys)
        for (char in ROW_2) {
            val label = if (isShifted()) char.toString() else char.lowercaseChar().toString()
            keys.add(Key(code = char.code, label = label, row = currentRow))
        }
        currentRow++
        
        // Row 3: Shift Z X C V B N M Delete (9 keys)
        val shiftLabel = when {
            capsLock -> "⇪"  // Caps lock indicator
            shifted -> "⇧"
            else -> "⇧"
        }
        keys.add(Key(
            code = KEYCODE_SHIFT,
            label = shiftLabel,
            width = 1.5f,
            isSticky = true,
            isModifier = true,
            row = currentRow
        ))
        
        for (char in ROW_3) {
            val label = if (isShifted()) char.toString() else char.lowercaseChar().toString()
            keys.add(Key(code = char.code, label = label, row = currentRow))
        }
        
        keys.add(Key(
            code = KEYCODE_DELETE,
            label = "⌫",
            width = 1.5f,
            isRepeatable = true,
            row = currentRow
        ))
        currentRow++
        
        // Row 4: ?123 , Space . Enter (5 keys with varying widths)
        keys.add(Key(
            code = KEYCODE_MODE_CHANGE,
            label = "?123",
            width = 1.5f,
            isModifier = true,
            row = currentRow
        ))
        keys.add(Key(
            code = 44, // comma
            label = ",",
            width = 1f,
            row = currentRow
        ))
        keys.add(Key(
            code = KEYCODE_SPACE,
            label = "space",
            width = 4f,
            row = currentRow
        ))
        keys.add(Key(
            code = 46, // period
            label = ".",
            width = 1f,
            row = currentRow
        ))
        keys.add(Key(
            code = KEYCODE_ENTER,
            label = "↵",
            width = 2.5f,
            isModifier = true,
            row = currentRow
        ))
    }
    
    /**
     * Build symbols keyboard layout.
     */
    private fun buildSymbolKeys() {
        var currentRow = 0
        
        // Row 1: 1 2 3 4 5 6 7 8 9 0
        val row1Symbols = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "0")
        for (symbol in row1Symbols) {
            keys.add(Key(code = symbol[0].code, label = symbol, row = currentRow))
        }
        currentRow++
        
        // Row 2: @ # $ % & * - + ( )
        val row2Symbols = listOf("@", "#", "$", "%", "&", "*", "-", "+", "(", ")")
        for (symbol in row2Symbols) {
            keys.add(Key(code = symbol[0].code, label = symbol, row = currentRow))
        }
        currentRow++
        
        // Row 3: ! " ' : ; / ? _ = \
        val row3Symbols = listOf("!", "\"", "'", ":", ";", "/", "?", "_", "=", "\\")
        for (symbol in row3Symbols) {
            keys.add(Key(code = symbol[0].code, label = symbol, row = currentRow))
        }
        
        // Add backspace at end of row 3
        keys.add(Key(
            code = KEYCODE_DELETE,
            label = "⌫",
            width = 1f,
            isRepeatable = true,
            row = currentRow
        ))
        currentRow++
        
        // Row 4: ABC , Space . Enter
        keys.add(Key(
            code = KEYCODE_MODE_CHANGE,
            label = "ABC",
            width = 1.5f,
            isModifier = true,
            row = currentRow
        ))
        keys.add(Key(
            code = 44,
            label = ",",
            width = 1f,
            row = currentRow
        ))
        keys.add(Key(
            code = KEYCODE_SPACE,
            label = "space",
            width = 4f,
            row = currentRow
        ))
        keys.add(Key(
            code = 46,
            label = ".",
            width = 1f,
            row = currentRow
        ))
        keys.add(Key(
            code = KEYCODE_ENTER,
            label = "↵",
            width = 2.5f,
            isModifier = true,
            row = currentRow
        ))
    }
    
    /**
     * Build numeric-only keyboard.
     */
    private fun buildNumericKeys() {
        var currentRow = 0
        
        // Row 1: 1 2 3
        keys.add(Key(code = 49, label = "1", width = 1f, row = currentRow))
        keys.add(Key(code = 50, label = "2", width = 1f, row = currentRow))
        keys.add(Key(code = 51, label = "3", width = 1f, row = currentRow))
        currentRow++
        
        // Row 2: 4 5 6
        keys.add(Key(code = 52, label = "4", width = 1f, row = currentRow))
        keys.add(Key(code = 53, label = "5", width = 1f, row = currentRow))
        keys.add(Key(code = 54, label = "6", width = 1f, row = currentRow))
        currentRow++
        
        // Row 3: 7 8 9
        keys.add(Key(code = 55, label = "7", width = 1f, row = currentRow))
        keys.add(Key(code = 56, label = "8", width = 1f, row = currentRow))
        keys.add(Key(code = 57, label = "9", width = 1f, row = currentRow))
        currentRow++
        
        // Row 4: . 0 ⌫
        keys.add(Key(code = 46, label = ".", width = 1f, row = currentRow))
        keys.add(Key(code = 48, label = "0", width = 1f, row = currentRow))
        keys.add(Key(
            code = KEYCODE_DELETE,
            label = "⌫",
            width = 1f,
            isRepeatable = true,
            row = currentRow
        ))
    }
    
    /**
     * Build phone dialpad layout.
     */
    private fun buildPhoneKeys() {
        var currentRow = 0
        
        // Row 1: 1 2 3
        keys.add(Key(code = 49, label = "1", width = 1f, row = currentRow))
        keys.add(Key(code = 50, label = "2", hintLabel = "ABC", width = 1f, row = currentRow))
        keys.add(Key(code = 51, label = "3", hintLabel = "DEF", width = 1f, row = currentRow))
        currentRow++
        
        // Row 2: 4 5 6
        keys.add(Key(code = 52, label = "4", hintLabel = "GHI", width = 1f, row = currentRow))
        keys.add(Key(code = 53, label = "5", hintLabel = "JKL", width = 1f, row = currentRow))
        keys.add(Key(code = 54, label = "6", hintLabel = "MNO", width = 1f, row = currentRow))
        currentRow++
        
        // Row 3: 7 8 9
        keys.add(Key(code = 55, label = "7", hintLabel = "PQRS", width = 1f, row = currentRow))
        keys.add(Key(code = 56, label = "8", hintLabel = "TUV", width = 1f, row = currentRow))
        keys.add(Key(code = 57, label = "9", hintLabel = "WXYZ", width = 1f, row = currentRow))
        currentRow++
        
        // Row 4: * 0 #
        keys.add(Key(code = 42, label = "*", width = 1f, row = currentRow))
        keys.add(Key(code = 48, label = "0", hintLabel = "+", width = 1f, row = currentRow))
        keys.add(Key(code = 35, label = "#", width = 1f, row = currentRow))
        currentRow++
        
        // Row 5: Backspace
        keys.add(Key(
            code = KEYCODE_DELETE,
            label = "⌫",
            width = 1f,
            isRepeatable = true,
            row = currentRow
        ))
    }
}
