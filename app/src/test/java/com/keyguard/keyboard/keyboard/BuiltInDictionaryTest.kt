package com.keyguard.keyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BuiltInDictionaryTest {

    @Test
    fun shortPrefixReturnsCompletions() {
        val suggestions = BuiltInDictionary.suggest("th")
        assertTrue(suggestions.isNotEmpty())
        assertTrue(suggestions.contains("the"))
        assertTrue(suggestions.size <= 3)
    }

    @Test
    fun neverSuggestsTheWordAlreadyTyped() {
        assertFalse(BuiltInDictionary.suggest("the").contains("the"))
    }

    @Test
    fun emptyPrefixReturnsNothing() {
        assertTrue(BuiltInDictionary.suggest("").isEmpty())
    }

    @Test
    fun mergePrefersLearnedWords() {
        val merged = BuiltInDictionary.merge(listOf("thistle"), "th", 3)
        assertEquals("thistle", merged.first())
        assertTrue(merged.size <= 3)
    }

    @Test
    fun mergeDeduplicates() {
        val merged = BuiltInDictionary.merge(listOf("the"), "th", 3)
        assertEquals(1, merged.count { it == "the" })
    }

    @Test
    fun mergeRespectsLimit() {
        assertEquals(3, BuiltInDictionary.merge(listOf("a1", "a2", "a3", "a4"), "a", 3).size)
    }
}
