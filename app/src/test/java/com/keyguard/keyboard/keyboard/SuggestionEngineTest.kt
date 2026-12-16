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
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class SuggestionEngineTest {

    private lateinit var prefs: SharedPreferences

    /** Slow in-memory DAO: proves the lookup does not run on the calling thread. */
    private class FakeDao(
        private val words: List<LearnedWord> = emptyList(),
        private val delayMs: Long = 0
    ) : LearnedWordDao {
        val queries = AtomicInteger(0)
        val inserts = AtomicInteger(0)

        override suspend fun insert(word: LearnedWord): Long {
            inserts.incrementAndGet()
            return 0
        }
        override suspend fun update(word: LearnedWord) = Unit
        override suspend fun findByWord(word: String): LearnedWord? = null
        override suspend fun getWordsWithPrefix(prefix: String, upperBound: String, limit: Int): List<LearnedWord> {
            queries.incrementAndGet()
            if (delayMs > 0) Thread.sleep(delayMs)
            return words.filter { it.word.startsWith(prefix) }.take(limit)
        }
        override fun getAllWordsFlow(): Flow<List<LearnedWord>> = flowOf(emptyList())
        override suspend fun getTopWords(limit: Int): List<LearnedWord> = emptyList()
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

    private fun engine(dao: LearnedWordDao, deliver: ((() -> Unit) -> Unit)? = null) =
        SuggestionEngine(mock(Context::class.java), prefs, { dao }, deliver)

    @Test
    fun emptyOrShortPrefixReturnsNothing() {
        val engine = engine(FakeDao())
        var result: List<String>? = null
        engine.requestSuggestions("", { result = it })
        assertTrue(result!!.isEmpty())
        engine.requestSuggestions("a", { result = it })
        assertTrue(result!!.isEmpty())
    }

    @Test
    fun suggestionsDisabledReturnsNothing() {
        `when`(prefs.getBoolean(SuggestionEngine.PREF_SUGGESTIONS, true)).thenReturn(false)
        val engine = engine(FakeDao())
        var result: List<String>? = null
        engine.requestSuggestions("th", { result = it })
        assertTrue(result!!.isEmpty())
    }

    @Test
    fun dictionaryMatchesArriveSynchronously() {
        val engine = engine(FakeDao())
        var result: List<String>? = null
        engine.requestSuggestions("th", { result = it })
        assertTrue(result!!.contains("the"))
    }

    @Test
    fun learnedWordsAreMergedInLater() {
        val dao = FakeDao(listOf(LearnedWord(word = "thistle")))
        val engine = engine(dao, deliver = { it() })
        val latch = CountDownLatch(1)
        val last = AtomicReference<List<String>>(emptyList())

        engine.requestSuggestions("th") {
            last.set(it)
            if (it.contains("thistle")) latch.countDown()
        }

        assertTrue("learned word never arrived", latch.await(5, TimeUnit.SECONDS))
        assertEquals("thistle", last.get().first())
        assertTrue(last.get().size <= 3)
    }

    @Test
    fun slowDatabaseDoesNotBlockTheCaller() {
        val dao = FakeDao(listOf(LearnedWord(word = "theatre")), delayMs = 800)
        val engine = engine(dao, deliver = { it() })
        val latch = CountDownLatch(1)

        val started = System.nanoTime()
        engine.requestSuggestions("th") { if (it.contains("theatre")) latch.countDown() }
        val elapsedMs = (System.nanoTime() - started) / 1_000_000

        assertTrue("requestSuggestions blocked for ${elapsedMs}ms", elapsedMs < 150)
        assertTrue("database result never arrived", latch.await(5, TimeUnit.SECONDS))
    }

    @Test
    fun newerRequestSupersedesAnOlderOne() {
        val dao = FakeDao(listOf(LearnedWord(word = "theatre")), delayMs = 300)
        val engine = engine(dao, deliver = { it() })
        val stale = AtomicInteger(0)
        val fresh = CountDownLatch(1)

        engine.requestSuggestions("th") { if (it.contains("theatre")) stale.incrementAndGet() }
        Thread.sleep(50)
        engine.requestSuggestions("th") { if (it.contains("theatre")) fresh.countDown() }

        assertTrue(fresh.await(5, TimeUnit.SECONDS))
        Thread.sleep(700)
        assertEquals("a superseded request still delivered results", 0, stale.get())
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
}
