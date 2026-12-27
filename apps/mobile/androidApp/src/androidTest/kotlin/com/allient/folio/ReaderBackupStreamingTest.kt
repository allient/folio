package com.allient.folio

import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import com.allient.folio.reader.AnnotationKind
import com.allient.folio.reader.ReaderAnnotation
import com.allient.folio.reader.ReaderDocument
import com.github.luben.zstd.Zstd
import com.github.luben.zstd.ZstdInputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** `library.json` is written, verified and restored piece by piece, so reader annotations are not capped at 32 MiB. */
@RunWith(AndroidJUnit4::class)
class ReaderBackupStreamingTest {
    private val sandboxes = mutableListOf<File>()
    private val preferences = mutableListOf<Context>()
    private lateinit var context: Context
    private lateinit var folder: File

    @Before
    fun setUp() {
        context = sandbox()
        folder = File(context.cacheDir.parentFile, "backups").apply { mkdirs() }
        LocalBackupStore(context).configure(Uri.parse("content://test/tree/backups"), "Test", true)
    }

    @After
    fun tearDown() {
        preferences.forEach { LocalBackupStore(it).preferences.edit().clear().commit() }
        sandboxes.forEach { it.deleteRecursively() }
    }

    private fun sandbox(): Context {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        val root = File(target.cacheDir, "reader-backup-tests-$id").apply { mkdirs() }.also(sandboxes::add)
        return object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(root, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(root, "cache").apply { mkdirs() }
            override fun getDatabasePath(name: String): File = File(root, "db/$name").apply { parentFile!!.mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = target.getSharedPreferences("test-$id-$name", mode)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, handler: android.database.DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY, handler)
        }.also(preferences::add)
    }

    /** S12, S13: about 70 MB of annotations back up, verify and restore equal without being held in memory. */
    @Test
    fun annotationsFarAbove32MiBBackUpVerifyAndRestoreEqual() {
        assertTrue("heap ${Runtime.getRuntime().maxMemory()}", Runtime.getRuntime().maxMemory() <= 512L * 1024 * 1024)
        fill(context, books = 2, perBook = 250)
        val before = used()
        var during = 0L
        val started = System.currentTimeMillis()
        val archive = backUp(NotebookFiles(context, beforeVerify = { during = used() }))
        val backedUp = System.currentTimeMillis()
        val size = libraryJsonBytes(archive)
        assertTrue("library.json was $size", size > 64L * 1024 * 1024)
        assertTrue("export held ${(during - before) / 1_000_000} MB", during - before < 25_000_000)
        val target = sandbox()
        val idle = used()
        var calls = 0
        var restoring = 0L
        val restoreStarted = System.currentTimeMillis()
        NotebookFiles(target).importLibraryBackup(Uri.fromFile(archive)) { if (++calls % 100 == 0) restoring = maxOf(restoring, used()) }
        assertTrue("restore was not sampled", restoring > 0)
        assertTrue("restore held ${(restoring - idle) / 1_000_000} MB", restoring - idle < 25_000_000)
        android.util.Log.i("ReaderBackupStreamingTest", "library.json $size bytes, archive ${archive.length()} bytes, backup ${backedUp - started} ms, " +
            "restore ${System.currentTimeMillis() - restoreStarted} ms (with sampling), heap growth: export ${during - before}, restore ${restoring - idle} bytes")
        assertSameReader(context, target)
    }

