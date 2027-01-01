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
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

/** The smart backup reads one consistent copy of the database a page at a time, next to an app that keeps saving. */
@RunWith(AndroidJUnit4::class)
class BackupSnapshotTest {
    private lateinit var sandbox: File
    private lateinit var context: Context
    private lateinit var folder: File
    private lateinit var store: LocalBackupStore
    private lateinit var storage: NotebookStorage

    @Before
    fun setUp() {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val id = UUID.randomUUID().toString()
        sandbox = File(target.cacheDir, "snapshot-tests-$id").apply { mkdirs() }
        context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(sandbox, "files").apply { mkdirs() }
            override fun getCacheDir(): File = File(sandbox, "cache").apply { mkdirs() }
            override fun getDatabasePath(name: String): File = File(sandbox, "db/$name").apply { parentFile!!.mkdirs() }
            override fun getSharedPreferences(name: String, mode: Int): SharedPreferences = target.getSharedPreferences("test-$id-$name", mode)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY)
            override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, handler: android.database.DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY, handler)
        }
        folder = File(sandbox, "backups").apply { mkdirs() }
        store = LocalBackupStore(context)
        store.configure(Uri.parse("content://test/tree/backups"), "Test", true)
        storage = NotebookStorage(context)
    }

    @After
    fun tearDown() {
        storage.close()
        store.preferences.edit().clear().commit()
        sandbox.deleteRecursively()
    }

    @Test
    fun aBackupDoesNotHoldTheLibraryInMemory() {
        // About 1.2 million points: one loaded copy is over 40 MB of heap.
        storage.save(listOf(note("a", pages = 12, strokes = 100, points = 500), note("b", pages = 12, strokes = 100, points = 500)))
        storage.close()
        storage = NotebookStorage(context)
        fun used(): Long { repeat(3) { Runtime.getRuntime().gc(); System.runFinalization(); Thread.sleep(100) }; return Runtime.getRuntime().let { it.totalMemory() - it.freeMemory() } }
        val before = used()
        var during = 0L
        run(files = NotebookFiles(context, beforeVerify = { during = used() }))
        assertTrue("heap grew by ${(during - before) / 1_000_000} MB", during - before < 25_000_000)
    }

    /** Same signature as the loaded library gives, so updating the app causes no backup of its own; same content too. */
    @Test
    fun theSignatureAndContentAreThoseOfTheLoadedLibrary() {
        val image = File(File(context.filesDir, "media").apply { mkdirs() }, "a.png").apply { writeText("image") }.absolutePath
        val notes = listOf(
            note("a", pages = 3).let { it.copy(folderId = "f", pages = it.pages + NotebookPage(id = "a-img", images = listOf(InkImage(path = image)))) },
            note("trashed").copy(deletedAt = 5, updatedAt = 9),
            Notebook(id = "inf", title = "Canvas", infiniteCanvas = true, canvasVersion = 1, pages = listOf(NotebookPage(id = "inf-page"))),
        )
        val library = LibrarySettings(folders = listOf(NoteFolder("f", "Folder", deletedAt = 3)), downloaded = setOf("x"))
        storage.save(notes, library)
        val loaded = ImportedLibrary(storage.load(), storage.loadLibrary())
        val noBooks = org.json.JSONObject().put("version", 2).put("documents", org.json.JSONArray()).toString()
        val expected = LocalBackupWorker.signature(loaded) { it(noBooks) }
        val live = context.getDatabasePath("knotes.db").readBytes()
        val outcome = run()
        assertArrayEquals("the live database is only read", live, context.getDatabasePath("knotes.db").readBytes())
        assertEquals(expected, store.read().signature)
        val archive = File((outcome as LocalBackupRunner.Outcome.Saved).version.id)
        NotebookFiles(context).verifyLibraryBackup(archive, loaded.notebooks)
        assertEquals(LocalBackupRunner.Outcome.Unchanged, run(force = false))
        assertNoSnapshotLeft()
    }

    /** An infinite canvas saved before canvas version 1 is migrated while it is read: its pages must be read once, not once per stroke. */
    @Test
    fun anOldMultiPageCanvasBacksUpQuickly() {
        storage.save(listOf(note("old", pages = 3, strokes = 600, points = 20)))
        storage.close()
        SQLiteDatabase.openDatabase(context.getDatabasePath("knotes.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { db ->
            val payload = db.rawQuery("SELECT payload FROM notebooks WHERE id = 'old'", null).use { it.moveToFirst(); org.json.JSONObject(it.getString(0)) }
            db.execSQL("UPDATE notebooks SET payload = ? WHERE id = 'old'", arrayOf(payload.put("infiniteCanvas", true).put("canvasVersion", 0).toString()))
        }
        storage = NotebookStorage(context)
        val started = System.currentTimeMillis()
        assertTrue(run() is LocalBackupRunner.Outcome.Saved)
        val seconds = (System.currentTimeMillis() - started) / 1000.0
        assertTrue("the backup took $seconds s", seconds < 8)
    }

    @Test
    fun aSaveWhileTheDatabaseIsCopiedNeverMixesOldAndNew() {
        val old = listOf(note("a", pages = 3), note("b", pages = 3))
        // New content, new page order, a page moved across notebooks and one notebook gone.
        val new = listOf(note("a", pages = 3, seed = 7).let { it.copy(pages = it.pages.reversed()) }, note("c", pages = 1))
        for (row in 1..8) {
            storage.save(old)
            var copied = 0
            val outcome = run(onRowCopied = { if (++copied == row) storage.save(new) })
            val archive = File((outcome as LocalBackupRunner.Outcome.Saved).version.id)
            assertEquals("save after row $row", content(new), content(restore(archive)))
            archive.delete()
        }
        assertNoSnapshotLeft()
    }

    @Test
    fun aSaveDuringExportSucceedsAndTheBackupKeepsTheCopiedState() {
        val old = listOf(note("a", pages = 3))
        storage.save(old)
        val outcome = run(files = NotebookFiles(context, beforeVerify = { storage.save(listOf(note("a", pages = 2, seed = 3))) }))
        assertEquals(content(old), content(restore(File((outcome as LocalBackupRunner.Outcome.Saved).version.id))))
        assertEquals(2, storage.load().single().pages.size)
    }

    /** Someone who never stops writing gets a backup too (Crashlytics, 1.0.66), and all of it is of one moment. */
    @Test
    fun aLibraryThatKeepsChangingIsBackedUpAsItWasAtOneMoment() {
        fun moving(seed: Int) = listOf(note("a", pages = 40, points = 200, seed = seed), note("b", pages = 1 + seed % 3, seed = seed))
        storage.save(moving(0))
        var seed = 0
        val saved = run(onRowCopied = { storage.save(moving(++seed)) }) as LocalBackupRunner.Outcome.Saved
        assertTrue(seed > 40)
        assertOneMoment(File(saved.version.id), ::moving)
        assertNoSnapshotLeft()

        var failure: Throwable? = null
        var saves = 0
        val running = java.util.concurrent.atomic.AtomicBoolean(true)
        val writer = Thread {
            val own = NotebookStorage(context)
            try { own.load(); while (running.get()) { own.save(moving(++saves)); Thread.sleep(5) } }
            catch (error: Throwable) { failure = error } finally { own.close() }
        }.apply { start() }
        try { repeat(5) { assertOneMoment(File((run() as LocalBackupRunner.Outcome.Saved).version.id), ::moving) } }
        finally { running.set(false); writer.join() }
        assertNull(failure)
        assertTrue(saves > 0)
    }

    /** A big save on a slow device keeps the database busy for longer than SQLite waits, 2.5 s (Crashlytics, 1.1.0). */
    @Test
    fun aSaveThatTakesLongDoesNotFailTheBackup() {
        val journal = File(context.getDatabasePath("knotes.db").path + "-journal")
        // The journal is filled only inside the save's transaction; between saves it can stay, empty.
        // While the database is copied, and while what was saved meanwhile is copied again.
        for (row in listOf(3, 8)) {
            storage.save(listOf(note("a", pages = 4)))
            val writing = java.util.concurrent.CountDownLatch(1)
            val slow = note("a", pages = 4, seed = 9).let { note -> note.copy(pages = object : AbstractList<NotebookPage>() {
                override val size get() = note.pages.size
                override fun get(index: Int): NotebookPage {
                    if (writing.count > 0 && journal.length() > 0) { writing.countDown(); Thread.sleep(3_500) }
                    return note.pages[index]
                }
            }) }
            var failure: Throwable? = null
            val saving = Thread { try { storage.save(listOf(slow)) } catch (error: Throwable) { failure = error } }
            var copied = 0
            val outcome = run(onRowCopied = {
                if (++copied == 2) storage.save(listOf(note("a", pages = 4, seed = 5)))
                if (copied == row) { saving.start(); assertTrue("the save is under way", writing.await(10, java.util.concurrent.TimeUnit.SECONDS)) }
            })
            saving.join(); assertNull(failure)
            val archive = File((outcome as LocalBackupRunner.Outcome.Saved).version.id)
            assertEquals("save after row $row", content(listOf(note("a", pages = 4, seed = 9))), content(restore(archive)))
            archive.delete()
        }
        assertNoSnapshotLeft()
    }

    private fun assertOneMoment(archive: File, library: (Int) -> List<Notebook>) {
        val restored = restore(archive)
        val seeds = restored.map { it.title.substringAfter(' ').toInt() }.distinct()
        assertEquals("every notebook of one save", 1, seeds.size)
        assertEquals(content(library(seeds.single())), content(restored))
    }

    @Test
    fun aPageThatCannotBeReadFailsTheBackup() {
        val previous = File(folder, "Folio-Backup-20200101-000000-000.folio").apply { writeText("previous") }
        storage.save(listOf(note("a", pages = 3)))
        listOf("not json", "", "{\"strokes\":[{\"points\":[{\"x\":1").forEach { payload ->
            raw { it.execSQL("UPDATE pages SET payload = ? WHERE position = 1", arrayOf(payload)) }
            try { run(); fail("Saved without a page: $payload") } catch (expected: Exception) {}
            assertEquals(listOf(previous.name), folder.list()!!.toList())
            assertNull(store.read().signature)
            assertNoSnapshotLeft()
        }
    }

    /** Android's default handler deletes the files of a corrupt database, attached ones too. */
    @Test
    fun aDamagedDatabaseIsLeftOnDisk() {
        storage.save(listOf(note("a", pages = 40, points = 200)))
        storage.close()
        val database = context.getDatabasePath("knotes.db")
        val bytes = database.readBytes()
        // Past the schema and the small tables, in the middle of the pages.
        bytes.fill(0x5A, bytes.size / 2, bytes.size / 2 + 32 * 1024)
        database.writeBytes(bytes)
        storage = NotebookStorage(context)
        try { run(); fail("Backed up a damaged database") } catch (expected: Exception) {}
        assertArrayEquals(bytes, database.readBytes())
        assertNoSnapshotLeft()
    }

    @Test
    fun theCopyIsCountedAsSpaceAndALeftoverCopyIsRemoved() {
        storage.save(listOf(note("a", pages = 4, points = 500)))
        ReaderStore(context).use { it.documents() }
        // Both databases are copied, so both count.
        val size = listOf("knotes.db", ReaderStore.DATABASE).sumOf { context.getDatabasePath(it).length() }
        var copied = 0
        val outcome = run(free = size, onRowCopied = { copied++ })
        assertTrue(outcome is LocalBackupRunner.Outcome.LowSpace)
        assertEquals("no copy without room for it", 0, copied)
        // Room for the archive alone is not enough: the copy of the database needs its own.
        assertTrue(run(free = LocalBackupRunner.MIN_FREE_BYTES) is LocalBackupRunner.Outcome.LowSpace)
        val leftover = File(context.cacheDir, "backup-snapshot-${UUID.randomUUID()}").apply { mkdirs() }
        File(leftover, "knotes.db").writeText("killed")
        assertTrue(run(free = LocalBackupRunner.MIN_FREE_BYTES + size) is LocalBackupRunner.Outcome.Saved)
        assertFalse(leftover.exists())
        assertNoSnapshotLeft()
    }

    private fun run(
        force: Boolean = true, files: NotebookFiles = NotebookFiles(context), free: Long = Long.MAX_VALUE / 4, onRowCopied: () -> Unit = {},
    ) = LocalBackupRunner(context, store, { DirectoryBackupFolder(folder) }, localFreeBytes = { free }, files = { files }, onRowCopied = onRowCopied).run(force)

    private fun note(id: String, pages: Int = 1, strokes: Int = 1, points: Int = 3, seed: Int = 0) = Notebook(
        id = id, title = "$id $seed", updatedAt = 1, createdAt = 1,
        pages = List(pages) { page -> NotebookPage(id = "$id-$page", strokes = List(strokes) { stroke ->
            InkStroke("Pen", 0xFF000000.toInt(), 3f, List(points) { InkPoint(((it + seed + page) % 997) / 1000f, (it % 991) / 1000f, .5f, it.toLong()) }, id = "s-$id-$page-$stroke")
        }) },
    )

    private fun restore(archive: File) = NotebookFiles(context).importLibraryBackup(Uri.fromFile(archive)).notebooks
    /** What a restore keeps, in page order. */
    private fun content(notes: List<Notebook>) = notes.sortedBy { it.title }.map { note ->
        note.title to note.pages.map { page -> page.strokes.map { stroke -> stroke.points.map { Math.round(it.x * 1000) } } }
    }

    private fun raw(change: (SQLiteDatabase) -> Unit) =
        SQLiteDatabase.openDatabase(context.getDatabasePath("knotes.db").path, null, SQLiteDatabase.OPEN_READWRITE).use(change)

    private fun assertNoSnapshotLeft() =
        assertEquals(emptyList<String>(), context.cacheDir.list().orEmpty().filter { it.startsWith("backup-snapshot-") })
}
