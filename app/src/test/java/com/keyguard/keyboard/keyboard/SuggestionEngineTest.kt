package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import com.keyguard.keyboard.data.dao.LearnedWordDao
import com.keyguard.keyboard.data.entity.LearnedWord
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.util.concurrent.atomic.AtomicInteger

class SuggestionEngineTest {

    private lateinit var prefs: SharedPreferences

    private class FakeDao(
        private val words: List<LearnedWord> = emptyList(),
        private val delayMs: Long = 0
    ) : LearnedWordDao {
        val reads = AtomicInteger(0)
        val inserts = AtomicInteger(0)

        override suspend fun insert(word: LearnedWord): Long {
            inserts.incrementAndGet()
            return 0
        }

        override suspend fun update(word: LearnedWord) = Unit
        override suspend fun findByWord(word: String): LearnedWord? = null

        override suspend fun getWordsWithPrefix(prefix: String, upperBound: String, limit: Int): List<LearnedWord> {
            reads.incrementAndGet()
            return words.filter { it.word.startsWith(prefix) }.take(limit)
        }

        override fun getAllWordsFlow(): Flow<List<LearnedWord>> = flowOf(emptyList())

        override suspend fun getTopWords(limit: Int): List<LearnedWord> {
            reads.incrementAndGet()
            if (delayMs > 0) Thread.sleep(delayMs)
            return words.take(limit)
        }

        override suspend fun delete(word: LearnedWord) = Unit
        override suspend fun deleteByWord(word: String): Int = 0
        override suspend fun deleteAll() = Unit
        override suspend fun getWordCount(): Int = 0
    }

    @Before
    fun setUp() {
        prefs = mock(SharedPreferences::class.java)
        `when`(prefs.getBoolean(SuggestionEngine.PREF_SUGGESTIONS, true)).thenReturn(true)
        `when`(prefs.getBoolean(SuggestionEngine.PREF_LEARN_NEW_WORDS, true)).thenReturn(true)
    }

    private fun engine(dao: LearnedWordDao) =
        SuggestionEngine(mock(Context::class.java), prefs, { dao })

    @Test
    fun lookupNeverTouchesStorage() {
        val dao = FakeDao()
        val suggestions = engine(dao).suggestionsFor("th")

        assertTrue(suggestions.contains("the"))
        assertEquals("a suggestion must not read the database", 0, dao.reads.get())
    }

    @Test
    fun warmUpReturnsImmediatelyAndLoadsInTheBackground() {
        val dao = FakeDao(listOf(LearnedWord(word = "thistle")), delayMs = 400)
        val engine = engine(dao)

        val started = System.nanoTime()
        engine.warmUp()
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("warmUp blocked for ${elapsedMs}ms", elapsedMs < 50)

        val deadline = System.currentTimeMillis() + 5000
        while (System.currentTimeMillis() < deadline) {
            if (engine.suggestionsFor("th").contains("thistle")) return
            Thread.sleep(25)
        }
        throw AssertionError("learned word never reached the in-memory dictionary")
    }

    @Test
    fun learnedWordsOutrankDictionaryMatches() {
        val dao = FakeDao(listOf(LearnedWord(word = "thistle", frequency = 5)))
        val engine = engine(dao)
        engine.warmUp()

        val deadline = System.currentTimeMillis() + 5000
        var first: String? = null
        while (System.currentTimeMillis() < deadline) {
            first = engine.suggestionsFor("th").firstOrNull()
            if (first == "thistle") break
            Thread.sleep(25)
        }
        assertEquals("thistle", first)
    }

    @Test
    fun learningAWordMakesItSuggestibleStraightAway() {
        val engine = engine(FakeDao())
        engine.learnWord("thistle")

        assertTrue(engine.suggestionsFor("th").contains("thistle"))
    }

    @Test
    fun learningWritesToStorageInTheBackground() {
        val dao = FakeDao()
        engine(dao).learnWord("testing")

        val deadline = System.currentTimeMillis() + 3000
        while (System.currentTimeMillis() < deadline && dao.inserts.get() == 0) {
            Thread.sleep(20)
        }
        assertEquals(1, dao.inserts.get())
    }

    @Test
    fun suggestionsDisabledReturnsNothing() {
        `when`(prefs.getBoolean(SuggestionEngine.PREF_SUGGESTIONS, true)).thenReturn(false)
        assertTrue(engine(FakeDao()).suggestionsFor("th").isEmpty())
    }

    @Test
    fun shortPrefixReturnsNothing() {
        val engine = engine(FakeDao())
        assertTrue(engine.suggestionsFor("").isEmpty())
        assertTrue(engine.suggestionsFor("t").isEmpty())
    }

    @Test
    fun atMostThreeSuggestions() {
        assertTrue(engine(FakeDao()).suggestionsFor("th").size <= 3)
    }

    @Test
    fun learnWordIgnoresShortAndNonAlphabeticInput() {
        val dao = FakeDao()
        val engine = engine(dao)
        engine.learnWord("ab")
        engine.learnWord("hello1")
        engine.learnWord("   ")
        Thread.sleep(300)
        assertEquals(0, dao.inserts.get())
    }

    @Test
    fun learnWordIsSkippedWhenDisabled() {
        `when`(prefs.getBoolean(SuggestionEngine.PREF_LEARN_NEW_WORDS, true)).thenReturn(false)
        val dao = FakeDao()
        engine(dao).learnWord("testing")
        Thread.sleep(300)
        assertEquals(0, dao.inserts.get())
    }

    @Test
    fun clearingRemovesLearnedWords() {
        val engine = engine(FakeDao())
        engine.learnWord("thistle")
        assertTrue(engine.suggestionsFor("th").contains("thistle"))

        engine.clearLearnedWords()
        assertTrue(engine.suggestionsFor("th").none { it == "thistle" })
    }
}