    /** The user annotates while a backup runs: neither fails, and the backup is of the moment it started. */
    @Test
    fun annotatingDuringABackupNeverFailsAndTheBackupKeepsOneMoment() {
        fill(context, books = 2, perBook = 20, points = 2_000)
        val expected = sandbox().also { NotebookFiles(it).importLibraryBackup(Uri.fromFile(backUp())) }
        var failure: Throwable? = null
        var writes = 0
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val writer = Thread {
            try { ReaderStore(context).use { store -> while (running.get()) {
                store.saveAnnotation(annotation("later-${writes++}", "hash-${writes % 2}"))
                store.updatePosition("hash-0", "p$writes", .5)
                Thread.sleep(2)
            } } } catch (error: Throwable) { failure = error }
        }
        var atCopy = 0
        val archive = try {
            backUp(NotebookFiles(context, beforeVerify = {
                // Written after the copy was made, so it must not be in the archive.
                ReaderStore(context).use { it.saveAnnotation(annotation("after-copy", "hash-1")) }
                writer.start(); Thread.sleep(500); atCopy = writes
            }))
        } finally { running.set(false); writer.join() }
        assertNull(failure)
        assertTrue("saves during the backup: $atCopy", atCopy > 10)
        val target = sandbox()
        NotebookFiles(target).importLibraryBackup(Uri.fromFile(archive))
        ReaderStore(expected).use { first -> ReaderStore(target).use { second ->
            assertEquals(first.documents().map { it.contentHash }.sorted(), second.documents().map { it.contentHash }.sorted())
            assertEquals(40, second.documents().sumOf { second.annotations(it.id).size })
        } }
        assertTrue(context.cacheDir.listFiles().orEmpty().none { it.name.startsWith("backup-snapshot-") })
    }

    /** What a connected computer is told of the books: read again only when it changed, and never the points of the ink. */
    @Test
    fun marksForAComputerFollowTheReader() {
        fill(context, books = 2, perBook = 20, points = 2_000)
        val told = java.util.concurrent.LinkedBlockingQueue<List<SharedBook>>()
        fun next() = requireNotNull(told.poll(20, java.util.concurrent.TimeUnit.SECONDS)) { "nothing was told" }
        ReaderStore(context).use { store -> SharedBooks(context) { told += it }.use {
            val first = next(); assertEquals(2, first.size)
            BookMarks(first[0].text()!!).let { assertEquals(listOf(2), it.ink); assertTrue(it.marks.isEmpty()) }
            assertTrue(first[0].text()!!.length < 1_000); assertEquals(first[0].name, LibraryFeed.pageName(first[0].text()!!.toByteArray()))
            // More ink on a page that has some, and turning pages, change nothing a computer sees.
            store.saveAnnotation(annotation("more", "hash-0")); assertNull(told.poll(3, java.util.concurrent.TimeUnit.SECONDS))
            store.saveAnnotation(ReaderAnnotation("h", "hash-0", AnnotationKind.HIGHLIGHT, """{"page":3,"rects":[[0,0,1,1]]}""", "marked words", "mine", -1, 5, 5))
            val second = next().associateBy { it.id }; val before = first.associateBy { it.id }
            assertEquals(before.getValue("hash-1").name, second.getValue("hash-1").name); assertNotEquals(before.getValue("hash-0").name, second.getValue("hash-0").name)
            BookMarks(second.getValue("hash-0").text()!!).marks.single().run { assertEquals(listOf("highlight", "marked words", "mine", 4), listOf(kind, quote, note, page)) }
            store.deleteAnnotation("h"); assertEquals(before.getValue("hash-0").name, next().first { it.id == "hash-0" }.name)
            store.saveDocument(store.document("hash-1")!!.copy(deletedAt = 9)); assertEquals(listOf("hash-0"), next().map { it.id })
        } }
        assertTrue(ReaderStore.watchers.none { it is SharedBooks })
    }

    @Test
    fun readerLimitsApplyToExportAndRestoreAndCancellingARestoreChangesNothing() {
        fill(context, books = 1, perBook = 5, points = 500)
        ReaderStore(context).use { it.saveDocument(book("long").copy(author = "a".repeat(200_000))) }
        val archive = backUp()
        val target = sandbox()
        ReaderStore(target).use { it.saveDocument(book("other")) }
        val before = rows(target)
        listOf(BackupLimits(annotationChars = 1_000), BackupLimits(bookChars = 50_000), BackupLimits(metadataBytes = 50_000)).forEach { limits ->
            try { NotebookFiles(context, limits).exportLibraryBackup(emptyList(), LibrarySettings()); fail("Exported over $limits") }
            catch (expected: IllegalArgumentException) { assertNotNull(expected.findUserMessage()) }
            try { NotebookFiles(target, limits).importLibraryBackup(Uri.fromFile(archive)); fail("Restored over $limits") }
            catch (expected: IllegalArgumentException) { assertNotNull(expected.findUserMessage()) }
            assertEquals(before, rows(target))
        }
        listOf<() -> Throwable>({ kotlin.coroutines.cancellation.CancellationException("stop") }, { OutOfMemoryError("test") }).forEach { failure ->
            var calls = 0
            // The third annotation: books and two marks are already written inside the transaction.
            try { NotebookFiles(target).importLibraryBackup(Uri.fromFile(archive)) { if (++calls == 3) throw failure() }; fail("Restored") }
            catch (expected: Exception) {}
            assertEquals(3, calls)
            assertEquals(before, rows(target))
        }
    }

