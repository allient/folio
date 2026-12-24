package com.allient.folio

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.github.luben.zstd.ZstdOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Decks made here in both of Anki's export formats, read back as pages. */
@RunWith(AndroidJUnit4::class)
class AnkiImportTest {
    private val context: Context = InstrumentationRegistry.getInstrumentation().targetContext
    private val folder = File(context.cacheDir, "anki-test")
    private val today = 20_000
    private val media = File(context.filesDir, "media")
    private lateinit var before: Set<String>

    @Before fun start() { folder.deleteRecursively(); folder.mkdirs(); before = media.list().orEmpty().toSet() }
    @After fun clean() { folder.deleteRecursively(); media.listFiles().orEmpty().filter { it.name !in before && it.name.endsWith("_anki") }.forEach(File::delete) }

    private fun picture(): ByteArray = ByteArrayOutputStream().also { out ->
        Bitmap.createBitmap(300, 200, Bitmap.Config.ARGB_8888).apply { eraseColor(0xFFCC5544.toInt()); compress(Bitmap.CompressFormat.PNG, 100, out) }
    }.toByteArray()

    private fun notes(db: SQLiteDatabase, extra: Int = 0) {
        db.execSQL("CREATE TABLE notes (id integer primary key, guid text, mid integer, mod integer, usn integer, tags text, flds text, sfld integer, csum integer, flags integer, data text)")
        db.execSQL("CREATE TABLE cards (id integer primary key, nid integer, did integer, ord integer, mod integer, usn integer, type integer, queue integer, due integer, ivl integer, factor integer, reps integer, lapses integer, left integer, odue integer, odid integer, flags integer, data text)")
        fun note(id: Int, mid: Int, vararg fields: String) = db.execSQL("INSERT INTO notes VALUES (?, 'g', ?, 0, 0, '', ?, '', 0, 0, '')", arrayOf<Any>(id, mid, fields.joinToString("\u001f")))
        fun card(id: Int, nid: Int, did: Int, ord: Int, type: Int, queue: Int, due: Long, ivl: Int = 0, factor: Int = 0, reps: Int = 0, lapses: Int = 0) =
            db.execSQL("INSERT INTO cards VALUES (?, ?, ?, ?, 0, 0, ?, ?, ?, ?, ?, ?, ?, 0, 0, 0, 0, '')", arrayOf<Any>(id, nid, did, ord, type, queue, due, ivl, factor, reps, lapses))
        note(1, 10, "Which artery supplies the <b>SA node</b>?", "Right coronary artery (60&nbsp;%)<br>Left circumflex (40&nbsp;%)")
        note(2, 10, "Name this", "The heart<br><img src=\"heart 1.png\">[sound:x.mp3]")
        note(3, 11, "{{c1::Digoxin}} blocks the {{c2::Na/K pump}}", "")
        card(1, 1, 7, 0, 2, 2, 990, 30, 2300, 6, 1)
        card(2, 2, 7, 0, 0, 0, 5)
        card(3, 3, 8, 0, 0, 0, 6)
        card(4, 3, 8, 1, 2, -1, 10, 3, 2500, 2, 0)
        repeat(extra) { note(100 + it, 10, "Question $it with a sentence that is long enough to need more than one line on the page, as many real cards do", "Answer $it"); card(100 + it, 100 + it, 7, 0, 0, 0, it.toLong()) }
    }

    private val created get() = (today - 1000) * 86_400L + 12 * 3600

