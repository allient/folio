package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReaderBookmarksTest {
    @Test
    fun aBookmarkIsNamedByTheFirstLineOfWordsOnItsPage() {
        assertEquals("Contents Preface", bookmarkPreview("\r\n  \r\n17\r\nContents   Preface . . . . . . . . 9\r\nChapter 1"))
        assertEquals("第一章", bookmarkPreview("第一章\n内容"))
        assertNull(bookmarkPreview("  \n 12 \n . . . "))
        assertNull(bookmarkPreview(""))
        assertEquals(120, bookmarkPreview("a".repeat(500))!!.length)
    }
}
