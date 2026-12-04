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
import java.io.File
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Edits whose save failed must survive a library reload and the closing of the reader's own notebook model. */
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
        NotebookStorage(application).apply { load(); save(listOf(Notebook(id = "a", title = "A", updatedAt = 1), Notebook(id = "b", title = "B", updatedAt = 1))); close() }
    }

    @After fun cleanup() {
        allowSaves()
        instrumentation.runOnMainSync { models.forEach { it.clear() } }
        directory.deleteRecursively()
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

    private fun rename(model: NotebookViewModel, id: String, title: String) {
        main { model.saveNotes(model.notebooks.map { if (it.id == id) it.copy(title = title, updatedAt = System.currentTimeMillis()) else it }) }
        await { !model.isSaving }
    }

    private fun reload(model: NotebookViewModel) {
        main { model.reload(showLoading = true) }
        await { !model.loading && !model.isSaving }
    }

    private fun titles(model: NotebookViewModel) = main { model.notebooks.map { it.title }.sorted() }
    private fun stored() = NotebookStorage(application).let { store -> store.load().map { it.title }.sorted().also { store.close() } }

    private fun awaitStored(vararg titles: String) {
        val deadline = android.os.SystemClock.uptimeMillis() + 10_000
        while (stored() != titles.sorted() && android.os.SystemClock.uptimeMillis() < deadline) Thread.sleep(50)
        assertEquals(titles.sorted(), stored())
    }

    @Test fun reloadKeepsEditsWhoseSaveFailedAndSavesThemWhenItCan() {
        val (library) = model()
        failSaves()
        rename(library, "a", "A edited")
        assertNotNull(main { library.saveError })
        reload(library)
        assertEquals(listOf("A edited", "B"), titles(library))
        assertNotNull(main { library.saveError })
        allowSaves()
        reload(library)
        awaitStored("A edited", "B")
        assertNull(main { library.saveError })
    }

    @Test fun reloadStillTakesWhatTheReaderSaved() {
        val (library) = model()
        val (reader, readerStore) = model()
        rename(reader, "b", "B from reader")
        main { readerStore.clear() }
        reload(library)
        assertEquals(listOf("A", "B from reader"), titles(library))
    }

    @Test fun closingTheReaderKeepsItsFailedSave() {
        val (library) = model()
        val (reader, readerStore) = model()
        failSaves()
        rename(reader, "b", "B from reader")
        // The library reloads as soon as the reader finishes, before the reader's model is cleared.
        reload(library)
        main { readerStore.clear() }
        assertEquals(listOf("A", "B from reader"), titles(library))
        allowSaves()
        main { library.saveNotes(library.notebooks) }
        awaitStored("A", "B from reader")
    }

    @Test fun aSaveThatFailsAfterTheLibraryReloadedReachesTheLibraryWhenTheReaderCloses() {
        val (library) = model()
        val (reader, readerStore) = model()
        reload(library)
        failSaves()
        rename(reader, "b", "B written late")
        main { readerStore.clear() }
        await { library.notebooks.any { it.title == "B written late" } }
        allowSaves()
        reload(library)
        awaitStored("A", "B written late")
    }

    @Test fun editsToTheSameNotebookOnBothSidesAreBothKept() {
        val (library) = model()
        failSaves()
        rename(library, "a", "Mine")
        allowSaves()
        val (reader, readerStore) = model()
        rename(reader, "a", "Theirs")
        main { readerStore.clear() }
        reload(library)
        val titles = titles(library)
        assertEquals(3, titles.size)
        assertTrue(titles.toString(), "Theirs" in titles && titles.any { it.startsWith("Mine (") })
        assertEquals(3, main { library.notebooks.flatMap { note -> note.pages.map { it.id } }.distinct().size })
        awaitStored(*titles.toTypedArray())
    }
}
