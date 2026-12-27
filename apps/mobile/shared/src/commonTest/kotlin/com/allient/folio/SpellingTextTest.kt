package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SpellingTextTest {
    @Test fun aMistakeBelongsToTheWordItStartsIn() {
        val text = "The  recieve, box."
        assertEquals(listOf("The", "recieve,", "box."), SpellingText.tokens(text).map { text.substring(it.first, it.last + 1) })
        assertEquals(1, SpellingText.tokenAt(text, 5))
        assertEquals(1, SpellingText.tokenAt(text, 11))
        assertEquals(2, SpellingText.tokenAt(text, 14))
        assertNull(SpellingText.tokenAt(text, 3))
        assertNull(SpellingText.tokenAt(text, 99))
    }

    @Test fun whatIsNotAWordIsNotChecked() {
        for (word in listOf("H2O", "3rd", "NASA", "x", "", "—", "a@b.co", "folio.app", "https://a.b")) assertEquals(false, SpellingText.checkable(word), word)
        for (word in listOf("teh", "Recieve", "don't", "árbol", "नमस्ते", "well-known")) assertEquals(true, SpellingText.checkable(word), word)
    }

    @Test fun aSuggestionKeepsThePunctuationAroundTheWord() {
        assertEquals("receive,", SpellingText.replace("recieve,", 0, 7, "receive"))
        assertEquals("(the)", SpellingText.replace("(teh)", 1, 3, "the"))
        assertEquals("teh", SpellingText.replace("teh", 2, 9, "x"))
    }

    @Test fun ignoringAWordIgnoresItHoweverItIsWritten() {
        assertEquals(SpellingText.key("Teh"), SpellingText.key("teh"))
    }

    @Test fun writingReadAsSeveralWordsIsCutAtItsWidestGaps() {
        // Left and right edges of strokes: the gaps are 1, 6, 2 and 5.
        val boxes = listOf(0f to 4f, 5f to 9f, 15f to 18f, 20f to 22f, 27f to 30f)
        assertEquals(listOf(listOf(0, 1), listOf(2, 3), listOf(4)), SpellingText.cut(boxes, 3))
        assertEquals(listOf(listOf(0, 1, 2, 3, 4)), SpellingText.cut(boxes, 1))
        assertNull(SpellingText.cut(boxes, 6))
        // Strokes that overlap leave no gap to cut at.
        assertNull(SpellingText.cut(listOf(0f to 10f, 5f to 20f), 2))
        // Written out of order: a cross on the first word after the second one.
        assertEquals(listOf(listOf(0, 2), listOf(1)), SpellingText.cut(listOf(0f to 5f, 20f to 25f, 2f to 6f), 2))
    }

    @Test fun severalWordsMarkedAtOnceAreToldApart() {
        assertEquals(listOf(Mistake(0, 3, listOf("the")), Mistake(4, 5, listOf("weird")), Mistake(10, 5, listOf("garden"))),
            SpellingText.words("teh wierd gardn", listOf("the weird garden"), false))
        assertEquals(listOf(Mistake(0, 5, listOf("garden"))), SpellingText.words("gardn becuase", listOf("garden becuase"), false))
        // Another number of words says nothing about one of them.
        assertEquals(emptyList(), SpellingText.words("saw definately more", listOf("saw more"), false))
        assertEquals(listOf(Mistake(0, 7, listOf("receive", "relieve"))), SpellingText.words("recieve", listOf("receive", "relieve", "receive"), false))
        assertEquals(listOf(Mistake(0, 5, emptyList())), SpellingText.words("gardn", emptyList(), true))
    }

    @Test fun capitalsAndCommasAreNotMisspellings() {
        assertEquals(emptyList(), SpellingText.words("tuesday", listOf("Tuesday"), false))
        assertEquals(emptyList(), SpellingText.words("home", listOf("home,"), false))
        assertEquals(1, SpellingText.words("dont", listOf("don't"), false).size)
    }

    @Test fun aLongTextIsCutBetweenWords() {
        val text = "one two three four"
        assertEquals(listOf("one two", " three", " four"), SpellingText.pieces(text, 8).map { text.substring(it) })
        assertEquals(listOf("abcd", "ef"), SpellingText.pieces("abcdef", 4).map { "abcdef".substring(it) })
        assertEquals(emptyList(), SpellingText.pieces("", 4))
    }

    @Test fun aRewrittenSentenceIsNotAMisspelling() {
        assertEquals(emptyList(), SpellingText.words("the", listOf("The eye"), false))
        assertEquals(emptyList(), SpellingText.words("is", listOf("am"), false))
        assertEquals(emptyList(), SpellingText.words("untill", listOf("I"), false))
        assertEquals(emptyList(), SpellingText.words("the", listOf("This"), false))
        for ((wrong, right) in listOf("alot" to "a lot", "teh" to "the", "then" to "than", "definatly" to "definitely", "नमसते" to "नमस्ते"))
            assertEquals(listOf(Mistake(0, wrong.length, listOf(right))), SpellingText.words(wrong, listOf(right), false), wrong)
        assertEquals(1, SpellingText.words("untill", listOf("I"), true).size)
    }
}
