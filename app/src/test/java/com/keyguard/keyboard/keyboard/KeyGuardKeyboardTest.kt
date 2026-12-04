package com.keyguard.keyboard.keyboard

import android.content.Context
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.*

/**
 * Unit tests for KeyGuardKeyboard class.
 */
class KeyGuardKeyboardTest {
    
    private lateinit var mockContext: Context
    private lateinit var keyboard: KeyGuardKeyboard
    
    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        keyboard = KeyGuardKeyboard(mockContext)
    }
    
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
        
        // Should have numeric keys
        assertTrue(keys.any { it.label == "1" })
        assertTrue(keys.any { it.label == "0" })
    }
    
    @Test
    fun testSetPhoneMode() {
        keyboard.setMode(KeyGuardKeyboard.MODE_PHONE)
        assertEquals(KeyGuardKeyboard.MODE_PHONE, keyboard.getMode())
        
        val keys = keyboard.getKeys()
        assertTrue(keys.isNotEmpty())
        
        // Should have phone keypad
        assertTrue(keys.any { it.label == "*" })
        assertTrue(keys.any { it.label == "#" })
    }
    
    @Test
    fun testSetSymbolsMode() {
        keyboard.setMode(KeyGuardKeyboard.MODE_SYMBOLS)
        assertEquals(KeyGuardKeyboard.MODE_SYMBOLS, keyboard.getMode())
        
        val keys = keyboard.getKeys()
        assertTrue(keys.isNotEmpty())
        
        // Should have symbols
        assertTrue(keys.any { it.label == "@" })
        assertTrue(keys.any { it.label == "#" })
    }
    
    @Test
    fun testToggleShift() {
        assertFalse(keyboard.isShifted())
        
        keyboard.toggleShift()
        assertTrue(keyboard.isShifted())
        
        // Double tap for caps lock
        keyboard.toggleShift()
        assertTrue(keyboard.isShifted())
        
        // Triple tap to turn off
        keyboard.toggleShift()
        assertFalse(keyboard.isShifted())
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
        // Enable caps lock
        keyboard.toggleShift()
        keyboard.toggleShift()
        assertTrue(keyboard.isShifted())
        
        keyboard.resetShift()
        // Caps lock should still be active
        assertTrue(keyboard.isShifted())
    }
    
    @Test
    fun testPasswordMode() {
        keyboard.setPasswordMode(true)
        // Password mode is just a flag, no behavior change in keyboard class
        keyboard.setPasswordMode(false)
    }
    
    @Test
    fun testQwertyKeysHaveRows() {
        val keys = keyboard.getKeys()
        assertTrue(keys.isNotEmpty())
        
        // All keys should have row assigned
        assertTrue(keys.all { it.row >= 0 })
        
        // Should have 4 rows for QWERTY
        val rowCount = keys.map { it.row }.distinct().size
        assertEquals(4, rowCount)
    }
    
    @Test
    fun testKeyWidths() {
        val keys = keyboard.getKeys()
        
        // Space bar should be wider
        val spaceKey = keys.find { it.code == KeyGuardKeyboard.KEYCODE_SPACE }
        assertNotNull(spaceKey)
        assertTrue(spaceKey!!.width > 1f)
        
        // Regular keys should have width 1
        val regularKeys = keys.filter { !it.isModifier && it.code != KeyGuardKeyboard.KEYCODE_SPACE }
        assertTrue(regularKeys.all { it.width == 1f })
    }
    
    @Test
    fun testBackspaceIsRepeatable() {
        val keys = keyboard.getKeys()
        val backspace = keys.find { it.code == KeyGuardKeyboard.KEYCODE_DELETE }
        
        assertNotNull(backspace)
        assertTrue(backspace!!.isRepeatable)
    }
    
    @Test
    fun testShiftIsSticky() {
        val keys = keyboard.getKeys()
        val shift = keys.find { it.code == KeyGuardKeyboard.KEYCODE_SHIFT }
        
        assertNotNull(shift)
        assertTrue(shift!!.isSticky)
        assertTrue(shift.isModifier)
    }
}
