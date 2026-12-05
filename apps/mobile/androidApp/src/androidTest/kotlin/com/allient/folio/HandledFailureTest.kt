package com.allient.folio

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.FileNotFoundException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HandledFailureTest {
    /** Messages and causes can hold file names made from notebook titles: a report keeps only the type and where it happened. */
    @Test fun aReportedFailureCarriesNoMessageOrCause() {
        val original = FileNotFoundException("/data/exports/My private diary.folio").apply { initCause(IllegalStateException("diary page 3")) }
        val reported = HandledFailure(original)
        assertEquals("java.io.FileNotFoundException", reported.message)
        assertNull(reported.cause)
        assertFalse(reported.stackTraceToString().contains("diary"))
        assertArrayEquals(original.stackTrace, reported.stackTrace)
    }
}
