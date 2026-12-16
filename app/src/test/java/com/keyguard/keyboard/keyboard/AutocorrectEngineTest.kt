package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.*

/**
 * Unit tests for AutocorrectEngine class.
 */
class AutocorrectEngineTest {
    
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var autocorrectEngine: AutocorrectEngine
    
    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        
        `when`(mockContext.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE))
            .thenReturn(mockPrefs)
        `when`(mockPrefs.getBoolean("autocorrect", true)).thenReturn(true)
        
        // A word list with the everyday words these tests type, since a mock
        // Context has no resources to read the shipped list from.
        val words = WordList.fromLines(
            BuiltInDictionary.words.toList() +
                listOf("world", "hello", "because", "separate", "received", "the", "and", "that")
        )
        autocorrectEngine = AutocorrectEngine(mockContext, words)
    }
    
    @Test
    fun testCommonMisspellingCorrection() {
        assertEquals("the", autocorrectEngine.getCorrection("teh"))
        assertEquals("and", autocorrectEngine.getCorrection("adn"))
        assertEquals("that", autocorrectEngine.getCorrection("taht"))
    }
    
    @Test
    fun testNoCorrectionNeeded() {
        assertNull(autocorrectEngine.getCorrection("the"))
        assertNull(autocorrectEngine.getCorrection("hello"))
        assertNull(autocorrectEngine.getCorrection("world"))
    }
    
    @Test
    fun testCapitalizationPreserved() {
        assertEquals("The", autocorrectEngine.getCorrection("Teh"))
        assertEquals("THE", autocorrectEngine.getCorrection("TEH"))
        assertEquals("And", autocorrectEngine.getCorrection("Adn"))
    }
    
    @Test
    fun testAutocorrectDisabled() {
        `when`(mockPrefs.getBoolean("autocorrect", true)).thenReturn(false)
        
        assertNull(autocorrectEngine.getCorrection("teh"))
        assertNull(autocorrectEngine.getCorrection("adn"))
    }
    
    @Test
    fun testEmptyWord() {
        assertNull(autocorrectEngine.getCorrection(""))
        assertNull(autocorrectEngine.getCorrection(" "))
    }
    
    @Test
    fun testEditDistance() {
        assertEquals(0, autocorrectEngine.editDistance("hello", "hello"))
        assertEquals(1, autocorrectEngine.editDistance("hello", "helo"))
        assertEquals(1, autocorrectEngine.editDistance("hello", "hellp"))
        assertEquals(2, autocorrectEngine.editDistance("hello", "help"))
        assertEquals(3, autocorrectEngine.editDistance("kitten", "sitting"))
    }
    
    @Test
    fun testEditDistanceWithDifferentLengths() {
        assertEquals(3, autocorrectEngine.editDistance("abc", "abcdef"))
        assertEquals(3, autocorrectEngine.editDistance("abcdef", "abc"))
    }
    
    @Test
    fun testContractionCorrections() {
        assertEquals("don't", autocorrectEngine.getCorrection("dont"))
        assertEquals("won't", autocorrectEngine.getCorrection("wont"))
        assertEquals("can't", autocorrectEngine.getCorrection("cant"))
    }
    
    @Test
    fun testCommonlyMisspelledWords() {
        assertEquals("receive", autocorrectEngine.getCorrection("recieve"))
        assertEquals("separate", autocorrectEngine.getCorrection("seperate"))
        assertEquals("definitely", autocorrectEngine.getCorrection("definately"))
    }
}
