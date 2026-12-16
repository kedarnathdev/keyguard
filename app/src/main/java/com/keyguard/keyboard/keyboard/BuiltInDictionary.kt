package com.keyguard.keyboard.keyboard

/**
 * The keyboard's built-in English word list. Pure Kotlin, no Android types,
 * so prefix matching is unit-testable without a device.
 */
object BuiltInDictionary {

    val words: Set<String> = setOf(
        "the", "be", "to", "of", "and", "a", "in", "that", "have", "i",
        "it", "for", "not", "on", "with", "he", "as", "you", "do", "at",
        "this", "but", "his", "by", "from", "they", "we", "say", "her", "she",
        "or", "an", "will", "my", "one", "all", "would", "there", "their", "what",
        "so", "up", "out", "if", "about", "who", "get", "which", "go", "me",
        "when", "make", "can", "like", "time", "no", "just", "him", "know", "take",
        "people", "into", "year", "your", "good", "some", "could", "them", "see", "other",
        "than", "then", "now", "look", "only", "come", "its", "over", "think", "also",
        "back", "after", "use", "two", "how", "our", "work", "first", "well", "way",
        "even", "new", "want", "because", "any", "these", "give", "day", "most", "us",
        "is", "are", "was", "were", "been", "being", "has", "had", "having",
        "hello", "hi", "thanks", "thank", "please", "sorry", "ok", "okay",
        "yes", "maybe", "sure", "right", "wrong", "bad", "great", "nice"
    )

    /**
     * Words that start with [prefix], shortest first so a short prefix offers
     * the closest completions before longer ones.
     */
    fun suggest(prefix: String, limit: Int = 3, exclude: Collection<String> = emptyList()): List<String> {
        if (prefix.isEmpty() || limit <= 0) return emptyList()
        val lower = prefix.lowercase()
        val excluded = exclude.mapTo(HashSet()) { it.lowercase() }
        return words
            .asSequence()
            .filter { it.startsWith(lower) && it != lower && it !in excluded }
            .sortedWith(compareBy({ it.length }, { it }))
            .take(limit)
            .toList()
    }

    /** Merge learned words (higher priority) with dictionary matches, de-duplicated. */
    fun merge(learned: List<String>, prefix: String, limit: Int = 3): List<String> {
        val out = LinkedHashSet<String>()
        for (word in learned) {
            if (word.isBlank()) continue
            out.add(word)
            if (out.size >= limit) return out.toList()
        }
        for (word in suggest(prefix, limit, out)) {
            out.add(word)
            if (out.size >= limit) break
        }
        return out.toList()
    }
}
