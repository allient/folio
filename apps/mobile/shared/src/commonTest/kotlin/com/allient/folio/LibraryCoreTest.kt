package com.allient.folio

import com.allient.folio.home.LibrarySettings
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Runs everything at once, in order: the main thread and the worker are the same thread. */
private class ImmediateScheduler : LibraryScheduler {
    val delayed = mutableListOf<() -> Unit>()
    override fun onMain(action: () -> Unit) = action()
    override fun postMain(action: () -> Unit) = action()
    override fun postMainDelayed(millis: Long, action: () -> Unit) { delayed += action }
    override fun worker(action: () -> Unit) = action()
    override fun afterWorker(action: () -> Unit) = action()
}

private class FakeBackend(var stored: LoadedLibrary? = LoadedLibrary(emptyList(), LibrarySettings(), emptySet(), emptyMap())) : LibraryBackend {
    var exists = false
    override var onboarded = false
    var saved = mutableListOf<List<Notebook>>()
    var failFlush: Throwable? = null
    var unsaved = false
    var changes = 0
    override fun databaseExists() = exists
    override fun flushOthers() = FlushResult(false, null)
    override fun read() = stored
    override val loadError: String? get() = if (stored == null) "damaged" else null
    override fun adopt(loaded: LoadedLibrary) = !unsaved
    override fun submit(notebooks: List<Notebook>, library: LibrarySettings) { unsaved = true; pending = notebooks }
    private var pending: List<Notebook> = emptyList()
    override fun flush(): Throwable? { failFlush?.let { return it }; if (unsaved) { saved += pending; stored = LoadedLibrary(pending, LibrarySettings(), emptySet(), emptyMap()); unsaved = false }; return null }
    override val hasUnsaved get() = unsaved
    override val stale = false
    override fun libraryChanged() { changes++ }
}

private class FakeMessages : LibraryMessages {
    override val loading = "loading"
    override val notLoaded = "not loaded"
    override fun save(failure: Throwable?) = failure?.let { "save failed: ${it.message}" }
    override fun firstSave(failure: Throwable) = "first save failed"
    override fun firstNotebook() = Notebook(title = "First")
}

class LibraryCoreTest {
    private val scheduler = ImmediateScheduler()
    private fun core(backend: FakeBackend, loaded: () -> Unit = {}) = LibraryCore(backend, scheduler, FakeMessages(), onLoaded = loaded)

    @Test fun aNewLibraryGetsItsFirstNotebookAndRemembersIt() {
        val backend = FakeBackend()
        var loaded = 0
        val core = core(backend) { loaded++ }
        assertTrue(core.loading)
        core.start()
        assertFalse(core.loading); assertTrue(core.firstLaunch); assertEquals(listOf("First"), core.notebooks.map { it.title })
        assertEquals(1, backend.saved.size); assertTrue(backend.onboarded); assertEquals(1, loaded)
    }

    @Test fun anEmptyLibraryThatWasSetUpStaysEmpty() {
        val backend = FakeBackend().apply { onboarded = true }
        val core = core(backend); core.start()
        assertTrue(core.notebooks.isEmpty()); assertFalse(core.firstLaunch)
        val other = FakeBackend().apply { exists = true }
        core(other).also { it.start(); assertTrue(it.notebooks.isEmpty()) }
    }

    @Test fun aLibraryThatCannotBeReadBlocksSaving() {
        val backend = FakeBackend(stored = null)
        val core = core(backend); core.start()
        assertEquals("damaged", core.loadError); assertFalse(backend.onboarded)
        core.saveNotes(listOf(Notebook(title = "X")))
        assertEquals("not loaded", core.saveError); assertTrue(backend.saved.isEmpty())
    }

    @Test fun savingBeforeTheLoadIsDoneIsRefused() {
        val core = core(FakeBackend())
        core.saveNotes(emptyList())
        assertEquals("loading", core.saveError)
    }

    @Test fun anEditIsSavedAndTheBackupLearnsOfIt() {
        val backend = FakeBackend().apply { onboarded = true }
        val core = core(backend); core.start()
        val note = Notebook(title = "A")
        core.saveNotes(listOf(note))
        assertEquals(listOf(note), core.notebooks); assertEquals(listOf(listOf(note)), backend.saved)
        assertFalse(core.isSaving); assertNull(core.saveError); assertTrue(core.changedNotes); assertEquals(1, backend.changes)
    }

    @Test fun aFailedSaveIsShownAndKeptForTheNextTry() {
        val backend = FakeBackend().apply { onboarded = true; failFlush = IllegalStateException("disk full") }
        val core = core(backend); core.start()
        core.saveNotes(listOf(Notebook(title = "A")))
        assertEquals("save failed: disk full", core.saveError); assertFalse(core.isSaving); assertTrue(backend.hasUnsaved)
        backend.failFlush = null
        core.saveNotes(listOf(Notebook(title = "A")))
        assertNull(core.saveError); assertFalse(backend.hasUnsaved)
    }

    @Test fun markingOpenedChangesOnlyThatNotebook() {
        val a = Notebook(title = "A"); val b = Notebook(title = "B")
        val backend = FakeBackend(LoadedLibrary(listOf(a, b), LibrarySettings(), emptySet(), emptyMap())).apply { onboarded = true }
        val core = core(backend); core.start()
        core.markOpened(a.id)
        assertTrue(core.notebooks.first { it.id == a.id }.openedAt > 0); assertEquals(b, core.notebooks.first { it.id == b.id })
    }

    @Test fun aClearedModelStopsReactingAndReloadReadsTheStoredLibrary() {
        val backend = FakeBackend().apply { onboarded = true }
        val core = core(backend); core.start()
        backend.stored = LoadedLibrary(listOf(Notebook(title = "From elsewhere")), LibrarySettings(), emptySet(), emptyMap())
        core.reload()
        assertEquals(listOf("From elsewhere"), core.notebooks.map { it.title }); assertFalse(core.loading)
        core.clear()
        core.saveNotes(emptyList())
        assertEquals(1, core.notebooks.size)
    }
}
