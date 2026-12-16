package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences

/**
 * Autocorrect: decide, when a word is finished, whether it was mistyped.
 *
 * Two passes. A short curated list of misspellings catches the ones people
 * make constantly and edit distance gets wrong ("dont" for "don't"). After
 * that, a word the keyboard's dictionary has never seen is checked against
 * nearby words and replaced when a much more common one is one edit away.
 *
 * The old engine only had the curated list, which is why autocorrect so
 * rarely fired: it knew about thirty words and nothing else.
 */
class AutocorrectEngine(
    private val context: Context,
    wordList: WordList? = null
) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE)

    private val words: WordList by lazy { wordList ?: WordList.get(context) }

    /**
     * Misspellings the dictionary pass would get wrong: contractions without
     * the apostrophe, and transpositions too far from a common word.
     */
    private val commonMisspellings = mapOf(
        "teh" to "the",
        "adn" to "and",
        "taht" to "that",
        "thsi" to "this",
        "si" to "is",
        "ot" to "to",
        "fo" to "of",
        "ni" to "in",
        "ti" to "it",
        "yu" to "you",
        "yuor" to "your",
        "dont" to "don't",
        "wont" to "won't",
        "cant" to "can't",
        "didnt" to "didn't",
        "doesnt" to "doesn't",
        "isnt" to "isn't",
        "wasnt" to "wasn't",
        "arent" to "aren't",
        "thier" to "their",
        "recieve" to "receive",
        "occured" to "occurred",
        "untill" to "until",
        "seperate" to "separate",
        "definately" to "definitely",
        "accomodate" to "accommodate",
        "occurence" to "occurrence",
        "wierd" to "weird",
        "freind" to "friend",
        "beleive" to "believe",
        "neccessary" to "necessary"
    )

    /**
     * The corrected form of [word], or null when it should be left alone.
     *
     * Deliberately conservative: a wrong autocorrect is worse than none, so
     * names, capitalised words, short words and anything with a digit or an
     * apostrophe are never touched by the dictionary pass.
     */
    fun getCorrection(word: String): String? {
        if (!isAutocorrectEnabled() || word.isBlank()) return null

        val lowercaseWord = word.lowercase()

        commonMisspellings[lowercaseWord]?.let { correction ->
            return preserveCapitalization(word, correction)
        }

        if (!word.all { it.isLetter() }) return null
        if (word.length < MIN_DICTIONARY_LENGTH) return null
        // A capitalised word is usually a name, so leave it be.
        if (word.first().isUpperCase()) return null
        // Already a word the keyboard knows: not a typo.
        if (words.contains(lowercaseWord)) return null

        val maxDistance = if (lowercaseWord.length >= LONG_WORD_LENGTH) 2 else 1
        val candidates = words.nearby(
            lowercaseWord,
            maxDistance = maxDistance,
            limit = 4,
            exclude = lowercaseWord
        )
        val best = candidates.firstOrNull() ?: return null
        if (words.rankOf(best) > (if (maxDistance == 1) RANK_LIMIT_NEAR else RANK_LIMIT_FAR)) return null
        return preserveCapitalization(word, best)
    }

    fun isAutocorrectEnabled(): Boolean = prefs.getBoolean(PREF_AUTOCORRECT, true)

    /** Preserve the original word's capitalization in the correction. */
    private fun preserveCapitalization(original: String, correction: String): String {
        return when {
            original.all { it.isUpperCase() } -> correction.uppercase()
            original.first().isUpperCase() -> correction.replaceFirstChar { it.uppercase() }
            else -> correction
        }
    }

    /** Levenshtein edit distance, kept for callers that want the plain number. */
    fun editDistance(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }

        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j

        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,
                    dp[i][j - 1] + 1,
                    dp[i - 1][j - 1] + cost
                )
            }
        }

        return dp[s1.length][s2.length]
    }

    companion object {
        const val PREF_AUTOCORRECT = "autocorrect"

        private const val MIN_DICTIONARY_LENGTH = 4
        private const val LONG_WORD_LENGTH = 7
        private const val RANK_LIMIT_NEAR = 6000
        private const val RANK_LIMIT_FAR = 2500
    }
}
