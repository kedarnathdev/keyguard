package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import com.keyguard.keyboard.data.KeyGuardDatabase
import com.keyguard.keyboard.data.dao.LearnedWordDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Suggestion engine for word autocomplete and predictions.
 *
 * Learned words are held in memory so a suggestion never waits on the
 * database. The dictionary is loaded once in the background by [warmUp] and
 * kept current by [learnWord]; a lookup on the typing path is a scan of an
 * in-memory map, which is what lets the suggestion bar update on every
 * keystroke without flickering or stalling.
 */
class SuggestionEngine(
    private val context: Context,
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    private val daoProvider: () -> LearnedWordDao = {
        KeyGuardDatabase.getDatabase(context.applicationContext).learnedWordDao()
    }
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var learned: Map<String, Int> = emptyMap()

    /** Learned words in sorted order, so a prefix is a binary search, not a scan. */
    @Volatile
    private var learnedKeys: List<String> = emptyList()

    @Volatile
    private var warmedUp = false

    @Volatile
    private var cachedDao: LearnedWordDao? = null

    private fun dao(): LearnedWordDao =
        cachedDao ?: daoProvider().also { cachedDao = it }

    /**
     * Load the learned dictionary into memory. Returns immediately; the read
     * happens on Dispatchers.IO. Safe to call more than once.
     */
    fun warmUp() {
        if (warmedUp) return
        warmedUp = true
        scope.launch {
            val words = try {
                dao().getTopWords(CACHE_SIZE)
            } catch (e: Exception) {
                emptyList()
            }
            val map = words.associate { it.word.lowercase() to it.frequency }
            learned = map
            learnedKeys = map.keys.sorted()
        }
    }

    /** True once the learned dictionary has been read from storage. */
    fun isWarm(): Boolean = learned.isNotEmpty() || warmedUp

    /**
     * Suggestions for [prefix]. Never touches storage, so it is safe to call
     * from the main thread on every keystroke.
     */
    fun suggestionsFor(prefix: String): List<String> {
        if (prefix.length < MIN_PREFIX_LENGTH || !isSuggestionsEnabled()) {
            return emptyList()
        }

        val lower = prefix.lowercase()
        val sorted = learnedKeys
        val frequencies = learned

        // Binary search to the first word at or after the prefix, then walk the
        // contiguous run of completions. A full scan of the dictionary sorted on
        // every keystroke was the most expensive thing on the typing path.
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid] < lower) low = mid + 1 else high = mid
        }

        var matches: MutableList<String>? = null
        var index = low
        while (index < sorted.size) {
            val candidate = sorted[index]
            if (!candidate.startsWith(lower)) break
            if (candidate.length > lower.length) {
                (matches ?: ArrayList<String>(MAX_SUGGESTIONS).also { matches = it }).add(candidate)
            }
            index++
        }

        val fromLearned = matches
            ?.sortedWith(compareByDescending<String> { frequencies[it] ?: 0 }.thenBy { it })
            ?.take(MAX_SUGGESTIONS)
            ?: emptyList()

        return BuiltInDictionary.merge(fromLearned, prefix, MAX_SUGGESTIONS)
    }

    /**
     * Learn a word. The in-memory dictionary is updated immediately so the
     * word can be suggested straight away; the write to storage happens on
     * Dispatchers.IO.
     */
    fun learnWord(word: String) {
        if (!isLearnNewWordsEnabled() || word.isBlank() || word.length < MIN_LEARN_LENGTH) {
            return
        }
        if (!word.all { it.isLetter() }) {
            return
        }

        val lower = word.lowercase()
        learned = learned + (lower to ((learned[lower] ?: 0) + 1))
        learnedKeys = insertSorted(learnedKeys, lower)

        scope.launch {
            try {
                dao().insertOrIncrement(lower)
            } catch (e: Exception) {
                // Never disrupt typing because of a storage failure.
            }
        }
    }

    fun isSuggestionsEnabled(): Boolean = prefs.getBoolean(PREF_SUGGESTIONS, true)

    fun isLearnNewWordsEnabled(): Boolean = prefs.getBoolean(PREF_LEARN_NEW_WORDS, true)

    private fun insertSorted(sorted: List<String>, word: String): List<String> {
        if (sorted.isEmpty()) return listOf(word)
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid] < word) low = mid + 1 else high = mid
        }
        if (low < sorted.size && sorted[low] == word) return sorted
        val out = ArrayList<String>(sorted.size + 1)
        out.addAll(sorted.subList(0, low))
        out.add(word)
        out.addAll(sorted.subList(low, sorted.size))
        return out
    }

    fun clearLearnedWords() {
        learned = emptyMap()
        learnedKeys = emptyList()
        scope.launch {
            try {
                dao().deleteAll()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun destroy() {
        scope.cancel()
    }

    companion object {
        const val PREFS_NAME = "keyguard_prefs"
        const val PREF_SUGGESTIONS = "suggestions"
        const val PREF_LEARN_NEW_WORDS = "learn_new_words"

        private const val MIN_PREFIX_LENGTH = 2
        private const val MIN_LEARN_LENGTH = 3
        private const val MAX_SUGGESTIONS = 3
        private const val CACHE_SIZE = 2000
    }
}