    /** A stored annotation can be larger than Android's 2 MB cursor window. */
    @Test
    fun anAnnotationLargerThanACursorWindowIsBackedUpAndRead() {
        ReaderStore(context).use { store ->
            store.saveDocument(book("big"))
            store.saveAnnotation(annotation("huge", "big", anchor = JSONObject().put("page", 0)
                .put("points", JSONArray("[[0.1,0.1],[0.2,0.2]]")).put("pad", "€".repeat(1_900_000)).toString()))
        }
        val archive = backUp()
        val target = sandbox()
        NotebookFiles(target).importLibraryBackup(Uri.fromFile(archive))
        assertSameReader(context, target)
    }

    /** S15: the signature is the one the whole-string implementation of 1.0.24 gave. */
    @Test
    fun theSignatureIsThatOfTheWholeStringSnapshot() {
        ReaderStore(context).use { store ->
            // Equal times: the order of ties is part of the bytes.
            listOf("b", "a", "c").forEach { store.saveDocument(book(it).copy(openedAt = 7, folderId = "gone".takeIf { _ -> it == "a" }, progress = .25)) }
            store.saveDocument(book("empty").copy(openedAt = 9, author = "Ünï \"quoted\" / 😀"))
            listOf("z", "y", "x").forEach { store.saveAnnotation(annotation(it, "a", note = "n/\u0001 😀")) }
            store.saveAnnotation(annotation("w", "b"))
            store.saveAnnotation(annotation("y", "a", note = "replaced"))
        }
        val storage = NotebookStorage(context)
        storage.save(listOf(Notebook(id = "n", title = "N")), LibrarySettings(folders = listOf(NoteFolder("f", "F"))))
        val library = ImportedLibrary(storage.load(), storage.loadLibrary())
        storage.close()
        val whole = wholeSnapshot(context)
        val expected = LocalBackupWorker.signature(library) { it(whole) }
        val outcome = LocalBackupRunner(context, LocalBackupStore(context), { DirectoryBackupFolder(folder) }).run(force = true)
        assertTrue(outcome is LocalBackupRunner.Outcome.Saved)
        assertEquals(expected, LocalBackupStore(context).read().signature)
        assertEquals(LocalBackupRunner.Outcome.Unchanged, LocalBackupRunner(context, LocalBackupStore(context), { DirectoryBackupFolder(folder) }).run(force = false))
        // The reader part of the archive is that snapshot, with the book of a missing folder unfiled.
        val written = JSONObject(libraryJson(File((outcome as LocalBackupRunner.Outcome.Saved).version.id))).getJSONObject("reader")
        val old = JSONObject(wholeSnapshot(context)).also { reader ->
            val books = reader.getJSONArray("documents")
            (0 until books.length()).forEach { books.getJSONObject(it).remove("folderId") }
        }
        assertEquals(old.toString(), written.toString())
    }

