package com.keyguard.keyboard.keyboard

/**
 * Finds a one-time code in a message, by scoring candidates rather than by
 * matching one wording.
 *
 * Every sender words the message differently: "123456 is your OTP for Acme",
 * "Your OTP is: 5675.@www.zee5.com 5675 - ZEE5", "902591 is your One time
 * pass-word (OTP) ... #902591", "G-837221 is your Google verification code",
 * "Rs 4500 debited, use code 998877". Chasing wordings one at a time is how
 * four builds in a row failed on a message nobody had seen yet.
 *
 * So this does what the better open-source keyboards do: it finds every
 * candidate code in the text, gives each one a score from the evidence around
 * it, and takes the best one only if it clears a threshold. A number with no
 * code language near it scores nothing, which is what keeps order numbers,
 * amounts, dates and phone numbers out.
 *
 * Pure Kotlin and no Android types, so every rule here is unit-testable.
 */
object OtpExtractor {

    /** Below this, nothing is offered. Tuned so a lone number never clears it. */
    private const val MIN_SCORE = 0.45

    /**
     * Phrases that mean the text is talking about a code. Longest first, so
     * "one time password" is credited as the strong phrase it is rather than
     * as a bare "code".
     */
    private val STRONG_KEYWORDS = listOf(
        "one time password", "one-time password", "one time pass-word", "one-time pass-word",
        "one time pass word", "one-time pass word",
        "one time code", "one-time code", "one time pin", "one-time pin",
        "verification code", "verification-code", "verification pin",
        "security code", "authentication code", "auth code",
        "login code", "confirmation code", "confirm code", "access code",
        "pass-word", "pass word", "passcode", "pass code", "password",
        "your otp", "otp is", "is your otp", "otp for", "otp:",
        "otp", "o.t.p", "2fa", "2-fa", "two factor", "mfa",
    )

    /** Weaker: a marketing message says "use code SAVE20" and must not win. */
    private val WEAK_KEYWORDS = listOf("code", "pin", "verify", "verification")

    /** Language that says a number is money, not a code. */
    private val MONEY_NEAR = listOf("rs.", "rs ", "inr", "usd", "$", "₹", "€", "£", "amount", "balance", "debited", "credited")

    /** Language that says a token is a coupon or an offer, not a code. */
    private val COUPON_NEAR = listOf("coupon", "promo", "offer", "discount", "cashback", "voucher")

    /** Four to eight digits standing alone. */
    private val DIGITS = Regex("(?<![\\d])(\\d{4,8})(?![\\d])")

    /** A code split by a space or a dash, as banks send them: "837 221". */
    private val SPLIT_DIGITS = Regex("(?<![\\d])(\\d{3})[\\s-](\\d{3})(?![\\d])")

    /** Four to eight characters mixing letters and digits, with hyphens allowed. */
    private val ALPHANUMERIC = Regex("(?<![A-Za-z0-9])([A-Za-z0-9][A-Za-z0-9-]{3,7})(?![A-Za-z0-9])")

    /** A code written as a hashtag: "#902591". */
    private val HASHTAG = Regex("(?<![\\w#])#([A-Za-z0-9][A-Za-z0-9-]{3,7})(?![\\w])")

    /** Things that are numbers but never codes. */
    private val PHONE = Regex("\\+?\\d[\\d\\s\\-()]{8,}\\d")
    private val DATE = Regex("\\b\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}\\b")
    private val TIME = Regex("\\b\\d{1,2}:\\d{2}(?::\\d{2})?\\b")
    private val YEAR = Regex("\\b(?:19|20)\\d{2}\\b")
    private val MONEY = Regex("(?i)(₹|rs\\.?|inr|usd|\\$|€|£)\\s*\\d[\\d,]*")
    private val DURATION_AFTER = Regex("^\\s*(%|percent|mins?|minutes?|hours?|hrs?|seconds?|secs?|days?|am|pm)")

    private data class Candidate(val code: String, val index: Int, val numeric: Boolean)

