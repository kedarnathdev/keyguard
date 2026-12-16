package com.keyguard.keyboard.keyboard

import android.content.Context
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock

/**
 * The shift / caps lock state machine and, in each state, the exact text the
 * keyboard hands to the editor.
 *
 * [type] mirrors KeyGuardInputMethodService.commitCharacter: decide the text
 * from the shift state, commit it, then clear a single-shot shift for letters.
 */
class TypingStateTest {

    private lateinit var keyboard: KeyGuardKeyboard

    @Before
    fun setUp() {
        keyboard = KeyGuardKeyboard(mock(Context::class.java))
    }

    private fun type(code: Int): String {
        val text = InputPolicies.textToCommit(code, keyboard.isShifted()) ?: return ""
        if (code.toChar().isLetter()) {
            keyboard.resetShift()
        }
        return text
    }

    private fun shift() = keyboard.toggleShift()

    private fun labelOf(code: Int): String =
        keyboard.getKeys().first { it.code == code }.label

    @Test
    fun defaultStateTypesLowercase() {
        assertFalse(keyboard.isShifted())
        assertEquals("h", type('H'.code))
        assertEquals("e", type('E'.code))
        assertEquals("llo", type('L'.code) + type('L'.code) + type('O'.code))
    }

    @Test
    fun labelsFollowTheShiftState() {
        assertEquals("q", labelOf('Q'.code))
        assertEquals("m", labelOf('M'.code))

        shift()
        assertEquals("Q", labelOf('Q'.code))
        assertEquals("M", labelOf('M'.code))

        // Typing one letter spends the one-shot shift, so the labels go back.
        type('Q'.code)
        assertEquals("q", labelOf('Q'.code))
    }

    @Test
    fun shiftTypesOneCapitalThenReturnsToLowercase() {
        shift()
        assertTrue(keyboard.isShifted())

        val typed = StringBuilder()
        typed.append(type('H'.code))
        assertFalse("shift must clear after one letter", keyboard.isShifted())
        typed.append(type('I'.code))

        assertEquals("Hi", typed.toString())
    }

    @Test
    fun shiftShowsOnTheShiftKeyAndInTheLabels() {
        val shiftKey = { keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SHIFT } }

        assertFalse(shiftKey().isActive)
        shift()
        assertTrue(shiftKey().isActive)
        assertEquals("H", labelOf('H'.code))

        type('H'.code)
        assertFalse("shift clears after one letter", shiftKey().isActive)
        assertEquals("h", labelOf('H'.code))
    }

    @Test
    fun secondTapGivesCapsLock() {
        shift()
        shift()
        assertTrue(keyboard.isCapsLock())
        assertEquals("⇪", keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SHIFT }.label)
    }

    @Test
    fun capsLockTypesCapitalsUntilTurnedOff() {
        shift()
        shift()

        assertEquals("A", type('A'.code))
        assertEquals("B", type('B'.code))
        assertTrue("caps lock must survive typing", keyboard.isCapsLock())

        shift()
        assertFalse(keyboard.isShifted())
        assertFalse(keyboard.isCapsLock())
        assertEquals("c", type('C'.code))
        assertEquals("ABc", "A" + "B" + "c")
    }

    @Test
    fun capsLockKeepsUppercaseLabels() {
        shift()
        shift()
        assertEquals("A", labelOf('A'.code))
        type('A'.code)
        assertEquals("A", labelOf('A'.code))
    }

    @Test
    fun thirdTapTurnsEverythingOff() {
        shift()
        shift()
        shift()
        assertFalse(keyboard.isShifted())
        assertFalse(keyboard.isCapsLock())
        assertEquals("z", type('Z'.code))
    }

    @Test
    fun fullCycleDefaultShiftCapsLowercase() {
        assertEquals("a", type('A'.code))

        shift()
        assertEquals("B", type('B'.code))
        assertFalse(keyboard.isShifted())

        shift()
        shift()
        assertTrue(keyboard.isCapsLock())
        assertEquals("C", type('C'.code))
        assertEquals("D", type('D'.code))

        shift()
        assertEquals("e", type('E'.code))
        assertFalse(keyboard.isShifted())
    }

    @Test
    fun symbolsIgnoreShiftState() {
        assertEquals("@", type('@'.code))
        shift()
        assertEquals("@", type('@'.code))
        assertTrue("a symbol must not consume the shift", keyboard.isShifted())
        assertEquals("Q", type('Q'.code))
    }

    @Test
    fun shiftLabelChangesWithState() {
        val shiftKey = { keyboard.getKeys().first { it.code == KeyGuardKeyboard.KEYCODE_SHIFT } }
        assertEquals("⇧", shiftKey().label)
        assertFalse(shiftKey().isActive)

        shift()
        assertEquals("⇧", shiftKey().label)
        assertTrue(shiftKey().isActive)

        shift()
        assertEquals("⇪", shiftKey().label)
        assertTrue(shiftKey().isActive)
    }
}