    /** S14: nothing of a failed restore stays in the reader database. */
    @Test
    fun aFailedRestoreLeavesTheReaderDatabaseUnchanged() {
        fill(context, books = 2, perBook = 5, points = 10)
        val archive = backUp()
        val target = sandbox()
        ReaderStore(target).use { store ->
            // The same book as in the archive, with a mark of its own, and another book.
            store.saveDocument(book("hash-0").copy(id = "kept", folderId = null))
            store.saveAnnotation(annotation("mine", "kept"))
            store.saveDocument(book("other"))
        }
        val before = rows(target)
        fun last(reader: JSONObject): JSONArray = reader.getJSONArray("documents").getJSONObject(1).getJSONArray("annotations")
        val broken = listOf<Pair<String, (JSONObject) -> Unit>>(
            "unknown kind" to { last(it).getJSONObject(4).put("kind", "NOPE") },
            "invalid geometry" to { last(it).getJSONObject(4).put("anchor", "{\"page\":999}") },
            "not an object" to { last(it).put(7) },
            "no annotations" to { it.getJSONArray("documents").getJSONObject(1).remove("annotations") },
            "duplicate book" to { it.getJSONArray("documents").put(it.getJSONArray("documents").getJSONObject(0)) },
        )
        broken.forEach { (what, change) ->
            val damaged = rewritten(archive) { text -> JSONObject(text).also { change(it.getJSONObject("reader")) }.toString() }
            try { NotebookFiles(target).importLibraryBackup(Uri.fromFile(damaged)); fail("Restored: $what") } catch (expected: Exception) {}
            assertEquals(what, before, rows(target))
        }
        val cut = rewritten(archive) { it.dropLast(40) }
        try { NotebookFiles(target).importLibraryBackup(Uri.fromFile(cut)); fail("Restored a cut index") } catch (expected: Exception) {}
        assertEquals(before, rows(target))
        assertEquals(emptyList<String>(), File(target.filesDir, "media").listFiles().orEmpty().map { it.name }.filter { it != "reader" })
        NotebookFiles(target).importLibraryBackup(Uri.fromFile(archive))
        ReaderStore(target).use { store ->
            assertEquals(3, store.documents().size)
            assertEquals(setOf("mine", "a-0-0", "a-0-1", "a-0-2", "a-0-3", "a-0-4"), store.annotations("kept").map { it.id }.toSet())
        }
    }

    @Test
    fun verificationRejectsReaderDataThatDiffers() {
        fill(context, books = 2, perBook = 3, points = 10)
        val archive = backUp()
        ReaderStore(context).use { it.openSnapshot() }.use { copy ->
            val files = NotebookFiles(context)
            files.verifyLibraryBackup(archive, emptyList(), reader = copy)
            fun books(reader: JSONObject) = reader.getJSONArray("documents")
            fun marks(reader: JSONObject) = books(reader).getJSONObject(1).getJSONArray("annotations")
            listOf<Pair<String, (JSONObject) -> Unit>>(
                "a mark missing" to { marks(it).remove(0) },
                "a mark changed" to { marks(it).getJSONObject(0).put("note", "changed") },
                "a mark on another book" to { books(it).getJSONObject(0).getJSONArray("annotations").put(marks(it).remove(0)) },
                "a book changed" to { books(it).getJSONObject(0).put("title", "changed") },
                "a book missing" to { books(it).remove(0) },
                "no reader" to { it.remove("documents"); it.put("documents", JSONArray()) },
            ).forEach { (what, change) ->
                val damaged = rewritten(archive) { text -> JSONObject(text).also { change(it.getJSONObject("reader")) }.toString() }
                try { files.verifyLibraryBackup(damaged, emptyList(), reader = copy); fail("Verified: $what") }
                catch (expected: java.io.IOException) { assertEquals(what, R.string.error_backup_verify, expected.findUserMessage()?.messageRes) }
            }
        }
    }

    // Fixtures

    private fun book(hash: String) = ReaderDocument(hash, "Book $hash", format = "pdf", path = "", contentHash = hash, pageCount = 50, openedAt = 3, createdAt = 2)

    private fun annotation(id: String, documentId: String, note: String = "", anchor: String = anchor(2)) =
        ReaderAnnotation(id, documentId, AnnotationKind.INK, anchor, "quote", note, -1, 5, 5)

    private fun anchor(points: Int) = JSONObject().put("page", 1).put("points", JSONArray().apply {
        repeat(points) { put(JSONArray().put((it % 997) / 1000.0).put(((it * 7) % 991) / 1000.0)) }
    }).toString()

