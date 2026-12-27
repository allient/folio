package com.allient.folio

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Folder sync on real files: what goes out, what comes in, and what is left alone. The rules themselves are in the shared `FolderSyncTest`. */
@RunWith(AndroidJUnit4::class)
class FolderSyncFilesTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var sandbox: File
    private lateinit var shared: File
    private val devices = mutableListOf<Device>()
    private val stores = mutableListOf<ViewModelStore>()

    @Before fun setUp() {
        sandbox = File(instrumentation.targetContext.cacheDir, "sync-tests-${UUID.randomUUID()}").apply { mkdirs() }
        shared = File(sandbox, "Sync").apply { mkdirs() }
    }

    @After fun tearDown() {
        instrumentation.runOnMainSync { stores.forEach { it.clear() } }
        devices.forEach { it.memory.close() }
        sandbox.deleteRecursively()
    }

    private fun isolated(name: String): Context = object : ContextWrapper(instrumentation.targetContext) {
        private val root = File(sandbox, name)
        override fun getApplicationContext(): Context = this
        override fun getFilesDir() = File(root, "files").apply { mkdirs() }
        override fun getCacheDir() = File(root, "cache").apply { mkdirs() }
        override fun getNoBackupFilesDir() = File(root, "no-backup").apply { mkdirs() }
        override fun getSharedPreferences(name: String, mode: Int) = instrumentation.targetContext.getSharedPreferences("test-${sandbox.name}-$name", mode)
        override fun getDatabasePath(name: String) = (if (name.startsWith("/")) File(name) else File(root, "db/$name")).apply { parentFile!!.mkdirs() }
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
            SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY)
        override fun openOrCreateDatabase(name: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
            SQLiteDatabase.openDatabase(getDatabasePath(name).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler)
    }

    /** A device with a library in memory and everything else real. */
    private inner class Device(val name: String) {
        val context = isolated(name)
        val files = NotebookFiles(context)
        var memory = SyncDatabase(context)
        var digests = SyncDigests()
        @Volatile var notes = listOf<Notebook>()
        @Volatile var settings = LibrarySettings()
        var open: String? = null
        var directory: SyncDirectory = FileSyncDirectory(shared)
        private val main = Handler(Looper.getMainLooper())
        var host = SyncHost({ done -> main.post { done(notes to settings) } }, { change, done -> main.post {
            val next = change(notes, settings)
            if (next != null) { notes = next.first; settings = next.second }
            done(next != null)
        } }, { it != open }, { main.post(it) })

        init { devices += this }
        fun sync(asked: Boolean = false, checkActive: () -> Unit = {}) = FolderSyncModel.run(context, host, directory, memory, files, digests, asked, checkActive)
        /** The app starts again: only what is on disk is left. */
        fun restart() { memory.close(); memory = SyncDatabase(context); digests = SyncDigests() }
        fun media(name: String, bytes: ByteArray) = File(context.filesDir, "media/$name").apply { parentFile!!.mkdirs(); writeBytes(bytes) }.path
        fun edit(id: String, change: (Notebook) -> Notebook) { notes = notes.map { if (it.id == id) change(it) else it } }
        fun write(id: String, x: Float) = edit(id) { note -> note.copy(updatedAt = System.currentTimeMillis(), pages = note.pages.mapIndexed { i, page -> if (i == 0) page.copy(strokes = page.strokes + stroke(x)) else page }) }
        fun xs(id: String) = notes.first { it.id == id }.pages[0].strokes.map { it.points[0].x }
    }

    private fun stroke(x: Float) = InkStroke("Pen", 0xFF232927.toInt(), 3f, listOf(InkPoint(x, .2f, .5f, 1), InkPoint(x + .1f, .3f, .6f, 9)))
    private fun note(id: String, title: String = "Note $id", x: Float = .25f) = Notebook(id, title, 10, listOf(NotebookPage("$id-page", listOf(stroke(x)))))
    private fun folioFiles() = shared.listFiles()!!.filter { it.name.endsWith(".folio") }.sortedBy { it.name }
    private fun states() = shared.listFiles()!!.map { Triple(it.name, it.length(), it.lastModified()) }.toSet()

    @Test fun aNoteTravelsWithItsFilesAndItsFolder() {
        val a = Device("a"); val b = Device("b")
        val picture = ByteArray(5000) { (it * 7).toByte() }; val sound = ByteArray(900) { it.toByte() }
        a.settings = LibrarySettings(listOf(NoteFolder("folder-1", "School"), NoteFolder("folder-2", "Física", parentId = "folder-1")))
        a.notes = listOf(note("n1", "Óptica: 1/2").let { note -> note.copy(folderId = "folder-2", favorite = true, openedAt = 77, tags = listOf("exam"),
            pages = listOf(note.pages[0].copy(images = listOf(InkImage("i1", a.media("p.png", picture))), texts = listOf(InkText("t1", "words", fontFiles = listOf(a.media("f.ttf", sound)))))),
            attachments = listOf(NoteAttachment("s1", "Class", a.media("s.m4a", sound), "audio/mp4"))) })
        assertEquals(1, a.sync().written)
        assertEquals("Óptica_ 1_2 [n1].folio", folioFiles().single().name)
        assertEquals(1, b.sync().taken)
        val here = a.notes.single(); val there = b.notes.single()
        assertEquals(listOf("School", "Física"), SyncNotes.folders(b.settings, there.folderId))
        assertEquals(0L, there.openedAt)
        val images = there.pages[0].images
        assertArrayEquals(picture, File(images[0].path).readBytes())
        assertArrayEquals(sound, File(there.attachments[0].path).readBytes())
        assertTrue(images[0].path.startsWith(b.context.filesDir.path))
        // The same note, ids and all, but for where its files are.
        fun plain(note: Notebook) = note.copy(openedAt = 0, lastViewedPageId = null, folderId = null, attachments = note.attachments.map { it.copy(path = "") },
            pages = note.pages.map { page -> page.copy(images = page.images.map { it.copy(path = "") }, texts = page.texts.map { it.copy(fontFiles = emptyList()) }) })
        assertEquals(plain(here), plain(there))
        val before = states()
        repeat(2) { devices.forEach { assertFalse(it.sync().changed) } }
        assertEquals(before, states())
    }

    @Test fun aChangeReplacesTheNoteInPlaceAndKnownFilesAreNotStoredAgain() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("n1").let { it.copy(pages = listOf(it.pages[0].copy(images = listOf(InkImage("i1", a.media("p.png", ByteArray(3000))))))) })
        a.sync(); b.sync()
        b.edit("n1") { it.copy(openedAt = 5, lastViewedPageId = "n1-page") }
        a.write("n1", .5f); a.edit("n1") { it.copy(title = "Renamed") }
        assertEquals(1, a.sync().written); assertEquals(1, b.sync().taken)
        assertEquals(listOf(.25f, .5f), b.xs("n1"))
        val note = b.notes.single()
        assertEquals("Renamed" to 5L, note.title to note.openedAt)
        assertEquals("n1-page", note.lastViewedPageId)
        assertEquals(1, File(b.context.filesDir, "media").walk().count { it.isFile })
        assertEquals(1, folioFiles().size)
    }

    @Test fun aNoteChangedOnBothIsTwoNotesOnBoth() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("n1")); a.sync(); b.sync()
        a.write("n1", .5f); b.write("n1", .75f)
        repeat(3) { a.sync(); b.sync() }
        assertEquals(2, a.notes.size)
        assertEquals(a.notes.map { it.id }.toSet(), b.notes.map { it.id }.toSet())
        devices.forEach { device -> assertEquals(setOf(listOf(.25f, .5f), listOf(.25f, .75f)), device.notes.map { device.xs(it.id) }.toSet()) }
        assertEquals(4, (a.notes + b.notes).flatMap { note -> note.pages.map { note.id to it.id } }.size)
        val before = states()
        devices.forEach { it.restart(); assertFalse(it.sync().changed) }
        assertEquals(before, states())
    }

    @Test fun aSyncthingConflictFileBecomesANoteOnce() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("n1")); a.sync(); b.sync()
        val file = folioFiles().single(); val first = file.readBytes()
        b.write("n1", .75f); b.sync()
        val theirs = file.readBytes()
        file.writeBytes(first)
        a.write("n1", .5f); a.sync()
        File(shared, file.name.replace(".folio", ".sync-conflict-20260101-120000-ABCDEFG.folio")).writeBytes(theirs)
        repeat(3) { devices.forEach { it.sync() } }
        devices.forEach { device -> assertEquals(setOf(listOf(.25f, .5f), listOf(.25f, .75f)), device.notes.map { device.xs(it.id) }.toSet()); assertEquals(2, device.notes.size) }
        // The conflict file is the person's to delete.
        assertEquals(3, folioFiles().size)
    }

    private fun damage(name: String, change: (File) -> Unit) = folioFiles().first { name in it.name }.also(change).name
    private fun rewrite(file: File, change: (String, ByteArray) -> Pair<String, ByteArray>, extra: String? = null) {
        val entries = ZipFile(file).use { zip -> zip.entries().toList().map { it.name to zip.getInputStream(it).readBytes() } }
        ZipOutputStream(file.outputStream()).use { zip -> (entries.map { change(it.first, it.second) } + listOfNotNull(extra?.let { it to ByteArray(3) }))
            .forEach { (name, bytes) -> zip.putNextEntry(ZipEntry(name)); zip.write(bytes); zip.closeEntry() } }
    }

    @Test fun badFilesAreNamedLeftAloneAndHoldNothingUp() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf("cut", "newer", "format", "slip", "other", "good").map(::note); a.sync()
        val bad = mapOf(
            damage("[cut]") { it.writeBytes(it.readBytes().dropLast(200).toByteArray()) } to SyncProblem.Damaged,
            damage("[newer]") { file -> rewrite(file, { name, bytes -> name to if (name == "manifest.json") String(bytes).replace("\"sync\":{\"version\":1", "\"sync\":{\"version\":2").toByteArray() else bytes }) } to SyncProblem.Newer,
            damage("[format]") { file -> rewrite(file, { name, bytes -> name to if (name == "manifest.json") String(bytes).replace("\"formatVersion\":1", "\"formatVersion\":2").toByteArray() else bytes }) } to SyncProblem.Newer,
            damage("[slip]") { file -> rewrite(file, { name, bytes -> name to bytes }, extra = "assets/../../../evil.png") } to SyncProblem.Damaged,
            // Another note's data under this name.
            damage("[other]") { file -> ZipFile(folioFiles().first { "[good]" in it.name }).use { zip -> val data = zip.getInputStream(zip.getEntry("notebook.json.zst")).readBytes()
                rewrite(file, { name, bytes -> name to if (name == "notebook.json.zst") data else bytes }) } } to SyncProblem.Damaged,
        )
        File(shared, "Holiday [x1].folio").writeText("not a note"); File(shared, "readme.txt").writeText("hello"); File(shared, "sub").mkdirs()
        val before = states()
        for (asked in listOf(false, false, true)) {
            val report = b.sync(asked)
            assertEquals(bad + ("Holiday [x1].folio" to SyncProblem.Damaged), report.problems.toMap())
            assertEquals(listOf("good"), b.notes.map { it.id })
        }
        assertEquals(before, states())
        assertEquals(0, File(b.context.filesDir, "media").walk().count { it.isFile })
        assertFalse(sandbox.walk().any { it.name == "evil.png" })
        // The device that has the notes does not write over them either, even with changes of its own.
        a.write("newer", .9f); a.write("cut", .9f)
        val names = a.sync(asked = true).problems.keys
        assertTrue(names.containsAll(listOf("Note cut [cut].folio", "Note newer [newer].folio")))
        assertEquals(before, states())
    }

    @Test fun anOpenNoteTakesTheChangeOnceClosed() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("n1")); a.sync(); b.sync()
        a.write("n1", .5f); a.sync()
        b.open = "n1"
        assertEquals(1, b.sync().waiting)
        assertEquals(listOf(.25f), b.xs("n1"))
        b.open = null
        assertEquals(1, b.sync().taken)
        assertEquals(listOf(.25f, .5f), b.xs("n1"))
    }

    @Test fun aNoteChangedWhileItsFileIsReadIsNotReplaced() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("n1")); a.sync(); b.sync()
        a.write("n1", .5f); a.sync()
        b.directory = object : SyncDirectory by FileSyncDirectory(shared) {
            var reads = 0
            override fun open(entry: SyncDirectory.Entry) = FileSyncDirectory(shared).open(entry).also { if (++reads == 2) b.write("n1", .75f) }
        }
        assertEquals(1, b.sync().waiting)
        assertEquals(listOf(.25f, .75f), b.xs("n1"))
        b.directory = FileSyncDirectory(shared)
        repeat(3) { b.sync(); a.sync() }
        devices.forEach { device -> assertEquals(setOf(listOf(.25f, .5f), listOf(.25f, .75f)), device.notes.map { device.xs(it.id) }.toSet()) }
    }

    @Test fun aHalfWrittenFileNeverHasANotesName() {
        val a = Device("a")
        a.notes = listOf(note("n1"))
        a.directory = object : SyncDirectory by FileSyncDirectory(shared) {
            override fun create(name: String, write: (OutputStream) -> Unit): SyncDirectory.Entry {
                assertNull(SyncNames.read(name)); assertTrue(name.startsWith("~syncthing~"))
                FileSyncDirectory(shared).create(name) { it.write(1); throw IOException("disk full") }
                error("unreachable")
            }
        }
        assertEquals(SyncProblem.Unreadable, a.sync().problems.values.single())
        assertEquals(emptySet<Any>(), states())
        a.directory = FileSyncDirectory(shared)
        assertEquals(1, a.sync().written)
        // What a killed app left goes after a day, and is never taken for a note.
        val left = File(shared, SyncNames.temporary()).apply { writeText("x") }
        a.sync(); assertTrue(left.exists())
        left.setLastModified(System.currentTimeMillis() - 48 * 3600_000L)
        a.sync(); assertFalse(left.exists())
    }

    @Test fun aFileThatArrivesDuringTheSwapIsKept() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("n1")); a.sync(); b.sync()
        b.write("n1", .75f); b.sync()
        val theirs = folioFiles().single().readBytes()
        // Back to the first version, and theirs arrives right as this device replaces it.
        folioFiles().single().delete(); a.sync(asked = true)
        a.write("n1", .5f)
        a.directory = object : SyncDirectory by FileSyncDirectory(shared) {
            override fun rename(entry: SyncDirectory.Entry, name: String): SyncDirectory.Entry {
                if (SyncNames.read(entry.file.name) != null) File(entry.key).writeBytes(theirs)
                return FileSyncDirectory(shared).rename(entry, name)
            }
        }
        assertEquals(1, a.sync().waiting)
        assertArrayEquals(theirs, folioFiles().single().readBytes())
        assertEquals(1, shared.listFiles()!!.size)
    }

    @Test fun stoppingAPassLeavesNoFilesBehind() {
        val a = Device("a"); val b = Device("b")
        a.notes = listOf(note("n1").let { it.copy(pages = listOf(it.pages[0].copy(images = listOf(InkImage("i1", a.media("p.png", ByteArray(300_000) { i -> (i * 31).toByte() })))))) })
        a.sync()
        for (steps in listOf(5, 12, 20)) {
            var left = steps
            assertTrue(runCatching { b.sync { if (left-- <= 0) throw kotlin.coroutines.cancellation.CancellationException("stopped") } }.exceptionOrNull() is kotlin.coroutines.cancellation.CancellationException)
            assertEquals(0, b.context.filesDir.walk().count { it.isFile } + b.context.cacheDir.walk().count { it.isFile })
            assertTrue(b.notes.isEmpty())
        }
        assertEquals(1, b.sync().taken)
    }

    @Test fun anySyncedFileStillImportsAsANotebook() {
        val a = Device("a"); a.notes = listOf(note("n1")); a.sync()
        val imported = a.files.importBackup(Uri.fromFile(folioFiles().single()))
        assertNotEquals("n1", imported.id)
        assertEquals("Note n1", imported.title)
        assertEquals(1, imported.pages[0].strokes.size)
    }

    @Test fun theAppsLibraryTakesAndSavesWhatCameIn() {
        val a = Device("a"); a.notes = listOf(note("n1"), note("n2")); a.sync()
        val context = isolated("app")
        val application = object : Application() { init { attachBaseContext(context) } }
        NotebookStorage(application).apply { load(); save(listOf(note("mine")), LibrarySettings()); close() }
        val model = model(application)
        val memory = SyncDatabase(context)
        val main = Handler(Looper.getMainLooper())
        val host = SyncHost(model::storedForSync, model::changeForSync, { true }, { main.post(it) })
        fun sync() = FolderSyncModel.run(context, host, FileSyncDirectory(shared), memory, NotebookFiles(context), SyncDigests(), false) {}
        try {
            val report = sync()
            assertEquals(listOf(2, 1), listOf(report.taken, report.written))
            a.write("n1", .5f); a.sync()
            assertEquals(1, sync().taken)
            assertFalse(sync().changed)
            // Written here and not stored yet: the disk refuses. The next pass finds nothing lost.
            instrumentation.runOnMainSync { model.saveNotes(model.notebooks.map { if (it.id == "n2") it.copy(pages = it.pages.map { page -> page.copy(strokes = page.strokes + stroke(.9f)) }) else it }) }
            a.write("n2", .6f); a.sync(); sync(); a.sync(); sync()
        } finally { memory.close() }
        val stored = NotebookStorage(application).run { load().also { close() } }
        fun xs(id: String) = stored.first { it.id == id }.pages[0].strokes.map { it.points[0].x }
        assertEquals(4, stored.size)
        assertEquals(listOf(.25f, .5f), xs("n1"))
        assertEquals(listOf(.25f, .9f), xs("n2"))
        assertEquals(listOf(.25f, .6f), xs(stored.first { it.id !in setOf("n1", "n2", "mine") }.id))
        assertEquals(stored.map { it.id }.toSet(), a.notes.map { it.id }.toSet())
    }

    private fun model(application: Application): NotebookViewModel {
        lateinit var model: NotebookViewModel
        instrumentation.runOnMainSync {
            model = ViewModelProvider(ViewModelStore().also(stores::add), object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = NotebookViewModel(application) as T
            })[NotebookViewModel::class.java]
        }
        val deadline = System.currentTimeMillis() + 10_000
        while (model.loading) { assertTrue(System.currentTimeMillis() < deadline); Thread.sleep(20) }
        return model
    }

    /** A version comes in, or a note is written, while the disk refuses; passes go on; then the process dies. */
    @Test fun whatNeverReachedTheDiskIsNotTakenForInStep() {
        for ((case, passes) in listOf("incoming" to 1, "incoming" to 2, "written" to 2)) {
            shared.listFiles()!!.forEach { it.delete() }
            val a = Device("a-$case$passes"); a.notes = listOf(note("n1")); a.sync()
            val context = isolated("app-$case$passes")
            val application = object : Application() { init { attachBaseContext(context) } }
            NotebookStorage(application).apply { load(); save(listOf(note("mine")), LibrarySettings()); close() }
            val main = Handler(Looper.getMainLooper())
            var memory = SyncDatabase(context)
            fun sync(model: NotebookViewModel) = runCatching { FolderSyncModel.run(context, host(model, main), FileSyncDirectory(shared), memory, NotebookFiles(context), SyncDigests(), false) {} }
            fun sql(text: String) = SQLiteDatabase.openDatabase(context.getDatabasePath("knotes.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(text) }
            val model = model(application)
            assertEquals(1, sync(model).getOrThrow().taken)
            if (case == "incoming") { a.write("n1", .5f); a.sync() }
            sql("CREATE TRIGGER fail_save BEFORE INSERT ON notebooks BEGIN SELECT RAISE(ABORT, 'disk full'); END")
            if (case == "written") instrumentation.runOnMainSync { model.saveNotes(model.notebooks.map { if (it.id == "n1") it.copy(updatedAt = System.currentTimeMillis(), pages = it.pages.map { page -> page.copy(strokes = page.strokes + stroke(.9f)) }) else it }) }
            val before = states()
            repeat(passes) { sync(model) }
            assertEquals("$case: nothing unsaved is published", before, states())
            NotebookWriters::class.java.declaredFields.first { it.name == "unsaved" }.apply { isAccessible = true }.let { (it.get(NotebookWriters) as MutableCollection<*>).clear() }
            memory.close(); sql("DROP TRIGGER fail_save"); memory = SyncDatabase(context)
            val again = model(application)
            repeat(3) { sync(again).getOrThrow(); a.sync() }
            memory.close()
            val expected = if (case == "incoming") listOf(.25f, .5f) else listOf(.25f)
            assertEquals("$case $passes", expected, a.xs("n1"))
            assertEquals("$case $passes", expected, again.notebooks.first { it.id == "n1" }.pages[0].strokes.map { it.points[0].x })
            assertEquals("$case $passes", 2, again.notebooks.size)
        }
    }

    private fun host(model: NotebookViewModel, main: Handler) = SyncHost(model::storedForSync, model::changeForSync, { true }, { main.post(it) })

    /** A move to a new device that copies private files as well: the copy does not go on under the first one's name. */
    @Test fun aCopyOfTheAppsFilesIsAnotherDevice() {
        val a = Device("a"); a.notes = listOf(note("n1")); a.sync()
        assertTrue(SyncDatabase.file(a.context).path.startsWith(a.context.noBackupFilesDir.path))
        val id = a.memory.device; val record = a.memory.record("n1")
        a.restart()
        assertEquals("a restart changes nothing", id, a.memory.device); assertEquals(record, a.memory.record("n1"))
        a.memory.close()
        val copied = isolated("copied")
        SyncDatabase.file(a.context).copyTo(SyncDatabase.file(copied))
        SyncDatabase(copied).run { assertNotEquals(id, device); assertNull(record("n1")); close() }
        a.restart()
        // Two devices with everything the same, writing the same number of times.
        val b = Device("b"); b.notes = a.notes; b.memory.close()
        SyncDatabase.file(a.context).copyTo(SyncDatabase.file(b.context), overwrite = true)
        b.memory = SyncDatabase(b.context)
        a.write("n1", .5f); b.write("n1", .75f)
        repeat(3) { a.sync(); b.sync() }
        for (device in listOf(a, b)) assertEquals(setOf(listOf(.25f, .5f), listOf(.25f, .75f)), device.notes.map { device.xs(it.id) }.toSet())
    }

    /** The pass is stopped while its change waits for the main thread: the note comes with its files, or not at all. */
    @Test fun aPassStoppedWhileItsChangeWaitsLeavesNoNoteWithoutItsFiles() {
        val a = Device("a")
        a.notes = listOf(note("n1").let { it.copy(pages = listOf(it.pages[0].copy(images = listOf(InkImage("i1", a.media("p.png", ByteArray(3000))))))) }); a.sync()
        for (late in listOf(true, false)) {
            val b = Device("b$late"); var stop = false; var made = false
            val main = Handler(Looper.getMainLooper())
            b.host = SyncHost(b.host.notes, { change, done ->
                fun make() = change(b.notes, b.settings)?.let { b.notes = it.first; b.settings = it.second; made = true }
                // Made after the pass was told to stop and had cleaned up, or right before, with no answer yet.
                if (late) { stop = true; main.postDelayed({ make(); done(false) }, 1500) } else main.post { make(); stop = true }
            }, { true }, b.host.post)
            assertTrue(runCatching { b.sync { if (stop) throw kotlin.coroutines.cancellation.CancellationException("stopped") } }.isFailure)
            Thread.sleep(2000)
            assertEquals(!late, made)
            b.notes.forEach { note -> assertTrue(File(note.pages[0].images[0].path).isFile) }
            if (late) assertEquals(0, File(b.context.filesDir, "media").walk().count { it.isFile })
        }
    }
}
