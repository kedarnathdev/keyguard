package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences

/**
 * Autocorrect engine for fixing common typing mistakes.
 * Uses edit distance algorithm and common misspellings database.
 */
class AutocorrectEngine(private val context: Context) {
    
    private val prefs: SharedPreferences = context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
    
    // Common misspellings map
    private val commonMisspellings = mapOf(
        "teh" to "the",
        "adn" to "and",
        "taht" to "that",
        "thsi" to "this",
        "si" to "is",
        "ot" to "to",
        "fo" to "of",
        "ni" to "in",
        "ti" to "it",
        "yu" to "you",
        "yuor" to "your",
        "dont" to "don't",
        "wont" to "won't",
        "cant" to "can't",
        "didnt" to "didn't",
        "doesnt" to "doesn't",
        "isnt" to "isn't",
        "wasnt" to "wasn't",
        "arent" to "aren't",
        "thier" to "their",
        "recieve" to "receive",
        "occured" to "occurred",
        "untill" to "until",
        "seperate" to "separate",
        "definately" to "definitely",
        "accomodate" to "accommodate",
        "occurence" to "occurrence",
        "wierd" to "weird",
        "freind" to "friend",
        "beleive" to "believe",
        "neccessary" to "necessary"
    )
    
    /**
     * Check if a word should be autocorrected.
     * Returns the corrected word, or null if no correction needed.
     */
    fun getCorrection(word: String): String? {
        if (!isAutocorrectEnabled() || word.isBlank()) {
            return null
        }
        
        val lowercaseWord = word.lowercase()
        
        // Check common misspellings first
        commonMisspellings[lowercaseWord]?.let { correction ->
            return preserveCapitalization(word, correction)
        }
        
        return null
    }
    
    /**
     * Check if autocorrect is enabled in settings.
     */
    private fun isAutocorrectEnabled(): Boolean {
        return prefs.getBoolean("autocorrect", true)
    }
    
    /**
     * Preserve the original word's capitalization in the correction.
     */
    private fun preserveCapitalization(original: String, correction: String): String {
        return when {
            original.all { it.isUpperCase() } -> correction.uppercase()
            original.first().isUpperCase() -> correction.replaceFirstChar { it.uppercase() }
            else -> correction
        }
    }
    
    /**
     * Calculate Levenshtein edit distance between two strings.
     * Used to find similar words.
     */
    fun editDistance(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }
        
        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j
        
        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,      // deletion
                    dp[i][j - 1] + 1,      // insertion
                    dp[i - 1][j - 1] + cost // substitution
                )
            }
        }
        
        return dp[s1.length][s2.length]
    }
}
