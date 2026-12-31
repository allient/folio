package com.allient.folio.reader

import kotlin.test.Test
import kotlin.test.assertEquals

class VocabularyTest {
    private val saved = listOf(
        SavedWord("1", "mad", "angry", "Statistics", 10), SavedWord("2", "Variance", "", "Statistics", 20),
        SavedWord("3", "Mad", "", "Another book", 30), SavedWord("4", " ", "nothing", "Statistics", 40),
    )

    @Test fun aWordStandsOnceWithTheMeaningItHas() {
        val mad = vocabulary(saved, recent = true).first()
        assertEquals("Mad", mad.word); assertEquals("angry", mad.meaning); assertEquals(30, mad.at)
        assertEquals(listOf("3", "1"), mad.ids); assertEquals(listOf("Another book", "Statistics"), mad.books)
    }

    @Test fun itIsNewestFirstOrByName() {
        assertEquals(listOf("Mad", "Variance"), vocabulary(saved, recent = true).map { it.word })
        assertEquals(listOf("apple", "Mad", "Variance"), vocabulary(saved + SavedWord("5", "apple", "", "", 1), recent = false).map { it.word })
    }

    @Test fun itIsSharedAsLinesWithATab() =
        assertEquals("a b\tone two\n", vocabularyText(vocabulary(listOf(SavedWord("1", "a\tb", "one\n two", "", 1)), true)))
}
