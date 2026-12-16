package com.keyguard.keyboard.data.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Represents a word learned by the keyboard from user input.
 * Used for personalized word suggestions and autocomplete.
 *
 * [word] carries a unique index. Before this, every suggestion ran a full
 * table scan on an unindexed column, on the path that feeds the keyboard.
 */
@Entity(
    tableName = "learned_words",
    indices = [Index(value = ["word"], unique = true)]
)
data class LearnedWord(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    /** The learned word, stored lowercase */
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
