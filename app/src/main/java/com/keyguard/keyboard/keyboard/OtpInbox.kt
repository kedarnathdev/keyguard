package com.keyguard.keyboard.keyboard

import java.util.concurrent.CopyOnWriteArrayList

/**
 * The one-time code the keyboard is holding, and the way the keyboard hears
 * about it.
 *
 * The notification listener writes here; the keyboard reads here when it draws
 * its strip. It is a singleton because the two live in different components
 * that Android starts independently: the listener runs whenever a notification
 * arrives, the keyboard only while someone is typing.
 *
 * A code is held for [TTL_MILLIS] and then forgotten, whether or not anyone
 * tapped it. Nothing is written to disk: a code that is not used is gone when
 * the process dies.
 */
object OtpInbox {

    data class Code(val value: String, val source: String, val receivedAt: Long)

    /** How long a code stays available. Long enough to switch apps and type it. */
    const val TTL_MILLIS = 5 * 60 * 1000L

    @Volatile
    var current: Code? = null
        private set

    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /**
     * Take a code from a notification. Returns false when it was ignored: too
     * old, the same code we already hold, or not shaped like a code at all.
     */
    fun offer(value: String, source: String, now: Long = System.currentTimeMillis()): Boolean {
        val cleaned = value.trim()
        if (cleaned.length !in 4..8) return false
        val existing = current
        if (existing != null && existing.value == cleaned && now - existing.receivedAt < TTL_MILLIS) {
            return false
        }
        current = Code(cleaned, source, now)
        notifyChanged()
        return true
    }

    /** The code, if it is still fresh. Expired codes are dropped here. */
    fun peek(now: Long = System.currentTimeMillis()): Code? {
        val code = current ?: return null
        if (now - code.receivedAt > TTL_MILLIS) {
            current = null
            return null
        }
        return code
    }

    /** Forget the code, after it was used or dismissed. */
    fun clear() {
        if (current == null) return
        current = null
        notifyChanged()
    }

    /**
     * True when [text] is the code we are holding. Used to keep a code out of
     * the clipboard history: it must never be stored there.
     */
    fun isHeldCode(text: String?): Boolean {
        if (text == null) return false
        return current?.value == text.trim()
    }

    fun addListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    private fun notifyChanged() {
        listeners.forEach { it() }
    }
}
