package com.allient.folio

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OwnEditsTest {
    private class Page

    @Test fun anOwnChangeComingBackIsNotNews() {
        val edits = OwnEdits<Page>(); val first = Page(); val second = Page()
        edits.sent(first); edits.sent(second)
        assertTrue(edits.returned(first), "An older own value must not replace a newer one")
        assertTrue(edits.returned(second))
        assertTrue(edits.returned(second), "Still own when it is read again")
    }

    @Test fun aChangeMadeElsewhereIsTaken() {
        val edits = OwnEdits<Page>(); val own = Page()
        assertFalse(edits.returned(Page()))
        edits.sent(own)
        assertFalse(edits.returned(Page()))
        assertFalse(edits.returned(own), "After a change made elsewhere, going back to an earlier value is news")
    }

    @Test fun skippedValuesAreForgotten() {
        val edits = OwnEdits<Page>(); val first = Page(); val second = Page()
        edits.sent(first); edits.sent(second)
        assertTrue(edits.returned(second))
        assertFalse(edits.returned(first))
    }
}
