package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.keyguard.keyboard.data.KeyGuardDatabase
import com.keyguard.keyboard.data.dao.LearnedWordDao
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicInteger

/**
 * Suggestion engine for word autocomplete and predictions.
 *
 * Dictionary matches are produced immediately on the caller's thread.
 * Learned-word lookups run on Dispatchers.IO and are delivered through a
 * callback, so a slow database can never block typing. Results from an older
 * request are dropped so suggestions cannot lag behind the caret.
 */
class SuggestionEngine(
    private val context: Context,
    private val prefs: SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE),
    private val daoProvider: () -> LearnedWordDao = {
        KeyGuardDatabase.getDatabase(context.applicationContext).learnedWordDao()
    },
    /** Delivery to the main thread. Overridden in tests so results are deterministic. */
    private val deliverOnMain: (((() -> Unit) -> Unit))? = null
) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler: Handler by lazy { Handler(Looper.getMainLooper()) }
    private val generation = AtomicInteger(0)

    private fun deliver(block: () -> Unit) {
        val deliverer = deliverOnMain
        if (deliverer != null) deliverer(block) else mainHandler.post(block)
    }

    @Volatile
    private var cachedDao: LearnedWordDao? = null

    private fun dao(): LearnedWordDao =
        cachedDao ?: daoProvider().also { cachedDao = it }

    /**
     * Ask for suggestions for [prefix].
     *
     * [onResult] is called once immediately with dictionary matches and once
     * more if the learned-word query adds anything. Both calls carry the same
     * generation, and a newer request cancels older deliveries.
     */
    fun requestSuggestions(prefix: String, onResult: (List<String>) -> Unit) {
        if (prefix.length < MIN_PREFIX_LENGTH || !isSuggestionsEnabled()) {
            onResult(emptyList())
            return
        }

        val ticket = generation.incrementAndGet()
        onResult(BuiltInDictionary.suggest(prefix, MAX_SUGGESTIONS))

        scope.launch {
            val learned = try {
                dao().getWordsWithPrefix(prefix.lowercase(), limit = LEARNED_LOOKUP_LIMIT)
                    .map { it.word }
            } catch (e: Exception) {
                emptyList()
            }
            if (ticket != generation.get()) return@launch

            val merged = BuiltInDictionary.merge(learned, prefix, MAX_SUGGESTIONS)
            deliver {
                if (ticket == generation.get()) onResult(merged)
            }
        }
    }

    /**
     * Learn a new word from user input.
     * Adds to learned words database for future suggestions.
     */
    fun learnWord(word: String) {
        if (!isLearnNewWordsEnabled() || word.isBlank() || word.length < MIN_LEARN_LENGTH) {
            return
        }
        if (!word.all { it.isLetter() }) {
            return
        }

        scope.launch {
            try {
                dao().insertOrIncrement(word.lowercase())
            } catch (e: Exception) {
                // Never disrupt typing because of a storage failure.
            }
        }
    }

    fun isSuggestionsEnabled(): Boolean = prefs.getBoolean(PREF_SUGGESTIONS, true)

    fun isLearnNewWordsEnabled(): Boolean = prefs.getBoolean(PREF_LEARN_NEW_WORDS, true)

    fun clearLearnedWords() {
        scope.launch {
            try {
                dao().deleteAll()
            } catch (e: Exception) {
                // ignore
            }
        }
    }

    fun destroy() {
        generation.incrementAndGet()
        scope.cancel()
    }

    companion object {
        const val PREFS_NAME = "keyguard_prefs"
        const val PREF_SUGGESTIONS = "suggestions"
        const val PREF_LEARN_NEW_WORDS = "learn_new_words"

        private const val MIN_PREFIX_LENGTH = 2
        private const val MIN_LEARN_LENGTH = 3
        private const val MAX_SUGGESTIONS = 3
        private const val LEARNED_LOOKUP_LIMIT = 5
    }
}
