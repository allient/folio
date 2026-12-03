package com.allient.folio

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fonts the user adds: only real TrueType and OpenType files are stored, under a safe name inside the app. */
class UserFontsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(context.cacheDir, "user-fonts-test-${System.nanoTime()}")
    private val fonts = UserFonts(File(root, "user-fonts"))
    private val real by lazy { context.assets.open("fonts/hand/Caveat.ttf").use { it.readBytes() } }

    @After fun clean() { root.deleteRecursively() }

    private fun add(name: String, bytes: ByteArray) = fonts.add(name, bytes.inputStream())
    private fun stored() = File(root, "user-fonts").listFiles().orEmpty().filter { it.extension == "ttf" }

    @Test fun realFontIsStoredAndListedUnderItsName() {
        val added = add("My Script.ttf", real) as UserFonts.Result.Added
        assertEquals("My Script", fonts.label(added.file))
        assertArrayEquals(real, added.file.readBytes())
        assertEquals(listOf(added.file), fonts.list())
    }

    @Test fun hostileNameStaysInsideTheFontFolder() {
        val added = add("../../shared_prefs/<evil>__x.ttf", real) as UserFonts.Result.Added
        assertEquals(File(root, "user-fonts").canonicalPath, added.file.parentFile!!.canonicalPath)
        assertTrue(fonts.label(added.file).none { it in "./\\<>" })
    }

    @Test fun addingTheSameFontAgainKeepsOneCopyAndShowsARemovedOneAgain() {
        val first = (add("A.ttf", real) as UserFonts.Result.Added).file
        fonts.remove(first)
        assertTrue(fonts.list().isEmpty())
        assertTrue("Removing keeps the file: notes may use it", first.isFile)
        assertEquals(first, (add("B.ttf", real) as UserFonts.Result.Added).file)
        assertEquals(listOf(first), fonts.list())
        assertEquals(1, stored().size)
    }

    @Test fun filesThatAreNotUsableFontsAreRejectedAndNothingIsStored() {
        val woff = "wOFF".toByteArray() + real.copyOfRange(4, real.size)
        val collection = "ttcf".toByteArray() + real.copyOfRange(4, real.size)
        listOf("just text".toByteArray(), ByteArray(0), woff, collection, real.copyOfRange(0, 600),
            byteArrayOf(0, 1, 0, 0) + ByteArray(5000)).forEach { bytes ->
            assertEquals(UserFonts.Result.NotAFont, add("x.ttf", bytes))
        }
        assertTrue(stored().isEmpty())
        assertTrue(File(root, "user-fonts").listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    @Test fun oversizedFileIsRejectedWithoutBeingKept() {
        assertEquals(UserFonts.Result.TooLarge, add("big.ttf", real + ByteArray(UserFonts.MAX_BYTES)))
        assertTrue(stored().isEmpty())
    }
}
