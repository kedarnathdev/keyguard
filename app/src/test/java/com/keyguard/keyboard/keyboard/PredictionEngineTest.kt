package com.keyguard.keyboard.keyboard

import android.content.Context
import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito.`when`
import org.mockito.Mockito.mock

/**
 * The word list, the ranking and the next-word model, without Android.
 *
 * These are the parts that decide whether a suggestion is the word the person
 * meant, so they are tested directly rather than through the keyboard.
 */
class PredictionEngineTest {

    private val list = WordList.fromLines(
        listOf(
            "the", "of", "and", "to", "in", "that", "it", "is", "was",
            "there", "then", "they", "their", "theme", "these",
            "because", "believe", "separate", "received", "world", "hello",
            "keyguard", "keyboard"
        )
    )

    private lateinit var prefs: SharedPreferences
    private lateinit var context: Context

    @Before
    fun setUp() {
        prefs = mock(SharedPreferences::class.java)
        context = mock(Context::class.java)
        `when`(context.getSharedPreferences(SuggestionEngine.PREFS_NAME, Context.MODE_PRIVATE))
            .thenReturn(prefs)
        `when`(prefs.getBoolean(SuggestionEngine.PREF_SUGGESTIONS, true)).thenReturn(true)
        `when`(prefs.getBoolean(SuggestionEngine.PREF_LEARN_NEW_WORDS, true)).thenReturn(true)
        `when`(prefs.getString(SuggestionEngine.PREF_BIGRAMS, null)).thenReturn(null)
        `when`(prefs.getBoolean(AutocorrectEngine.PREF_AUTOCORRECT, true)).thenReturn(true)
    }

    private fun engine() = SuggestionEngine(
        context,
        prefs,
        { throw IllegalStateException("no database in a unit test") },
        list
    )

    // ---- Word list -----------------------------------------------------

    @Test
    fun completionsComeBackMostCommonFirst() {
        assertEquals(listOf("there", "then", "they", "their"), list.completions("the", 4))
    }

    @Test
    fun aCompleteWordIsNotOfferedAsItsOwnCompletion() {
        assertFalse(list.completions("the", 3).contains("the"))
    }

    @Test
    fun nearbyFindsAOneEditMiss() {
        assertTrue(list.nearby("thw", 1, 3).contains("the"))
        assertTrue(list.nearby("recieved", 2, 3).contains("received"))
    }

    @Test
    fun editDistanceWithinRejectsFarWords() {
        assertTrue(WordList.editDistanceWithin("hello", "helo", 1))
        assertFalse(WordList.editDistanceWithin("hello", "world", 2))
    }

    // ---- Suggestions ---------------------------------------------------

    @Test
    fun aPrefixCompletesFromTheDictionaryWhenNothingIsLearned() {
        val suggestions = engine().suggestionsFor("key")
        assertTrue(suggestions.contains("keyboard"))
    }

    @Test
    fun aLearnedWordOutranksTheDictionary() {
        val engine = engine()
        engine.learnWord("keyguard")
        assertEquals("keyguard", engine.suggestionsFor("key").first())
    }

    @Test
    fun aTypoOffersTheNearbyWordWhileTyping() {
        assertTrue(engine().suggestionsFor("thw").contains("the"))
    }

    @Test
    fun nothingIsSuggestedWhenSuggestionsAreOff() {
        `when`(prefs.getBoolean(SuggestionEngine.PREF_SUGGESTIONS, true)).thenReturn(false)
        assertTrue(engine().suggestionsFor("th").isEmpty())
        assertTrue(engine().nextWords("thank").isEmpty())
    }

    @Test
    fun noMoreThanThreeCandidates() {
        assertTrue(engine().suggestionsFor("the").size <= 3)
    }

    // ---- Next word -----------------------------------------------------

    @Test
    fun anEmptyFieldPredictsTheNextWord() {
        val suggestions = engine().suggestionsFor("", "thank")
        assertTrue("expected 'you' after 'thank', got $suggestions", suggestions.contains("you"))
    }

    @Test
    fun aLearnedBigramOutranksTheDefaults() {
        val engine = engine()
        engine.learnBigram("thank", "you")
        engine.learnBigram("thank", "you")
        assertEquals("you", engine.nextWords("thank").first())
    }

    @Test
    fun aLearnedBigramCanBeatTheSeedList() {
        val engine = engine()
        repeat(3) { engine.learnBigram("see", "keyguard") }
        assertEquals("keyguard", engine.nextWords("see").first())
    }

    @Test
    fun anUnknownWordPredictsNothing() {
        assertTrue(engine().nextWords("flibbertigibbet").isEmpty())
    }

    // ---- Autocorrect ---------------------------------------------------

    @Test
    fun aWordOneEditFromACommonOneIsCorrected() {
        val autocorrect = AutocorrectEngine(context, list)
        assertEquals("because", autocorrect.getCorrection("becuase"))
        assertEquals("separate", autocorrect.getCorrection("seperate"))
    }

    @Test
    fun aRealWordIsLeftAlone() {
        val autocorrect = AutocorrectEngine(context, list)
        assertNull(autocorrect.getCorrection("world"))
        assertNull(autocorrect.getCorrection("hello"))
        assertNull(autocorrect.getCorrection("the"))
    }

    @Test
    fun aNameIsLeftAlone() {
        val autocorrect = AutocorrectEngine(context, list)
        assertNull(autocorrect.getCorrection("Kedarnath"))
        assertNull(autocorrect.getCorrection("Peraka"))
    }

    @Test
    fun aShortWordIsLeftAlone() {
        val autocorrect = AutocorrectEngine(context, list)
        assertNull(autocorrect.getCorrection("bz"))
    }

    @Test
    fun autocorrectOffMeansNoCorrection() {
        `when`(prefs.getBoolean(AutocorrectEngine.PREF_AUTOCORRECT, true)).thenReturn(false)
        val autocorrect = AutocorrectEngine(context, list)
        assertNull(autocorrect.getCorrection("becuase"))
    }
}
