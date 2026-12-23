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

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray = java.io.ByteArrayOutputStream().also { out ->
        java.util.zip.ZipOutputStream(out).use { zip -> entries.forEach { (name, bytes) -> zip.putNextEntry(java.util.zip.ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    }.toByteArray()
    private fun asset(name: String) = context.assets.open("fonts/hand/$name.ttf").use { it.readBytes() }

    @Test fun zipFromAFontSiteGivesTheRegularStyleOfEachFamily() {
        val regular = asset("Kalam"); val other = asset("Handlee")
        val added = add("fonts.zip", zip("OFL.txt" to "licence".toByteArray(), "__MACOSX/Caveat-Regular.ttf" to ByteArray(9),
            "Caveat/Caveat-Italic.ttf" to other, "Caveat/Caveat-VariableFont_wght.ttf" to real, "Caveat/static/Caveat-Bold.ttf" to other,
            "Caveat/static/Caveat_Condensed-Regular.ttf" to other,
            "Caveat/static/Caveat-Regular.ttf" to regular, "PatrickHand-Regular.ttf" to asset("PatrickHand")))
        assertArrayEquals(regular, (added as UserFonts.Result.Added).file.readBytes())
        assertEquals(listOf("Caveat", "Patrick Hand"), fonts.list().map(fonts::label))
        assertTrue(File(root, "user-fonts").listFiles().orEmpty().none { it.name.endsWith(".part") })
    }

    @Test fun zipThatIsHostileDamagedOrHasNoFontStoresNothingOutsideOrInside() {
        // Android 14 and later refuse the whole archive; before that the font is kept, inside the folder.
        add("x.zip", zip("../../evil-Regular.ttf" to real))
        assertTrue(stored().all { it.canonicalFile.parentFile == File(root, "user-fonts").canonicalFile })
        assertEquals(listOf("user-fonts"), root.list()!!.toList())
        fonts.list().forEach { it.delete() }
        val good = zip("Caveat.ttf" to real)
        listOf(zip("readme.txt" to ByteArray(20)), zip("Fake.ttf" to "text".toByteArray()), good.copyOf(good.size / 2)).forEach {
            assertEquals(UserFonts.Result.NoFontInZip, add("x.zip", it))
        }
        assertEquals(UserFonts.Result.TooLarge, add("bomb.zip", zip("Big.ttf" to real + ByteArray(UserFonts.MAX_BYTES))))
        assertTrue(stored().isEmpty())
    }

    @Test fun everyBundledAndGalleryFontHasItsFile() {
        HandFont.entries.forEach { assertTrue(it.name, it.preview(context) != android.graphics.Typeface.DEFAULT) }
        val names = GoogleFonts.gallery.map { it.name }
        assertEquals(names.size, names.toSet().size)
        assertTrue("Not offered twice", HandFont.entries.none { it.label in names })
        GoogleFonts.gallery.forEach { entry ->
            assertTrue(entry.name, context.assets.open(entry.preview).use(android.graphics.BitmapFactory::decodeStream) != null)
        }
        assertEquals("a b weight 700", GoogleFonts.cleanName("  a  b&weight=700 "))
    }

    /** Needs Google Play services and a connection; skipped without them. */
    @Test fun everyGalleryFontCanBeAddedFromGoogleFonts() {
        org.junit.Assume.assumeTrue(GoogleFonts.fetch(context, "Roboto") is GoogleFonts.Answer.Found)
        val missing = GoogleFonts.gallery.filter { fonts.addFromGoogle(context, it.name) !is UserFonts.Result.Added }.map { it.name }
        assertEquals(emptyList<String>(), missing)
        assertEquals(GoogleFonts.gallery.map { it.name }.toSet(), fonts.list().map(fonts::label).toSet())
        assertEquals(null, fonts.addFromGoogle(context, "Qwertyzxc Nofont"))
        assertTrue("Typed in lower case", fonts.addFromGoogle(context, "great vibes") is UserFonts.Result.Added)
    }
}
