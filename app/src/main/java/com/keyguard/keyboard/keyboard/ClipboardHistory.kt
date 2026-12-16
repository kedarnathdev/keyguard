package com.keyguard.keyboard.keyboard

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * The keyboard's clipboard history.
 *
 * Text only, on the device only: there is no network path in this app and this
 * store never leaves the preference file. It follows what a phone keyboard's
 * clipboard is expected to do:
 *
 * - keep the most recent clips, newest first, without duplicates (copying the
 *   same text again moves it back to the top instead of piling up copies)
 * - let a clip be pinned, which survives both clearing and eviction
 * - drop unpinned clips after [MAX_AGE_MILLIS] and keep at most [MAX_ENTRIES]
 *   unpinned ones, so the history cannot grow without bound
 * - delete one clip, or clear every unpinned clip at once
 *
 * Entries are persisted as JSON so the history survives the keyboard being
 * killed, which Android does routinely.
 */
class ClipboardHistory(
    private val prefs: SharedPreferences,
    private val now: () -> Long = { System.currentTimeMillis() }
) {

    /** One copied item. */
    data class Entry(
        val id: Long,
        val text: String,
        val pinned: Boolean,
        val timestamp: Long
    )

    private val entries = ArrayList<Entry>()
    private var nextId = 1L
    private var loaded = false

    companion object {
        const val PREF_KEY = "clipboard_history"
        const val ENABLED_KEY = "clipboard_history_enabled"

        /** Unpinned clips kept. Pinned clips are kept on top of this. */
        const val MAX_ENTRIES = 20

        /** Unpinned clips older than this are dropped. */
        const val MAX_AGE_MILLIS = 12L * 60L * 60L * 1000L

        /** A clip longer than this is cut down, so one huge copy cannot fill the store. */
        const val MAX_TEXT_LENGTH = 10_000
    }

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val raw = prefs.getString(PREF_KEY, null) ?: return
        try {
            val array = JSONArray(raw)
            for (index in 0 until array.length()) {
                val item = array.optJSONObject(index) ?: continue
                val text = item.optString("text", "")
                if (text.isEmpty()) continue
                val id = item.optLong("id", nextId)
                if (id >= nextId) nextId = id + 1
                entries.add(
                    Entry(
                        id = id,
                        text = text,
                        pinned = item.optBoolean("pinned", false),
                        timestamp = item.optLong("timestamp", now())
                    )
                )
            }
        } catch (e: Exception) {
            entries.clear()
        }
        sort()
    }

    private fun persist() {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject().apply {
                    put("id", entry.id)
                    put("text", entry.text)
                    put("pinned", entry.pinned)
                    put("timestamp", entry.timestamp)
                }
            )
        }
        prefs.edit().putString(PREF_KEY, array.toString()).apply()
    }

    /** Pinned clips first, then newest first. */
    private fun sort() {
        entries.sortWith(
            compareByDescending<Entry> { it.pinned }.thenByDescending { it.timestamp }
        )
    }

    fun isEnabled(): Boolean = prefs.getBoolean(ENABLED_KEY, true)

    fun setEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(ENABLED_KEY, enabled).apply()
    }

    /** Every clip, pinned first then newest first. */
    fun entries(): List<Entry> {
        ensureLoaded()
        expire()
        return entries.toList()
    }

    fun isEmpty(): Boolean = entries().isEmpty()

    /**
     * Record a copied text. Returns the entry, or null when the text is empty,
     * already the newest clip, or history is turned off.
     */
    fun capture(text: String): Entry? {
        if (!isEnabled()) return null
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null

        ensureLoaded()
        expire()

        val existing = entries.firstOrNull { it.text == trimmed }
        val entry = Entry(
            id = existing?.id ?: nextId++,
            text = if (trimmed.length > MAX_TEXT_LENGTH) {
                trimmed.substring(0, MAX_TEXT_LENGTH)
            } else {
                trimmed
            },
            pinned = existing?.pinned ?: false,
            timestamp = now()
        )
        entries.removeAll { it.text == trimmed }
        entries.add(entry)
        enforceCapacity()
        sort()
        persist()
        return entry
    }

    fun delete(id: Long) {
        ensureLoaded()
        entries.removeAll { it.id == id }
        persist()
    }

    /** Pin or unpin one clip. Pinned clips move to the top. */
    fun setPinned(id: Long, pinned: Boolean) {
        ensureLoaded()
        val index = entries.indexOfFirst { it.id == id }
        if (index < 0) return
        entries[index] = entries[index].copy(pinned = pinned)
        sort()
        persist()
    }

    fun togglePinned(id: Long) {
        ensureLoaded()
        val entry = entries.firstOrNull { it.id == id } ?: return
        setPinned(id, !entry.pinned)
    }

    /** Remove every unpinned clip; pinned clips stay. Returns how many went. */
    fun clearUnpinned(): Int {
        ensureLoaded()
        val before = entries.size
        entries.removeAll { !it.pinned }
        val removed = before - entries.size
        if (removed > 0) persist()
        return removed
    }

    /** Drop unpinned clips older than [MAX_AGE_MILLIS]. */
    fun expire() {
        val cutoff = now() - MAX_AGE_MILLIS
        val removed = entries.removeAll { !it.pinned && it.timestamp < cutoff }
        if (removed) persist()
    }

    private fun enforceCapacity() {
        var unpinned = entries.count { !it.pinned }
        if (unpinned <= MAX_ENTRIES) return
        // Oldest unpinned first.
        val removable = entries.filter { !it.pinned }.sortedBy { it.timestamp }
        for (entry in removable) {
            if (unpinned <= MAX_ENTRIES) break
            entries.removeAll { it.id == entry.id }
            unpinned--
        }
    }
}
