package com.keyguard.keyboard.data

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.keyguard.keyboard.data.entity.LearnedWord
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * Proves the suggestion query is indexed and that learning a word twice
 * updates the row instead of adding a duplicate.
 */
@RunWith(RobolectricTestRunner::class)
class LearnedWordIndexTest {

    private lateinit var db: KeyGuardDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            KeyGuardDatabase::class.java
        ).allowMainThreadQueries().build()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun wordColumnHasAUniqueIndex() {
        val cursor = db.openHelper.readableDatabase.query("PRAGMA index_list('learned_words')")
        val names = mutableListOf<String>()
        val unique = mutableListOf<Int>()
        cursor.use {
            while (it.moveToNext()) {
                names.add(it.getString(it.getColumnIndexOrThrow("name")))
                unique.add(it.getInt(it.getColumnIndexOrThrow("unique")))
            }
        }
        val index = names.indexOf("index_learned_words_word")
        assertTrue("expected index_learned_words_word, found $names", index >= 0)
        assertEquals("word index must be unique", 1, unique[index])
    }

    @Test
    fun prefixQueryUsesTheIndex() {
        val plan = mutableListOf<String>()
        val sql = "EXPLAIN QUERY PLAN " +
            "SELECT * FROM learned_words " +
            "WHERE word >= 'th' AND word < 'th' || char(65535) " +
            "ORDER BY frequency DESC, lastUsedTimestamp DESC LIMIT 5"
        db.openHelper.readableDatabase.query(sql).use { cursor ->
            while (cursor.moveToNext()) {
                plan.add(cursor.getString(cursor.getColumnIndexOrThrow("detail")))
            }
        }
        val joined = plan.joinToString(" | ")
        assertTrue("query plan was: $joined", joined.contains("index_learned_words_word"))
    }

    @Test
    fun prefixLookupReturnsCompletions() = runBlocking {
        val dao = db.learnedWordDao()
        dao.insertOrIncrement("hello")
        dao.insertOrIncrement("help")
        dao.insertOrIncrement("world")

        val matches = dao.getWordsWithPrefix("hel").map { it.word }
        assertEquals(listOf("hello", "help").sorted(), matches.sorted())
    }

    @Test
    fun learningTheSameWordTwiceIncrementsFrequency() = runBlocking {
        val dao = db.learnedWordDao()
        dao.insertOrIncrement("testing")
        dao.insertOrIncrement("testing")

        assertEquals(1, dao.getWordCount())
        assertEquals(2, dao.findByWord("testing")!!.frequency)
    }

    @Test
    fun learningIsCaseInsensitive() = runBlocking {
        val dao = db.learnedWordDao()
        dao.insertOrIncrement("Testing")
        dao.insertOrIncrement("testing")
        assertEquals(1, dao.getWordCount())
    }

    @Test
    fun learnedWordsRankAboveRarerOnes() = runBlocking {
        val dao = db.learnedWordDao()
        dao.insertOrIncrement("then")
        dao.insertOrIncrement("theatre")
        dao.insertOrIncrement("theatre")

        val first = dao.getWordsWithPrefix("the", limit = 1).first()
        assertEquals("theatre", first.word)
    }

    @Test
    fun unknownPrefixReturnsNothing() = runBlocking {
        val dao = db.learnedWordDao()
        dao.insertOrIncrement("hello")
        assertTrue(dao.getWordsWithPrefix("zzz").isEmpty())
    }

    @Test
    fun entityRejectsBlankWords() {
        val threw = try {
            LearnedWord(word = " ")
            false
        } catch (e: IllegalArgumentException) {
            true
        }
        assertTrue(threw)
    }
}
