package com.keyguard.keyboard.data.dao

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.keyguard.keyboard.data.entity.LearnedWord
import kotlinx.coroutines.flow.Flow

/**
 * Data Access Object for learned words.
 * Provides CRUD operations and query methods for word suggestions.
 */
@Dao
interface LearnedWordDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(word: LearnedWord): Long

    @Update
    suspend fun update(word: LearnedWord)

    /**
     * Insert or update a word, incrementing its frequency.
     */
    @Transaction
    suspend fun insertOrIncrement(wordText: String) {
        val word = wordText.lowercase()
        val existing = findByWord(word)
        if (existing != null) {
            existing.frequency++
            existing.lastUsedTimestamp = System.currentTimeMillis()
            update(existing)
        } else {
            insert(LearnedWord(word = word))
        }
    }

    /**
     * Find a word by its exact text. Uses the unique index on `word`.
     */
    @Query("SELECT * FROM learned_words WHERE word = :word LIMIT 1")
    suspend fun findByWord(word: String): LearnedWord?

    /**
     * Get words starting with [prefix], most used first.
     *
     * Expressed as a range on `word` rather than `LIKE :prefix || '%'` so
     * SQLite can walk the index instead of scanning the table. Words are
     * stored lowercase, and [upperBound] is a code point above any letter, so
     * `word >= prefix AND word < prefix + upperBound` covers every completion.
     */
    @Query(
        """
        SELECT * FROM learned_words
        WHERE word >= :prefix AND word < :prefix || :upperBound
        ORDER BY frequency DESC, lastUsedTimestamp DESC
        LIMIT :limit
        """
    )
    suspend fun getWordsWithPrefix(
        prefix: String,
        upperBound: String = "\uFFFF",
        limit: Int = 10
    ): List<LearnedWord>

    @Query("SELECT * FROM learned_words ORDER BY frequency DESC")
    fun getAllWordsFlow(): Flow<List<LearnedWord>>

    @Query("SELECT * FROM learned_words ORDER BY frequency DESC LIMIT :limit")
    suspend fun getTopWords(limit: Int = 100): List<LearnedWord>

    @Delete
    suspend fun delete(word: LearnedWord)

    @Query("DELETE FROM learned_words WHERE word = :word")
    suspend fun deleteByWord(word: String): Int

    @Query("DELETE FROM learned_words")
    suspend fun deleteAll()

    @Query("SELECT COUNT(*) FROM learned_words")
    suspend fun getWordCount(): Int
}