    /**
     * The code in [text], or null when the text does not carry one.
     *
     * [title] is prepended when given: a sender name is part of the message
     * surface and can hold the only keyword, as in "Your OTP is: 5675".
     */
    fun extract(text: String?, title: String? = null): String? {
        if (text.isNullOrBlank()) return null
        val raw = if (title.isNullOrBlank()) text else "$title\n$text"
        val normalized = normalizeDigits(raw).replace('\u00A0', ' ')
        val haystack = normalized.lowercase()
        val protected = protectedRanges(normalized)

        val candidates = ArrayList<Candidate>()
        SPLIT_DIGITS.findAll(normalized).forEach { match ->
            if (!overlaps(match.range, protected)) {
                val joined = match.groupValues[1] + match.groupValues[2]
                candidates.add(Candidate(joined, match.range.first, numeric = true))
            }
        }
        DIGITS.findAll(normalized).forEach { match ->
            if (!overlaps(match.range, protected)) {
                // A code like "G-837221" must be offered whole: the letters are
                // part of what has to be typed. The alphanumeric pass below
                // covers it, so the bare digits are skipped when they are glued
                // to a letter by a hyphen.
                val glued = match.range.first >= 2 &&
                    normalized[match.range.first - 1] == '-' &&
                    normalized[match.range.first - 2].isLetterOrDigit()
                if (!glued) {
                    candidates.add(Candidate(match.value, match.range.first, numeric = true))
                }
            }
        }
        ALPHANUMERIC.findAll(normalized).forEach { match ->
            val value = match.value
            if (value.any { it.isDigit() } && value.any { it.isLetter() } && !overlaps(match.range, protected)) {
                candidates.add(Candidate(value, match.range.first, numeric = false))
            }
        }
        if (candidates.isEmpty()) return null

        var best: Candidate? = null
        var bestScore = MIN_SCORE
        for (candidate in candidates) {
            val score = score(candidate, haystack)
            if (score > bestScore) {
                bestScore = score
                best = candidate
            }
        }
        return best?.code
    }

    /** True when [text] on its own is shaped like a code. Used to keep codes out of the clipboard history. */
    fun looksLikeCode(text: String?): Boolean {
        val trimmed = text?.trim() ?: return false
        if (trimmed.length !in 4..8) return false
        return trimmed.all { it.isDigit() }
    }

    private fun score(candidate: Candidate, haystack: String): Double {
        var score = when {
            candidate.numeric && candidate.code.length == 6 -> 0.35
            candidate.numeric && candidate.code.length == 5 -> 0.30
            candidate.numeric && candidate.code.length == 4 -> 0.25
            candidate.numeric -> 0.20
            else -> 0.20
        }

        val near = window(haystack, candidate.index, WINDOW)
        val nearStrong = STRONG_KEYWORDS.any { near.contains(it) }
        val anyStrong = STRONG_KEYWORDS.any { haystack.contains(it) }
        val nearWeak = WEAK_KEYWORDS.any { near.contains(it) }

        when {
            nearStrong -> score += 0.40
            nearWeak -> score += 0.20
            anyStrong -> score += 0.15
        }

        // "your otp is 5675" is the strongest sentence shape there is.
        val tight = window(haystack, candidate.index, TIGHT_WINDOW)
        if (TIGHT_PHRASES.any { tight.contains(it) }) score += 0.20

        // A hashtag form is written on purpose, for exactly this.
        val before = haystack.substring(0, candidate.index).takeLast(1)
        if (before == "#" && anyStrong) score += 0.35

        // Only the amount itself is disqualified. A message can say "Rs 4500
        // debited, use code 998877" and the code must survive the amount sitting
        // in the same sentence.
        val justBefore = haystack.substring((candidate.index - 8).coerceAtLeast(0), candidate.index)
        if (MONEY_NEAR.any { justBefore.contains(it) }) score -= 0.40
        val after = haystack.substring((candidate.index + candidate.code.length).coerceAtMost(haystack.length))
        if (DURATION_AFTER.containsMatchIn(after.take(10))) score -= 0.40
        if (!candidate.numeric && COUPON_NEAR.any { near.contains(it) }) score -= 0.40
        if (candidate.numeric && YEAR.matches(candidate.code) && !nearStrong) score -= 0.35

        return score
    }

    private fun window(haystack: String, index: Int, radius: Int): String {
        val start = (index - radius).coerceAtLeast(0)
        val end = (index + radius).coerceAtMost(haystack.length)
        return haystack.substring(start, end)
    }

    private fun protectedRanges(value: String): List<IntRange> {
        val ranges = ArrayList<IntRange>()
        listOf(PHONE, DATE, TIME, MONEY).forEach { regex ->
            regex.findAll(value).forEach { ranges.add(it.range) }
        }
        return ranges
    }

    private fun overlaps(range: IntRange, protected: List<IntRange>): Boolean =
        protected.any { p -> range.first <= p.last && p.first <= range.last }

    /** Arabic-Indic digits arrive from some carriers; treat them as ASCII. */
    private fun normalizeDigits(value: String): String {
        if (value.none { it in '\u0660'..'\u0669' || it in '\u06F0'..'\u06F9' }) return value
        return buildString(value.length) {
            for (ch in value) {
                append(
                    when (ch) {
                        in '\u0660'..'\u0669' -> '0' + (ch - '\u0660')
                        in '\u06F0'..'\u06F9' -> '0' + (ch - '\u06F0')
                        else -> ch
                    }
                )
            }
        }
    }

    private const val WINDOW = 48
    private const val TIGHT_WINDOW = 32
    private val TIGHT_PHRASES = listOf("otp is", "is your otp", "your otp", "code is", "code:")
}
