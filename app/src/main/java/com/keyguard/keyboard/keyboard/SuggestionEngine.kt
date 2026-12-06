package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import com.keyguard.keyboard.data.KeyGuardDatabase
import com.keyguard.keyboard.data.entity.LearnedWord
import kotlinx.coroutines.*

/**
 * Suggestion engine for word autocomplete and predictions.
 * Uses learned words database and built-in dictionary.
 */
class SuggestionEngine(private val context: Context) {
    
    private val database: KeyGuardDatabase = KeyGuardDatabase.getDatabase(context)
    private val learnedWordDao = database.learnedWordDao()
    
    private val prefs: SharedPreferences = context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
    
    private val coroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    
    // Built-in common English words for basic suggestions
    private val commonWords = setOf(
        "the", "be", "to", "of", "and", "a", "in", "that", "have", "i",
        "it", "for", "not", "on", "with", "he", "as", "you", "do", "at",
        "this", "but", "his", "by", "from", "they", "we", "say", "her", "she",
        "or", "an", "will", "my", "one", "all", "would", "there", "their", "what",
        "so", "up", "out", "if", "about", "who", "get", "which", "go", "me",
        "when", "make", "can", "like", "time", "no", "just", "him", "know", "take",
        "people", "into", "year", "your", "good", "some", "could", "them", "see", "other",
        "than", "then", "now", "look", "only", "come", "its", "over", "think", "also",
        "back", "after", "use", "two", "how", "our", "work", "first", "well", "way",
        "even", "new", "want", "because", "any", "these", "give", "day", "most", "us",
        "is", "are", "was", "were", "been", "being", "has", "had", "having",
        "hello", "hi", "thanks", "thank", "you", "please", "sorry", "ok", "okay",
        "yes", "no", "maybe", "sure", "right", "wrong", "good", "bad", "great", "nice"
    )
    
    /**
     * Get word suggestions based on current text input.
     * Returns up to 3 suggestions.
     */
    fun getSuggestions(currentWord: String): List<String> {
        if (currentWord.isBlank() || currentWord.length < 2) {
            return emptyList()
        }
        
        if (!isSuggestionsEnabled()) {
            return emptyList()
        }
        
        val suggestions = mutableListOf<String>()
        val prefix = currentWord.lowercase()
        
        // Get learned words first (higher priority)
        try {
            // Use runBlocking with a timeout to avoid ANR
            val learnedWords = runBlocking {
                try {
                    withTimeout(100) {
                        learnedWordDao.getWordsWithPrefix(prefix, 5)
                    }
                } catch (e: Exception) {
                    emptyList()
                }
            }
            suggestions.addAll(learnedWords.map { it.word })
        } catch (e: Exception) {
            // Database might not be ready, continue with common words
        }
        
        // Add common words that match
        val commonMatches = commonWords
            .filter { it.startsWith(prefix) && it !in suggestions }
            .take(3)
        suggestions.addAll(commonMatches)
        
        return suggestions.distinct().take(3)
    }
    
    /**
     * Learn a new word from user input.
     * Adds to learned words database for future suggestions.
     */
    fun learnWord(word: String) {
        if (!isLearnNewWordsEnabled() || word.isBlank() || word.length < 3) {
            return
        }
        
        // Only learn alphabetic words
        if (!word.all { it.isLetter() }) {
            return
        }
        
        coroutineScope.launch {
            try {
                learnedWordDao.insertOrIncrement(word)
            } catch (e: Exception) {
                // Silently fail - don't disrupt user typing
            }
        }
    }
    
    /**
     * Check if suggestions are enabled in settings.
     */
    private fun isSuggestionsEnabled(): Boolean {
        return prefs.getBoolean("suggestions", true)
    }
    
    /**
     * Check if learning new words is enabled.
     */
    private fun isLearnNewWordsEnabled(): Boolean {
        return prefs.getBoolean("learn_new_words", true)
    }
    
    /**
     * Clear all learned words.
     */
    fun clearLearnedWords() {
        coroutineScope.launch {
            learnedWordDao.deleteAll()
        }
    }
    
    /**
     * Cleanup coroutine scope when destroyed.
     */
    fun destroy() {
        coroutineScope.cancel()
    }
}
