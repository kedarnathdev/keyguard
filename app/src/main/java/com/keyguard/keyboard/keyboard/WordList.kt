package com.keyguard.keyboard.keyboard

import android.content.Context

/**
 * The keyboard's English word list, ordered by how common each word is.
 *
 * The list ships in `res/raw/wordlist_en.txt`: the ten thousand most common
 * English words, most common first, from the google-10000-english list built
 * out of Google's web corpus. The old built-in list held about a hundred and
 * thirty words, which is why suggestions looked random: most of what a person
 * types simply was not in it.
 *
 * Rank (position in the file) is the frequency signal. Lower is more common.
 */
class WordList private constructor(
    /** Words sorted alphabetically, for prefix search. */
    private val sorted: Array<String>,
    /** Word to its rank in the frequency list. */
    private val rank: Map<String, Int>
) {

    val size: Int get() = sorted.size

    fun contains(word: String): Boolean = rank.containsKey(word.lowercase())

    /** 0 for the most common word, larger for rarer ones, [UNKNOWN] when absent. */
    fun rankOf(word: String): Int = rank[word.lowercase()] ?: UNKNOWN

    /**
     * Words that start with [prefix], most common first.
     *
     * Binary search to the first word at or after the prefix, then walk the
     * contiguous run, so a keystroke costs a search and a short scan rather
     * than a full pass over ten thousand words.
     */
    fun completions(prefix: String, limit: Int, exclude: String? = null): List<String> {
        val lower = prefix.lowercase()
        if (lower.isEmpty() || limit <= 0) return emptyList()

        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid] < lower) low = mid + 1 else high = mid
        }

        val found = ArrayList<String>(limit * 2)
        var index = low
        while (index < sorted.size && found.size < limit * 8) {
            val candidate = sorted[index]
            if (!candidate.startsWith(lower)) break
            if (candidate.length > lower.length && candidate != exclude) found.add(candidate)
            index++
        }
        if (found.isEmpty()) return emptyList()
        found.sortBy { rankOf(it) }
        return found.take(limit)
    }

    /**
     * Words within [maxDistance] edits of [word], most common first.
     *
     * Only worth running when the prefix search came up short, so it is called
     * with a small limit and a length window rather than on every keystroke.
     */
    fun nearby(word: String, maxDistance: Int, limit: Int, exclude: String? = null): List<String> {
        val lower = word.lowercase()
        if (lower.length < 3 || limit <= 0) return emptyList()

        val found = ArrayList<String>(limit * 4)
        for (candidate in sorted) {
            if (candidate == exclude) continue
            if (kotlin.math.abs(candidate.length - lower.length) > maxDistance) continue
            if (editDistanceWithin(lower, candidate, maxDistance)) found.add(candidate)
        }
        if (found.isEmpty()) return emptyList()
        found.sortBy { rankOf(it) }
        return found.take(limit)
    }

    companion object {
        const val UNKNOWN = Int.MAX_VALUE

        @Volatile
        private var loaded: WordList? = null

        /** The list from `res/raw`, read once. */
        fun get(context: Context): WordList {
            loaded?.let { return it }
            synchronized(this) {
                loaded?.let { return it }
                val words = try {
                    context.resources.openRawResource(com.keyguard.keyboard.R.raw.wordlist_en)
                        .bufferedReader()
                        .useLines { lines -> lines.map { it.trim() }.filter { it.isNotEmpty() }.toList() }
                } catch (e: Exception) {
                    emptyList()
                }
                val list = fromLines(if (words.isEmpty()) BuiltInDictionary.words.toList() else words)
                loaded = list
                return list
            }
        }

        /** A list from any ordered set of words, for tests. */
        fun fromLines(words: List<String>): WordList {
            val ranks = HashMap<String, Int>(words.size * 2)
            for ((index, word) in words.withIndex()) {
                val lower = word.lowercase()
                if (!ranks.containsKey(lower)) ranks[lower] = index
            }
            return WordList(ranks.keys.sorted().toTypedArray(), ranks)
        }

        /** True when [a] and [b] are within [max] edits, without building the full matrix. */
        fun editDistanceWithin(a: String, b: String, max: Int): Boolean {
            if (kotlin.math.abs(a.length - b.length) > max) return false
            var previous = IntArray(b.length + 1) { it }
            var current = IntArray(b.length + 1)
            for (i in 1..a.length) {
                current[0] = i
                var rowMin = current[0]
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    current[j] = minOf(
                        previous[j] + 1,
                        current[j - 1] + 1,
                        previous[j - 1] + cost
                    )
                    if (current[j] < rowMin) rowMin = current[j]
                }
                if (rowMin > max) return false
                val swap = previous
                previous = current
                current = swap
            }
            return previous[b.length] <= max
        }
    }
}
