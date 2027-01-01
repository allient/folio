package com.allient.folio

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.ExecutionException

/** A language model that could not be downloaded because the connection was cut (Crashlytics, 1.1.0). */
class LostConnectionTest {
    /** As ML Kit gives it: the socket's error lies several causes deep. */
    private val reset = Exception(ExecutionException(RuntimeException("Failed to download file group en-US", java.net.SocketException("Connection reset"))))

    @Test fun aCutConnectionIsTold() {
        assertTrue(reset.lostConnection())
        assertTrue(java.net.UnknownHostException().lostConnection())
        assertFalse(Exception(java.io.IOException("No space left on device")).lostConnection())
        assertFalse(IllegalStateException().lostConnection())
    }

    @Test fun itIsTriedOnceMore() = runBlocking {
        var tries = 0
        assertEquals("here", onceMore(0) { if (++tries == 1) throw reset else "here" })
        assertEquals(2, tries)
    }

    @Test fun neverAThirdTimeNorAfterAnotherError() = runBlocking {
        var tries = 0
        try { onceMore(0) { tries++; throw reset }; fail() } catch (error: Exception) { assertSame(reset, error) }
        assertEquals(2, tries)
        tries = 0
        try { onceMore(0) { tries++; error("full") }; fail() } catch (_: IllegalStateException) {}
        assertEquals(1, tries)
    }
}
