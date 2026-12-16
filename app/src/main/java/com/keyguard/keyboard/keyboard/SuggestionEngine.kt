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
import org.json.JSONObject

/**
 * Suggestion engine: word completions while typing, and next-word predictions
 * once a word is finished.
 *
 * Two sources feed it. The shipped word list in `res/raw/wordlist_en.txt`
 * (ten thousand common English words, most common first) supplies what most
 * people type; the learned-word table supplies names and jargon the list has
 * never seen. Everything is ranked by how common a word is, so "the" beats
 * "theremin" for the prefix "the" instead of the alphabetical accident the old
 * engine produced.
 *
 * Next-word prediction uses bigrams: what followed a given word in this
 * person's own typing, backed by a small set of common pairs for a fresh
 * install.
 *
 * Learned words and bigrams live in memory so a suggestion never waits on
 * storage. A lookup on the typing path is a binary search plus a bounded scan.
 */
class SuggestionEngine(
    private val context: Context,
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    private val daoProvider: () -> LearnedWordDao = {
        KeyGuardDatabase.getDatabase(context.applicationContext).learnedWordDao()
    },
    wordList: WordList? = null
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

    /** Bigrams this person has typed: previous word to (next word to count). */
    @Volatile
    private var bigrams: Map<String, Map<String, Int>> = emptyMap()

    private val words: WordList by lazy { wordList ?: WordList.get(context) }

    private fun dao(): LearnedWordDao =
        cachedDao ?: daoProvider().also { cachedDao = it }

    /**
     * Load learned words and bigrams into memory. Returns immediately; the read
     * happens on Dispatchers.IO. Safe to call more than once.
     */
    fun warmUp() {
        if (warmedUp) return
        warmedUp = true
        bigrams = readBigrams()
        scope.launch {
            // Touch the word list off the main thread so the first keystroke
            // after a restart does not pay for parsing it.
            words.size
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
     * Suggestions for what is being typed now. Never touches storage, so it is
     * safe to call from the main thread on every keystroke.
     *
     * With a partial word this completes it; with an empty field it predicts
     * the next word from [previousWord].
     */
    fun suggestionsFor(prefix: String, previousWord: String = ""): List<String> {
        if (!isSuggestionsEnabled()) return emptyList()

        val lower = prefix.lowercase()
        if (lower.isEmpty()) {
            return nextWords(previousWord, MAX_SUGGESTIONS)
        }
        if (lower.length < MIN_PREFIX_LENGTH) return emptyList()

        val ranked = LinkedHashMap<String, Int>()

        // Learned words first: what this person actually writes beats the
        // shipped list on a tie.
        val frequencies = learned
        for (candidate in completionsIn(learnedKeys, lower)) {
            ranked[candidate] = SCORE_LEARNED_BASE + (frequencies[candidate] ?: 0)
        }

        // Then the shipped list, scored by how common the word is.
        for (candidate in words.completions(lower, MAX_SUGGESTIONS * 4, exclude = lower)) {
            if (ranked.containsKey(candidate)) continue
            ranked[candidate] = SCORE_DICTIONARY_BASE - words.rankOf(candidate)
        }

        // Only when the completions are thin, look for a near miss: this is
        // what offers "the" while you have typed "thw". Running it on every
        // keystroke would scan the whole list for no gain.
        if (ranked.size < MIN_PREFIX_CANDIDATES) {
            for (candidate in words.nearby(lower, maxDistance = 1, limit = MAX_SUGGESTIONS, exclude = lower)) {
                if (ranked.containsKey(candidate)) continue
                if (words.rankOf(candidate) > FUZZY_RANK_LIMIT) continue
                ranked[candidate] = SCORE_FUZZY_BASE - words.rankOf(candidate)
            }
        }

        return ranked.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(MAX_SUGGESTIONS)
    }

    /**
     * Words likely to follow [previousWord], most likely first.
     *
     * This person's own bigrams win over the shipped defaults, which is what
     * makes "see" offer "you" and a colleague's name offer whatever they
     * usually say after it.
     */
    fun nextWords(previousWord: String, limit: Int = MAX_SUGGESTIONS): List<String> {
        if (limit <= 0 || !isSuggestionsEnabled()) return emptyList()
        val previous = previousWord.lowercase().trim()
        if (previous.isEmpty()) return emptyList()

        val scored = LinkedHashMap<String, Int>()
        bigrams[previous]?.forEach { (next, count) ->
            scored[next] = SCORE_LEARNED_BASE + count * 10
        }
        SEED_BIGRAMS[previous]?.forEachIndexed { index, next ->
            if (!scored.containsKey(next)) scored[next] = SCORE_DICTIONARY_BASE - index
        }

        return scored.entries
            .sortedByDescending { it.value }
            .map { it.key }
            .take(limit)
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

    /**
     * Record that [next] followed [previous]. Bigrams are what turn the
     * suggestion bar from a word completer into a next-word predictor.
     */
    fun learnBigram(previous: String, next: String) {
        if (!isLearnNewWordsEnabled()) return
        val prev = previous.lowercase().trim()
        val following = next.lowercase().trim()
        if (prev.isEmpty() || following.isEmpty()) return
        if (!prev.all { it.isLetterOrDigit() } || !following.all { it.isLetterOrDigit() }) return

        val existing = bigrams[prev].orEmpty()
        val updated = existing + (following to ((existing[following] ?: 0) + 1))
        bigrams = bigrams + (prev to updated)
        persistBigrams()
    }

    fun isSuggestionsEnabled(): Boolean = prefs.getBoolean(PREF_SUGGESTIONS, true)

    fun isLearnNewWordsEnabled(): Boolean = prefs.getBoolean(PREF_LEARN_NEW_WORDS, true)

    /** Forget learned words and bigrams. Used from Settings. */
    fun clearLearnedWords() {
        learned = emptyMap()
        learnedKeys = emptyList()
        bigrams = emptyMap()
        persistBigrams()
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

    private fun completionsIn(sorted: List<String>, prefix: String): List<String> {
        if (sorted.isEmpty()) return emptyList()
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid] < prefix) low = mid + 1 else high = mid
        }

        val matches = ArrayList<String>(MAX_SUGGESTIONS * 4)
        var index = low
        while (index < sorted.size) {
            val candidate = sorted[index]
            if (!candidate.startsWith(prefix)) break
            if (candidate.length > prefix.length) matches.add(candidate)
            index++
        }
        return matches
    }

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

    private fun readBigrams(): Map<String, Map<String, Int>> {
        val raw = prefs.getString(PREF_BIGRAMS, null) ?: return emptyMap()
        return try {
            val root = JSONObject(raw)
            val out = HashMap<String, Map<String, Int>>()
            for (previous in root.keys()) {
                val inner = root.optJSONObject(previous) ?: continue
                val counts = HashMap<String, Int>()
                for (next in inner.keys()) {
                    val count = inner.optInt(next, 0)
                    if (count > 0) counts[next] = count
                }
                if (counts.isNotEmpty()) out[previous] = counts
            }
            out
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun persistBigrams() {
        val snapshot = bigrams
        scope.launch {
            try {
                val root = JSONObject()
                for ((previous, counts) in snapshot.entries.take(MAX_BIGRAM_PAIRS)) {
                    val inner = JSONObject()
                    counts.entries
                        .sortedByDescending { it.value }
                        .take(MAX_NEXT_WORDS)
                        .forEach { (next, count) -> inner.put(next, count) }
                    root.put(previous, inner)
                }
                prefs.edit().putString(PREF_BIGRAMS, root.toString()).apply()
            } catch (e: Exception) {
                // A full disk must not interrupt typing.
            }
        }
    }

    companion object {
        const val PREFS_NAME = "keyguard_prefs"
        const val PREF_SUGGESTIONS = "suggestions"
        const val PREF_LEARN_NEW_WORDS = "learn_new_words"
        const val PREF_BIGRAMS = "bigrams"

        private const val MIN_PREFIX_LENGTH = 2
        private const val MIN_LEARN_LENGTH = 3
        private const val MAX_SUGGESTIONS = 3
        private const val CACHE_SIZE = 2000
        private const val MIN_PREFIX_CANDIDATES = 2
        private const val FUZZY_RANK_LIMIT = 2500
        private const val MAX_BIGRAM_PAIRS = 400
        private const val MAX_NEXT_WORDS = 6

        private const val SCORE_LEARNED_BASE = 1_000_000
        private const val SCORE_DICTIONARY_BASE = 500_000
        private const val SCORE_FUZZY_BASE = 100_000

        /**
         * Common word pairs, so a fresh install predicts something sensible
         * before it has watched anyone type.
         */
        private val SEED_BIGRAMS: Map<String, List<String>> = mapOf(
            "i" to listOf("am", "have", "will", "think", "can"),
            "you" to listOf("are", "can", "have", "will", "should"),
            "we" to listOf("are", "can", "will", "have", "should"),
            "they" to listOf("are", "have", "will", "were"),
            "he" to listOf("is", "was", "has", "will"),
            "she" to listOf("is", "was", "has", "will"),
            "it" to listOf("is", "was", "will", "has"),
            "how" to listOf("are", "is", "much", "many", "do"),
            "what" to listOf("is", "are", "do", "did", "about"),
            "when" to listOf("is", "are", "will", "do"),
            "where" to listOf("is", "are", "can", "did"),
            "why" to listOf("is", "are", "did", "not"),
            "can" to listOf("you", "i", "we", "be"),
            "do" to listOf("you", "we", "not", "it"),
            "will" to listOf("be", "you", "not", "have"),
            "have" to listOf("a", "to", "you", "been"),
            "to" to listOf("the", "be", "do", "you"),
            "for" to listOf("the", "you", "me", "a"),
            "and" to listOf("the", "i", "then", "you"),
            "on" to listOf("the", "my", "a", "your"),
            "in" to listOf("the", "a", "my", "this"),
            "at" to listOf("the", "least", "all", "home"),
            "is" to listOf("a", "the", "not", "it"),
            "are" to listOf("you", "we", "not", "they"),
            "was" to listOf("a", "the", "not", "it"),
            "this" to listOf("is", "was", "will", "one"),
            "that" to listOf("is", "was", "will", "the"),
            "my" to listOf("name", "number", "phone", "friend"),
            "your" to listOf("name", "number", "phone", "order"),
            "thank" to listOf("you"),
            "thanks" to listOf("for", "a", "again"),
            "good" to listOf("morning", "night", "afternoon", "luck"),
            "see" to listOf("you", "ya", "the"),
            "let" to listOf("me", "us", "it", "them"),
            "please" to listOf("let", "call", "send", "find"),
            "sorry" to listOf("for", "about", "but", "i"),
            "call" to listOf("me", "you", "back", "the"),
            "send" to listOf("me", "the", "it", "you"),
            "meet" to listOf("you", "me", "at", "up"),
            "nice" to listOf("to", "one", "work"),
            "love" to listOf("you", "it", "this"),
            "no" to listOf("problem", "idea", "way", "thanks"),
            "ok" to listOf("thanks", "i", "will"),
            "i'm" to listOf("sorry", "not", "going", "at"),
            "what's" to listOf("your", "up", "the", "this"),
            "let's" to listOf("go", "do", "meet", "talk")
        )
    }
}
