package com.keyguard.keyboard.keyboard

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The clipboard history rules: newest first, no duplicates, pinned clips
 * survive eviction and clearing, unpinned clips expire, and everything is
 * persisted so it survives the keyboard being killed.
 */
@RunWith(RobolectricTestRunner::class)
class ClipboardHistoryTest {

    private lateinit var context: Context
    private var clock = 1_000_000L

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
            .edit().clear().commit()
        clock = 1_000_000L
    }

    private fun history(): ClipboardHistory = ClipboardHistory(
        context.getSharedPreferences("keyguard_prefs", Context.MODE_PRIVATE)
    ) { clock }

    private fun texts(history: ClipboardHistory) = history.entries().map { it.text }

    @Test
    fun theNewestClipIsFirst() {
        val history = history()
        history.capture("first")
        clock += 10
        history.capture("second")

        assertEquals(listOf("second", "first"), texts(history))
    }

    @Test
    fun copyingTheSameTextAgainMovesItToTheTopWithoutDuplicating() {
        val history = history()
        history.capture("one")
        clock += 10
        history.capture("two")
        clock += 10
        history.capture("one")

        assertEquals(listOf("one", "two"), texts(history))
    }

    @Test
    fun blankClipsAreIgnored() {
        val history = history()
        assertNull(history.capture("   "))
        assertNull(history.capture(""))
        assertTrue(history.isEmpty())
    }

    @Test
    fun textIsTrimmedAndCutToAReasonableLength() {
        val history = history()
        history.capture("  hello  ")
        assertEquals("hello", texts(history).first())

        clock += 10
        history.capture("x".repeat(ClipboardHistory.MAX_TEXT_LENGTH + 500))
        assertEquals(ClipboardHistory.MAX_TEXT_LENGTH, texts(history).first().length)
    }

    @Test
    fun onlyTheMostRecentUnpinnedClipsAreKept() {
        val history = history()
        repeat(ClipboardHistory.MAX_ENTRIES + 5) {
            clock += 10
            history.capture("clip $it")
        }

        val kept = texts(history)
        assertEquals(ClipboardHistory.MAX_ENTRIES, kept.size)
        assertEquals("clip ${ClipboardHistory.MAX_ENTRIES + 4}", kept.first())
        assertFalse("the oldest clips should be gone", kept.contains("clip 0"))
    }

    @Test
    fun pinnedClipsSurviveEviction() {
        val history = history()
        history.capture("keep me")
        val pinnedId = history.entries().first().id
        history.setPinned(pinnedId, true)

        repeat(ClipboardHistory.MAX_ENTRIES + 5) {
            clock += 10
            history.capture("clip $it")
        }

        val kept = texts(history)
        assertTrue("the pinned clip must still be there", kept.contains("keep me"))
        assertEquals("keep me", kept.first())
    }

    @Test
    fun aClipCanBeDeleted() {
        val history = history()
        history.capture("one")
        history.capture("two")
        val id = history.entries().first { it.text == "one" }.id

        history.delete(id)

        assertEquals(listOf("two"), texts(history))
    }

    @Test
    fun pinningMovesAClipToTheTopAndClearingLeavesIt() {
        val history = history()
        history.capture("old but important")
        val pinnedId = history.entries().first().id
        clock += 10
        history.capture("newer")

        history.togglePinned(pinnedId)
        assertEquals("old but important", texts(history).first())

        val removed = history.clearUnpinned()
        assertEquals(1, removed)
        assertEquals(listOf("old but important"), texts(history))
    }

    @Test
    fun unpinnedClipsExpireButPinnedOnesDoNot() {
        val history = history()
        history.capture("pinned")
        val pinnedId = history.entries().first().id
        history.setPinned(pinnedId, true)
        history.capture("temporary")

        clock += ClipboardHistory.MAX_AGE_MILLIS + 1

        assertEquals(listOf("pinned"), texts(history))
    }

    @Test
    fun theHistorySurvivesARestart() {
        history().apply {
            capture("kept across restarts")
            clock += 10
            capture("second")
        }

        val reloaded = history()
        assertEquals(listOf("second", "kept across restarts"), texts(reloaded))
    }

    @Test
    fun historyCanBeTurnedOff() {
        val history = history()
        history.setEnabled(false)
        assertNull(history.capture("secret"))
        assertTrue(history.isEmpty())

        history.setEnabled(true)
        assertEquals("secret", history.capture("secret")?.text)
    }

    @Test
    fun pinnedStateSurvivesARestart() {
        val first = history()
        first.capture("pin me")
        first.setPinned(first.entries().first().id, true)

        assertTrue(history().entries().first().pinned)
    }
}
