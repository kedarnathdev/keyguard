package com.keyguard.keyboard.keyboard

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock

/**
 * Layout and shift-state behaviour. KeyGuardKeyboard never touches the Context,
 * so a plain mock is enough and these run as fast JVM tests.
 */
class KeyGuardKeyboardTest {

    private lateinit var keyboard: KeyGuardKeyboard

    @Before
    fun setUp() {
        keyboard = KeyGuardKeyboard(mock(Context::class.java))
    }

    private fun label(code: Int): String? =
        keyboard.getKeys().firstOrNull { it.code == code }?.label

    private fun shiftKey() = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SHIFT }

    @Test
    fun testInitialMode() {
        assertEquals(KeyGuardKeyboard.MODE_TEXT, keyboard.getMode())
    }

    @Test
    fun testSetNumericMode() {
        keyboard.setMode(KeyGuardKeyboard.MODE_NUMERIC)
        assertEquals(KeyGuardKeyboard.MODE_NUMERIC, keyboard.getMode())

        val keys = keyboard.getKeys()
        assertTrue(keys.isNotEmpty())
        assertTrue(keys.any { it.label == "1" })
        assertTrue(keys.any { it.label == "0" })
    }

    @Test
    fun testSetPhoneMode() {
        keyboard.setMode(KeyGuardKeyboard.MODE_PHONE)
        assertEquals(KeyGuardKeyboard.MODE_PHONE, keyboard.getMode())

        val keys = keyboard.getKeys()
        assertTrue(keys.any { it.label == "*" })
        assertTrue(keys.any { it.label == "#" })
    }

    @Test
    fun testSetSymbolsMode() {
        keyboard.setMode(KeyGuardKeyboard.MODE_SYMBOLS)
        assertEquals(KeyGuardKeyboard.MODE_SYMBOLS, keyboard.getMode())

        val keys = keyboard.getKeys()
        assertTrue(keys.any { it.label == "@" })
        assertTrue(keys.any { it.label == "#" })
    }

    @Test
    fun testToggleShift() {
        assertFalse(keyboard.isShifted())

        keyboard.toggleShift()
        assertTrue(keyboard.isShifted())

        keyboard.toggleShift()
        assertTrue(keyboard.isShifted())
        assertTrue(keyboard.isCapsLock())

        keyboard.toggleShift()
        assertFalse(keyboard.isShifted())
        assertFalse(keyboard.isCapsLock())
    }

    @Test
    fun testToggleModeChange() {
        assertEquals(KeyGuardKeyboard.MODE_TEXT, keyboard.getMode())

        keyboard.toggleMode()
        assertEquals(KeyGuardKeyboard.MODE_SYMBOLS, keyboard.getMode())

        keyboard.toggleMode()
        assertEquals(KeyGuardKeyboard.MODE_TEXT, keyboard.getMode())
    }

    @Test
    fun testResetShift() {
        keyboard.toggleShift()
        assertTrue(keyboard.isShifted())

        keyboard.resetShift()
        assertFalse(keyboard.isShifted())
    }

    @Test
    fun testCapsLockNotReset() {
        keyboard.toggleShift()
        keyboard.toggleShift()
        assertTrue(keyboard.isShifted())

        keyboard.resetShift()
        assertTrue(keyboard.isShifted())
    }

    @Test
    fun testQwertyKeysHaveRows() {
        val keys = keyboard.getKeys()
        assertTrue(keys.isNotEmpty())
        assertTrue(keys.all { it.row >= 0 })
        assertEquals(5, keys.map { it.row }.distinct().size)
    }

    @Test
    fun testKeyWidths() {
        val keys = keyboard.getKeys()

        val spaceKey = keys.find { it.code == KeyGuardKeyboard.KEYCODE_SPACE }
        assertNotNull(spaceKey)
        assertTrue(spaceKey!!.width > 1f)

        val letterKeys = keys.filter { it.label.length == 1 && it.label[0].isLetter() }
        assertTrue(letterKeys.isNotEmpty())
        assertTrue(letterKeys.all { it.width == 1f })
    }

    @Test
    fun testBackspaceIsRepeatable() {
        val backspace = keyboard.getKeys().find { it.code == KeyGuardKeyboard.KEYCODE_DELETE }
        assertNotNull(backspace)
        assertTrue(backspace!!.isRepeatable)
    }

    @Test
    fun testShiftIsSticky() {
        val shift = shiftKey()
        assertTrue(shift.isSticky)
        assertTrue(shift.isModifier)
    }

    // ---- Shift / caps lock redraw --------------------------------------

    @Test
    fun letterLabelsFollowShift() {
        assertEquals("q", label('Q'.code))
        assertEquals("p", label('P'.code))
        assertEquals("m", label('M'.code))

        keyboard.toggleShift()

        assertEquals("Q", label('Q'.code))
        assertEquals("P", label('P'.code))
        assertEquals("M", label('M'.code))
    }

    @Test
    fun shiftMarksTheShiftKeyActive() {
        assertFalse(shiftKey().isActive)
        keyboard.toggleShift()
        assertTrue(shiftKey().isActive)
    }

    @Test
    fun capsLockShowsItsOwnGlyphAndState() {
        assertEquals("⇧", shiftKey().label)
        assertFalse(shiftKey().isCapsLock)

        keyboard.toggleShift()
        assertTrue("one-shot shift is active but not locked", shiftKey().isActive)
        assertFalse(shiftKey().isCapsLock)

        keyboard.toggleShift()
        assertTrue(keyboard.isCapsLock())
        assertEquals("⇪", shiftKey().label)
        assertTrue("caps lock must be distinguishable from one-shot shift", shiftKey().isCapsLock)
    }

    @Test
    fun resetShiftReturnsToLowercaseLabels() {
        keyboard.toggleShift()
        assertEquals("Q", label('Q'.code))

        keyboard.resetShift()
        assertEquals("q", label('Q'.code))
        assertFalse(keyboard.isShifted())
    }

    @Test
    fun capsLockKeepsLabelsUppercaseAfterReset() {
        keyboard.toggleShift()
        keyboard.toggleShift()
        keyboard.resetShift()
        assertEquals("Q", label('Q'.code))
        assertTrue(keyboard.isCapsLock())
    }

    // ---- Phone keypad ---------------------------------------------------

    @Test
    fun theDialpadIsFourRowsWithTheBackspaceInTheLastOne() {
        keyboard.setMode(KeyGuardKeyboard.MODE_PHONE)

        // Four rows, not five: the backspace shares the last row with * 0 #,
        // which is what a dialpad looks like.
        assertEquals(4, keyboard.getRowCount())

        val backspace = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_DELETE }
        assertEquals(3, backspace.row)

        val lastRow = keyboard.getKeys().filter { it.row == 3 }
        assertEquals(4, lastRow.size)
        assertEquals(
            listOf("*", "0", "#"),
            lastRow.filter { it.code != KeyGuardKeyboard.KEYCODE_DELETE }.map { it.label }
        )
    }

    @Test
    fun thePadKeysFillTheRow() {
        for (mode in listOf(KeyGuardKeyboard.MODE_PHONE, KeyGuardKeyboard.MODE_NUMERIC)) {
            keyboard.setMode(mode)
            for (row in 0 until keyboard.getRowCount()) {
                val units = keyboard.getKeys().filter { it.row == row }.sumOf { it.width.toDouble() }
                assertEquals("row $row of mode $mode", 10.0, units, 0.01)
            }
        }
    }

    @Test
    fun everyModeReportsItsOwnRowCount() {
        // Text, symbols and emoji keep five rows so switching pages never
        // changes the keyboard's height.
        assertEquals(5, keyboard.getRowCount())
        keyboard.setMode(KeyGuardKeyboard.MODE_SYMBOLS)
        assertEquals(5, keyboard.getRowCount())
        keyboard.setMode(KeyGuardKeyboard.MODE_EMOJI)
        assertEquals(5, keyboard.getRowCount())
        keyboard.setMode(KeyGuardKeyboard.MODE_NUMERIC)
        assertEquals(4, keyboard.getRowCount())
        keyboard.setMode(KeyGuardKeyboard.MODE_PHONE)
        assertEquals(4, keyboard.getRowCount())
    }

    @Test
    fun everyRowFitsInsideTenUnits() {
        for (mode in listOf(
            KeyGuardKeyboard.MODE_TEXT,
            KeyGuardKeyboard.MODE_SYMBOLS,
            KeyGuardKeyboard.MODE_EMOJI,
            KeyGuardKeyboard.MODE_NUMERIC,
            KeyGuardKeyboard.MODE_PHONE
        )) {
            keyboard.setMode(mode)
            for ((row, keys) in keyboard.getKeys().groupBy { it.row }) {
                val units = keys.sumOf { it.width.toDouble() }
                assertTrue(
                    "mode $mode row $row is $units units wide",
                    units <= 10.0
                )
            }
        }
    }

    // ---- Reference layout -----------------------------------------------

    private fun rowKeys(row: Int) = keyboard.getKeys().filter { it.row == row }

    @Test
    fun textModeStartsWithTheDigitRow() {
        val digits = rowKeys(0)
        assertEquals(10, digits.size)
        assertEquals("1234567890", digits.joinToString("") { it.label })
        assertTrue(digits.all { it.width == 1f })
    }

    @Test
    fun bottomRowMatchesTheReferenceOrderAndProportions() {
        val bottom = rowKeys(4)
        assertEquals(6, bottom.size)
        assertEquals(
            listOf(
                KeyGuardKeyboard.KEYCODE_MODE_CHANGE,
                ','.code,
                KeyGuardKeyboard.KEYCODE_EMOJI,
                KeyGuardKeyboard.KEYCODE_SPACE,
                '.'.code,
                KeyGuardKeyboard.KEYCODE_ENTER
            ),
            bottom.map { it.code }
        )
        assertEquals(
            listOf(1.5f, 1f, 1f, 4f, 1f, 1.5f),
            bottom.map { it.width }
        )
        assertEquals("?123", bottom[0].label)
    }

    @Test
    fun shiftAndBackspaceAreWiderThanLetters() {
        val shift = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SHIFT }
        val backspace = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_DELETE }
        assertEquals(1.5f, shift.width)
        assertEquals(1.5f, backspace.width)
        assertEquals(3, shift.row)
        assertEquals(3, backspace.row)
    }

    @Test
    fun spaceBarCarriesTheLanguageLabel() {
        val space = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SPACE }
        assertEquals("English", space.label)
        assertEquals(4f, space.width)

        keyboard.setSpaceLabel("हिन्दी")
        assertEquals(
            "हिन्दी",
            keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SPACE }.label
        )
    }

    @Test
    fun emojiModeShowsEmojiGridAndReturnsToLetters() {
        keyboard.setMode(KeyGuardKeyboard.MODE_EMOJI)
        assertEquals(KeyGuardKeyboard.MODE_EMOJI, keyboard.getMode())

        val emoji = keyboard.getKeys().filter { it.text.isNotEmpty() }
        assertEquals(32, emoji.size)
        assertTrue(emoji.all { it.row in 0..3 })

        val abc = keyboard.getKeys().first { it.label == "ABC" }
        assertEquals(KeyGuardKeyboard.KEYCODE_MODE_CHANGE, abc.code)

        keyboard.toggleMode()
        assertEquals(KeyGuardKeyboard.MODE_TEXT, keyboard.getMode())
    }

    @Test
    fun symbolsModeKeepsTheDigitRowAndTheBottomRow() {
        keyboard.setMode(KeyGuardKeyboard.MODE_SYMBOLS)
        assertEquals("1234567890", rowKeys(0).joinToString("") { it.label })
        assertEquals(KeyGuardKeyboard.KEYCODE_ENTER, rowKeys(4).last().code)
        assertTrue(rowKeys(1).any { it.label == "@" })
    }
}
