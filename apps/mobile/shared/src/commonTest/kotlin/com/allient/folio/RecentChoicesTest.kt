package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RecentChoicesTest {
    @Test fun aChoiceMovesToTheFrontWithoutDuplicatesAndTheListStaysShort() {
        assertEquals(listOf("fr", "en-US", "de"), withRecentChoice(listOf("en-US", "de"), "fr"))
        assertEquals(listOf("de", "en-US"), withRecentChoice(listOf("en-US", "de"), "de"))
        assertEquals(listOf("a", "b", "c", "d"), withRecentChoice(listOf("b", "c", "d", "e"), "a"))
    }

    @Test fun searchMatchesAnyNameOrTagIgnoringCaseAndSurroundingSpaces() {
        assertTrue(matchesSearch(" germ ", "Deutsch", "German", "de-DE"))
        assertTrue(matchesSearch("DEUT", "Deutsch", "German", "de-DE"))
        assertTrue(matchesSearch("de-de", "Deutsch", "German", "de-DE"))
        assertTrue(matchesSearch("", "Deutsch"))
        assertFalse(matchesSearch("fran", "Deutsch", "German", "de-DE"))
    }

    @Test fun everyPlaceOfAWordIsFoundWhateverItsCapitals() {
        assertEquals(listOf(0..4, 10..14), searchPlaces("Solar and SOLAR", " solar "))
        assertEquals(emptyList(), searchPlaces("Solar", "moon"))
        assertEquals(emptyList(), searchPlaces("Solar", "  "))
    }
}
