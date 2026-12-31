package com.allient.folio

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Dictionaries a person adds: made here in their own format, kept in a folder of the test. */
class StarDictionariesTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(base.cacheDir, "star-dictionaries")
    private val context = object : android.content.ContextWrapper(base) { override fun getFilesDir() = File(folder, "files").apply { mkdirs() } }
    private val store = StarDictionaries(context)

    @Before fun setUp() { folder.deleteRecursively(); folder.mkdirs() }
    @After fun tearDown() { folder.deleteRecursively() }

    private val articles = listOf("garden" to "A piece of ground for plants.", "Run" to "A score.", "run" to "To go fast.", "study" to "To learn.")
    private val index = ByteArrayOutputStream(); private val text = ByteArrayOutputStream()
    init {
        val out = DataOutputStream(index)
        articles.forEach { (word, article) -> out.write(word.toByteArray()); out.write(0); out.writeInt(text.size()); out.writeInt(article.toByteArray().size); text.write(article.toByteArray()) }
    }
    private fun synonyms() = ByteArrayOutputStream().also { val out = DataOutputStream(it); out.write("orchard".toByteArray()); out.write(0); out.writeInt(0) }.toByteArray()
    private fun packed(bytes: ByteArray) = ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(bytes) } }.toByteArray()
    private val about = "StarDict's dict ifo file\nversion=2.4.2\nbookname=Test words\nwordcount=4\nsametypesequence=m\n".toByteArray()
    private fun zip(vararg files: Pair<String, ByteArray>) = Uri.fromFile(File(folder, "words.zip").also { file ->
        ZipOutputStream(file.outputStream()).use { zip -> files.forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    })
    private fun texts(word: String) = store.find(word).map { it.word to it.parts.single().second }

    @Test fun aZippedDictionaryIsAddedReadAndRemoved() {
        // Android 14 refuses to open an archive with such a name at all.
        val outside = if (android.os.Build.VERSION.SDK_INT < 34) "../../" else ""
        assertEquals(1, store.add(listOf(zip("${outside}words/en.ifo" to about, "words/en.idx" to index.toByteArray(), "words/en.dict.dz" to packed(text.toByteArray()), "words/en.syn" to synonyms()))) { })
        assertEquals(listOf("Test words"), store.all().map { it.name })
        assertEquals(listOf("garden" to "A piece of ground for plants."), texts("Gardens"))
        assertEquals("The word as it is written comes first", listOf("run" to "To go fast.", "Run" to "A score."), texts("run"))
        assertEquals(listOf("study" to "To learn."), texts("studies"))
        assertEquals(listOf("orchard" to "A piece of ground for plants."), texts("orchard"))
        assertEquals(emptyList<Any>(), texts("' OR 1=1 --"))
        store.remove(store.all().single())
        assertEquals(emptyList<Any>(), store.all()); assertEquals(0, File(context.filesDir, "dictionaries").list()!!.size)
    }

    @Test fun looseFilesBelongTogetherByTheirName() {
        val files = mapOf("en.ifo" to about, "en.idx" to index.toByteArray(), "en.dict" to text.toByteArray()).map { (name, bytes) -> Uri.fromFile(File(folder, name).also { it.writeBytes(bytes) }) }
        assertEquals(1, store.add(files) { }); assertEquals(1, texts("garden").size)
    }

    @Test fun whatIsNoDictionaryLeavesNothingBehind() {
        val cut = index.toByteArray().copyOf(index.size() - 3)
        for (bad in listOf(zip("a.txt" to about), zip("en.ifo" to "nothing".toByteArray(), "en.idx" to index.toByteArray(), "en.dict" to text.toByteArray()), zip("en.ifo" to about, "en.idx" to cut, "en.dict" to text.toByteArray())))
            assertThrows(StarDictionaries.NotADictionary::class.java) { store.add(listOf(bad)) { } }
        assertThrows(IllegalStateException::class.java) { store.add(listOf(zip("en.ifo" to about, "en.idx" to index.toByteArray(), "en.dict" to text.toByteArray()))) { error("called off") } }
        assertEquals(0, File(context.filesDir, "dictionaries").list()!!.size)
    }

    @Test fun anArticleThatPointsOutsideIsLeftOut() {
        val out = ByteArrayOutputStream(); DataOutputStream(out).apply { write("far".toByteArray()); write(0); writeInt(1_000_000); writeInt(20); write("near".toByteArray()); write(0); writeInt(0); writeInt(8) }
        store.add(listOf(zip("en.ifo" to about, "en.idx" to out.toByteArray(), "en.dict" to text.toByteArray()))) { }
        assertEquals(emptyList<Any>(), texts("far")); assertEquals(1, texts("near").size)
    }
}