    private fun fill(context: Context, books: Int, perBook: Int, points: Int = 10_000) {
        val anchor = anchor(points)
        ReaderStore(context).use { store ->
            repeat(books) { book ->
                store.saveDocument(book("hash-$book"))
                repeat(perBook) { store.saveAnnotation(annotation("a-$book-$it", "hash-$book", anchor = anchor)) }
            }
        }
    }

    private fun backUp(files: NotebookFiles = NotebookFiles(context)): File {
        val outcome = LocalBackupRunner(context, LocalBackupStore(context), { DirectoryBackupFolder(folder) }, files = { files }).run(force = true)
        return File((outcome as LocalBackupRunner.Outcome.Saved).version.id)
    }

    private fun used(): Long {
        repeat(3) { Runtime.getRuntime().gc(); System.runFinalization(); Thread.sleep(100) }
        return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() }
    }

    /** One annotation of each side at a time; a restored book gets a new id. */
    private fun assertSameReader(expected: Context, actual: Context) {
        ReaderStore(expected).use { source -> ReaderStore(actual).use { copy ->
            val books = copy.documents().associateBy { it.contentHash }
            assertEquals(source.documents().map { it.contentHash }.toSet(), books.keys)
            source.documents().forEach { book ->
                val restored = books.getValue(book.contentHash)
                assertEquals(book.copy(id = restored.id), restored)
                val theirs = source.annotations(book.id)
                val ours = copy.annotations(restored.id).associateBy { it.id }
                assertEquals(theirs.size, ours.size)
                theirs.forEach { assertTrue("annotation ${it.id} differs", it.copy(documentId = restored.id) == ours[it.id]) }
            }
        } }
    }

    private fun rows(context: Context): List<String> =
        SQLiteDatabase.openDatabase(context.getDatabasePath("knotes-reader.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            listOf("documents", "annotations").flatMap { table ->
                db.rawQuery("SELECT * FROM $table ORDER BY id", null).use { cursor ->
                    buildList { while (cursor.moveToNext()) add((0 until cursor.columnCount).joinToString("|") { cursor.getString(it) }) }
                }
            }
        }

    /** `ReaderStore.snapshot().toString()` as 1.0.24 had it: the reference for the bytes. */
    private fun wholeSnapshot(context: Context): String = ReaderStore(context).use { store ->
        JSONObject().put("version", 2).put("documents", JSONArray().apply {
            store.documents().forEach { doc -> put(LegacyReaderJson.writeDocument(doc)
                .put("path", "")
                .put("cover", JSONObject().put("path", ""))
                .put("sourceUri", doc.sourceUri)
                .put("annotations", JSONArray().apply { store.annotations(doc.id).forEach { put(LegacyReaderJson.writeAnnotation(it)) } })) }
        }).toString()
    }

    private fun libraryJson(archive: File): String = ZipFile(archive).use { zip ->
        ZstdInputStream(zip.getInputStream(zip.getEntry("library.json.zst"))).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun libraryJsonBytes(archive: File): Long = ZipFile(archive).use { zip ->
        ZstdInputStream(zip.getInputStream(zip.getEntry("library.json.zst"))).use { input ->
            val buffer = ByteArray(65536); var total = 0L
            while (true) { val count = input.read(buffer); if (count < 0) break; total += count }
            total
        }
    }

    private fun rewritten(archive: File, change: (String) -> String): File {
        val target = File(context.cacheDir, "damaged-${UUID.randomUUID()}.folio")
        ZipFile(archive).use { zip -> ZipOutputStream(target.outputStream()).use { out ->
            zip.entries().asSequence().forEach { entry ->
                var bytes = zip.getInputStream(entry).use { it.readBytes() }
                if (entry.name == "library.json.zst") bytes = Zstd.compress(change(libraryJson(archive)).toByteArray(Charsets.UTF_8), 3)
                out.putNextEntry(ZipEntry(entry.name)); out.write(bytes); out.closeEntry()
            }
        } }
        return target
    }
}
