package com.keyguard.keyboard.data.dao

import androidx.room.*
import com.keyguard.keyboard.data.entity.LearnedWord
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for learned words.
 * Provides CRUD operations and query methods for word suggestions.
 */
@Dao
interface LearnedWordDao {
    
    /**
     * Insert a new learned word or update if exists.
     * If word exists, increments frequency by 1.
     */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(word: LearnedWord): Long
    
    @Update
    suspend fun update(word: LearnedWord)
    
    /**
     * Insert or update a word, incrementing its frequency.
     */
    @Transaction
    suspend fun insertOrIncrement(wordText: String) {
        val existing = findByWord(wordText)
        if (existing != null) {
            existing.frequency++
            existing.lastUsedTimestamp = System.currentTimeMillis()
            update(existing)
        } else {
            insert(LearnedWord(word = wordText.lowercase()))
        }
    }
    
    /**
     * Find a word by its exact text.
     */
    @Query("SELECT * FROM learned_words WHERE word = :word LIMIT 1")
    suspend fun findByWord(word: String): LearnedWord?
    
    /**
     * Get all words starting with the given prefix, ordered by frequency.
     * Used for autocomplete suggestions.
     */
    @Query("""
        SELECT * FROM learned_words 
        WHERE word LIKE :prefix || '%'
        ORDER BY frequency DESC, lastUsedTimestamp DESC
        LIMIT :limit
    """)
    suspend fun getWordsWithPrefix(prefix: String, limit: Int = 10): List<LearnedWord>
    
    /**
     * Get all learned words ordered by frequency.
     */
    @Query("SELECT * FROM learned_words ORDER BY frequency DESC")
    fun getAllWordsFlow(): Flow<List<LearnedWord>>
    
    /**
     * Get top N most frequently used words.
     */
    @Query("SELECT * FROM learned_words ORDER BY frequency DESC LIMIT :limit")
    suspend fun getTopWords(limit: Int = 100): List<LearnedWord>
    
    /**
     * Delete a specific word.
     */
    @Delete
    suspend fun delete(word: LearnedWord)
    
    /**
     * Delete a word by its text.
     */
    @Query("DELETE FROM learned_words WHERE word = :word")
    suspend fun deleteByWord(word: String): Int
    
    /**
     * Clear all learned words.
     */
    @Query("DELETE FROM learned_words")
    suspend fun deleteAll()
    
    /**
     * Get total count of learned words.
     */
    @Query("SELECT COUNT(*) FROM learned_words")
    suspend fun getWordCount(): Int
}