    private fun legacy(extra: Int = 0): File {
        val file = File(folder, "old.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE col (id integer primary key, crt integer, models text, decks text)")
            val models = """{"10":{"type":0,"flds":[{"name":"Front"},{"name":"Back"}],"tmpls":[{"qfmt":"{{Front}}","afmt":"{{FrontSide}}<hr id=answer>{{Back}}"}]},
                "11":{"type":1,"flds":[{"name":"Text"},{"name":"Extra"}],"tmpls":[{"qfmt":"{{cloze:Text}}","afmt":"{{cloze:Text}}<br>{{Extra}}"}]}}"""
            db.execSQL("INSERT INTO col VALUES (1, $created, ?, ?)", arrayOf(models, """{"7":{"name":"Heart::Anatomy"},"8":{"name":"Heart::Drugs"}}"""))
            notes(db, extra)
        }
        return zip("old.apkg", "collection.anki2" to file.readBytes(), "media" to """{"0":"heart 1.png"}""".toByteArray(), "0" to picture())
    }

    private fun zstd(bytes: ByteArray) = ByteArrayOutputStream().also { out -> ZstdOutputStream(out).use { it.write(bytes) } }.toByteArray()
    private fun part(field: Int, bytes: ByteArray) = byteArrayOf((field shl 3 or 2).toByte()) + (if (bytes.size < 128) byteArrayOf(bytes.size.toByte()) else byteArrayOf((bytes.size and 127 or 128).toByte(), (bytes.size shr 7).toByte())) + bytes

    private fun newer(): File {
        val file = File(folder, "new.db")
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            db.execSQL("CREATE TABLE col (id integer primary key, crt integer, models text, decks text)")
            db.execSQL("INSERT INTO col VALUES (1, $created, '', '')")
            db.execSQL("CREATE TABLE notetypes (id integer PRIMARY KEY, name text NOT NULL COLLATE nocase , config blob)")
            db.execSQL("CREATE TABLE fields (ntid integer, ord integer, name text NOT NULL COLLATE nocase , config blob, PRIMARY KEY (ntid, ord)) WITHOUT ROWID")
            db.execSQL("CREATE UNIQUE INDEX idx_fields ON fields (name, ntid)")
            db.execSQL("CREATE TABLE templates (ntid integer, ord integer, name text NOT NULL COLLATE nocase , config blob, PRIMARY KEY (ntid, ord)) WITHOUT ROWID")
            db.execSQL("CREATE TABLE decks (id integer PRIMARY KEY, name text NOT NULL COLLATE nocase , common blob)")
            fun type(id: Int, cloze: Boolean, fields: List<String>, q: String, a: String) {
                db.execSQL("INSERT INTO notetypes VALUES (?, ?, ?)", arrayOf(id, "type $id", (if (cloze) byteArrayOf(8, 1) else ByteArray(0)) + part(3, ".card{}".toByteArray())))
                fields.forEachIndexed { i, name -> db.execSQL("INSERT INTO fields VALUES (?, ?, ?, x'')", arrayOf<Any>(id, i, name)) }
                db.execSQL("INSERT INTO templates VALUES (?, 0, 'Card 1', ?)", arrayOf(id, part(1, q.toByteArray()) + part(2, a.toByteArray())))
            }
            type(10, false, listOf("Front", "Back"), "{{Front}}", "{{FrontSide}}<hr id=answer>{{Back}}")
            type(11, true, listOf("Text", "Extra"), "{{cloze:Text}}", "{{cloze:Text}}<br>{{Extra}}")
            db.execSQL("INSERT INTO decks VALUES (7, ?, x''), (8, ?, x'')", arrayOf("Heart\u001fAnatomy", "Heart\u001fDrugs"))
            notes(db)
        }
        // Only Anki can make a table with its own collation, so its name is written into the finished file.
        val bytes = String(file.readBytes(), Charsets.ISO_8859_1).replace("COLLATE nocase ", "COLLATE unicase").toByteArray(Charsets.ISO_8859_1)
        assertTrue(String(bytes, Charsets.ISO_8859_1).contains("COLLATE unicase"))
        return zip("new.apkg", "meta" to byteArrayOf(8, 3), "collection.anki2" to ByteArray(10), "collection.anki21b" to zstd(bytes),
            "media" to zstd(part(1, part(1, "other.png".toByteArray())) + part(1, part(1, "heart 1.png".toByteArray()))), "0" to zstd(ByteArray(5)), "1" to zstd(picture()))
    }

    private fun zip(name: String, vararg entries: Pair<String, ByteArray>) = File(folder, name).also { file ->
        ZipOutputStream(file.outputStream()).use { zip -> entries.forEach { (entry, bytes) -> zip.putNextEntry(ZipEntry(entry)); zip.write(bytes); zip.closeEntry() } }
    }

    private fun check(deck: AnkiImport.Deck) {
        assertEquals(4, deck.cards)
        assertEquals(listOf("Heart / Anatomy", "Heart / Drugs"), deck.pages.map { it.outline })
        val (anatomy, drugs) = deck.pages
        assertEquals(listOf("Which artery supplies the SA node?", "Right coronary artery (60 %)\nLeft circumflex (40 %)", "Name this", "The heart"), anatomy.texts.map { it.text })
        assertEquals(listOf("[…] blocks the Na/K pump", "Digoxin", "Digoxin blocks the […]", "Na/K pump"), drugs.texts.map { it.text })
        assertEquals("a card suspended in Anki is not asked", 1, drugs.blocks.size)
        val review = SpacedRepetition.decode(anatomy.blocks[0].review)!!
        assertEquals(SpacedRepetition.Review(today - 10, 30, 2300, 6, 1), review)
        assertEquals("", anatomy.blocks[1].review)
        val image = anatomy.images.single()
        assertTrue(File(image.path).isFile && File(image.path).canonicalPath.startsWith(media.canonicalPath))
        assertEquals(1.5f, image.width / image.height, .01f)
        // Each cover lies over its whole answer and never over the question above it.
        val cover = anatomy.blocks[1]
        assertTrue(cover.x < image.x && cover.y + cover.height > image.y + image.height && cover.x + cover.width > image.x + image.width)
        for (page in deck.pages) for (block in page.blocks) assertTrue(block.x >= 0 && block.y >= 0 && block.x + block.width <= 1 && block.y + block.height <= 1)
    }

    private fun save(page: NotebookPage, name: String) {
        val picture = Bitmap.createBitmap(1000, 1000, Bitmap.Config.ARGB_8888)
        val images = page.images.associate { it.path to android.graphics.BitmapFactory.decodeFile(it.path) }
        NotebookRenderer.drawPage(Canvas(picture), page, 1000, 1000, context.filesDir, imageBitmaps = images)
        File(context.cacheDir, name).outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun readsTheOlderFormat() = check(AnkiImport(context).read(legacy(), today))

    @Test fun readsTheNewerFormat() = check(AnkiImport(context).read(newer(), today))

    @Test fun aLongDeckFillsPagesWithoutOverlap() {
        val deck = AnkiImport(context).read(legacy(extra = 60), today)
        assertEquals(64, deck.cards)
        assertTrue("several cards share a page: ${deck.pages.size}", deck.pages.size in 8..20)
        for (page in deck.pages) page.blocks.sortedBy { it.y }.zipWithNext { a, b -> assertTrue(a.y + a.height < b.y) }
        save(deck.pages.first(), "anki-test.png")
    }

    @Test fun aHugeAnswerStaysOnItsPage() {
        val side = AnkiSide(List(400) { "line $it" }.joinToString("\n"))
        val page = AnkiPages(emptyMap()).layOut(listOf(AnkiPages.Card(AnkiSide("Q"), side, "", ""))).single()
        assertTrue(page.texts.last().text.endsWith("…"))
        assertTrue(page.blocks.single().let { it.y + it.height <= 1f })
    }

    @Test fun otherFilesAreRefusedAndLeaveNothingBehind() {
        val before = media.list().orEmpty().toSet(); val cache = context.cacheDir.list().orEmpty().toSet()
        val text = File(folder, "x.apkg").apply { writeText("not a zip") }
        assertThrows(UserInputException::class.java) { AnkiImport(context).read(text, today) }
        assertThrows(UserInputException::class.java) { AnkiImport(context).read(zip("y.apkg", "hello" to ByteArray(3)), today) }
        assertThrows(UserInputException::class.java) { AnkiImport(context).read(zip("z.apkg", "collection.anki2" to ByteArray(5000) { 7 }), today) }
        assertEquals(before, media.list().orEmpty().toSet())
        assertFalse(context.cacheDir.list().orEmpty().any { it !in cache && it.startsWith("anki-") && it != "anki-test" })
    }
}
