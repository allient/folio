package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SpokenTextTest {
    private fun spoken(raw: String) = SpokenText.sentences(raw).map { it.text }

    @Test fun linesOfAParagraphAreOneText() = assertEquals(
        listOf("The heart is a muscular organ found in most animals.", "It pumps blood through the vessels of the body."),
        spoken("The heart is a muscular organ found in most\r\nanimals. It pumps blood through the vessels of the\r\nbody."))

    @Test fun aHeadingIsReadOnItsOwn() = assertEquals(
        listOf("The heart", "The heart is a muscular organ found in most animals and in people."),
        spoken("The heart\nThe heart is a muscular organ found in most\nanimals and in people."))

    @Test fun shortFormsAndNumbersDoNotEndASentence() = assertEquals(
        listOf("Dr. Smith gave 3.5 mg, e.g. Aspirin, see Fig. 2 and J. Doe et al. 2019.", "Then it stopped."),
        spoken("Dr. Smith gave 3.5 mg, e.g. Aspirin, see Fig. 2 and J. Doe et al. 2019. Then it stopped."))

    @Test fun aNumberedHeadingKeepsItsNumber() = assertEquals(listOf("2. Methods"), spoken("2. Methods"))

    @Test fun wordsCutAtTheEndOfALineAreJoined() {
        assertEquals(listOf("An example of a well-known word."), spoken("An exam-\nple of a well-known word."))
        assertEquals(listOf("An example here."), spoken("An exam\u0002\r\nple here."))
    }

    @Test fun quotesStayWithTheirSentence() = assertEquals(listOf("“Stop!”", "She left."), spoken("“Stop!” She left."))

    @Test fun otherScriptsAreCutAtTheirOwnStops() {
        assertEquals(listOf("心脏是一个器官。", "它输送血液。"), spoken("心脏是一个器官。它输送血液。"))
        assertEquals(listOf("यह दिल है।", "यह खून भेजता है।"), spoken("यह दिल है। यह खून भेजता है।"))
    }

    @Test fun placesPointIntoThePagesOwnText() {
        val raw = "One two.\r\nThree four five six seven. Eight."
        SpokenText.sentences(raw).forEach { assertEquals(it.text, raw.substring(it.start, it.end)) }
    }

    @Test fun aVeryLongSentenceIsCutBetweenWords() {
        val parts = SpokenText.sentences(List(400) { "word" }.joinToString(" "))
        assertTrue(parts.size > 1 && parts.all { it.text.length <= SpokenText.LONGEST && !it.text.startsWith("ord") })
        assertEquals(400, parts.sumOf { it.text.split(' ').size })
    }

    @Test fun nothingToSayIsNothing() { assertEquals(emptyList(), spoken("")); assertEquals(emptyList(), spoken(" \n — \n * * *\n")) }
}
