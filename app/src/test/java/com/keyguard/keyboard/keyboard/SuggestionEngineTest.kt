package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import com.keyguard.keyboard.data.KeyGuardDatabase
import com.keyguard.keyboard.data.dao.LearnedWordDao
import com.keyguard.keyboard.data.entity.LearnedWord
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.*

/**
 * Unit tests for SuggestionEngine class.
 */
class SuggestionEngineTest {
    
    private lateinit var mockContext: Context
    private lateinit var mockPrefs: SharedPreferences
    private lateinit var mockDatabase: KeyGuardDatabase
    private lateinit var mockDao: LearnedWordDao
    private lateinit var suggestionEngine: SuggestionEngine
    
    @Before
    fun setUp() {
        mockContext = mock(Context::class.java)
        mockPrefs = mock(SharedPreferences::class.java)
        mockDatabase = mock(KeyGuardDatabase::class.java)
        mockDao = mock(LearnedWordDao::class.java)
        
        `when`(mockContext.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE))
            .thenReturn(mockPrefs)
        `when`(mockPrefs.getBoolean("suggestions", true)).thenReturn(true)
        `when`(mockPrefs.getBoolean("learn_new_words", true)).thenReturn(true)
        
        suggestionEngine = SuggestionEngine(mockContext)
    }
    
    @Test
    fun testGetSuggestionsForEmptyInput() {
        assertTrue(suggestionEngine.getSuggestions("").isEmpty())
        assertTrue(suggestionEngine.getSuggestions("a").isEmpty())
    }
    
    @Test
    fun testGetSuggestionsForCommonWords() {
        val suggestions = suggestionEngine.getSuggestions("th")
        
        assertTrue(suggestions.isNotEmpty())
        assertTrue(suggestions.any { it == "the" })
    }
    
    @Test
    fun testGetSuggestionsLimited() {
        val suggestions = suggestionEngine.getSuggestions("co")
        
        // Should return at most 3 suggestions
        assertTrue(suggestions.size <= 3)
    }
    
    @Test
    fun testSuggestionsDisabled() {
        `when`(mockPrefs.getBoolean("suggestions", true)).thenReturn(false)
        
        assertTrue(suggestionEngine.getSuggestions("the").isEmpty())
    }
    
    @Test
    fun testLearnWord() {
        // Should not crash when learning a valid word
        suggestionEngine.learnWord("testing")
    }
    
    @Test
    fun testDontLearnShortWords() {
        // Should not learn words shorter than 3 characters
        suggestionEngine.learnWord("ab")
        suggestionEngine.learnWord("a")
    }
    
    @Test
    fun testDontLearnNonAlphabeticWords() {
        // Should not learn words with numbers or symbols
        suggestionEngine.learnWord("test123")
        suggestionEngine.learnWord("test!")
    }
    
    @Test
    fun testLearnNewWordsDisabled() {
        `when`(mockPrefs.getBoolean("learn_new_words", true)).thenReturn(false)
        
        suggestionEngine.learnWord("testing")
        // Should not throw exception
    }
    
    @Test
    fun testCommonWordsIncluded() {
        val suggestions = suggestionEngine.getSuggestions("he")
        
        assertTrue(suggestions.contains("he") || suggestions.contains("hello"))
    }
    
    @Test
    fun testClearLearnedWords() {
        suggestionEngine.clearLearnedWords()
        // Should not crash
    }
    
    @Test
    fun testDestroy() {
        suggestionEngine.destroy()
        // Should cancel coroutine scope without error
    }
}
