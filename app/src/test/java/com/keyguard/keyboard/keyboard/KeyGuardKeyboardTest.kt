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
        assertEquals(4, keys.map { it.row }.distinct().size)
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
    fun shiftRebuildsKeyLabels() {
        assertEquals("q", label('Q'.code))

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
    fun capsLockShowsItsOwnGlyph() {
        assertEquals("⇧", shiftKey().label)
        keyboard.toggleShift()
        keyboard.toggleShift()
        assertTrue(keyboard.isCapsLock())
        assertEquals("⇪", shiftKey().label)
    }

    @Test
    fun resetShiftRebuildsLowercaseLabels() {
        keyboard.toggleShift()
        assertEquals("Q", label('Q'.code))

        keyboard.resetShift()
        assertEquals("q", label('Q'.code))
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
    fun phoneKeypadHasFiveRowsIncludingBackspace() {
        keyboard.setMode(KeyGuardKeyboard.MODE_PHONE)

        assertEquals(5, keyboard.getRowCount())

        val backspace = keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_DELETE }
        assertEquals(4, backspace.row)
    }

    @Test
    fun everyModeReportsItsOwnRowCount() {
        assertEquals(4, keyboard.getRowCount())
        keyboard.setMode(KeyGuardKeyboard.MODE_SYMBOLS)
        assertEquals(4, keyboard.getRowCount())
        keyboard.setMode(KeyGuardKeyboard.MODE_NUMERIC)
        assertEquals(4, keyboard.getRowCount())
        keyboard.setMode(KeyGuardKeyboard.MODE_PHONE)
        assertEquals(5, keyboard.getRowCount())
    }

    @Test
    fun everyRowFitsInsideTenUnits() {
        for (mode in listOf(
            KeyGuardKeyboard.MODE_TEXT,
            KeyGuardKeyboard.MODE_SYMBOLS,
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
}
