package com.allient.folio.desktop

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class OneFolioTest {
    private val data = createTempDirectory("one").toFile()
    @AfterTest fun clean() { data.deleteRecursively() }

    @Test fun aSecondFolioLeavesItsFileToTheFirst() {
        val first = OneFolio(data); val second = OneFolio(data)
        assertTrue(first.first()); assertNull(first.heard())
        assertFalse(second.first())
        second.ask(File("/notes/Ä heart.folio"))
        assertEquals(File("/notes/Ä heart.folio").absoluteFile, first.heard()?.file)
        assertNull(first.heard(), "once")
        second.ask(null)
        first.heard()!!.let { assertNull(it.file, "only to show itself") }
        first.close()
        assertTrue(second.first(), "the next one when the first has ended"); second.close()
    }

    /** Another process, as on Windows: the system must give the lock back even when it is killed. */
    @Test fun aFolioThatWasKilledDoesNotKeepTheNextOneOut() {
        val java = File(System.getProperty("java.home"), "bin/java").path
        val other = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), "com.allient.folio.desktop.OneFolioTestKt", data.path).redirectErrorStream(true).start()
        try {
            assertEquals("true", other.inputStream.bufferedReader().readLine())
            assertFalse(OneFolio(data).first())
            OneFolio(data).ask(File(data, "old.folio"))
            File(data, "asked").listFiles()!!.single().setLastModified(System.currentTimeMillis() - 60_000)
            OneFolio(data).ask(File(data, "new.folio"))
        } finally { other.destroyForcibly().waitFor() }
        val next = OneFolio(data)
        assertTrue(next.first()); assertEquals(1, File(data, "asked").list()!!.size, "what was asked long ago is not opened")
        assertEquals("new.folio", next.heard()?.file?.name, "but a file from this moment is not lost"); next.close()
    }
}

/** Holds the lock until it is killed. */
fun main(args: Array<String>) { println(OneFolio(File(args[0])).first()); Thread.sleep(60_000) }
