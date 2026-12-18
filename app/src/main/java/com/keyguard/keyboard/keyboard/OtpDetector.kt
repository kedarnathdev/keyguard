package com.keyguard.keyboard.keyboard

/**
 * Finds a one-time code in notification text.
 *
 * A keyboard cannot read SMS, so the code comes from the notification the
 * messaging app posts. That text is messy: "123456 is your OTP for Acme",
 * "Your verification code is 4821", "G-837221 is your Google verification
 * code", "Rs 4500 debited, use code 998877". The job here is to pick the code
 * out and, just as important, to find nothing in the messages that are not
 * codes.
 *
 * Pure Kotlin and no Android types, so every rule below is unit-testable.
 */
object OtpDetector {

    /**
     * Words that mark a message as being about a code.
     *
     * Banks and carriers write the phrase in pieces: "One time pass-word",
     * "one-time password", "pass word", "verification-code". A plain match for
     * "password" or "code" misses the hyphenated forms, so every phrase here
     * tolerates a space, a hyphen or nothing between its words.
     */
    private val KEYWORD = Regex(
        "(?i)\\b(otp|o\\.?t\\.?p|code|verify|verification|pass[\\s-]?code|pass[\\s-]?word|" +
            "one[\\s-]?time|2fa|two[\\s-]?factor|security[\\s-]?code|login[\\s-]?code|" +
            "confirmation[\\s-]?code|auth)\\b"
    )

    /**
     * The subset of keywords strong enough to call a mixed letters-and-digits
     * token a code. A marketing SMS saying "use code SAVE20" is not a one-time
     * code and must not take over the strip.
     */
    private val STRONG_KEYWORD = Regex(
        "(?i)\\b(otp|o\\.?t\\.?p|verify|verification|pass[\\s-]?code|pass[\\s-]?word|" +
            "one[\\s-]?time|2fa|two[\\s-]?factor|security[\\s-]?code|login[\\s-]?code|" +
            "confirmation[\\s-]?code|auth)\\b"
    )

    private val DIGITS = Regex("(?<![\\d])(\\d{4,8})(?![\\d])")

    /**
     * A code written as a hashtag, "#902591". His carrier repeats the code that
     * way at the end of the message, and it is the most deliberate marker in
     * the text, so it wins over everything else when it is there.
     */
    private val HASHTAG_CODE = Regex("(?<![\\w#])#(\\d{4,8})(?![\\d])")

    /** A code split by a space or a dash, as banks like to send them: "837 221". */
    private val SPLIT_DIGITS = Regex("(?<![\\d])(\\d{3})[\\s-](\\d{3})(?![\\d])")

    /** Letters and digits together, when the message calls it a code. */
    private val ALPHANUMERIC = Regex("(?<![A-Za-z0-9])([A-Za-z0-9]{6,8})(?![A-Za-z0-9])")

    /** A number that is money, not a code. */
    private val MONEY_BEFORE = Regex("(?i)(₹|rs\\.?|inr|usd|\\$|€|£|amount|balance)\\s*$")

    /** A number that is a duration or a percentage. */
    private val NOT_A_CODE_AFTER = Regex("^\\s*(%|percent|mins?|minutes?|hours?|hrs?|seconds?|secs?|days?|am|pm)")

    /**
     * The code in [text], or null when there is no code in it.
     *
     * A message has to look like it is about a code before anything in it is
     * treated as one. That single rule is what keeps "your order 4821 has
     * shipped" and "Rs 4500 debited" from ever reaching the strip.
     */
    fun extract(text: String?): String? {
        if (text.isNullOrBlank()) return null
        val normalized = text.replace('\u00A0', ' ').replace("\n", " ")

        // An explicit hashtag form of the code is the most reliable marker in
        // the message: it is written that way on purpose, by the sender, for
        // this exact purpose.
        HASHTAG_CODE.find(normalized)?.let { return it.groupValues[1] }
        val keyword = KEYWORD.find(normalized) ?: return null
        val keywordAt = keyword.range.first

        val candidates = ArrayList<Candidate>()

        for (match in SPLIT_DIGITS.findAll(normalized)) {
            candidates.add(Candidate(match.value.replace(" ", "").replace("-", ""), match.range.first))
        }
        for (match in DIGITS.findAll(normalized)) {
            val value = match.value
            val before = normalized.substring(0, match.range.first)
            val after = normalized.substring(match.range.last + 1)
            if (MONEY_BEFORE.containsMatchIn(before.takeLast(12))) continue
            if (NOT_A_CODE_AFTER.containsMatchIn(after.take(10))) continue
            candidates.add(Candidate(value, match.range.first))
        }

        return candidates
            .filter { isPlausibleLength(it.value) }
            .minWithOrNull(compareBy({ distance(it.position, keywordAt) }, { -score(it.value) }))
            ?.value
            ?: findAlphanumeric(normalized, keywordAt)
    }

    /** True when [text] looks like a code on its own, for excluding it from the clipboard history. */
    fun looksLikeCode(text: String?): Boolean {
        if (text.isNullOrBlank()) return false
        val trimmed = text.trim()
        if (trimmed.length !in 4..8) return false
        if (!trimmed.all { it.isDigit() }) return false
        return true
    }

    private fun findAlphanumeric(text: String, keywordAt: Int): String? {
        if (!STRONG_KEYWORD.containsMatchIn(text)) return null
        return ALPHANUMERIC.findAll(text)
            .map { Candidate(it.value, it.range.first) }
            .filter { candidate ->
                candidate.value.any { it.isDigit() } && candidate.value.any { it.isLetter() }
            }
            .minByOrNull { distance(it.position, keywordAt) }
            ?.value
    }

    private fun isPlausibleLength(value: String): Boolean = value.length in 4..8

    /** Six digits is the commonest code, then four; longer codes are rarer. */
    private fun score(value: String): Int = when (value.length) {
        6 -> 4
        4 -> 3
        5 -> 2
        8 -> 1
        else -> 0
    }

    private fun distance(a: Int, b: Int): Int = kotlin.math.abs(a - b)

    private data class Candidate(val value: String, val position: Int)
}
