package com.allient.folio

import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.database.DatabaseErrorHandler
import android.database.sqlite.SQLiteDatabase
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.allient.folio.home.LibrarySettings
import com.allient.folio.home.NoteFolder
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Edits whose save failed survive, and no save deletes or overwrites what its notebook model did not change. */
@RunWith(AndroidJUnit4::class)
class UnsavedEditsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private lateinit var directory: File
    private lateinit var application: Application
    private val models = mutableListOf<ViewModelStore>()

    @Before fun setup() {
        val real = instrumentation.targetContext
        val name = "unsaved-${UUID.randomUUID()}"
        directory = File(real.cacheDir, name).apply { mkdirs() }
        val isolated = object : ContextWrapper(real) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = File(directory, "files").apply { mkdirs() }
            override fun getSharedPreferences(preferences: String, mode: Int): SharedPreferences = real.getSharedPreferences("$name-$preferences", mode)
            override fun getDatabasePath(database: String): File = File(directory, "db/$database").apply { parentFile!!.mkdirs() }
            override fun openOrCreateDatabase(database: String, mode: Int, factory: SQLiteDatabase.CursorFactory?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(database).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY)
            override fun openOrCreateDatabase(database: String, mode: Int, factory: SQLiteDatabase.CursorFactory?, errorHandler: DatabaseErrorHandler?): SQLiteDatabase =
                SQLiteDatabase.openDatabase(getDatabasePath(database).path, factory, SQLiteDatabase.CREATE_IF_NECESSARY, errorHandler)
        }
        application = object : Application() { init { attachBaseContext(isolated) } }
        write { listOf(note("a", "A"), note("b", "B")) }
    }

    @After fun cleanup() {
        allowSaves()
        instrumentation.runOnMainSync { models.forEach { it.clear() } }
        directory.deleteRecursively()
    }

    private fun note(id: String, title: String) = Notebook(id = id, title = title, updatedAt = 1, pages = listOf(NotebookPage(id = "page-$id")))

    /** Another writer, such as a restore: replaces the stored library. */
    private fun write(change: (List<Notebook>) -> List<Notebook>) {
        NotebookStorage(application).apply { val now = load(); save(change(now), loadLibrary()); close() }
    }

    private fun model(): Pair<NotebookViewModel, ViewModelStore> {
        val store = ViewModelStore().also(models::add)
        lateinit var model: NotebookViewModel
        instrumentation.runOnMainSync {
            model = ViewModelProvider(store, object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST") override fun <T : ViewModel> create(modelClass: Class<T>): T = NotebookViewModel(application) as T
            })[NotebookViewModel::class.java]
        }
        await { !model.loading }
        return model to store
    }

    private fun <T> main(block: () -> T): T {
        var result: T? = null
        instrumentation.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST") return result as T
    }

    private fun await(condition: () -> Boolean) {
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        while (!main(condition)) {
            assertTrue("Timed out", android.os.SystemClock.uptimeMillis() < deadline)
            Thread.sleep(20)
        }
    }

    private fun sql(statement: String) = SQLiteDatabase.openDatabase(application.getDatabasePath("knotes.db").path, null, SQLiteDatabase.OPEN_READWRITE).use { it.execSQL(statement) }
    /** Every notebook write fails, as with a full disk, while reading keeps working. */
    private fun failSaves() = sql("CREATE TRIGGER fail_save BEFORE INSERT ON notebooks BEGIN SELECT RAISE(ABORT, 'disk full'); END")
    private fun allowSaves() = sql("DROP TRIGGER IF EXISTS fail_save")

    /** Waits until the model has nothing left to write or read, including a reload it started itself. */
    private fun settle(model: NotebookViewModel) {
        repeat(3) {
            await { !model.loading && !model.isSaving }
            val done = java.util.concurrent.CountDownLatch(1)
            main { model.afterPendingWrites { done.countDown() } }
            assertTrue(done.await(10, java.util.concurrent.TimeUnit.SECONDS))
            instrumentation.waitForIdleSync()
        }
    }

    private fun change(model: NotebookViewModel, update: (List<Notebook>) -> List<Notebook>) {
        main { model.saveNotes(update(model.notebooks)) }
        settle(model)
    }
    private fun rename(model: NotebookViewModel, id: String, title: String) =
        change(model) { notes -> notes.map { if (it.id == id) it.copy(title = title, updatedAt = System.currentTimeMillis()) else it } }

    private fun reload(model: NotebookViewModel) {
        main { model.reload(showLoading = true) }
        settle(model)
    }

    private fun close(store: ViewModelStore) {
        main { store.clear() }
        Thread.sleep(500)
    }

    private fun titles(model: NotebookViewModel) = main { model.notebooks.map { it.title }.sorted() }
    private fun storedNotes() = NotebookStorage(application).let { store -> store.load().also { assertNull(store.loadError); store.close() } }
    private fun stored() = storedNotes().map { it.title }.sorted()
    private fun storedFolders() = NotebookStorage(application).let { store -> store.loadLibrary().folders.map { it.name }.sorted().also { store.close() } }

    @Test fun reloadKeepsEditsWhoseSaveFailedAndSavesThemWhenItCan() {
        val (library) = model()
        failSaves()
        rename(library, "a", "A edited")
        change(library) { it + note("n", "New") }
        assertNotNull(main { library.saveError })
        reload(library)
        assertEquals(listOf("A edited", "B", "New"), titles(library))
        assertNotNull(main { library.saveError })
        allowSaves()
        reload(library)
        assertEquals(listOf("A edited", "B", "New"), stored())
        assertEquals(listOf("A edited", "B", "New"), titles(library))
        assertNull(main { library.saveError })
    }

    @Test fun closingTheReaderKeepsItsFailedSave() {
        val (library) = model()
        val (reader, readerStore) = model()
        failSaves()
        rename(reader, "b", "B from reader")
        // The library reloads as soon as the reader finishes, before the reader's model is cleared.
        reload(library)
        assertNotNull("the user is told", main { library.saveError })
        close(readerStore)
        allowSaves()
        // Retry in the library's banner saves the list as it is.
        change(library) { it }
        assertEquals(listOf("A", "B from reader"), stored())
        assertEquals(listOf("A", "B from reader"), titles(library))
        assertNull(main { library.saveError })
    }

    @Test fun aFailedLoadFollowedByAGoodOneDeletesNothing() {
        val (library, store) = model()
        sql("INSERT INTO pages(id, notebook_id, position, payload) VALUES('broken', 'a', 1, 'not json')")
        reload(library)
        assertNotNull(main { library.loadError })
        change(library) { it }
        sql("DELETE FROM pages WHERE id = 'broken'")
        reload(library)
        assertNull(main { library.loadError })
        rename(library, "a", "A2")
        close(store)
        assertEquals(listOf("A2", "B"), stored())
    }

    @Test fun aListThatLostNotebooksDeletesNoLiveNotebook() {
        val (library) = model()
        change(library) { emptyList() }
        assertEquals(listOf("A", "B"), stored())
        assertEquals(listOf("A", "B"), titles(library))
    }

    @Test fun aStaleInstanceNeitherDeletesNorOverwritesNewerData() {
        val (first) = model()
        val (second) = model()
        rename(second, "a", "A newer")
        change(second) { it + note("c", "C") }
        rename(first, "b", "B from first")
        assertEquals(listOf("A newer", "B from first", "C"), stored())
    }

    @Test fun closingAStaleInstanceWithAFailedSaveWritesOnlyItsOwnChange() {
        val (first, firstStore) = model()
        failSaves()
        rename(first, "b", "B from first")
        allowSaves()
        write { notes -> notes.map { if (it.id == "a") it.copy(title = "A newer") else it } + note("c", "C") }
        close(firstStore)
        assertEquals(listOf("A newer", "B from first", "C"), stored())
    }

    @Test fun changesToTheSameNotebookAreBothKeptWithOneCopy() {
        val (library) = model()
        failSaves()
        rename(library, "a", "Mine")
        allowSaves()
        write { notes -> notes.map { if (it.id == "a") it.copy(title = "Theirs") else it } }
        change(library) { it }
        val titles = stored()
        assertEquals(titles.toString(), 3, titles.size)
        assertTrue(titles.toString(), "Theirs" in titles && titles.any { it.startsWith("Mine (") })
        assertEquals(titles, titles(library))
        assertEquals(3, storedNotes().flatMap { note -> note.pages.map { it.id } }.distinct().size)
        reload(library)
        assertEquals(titles, stored())
    }

    @Test fun editsThatKeepComingAfterAConflictGoToTheSameCopy() {
        val (library) = model()
        write { notes -> notes.map { if (it.id == "a") it.copy(title = "Theirs") else it } }
        // Both queued before the model can reload what the first one found.
        main {
            library.saveNotes(library.notebooks.map { if (it.id == "a") it.copy(title = "Mine 1") else it })
            library.saveNotes(library.notebooks.map { if (it.id == "a") it.copy(title = "Mine 2") else it })
        }
        settle(library)
        assertEquals(stored().toString(), 3, stored().size)
        assertTrue(stored().toString(), stored().any { it.startsWith("Mine 2 (") })
    }

    @Test fun onlyOpeningAStaleNotebookMakesNoCopy() {
        val (library) = model()
        write { notes -> notes.map { if (it.id == "a") it.copy(title = "Theirs") else it } }
        main { library.markOpened("a") }
        settle(library)
        assertEquals(listOf("B", "Theirs"), stored())
    }

    @Test fun permanentDeleteRemovesAnUnchangedNotebookButNotOneChangedElsewhere() {
        val (library) = model()
        change(library) { LibraryTrash.trashNotebooks(it, setOf("a", "b"), 5) }
        write { notes -> notes.map { if (it.id == "b") it.copy(title = "B restored elsewhere", deletedAt = 0) else it } }
        change(library) { LibraryTrash.deleteNotebooksForever(it, setOf("a", "b")) }
        assertEquals(listOf("B restored elsewhere"), stored())
        assertEquals(listOf("B restored elsewhere"), titles(library))
    }

    @Test fun trashAndPermanentDeleteWhileSavesFailAreAppliedLater() {
        val (library) = model()
        failSaves()
        change(library) { LibraryTrash.trashNotebooks(it, setOf("a"), 5) }
        change(library) { LibraryTrash.deleteNotebooksForever(it, setOf("a")) }
        reload(library)
        assertEquals(listOf("B"), titles(library))
        allowSaves()
        change(library) { it }
        assertEquals(listOf("B"), stored())
    }

    @Test fun editingANotebookDeletedElsewhereKeepsTheEditAsACopy() {
        val (library) = model()
        write { notes -> notes.filterNot { it.id == "a" } }
        rename(library, "a", "Mine")
        assertEquals(2, stored().size)
        assertTrue(stored().toString(), stored().any { it.startsWith("Mine (") })
    }

    @Test fun foldersAddedByBothInstancesAreKept() {
        val (first) = model()
        val (second) = model()
        main { second.updateLibrary(LibrarySettings(listOf(NoteFolder("two", "Two")))) }
        settle(second)
        main { first.updateLibrary(first.library.copy(folders = first.library.folders + NoteFolder("one", "One"))) }
        settle(first)
        assertEquals(listOf("One", "Two"), storedFolders())
        assertEquals(listOf("One", "Two"), main { first.library.folders.map { it.name }.sorted() })
    }

    @Test fun aPageIdUsedByAnotherNotebookIsNotTakenFromIt() {
        val (library) = model()
        write { notes -> notes + Notebook(id = "c", title = "C", pages = listOf(NotebookPage(id = "shared"))) }
        change(library) { it + Notebook(id = "d", title = "D", pages = listOf(NotebookPage(id = "shared", template = "grid"))) }
        val notes = storedNotes()
        assertEquals("blank", notes.single { it.id == "c" }.pages.single().template)
        assertEquals("grid", notes.single { it.id == "d" }.pages.single().template)
    }

    /** A page that had to be given a new id stays in its notebook through later saves. */
    @Test fun aPageGivenANewIdSurvivesTheNextSave() {
        write { notes -> notes + Notebook(id = "c", title = "C", pages = listOf(NotebookPage(id = "shared"))) }
        val storage = NotebookStorage(application)
        val loaded = storage.read()!!
        storage.adopt(loaded)
        val added = Notebook(id = "d", title = "D", pages = listOf(NotebookPage(id = "shared", template = "grid")))
        storage.saveChanges(loaded.notebooks + added, loaded.library, emptySet()) { it }
        storage.saveChanges(loaded.notebooks + added.copy(title = "D2"), loaded.library, emptySet()) { it }
        storage.close()
        val notes = storedNotes()
        assertEquals("grid", notes.single { it.id == "d" }.pages.single().template)
        assertEquals("D2", notes.single { it.id == "d" }.title)
        assertEquals("shared", notes.single { it.id == "c" }.pages.single().id)
    }

    @Test fun anotherInstanceOnlyOpeningANotebookCausesNoCopy() {
        write { notes -> notes.map { if (it.id == "a") it.copy(pages = it.pages + NotebookPage(id = "page-a2")) else it } }
        val (first) = model()
        val (second) = model()
        main { second.markOpened("a", "page-a2") }
        settle(second)
        val opened = storedNotes().single { it.id == "a" }
        rename(first, "a", "A edited")
        assertEquals(listOf("A edited", "B"), stored())
        val note = storedNotes().single { it.id == "a" }
        assertEquals(opened.openedAt, note.openedAt)
        assertEquals("page-a2", note.lastViewedPageId)
    }

    /** Writes "a" again only because reading it had to make up ids, then edits it from an instance that loaded before. */
    private fun editAfterAnotherInstanceRewroteIt(pagePayload: String) {
        SQLiteDatabase.openDatabase(application.getDatabasePath("knotes.db").path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.execSQL("UPDATE pages SET payload = ? WHERE id = 'page-a'", arrayOf(pagePayload))
        }
        val (first) = model()
        val (second) = model()
        rename(second, "b", "B edited")
        rename(first, "a", "A edited")
        assertEquals(listOf("A edited", "B edited"), stored())
        val page = storedNotes().single { it.id == "a" }.pages.single()
        assertEquals("grid", page.template)
        assertEquals("kept", page.texts.single().text)
    }

    @Test fun anotherInstanceStoringMissingElementIdsCausesNoCopy() =
        editAfterAnotherInstanceRewroteIt("""{"id":"page-a","template":"grid","texts":[{"text":"kept"}]}""")

    @Test fun aPageWithoutAStoredIdSurvivesBothInstances() =
        editAfterAnotherInstanceRewroteIt("""{"template":"grid","texts":[{"id":"t","text":"kept"}]}""")

    @Test fun anotherInstanceMigratingAnOldCanvasCausesNoCopy() {
        write { it + Notebook(id = "k", title = "K", infiniteCanvas = true, canvasVersion = 1, pages = listOf(NotebookPage(id = "page-k"))) }
        sql("UPDATE notebooks SET payload = replace(payload, '\"canvasVersion\":1', '\"canvasVersion\":0') WHERE id = 'k'")
        val (first) = model()
        val (second) = model()
        rename(second, "b", "B edited")
        rename(first, "k", "K edited")
        assertEquals(listOf("A", "B edited", "K edited"), stored())
    }

    @Test fun aStaleFolderChangeKeepsNewerFields() {
        write { it }
        val (first) = model()
        main { first.updateLibrary(LibrarySettings(listOf(NoteFolder("f", "Folder")))) }
        settle(first)
        val (second) = model()
        main { second.updateLibrary(second.library.copy(folders = second.library.folders.map { it.copy(name = "Newer") })) }
        settle(second)
        main { first.updateLibrary(first.library.copy(folders = first.library.folders.map { it.copy(name = "Stale", color = "blue") })) }
        settle(first)
        val folder = NotebookStorage(application).let { store -> store.loadLibrary().folders.single().also { store.close() } }
        assertEquals("Newer", folder.name)
        assertEquals("blue", folder.color)
    }

    @Test fun aReloadThatOverlapsAnEditStillHappens() {
        val mode = java.util.concurrent.atomic.AtomicInteger(0)
        val entered = java.util.concurrent.CountDownLatch(1)
        val release = java.util.concurrent.CountDownLatch(1)
        val pages = object : AbstractList<NotebookPage>() {
            override val size = 1
            override fun get(index: Int): NotebookPage {
                if (mode.get() == 0) throw OutOfMemoryError("test")
                if (mode.get() == 1 && android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
                    entered.countDown()
                    release.await(10, java.util.concurrent.TimeUnit.SECONDS)
                    mode.set(2)
                }
                return NotebookPage(id = "page-big")
            }
        }
        val (library) = model()
        val (other) = model()
        change(other) { it + Notebook(id = "big", title = "Big", pages = pages) }
        write { it + note("c", "C") }
        mode.set(1)
        // The reload first retries the other model's save, which waits here while this model changes.
        main { library.reload(showLoading = false) }
        assertTrue(entered.await(10, java.util.concurrent.TimeUnit.SECONDS))
        main { library.saveNotes(library.notebooks.map { if (it.id == "b") it.copy(title = "B edited") else it }) }
        release.countDown()
        // The reload waits for the new change to be saved, then reads: only then does "C" show.
        await { library.notebooks.any { it.title == "C" } }
        settle(library)
        assertEquals(listOf("A", "B edited", "Big", "C"), titles(library))
    }

    @Test fun runningOutOfMemoryWhileSavingKeepsTheEdit() {
        val (library) = model()
        val exhausted = java.util.concurrent.atomic.AtomicBoolean(true)
        val pages = object : AbstractList<NotebookPage>() {
            override val size = 1
            override fun get(index: Int): NotebookPage = if (exhausted.get()) throw OutOfMemoryError("test") else NotebookPage(id = "page-big")
        }
        change(library) { it + Notebook(id = "big", title = "Big", pages = pages) }
        assertNotNull(main { library.saveError })
        reload(library)
        assertEquals(3, main { library.notebooks.size })
        exhausted.set(false)
        change(library) { it }
        assertEquals(listOf("A", "B", "Big"), stored())
        assertNull(main { library.saveError })
    }

    @Test fun aNewModelSavesWhatAClosedOneCouldNot() {
        val (first, firstStore) = model()
        failSaves()
        rename(first, "a", "A edited")
        close(firstStore)
        allowSaves()
        val (second) = model()
        assertEquals(listOf("A edited", "B"), titles(second))
        assertEquals(listOf("A edited", "B"), stored())
    }
}
