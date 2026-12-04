package com.keyguard.keyboard.data.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/**
 * Represents a word learned by the keyboard from user input.
 * Used for personalized word suggestions and autocomplete.
 */
@Entity(tableName = "learned_words")
data class LearnedWord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    
    /** The learned word */
    val word: String,
    
    /** Frequency of use - higher means more commonly used */
    var frequency: Int = 1,
    
    /** Timestamp when word was last used */
    var lastUsedTimestamp: Long = System.currentTimeMillis()
) {
    init {
        require(word.isNotBlank()) { "Word cannot be blank" }
        require(frequency >= 0) { "Frequency must be non-negative" }
    }
}
