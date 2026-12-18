package com.keyguard.keyboard.keyboard

/**
 * The keyboard's one-time code matcher.
 *
 * The rules live in [OtpExtractor], which scores candidates instead of matching
 * one wording. This object stays as the name the rest of the app calls, and as
 * the place the older adjacency rules used to live.
 */
object OtpDetector {

    /** The code in [text], or null when the text does not carry one. */
    fun extract(text: String?): String? = OtpExtractor.extract(text)

    /** The code in [text] with [title] prepended, as a notification supplies it. */
    fun extract(text: String?, title: String?): String? = OtpExtractor.extract(text, title)

    /** True when [text] on its own is shaped like a code. */
    fun looksLikeCode(text: String?): Boolean = OtpExtractor.looksLikeCode(text)
}
